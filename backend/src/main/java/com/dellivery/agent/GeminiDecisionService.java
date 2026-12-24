package com.dellivery.agent;

import com.dellivery.config.AppProperties;
import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.*;

/**
 * Primary System One classifier backed by Gemini Decision 2 (`gemini-decision-2`)
 * with Resilience4j circuit breaker falling back to FallbackDecisionService (ADR-0002).
 * Only ever sends PII-scrubbed text plus concise context (never phone or address).
 */
@Primary
@Service
public class GeminiDecisionService implements DecisionClassifier {

    private static final Logger log = LoggerFactory.getLogger(GeminiDecisionService.class);
    private static final double CONFIDENCE_THRESHOLD = 0.70;

    private final AppProperties.Gemini props;
    private final FallbackDecisionService fallback;
    private final RoutingMetricsService metrics;
    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;

    public GeminiDecisionService(AppProperties properties,
                                 FallbackDecisionService fallback,
                                 RoutingMetricsService metrics,
                                 RestClient.Builder builder) {
        this.props = properties.gemini();
        this.fallback = fallback;
        this.metrics = metrics;
        this.restClient = builder.build();

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .minimumNumberOfCalls(4)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build();
        this.circuitBreaker = CircuitBreaker.of("geminiDecision2", cbConfig);
    }

