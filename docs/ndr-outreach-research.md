# NDR Customer Outreach Research — Dellivery NDR Rescue

Research on how Dellivery NDR Rescue should open customer conversations for failed COD Non-Delivery Report (NDR) shipments, grounded in this repository's architecture and primary-source messaging/logistics documentation.

---

## 1. Current Gap in This Repository

Today, the TMS feed already carries rich context for personalizing the opening message, but much of it is either **dropped during ingest**, **never persisted**, or **ignored when sending the initial message**.

| TMS Field (`TmsDtos.TmsNdrSummary`) | Source Location | Current Status in Repo | Gap at Conversation Start |
|---|---|---|---|
| `ndr_id`, `awb`, `brand`, `reason_code`, `payment_mode`, `cod_amount`, `attempted_at` | `TmsDtos.java` (L28–39) | Passed into `TmsService.ingestNdr()` (`TmsService.java`, L66–70, L86–113) and persisted on `Shipment` (`Shipment.java`, L17–51). | Only `awb` is passed into `templateReply(..., "INITIAL_OFFER", shipment.getAwb(), ...)` (`ConversationOrchestrator.java`, L108–109). `brand`, `reason_code`, and `cod_amount` are **unused** in the opener. |
| `courier_remark` | `TmsDtos.java` (L33) | **Dropped** during `TmsService.pollNdrFeed()` (`TmsService.java`, L66–70). | Not present on `Shipment` entity and not used to diagnose the failure (e.g., gate locked vs. incomplete house number). |
| `attempt_no` | `TmsDtos.java` (L34) | **Dropped** during `TmsService.pollNdrFeed()` (`TmsService.java`, L66–70). | Not present on `Shipment` entity; Attempt 1 and Attempt 3 (final before RTO) receive the exact same calm opener. |
| `customer.preferred_language` | `TmsDtos.java` (L17, L44) | **Dropped** during `TmsService.pollNdrFeed()` (`TmsService.java`, L66–70). | `Conversation` is always created with hardcoded `Language.EN` (`TmsService.java`, L116). |
| `opted_out` | `TmsDtos.java` (L68) on `TmsShipmentDetail` | **Unused** in `TmsService.ensureEnriched()` (`TmsService.java`, L127–139). | Enriching a shipment copies only `city` and `pincode`; it does not sync TMS opt-out state onto `Conversation` before sending initial outreach. |

Additional opening-message gaps in `ConversationOrchestrator.java` and `GeminiConversationService.java`:

1. **One-size-fits-all opener**: `sendInitialOutreach()` (`ConversationOrchestrator.java`, L97–125) always sets `pendingActionType = "RESCHEDULE"` (L111), `offeredSlot = "evening"` (L106), and calls `templateReply(..., "INITIAL_OFFER", ...)` (L108–109) regardless of `NdrReason`.
2. **No `brand`, `cod_amount`, `attempt_no`, or `courier_remark` in `INITIAL_OFFER`**: `GeminiConversationService.templateReply()` (`GeminiConversationService.java`, L253–257) only injects `awb` and `slotText` into `INITIAL_OFFER`.
3. **Interactive button count exceeds WhatsApp session limit**: `ConversationOrchestrator.buildInteractiveButtons()` (`ConversationOrchestrator.java`, L614–638) returns **4 buttons** when `WAITING_FOR_CONFIRMATION` (L618–624) and **5 buttons** in the default state (L631–637). Meta WhatsApp interactive reply messages allow **at most 3 buttons** per message.
4. **No explicit STOP opt-out footer** in `INITIAL_OFFER` or `REMINDER` (`GeminiConversationService.java`, L253–262), even though deterministic STOP handling is already implemented (`ConversationOrchestrator.java`, L173–189) and required by `GLOSSARY.md`.

---

## 2. Channel & Compliance Constraints

### 2.1 Meta WhatsApp Business Platform
- **Utility Template rules**: Failed-delivery notifications must be submitted in the **Utility** category — strictly transactional, event-triggered, and free of promotions, discounts, or upsells. Templates with promotional wording risk automatic re-categorization as **Marketing** (higher pricing).
- **Variable hygiene**: Variables (`{{1}}`, `{{2}}`, …) require surrounding context text and realistic sample values during review (no bare variable-only bodies).
- **24-hour customer service window**: Because an NDR is business-initiated (outside the 24-hour window), the **first outreach message** must use a pre-approved **Utility template**. Once the customer replies, a 24-hour customer service window opens for free-form AI replies and interactive session messages.
- **Character limits**:
  - Template body: max **1,024 characters**.
  - Template header/footer: max **60 characters**.
