# NDR Reattempt Slot & Free-Day Availability Research

Research on how Dellivery NDR Rescue should check whether a **day or slot is free** for a second-attempt (reattempt) delivery, grounded in the actual repository code, the Dellivery TMS Sandbox API specification, and primary logistics API documentation.

---

## 1. Direct Answer (TL;DR)

**There is no `GET /slots` or real-time courier capacity endpoint in the Dellivery TMS API.** You cannot pre-query which slot has remaining rider capacity before asking the customer.

Instead, determine a valid free day/slot using a **3-layer check**:

1. **Layer 1 — Local deterministic rules (zero TMS calls, IST-aware):** Enforce `today <= date <= today + 3` (`Asia/Kolkata`), exclude **Sundays** (and configurable regional/public holidays), enforce **same-day slot cutoffs** using an injectable `Clock` (IST), and validate `slot` strictly against `{morning, afternoon, evening}` (no silent fallback to `"evening"`).
2. **Layer 2 — Pincode serviceability check (`GET /v1/pincodes/{pincode}`):** Verify the shipment's destination pincode is currently serviceable (and COD-eligible if `payment_mode == COD`) before confirming a reattempt — cached/rate-limited under the 30 req/min budget.
3. **Layer 3 — Optimistic write-time booking (`POST /v1/shipments/{awb}/reattempt`):** Submit the customer-confirmed date/slot with `Idempotency-Key`. Treat a `2xx` response as booked; explicitly classify `409 Conflict`, `422 Unprocessable Entity`, `429 Too Many Requests`, and `5xx`/timeouts so the agent never falsely confirms a failed booking and offers the next valid alternative slot when appropriate.

If Dellivery ever needs **hard per-pincode/per-slot capacity caps** (e.g., max 20 evening drops in `560034`), add a local capacity table backed by an atomic conditional update — **without** blocking on a nonexistent TMS endpoint.

---

## 2. What the Dellivery TMS API Actually Supports vs. Doesn't

Per the official Dellivery TMS Sandbox API specification and `1797841775583-dellivery_pack_v1.1/client_brief.md` (L16, L19):

| Endpoint | Purpose | Reattempt / Slot Relevance |
|---|---|---|
| `GET /v1/ndr?status=open\|closed&page=1&per_page=50` | Paginated NDR event feed | Provides `awb`, `reason_code`, `attempt_no`, `attempted_at` — **no** slot/capacity data |
| `GET /v1/shipments/{awb}` | Shipment detail, status, timeline | Used for lazy enrichment and reconciling `UNCERTAIN` writes — **no** free-slot calendar |
| `POST /v1/shipments/{awb}/reattempt` | Book reattempt `{"date":"YYYY-MM-DD","slot":"morning\|afternoon\|evening","note"}` | **Only authoritative acceptance/rejection check** for a date + slot |
| `POST /v1/shipments/{awb}/address` | Update delivery address | Triggers pincode check before write in `RescueActionService.updateAddress()` |
| `POST /v1/shipments/{awb}/payment-mode` | Switch COD to `prepaid` | Not slot-related |
| `POST /v1/shipments/{awb}/rto` | Confirm Return to Origin | Fallback if customer refuses all valid reattempt slots |
| `POST /v1/shipments/{awb}/opt-out` | Sync customer STOP opt-out | Stops all future outreach |
| `GET /v1/pincodes/{pincode}` | Pincode serviceability check | Returns `valid`, `serviceable`, `city`, `state`, `codAvailable` (`TmsDtos.java`, L79–86) |
| `POST /v1/webhooks` | Register webhook URL | Event ingestion only |
| `POST /v1/sandbox/ndr` | Create sandbox NDR event | Testing only |

### Explicit API Constraints
- **Date rule:** `"Re-attempt dates: today to 3 days ahead (IST), not Sunday."` (Also echoed in `1797841775583-dellivery_pack_v1.1/client_brief.md`, L19.)
- **Rate limit:** 30 req/min (`429` + `Retry-After`).
- **Reliability:** Slow / flaky `5xx` responses (retry transient `5xx` with backoff).
- **Idempotency:** `Idempotency-Key` header required on every write; never double-book a reattempt (`client_brief.md`, L16).

