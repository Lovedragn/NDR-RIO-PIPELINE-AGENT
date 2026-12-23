package com.dellivery.tms;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.Language;
import com.dellivery.safety.PiiProtectionService;
import com.dellivery.shipment.*;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates paginated NDR ingest (lazy shipment enrichment per ADR-0004)
 * and idempotent TMS write-backs.
 */
@Service
public class TmsService {

    private final TmsClient tmsClient;
    private final IdempotencyService idempotencyService;
    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final TimelineService timelineService;
    private final PiiProtectionService piiProtectionService;

    public TmsService(TmsClient tmsClient,
                      IdempotencyService idempotencyService,
                      ShipmentRepository shipmentRepository,
                      ConversationRepository conversationRepository,
                      TimelineService timelineService,
                      PiiProtectionService piiProtectionService) {
        this.tmsClient = tmsClient;
        this.idempotencyService = idempotencyService;
        this.shipmentRepository = shipmentRepository;
        this.conversationRepository = conversationRepository;
        this.timelineService = timelineService;
        this.piiProtectionService = piiProtectionService;
    }

    public boolean isLive() {
        return tmsClient.isLive();
    }

    @Transactional
    public int pollNdrFeed(int limit) {
        if (!tmsClient.isLive()) {
            return 0;
        }
        int remaining = Math.max(1, limit);
        int pageNum = 1;
        int ingested = 0;
        int maxPages = 10; // Guard against exhausting the 30 req/min TMS rate limit in one poll

        while (remaining > 0 && pageNum <= maxPages) {
            int perPage = Math.min(remaining, 50);
            TmsNdrPage page = tmsClient.fetchNdrEvents(pageNum, perPage);
            if (page.items().isEmpty()) {
                break;
            }
            for (TmsNdrSummary item : page.items()) {
                if (ingestNdr(item.ndrId(), item.awb(), item.brand(), item.reasonCode(),
                        item.paymentMode(), item.codAmount(), item.customerName(),
                        item.customerPhone(), item.customerPincode(), item.customerCity(),
                        item.attemptedAt()).isPresent()) {
                    ingested++;
                }
                remaining--;
                if (remaining <= 0) {
                    break;
                }
            }
            if (page.nextPage() == null || page.nextPage() <= pageNum) {
                break;
            }
            pageNum = page.nextPage();
        }
        return ingested;
    }

    @Transactional
    public Optional<Shipment> ingestNdr(String ndrId, String awb, String brand, String reasonCode,
                                        String paymentMode, BigDecimal codAmount, String customerName,
                                        String customerPhone, String customerPincode, String customerCity,
                                        Instant attemptedAt) {
        if (awb == null || awb.isBlank()) {
            return Optional.empty();
        }
        if (shipmentRepository.findByAwb(awb).isPresent()) {
            return Optional.empty();
        }
        if (ndrId != null && shipmentRepository.existsByNdrId(ndrId)) {
            return Optional.empty();
        }

        NdrReason reason = parseReason(reasonCode);
        PaymentMode mode = "PREPAID".equalsIgnoreCase(paymentMode) ? PaymentMode.PREPAID : PaymentMode.COD;
        Shipment shipment = new Shipment(
                awb,
                ndrId != null ? ndrId : "NDR-" + UUID.randomUUID().toString().substring(0, 8),
                brand != null && !brand.isBlank() ? brand : "DefaultBrand",
                customerName != null && !customerName.isBlank() ? customerName : "Customer",
                piiProtectionService.maskPhoneForLog(customerPhone),
                customerPincode != null ? customerPincode : "560001",
                customerCity != null ? customerCity : "Bengaluru",
                reason,
                mode,
                codAmount != null ? codAmount : BigDecimal.valueOf(999),
                attemptedAt != null ? attemptedAt : Instant.now()
        );
        shipment = shipmentRepository.save(shipment);

        String code = "CONV-" + awb;
        conversationRepository.save(new Conversation(code, shipment, Language.EN));
        timelineService.record(shipment, ShipmentEventType.NDR_INGESTED,
                "NDR ingested (reason: " + reason + ", brand: " + shipment.getBrand() + "). Lazy TMS enrichment deferred.");
        return Optional.of(shipment);
    }

