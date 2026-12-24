package com.dellivery.common;

import com.dellivery.auth.AppUser;
import com.dellivery.auth.AppUserRepository;
import com.dellivery.auth.UserRole;
import com.dellivery.config.AppProperties;
import com.dellivery.conversation.*;
import com.dellivery.rescue.RescueOutcome;
import com.dellivery.rescue.RescueOutcomeRepository;
import com.dellivery.shipment.*;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Component
public class SeedDataLoader implements CommandLineRunner {

    private final AppProperties properties;
    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final BrandConfigRepository brandConfigRepository;
    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final RescueOutcomeRepository outcomeRepository;
    private final TimelineService timelineService;

    public SeedDataLoader(AppProperties properties,
                          AppUserRepository userRepository,
                          PasswordEncoder passwordEncoder,
                          BrandConfigRepository brandConfigRepository,
                          ShipmentRepository shipmentRepository,
                          ConversationRepository conversationRepository,
                          MessageRepository messageRepository,
                          RescueOutcomeRepository outcomeRepository,
                          TimelineService timelineService) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.brandConfigRepository = brandConfigRepository;
        this.shipmentRepository = shipmentRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.outcomeRepository = outcomeRepository;
        this.timelineService = timelineService;
    }

    @Override
    @Transactional
    public void run(String... args) {
        seedUsers();
        seedBrands();
        if (properties.rescue().seedDemoData() && shipmentRepository.count() == 0) {
            seedDemoShipments();
        }
    }

    private void seedUsers() {
        var seed = properties.seed();
        if (userRepository.findByEmailIgnoreCase(seed.adminEmail()).isEmpty()) {
            userRepository.save(new AppUser(
                    seed.adminEmail(),
                    passwordEncoder.encode(seed.adminPassword()),
                    "Ops Lead Admin",
                    UserRole.ADMIN));
        }
        if (userRepository.findByEmailIgnoreCase(seed.agentEmail()).isEmpty()) {
            userRepository.save(new AppUser(
                    seed.agentEmail(),
                    passwordEncoder.encode(seed.agentPassword()),
                    "Priya Nair",
                    UserRole.OPS_AGENT));
        }
    }

    private void seedBrands() {
        if (brandConfigRepository.count() > 0) return;
        brandConfigRepository.save(new BrandConfig("KalaWear", "en,hi,ta", 120, 1, true));
        brandConfigRepository.save(new BrandConfig("VedaGlow", "en,hi", 180, 1, true));
        brandConfigRepository.save(new BrandConfig("ByteCart", "en,ta,hi", 150, 1, true));
        brandConfigRepository.save(new BrandConfig("HomeNest", "en,hi,ta", 240, 1, false));
    }

    private void seedDemoShipments() {
        Instant now = Instant.now();

        // 1. COD_NOT_READY (en)
        createSeedCase("DLV100001", "NDR-9001", "Plum", "Vikram Yadav", "******2443", "500054", "Hyderabad",
                NdrReason.COD_NOT_READY, new BigDecimal("899"), Language.EN,
                ConversationStatus.WAITING_FOR_CUSTOMER, ShipmentStatus.NDR_OPEN, null, null, null,
                now.minus(3, ChronoUnit.HOURS), "RESCHEDULE",
                "Hi! Delivery for your COD shipment (DLV100001) couldn't be completed because cash wasn't ready. Would you like to switch to online (prepaid) payment, or reattempt COD delivery tomorrow evening?");

        // 2. ADDRESS_ISSUE (ta)
        createSeedCase("DLV100002", "NDR-9002", "Bombay Shaving Co", "Sneha Iyer", "******7310", "600040", "Chennai",
                NdrReason.ADDRESS_ISSUE, new BigDecimal("799"), Language.TA,
                ConversationStatus.COLLECTING_DETAILS, ShipmentStatus.NDR_OPEN, "ADDRESS_UPDATE", "CALM", 0.11,
                now.minus(2, ChronoUnit.HOURS), "ADDRESS_UPDATE",
                "உங்கள் பாதுகாப்புக்காக சாட்டில் முகவரியை எழுத வேண்டாம். கீழே உள்ள பாதுகாப்பான முகவரி படிவத்தில் வீட்டு எண், தெரு, அடையாளம், நகரம் மற்றும் பின்கோடை நிரப்பவும்.");

        // 3. Escalated angry customer (en, CUSTOMER_NOT_REACHABLE)
        Conversation c3 = createSeedCase("DLV100003", "NDR-9003", "boAt", "Rohan Sharma", "******9154", "110048", "Delhi NCR",
                NdrReason.CUSTOMER_NOT_REACHABLE, new BigDecimal("1199"), Language.EN,
                ConversationStatus.ESCALATED, ShipmentStatus.ESCALATED, "REQUEST_HUMAN", "ANGRY", 0.94,
                now.minus(5, ChronoUnit.HOURS), null,
                "I have called you ten times! Why haven't you delivered?");
        c3.setAiPaused(true);
        c3.setLastAction("ESCALATED_TO_HUMAN");
        conversationRepository.save(c3);
        messageRepository.save(new Message(c3, MessageSender.AI_AGENT,
                "I'm sorry for the trouble you've experienced. I'm handing this conversation directly to a human support agent right now.", false, ""));
        timelineService.record(c3.getShipment(), ShipmentEventType.ESCALATED_HUMAN, "Angry sentiment detected (0.94); paused AI for human desk.");

        // 4. Resolved reschedule (hi, FUTURE_DELIVERY_REQUESTED)
        Conversation c4 = createSeedCase("DLV100004", "NDR-9004", "Sugar Cosmetics", "Karthik Sharma", "******1895", "400044", "Mumbai",
                NdrReason.FUTURE_DELIVERY_REQUESTED, new BigDecimal("799"), Language.HI,
                ConversationStatus.RESOLVED, ShipmentStatus.OUT_FOR_REATTEMPT, "RESCHEDULE", "CALM", 0.05,
                now.minus(6, ChronoUnit.HOURS), null,
                "Haan ji, kal shaam bhej do please.");
        LocalDate nextValid = nextValidIstDate();
        c4.getShipment().setScheduledDate(nextValid);
        c4.getShipment().setScheduledSlot("evening");
        shipmentRepository.save(c4.getShipment());
        outcomeRepository.save(new RescueOutcome(c4.getShipment(), c4, "RESCHEDULED_REATTEMPT", true, 420, 12, 175));
        timelineService.record(c4.getShipment(), ShipmentEventType.REATTEMPT_SCHEDULED, "Reattempt confirmed for tomorrow evening.");

        // 5. Resolved prepaid switch (hi, COD_NOT_READY)
        Conversation c5 = createSeedCase("DLV100005", "NDR-9005", "Snitch", "Pooja Verma", "******6642", "411001", "Pune",
                NdrReason.COD_NOT_READY, new BigDecimal("949"), Language.HI,
                ConversationStatus.RESOLVED, ShipmentStatus.SWITCHED_TO_PREPAID, "SWITCH_TO_PREPAID", "CALM", 0.07,
                now.minus(8, ChronoUnit.HOURS), null,
                "मेरे पास अभी कैश नहीं है, ऑनलाइन पेमेंट कर दूं?");
        c5.getShipment().setPaymentMode(PaymentMode.PREPAID);
        shipmentRepository.save(c5.getShipment());
        outcomeRepository.save(new RescueOutcome(c5.getShipment(), c5, "PREPAID_CONVERSION", true, 310, 12, 175));
        timelineService.record(c5.getShipment(), ShipmentEventType.PAYMENT_SWITCHED_PREPAID, "Payment mode switched to PREPAID.");

        // 6. RTO confirmed (en, CUSTOMER_REFUSED)
        Conversation c6 = createSeedCase("DLV100006", "NDR-9006", "Wakefit", "Pooja Iyer", "******9243", "500037", "Hyderabad",
                NdrReason.CUSTOMER_REFUSED, new BigDecimal("1499"), Language.EN,
                ConversationStatus.RESOLVED, ShipmentStatus.RTO_CONFIRMED, "REFUSE_DELIVERY", "CALM", 0.22,
                now.minus(10, ChronoUnit.HOURS), null,
                "Yes, please cancel and return it to the seller.");
        outcomeRepository.save(new RescueOutcome(c6.getShipment(), c6, "RTO_CONFIRMED", false, 540, 12, 0));
        timelineService.record(c6.getShipment(), ShipmentEventType.RTO_CONFIRMED, "Customer confirmed refusal; RTO initiated.");

        // 7. Opted out (ta, CUSTOMER_NOT_REACHABLE)
        Conversation c7 = createSeedCase("DLV100007", "NDR-9007", "Bombay Shaving Co", "Pooja Sharma", "******9125", "600096", "Chennai",
                NdrReason.CUSTOMER_NOT_REACHABLE, new BigDecimal("949"), Language.TA,
                ConversationStatus.OPTED_OUT, ShipmentStatus.OPTED_OUT, null, "FRUSTRATED", 0.50,
                now.minus(4, ChronoUnit.HOURS), null,
                "STOP");
        c7.setAiPaused(true);
        conversationRepository.save(c7);
        outcomeRepository.save(new RescueOutcome(c7.getShipment(), c7, "OPTED_OUT", false, 15, 0, 0));
        timelineService.record(c7.getShipment(), ShipmentEventType.OPT_OUT_ENFORCED, "STOP detected locally; synced to TMS.");

        // 8. Fresh CUSTOMER_REFUSED thread (null preferred_language -> en)
        createSeedCase("DLV100008", "NDR-9008", "The Souled Store", "Ganesh Sharma", "******1033", "400027", "Mumbai",
                NdrReason.CUSTOMER_REFUSED, new BigDecimal("1649"), Language.fromCode(null),
                ConversationStatus.WAITING_FOR_CUSTOMER, ShipmentStatus.NDR_OPEN, null, null, null,
                now.minus(1, ChronoUnit.HOURS), null,
                "Hi! Your shipment (DLV100008) was marked as refused at delivery. Could you confirm if you'd like to return it to the seller (RTO), reschedule delivery, or if you didn't place this order?");
    }

    private Conversation createSeedCase(String awb, String ndrId, String brand, String customer,
                                          String phoneMasked, String pincode, String city,
                                          NdrReason reason, BigDecimal codAmount, Language lang,
                                          ConversationStatus status, ShipmentStatus shipStatus,
                                          String intent, String sentiment, Double escalation,
                                          Instant attemptedAt, String pendingAction, String sampleMsg) {
        Shipment s = shipmentRepository.save(new Shipment(
                awb, ndrId, brand, customer, phoneMasked, pincode, city,
                reason, PaymentMode.COD, codAmount, attemptedAt));
        s.setShipmentStatus(shipStatus);
        s = shipmentRepository.save(s);

        Conversation c = new Conversation("CONV-" + awb, s, lang);
        c.setStatus(status);
        c.setCurrentIntent(intent);
        c.setLastSentiment(sentiment);
        c.setLastEscalationScore(escalation);
        c.setLastIntentConfidence(intent != null ? 0.90 : null);
        c.setLastDecisionSource(intent != null ? "FALLBACK_RULES" : null);
        c.setPendingActionType(pendingAction);
        if ("RESCHEDULE".equals(pendingAction)) {
            c.setPendingDate(nextValidIstDate());
            c.setPendingSlot("evening");
        }
        c.setLastOutboundAt(attemptedAt.plus(10, ChronoUnit.MINUTES));
        if (status != ConversationStatus.WAITING_FOR_CUSTOMER) {
            c.setLastCustomerReplyAt(attemptedAt.plus(18, ChronoUnit.MINUTES));
        }
        c = conversationRepository.save(c);

        MessageSender sender = (status == ConversationStatus.WAITING_FOR_CUSTOMER
                || status == ConversationStatus.COLLECTING_DETAILS)
                ? MessageSender.AI_AGENT : MessageSender.CUSTOMER;
        messageRepository.save(new Message(c, sender, sampleMsg, false, ""));
        timelineService.record(s, ShipmentEventType.NDR_INGESTED, "NDR ingested for " + brand + " (" + reason + ").");
        return c;
    }

    private LocalDate nextValidIstDate() {
        LocalDate candidate = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1);
        return candidate.getDayOfWeek() == DayOfWeek.SUNDAY ? candidate.plusDays(1) : candidate;
    }
}
