package com.dellivery.agent;

import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;

/**
 * Interface for System One decision classification (see ADR-0002).
 * Implementations MUST only ever receive PII-scrubbed text.
 */
public interface DecisionClassifier {
    DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason, String pendingAction);

    default DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason,
                                    String pendingAction, String lastAssistantMessage) {
        return classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction);
    }
}
