package com.dellivery.agent;

import com.dellivery.conversation.Language;

import java.util.Map;

/**
 * Structured output contract of System One (Decision Classifier).
 * Contains typed probabilities rather than conversational prose.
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
        String source
) {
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
                source
        );
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
