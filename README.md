# Dellivery NDR Rescue

AI-powered Cash on Delivery (COD) shipment rescue system built with **Spring Boot 3.4 (Java 21)**, **Next.js 15**, **PostgreSQL / H2**, **Gemini Decision 2 (System One)**, and **Gemini Generative (System Two)**.

> **Core rule:** AI understands and recommends. Java validates and executes. TMS performs the actual shipment operation.

## Architecture Highlights

- **Mandatory Local PII Scrub (`ADR-0001`):** `PiiProtectionService` masks phones, emails, pincodes, and address fragments *before* any external AI call.
- **Decision Classifier Interface + Fallback (`ADR-0002`):** `GeminiDecisionService` (`gemini-decision-2`) wrapped in Resilience4j circuit breaker with deterministic multilingual fallback (`EN` / `HI` / `Hinglish` / `TA`).
- **Structured Address Card (`ADR-0003`):** Raw addresses never touch AI models; collected through a guided card in the simulator and validated against `/v1/pincodes/{pincode}`.
- **Lazy TMS Enrichment + 30 req/min Rate Limiter (`ADR-0004`):** Paginated NDR sync + centralized sliding-window rate limiter + `Retry-After` on 429 + `Idempotency-Key` on every write.
- **Deterministic Guardrails:** Instant STOP opt-out (zero AI calls), no Sunday slots, today..+3 day validation, 1-turn vs 2-turn confirmation rules, Human Takeover pause.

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
