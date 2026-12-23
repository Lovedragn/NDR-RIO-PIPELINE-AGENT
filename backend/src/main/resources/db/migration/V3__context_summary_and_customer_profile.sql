-- V3: Add Conversation context-window summarization tracking and isolated cross-shipment CustomerProfile.

ALTER TABLE conversations ADD COLUMN summarized_up_to_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE conversations ADD COLUMN context_summary_updated_at TIMESTAMP WITH TIME ZONE;

CREATE TABLE customer_profiles (
    id BIGSERIAL PRIMARY KEY,
    customer_key VARCHAR(120) NOT NULL UNIQUE,
    preferred_language VARCHAR(16) NOT NULL DEFAULT 'EN',
    opted_out BOOLEAN NOT NULL DEFAULT FALSE,
    prior_escalation_count INTEGER NOT NULL DEFAULT 0,
    prior_rto_count INTEGER NOT NULL DEFAULT 0,
    prior_rescue_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_customer_profiles_key ON customer_profiles(customer_key);
