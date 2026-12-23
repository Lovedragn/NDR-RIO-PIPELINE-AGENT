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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Primary System One classifier backed by Gemini Decision 2 (`gemini-decision-2`)
 * with Resilience4j circuit breaker falling back to FallbackDecisionService (ADR-0002).
 * Only ever sends PII-scrubbed text.
 */
@Primary
@Service
public class GeminiDecisionService implements DecisionClassifier {

    private static final Logger log = LoggerFactory.getLogger(GeminiDecisionService.class);

    private final AppProperties.Gemini props;
    private final FallbackDecisionService fallback;
    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;

    public GeminiDecisionService(AppProperties properties,
                                 FallbackDecisionService fallback,
                                 RestClient.Builder builder) {
        this.props = properties.gemini();
        this.fallback = fallback;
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
        if (!props.isLiveConfigured()) {
            return fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction);
        }

        try {
            return circuitBreaker.executeSupplier(() -> callDecisionApi(sanitizedMessage, currentLanguage, ndrReason, pendingAction));
        } catch (RuntimeException ex) {
            log.warn("Gemini Decision 2 unavailable ({}), routing via fallback rules.", ex.getMessage());
            return fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction);
        }
    }

    private DecisionResult callDecisionApi(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason, String pendingAction) {
        Map<String, Object> payload = Map.of(
                "model", props.decisionModel(),
                "input", Map.of(
                        "message", sanitizedMessage,
                        "ndr_reason", ndrReason.name(),
                        "current_language", currentLanguage.getCode(),
                        "pending_action", pendingAction == null ? "NONE" : pendingAction
                ),
                "questions", List.of(
                        Map.of(
                                "id", "intent",
                                "type", "choice",
                                "prompt", "Classify customer intent for this failed COD delivery message.",
                                "choices", List.of("RESCHEDULE", "ADDRESS_UPDATE", "SWITCH_TO_PREPAID",
                                        "REFUSE_DELIVERY", "ORDER_NOT_RECOGNIZED", "CONFIRM_PENDING",
                                        "REQUEST_HUMAN", "COMPLAINT_ABUSIVE", "GENERAL_QUERY")
                        ),
                        Map.of(
                                "id", "sentiment",
                                "type", "choice",
                                "prompt", "Classify customer sentiment.",
                                "choices", List.of("CALM", "CONFUSED", "FRUSTRATED", "ANGRY", "ABUSIVE")
                        ),
                        Map.of(
                                "id", "customer_agreed",
                                "type", "noul",
                                "prompt", "Did the customer explicitly agree or confirm the proposed delivery action?"
                        ),
                        Map.of(
                                "id", "human_handover",
                                "type", "noul",
                                "prompt", "Should this conversation immediately escalate to a human operations agent?"
                        )
                )
        );

        JsonNode root = restClient.post()
                .uri(props.decisionUrl() + "?key=" + props.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(JsonNode.class);

        if (root == null || !root.has("answers")) {
            return fallback.classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction);
        }

        JsonNode answers = root.path("answers");
        Map<String, Double> intentProbs = extractProbs(answers.path("intent").path("probabilities"));
        String intent = answers.path("intent").path("choice").asText("GENERAL_QUERY");
        double intentConfidence = intentProbs.getOrDefault(intent, answers.path("intent").path("probability").asDouble(0.8));

        Map<String, Double> sentimentProbs = extractProbs(answers.path("sentiment").path("probabilities"));
        String sentiment = answers.path("sentiment").path("choice").asText("CALM");

        boolean agreed = answers.path("customer_agreed").path("value").asBoolean(false);
        boolean handover = answers.path("human_handover").path("value").asBoolean(false);
        double escalationScore = answers.path("human_handover").path("probability").asDouble(handover ? 0.9 : 0.1);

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
                "GEMINI_DECISION_2"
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
