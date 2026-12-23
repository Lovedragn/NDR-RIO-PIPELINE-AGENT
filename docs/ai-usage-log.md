# AI Usage Log — Dellivery NDR Rescue

Tracks AI models, routing policy, cost guardrails, and privacy controls used in the NDR Rescue pilot.

## 1. Runtime Models

| Layer | Model / Engine | Purpose | Privacy Policy | Fallback |
| --- | --- | --- | --- | --- |
| **Safety Layer** | Local Java regex & rules (`StopDetectionService`, `PiiProtectionService`) | Deterministic STOP detection and local PII redaction (phone, email, pincode, address fragments) | 100% local; zero external calls | N/A (authoritative) |
| **System One (Decision Classifier)** | `gemini-decision-2` (Gemini Decisions API) | Single-request structured classification: intent, sentiment, escalation score, customer agreement | Receives **only PII-scrubbed text**; never raw phone or address (**ADR-0001**) | `FallbackDecisionService` (Resilience4j circuit breaker, **ADR-0002**) |
| **System Two (Conversation Model)** | `gemini-3.5-flash-lite` (configurable via `GEMINI_GENERATIVE_MODEL`) | Natural multilingual reply drafting in English, Hindi, Hinglish, and Tamil | Receives **only PII-scrubbed text**; outbound false-promise guard blocks discount/refund/free-delivery | Multilingual safe templates (`GeminiConversationService`) |
| **Business Rules & Execution** | Java 21 / Spring Boot | Date/slot validation (IST, no Sundays), pincode serviceability, confirmation gating, idempotent TMS writes | Authoritative state machine | N/A |

## 2. Cost Guardrails (Target: < ₹10 / Rescued Shipment)

- **Zero AI calls** for: STOP/opt-out, structured address capture (`ADDRESS_ISSUE` form), pincode checks, date validation, reminder scheduling, idempotency, analytics, and TMS write-back.
- **Zero output tokens** on System One (`gemini-decision-2` returns typed probabilities, announced at $0.10 / 1M input tokens).
- **Bounded context:** Only concise state summary + latest sanitized message are sent; full chat histories are not replayed on every turn.
- **Mock/fallback mode:** Runs completely free with deterministic fallback rules when `GEMINI_API_KEY` is omitted.

## 3. Coding / Engineering Assistance

- AI coding assistant (Antigravity) was used to scaffold the Spring Boot modular monolith, Next.js operations console, UI/UX redesign (`DESIGN.md`), ADRs 0001–0004, live TMS contract fixes, and the 300-conversation evaluation harness (`PilotPackEvalTest`).
- All runtime safety invariants (STOP enforcement, PII scrubbing, IST date rules, pincode validation, zero false promises, and `Idempotency-Key` headers) are verified via automated JUnit tests and live TMS sandbox probes.
