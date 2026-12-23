package com.dellivery.rescue;

import com.dellivery.config.AppProperties;
import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.shipment.ShipmentStatus;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsDtos.TmsAddressRequest;
import com.dellivery.tms.TmsDtos.TmsPincodeResult;
import com.dellivery.tms.TmsDtos.TmsReattemptRequest;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import com.dellivery.tms.TmsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

@Service
public class RescueActionService {

    private final TmsService tmsService;
    private final ShipmentRepository shipmentRepository;
    private final RescueOutcomeRepository outcomeRepository;
    private final TimelineService timelineService;
    private final DeliveryDateValidator dateValidator;
    private final AppProperties.Rescue rescueProps;

    public RescueActionService(TmsService tmsService,
                               ShipmentRepository shipmentRepository,
                               RescueOutcomeRepository outcomeRepository,
                               TimelineService timelineService,
                               DeliveryDateValidator dateValidator,
                               AppProperties properties) {
        this.tmsService = tmsService;
        this.shipmentRepository = shipmentRepository;
        this.outcomeRepository = outcomeRepository;
        this.timelineService = timelineService;
        this.dateValidator = dateValidator;
        this.rescueProps = properties.rescue();
    }

    @Transactional
    public TmsWriteResult confirmReattempt(Conversation conversation, LocalDate date, String slot) {
        DeliveryDateValidator.ValidationResult validation = dateValidator.validate(date, slot);
        if (!validation.valid()) {
            return new TmsWriteResult(false, false, null, validation.reason(), validation.reasonCode().name());
        }
        Shipment shipment = conversation.getShipment();
        if (shipment.getCustomerPincode() != null && !shipment.getCustomerPincode().isBlank()) {
            try {
                TmsPincodeResult pinCheck = tmsService.verifyPincode(shipment, shipment.getCustomerPincode());
                if (Boolean.FALSE.equals(pinCheck.valid()) || !pinCheck.serviceable()) {
                    return new TmsWriteResult(false, false, null,
                            "Pincode " + shipment.getCustomerPincode() + " is not serviceable.",
                            "UNSERVICEABLE_PINCODE");
                }
                if (shipment.getPaymentMode() == PaymentMode.COD && Boolean.FALSE.equals(pinCheck.codAvailable())) {
                    return new TmsWriteResult(false, false, null,
                            "COD is not available for pincode " + shipment.getCustomerPincode() + ".",
                            "COD_UNAVAILABLE");
                }
            } catch (RuntimeException ex) {
                // Fail-open on transient pincode lookup error so Layer 3 TMS write remains authoritative
            }
        }
        TmsWriteResult res;
        try {
            res = tmsService.executeReattempt(
                    shipment,
                    conversation.getConversationCode(),
                    new TmsReattemptRequest(date, validation.suggestedSlot(), "Customer confirmed via NDR Rescue"));
        } catch (RuntimeException ex) {
            return new TmsWriteResult(false, false, null, ex.getMessage(), "ERROR");
        }
        if (!res.success()) {
            return res;
        }

        shipment.setScheduledDate(date);
        shipment.setScheduledSlot(validation.suggestedSlot());
        shipment.setShipmentStatus(ShipmentStatus.OUT_FOR_REATTEMPT);
        shipmentRepository.save(shipment);

        conversation.setStatus(ConversationStatus.RESOLVED);
        conversation.setPendingActionType(null);
        conversation.setPendingDate(null);
        conversation.setPendingSlot(null);
        conversation.setLastAction("REATTEMPT_SCHEDULED");

        timelineService.record(shipment, ShipmentEventType.REATTEMPT_SCHEDULED,
                "Reattempt booked for " + date + " (" + validation.suggestedSlot() + ") [key=" + res.idempotencyKey() + ", dedup=" + res.deduplicated() + "]");
        recordOutcome(conversation, "RESCHEDULED_REATTEMPT", true);
        return res;
    }

    @Transactional
    public TmsWriteResult updateAddress(Conversation conversation, AddressInput input) {
        Shipment shipment = conversation.getShipment();
        TmsPincodeResult pinCheck = tmsService.verifyPincode(shipment, input.pincode());
        if (Boolean.FALSE.equals(pinCheck.valid()) || !pinCheck.serviceable()) {
            throw new IllegalArgumentException("Pincode " + input.pincode() + " is not serviceable by Dellivery.");
        }

        String line1 = (input.houseNo() != null ? input.houseNo().trim() : "")
                + (input.street() != null && !input.street().isBlank() ? ", " + input.street().trim() : "");
        TmsWriteResult res;
        try {
            res = tmsService.executeAddressUpdate(
                    shipment,
                    conversation.getConversationCode(),
                    new TmsAddressRequest(line1, input.landmark(), input.city(), input.pincode())
            );
        } catch (RuntimeException ex) {
            return new TmsWriteResult(false, false, null, ex.getMessage(), "ERROR");
        }
        if (!res.success()) {
            return res;
        }

        shipment.setCustomerPincode(input.pincode());
        shipment.setCustomerCity(input.city());
        shipment.setLocalAddressSummary("Updated locally (pincode " + input.pincode() + ", city " + input.city() + ")");
        shipment.setShipmentStatus(ShipmentStatus.ADDRESS_UPDATED);
        shipmentRepository.save(shipment);

        conversation.setStatus(ConversationStatus.RESOLVED);
        conversation.setPendingActionType(null);
        conversation.setLastAction("ADDRESS_UPDATED");

        timelineService.record(shipment, ShipmentEventType.ADDRESS_UPDATED,
                "Structured address updated locally and synced (pincode " + input.pincode() + ", key=" + res.idempotencyKey() + ").");
        recordOutcome(conversation, "ADDRESS_CORRECTED", true);
        return res;
    }