- **Interactive quick-reply button limits**:
  - Session interactive reply messages (inside 24h window): max **3 buttons**, label max **20 characters**, payload/ID max **256 characters**.
  - Template quick-reply buttons (outside 24h window): technically up to 10 total buttons (max 25 chars per label), **but keeping ≤ 3 buttons and ≤ 20 chars** ensures parity between template openers and in-window session messages and prevents collapsed UI on mobile devices.

### 2.2 India Messaging & Opt-Out Compliance
- **WhatsApp Business vs. TRAI/DLT**: WhatsApp operates over OTT data and is **not** subject to TRAI DLT template registration. Meta approves WhatsApp templates directly. However, **any SMS fallback** (e.g., if WhatsApp delivery fails) **does** fall under TRAI's TCCCPR / DLT rules (Principal Entity registration, `-S`/`-T` header suffixes, and DLT-approved templates).
- **Opt-in & DPDP alignment**: Collect explicit, non-pre-ticked opt-in stating the business name and channel (WhatsApp). Separate transactional/delivery updates from promotional consent.
- **Opt-out (`STOP`)**: Honor opt-outs immediately and irreversibly, sync to the TMS, and do **not** call AI models on `STOP` turns (already enforced by `StopDetectionService` + `ConversationOrchestrator.java`, L173–189). Include a concise opt-out footer on outbound utility templates to reduce user blocks/spam reports and protect WhatsApp quality rating.

### 2.3 Repository Guardrails (Non-Negotiable)
- **ADR-0001 (`docs/adr/0001-mandatory-pii-scrub-before-ai.md`)**: Every inbound text and any untrusted free text (`courier_remark`) must pass through `PiiProtectionService.scrub()` locally before any external AI call. Phone numbers, pincodes, emails, and address fragments stay local in Java/PostgreSQL (masked in logs).
- **ADR-0003 (`docs/adr/0003-structured-address-capture.md`)**: Never ask customers to type raw street addresses in chat. Address correction must open the structured **Address Card** and validate pincodes via TMS `/v1/pincodes/{pincode}`.
- **No Hinglish**: Opening copy is strictly **English (`EN`)**, **Hindi (`HI`, Devanagari)**, or **Tamil (`TA`)**.

---

## 3. Reason-Specific Opening Message Matrix (All 7 `NdrReason` Values)

Industry platforms (Shiprocket, Delhivery, ClickPost) all converge on the same pattern: map the carrier failure code to a **reason-specific prompt** that captures the exact missing input (date/slot, landmark/address, alternate contact, refusal confirmation, or dispute/fake-attempt check) rather than sending a generic "delivery failed" message.

### Safe Personalization Rules (Applied to Every Opener)
- `brand`: Display merchant name so the buyer recognizes the parcel immediately.
- `awb`: Always include so support and TMS actions reference the same shipment.
- `cod_amount`: Show `₹<amount>` for `CASH_UNAVAILABLE`, `ORDER_NOT_RECOGNIZED`, and `REFUSED_DELIVERY` (and optionally in other reasons when `payment_mode == COD`) so there are no surprises at the doorstep.
- `attempt_no`: Drives urgency wording (see Section 4).
- `courier_remark`: **Never paste raw.** Only append a short, sanitized, allow-listed summary hint (see Section 5) or omit if blank/unsafe.
- **Stop footer (all templates, ≤ 60 chars)**:
  - EN: `Reply STOP to opt out.`
  - HI: `संदेश बंद करने के लिए STOP लिखें।`
  - TA: `செய்திகளை நிறுத்த STOP என அனுப்பவும்.`

### Quick-Reply Button Limits Check
Every row uses **≤ 3 buttons** and every EN label is **≤ 20 characters**.