    @Transactional
    public Shipment ensureEnriched(Shipment shipment) {
        if (shipment.isEnrichedFromTms()) {
            return shipment;
        }
        try {
            TmsShipmentDetail detail = tmsClient.fetchShipment(shipment.getAwb());
            if (detail.city() != null && !detail.city().isBlank()) {
                shipment.setCustomerCity(detail.city());
            }
            if (detail.pincode() != null && !detail.pincode().isBlank()) {
                shipment.setCustomerPincode(detail.pincode());
            }
            shipment.setEnrichedFromTms(true);
            shipment = shipmentRepository.save(shipment);
            timelineService.record(shipment, ShipmentEventType.TMS_ENRICHED,
                    "Lazy TMS shipment enrichment completed (" + (tmsClient.isLive() ? "LIVE" : "MOCK") + ").");
        } catch (RuntimeException ex) {
            timelineService.record(shipment, ShipmentEventType.TMS_ERROR,
                    "Lazy TMS enrichment skipped: " + ex.getMessage());
        }
        return shipment;
    }

    public TmsPincodeResult verifyPincode(Shipment shipment, String pincode) {
        TmsPincodeResult result = tmsClient.checkPincode(pincode);
        timelineService.record(shipment, ShipmentEventType.PINCODE_CHECKED,
                "Pincode " + pincode + " serviceable=" + result.serviceable() + " (" + result.city() + ")");
        return result;
    }

    public TmsWriteResult executeReattempt(Shipment shipment, String conversationCode, TmsReattemptRequest request) {
        return runIdempotent(shipment, conversationCode, "RESCHEDULE",
                key -> tmsClient.postReattempt(shipment.getAwb(), request, key));
    }

    public TmsWriteResult executeAddressUpdate(Shipment shipment, String conversationCode, TmsAddressRequest request) {
        return runIdempotent(shipment, conversationCode, "ADDRESS_UPDATE",
                key -> tmsClient.postAddressUpdate(shipment.getAwb(), request, key));
    }

    public TmsWriteResult executePrepaidSwitch(Shipment shipment, String conversationCode) {
        return runIdempotent(shipment, conversationCode, "PREPAID_SWITCH",
                key -> tmsClient.postSwitchToPrepaid(shipment.getAwb(), key));
    }

    public TmsWriteResult executeRto(Shipment shipment, String conversationCode, String reason) {
        return runIdempotent(shipment, conversationCode, "RTO_CONFIRM",
                key -> tmsClient.postRto(shipment.getAwb(), reason, key));
    }

    public TmsWriteResult executeOptOut(Shipment shipment, String conversationCode) {
        return runIdempotent(shipment, conversationCode, "OPT_OUT",
                key -> tmsClient.postOptOut(shipment.getAwb(), key));
    }

    private TmsWriteResult runIdempotent(Shipment shipment, String conversationCode, String operationType,
                                         java.util.function.Function<String, TmsWriteResult> call) {
        String key = idempotencyService.buildKey(operationType, conversationCode, shipment.getAwb());
        Optional<IdempotencyRecord> existing = idempotencyService.findExisting(key);
        if (existing.isPresent() && existing.get().getStatus() == IdempotencyStatus.COMPLETED) {
            return new TmsWriteResult(true, true, key,
                    "Duplicate prevented: " + existing.get().getResponseSummary(),
                    tmsClient.isLive() ? "LIVE" : "MOCK");
        }
        IdempotencyRecord record = idempotencyService.begin(key, operationType, shipment);
        try {
            TmsWriteResult result = call.apply(key);
            if (result.success()) {
                idempotencyService.complete(record, result.message());
            } else {
                idempotencyService.fail(record, result.message());
            }
            return result;
        } catch (RuntimeException ex) {
            idempotencyService.fail(record, ex.getMessage());
            timelineService.record(shipment, ShipmentEventType.TMS_ERROR,
                    operationType + " failed (key=" + key + "): " + ex.getMessage());
            throw ex;
        }
    }

    private NdrReason parseReason(String raw) {
        if (raw == null || raw.isBlank()) return NdrReason.CUSTOMER_UNAVAILABLE;
        String upper = raw.trim().toUpperCase();
        if (upper.contains("ADDR")) return NdrReason.ADDRESS_ISSUE;
        if (upper.contains("COD_NOT_READY") || upper.contains("CASH") || upper.contains("MONEY") || upper.contains("PREPAID")) return NdrReason.CASH_UNAVAILABLE;
        if (upper.contains("REFUS") || upper.contains("CANCEL") || upper.contains("REJECT")) return NdrReason.REFUSED_DELIVERY;
        if (upper.contains("NOT_REC") || upper.contains("FAKE") || upper.contains("DID_NOT_ORDER")) return NdrReason.ORDER_NOT_RECOGNIZED;
        if (upper.contains("FUTURE_DELIVERY") || upper.contains("RESCHED")) return NdrReason.REQUESTED_RESCHEDULE;
        if (upper.contains("NOT_REACHABLE") || upper.contains("PHONE") || upper.contains("UNREACH")) return NdrReason.PHONE_UNREACHABLE;
        return NdrReason.CUSTOMER_UNAVAILABLE;
    }
}