    @Transactional
    public TmsWriteResult switchToPrepaid(Conversation conversation) {
        Shipment shipment = conversation.getShipment();
        TmsWriteResult res;
        try {
            res = tmsService.executePrepaidSwitch(shipment, conversation.getConversationCode());
        } catch (RuntimeException ex) {
            return new TmsWriteResult(false, false, null, ex.getMessage(), "ERROR");
        }
        if (!res.success()) {
            return res;
        }

        shipment.setPaymentMode(PaymentMode.PREPAID);
        shipment.setShipmentStatus(ShipmentStatus.SWITCHED_TO_PREPAID);
        shipmentRepository.save(shipment);

        // TMS returns PREPAID_PENDING with next_attempt=null; do not resolve until payment & slot are confirmed
        conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
        conversation.setPendingActionType(null);
        conversation.setLastAction("PREPAID_LINK_SENT");

        String linkDetail = (res.paymentLink() != null && !res.paymentLink().isBlank())
                ? " link=" + res.paymentLink()
                : " (no payment_link returned)";
        timelineService.record(shipment, ShipmentEventType.PAYMENT_SWITCHED_PREPAID,
                "Switched to PREPAID_PENDING;" + linkDetail + " [key=" + res.idempotencyKey() + ", dedup=" + res.deduplicated() + "]");
        recordOutcome(conversation, "PREPAID_PENDING", true);
        return res;
    }

    @Transactional
    public TmsWriteResult confirmRto(Conversation conversation, String reason) {
        Shipment shipment = conversation.getShipment();
        TmsWriteResult res;
        try {
            res = tmsService.executeRto(shipment, conversation.getConversationCode(), reason);
        } catch (RuntimeException ex) {
            return new TmsWriteResult(false, false, null, ex.getMessage(), "ERROR");
        }
        if (!res.success()) {
            return res;
        }

        shipment.setShipmentStatus(ShipmentStatus.RTO_CONFIRMED);
        shipmentRepository.save(shipment);

        conversation.setStatus(ConversationStatus.RESOLVED);
        conversation.setPendingActionType(null);
        conversation.setLastAction("RTO_CONFIRMED");

        timelineService.record(shipment, ShipmentEventType.RTO_CONFIRMED,
                "RTO confirmed (" + reason + ") [key=" + res.idempotencyKey() + ", dedup=" + res.deduplicated() + "]");
        recordOutcome(conversation, "RTO_CONFIRMED", false);
        return res;
    }

    @Transactional
    public TmsWriteResult enforceOptOut(Conversation conversation) {
        Shipment shipment = conversation.getShipment();
        TmsWriteResult res = tmsService.executeOptOut(shipment, conversation.getConversationCode());

        shipment.setShipmentStatus(ShipmentStatus.OPTED_OUT);
        shipmentRepository.save(shipment);

        conversation.setStatus(ConversationStatus.OPTED_OUT);
        conversation.setAiPaused(true);
        conversation.setPendingActionType(null);
        conversation.setLastAction("OPTED_OUT");

        timelineService.record(shipment, ShipmentEventType.OPT_OUT_ENFORCED,
                "STOP / Opt-out enforced immediately without AI [key=" + res.idempotencyKey() + "]");
        recordOutcome(conversation, "OPTED_OUT", false);
        return res;
    }

    @Transactional
    public void recordOutcome(Conversation conversation, String outcome, boolean rescued) {
        Shipment shipment = conversation.getShipment();
        long seconds = Math.max(1, Duration.between(conversation.getCreatedAt(), Instant.now()).getSeconds());
        int avoided = rescued ? rescueProps.estimatedRtoCostInr() : 0;
        String method = conversation.getLastProcessingMethod() != null
                ? conversation.getLastProcessingMethod()
                : "JAVA_RULE";
        outcomeRepository.findByShipmentId(shipment.getId())
                .ifPresentOrElse(existing -> {
                    existing.setOutcome(outcome);
                    existing.setRescued(rescued);
                    existing.setResolutionMethod(method);
                    outcomeRepository.save(existing);
                }, () -> outcomeRepository.save(new RescueOutcome(
                        shipment, conversation, outcome, rescued, method, seconds,
                        null, rescueProps.estimatedRescueCostInr(), avoided)));
    }
}
