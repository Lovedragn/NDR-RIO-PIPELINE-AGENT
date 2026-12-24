package com.dellivery.safety;

import com.dellivery.agent.DecisionResult;
import com.dellivery.config.AppProperties;
import org.springframework.stereotype.Service;

@Service
public class EscalationService {

    private final double threshold;

    public EscalationService(AppProperties properties) {
        this.threshold = properties.gemini().escalationThreshold();
    }

    public boolean shouldEscalate(DecisionResult decision) {
        if (decision == null) return true;
        if ("ABUSIVE".equalsIgnoreCase(decision.sentiment())) return true;
        if ("ANGRY".equalsIgnoreCase(decision.sentiment()) && decision.escalationScore() >= 0.55) return true;
        return decision.requiresHumanHandover() || decision.escalationScore() >= threshold;
    }

    public boolean isAbusive(DecisionResult decision) {
        return decision != null && "ABUSIVE".equalsIgnoreCase(decision.sentiment());
    }
}