| `NdrReason` | Safe Context Used | Recommended `pendingActionType` | Quick-Reply Buttons (max 3, payload → label) |
|---|---|---|---|
| `CUSTOMER_UNAVAILABLE` | `brand`, `awb`, `attempt_no`, `offeredDate`/`slot`, safe `courier_remark` hint | `RESCHEDULE` | 1. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Tomorrow eve` (12)<br>2. `ACTION:RESCHEDULE_DAY_AFTER_MORN` → `Day after morn` (14)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `PHONE_UNREACHABLE` | `brand`, `awb`, `attempt_no`, `offeredDate`/`slot` (do **not** echo phone number) | `RESCHEDULE` | 1. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Tomorrow eve` (12)<br>2. `ACTION:RESCHEDULE_DAY_AFTER_MORN` → `Day after morn` (14)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `ADDRESS_ISSUE` | `brand`, `awb`, `attempt_no`, safe `courier_remark` hint (no raw address/pincode) | `ADDRESS_UPDATE` | 1. `ACTION:ADDRESS_CARD` → `Update address` (14)<br>2. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Tomorrow eve` (12)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `CASH_UNAVAILABLE` | `brand`, `awb`, `cod_amount`, `attempt_no`, `offeredDate`/`slot` | `PREPAID_SWITCH` | 1. `ACTION:SWITCH_PREPAID` → `Pay online` (10)<br>2. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Tomorrow eve` (12)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `REFUSED_DELIVERY` | `brand`, `awb`, `cod_amount`, `attempt_no` | `RTO_CONFIRM` | 1. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Keep order` (10)<br>2. `ACTION:CANCEL_RTO` → `Cancel order` (12)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `ORDER_NOT_RECOGNIZED` | `brand`, `awb`, `cod_amount`, `attempt_no` | `RTO_CONFIRM` | 1. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Keep order` (10)<br>2. `ACTION:CANCEL_RTO` → `Not my order` (12)<br>3. `ACTION:TALK_TO_HUMAN` → `Talk to human` (13) |
| `REQUESTED_RESCHEDULE` | `brand`, `awb`, `attempt_no`, `offeredDate`/`slot`, safe `courier_remark` hint | `RESCHEDULE` | 1. `ACTION:RESCHEDULE_TOMORROW_EVE` → `Tomorrow eve` (12)<br>2. `ACTION:RESCHEDULE_DAY_AFTER_MORN` → `Day after morn` (14)<br>3. `ACTION:ADDRESS_CARD` → `Update address` (14) |

*(Note: For `REFUSED_DELIVERY` and `ORDER_NOT_RECOGNIZED`, tapping `Keep order` routes to `ACTION:RESCHEDULE_TOMORROW_EVE` so the customer confirms a new slot rather than silently mutating the shipment. If a customer says the courier never actually visited, they tap `Talk to human` to trigger fake-attempt review per Shiprocket/Delhivery practice.)*

### Example Opening Copy (`EN` / `HI` Devanagari / `TA` — Attempt 1)

