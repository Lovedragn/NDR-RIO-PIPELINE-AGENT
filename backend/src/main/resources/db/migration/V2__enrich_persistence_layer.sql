-- V2: Enrich persistence layer with hybrid AI routing metadata, event tracking,
-- idempotency request hashing / reconciliation timestamps, outcome analytics fields, and indexes.

-- Messages: interactive payload + per-message hybrid routing metadata
ALTER TABLE messages ADD COLUMN message_type VARCHAR(50) NOT NULL DEFAULT 'TEXT';
ALTER TABLE messages ADD COLUMN selected_payload VARCHAR(255);
ALTER TABLE messages ADD COLUMN detected_intent VARCHAR(100);
ALTER TABLE messages ADD COLUMN detected_sentiment VARCHAR(100);
ALTER TABLE messages ADD COLUMN processing_method VARCHAR(50);

-- Shipment events: conversation link, AWB, status, source, external TMS reference
ALTER TABLE shipment_events ADD COLUMN conversation_id BIGINT REFERENCES conversations(id);
ALTER TABLE shipment_events ADD COLUMN awb VARCHAR(255);
ALTER TABLE shipment_events ADD COLUMN event_status VARCHAR(50) NOT NULL DEFAULT 'RECORDED';
ALTER TABLE shipment_events ADD COLUMN source VARCHAR(50) NOT NULL DEFAULT 'AI_AGENT';
ALTER TABLE shipment_events ADD COLUMN external_reference VARCHAR(255);

-- Idempotency records: AWB, SHA-256 request hash, TMS response ref, updated_at
ALTER TABLE idempotency_records ADD COLUMN awb VARCHAR(255);
ALTER TABLE idempotency_records ADD COLUMN request_hash VARCHAR(64);
ALTER TABLE idempotency_records ADD COLUMN tms_response_reference VARCHAR(255);
ALTER TABLE idempotency_records ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;

-- Rescue outcomes: AWB, resolution method, AI processing cost, updated_at
ALTER TABLE rescue_outcomes ADD COLUMN awb VARCHAR(255);
ALTER TABLE rescue_outcomes ADD COLUMN resolution_method VARCHAR(100);
ALTER TABLE rescue_outcomes ADD COLUMN ai_processing_cost NUMERIC(10, 4);
ALTER TABLE rescue_outcomes ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;

-- Recommended indexes for query performance
CREATE INDEX idx_shipments_status ON shipments(shipment_status);
CREATE INDEX idx_conversations_status ON conversations(status);
CREATE INDEX idx_conversations_last_outbound ON conversations(last_outbound_at);
CREATE INDEX idx_conversations_last_reply ON conversations(last_customer_reply_at);
CREATE INDEX idx_messages_conv_created ON messages(conversation_id, created_at);
CREATE INDEX idx_shipment_events_awb_created ON shipment_events(awb, created_at);
CREATE INDEX idx_shipment_events_conv ON shipment_events(conversation_id);
CREATE INDEX idx_idempotency_status ON idempotency_records(status);
CREATE INDEX idx_idempotency_awb ON idempotency_records(awb);
CREATE INDEX idx_rescue_outcomes_outcome ON rescue_outcomes(outcome);
