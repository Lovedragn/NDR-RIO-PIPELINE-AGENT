# PostgreSQL Database & Persistence Layer

Dellivery TMS Sandbox remains the source of truth for shipment status, delivery attempts, pincode serviceability, and operations. PostgreSQL (managed by **Flyway** with Hibernate `ddl-auto=validate`) owns our application state:

- Customer conversations and state transitions
- Sanitized chat message history and hybrid routing classifications
- Shipment rescue timeline events
- TMS write idempotency tracking, request hashes, and lost-response reconciliation
- Final rescue outcomes and SQL-aggregated analytics

## Entity-Relationship Diagram

```mermaid
erDiagram
    shipments ||--|| conversations : "has one rescue"
    conversations ||--o{ messages : "contains"
    shipments ||--o{ shipment_events : "records"
    conversations ||--o{ shipment_events : "contextualizes"
    shipments ||--o{ idempotency_records : "tracks writes"
    shipments ||--|| rescue_outcomes : "summarizes"
    conversations ||--|| rescue_outcomes : "resolves"

    shipments {
        BIGINT id PK
        VARCHAR awb UK
        VARCHAR ndr_id
        VARCHAR brand
        VARCHAR customer_display_name
        VARCHAR customer_phone_masked
        VARCHAR customer_pincode
        VARCHAR reason_code
        VARCHAR payment_mode
        NUMERIC cod_amount
        VARCHAR shipment_status
        TIMESTAMPTZ attempted_at
        DATE scheduled_date
        VARCHAR scheduled_slot
        BOOLEAN enriched_from_tms
    }

    conversations {
        BIGINT id PK
        VARCHAR conversation_code UK
        BIGINT shipment_id FK, UK
        VARCHAR status
        VARCHAR language
        VARCHAR current_intent
        VARCHAR last_sentiment
        VARCHAR last_processing_method
        VARCHAR last_emotion_signals
        VARCHAR last_urgency
        VARCHAR last_routing_reason
        BOOLEAN ai_paused
        TIMESTAMPTZ last_outbound_at
        TIMESTAMPTZ last_customer_reply_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    messages {
        BIGINT id PK
        BIGINT conversation_id FK
        VARCHAR sender
        VARCHAR content
        VARCHAR message_type
        VARCHAR selected_payload
        VARCHAR detected_intent
        VARCHAR detected_sentiment
        VARCHAR processing_method
        BOOLEAN pii_masked
        TIMESTAMPTZ created_at
    }

    shipment_events {
        BIGINT id PK
        BIGINT shipment_id FK
        BIGINT conversation_id FK
        VARCHAR awb
        VARCHAR event_type
        VARCHAR description
        VARCHAR event_status
        VARCHAR source
        VARCHAR external_reference
        TIMESTAMPTZ created_at
    }

    idempotency_records {
        BIGINT id PK
        VARCHAR idempotency_key UK
        VARCHAR operation_type
        BIGINT shipment_id FK
        VARCHAR awb
        VARCHAR request_hash
        VARCHAR status
        VARCHAR tms_response_reference
        VARCHAR response_summary
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    rescue_outcomes {
        BIGINT id PK
        BIGINT shipment_id FK, UK
        BIGINT conversation_id FK, UK
        VARCHAR awb
        VARCHAR outcome
        BOOLEAN rescued
        VARCHAR resolution_method
        BIGINT resolution_seconds
        NUMERIC ai_processing_cost
        INTEGER estimated_cost_inr
        INTEGER estimated_rto_avoided_inr
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }
```

## Flyway Migrations

- [`V1__initial_schema.sql`](../backend/src/main/resources/db/migration/V1__initial_schema.sql) — base tables (`users`, `brand_configs`, `shipments`, `conversations`, `messages`, `shipment_events`, `idempotency_records`, `rescue_outcomes`).
- [`V2__enrich_persistence_layer.sql`](../backend/src/main/resources/db/migration/V2__enrich_persistence_layer.sql) — adds hybrid routing metadata on `messages`, `conversation_id`/`awb`/`event_status`/`source`/`external_reference` on `shipment_events`, `awb`/`request_hash`/`tms_response_reference`/`updated_at` on `idempotency_records`, `awb`/`resolution_method`/`ai_processing_cost`/`updated_at` on `rescue_outcomes`, plus performance indexes.

## Local PostgreSQL Setup

1. Create database:
   ```sql
   CREATE DATABASE ndr_rescue;
   ```
2. Set environment variables in `.env` (never commit secrets):
   ```dotenv
   SPRING_PROFILES_ACTIVE=postgres
   DB_URL=jdbc:postgresql://localhost:5432/ndr_rescue
   DB_USERNAME=postgres
   DB_PASSWORD=your_secure_password
   DB_POOL_MAX_SIZE=15
   DB_POOL_MIN_IDLE=3
   ```
3. Run the backend — Flyway applies `V1` and `V2` automatically and Hibernate validates the schema (`ddl-auto=validate`).

## TMS Interaction & Idempotency States

1. Before any TMS write, `IdempotencyService` stores `IN_PROGRESS` with a unique `idempotency_key` and SHA-256 `request_hash`.
2. On TMS `2xx`, status updates to `COMPLETED` with `tms_response_reference`.
3. On network timeout / `ResourceAccessException` (possible lost response after commit), status moves to `UNCERTAIN` — we **never** blindly retry.
4. On retry of an `UNCERTAIN` key, `TmsService` calls `GET /v1/shipments/{awb}` to reconcile whether the change already landed in TMS. If confirmed, it marks `COMPLETED` and returns success without double-posting.
5. `COMPLETED` and `IN_PROGRESS` records block duplicate writes immediately.
