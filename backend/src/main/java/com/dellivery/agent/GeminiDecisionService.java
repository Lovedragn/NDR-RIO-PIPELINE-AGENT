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
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("message", sanitizedMessage == null ? "" : sanitizedMessage);
        input.put("ndr_reason", ndrReason.name());
        input.put("current_language", currentLanguage.getCode());
        input.put("pending_action", pendingAction == null ? "NONE" : pendingAction);
        if (lastAssistantMessage != null && !lastAssistantMessage.isBlank()) {
            input.put("previous_assistant_question", lastAssistantMessage);
        }

        Map<String, Object> payload = Map.of(
                "model", props.decisionModel(),
                "input", input,
                "questions", List.of(
                        Map.of(
                                "id", "intent",
                                "type", "choice",
                                "prompt", "Classify customer intent for this failed COD delivery message. Never treat a courier complaint as order cancellation.",
                                "choices", List.of("RESCHEDULE", "ADDRESS_UPDATE", "SWITCH_TO_PREPAID",
                                        "REFUSE_DELIVERY", "ORDER_NOT_RECOGNIZED", "CONFIRM_PENDING",
                                        "EMOTIONAL_COMPLAINT", "OPEN_CONVERSATION", "NO_PROMISE", "REDIRECT",
                                        "REQUEST_HUMAN", "COMPLAINT_ABUSIVE", "CLARIFY_CONFLICT", "GENERAL_QUERY")
                        ),
                        Map.of(
                                "id", "sentiment",
                                "type", "choice",
                                "prompt", "Classify customer sentiment.",
                                "choices", List.of("CALM", "CONFUSED", "FRUSTRATED", "ANGRY", "ABUSIVE")
                        ),
                        Map.of(
                                "id", "urgency",
                                "type", "choice",
                                "prompt", "Classify urgency of the customer situation.",
                                "choices", List.of("LOW", "MEDIUM", "HIGH")
                        ),
                        Map.of(
                                "id", "customer_agreed",
                                "type", "noul",
                                "prompt", "Did the customer explicitly agree or confirm the proposed delivery action?"
                        ),
                        Map.of(
                                "id", "ambiguous",
                                "type", "noul",
                                "prompt", "Is the customer message ambiguous, conflicting, or lacking enough context?"
                        ),
                        Map.of(
                                "id", "needs_generative_ai",
                                "type", "noul",
                                "prompt", "Does this message need an empathetic, context-aware generative reply instead of a template?"
                        ),
                        Map.of(
                                "id", "human_handover",
                                "type", "noul",
                                "prompt", "Should this conversation immediately escalate to a human operations agent?"
                        )
                )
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
        double intentConfidence = intentProbs.getOrDefault(intent, answers.path("intent").path("probability").asDouble(0.8));

        Map<String, Double> sentimentProbs = extractProbs(answers.path("sentiment").path("probabilities"));
        String sentiment = answers.path("sentiment").path("choice").asText("CALM");
        String urgency = answers.path("urgency").path("choice").asText("LOW");

        boolean agreed = answers.path("customer_agreed").path("value").asBoolean(false);
        boolean ambiguous = answers.path("ambiguous").path("value").asBoolean(false);
        boolean needsGen = answers.path("needs_generative_ai").path("value").asBoolean(false);
        boolean handover = answers.path("human_handover").path("value").asBoolean(false);
        double escalationScore = answers.path("human_handover").path("probability").asDouble(handover ? 0.9 : 0.1);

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

    private Map<String, Double> extractProbs(JsonNode node) {
        Map<String, Double> map = new HashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(entry -> map.put(entry.getKey(), entry.getValue().asDouble(0.0)));
        }
        return map;
    }
}
