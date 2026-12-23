package com.dellivery.agent;

/**
 * Execution tier used to process an incoming customer message.
 */
public enum RoutingMethod {
    JAVA_RULE,
    DECISION_MODEL,
    GENERATIVE_MODEL
}