### Missing Capabilities (Gaps in TMS Spec)
- No `GET /slots` or `GET /capacity` endpoint.
- No per-pincode holiday calendar or regional shutdown endpoint.
- No courier beat/rider cutoff endpoint (e.g., whether `"today"` `"morning"` is already past dispatch).
- No soft-hold / `lock_token` reservation API before final customer confirmation.

---

## 3. Current Codebase Audit

Every finding below is verified directly against this repository's source files.

### 3.1 `DeliveryDateValidator.java`
File: `backend/src/main/java/com/dellivery/rescue/DeliveryDateValidator.java`

| Lines | Current Behavior | Bug / Gap |
|---|---|---|
| L20–21 | `IST = ZoneId.of("Asia/Kolkata")`, `VALID_SLOTS = Set.of("morning", "afternoon", "evening")` | Hardcoded `LocalDate.now(IST)` with no injectable `Clock` makes cutoff/boundary unit tests fragile. |
| L23–38 | Rejects `null`, `< today`, `> today.plusDays(3)`, and `DayOfWeek.SUNDAY` | No public/regional holiday check. Sunday fallback (`date.plusDays(1)`) rolls back to `nextValidDate(today)` if it crosses `today + 3`, but does **not** check if `today` is past cutoff. |
| L40–43, L88–92 | **Silent `"evening"` normalization bug:** `normalizeSlot(slot)` returns `"evening"` for **any** unknown/blank string (L88–92). `if (!VALID_SLOTS.contains(normalized))` (L41–43) is **dead/unreachable code**. | Passing `"midnight"` or `"night"` returns `ValidationResult(valid=true, suggestedSlot="evening")` instead of rejecting the invalid slot and asking the customer to pick a valid one. |
| L47–53 | `nextValidDate(LocalDate fromDate)` skips Sundays in a `while` loop | Does not enforce the `today.plusDays(3)` ceiling if called near the window edge. |
| L55–73 | `parseRequestedDate(String rawLower)` handles `day after`/`parso`, `today`/`aaj`, `sunday`/`ravivar`, `tomorrow`/`kal` | No explicit calendar date parsing (e.g., `25 Dec`, `2026-12-25`), no Hindi/Tamil Sunday keywords, and unparseable requests silently default to `tomorrow` (L72). |
| L75–86 | `parseRequestedSlot(String rawLower)` maps EN/HI/TA keywords to `morning`/`afternoon`/`evening` | Unknown slot wording silently defaults to `"evening"` (L85) instead of returning `null` so the validator/orchestrator can clarify. |
| *(missing)* | **No same-day cutoff check** | At `23:30 IST`, `validate(today, "morning")` still returns `valid = true`. |

### 3.2 `TmsClient.java`, `TmsDtos.java`, and `TmsService.java`
Files:
- `backend/src/main/java/com/dellivery/tms/TmsClient.java`
- `backend/src/main/java/com/dellivery/tms/TmsDtos.java`
- `backend/src/main/java/com/dellivery/tms/TmsService.java`

