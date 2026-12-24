package com.dellivery.rescue;

import com.dellivery.agent.GeminiConversationService;
import com.dellivery.config.AppProperties;
import com.dellivery.conversation.*;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Deterministic Java scheduler for Scenario 9 (no customer response):
 * sends one reminder after delay, then escalates to human handover.
 * Never calls AI models repeatedly while waiting.
 */
@Service
public class ReminderScheduler {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final GeminiConversationService conversationService;
    private final DeliveryDateValidator dateValidator;
    private final TimelineService timelineService;
    private final AppProperties.Rescue props;

    public ReminderScheduler(ConversationRepository conversationRepository,
                             MessageRepository messageRepository,
                             GeminiConversationService conversationService,
                             DeliveryDateValidator dateValidator,
                             TimelineService timelineService,
                             AppProperties properties) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.conversationService = conversationService;
        this.dateValidator = dateValidator;
        this.timelineService = timelineService;
        this.props = properties.rescue();
    }

    @Scheduled(fixedDelay = 300_000)
    @Transactional
    public void processStaleConversations() {
        List<Conversation> waiting = conversationRepository.findByStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
        Instant cutoff = Instant.now().minus(props.reminderDelayMinutes(), ChronoUnit.MINUTES);

        for (Conversation conv : waiting) {
            if (conv.isAiPaused() || conv.getLastOutboundAt() == null) continue;
            if (conv.getLastOutboundAt().isAfter(cutoff)) continue;
            if (conv.getLastCustomerReplyAt() != null && conv.getLastCustomerReplyAt().isAfter(conv.getLastOutboundAt())) {
                continue;
            }

            if (conv.getRemindersSent() < props.maxReminders()) {
                LocalDate date = conv.getPendingDate() != null
                        ? conv.getPendingDate()
                        : dateValidator.nextValidDate(LocalDate.now().plusDays(1));
                String text = conversationService.templateReply(
                        conv.getLanguage(), "REMINDER", conv.getShipment().getAwb(), date, "evening");
                messageRepository.save(new Message(conv, MessageSender.AI_AGENT, text, false, ""));
                conv.setRemindersSent(conv.getRemindersSent() + 1);
                conv.setLastOutboundAt(Instant.now());
                conv.setLastAction("REMINDER_SENT");
                conversationRepository.save(conv);
                timelineService.record(conv.getShipment(), ShipmentEventType.OUTBOUND_REMINDER,
                        "Automated reminder #" + conv.getRemindersSent() + " sent (no AI call).");
            } else {
                conv.setStatus(ConversationStatus.ESCALATED);
                conv.setAiPaused(true);
                conv.setLastAction("NO_RESPONSE_ESCALATED");
                conversationRepository.save(conv);
                timelineService.record(conv.getShipment(), ShipmentEventType.ESCALATED_HUMAN,
                        "No customer response after reminder; handed over to human desk.");
            }
        }
    }
}