    @Override
    public DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason, String pendingAction) {
        return classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction, null);
    }

    @Override
    public DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason,
                                   String pendingAction, String lastAssistantMessage) {
        if (!props.isLiveConfigured()) {
            return fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction, lastAssistantMessage);
        }

        try {
            return circuitBreaker.executeSupplier(() ->
                    callDecisionApi(sanitizedMessage, currentLanguage, ndrReason, pendingAction, lastAssistantMessage));
        } catch (RuntimeException ex) {
            metrics.recordAiFailure();
            log.warn("Gemini Decision 2 unavailable ({}), routing safely via fallback rules.", ex.getMessage());
            DecisionResult fb = fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction, lastAssistantMessage);
            return fb.withSource("FALLBACK_AFTER_API_ERROR");
        }
    }

    private DecisionResult callDecisionApi(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason,
                                           String pendingAction, String lastAssistantMessage) {
        StringBuilder inputBuilder = new StringBuilder();
        inputBuilder.append("ndr_reason: ").append(ndrReason.name()).append('\n');
        inputBuilder.append("current_language: ").append(currentLanguage.getCode()).append('\n');
        inputBuilder.append("pending_action: ").append(pendingAction == null ? "NONE" : pendingAction).append('\n');
        if (lastAssistantMessage != null && !lastAssistantMessage.isBlank()) {
            inputBuilder.append("previous_assistant_question: ").append(lastAssistantMessage).append('\n');
        }
        inputBuilder.append("customer_message: ").append(sanitizedMessage == null ? "" : sanitizedMessage);

        Map<String, String> intentCriteria = new LinkedHashMap<>();
        intentCriteria.put("RESCHEDULE", "Customer wants to pick or change a delivery date or time slot (morning, afternoon, evening).");
        intentCriteria.put("ADDRESS_UPDATE", "Customer says address is wrong/incomplete or wants to update delivery address or landmark.");
        intentCriteria.put("SWITCH_TO_PREPAID", "Customer wants to pay online/UPI/prepaid or does not have cash.");
        intentCriteria.put("REFUSE_DELIVERY", "Customer clearly wants to refuse/cancel/return the shipment (not a complaint about rider delay).");
        intentCriteria.put("ORDER_NOT_RECOGNIZED", "Customer says they never ordered this item.");
        intentCriteria.put("CONFIRM_PENDING", "Customer positively confirms (ok/yes/go on/haan/sari) the pending_action already proposed.");
        intentCriteria.put("EMOTIONAL_COMPLAINT", "Frustrated/urgent complaint about courier/delay/occasion; do not treat as cancellation.");
        intentCriteria.put("OPEN_CONVERSATION", "Greeting, identity question, follow-up question about prior turns, or polite decline.");
        intentCriteria.put("NO_PROMISE", "Customer demands discount, refund, cashback, waiver, or free delivery.");
        intentCriteria.put("REDIRECT", "Off-topic message unrelated to this delivery.");
        intentCriteria.put("REQUEST_HUMAN", "Customer asks to talk/call/connect to a human agent, customer care, support, or manager.");
        intentCriteria.put("COMPLAINT_ABUSIVE", "Abusive, insulting, or threatening language.");
        intentCriteria.put("CLARIFY_CONFLICT", "Conflicting intents in same message (e.g., deliver tomorrow AND cancel it).");
        intentCriteria.put("GENERAL_QUERY", "Unclear or low-context message needing clarification.");

        Map<String, String> sentimentCriteria = new LinkedHashMap<>();
        sentimentCriteria.put("CALM", "Polite, neutral, or matter-of-fact.");
        sentimentCriteria.put("CONFUSED", "Unsure, asking what happened, or conflicting.");
        sentimentCriteria.put("FRUSTRATED", "Annoyed or stressed about delivery.");
        sentimentCriteria.put("ANGRY", "Strong anger or demanding escalation.");
        sentimentCriteria.put("ABUSIVE", "Insults, profanity, or threats.");

        Map<String, String> urgencyCriteria = new LinkedHashMap<>();
        urgencyCriteria.put("LOW", "Routine reply, no time pressure.");
        urgencyCriteria.put("MEDIUM", "Customer wants delivery soon or is waiting.");
        urgencyCriteria.put("HIGH", "Urgent need, special occasion, medicine, travel, or repeated failure.");

        Map<String, Object> questions = new LinkedHashMap<>();
        questions.put("intent", Map.of(
                "type", "choice",
                "instructions", "Classify customer intent for this failed COD delivery message. Never treat a courier complaint as order cancellation.",
                "criteria", intentCriteria
        ));
        questions.put("sentiment", Map.of(
                "type", "choice",
                "instructions", "Classify customer sentiment.",
                "criteria", sentimentCriteria
        ));
        questions.put("urgency", Map.of(
                "type", "choice",
                "instructions", "Classify urgency of the customer situation.",
                "criteria", urgencyCriteria
        ));
        questions.put("customer_agreed", Map.of(
                "type", "noul",
                "instructions", "Did the customer positively agree or say ok/yes/go on/proceed to the pending delivery action?"
        ));
        questions.put("ambiguous", Map.of(
                "type", "noul",
                "instructions", "Is the customer message ambiguous, conflicting, or lacking enough context?"
        ));
        questions.put("needs_generative_ai", Map.of(
                "type", "noul",
                "instructions", "Does this message need an empathetic, context-aware generative reply instead of a template?"
        ));
        questions.put("human_handover", Map.of(
                "type", "noul",
                "instructions", "Should this conversation immediately escalate to a human operations agent?"
        ));

        Map<String, Object> payload = Map.of(
                "model", props.decisionModel(),
                "input", inputBuilder.toString(),
                "questions", questions
        );

        JsonNode root = restClient.post()
                .uri(props.decisionUrl())
                .header("x-goog-api-key", props.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(JsonNode.class);

        if (root == null || !root.has("answers")) {
            metrics.recordAiFailure();
            return fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction, lastAssistantMessage)
                    .withSource("FALLBACK_EMPTY_RESPONSE");
        }

        JsonNode answers = root.path("answers");
        Map<String, Double> intentProbs = extractProbs(answers.path("intent").path("probabilities"));
        String intent = answers.path("intent").path("choice").asText("GENERAL_QUERY");
        double intentConfidence = intentProbs.getOrDefault(intent,
                answers.path("intent").path("confidence").asDouble(
                        answers.path("intent").path("probability").asDouble(0.8)));

        Map<String, Double> sentimentProbs = extractProbs(answers.path("sentiment").path("probabilities"));
        String sentiment = answers.path("sentiment").path("choice").asText("CALM");
        String urgency = answers.path("urgency").path("choice").asText("LOW");

        double agreedProb = readNoul(answers.path("customer_agreed"));
        double ambiguousProb = readNoul(answers.path("ambiguous"));
        double needsGenProb = readNoul(answers.path("needs_generative_ai"));
        double handoverProb = readNoul(answers.path("human_handover"));

        boolean agreed = agreedProb >= 0.5;
        boolean ambiguous = ambiguousProb >= 0.5;
        boolean needsGen = needsGenProb >= 0.5;
        boolean handover = handoverProb >= 0.5;
        double escalationScore = handoverProb;

        boolean lowConfidence = intentConfidence < CONFIDENCE_THRESHOLD;
        boolean routeToGenerative = needsGen || ambiguous || lowConfidence
                || "OPEN_CONVERSATION".equals(intent)
                || "EMOTIONAL_COMPLAINT".equals(intent)
                || "CLARIFY_CONFLICT".equals(intent)
                || "FRUSTRATED".equals(sentiment)
                || "ANGRY".equals(sentiment);

        List<String> emotions = new ArrayList<>();
        if ("FRUSTRATED".equals(sentiment) || "ANGRY".equals(sentiment)) emotions.add("FRUSTRATION");
        if ("HIGH".equals(urgency)) emotions.add("URGENCY");
        if ("CONFUSED".equals(sentiment)) emotions.add("CONFUSION");

        String reason = routeToGenerative
                ? (lowConfidence ? "Low Decision 2 confidence (" + Math.round(intentConfidence * 100) + "%); escalated to generative AI"
                : ambiguous ? "Ambiguous message; escalated to generative AI for clarification"
                : "Complex/emotional message routed to generative AI")
                : "Confident Decision 2 classification";

        Language detectedLang = fallback.detectLanguage(sanitizedMessage, currentLanguage);
        return new DecisionResult(
                intent,
                intentConfidence,
                intentProbs.isEmpty() ? Map.of(intent, intentConfidence) : intentProbs,
                sentiment,
                sentimentProbs.isEmpty() ? Map.of(sentiment, 0.85) : sentimentProbs,
                agreed,
                handover,
                escalationScore,
                detectedLang,
                "GEMINI_DECISION_2",
                emotions,
                urgency,
                ambiguous,
                routeToGenerative,
                reason,
                routeToGenerative ? RoutingMethod.GENERATIVE_MODEL : RoutingMethod.DECISION_MODEL
        );
    }

    private double readNoul(JsonNode answerNode) {
        if (answerNode == null || answerNode.isMissingNode() || answerNode.isNull()) {
            return 0.0;
        }
        if (answerNode.has("noul") && answerNode.get("noul").isNumber()) {
            return answerNode.get("noul").asDouble(0.0);
        }
        if (answerNode.has("probability") && answerNode.get("probability").isNumber()) {
            return answerNode.get("probability").asDouble(0.0);
        }
        return answerNode.path("value").asBoolean(false) ? 1.0 : 0.0;
    }

    private Map<String, Double> extractProbs(JsonNode node) {
        Map<String, Double> map = new HashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(entry -> map.put(entry.getKey(), entry.getValue().asDouble(0.0)));
        }
        return map;
    }
}