#### 1. `CUSTOMER_UNAVAILABLE`
- **EN**: Hi! We missed you while delivering your {brand} COD shipment ({awb}, ₹{cod_amount}). Would you like a reattempt on {slotText}? Reply STOP to opt out.
- **HI**: नमस्ते! आपके {brand} के COD शिपमेंट ({awb}, ₹{cod_amount}) की डिलीवरी के समय आप उपलब्ध नहीं थे। क्या हम {slotText} को दोबारा प्रयास करें? संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! உங்கள் {brand} COD பார்சல் ({awb}, ₹{cod_amount}) டெலிவரியின்போது நீங்கள் இல்லை. {slotText} அன்று மீண்டும் முயற்சிக்கலாமா? செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 2. `PHONE_UNREACHABLE`
- **EN**: Hi! Our courier couldn't reach you for your {brand} COD shipment ({awb}, ₹{cod_amount}). Please pick a delivery slot — does {slotText} work? Reply STOP to opt out.
- **HI**: नमस्ते! आपके {brand} के COD शिपमेंट ({awb}, ₹{cod_amount}) के लिए डिलीवरी पार्टनर आपसे संपर्क नहीं कर पाया। कृपया समय चुनें — क्या {slotText} ठीक रहेगा? संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! உங்கள் {brand} COD பார்சல் ({awb}, ₹{cod_amount}) தொடர்புகொள்ள முடியாததால் டெலிவரி செய்யப்படவில்லை. {slotText} அன்று மீண்டும் முயற்சிக்கலாமா? செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 3. `ADDRESS_ISSUE`
- **EN**: Hi! We couldn't locate the address for your {brand} COD shipment ({awb}). For your privacy, please update it using the secure Address Card instead of typing it in chat. Reply STOP to opt out.
- **HI**: नमस्ते! आपके {brand} के COD शिपमेंट ({awb}) का पता ढूंढने में परेशानी हुई। अपनी प्राइवेसी के लिए कृपया चैट में पता न लिखें — सुरक्षित एड्रेस कार्ड का उपयोग करें। संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! உங்கள் {brand} COD பார்சல் ({awb}) முகவரியை கண்டறிய முடியவில்லை. உங்கள் பாதுகாப்புக்காக சாட்டில் எழுதாமல் பாதுகாப்பான முகவரி படிவத்தில் புதுப்பிக்கவும். செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 4. `CASH_UNAVAILABLE`
- **EN**: Hi! Delivery for your {brand} COD shipment ({awb}) couldn't be completed because ₹{cod_amount} cash wasn't ready. Would you like to pay online (prepaid) or reattempt on {slotText}? Reply STOP to opt out.
- **HI**: नमस्ते! ₹{cod_amount} नकद तैयार न होने के कारण आपके {brand} के COD शिपमेंट ({awb}) की डिलीवरी नहीं हो पाई। क्या आप ऑनलाइन (प्रीपेड) भुगतान करना चाहेंगे या {slotText} को दोबारा प्रयास करें? संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! ₹{cod_amount} ரொக்கம் தயாராக இல்லாததால் உங்கள் {brand} COD பார்சல் ({awb}) டெலிவரி செய்யப்படவில்லை. ஆன்லைன் (Prepaid) கட்டணம் செலுத்தலாமா அல்லது {slotText} அன்று மீண்டும் முயற்சிக்கலாமா? செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 5. `REFUSED_DELIVERY`
- **EN**: Hi! Your {brand} COD shipment ({awb}, ₹{cod_amount}) was marked as refused. Before we return it (RTO), please confirm: would you like to keep and reschedule it, or cancel it? Reply STOP to opt out.
- **HI**: नमस्ते! आपका {brand} का COD शिपमेंट ({awb}, ₹{cod_amount}) अस्वीकृत दर्ज हुआ है। इसे वापस (RTO) भेजने से पहले कृपया पुष्टि करें: क्या आप इसे दोबारा डिलीवर कराना चाहते हैं या रद्द करना चाहते हैं? संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! உங்கள் {brand} COD பார்சல் ({awb}, ₹{cod_amount}) நிராகரிக்கப்பட்டதாக பதிவாகியுள்ளது. திருப்பி (RTO) அனுப்பும் முன் உறுதிப்படுத்துங்கள்: மீண்டும் டெலிவரி செய்யலாமா அல்லது ரத்து செய்யலாமா? செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 6. `ORDER_NOT_RECOGNIZED`
- **EN**: Hi! We tried to deliver a {brand} COD shipment ({awb}, ₹{cod_amount}) but it wasn't recognized. Could someone in your household have ordered it? Please confirm to keep or return it. Reply STOP to opt out.
- **HI**: नमस्ते! {brand} का COD शिपमेंट ({awb}, ₹{cod_amount}) पहचान में न आने के कारण डिलीवर नहीं हो पाया। क्या परिवार के किसी सदस्य ने यह ऑर्डर किया था? कृपया रखने या वापस (RTO) करने की पुष्टि करें। संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! {brand} COD பார்சல் ({awb}, ₹{cod_amount}) அடையாளம் தெரியாததால் டெலிவரி செய்யப்படவில்லை. குடும்பத்தில் யாராவது ஆர்டர் செய்திருப்பார்களா? வைத்துக்கொள்ளவா அல்லது திருப்பி அனுப்பவா என உறுதிப்படுத்துங்கள். செய்திகளை நிறுத்த STOP என அனுப்பவும்.

#### 7. `REQUESTED_RESCHEDULE`
- **EN**: Hi! As requested, we held your {brand} COD shipment ({awb}). Please confirm your preferred delivery slot — does {slotText} work? Reply STOP to opt out.
- **HI**: नमस्ते! आपके अनुरोध पर हमने {brand} का COD शिपमेंट ({awb}) रोक कर रखा है। कृपया पसंदीदा समय की पुष्टि करें — क्या {slotText} ठीक रहेगा? संदेश बंद करने के लिए STOP लिखें।
- **TA**: வணக்கம்! உங்கள் கோரிக்கைப்படி {brand} COD பார்சல் ({awb}) காத்திருப்பில் உள்ளது. விருப்பமான நேரத்தை உறுதிப்படுத்துங்கள் — {slotText} அன்று டெலிவரி செய்யலாமா? செய்திகளை நிறுத்த STOP என அனுப்பவும்.

