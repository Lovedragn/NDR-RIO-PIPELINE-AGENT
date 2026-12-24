# Dellivery NDR Rescue

AI-assisted recovery for failed Cash on Delivery (COD) shipments before they become irreversible Return to Origin (RTO) losses.

## Language

**NDR (Non-Delivery Report)**:
A failed delivery attempt event reported by the **TMS** for a **Shipment**, carrying a reason code and attempt timestamp.
_Avoid_: Failed ticket, exception row

**Shipment**:
A parcel tracked by a unique **AWB** whose **COD** delivery has failed and may still be rescued before **RTO**.
_Avoid_: Order, package record

**AWB (Air Waybill)**:
The unique carrier tracking identifier assigned to a **Shipment**. All reattempts reuse the existing AWB rather than creating a new order.
_Avoid_: Order ID, tracking ticket

**RTO (Return to Origin)**:
The irreversible process of shipping a failed **Shipment** back to the brand warehouse, costing roughly ₹150–₹200 per event.
_Avoid_: Refund, cancellation

**Rescue**:
A resolved **Conversation** outcome that avoids **RTO** via a confirmed reattempt slot, validated address correction, or prepaid conversion.
_Avoid_: Recovery job, ticket close

**Conversation**:
The single persisted rescue thread for one **Shipment**'s **NDR**, holding its state machine status, preferred language, and message history.
_Avoid_: Chat session, AI process

**NDR Reason**:
The structured failure category from the **TMS** (such as address issue, customer unavailable, refused, or cash unavailable) that drives which rescue flow runs.
_Avoid_: Error code, failure note

**System One (Decision Classifier)**:
The fast structured-decision layer (Gemini Decision 2 with fallback) that returns typed probabilities for intent, sentiment, escalation, and agreement without generating prose.
_Avoid_: Chatbot, prompt model

**System Two (Conversation Model)**:
The generative language layer that understands complex non-sensitive phrasing and drafts natural replies in English, Hindi, or Tamil.
_Avoid_: Decision engine, rules engine

**PII Scrub**:
The mandatory local redaction step run before any external AI call, replacing phone numbers, pincodes, and address fragments with neutral placeholders.
_Avoid_: Log filtering, anonymization pass

**Opt-Out (STOP)**:
An immediate, irreversible customer request to stop receiving messages, handled deterministically without calling AI models and synced to the **TMS**.
_Avoid_: Mute, snooze

**Human Takeover**:
An **Ops Agent** action that pauses automated AI replies on a **Conversation** and transfers outbound messaging to a human.
_Avoid_: Admin override, escalation flag

**Idempotency Key**:
A deterministic identifier attached to every logical **TMS** write operation so retries never double-book reattempts, address updates, payment switches, or **RTO** confirmations.
_Avoid_: Request ID, retry token

**Ops Agent**:
A Dellivery support desk user who monitors **NDR** queues, reviews AI classifications, and handles **Human Takeover** threads in the ops console.
_Avoid_: Admin user, CSR bot

**Context Summary**:
A short compressed summary of older PII-scrubbed turns stored on a **Conversation**, keeping external AI prompts within a bounded context window alongside the most recent turns.
_Avoid_: Full chat log, prompt dump

**Customer Profile**:
A lightweight cross-**Shipment** record keyed by customer identity holding only preferred language, opt-out state, and prior outcome counts — never raw chat transcripts from previous **AWB** threads.
_Avoid_: Global chat history, merged thread
