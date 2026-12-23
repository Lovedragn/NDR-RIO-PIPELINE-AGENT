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
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates paginated NDR ingest (lazy shipment enrichment per ADR-0004)
 * and idempotent TMS write-backs.
 */
@Service
public class TmsService {

    private static final Duration PINCODE_CACHE_TTL = Duration.ofMinutes(15);

    private final TmsClient tmsClient;
    private final IdempotencyService idempotencyService;
    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final TimelineService timelineService;
    private final PiiProtectionService piiProtectionService;
    private final ConcurrentHashMap<String, CachedPincode> pincodeCache = new ConcurrentHashMap<>();

    private record CachedPincode(TmsPincodeResult result, Instant expiresAt) {}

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
            int perPage = 50; // Pull max page size so duplicates take fewer TMS API calls
            TmsNdrPage page = tmsClient.fetchNdrEvents(pageNum, perPage);
            if (page.items().isEmpty()) {
                break;
            }
            for (TmsNdrSummary item : page.items()) {
                if (ingestNdr(item.ndrId(), item.awb(), item.brand(), item.reasonCode(),
                        item.paymentMode(), item.codAmount(), item.customerName(),
                        item.customerPhone(), item.customerPincode(), item.customerCity(),
                        item.attemptedAt(), item.preferredLanguage()).isPresent()) {
                    ingested++;
                    remaining--;
                    if (remaining <= 0) {
                        break;
                    }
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
        return ingestNdr(ndrId, awb, brand, reasonCode, paymentMode, codAmount, customerName,
                customerPhone, customerPincode, customerCity, attemptedAt, null);
    }

    @Transactional
    public Optional<Shipment> ingestNdr(String ndrId, String awb, String brand, String reasonCode,
                                        String paymentMode, BigDecimal codAmount, String customerName,
                                        String customerPhone, String customerPincode, String customerCity,
                                        Instant attemptedAt, String preferredLanguage) {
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
        Language language = Language.fromCode(preferredLanguage);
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
        conversationRepository.save(new Conversation(code, shipment, language));
        timelineService.record(shipment, ShipmentEventType.NDR_INGESTED,
                "NDR ingested (reason: " + reason + ", lang: " + language.getCode() + ", brand: " + shipment.getBrand() + "). Lazy TMS enrichment deferred.");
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
        if (pincode == null || pincode.isBlank()) {
            return new TmsPincodeResult(pincode, false, false, null, null, false);
        }
        String normalized = pincode.trim();
        CachedPincode cached = pincodeCache.get(normalized);
        if (cached != null && Instant.now().isBefore(cached.expiresAt())) {
            return cached.result();
        }
        TmsPincodeResult result = tmsClient.checkPincode(normalized);
        pincodeCache.put(normalized, new CachedPincode(result, Instant.now().plus(PINCODE_CACHE_TTL)));
        String citySuffix = (result.city() != null && !result.city().isBlank())
                ? " (" + result.city() + ")"
                : "";
        timelineService.record(shipment, ShipmentEventType.PINCODE_CHECKED,
                "Pincode " + normalized + " serviceable=" + result.serviceable() + citySuffix);
        return result;
    }

    public TmsWriteResult executeReattempt(Shipment shipment, String conversationCode, TmsReattemptRequest request) {
        String payload = request.date() + "|" + request.slot() + "|" + (request.note() != null ? request.note() : "");
        String keySuffix = request.date() + "-" + request.slot();
        return runIdempotent(shipment, conversationCode, "RESCHEDULE", keySuffix, payload,
                key -> tmsClient.postReattempt(shipment.getAwb(), request, key));
    }

    public TmsWriteResult executeAddressUpdate(Shipment shipment, String conversationCode, TmsAddressRequest request) {
        String payload = request.line1() + "|" + request.pincode() + "|" + request.city();
        return runIdempotent(shipment, conversationCode, "ADDRESS_UPDATE", payload,
                key -> tmsClient.postAddressUpdate(shipment.getAwb(), request, key));
    }

    public TmsWriteResult executePrepaidSwitch(Shipment shipment, String conversationCode) {
        return runIdempotent(shipment, conversationCode, "PREPAID_SWITCH", "mode=prepaid",
                key -> tmsClient.postSwitchToPrepaid(shipment.getAwb(), key));
    }

    public TmsWriteResult executeRto(Shipment shipment, String conversationCode, String reason) {
        return runIdempotent(shipment, conversationCode, "RTO_CONFIRM", reason != null ? reason : "",
                key -> tmsClient.postRto(shipment.getAwb(), reason, key));
    }

    public TmsWriteResult executeOptOut(Shipment shipment, String conversationCode) {
        return runIdempotent(shipment, conversationCode, "OPT_OUT", "opt-out",
                key -> tmsClient.postOptOut(shipment.getAwb(), key));
    }

    private TmsWriteResult runIdempotent(Shipment shipment, String conversationCode, String operationType,
                                         String canonicalPayload,
                                         java.util.function.Function<String, TmsWriteResult> call) {
        return runIdempotent(shipment, conversationCode, operationType, null, canonicalPayload, call);
    }

    private TmsWriteResult runIdempotent(Shipment shipment, String conversationCode, String operationType,
                                         String keySuffix,
                                         String canonicalPayload,
                                         java.util.function.Function<String, TmsWriteResult> call) {
        String baseKey = idempotencyService.buildKey(operationType, conversationCode, shipment.getAwb());
        String key = (keySuffix != null && !keySuffix.isBlank()) ? baseKey + "-" + keySuffix : baseKey;
        String requestHash = idempotencyService.hashRequest(operationType + ":" + shipment.getAwb() + ":" + canonicalPayload);
        Optional<IdempotencyRecord> existing = idempotencyService.findExisting(key);

        if (existing.isPresent()) {
            IdempotencyRecord rec = existing.get();
            if (rec.getStatus() == IdempotencyStatus.COMPLETED) {
                return new TmsWriteResult(true, true, key,
                        "Duplicate prevented: " + rec.getResponseSummary(),
                        tmsClient.isLive() ? "LIVE" : "MOCK");
            }
            if (rec.getStatus() == IdempotencyStatus.IN_PROGRESS) {
                return new TmsWriteResult(false, true, key,
                        "Operation already in progress for key=" + key + "; retry blocked to prevent duplicate write.",
                        tmsClient.isLive() ? "LIVE" : "MOCK");
            }
            if (rec.getStatus() == IdempotencyStatus.UNCERTAIN) {
                return reconcileUncertain(shipment, rec, operationType);
            }
        }

        IdempotencyRecord record = idempotencyService.begin(key, operationType, shipment, requestHash);
        try {
            TmsWriteResult result = call.apply(key);
            if (result.success()) {
                idempotencyService.complete(record, result.idempotencyKey(), result.message());
            } else {
                idempotencyService.fail(record, result.message());
            }
            return result;
        } catch (org.springframework.web.client.ResourceAccessException ex) {
            // Network timeout / lost response after possible server commit: NEVER blindly retry!
            idempotencyService.markUncertain(record, "Network/timeout uncertainty: " + ex.getMessage());
            timelineService.record(shipment, null, ShipmentEventType.TMS_ERROR,
                    operationType + " marked UNCERTAIN (key=" + key + "): " + ex.getMessage(),
                    "UNCERTAIN", "TMS", key);
            return new TmsWriteResult(false, false, key,
                    "TMS response uncertain due to timeout/network error. Will reconcile before retrying.",
                    tmsClient.isLive() ? "LIVE" : "MOCK");
        } catch (RuntimeException ex) {
            idempotencyService.fail(record, ex.getMessage());
            timelineService.record(shipment, null, ShipmentEventType.TMS_ERROR,
                    operationType + " failed (key=" + key + "): " + ex.getMessage(),
                    "FAILED", "TMS", key);
            throw ex;
        }
    }

    private TmsWriteResult reconcileUncertain(Shipment shipment, IdempotencyRecord record, String operationType) {
        try {
            TmsShipmentDetail detail = tmsClient.fetchShipment(shipment.getAwb());
            String tmsStatus = detail.status() != null ? detail.status().toUpperCase() : "";
            String tmsPay = detail.paymentMode() != null ? detail.paymentMode().toUpperCase() : "";
            boolean landed = switch (operationType) {
                case "RESCHEDULE" -> tmsStatus.contains("REATTEMPT")
                        || tmsStatus.contains("RESCHED")
                        || detail.nextAttempt() != null;
                case "PREPAID_SWITCH" -> "PREPAID".equals(tmsPay) || "PREPAID_PENDING".equals(tmsPay);
                case "RTO_CONFIRM" -> tmsStatus.contains("RTO");
                case "OPT_OUT" -> Boolean.TRUE.equals(detail.optedOut());
                case "ADDRESS_UPDATE" -> tmsStatus.contains("ADDRESS")
                        || (detail.address() != null
                            && detail.address().pincode() != null
                            && shipment.getCustomerPincode() != null
                            && detail.address().pincode().equals(shipment.getCustomerPincode()));
                default -> false;
            };
            if (landed) {
                String summary = "Reconciled from TMS shipment status=" + detail.status() + " payment=" + detail.paymentMode();
                idempotencyService.complete(record, detail.awb(), summary);
                return new TmsWriteResult(true, true, record.getIdempotencyKey(),
                        summary, tmsClient.isLive() ? "LIVE" : "MOCK");
            }
            return new TmsWriteResult(false, false, record.getIdempotencyKey(),
                    "Previous " + operationType + " outcome still uncertain in TMS; manual check or safe retry required.",
                    tmsClient.isLive() ? "LIVE" : "MOCK");
        } catch (RuntimeException ex) {
            return new TmsWriteResult(false, false, record.getIdempotencyKey(),
                    "Unable to reconcile uncertain " + operationType + " with TMS: " + ex.getMessage(),
                    tmsClient.isLive() ? "LIVE" : "MOCK");
        }
    }

    private NdrReason parseReason(String raw) {
        if (raw == null || raw.isBlank()) return NdrReason.CUSTOMER_NOT_REACHABLE;
        String upper = raw.trim().toUpperCase();
        return switch (upper) {
            case "COD_NOT_READY" -> NdrReason.COD_NOT_READY;
            case "FUTURE_DELIVERY_REQUESTED" -> NdrReason.FUTURE_DELIVERY_REQUESTED;
            case "CUSTOMER_REFUSED" -> NdrReason.CUSTOMER_REFUSED;
            case "ADDRESS_ISSUE" -> NdrReason.ADDRESS_ISSUE;
            case "CUSTOMER_NOT_REACHABLE" -> NdrReason.CUSTOMER_NOT_REACHABLE;
            default -> {
                if (upper.contains("ADDR")) yield NdrReason.ADDRESS_ISSUE;
                if (upper.contains("COD_NOT_READY") || upper.contains("CASH") || upper.contains("MONEY") || upper.contains("PREPAID"))
                    yield NdrReason.COD_NOT_READY;
                if (upper.contains("REFUS") || upper.contains("CANCEL") || upper.contains("REJECT") || upper.contains("NOT_REC"))
                    yield NdrReason.CUSTOMER_REFUSED;
                if (upper.contains("FUTURE_DELIVERY") || upper.contains("RESCHED"))
                    yield NdrReason.FUTURE_DELIVERY_REQUESTED;
                yield NdrReason.CUSTOMER_NOT_REACHABLE;
            }
        };
    }
}