- **Pincode check exists:** `TmsClient.checkPincode()` (`TmsClient.java`, L102–125) calls `GET /v1/pincodes/{pincode}`, treats `404` as unserviceable, handles `429` + `Retry-After`, and uses `UNSERVICEABLE_MOCK_PINCODES = Set.of("999999", "000000", "110000")` (L32) in mock mode. `TmsService.verifyPincode()` (`TmsService.java`, L141–146) wraps it and logs `PINCODE_CHECKED`.
- **No slot endpoint:** `TmsClient.java` exposes only `fetchNdrEvents`, `fetchShipment`, `checkPincode`, and the five POST write endpoints (L58–152).
- **Optimistic write with retries on `5xx` only:** `TmsClient.executeWrite()` (`TmsClient.java`, L154–176) sends `Idempotency-Key`, retries `HttpServerErrorException` (`5xx`) up to 3 attempts (L46–50), and delegates `429` to `handle429()` (L171). It **does not** parse/classify `409 Conflict` or `422 Unprocessable Entity` into typed domain rejections.
- **Idempotency key subtlety:** `TmsService.executeReattempt()` (`TmsService.java`, L148–152, L175) derives the key from `("RESCHEDULE", conversationCode, awb)` — **without** date/slot. This protects against double-booking the same conversation, and `runIdempotent()` (`TmsService.java`, L174–217) tracks `IN_PROGRESS`, `COMPLETED`, and `UNCERTAIN` (timeout reconciliation via `fetchShipment()`, L219–246). **However**, if a customer asks for Slot A, TMS rejects it with `422` (bad date/slot), and the customer retries with Slot B, reusing the exact same `Idempotency-Key` with a different payload violates strict IETF idempotency semantics (`422` key-reused-with-different-payload).

### 3.3 `RescueActionService.java`
File: `backend/src/main/java/com/dellivery/rescue/RescueActionService.java`

- **`confirmReattempt()` (L48–83):**
  - Calls `dateValidator.validate(date, slot)` (L50–53) and **throws `IllegalArgumentException`** if invalid instead of returning a structured rejection with alternatives.
  - **Never checks pincode serviceability** (`tmsService.verifyPincode()` is only called in `updateAddress()`, L88–91).
  - Catches `RuntimeException` from `tmsService.executeReattempt()` and flattens every error (rate limit, `409`, `422`, `5xx`) into `new TmsWriteResult(false, false, null, ex.getMessage(), "ERROR")` (L61–63).

### 3.4 `ConversationOrchestrator.java`
File: `backend/src/main/java/com/dellivery/agent/ConversationOrchestrator.java`

- `sendInitialOutreach()` (L105–106) always offers `nextValidDate(LocalDate.now(IST).plusDays(1))` and `"evening"` without checking pincode serviceability.
- `RESCHEDULE` intent branch (L321–350) calls `dateValidator.validate(requestedDate, requestedSlot)`. On invalid date, it saves `val.suggestedDate()` / `val.suggestedSlot()` as `WAITING_FOR_CONFIRMATION` and responds with `INVALID_DATE`.
- `executePendingAction()` (L644–660) executes the stored `pendingDate`/`pendingSlot` **without re-validating** against current IST time/cutoff (stale offers confirmed the next day or past cutoff could slip through until `confirmReattempt()` throws).
- `safeExecuteReattempt()` (L662–672) returns the generic `TMS_WRITE_FAILED` template for **all** `!res.success()` outcomes — no distinction between transient outage, unserviceable pincode, and slot rejection with an alternative offer.

### 3.5 `GeminiConversationService.java`
File: `backend/src/main/java/com/dellivery/agent/GeminiConversationService.java`

- System prompt (L175) matches the spec: `reschedule (today to +3 days IST, no Sundays, morning/afternoon/evening)`.
- `INVALID_DATE` template (L273–277) always says *"deliveries aren't available on Sundays or beyond 3 days ahead"* — even if the date was in the past, past same-day cutoff, or the slot string was invalid.
- `TMS_WRITE_FAILED` template (L283–287) offers no alternative slot when a booking is rejected.

### 3.6 `DeliveryDateValidatorTest.java`
File: `backend/src/test/java/com/dellivery/rescue/DeliveryDateValidatorTest.java`

- Tests only Sunday, `+5` days, `-1` day (L14–23), and `nextValidDate(+1)` (L25–32).
- **Missing tests:** unknown/invalid slot rejection, same-day IST cutoff boundaries, Sunday at the `+3` window edge, explicit `Clock` pinning, and `parseRequestedDate`/`parseRequestedSlot`.

---

## 4. How Real Logistics / NDR Platforms Solve This

