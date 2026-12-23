# Discovery Document — Dellivery NDR Rescue Pilot

**Project:** AI-Powered COD Shipment Rescue System (India AI Open — Round 2)  
**Client:** Dellivery Last-Mile Operations (Ritu Malhotra, Karan, Fatima)  
**Source Inputs:** `client_brief.md`, `kickoff_transcript.md`, `ndr_events.jsonl` (2,000 events), `sample_conversations.jsonl` (300 conversations), live TMS sandbox docs.

---

## 1. Operational Problem & Baseline

- **Failure rate:** ~18% of Cash on Delivery (COD) shipments fail on the first delivery attempt, generating an **NDR**.
- **Manual bottleneck:** A 40-person NDR desk in Gurugram calls customers from spreadsheets and reaches only **~35%** of them — often after the courier has already initiated **RTO**.
- **Unit economics:** Each preventable **RTO** costs brands **₹150–₹200** in two-way freight. High RTO rates drive brand churn.
- **Pilot dataset snapshot (`ndr_events.jsonl`, n = 2,000, 100% COD, 10 brands):**
  - `CUSTOMER_NOT_REACHABLE`: 757 (37.9%)
  - `ADDRESS_ISSUE`: 462 (23.1%)
  - `FUTURE_DELIVERY_REQUESTED`: 270 (13.5%)
  - `CUSTOMER_REFUSED`: 266 (13.3%)
  - `COD_NOT_READY`: 245 (12.3%)
  - Declared preferred language: `hi` 675, `null` 613, `en` 452, `ta` 260 (real replies also include Roman-script Hinglish).

## 2. Target Outcomes (4-Week Pilot)

| Metric | Baseline | Pilot Target |
| --- | --- | --- |
| RTO rate on pilot brands | ~31% | **< 24%** |
| Re-attempt success rate | ~35% reached | **> 70%** |
| Median time to resolve | Manual / late | **< 2 hours** |
| First customer outreach | Hours/days | **< 30 minutes** |
| Cost per rescued shipment | Manual desk | **< ₹10** (finance guardrail from kickoff call) |

## 3. Hard Business, Legal & Technical Constraints

1. **Privacy (Legal):** Never send customer phone numbers or raw addresses to third-party AI logs. Local **PII Scrub** runs before every AI call; address corrections use a structured card bypassing AI completely (**ADR-0001**, **ADR-0003**).
2. **STOP / Opt-Out (Legal):** Immediate deterministic detection across English, Hindi, Hinglish, and Tamil with zero AI calls, TMS `/opt-out` sync, one confirmation message, and permanent outbound block.
3. **No unauthorized promises:** Agents must never promise discounts, refunds, or free delivery (a prior desk discount promise resulted in brand chargebacks).
4. **Scheduling rules:** Reattempts must use the existing **AWB**, stay within **today to +3 days (IST)**, exclude **Sundays**, and use slots `morning`, `afternoon`, or `evening`.
5. **Pincode verification:** Always call `GET /v1/pincodes/{pincode}` before `POST /v1/shipments/{awb}/address` — invalid/unserviceable pincodes (e.g., 5-digit `41102`) must be rejected.
6. **Abuse & non-recognition:** Abusive messages close politely with zero TMS write-backs (`close_politely`). "Never ordered" replies check calmly about family members before confirming RTO.
7. **No spam:** At most **one reminder** on `no_reply`, then hand over to the human ops desk.
8. **TMS reliability:** Rate limit is **30 req/min/key** (`429` + `Retry-After`). Webhooks drop events, so paginated polling (`status=open`, `page=1..N`, `per_page=50`, following `next_page`) is mandatory. Every write carries a deterministic **`Idempotency-Key`** to survive 5xx retries without double-booking couriers.

## 4. Key Architectural Decisions & Risks

- **Two-tier AI + Java Brain:** **System One** (`gemini-decision-2` with deterministic fallback, **ADR-0002**) classifies intent/sentiment/escalation; **System Two** (generative Gemini with template fallback) drafts multilingual replies; **Java Spring Boot** enforces all business rules, validation, and TMS writes.
- **Lazy TMS enrichment (ADR-0004):** Ingestion avoids N+1 `GET /v1/shipments/{awb}` calls to stay comfortably within the 30 req/min budget.
- **Live TMS schema drift discovered & fixed:** Initial prototype DTOs assumed cursor pagination and camelCase write bodies; probing `https://d2fx6o52qv8n2b.cloudfront.net` revealed `page`/`per_page`/`next_page`, `data[]`, nested `customer`/`address`, `{"date","slot","note"}`, `{"line1","landmark","city","pincode"}`, `{"mode":"prepaid"}`, and `{}` for opt-out — all fixed and verified `200 OK` live.
- **Preview model risk:** Gemini Decision 2 Preview carries no Preview data residency commitment; therefore zero PII or raw addresses leave the backend even in pseudonymized form.

## 5. Pilot Rollout Plan

1. Configure live `TMS_API_KEY` and `GEMINI_API_KEY` in `.env` (never committed).
2. Run scheduled paginated polling + webhook receiver with deduplication on `ndr_id` and `awb`.
3. Enable English, Hindi, Hinglish, and Tamil flows with per-brand config (`brand_configs`).
4. Ops desk monitors escalations, `no_reply` handovers, and rescue cost per shipment in the Next.js control tower.
