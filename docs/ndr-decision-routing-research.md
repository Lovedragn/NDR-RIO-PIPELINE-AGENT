# NDR Decision Routing & Confirmation Architecture Research

Research into why `DLVA2ED100024` (bare `ok` / `call a human`) and `DLVA2ED100025` (repeated `TMS_SLOT_REJECTED` loop) failed, how the official Gemini Decisions API (`gemini-decision-2`) schema differs from the current Java client, and the cleanest architecture for confirmation routing.

---

## 1. TL;DR

1. **Live `gemini-decision-2` calls had a schema and URL mismatch.** Before this fix, `GeminiDecisionService.java` sent `questions` as a JSON **list** with `prompt`/`choices` to `/v1beta/models/gemini-decision-2:decide` and read `answers.<id>.value` (boolean). The official Gemini Decisions API (`POST https://generativelanguage.googleapis.com/v1beta/decisions`) expects `questions` as a JSON **object keyed by question ID**, `instructions` (plus `criteria` map for `choice`), and returns calibrated probability `0..1` in `answer.noul`.
2. **Mode A (`DLVA2ED100024`)**: `FallbackDecisionService.java` now includes `"call a human"` and routes it before `OPEN_CONVERSATION`, though edge-case phrases (`"let me talk to someone"`, `"live agent"`, `"transfer to agent"`, `"need a human"`, `"connect me to support"`) can still be tightened. Bare `"ok"` hits `BARE_AMBIGUOUS_ACK` (`ConversationOrchestrator.java`) whenever `status != WAITING_FOR_CONFIRMATION`, returning `CLARIFY_AMBIGUOUS`.
3. **Mode B (`DLVA2ED100025`)**: Three compounding bugs caused the infinite slot-rejection loop:
   - `GeminiPrompts.java` did not explicitly forbid claiming a slot is *"available"* before TMS accepts it.
   - `ConversationOrchestrator.safeExecuteReattempt()` swallowed `res.message()` returned by `TmsClient.executeWrite()`, so the real `409`/`422` reason was never logged to timeline.
   - On `CONFLICT_409` / `REJECTED_422`, it unconditionally proposed `dateValidator.nextValidDate(date.plusDays(1))` with hardcoded `"morning"` — **no retry/rejection cap**, **no `today + 3` window check**, and kept `status = WAITING_FOR_CONFIRMATION` forever.
4. **Recommended architecture:** Use a **state-gated minimal classifier** on `gemini-decision-2`:
   - When `status == WAITING_FOR_CONFIRMATION && pendingActionType != null`, classify confirmation vs. decline vs. counter-proposal vs. escalate (`noul` for `customer_agreed` and `human_handover`).
   - Otherwise, route to a compact set of action buckets, leaving all state transitions, validation, retry caps, and TMS execution strictly in deterministic Java.

---

## 2. Official Gemini Decisions API (`gemini-decision-2`) vs. Previous Code

Per official Gemini Decisions API docs (`ai.google.dev` / `blog.google`, `v1beta`):
- **Endpoint:** `POST https://generativelanguage.googleapis.com/v1beta/decisions`
- **Model:** `gemini-decision-2` (0 output tokens, calibrated probabilities `0.00..1.00`).
- **Request shape:** `questions` is a **JSON object keyed by question ID** (not a list).
- **`noul` question:** `{"type": "noul", "instructions": "..."}` → returns calibrated probability `0..1` in `answer.noul`.
- **`choice` question:** `{"type": "choice", "instructions": "...", "criteria": {"option": "desc"}}` → returns selected key in `answer.choice`, per-option probabilities, and confidence.

| Field | Official `gemini-decision-2` API | Previous Repo Code | Impact |
|---|---|---|---|
| Endpoint URL | `.../v1beta/decisions` | `.../v1beta/models/gemini-decision-2:decide` | Wrong endpoint → 404 / fallback |
| `questions` container | JSON **object** (`{"intent": {...}}`) | `List.of(...)` | Schema mismatch → 400 / silent fallback |
| `choice` text field | `"instructions"` | `"prompt"` | Rejected or ignored |
| `choice` options field | `"criteria": {"OPT": "description"}` | `"choices": List.of(...)` | Rejected; loses disambiguation |
| `noul` text field | `"instructions"` | `"prompt"` | Rejected or ignored |
| `noul` response field | `answer.noul` (`double`, `0.0..1.0`) | `answer.value` (`boolean`) | Always read `false` |
| `input` payload | String / multimodal content | `LinkedHashMap` object | Flattened to plain labeled string |