Across major Indian shipping/NDR platforms, **none** guarantee a real-time per-rider free-slot GET API on standard NDR flows. They combine **pincode serviceability + rule-based scheduling + asynchronous/optimistic NDR action submission**:

1. **Shiprocket External NDR Action API** (`POST https://apiv2.shiprocket.in/v1/external/ndr/{awb}/action`)
   - Accepts `action: "re-attempt"` with an optional future date (`deferred_date` / `preferred_date` in `YYYY-MM-DD`), optional updated phone/address, and courier remarks/comments.
   - Enforces a **maximum of 3 delivery attempts** before auto-RTO and recommends actioning NDRs within **24 hours**.
   - Core routing fields (destination city/state/pincode) generally cannot be altered mid-transit without serviceability/courier constraints.
   - Primary sources:
     - https://apidocs.shiprocket.in/
     - https://support.shiprocket.in/support/solutions/articles/43000337456-how-to-take-action-on-ndr-shipments

2. **Delhivery Pincode Serviceability & NDR Package Action API**
   - **Serviceability (`GET`):** `https://track.delhivery.com/c/api/pin-codes/json/?filter_codes=<pincode>` (staging: `staging-express.delhivery.com`) returns whether a pincode supports Prepaid, COD, and Reverse Pickup (`"NSZ"` / missing flags = unserviceable).
   - **NDR Action (`POST`, async):** Accepts actions such as `RE-ATTEMPT` / deferred delivery date instructions and returns a **UPL ID** (Update Package Log reference) asynchronously rather than guaranteeing instant rider-slot allocation. Forward shipments allow up to **3 attempts** before RTO.
   - Primary sources:
     - https://delhivery-express-api-doc.readme.io/reference/ndr-package-action-api
     - https://ucp.delhivery.com/developer-portal/documents
     - https://www.delhivery.com/

3. **Industry Pattern for Optimistic Slot Booking & Cutoffs**
   - **Cutoff times in local timezone (`Asia/Kolkata`):** Dispatch/NDR cutoffs shift the earliest available date from `T` to `T+1` (or `T+1` to `T+2` for late-evening NDR actions).
   - **Sundays & holidays:** Roll forward to the next working day (`is_working_day`) rather than exposing closed days.
   - **HTTP `409 Conflict` vs. `422 Unprocessable Entity` with `Idempotency-Key`:**
     - `200`/`201` (same key + same payload): safe replay.
     - `409 Conflict` (same key, still in progress): do not duplicate; wait/reconcile.
     - `409 Conflict` (different key, slot/state conflict): slot no longer available; suggest next valid slot.
     - `422 Unprocessable Entity` (same key + **different** payload, or invalid date/slot): client validation error; fix/generate a **new** logical key when the customer chooses a **new** date/slot.
   - Primary reference: IETF HTTP `Idempotency-Key` header semantics & standard REST optimistic concurrency patterns (see Section 8).

---

## 5. Recommended Architecture for This Repo

```text
Customer requests date + slot (or taps quick-reply button)
  │
  ▼
Layer 1: Local Deterministic Validator (DeliveryDateValidator, IST Clock)
  ├─ Valid date range? (today <= date <= today + 3 IST)
  ├─ Working day? (not Sunday, not in holiday set)
  ├─ Slot valid? (strict enum: morning | afternoon | evening — NO silent fallback)
  ├─ Same-day cutoff OK? (e.g., today morning < 09:00, afternoon < 13:00, evening < 17:00 IST)
  └─ If invalid ──► Return typed RejectionReason + next valid (suggestedDate, suggestedSlot)
  │
  ▼
Layer 2: Pincode Serviceability Check (TmsService.verifyPincode)
  ├─ Cache hit (< 15 min) or GET /v1/pincodes/{pincode} (under 30 req/min limiter)
  ├─ If !serviceable ──► Do NOT book; offer Address Card or Ops Escalation / RTO confirm
  └─ If COD && !codAvailable ──► Offer Prepaid switch or Address Card
  │
  ▼
Layer 3: Optimistic Write-Time Booking (POST /v1/shipments/{awb}/reattempt)
  ├─ Re-validate Layer 1 right before calling TMS (prevents stale pending offers)
  ├─ Send Idempotency-Key (scoped to conversation + awb + canonical date/slot on new choice)
  ├─ 2xx ──► Confirm booking & mark RESOLVED
  ├─ 409 / 422 ──► Classify rejection; offer next valid alternative slot (never claim booked)
  ├─ 429 ──► Honor Retry-After; tell customer update is queued/retry shortly
  └─ 5xx / timeout ──► Retry 5xx (max 3); on timeout mark UNCERTAIN & reconcile via GET /v1/shipments/{awb}
```

