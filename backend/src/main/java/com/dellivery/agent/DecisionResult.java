package com.dellivery.agent;

import com.dellivery.conversation.Language;

import java.util.List;
import java.util.Map;

/**
 * Structured output contract of System One (Decision Classifier).
 * Contains typed probabilities and routing signals rather than conversational prose.
 */
public record DecisionResult(
        String intent,
        double intentConfidence,
        Map<String, Double> intentProbabilities,
        String sentiment,
        Map<String, Double> sentimentProbabilities,
        boolean customerAgreed,
        boolean requiresHumanHandover,
        double escalationScore,
        Language detectedLanguage,
        String source,
        List<String> emotionSignals,
        String urgency,
        boolean ambiguous,
        boolean needsGenerativeAi,
        String routingReason,
        RoutingMethod processingMethod
) {
    /** Backwards-compatible constructor for callers not passing extended hybrid fields. */
    public DecisionResult(
            String intent,
            double intentConfidence,
            Map<String, Double> intentProbabilities,
            String sentiment,
            Map<String, Double> sentimentProbabilities,
            boolean customerAgreed,
            boolean requiresHumanHandover,
            double escalationScore,
            Language detectedLanguage,
            String source
    ) {
        this(intent, intentConfidence, intentProbabilities, sentiment, sentimentProbabilities,
                customerAgreed, requiresHumanHandover, escalationScore, detectedLanguage, source,
                List.of(), "LOW", false, false, "Standard structured classification",
                "JAVA_RULE".equals(source) ? RoutingMethod.JAVA_RULE : RoutingMethod.DECISION_MODEL);
    }

    public DecisionResult withRouting(RoutingMethod method, String reason, boolean needsGen) {
        return new DecisionResult(
                intent, intentConfidence, intentProbabilities, sentiment, sentimentProbabilities,
                customerAgreed, requiresHumanHandover, escalationScore, detectedLanguage, source,
                emotionSignals, urgency, ambiguous, needsGen, reason, method
        );
    }

    public DecisionResult withSource(String newSource) {
        return new DecisionResult(
                intent, intentConfidence, intentProbabilities, sentiment, sentimentProbabilities,
                customerAgreed, requiresHumanHandover, escalationScore, detectedLanguage, newSource,
                emotionSignals, urgency, ambiguous, needsGenerativeAi, routingReason, processingMethod
        );
    }

    public static DecisionResult javaRule(String intent, String sentiment, boolean agreed,
                                          boolean handover, double escalationScore,
                                          Language lang, String routingReason) {
        return new DecisionResult(
                intent, 1.0, Map.of(intent, 1.0), sentiment, Map.of(sentiment, 1.0),
                agreed, handover, round(escalationScore), lang, "JAVA_RULE",
                List.of(), handover ? "HIGH" : "LOW", false, false,
                routingReason, RoutingMethod.JAVA_RULE
        );
    }

    public static DecisionResult fallback(String intent, String sentiment, boolean agreed,
                                          boolean handover, double escalationScore, Language lang, String source) {
        double ic = 0.84;
        return new DecisionResult(
                intent,
                ic,
                Map.of(intent, ic, "GENERAL_QUERY", round(1.0 - ic)),
                sentiment,
                Map.of(sentiment, escalationScore > 0.5 ? Math.max(0.85, escalationScore) : 0.88),
                agreed,
                handover,
                round(escalationScore),
                lang,
                source,
                List.of(),
                escalationScore > 0.6 ? "HIGH" : "LOW",
                false,
                false,
                "Fallback classification",
                RoutingMethod.DECISION_MODEL
        );
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
