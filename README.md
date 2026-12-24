# Dellivery NDR Rescue

AI-powered Cash on Delivery (COD) shipment rescue system built with **Spring Boot 3.4 (Java 21)**, **Next.js 15**, **PostgreSQL / H2**, **Gemini Decision 2 (System One)**, and **Gemini Generative (System Two)**.

> **Core rule:** AI understands and recommends. Java validates and executes. TMS performs the actual shipment operation.

## Architecture Highlights

- **Hybrid 3-Level Conversation Routing (`JAVA_RULE` / `DECISION_MODEL` / `GENERATIVE_MODEL`):**
  - **Level 1 (`JAVA_RULE`):** Instant STOP opt-out, validated WhatsApp interactive button payloads, unambiguous greetings/thanks, structured Address Card, and bare `"OK"` clarification guard — zero AI calls.
  - **Level 2 (`DECISION_MODEL`):** `GeminiDecisionService` (`gemini-decision-2`) receives PII-scrubbed text + previous assistant question and returns typed intent, sentiment, urgency, ambiguity, escalation, and `needs_generative_ai` flags (Resilience4j circuit breaker → `FallbackDecisionService`, **ADR-0002**).
  - **Level 3 (`GENERATIVE_MODEL`):** `GeminiConversationService` (`gemini-3.5-flash-lite`, configurable via `GEMINI_GENERATIVE_MODEL`) handles emotional complaints, urgent occasions, multi-request messages, conflicting/ambiguous intent, and low-confidence fallbacks with empathetic multilingual replies (`EN` / `HI` / `Hinglish` / `TA`).
- **Live Routing Telemetry:** `GET /api/simulator/metrics` tracks Java-only count, Decision 2 calls, generative calls, average latency, AI failures, and low-confidence escalations (no Redis/Kafka required).
- **Mandatory Local PII Scrub (`ADR-0001`):** `PiiProtectionService` masks phones, emails, pincodes, and address fragments *before* any external AI call.
- **Structured Address Card (`ADR-0003`):** Raw addresses never touch AI models; collected through a guided card in the simulator and validated against `/v1/pincodes/{pincode}`.
- **Lazy TMS Enrichment + 30 req/min Rate Limiter (`ADR-0004`):** Paginated NDR sync (`page=1..N`, `per_page=50`, `next_page`) + centralized sliding-window rate limiter + `Retry-After` on 429 + `Idempotency-Key` on every write.
- **Deterministic Guardrails:** Instant STOP opt-out, no Sunday slots, today..+3 day validation (IST), honest TMS write failure handling, 1-turn vs 2-turn confirmation rules, Human Takeover pause.

## Quick Start

Copy `.env.example` to `.env` and fill in `TMS_API_KEY` / `GEMINI_API_KEY` when ready. Leaving them blank runs cleanly in safe **MOCK TMS + FALLBACK_RULES** mode so everything works locally out of the box.

### 1. Backend (Spring Boot, port 8080)

```powershell
cd backend
mvn spring-boot:run
```

For PostgreSQL instead of in-memory H2 dev DB:

```powershell
$env:SPRING_PROFILES_ACTIVE="postgres"
mvn spring-boot:run
```

- Health: `http://localhost:8080/api/health`
- Swagger UI: `http://localhost:8080/swagger-ui.html`

### 2. Frontend (Next.js, port 3000)

```powershell
cd frontend
npm install
npm run dev
```

- Ops Console: `http://localhost:3000/ops`
- Customer Simulator: `http://localhost:3000/simulator`

## Seeded Test Logins

| Role | Email | Password |
| --- | --- | --- |
| Ops Agent | `agent@dellivery.local` | `Agent@123!` |
| Admin | `admin@dellivery.local` | `Admin@123!` |

## Domain Documentation

- [GLOSSARY.md](./GLOSSARY.md)
- [ADRs](./docs/adr/)