---

## 3. Root-Cause Analysis of Observed Failures

### 3.1 Mode A — `DLVA2ED100024` (Bare `ok` menu loop & `call a human`)
- Bare `"ok"` hits `BARE_AMBIGUOUS_ACK` (`ConversationOrchestrator.java`) whenever `status != WAITING_FOR_CONFIRMATION`, returning `CLARIFY_AMBIGUOUS`.
- `"call a human"` is now handled in `FallbackDecisionService.requestsHumanAgent()`, evaluated before `OPEN_CONVERSATION`. Note: the backend process must be restarted after pulling `820c458` + latest edits to pick up these fixes in live `/simulator`.
- Remaining edge cases in `requestsHumanAgent()`:
  - Missing phrases: `"let me talk to someone"`, `"live agent"`, `"transfer to agent"`, `"need a human"`, `"connect me to support"`, `"speak with someone"`.
  - Substring `"agent"` could match `"delivery agent"` if not caught earlier by `complainsAboutCourier`.

### 3.2 Mode B — `DLVA2ED100025` (Hallucinated availability & infinite `TMS_SLOT_REJECTED` loop)
1. **Unverified availability claim:** `GeminiPrompts.java` never explicitly forbade saying a slot is *"available"* before TMS accepts booking. *(Fixed in this turn.)*
2. **Rejection reason swallowed:** `TmsClient.executeWrite()` captures `e.getResponseBodyAsString()` into `TmsWriteResult.message()` for `CONFLICT_409` / `REJECTED_422`, but `ConversationOrchestrator.safeExecuteReattempt()` ignored it. *(Fixed in this turn: now logged to `timelineService` as `TMS_ERROR`.)*
3. **Infinite retry loop + window leak:** `safeExecuteReattempt()` kept proposing `nextValidDate(date.plusDays(1))` forever with no retry cap and no `today + 3` check. *(Fixed in this turn: max 1 alt offer within `today + 3`, then clears `pendingActionType` and returns `TMS_WRITE_FAILED`.)*

---

## 4. Architecture Evaluation: Binary Confirm/Decline vs. 14-Intent Classifier

| Aspect | Current 14-Intent Classifier | Strict Binary Only (`CONFIRM`/`DECLINE`) | **Recommended: State-Gated Minimal Classifier** |
|---|---|---|---|
| Bare `ok` / `ok go on` / `no` handling | Ambiguous; competes with 13 other intents | Excellent | Excellent (state-gated on `WAITING_FOR_CONFIRMATION`) |
| Counter-proposals (`"make it tomorrow evening"`) | Works, but fragile overlap | **Breaks** — cannot distinguish decline from new slot/address/prepaid | Clean: action bucket routes to Java parser |
| `"call a human"` while waiting for confirmation | Can overlap with complaint keywords | **Breaks** — risks treating as `DECLINE` | Safe: `human_handover` `noul` runs in **every** state |
| Maintenance & calibration | High — 14 overlapping labels | Low, under-expressive | Low — 5–7 mutually exclusive options with `criteria` |

**Verdict:** Do **not** strip the decision model down to *only* yes/no — customers regularly reply with *"no, evening instead"*, *"change address"*, or *"call a human"*. Gate the decision call on conversation state, use `noul` for `customer_agreed` + `human_handover`, and let deterministic Java execute every side effect.

---

## 5. Sources Checked

### Repository Primary Sources
- `backend/src/main/resources/application.properties`
- `backend/src/main/java/com/dellivery/agent/GeminiDecisionService.java`
- `backend/src/main/java/com/dellivery/agent/FallbackDecisionService.java`
- `backend/src/main/java/com/dellivery/agent/ConversationOrchestrator.java`
- `backend/src/main/java/com/dellivery/agent/GeminiPrompts.java`
- `backend/src/main/java/com/dellivery/agent/GeminiConversationService.java`
- `backend/src/main/java/com/dellivery/safety/EscalationService.java`
- `backend/src/main/java/com/dellivery/tms/TmsClient.java`
- `backend/src/main/java/com/dellivery/tms/TmsService.java`
- `backend/src/main/java/com/dellivery/rescue/RescueActionService.java`
- `backend/src/main/java/com/dellivery/rescue/DeliveryDateValidator.java`
- `docs/ndr-reattempt-slot-research.md`

### Official External Documentation
- Gemini Decisions API (`gemini-decision-2`, `v1beta`): `POST https://generativelanguage.googleapis.com/v1beta/decisions` (`ai.google.dev` / `blog.google`).
