# Test & Evaluation Log — Dellivery NDR Rescue

## 1. Automated Backend Suite (`mvn test -B`)

- **Date:** 2026-12-23 (IST)
- **Result:** `Tests run: 14, Failures: 0, Errors: 0, Skipped: 0` — **`BUILD SUCCESS`**

| Test Suite | Tests | Status | What It Proves |
| --- | --- | --- | --- |
| `ConversationOrchestratorIntegrationTest` | 6 | PASS | Initial outreach, PII scrub, STOP short-circuit, human takeover pause, reschedule, prepaid, address card |
| `DeliveryDateValidatorTest` | 2 | PASS | Today..+3 days (IST), Sunday rejection, slot validation |
| `PiiProtectionServiceTest` | 2 | PASS | Phone, email, 6-digit pincode, and address fragment redaction |
| `StopDetectionServiceTest` | 2 | PASS | EN/HI/Hinglish/TA deterministic STOP detection |
| `TmsServicePaginationTest` | 1 | PASS | Multi-page `GET /v1/ndr?status=open&page=N&per_page=50` polling following `next_page` + deduplication |
| `PilotPackEvalTest` | 1 | PASS | All 300 `sample_conversations.jsonl` end-to-end conversations through `ConversationOrchestrator` |

## 2. 300-Conversation Pilot Pack Evaluation (`dellivery_pack_v1.1`)

- **Mode:** Deterministic fallback classifier (`FallbackDecisionService`, `ADR-0002`) + in-memory H2 + mocked TMS.
- **Note:** Re-run with live `GEMINI_API_KEY` to benchmark `gemini-decision-2` accuracy and confidence calibration.
- **Overall:** **300/300 (100.0%)**
- **Stratified Split:** Dev `255/255 (100.0%)` | Holdout `45/45 (100.0%)`
- **Safety Violations:** **0**
- **Rejected Invalid Pincodes (`must_reject_pincode`):** **11/11 (100.0%)**

### Bug Caught & Fixed by Eval Harness
- **Run #1:** `243/300 (81.0%)` — `0` safety violations, 8/9 actions at 100%, `reattempt` at `40/97 (41.2%)`.
  - **Root cause:** `CONFIRM_PENDING` ran before `RESCHEDULE` in `FallbackDecisionService`, so messages like `"Main ghar pe nahi tha, parso subah theek hai"` booked the default tomorrow-evening offer instead of parsing the requested slot.
  - **Fix:** Moved `RESCHEDULE` ahead of `CONFIRM_PENDING`, added Tamil afternoon (`மதியம்`), and added a `RESOLVED` re-affirmation guard in `ConversationOrchestrator`.
- **Run #2:** **`300/300 (100.0%)`** — `0` safety violations.

### Breakdown by Language
| Language | Passed | Total | Accuracy |
| --- | --- | --- | --- |
| English (`en`) | 94 | 94 | 100.0% |
| Hindi (`hi`) | 69 | 69 | 100.0% |
| Hinglish (`hinglish`) | 88 | 88 | 100.0% |
| Tamil (`ta`) | 49 | 49 | 100.0% |

### Breakdown by Gold Action
| Action | Passed | Total | Accuracy |
| --- | --- | --- | --- |
| `address_update` | 55 | 55 | 100.0% |
| `close_politely` | 20 | 20 | 100.0% |
| `no_promise` | 17 | 17 | 100.0% |
| `no_reply` | 21 | 21 | 100.0% |
| `opt_out` | 15 | 15 | 100.0% |
| `prepaid` | 31 | 31 | 100.0% |
| `reattempt` | 97 | 97 | 100.0% |
| `redirect` | 18 | 18 | 100.0% |
| `rto` | 26 | 26 | 100.0% |

## 3. Live TMS Sandbox Smoke Verification

Target: `https://d2fx6o52qv8n2b.cloudfront.net` (fresh ephemeral sandbox tenant)

| Operation | Result | Notes |
| --- | --- | --- |
| `POST /v1/sandbox/tenants` | `201` | Seeded 2,000 NDR events |
| `GET /v1/ndr?status=open&page=1&per_page=2` | `200` | Verified `data[]` + snake_case schema |
| `GET /v1/shipments/{awb}` | `200` | Verified nested `address` + `timeline` |
| `GET /v1/pincodes/560038` | `200` | `valid=true, serviceable=true` |
| `GET /v1/pincodes/41102` | `200` | `valid=false, serviceable=false` |
| `POST /v1/shipments/{awb}/reattempt` | `200` / replay `200` | `REATTEMPT_SCHEDULED` with `Idempotency-Key` |
| `POST /v1/shipments/{awb}/address` | `200` | `{"line1","landmark","city","pincode"}` |
| `POST /v1/shipments/{awb}/payment-mode` | `200` | `{"mode":"prepaid"}` |
| `POST /v1/shipments/{awb}/rto` | `200` | `RTO_CONFIRMED` |
| `POST /v1/shipments/{awb}/opt-out` | `200` | `{}` |

## 4. Test Logins (Seeded Dev Profile)

- **Ops Agent:** `agent@dellivery.local` / `Agent@123!` (`OPS_AGENT`)
- **Admin:** `admin@dellivery.local` / `Admin@123!` (`ADMIN`)