### Optional Future Extension: Internal Slot Capacity Table
Only add this if Dellivery operations gives real per-pincode/per-slot limits:
```sql
CREATE TABLE delivery_slot_capacity (
  pincode     VARCHAR(6)  NOT NULL,
  slot_date   DATE        NOT NULL,
  slot        VARCHAR(16) NOT NULL, -- morning | afternoon | evening
  booked      INT         NOT NULL DEFAULT 0,
  capacity    INT         NOT NULL,
  PRIMARY KEY (pincode, slot_date, slot)
);
```
Reserve atomically with `UPDATE delivery_slot_capacity SET booked = booked + 1 WHERE ... AND booked < capacity;`, and roll back if the TMS write returns a non-retryable `4xx`. Do **not** build this table until actual capacity numbers exist — YAGNI for the sandbox pilot.

---

## 6. Edge Cases & What the AI Should Reply

| Edge Case | Detection Layer | Action | AI Reply Guidance (EN) |
|---|---|---|---|
| **Sunday** | Layer 1 (`DayOfWeek.SUNDAY`) | Set `pendingDate` = next valid day (Mon, or earlier valid day if Mon > `today + 3`) | *"Deliveries aren't available on Sundays. Would `{suggestedDate} ({suggestedSlot})` work instead?"* |
| **Past date** (`< today` IST) | Layer 1 | Suggest `nextValidDate(earliestAvailable)` | *"That date has already passed. Would `{suggestedDate} ({suggestedSlot})` work instead?"* |
| **> 3 days ahead** (`> today + 3` IST) | Layer 1 | Suggest latest valid day (`today + 3`, rolled back if Sunday) or next valid day | *"We can only schedule reattempts up to 3 days ahead. Would `{suggestedDate} ({suggestedSlot})` work?"* |
| **Same-day past cutoff** | Layer 1 (`LocalTime.now(IST)`) | Roll to next valid slot today (if any) or tomorrow (`nextValidDate(today + 1)`) | *"Today's `{requestedSlot}` slot has closed. Would `{suggestedDate} ({suggestedSlot})` work instead?"* |
| **Unknown/invalid slot** (e.g., `"midnight"`) | Layer 1 (strict check, no silent `"evening"` fallback) | Keep `pendingDate` if valid; ask user to pick one of 3 slots | *"Please pick a valid delivery slot: morning, afternoon, or evening."* |
| **Unserviceable pincode** | Layer 2 (`GET /v1/pincodes/{pincode}`) | Block reattempt booking; show Address Card or offer human escalation | *"We can't deliver to pincode `{pincode}` right now. Please update your delivery address or talk to our support team."* |
| **COD not available on pincode** | Layer 2 (`codAvailable == false`) | Offer `PREPAID_SWITCH` | *"Cash on delivery isn't available for this pincode. Would you like to switch to online (prepaid) payment?"* |
| **TMS `409` / `422` rejection** | Layer 3 | Do **not** confirm; suggest next valid slot (or escalate after repeated rejections) | *"That slot couldn't be confirmed with our courier right now. Would `{suggestedDate} ({suggestedSlot})` work instead?"* |
| **TMS `429` / `5xx` / timeout** | Layer 3 | Never falsely confirm; `UNCERTAIN` reconciled via `GET /v1/shipments/{awb}` | *"Our delivery system is temporarily busy, so I haven't confirmed this slot yet. Please retry shortly or I can connect you to support."* |