---

## 4. How `attempt_no` Changes Tone & Urgency

Indian couriers (Shiprocket, Delhivery) enforce a **maximum of 3 forward delivery attempts** before auto-initiating RTO. Opening tone should scale accordingly while staying polite and non-coercive:

| `attempt_no` | Tone | Key Framing | Prefix / Suffix Adjustment |
|---|---|---|---|
| **Attempt 1** (default if null) | Helpful, calm, low-friction | Standard recovery; focus on convenience and choosing a slot. | Standard copy above (e.g., *"Hi! We missed you..."*). |
| **Attempt 2** | Clear, gently urgent | Highlight that this is the second failed attempt and offer an alternative (address card or prepaid switch) to avoid RTO. | EN: *"2nd attempt update: "*<br>HI: *"दूसरा प्रयास अपडेट: "*<br>TA: *"2வது முயற்சி அறிவிப்பு: "* |
| **Attempt 3+** (final attempt) | Concise, urgent, action-oriented | Explicitly state it is the **final attempt before Return to Origin (RTO)** so the customer acts immediately. Never threaten or pressure. | EN: *"Final attempt before return (RTO): "*<br>HI: *"वापसी (RTO) से पहले अंतिम प्रयास: "*<br>TA: *"திருப்பி அனுப்பும் (RTO) முன் இறுதி முயற்சி: "* |

---

## 5. Safe Handling of `courier_remark`

`courier_remark` is untrusted free text entered by a field rider or carrier API. It can contain:
- PII (customer phone numbers, alternate numbers, flat/street fragments, pincodes).
- Misleading or rude rider notes (e.g., *"customer rude"*, *"fake attempt"*).
- Prompt-injection-like text if forwarded directly to Gemini.

### Recommended Sanitization Pipeline (Java, Local Only)
1. **Length cap & control-char strip**: Trim, remove newlines/control characters, cap at `160` chars before storing in DB.
2. **Mandatory PII scrub on ingest**: Pass `courier_remark` through `PiiProtectionService.scrub()` **before** persisting `courier_remark_sanitized` (never log the raw value).
3. **Never inject raw `courier_remark` into customer-facing opener or Gemini prompts**: Instead, map it deterministically in Java to a small **safe hint enum** (e.g., `GATE_LOCKED`, `MISSING_LANDMARK`, `DOOR_CLOSED`, `WRONG_NUMBER`, `NO_CASH`, `NONE`) and display only approved localized phrasing.
4. **Ops visibility**: Store only the scrubbed `courier_remark_sanitized` for the Ops Agent console (`OPS` view), never exposing unredacted carrier PII to external AI providers.

---

## 6. Timing, Reminder Cadence & Opt-Out Footer

| Stage | Recommended Timing (IST) | Notes |
|---|---|---|
| **Initial Outreach (`OUTBOUND_INITIAL`)** | Within **15–30 minutes** of NDR webhook/ingest, inside **08:00–21:00 IST**. | Queue overnight NDRs for **08:30 IST** next morning to avoid late-night blocks/spam reports. |
| **Reminder 1 (`REMINDER`)** | **+4 hours** after opener if no reply (only within 08:00–21:00 IST). | Single concise follow-up referencing `brand`, `awb`, and same quick-reply buttons. |
| **Reminder 2 (Final)** | **Next morning 09:00–10:00 IST** (within the 24-hour NDR action window before auto-RTO). | Only if `status == WAITING_FOR_CUSTOMER` and not opted out/escalated. State clearly that no response may lead to RTO or human follow-up. |
| **Escalation / Stop** | **After 2 unanswered reminders**, mark for Ops Desk review (`ESCALATED` or awaiting manual call). | Do **not** spam beyond 1 opener + 2 reminders per NDR attempt. |
| **Opt-Out Footer** | Every outbound template (`INITIAL_OFFER`, `REMINDER`). | Max 60 chars, exact match to Section 3 (`STOP` triggers deterministic opt-out). |

---

## 7. Minimal Implementation Checklist for This Repo

