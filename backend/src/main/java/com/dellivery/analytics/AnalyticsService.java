package com.dellivery.analytics;

import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Language;
import com.dellivery.rescue.RescueOutcomeRepository;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.shipment.ShipmentStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Computes factual NDR rescue analytics via parameterized SQL/JPQL aggregations.
 * Never loads full tables into Java memory and never delegates statistics to AI models.
 */
@Service
public class AnalyticsService {

    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final RescueOutcomeRepository outcomeRepository;

    public AnalyticsService(ShipmentRepository shipmentRepository,
                            ConversationRepository conversationRepository,
                            RescueOutcomeRepository outcomeRepository) {
        this.shipmentRepository = shipmentRepository;
        this.conversationRepository = conversationRepository;
        this.outcomeRepository = outcomeRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        long totalNdr = shipmentRepository.count();
        long contacted = conversationRepository.countByLastOutboundAtIsNotNull();
        long reached = conversationRepository.countByLastCustomerReplyAtIsNotNull();
        long rescued = outcomeRepository.countByRescuedTrue();
        long rtoConfirmed = shipmentRepository.countByShipmentStatus(ShipmentStatus.RTO_CONFIRMED);
        long escalated = conversationRepository.countByStatus(ConversationStatus.ESCALATED);
        long optedOut = conversationRepository.countByStatus(ConversationStatus.OPTED_OUT);
        long reattempts = shipmentRepository.countByShipmentStatus(ShipmentStatus.OUT_FOR_REATTEMPT);
        long addressCorrections = shipmentRepository.countByShipmentStatus(ShipmentStatus.ADDRESS_UPDATED);
        long prepaidConversions = shipmentRepository.countByShipmentStatus(ShipmentStatus.SWITCHED_TO_PREPAID);

        double rescueRate = totalNdr == 0 ? 0.0 : round((rescued * 100.0) / totalNdr);
        long totalRtoSavings = outcomeRepository.sumEstimatedRtoAvoidedInr();
        long totalCost = outcomeRepository.sumEstimatedCostInr();
        double costPerRescue = rescued == 0 ? 0.0 : round((double) totalCost / rescued);
        double avgResolutionSec = round(outcomeRepository.avgResolutionSeconds());

        List<Long> sortedTimes = outcomeRepository.findAllResolutionSecondsSorted();
        long medianResolutionSec = sortedTimes.isEmpty() ? 0 : sortedTimes.get(sortedTimes.size() / 2);

        Map<String, Long> byReason = new LinkedHashMap<>();
        for (Object[] row : shipmentRepository.countGroupedByReason()) {
            byReason.put(((NdrReason) row[0]).name(), ((Number) row[1]).longValue());
        }

        Map<String, Long> byLanguage = new LinkedHashMap<>();
        for (Object[] row : conversationRepository.countGroupedByLanguage()) {
            byLanguage.put(((Language) row[0]).getCode(), ((Number) row[1]).longValue());
        }

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Object[] row : conversationRepository.countGroupedByStatus()) {
            byStatus.put(((ConversationStatus) row[0]).name(), ((Number) row[1]).longValue());
        }

        List<Map<String, Object>> brandBreakdown = new ArrayList<>();
        for (Object[] row : shipmentRepository.brandBreakdown()) {
            String brand = (String) row[0];
            long bTotal = ((Number) row[1]).longValue();
            long bRescued = row[2] != null ? ((Number) row[2]).longValue() : 0L;
            long bRto = row[3] != null ? ((Number) row[3]).longValue() : 0L;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("brand", brand);
            m.put("totalNdr", bTotal);
            m.put("rescued", bRescued);
            m.put("rtoConfirmed", bRto);
            m.put("rescueRate", bTotal == 0 ? 0.0 : round(bRescued * 100.0 / bTotal));
            brandBreakdown.add(m);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalNdr", totalNdr);
        res.put("customersContacted", contacted);
        res.put("customersReached", reached);
        res.put("successfulReattempts", reattempts);
        res.put("addressCorrections", addressCorrections);
        res.put("prepaidConversions", prepaidConversions);
        res.put("rescuedShipments", rescued);
        res.put("rtoConfirmations", rtoConfirmed);
        res.put("escalatedConversations", escalated);
        res.put("optedOutConversations", optedOut);
        res.put("rescueRatePercent", rescueRate);
        res.put("avgResolutionSeconds", avgResolutionSec);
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
