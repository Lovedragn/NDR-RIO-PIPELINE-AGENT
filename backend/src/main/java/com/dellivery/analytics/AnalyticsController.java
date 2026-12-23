package com.dellivery.analytics;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.rescue.RescueOutcome;
import com.dellivery.rescue.RescueOutcomeRepository;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.shipment.ShipmentStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/ops/analytics")
public class AnalyticsController {

    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final RescueOutcomeRepository outcomeRepository;

    public AnalyticsController(ShipmentRepository shipmentRepository,
                               ConversationRepository conversationRepository,
                               RescueOutcomeRepository outcomeRepository) {
        this.shipmentRepository = shipmentRepository;
        this.conversationRepository = conversationRepository;
        this.outcomeRepository = outcomeRepository;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        List<Shipment> shipments = shipmentRepository.findAll();
        List<Conversation> conversations = conversationRepository.findAll();
        List<RescueOutcome> outcomes = outcomeRepository.findAll();

        long totalNdr = shipments.size();
        long contacted = conversations.stream().filter(c -> c.getLastOutboundAt() != null).count();
        long reached = conversations.stream().filter(c -> c.getLastCustomerReplyAt() != null).count();
        long rescued = outcomes.stream().filter(RescueOutcome::isRescued).count();
        long rtoConfirmed = shipments.stream().filter(s -> s.getShipmentStatus() == ShipmentStatus.RTO_CONFIRMED).count();
        long escalated = conversations.stream().filter(c -> c.getStatus() == ConversationStatus.ESCALATED).count();
        long optedOut = conversations.stream().filter(c -> c.getStatus() == ConversationStatus.OPTED_OUT).count();
        long reattempts = shipments.stream().filter(s -> s.getShipmentStatus() == ShipmentStatus.OUT_FOR_REATTEMPT).count();

        double rescueRate = totalNdr == 0 ? 0.0 : round((rescued * 100.0) / totalNdr);
        long totalRtoSavings = outcomes.stream().mapToLong(RescueOutcome::getEstimatedRtoAvoidedInr).sum();
        long totalCost = outcomes.stream().mapToLong(RescueOutcome::getEstimatedCostInr).sum();
        double costPerRescue = rescued == 0 ? 0.0 : round((double) totalCost / rescued);

        List<Long> sortedTimes = outcomes.stream().map(RescueOutcome::getResolutionSeconds).sorted().toList();
        long medianResolutionSec = sortedTimes.isEmpty() ? 0 : sortedTimes.get(sortedTimes.size() / 2);

        Map<String, Long> byReason = shipments.stream()
                .collect(Collectors.groupingBy(s -> s.getReasonCode().name(), Collectors.counting()));
        Map<String, Long> byLanguage = conversations.stream()
                .collect(Collectors.groupingBy(c -> c.getLanguage().getCode(), Collectors.counting()));
        Map<String, Long> byStatus = conversations.stream()
                .collect(Collectors.groupingBy(c -> c.getStatus().name(), Collectors.counting()));

        List<Map<String, Object>> brandBreakdown = shipments.stream()
                .collect(Collectors.groupingBy(Shipment::getBrand))
                .entrySet().stream()
                .map(entry -> {
                    String brand = entry.getKey();
                    List<Shipment> bs = entry.getValue();
                    long bTotal = bs.size();
                    long bRescued = bs.stream().filter(s ->
                            s.getShipmentStatus() == ShipmentStatus.OUT_FOR_REATTEMPT
                                    || s.getShipmentStatus() == ShipmentStatus.ADDRESS_UPDATED
                                    || s.getShipmentStatus() == ShipmentStatus.SWITCHED_TO_PREPAID
                                    || s.getShipmentStatus() == ShipmentStatus.DELIVERED).count();
                    long bRto = bs.stream().filter(s -> s.getShipmentStatus() == ShipmentStatus.RTO_CONFIRMED).count();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("brand", brand);
                    m.put("totalNdr", bTotal);
                    m.put("rescued", bRescued);
                    m.put("rtoConfirmed", bRto);
                    m.put("rescueRate", bTotal == 0 ? 0 : round(bRescued * 100.0 / bTotal));
                    return m;
                })
                .sorted(Comparator.comparing(m -> (String) m.get("brand")))
                .toList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalNdr", totalNdr);
        res.put("customersContacted", contacted);
        res.put("customersReached", reached);
        res.put("successfulReattempts", reattempts);
        res.put("rescuedShipments", rescued);
        res.put("rtoConfirmations", rtoConfirmed);
        res.put("escalatedConversations", escalated);
        res.put("optedOutConversations", optedOut);
        res.put("rescueRatePercent", rescueRate);
        res.put("medianResolutionSeconds", medianResolutionSec);
        res.put("estimatedCostPerRescueInr", costPerRescue);
        res.put("estimatedRtoSavingsInr", totalRtoSavings);
        res.put("reasonDistribution", byReason);
        res.put("languageDistribution", byLanguage);
        res.put("statusDistribution", byStatus);
        res.put("brandBreakdown", brandBreakdown);
        return res;
    }

    private double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