---

## 7. Minimal Action Checklist (TDD-First)

1. **Inject `Clock` into `DeliveryDateValidator`:** Default bean uses `Clock.system(ZoneId.of("Asia/Kolkata"))` so unit tests can pin exact IST date + time.
2. **Fix silent `"evening"` normalization bug:** Return `ValidationResult(valid=false, reasonCode=INVALID_SLOT, ...)` for unknown/blank slot strings in `DeliveryDateValidator.validate()` and return `null` (not `"evening"`) from `parseRequestedSlot()` when no slot keyword matches.
3. **Add configurable same-day IST cutoffs + optional holiday set:** e.g. `morning < 09:00`, `afternoon < 13:00`, `evening < 17:00` IST (configurable in `AppProperties`). Keep `nextValidDate()` bounded to `today.plusDays(3)`.
4. **Add pincode serviceability check (with short cache) before `confirmReattempt()`:** Call `tmsService.verifyPincode()` only if not recently checked (respecting the 30 req/min rate limit).
5. **Re-validate pending date/slot in `ConversationOrchestrator.executePendingAction()`:** Guard against stale `WAITING_FOR_CONFIRMATION` offers confirmed after cutoff or after midnight IST.
6. **Classify TMS HTTP errors in `TmsClient` / `RescueActionService`:** Distinguish `409 Conflict`, `422 Unprocessable Entity`, `429 Too Many Requests`, and `5xx`/timeouts instead of flattening all errors into `"ERROR"`.
7. **Scope `Idempotency-Key` carefully:** When a customer changes date/slot *after* a rejected attempt (`422`), generate a new attempt/slot-scoped key so the TMS does not reject the new valid slot as a mismatched key reuse.
8. **Expand `DeliveryDateValidatorTest` + integration tests:** Cover unknown slot rejection, past-cutoff rollover, Sunday at `today + 3`, unserviceable pincode blocking, and `409`/`422` fallback replies.

---

## 8. Sources

### Primary Repository Sources
- `1797841775583-dellivery_pack_v1.1/client_brief.md` (L16, L19)
- `backend/src/main/java/com/dellivery/rescue/DeliveryDateValidator.java` (L20–95)
- `backend/src/main/java/com/dellivery/rescue/RescueActionService.java` (L48–91)
- `backend/src/main/java/com/dellivery/tms/TmsClient.java` (L32, L46–50, L102–176)
- `backend/src/main/java/com/dellivery/tms/TmsDtos.java` (L79–96)
- `backend/src/main/java/com/dellivery/tms/TmsService.java` (L141–246)
- `backend/src/main/java/com/dellivery/agent/ConversationOrchestrator.java` (L105–106, L321–350, L644–672)
- `backend/src/main/java/com/dellivery/agent/GeminiConversationService.java` (L175, L273–287)
- `backend/src/test/java/com/dellivery/rescue/DeliveryDateValidatorTest.java` (L14–32)
- `docs/adr/0004-lazy-tms-enrichment-rate-limit.md`

### Primary External Documentation
- Shiprocket API Docs (`POST /v1/external/ndr/{awb}/action`): https://apidocs.shiprocket.in/
- Shiprocket NDR Action Workflow (3-attempt limit, 24h action window): https://support.shiprocket.in/support/solutions/articles/43000337456-how-to-take-action-on-ndr-shipments
- Delhivery NDR Package Action API (async `UPL` ID, reattempt / deferred date): https://delhivery-express-api-doc.readme.io/reference/ndr-package-action-api
- Delhivery One Developer Portal (pincode serviceability & API docs): https://ucp.delhivery.com/developer-portal/documents
- Delhivery Help Center (3 forward attempts before RTO): https://www.delhivery.com/