1. **Flyway `V4__add_ndr_outreach_fields.sql`** (add to `shipments`):
   - `attempt_no INT NOT NULL DEFAULT 1`
   - `courier_remark_sanitized VARCHAR(160)`
   - `preferred_language VARCHAR(8)` (nullable; seeded from TMS `customer.preferred_language`)
2. **`Shipment.java` & `TmsService.java`**:
   - Add getters/setters for `attemptNo`, `courierRemarkSanitized`, `preferredLanguage`.
   - Pass `item.attemptNo()`, `item.courierRemark()`, `item.preferredLanguage()` from `pollNdrFeed()` (`TmsService.java`, L66–70) into `ingestNdr()`.
   - Scrub `courierRemark` with `piiProtectionService.scrub()` and cap to 160 chars before saving.
   - Normalize `preferredLanguage` (`EN`/`HI`/`TA`, fallback `EN`) when creating the `Conversation` instead of hardcoding `Language.EN` (`TmsService.java`, L116).
   - Sync `detail.optedOut()` inside `ensureEnriched()` (`TmsService.java`, L127–139) so opted-out shipments never receive initial outreach.
3. **`ConversationOrchestrator.java`**:
   - Update `sendInitialOutreach()` (L97–125) to pick `pendingActionType` by `shipment.getReasonCode()` (using the matrix in Section 3) instead of always `"RESCHEDULE"`.
   - Pass a lightweight context record (`brand`, `awb`, `codAmount`, `attemptNo`, `reasonCode`, `safeRemarkHint`, `offeredDate`, `offeredSlot`) into `GeminiConversationService`.
   - Cap `buildInteractiveButtons()` (L614–638) to **max 3 buttons** per message (and keep labels ≤ 20 chars) tailored to `reasonCode` when `WAITING_FOR_CUSTOMER`.
4. **`GeminiConversationService.java`**:
   - Replace the single generic `INITIAL_OFFER` block (L253–257) with reason-specific `INITIAL_OFFER_<NdrReason>` templates in `EN`, `HI` (Devanagari), and `TA`.
   - Prepend the `attempt_no` urgency prefix (Attempt 1 / Attempt 2 / Attempt 3+ final).
   - Append the localized `STOP` opt-out footer to `INITIAL_OFFER` and `REMINDER`.

---

## 8. Sources

### Primary External Documentation
- **Meta WhatsApp Business Platform — Interactive Reply Buttons (max 3 buttons, 20-char title limit, 256-char ID)**: https://developers.facebook.com/docs/whatsapp/cloud-api/guides/send-messages#interactive-messages
- **Meta WhatsApp Business Platform — Template Guidelines & Utility Category**: https://developers.facebook.com/docs/whatsapp/business-management-api/message-templates/components
- **Meta WhatsApp Business Platform — Message Template Limits (1,024-char body, 60-char header/footer)**: https://developers.facebook.com/docs/whatsapp/business-management-api/message-templates
- **Shiprocket NDR Management & Buyer Outreach Workflow (reasons, reattempt, address update, fake attempt, 3-attempt cap)**: https://support.shiprocket.in/support/solutions/articles/43000337456-how-to-take-action-on-ndr-shipments
- **Delhivery Last-Mile / NDR Package Action API & 3-attempt RTO policy**: https://delhivery-express-api-doc.readme.io/reference/ndr-package-action-api
- **ClickPost NDR Workflow & Automated Reason-Specific Outreach**: https://www.clickpost.ai/ndr-management
- **TRAI TCCCPR / DLT Regulatory Framework (India SMS/Voice vs. OTT WhatsApp distinction)**: https://www.trai.gov.in/

### Repository Files Cited
- `GLOSSARY.md`
- `docs/adr/0001-mandatory-pii-scrub-before-ai.md`
- `docs/adr/0003-structured-address-capture.md`
- `backend/src/main/java/com/dellivery/shipment/NdrReason.java`
- `backend/src/main/java/com/dellivery/shipment/Shipment.java`
- `backend/src/main/java/com/dellivery/tms/TmsDtos.java`
- `backend/src/main/java/com/dellivery/tms/TmsService.java`
- `backend/src/main/java/com/dellivery/safety/PiiProtectionService.java`
- `backend/src/main/java/com/dellivery/agent/ConversationOrchestrator.java`
- `backend/src/main/java/com/dellivery/agent/GeminiConversationService.java`
