# Dellivery NDR Rescue — Complete Project Documentation

**Project:** AI-Powered COD Shipment Rescue System
**Competition:** India AI Open — Round 2
**Deadline:** December 27, 2026, 11:59 PM IST
**Development period:** 5 days
**Architecture:** Java Spring Boot + Next.js + PostgreSQL + Gemini Decision 2 + Gemini Generative Model

---

# 1. Project Overview

## Problem Statement

Dellivery experiences approximately 18% first-attempt delivery failures for Cash on Delivery (COD) shipments.

Currently:

- A 40-person NDR desk manually calls customers using spreadsheets.
- Only approximately 35% of customers are reached.
- Customers are often contacted after the shipment has already entered the return process.
- Each Return to Origin (RTO) costs the brand approximately ₹150–₹200.
- Brands are leaving Dellivery because of high RTO rates.

## Our Solution

Build an AI-powered NDR Rescue Agent that automatically contacts customers after a failed delivery attempt.

The agent will:

1. Understand why the delivery failed.
2. Contact the customer in their preferred language.
3. Understand the customer's response.
4. Offer appropriate delivery solutions.
5. Collect missing information.
6. Confirm the customer's preferred action.
7. Update Dellivery's TMS.
8. Allow human support agents to take over conversations.

## Primary Objective

Reduce preventable COD shipment returns by resolving delivery problems before shipments become irreversible RTO cases.

We are not creating new orders for normal reattempts. We will use the existing AWB and the TMS reattempt operation where supported.

---

# 2. Technology Stack

## Backend

- Java 21
- Spring Boot
- Spring Web
- Spring Data JPA / Hibernate
- PostgreSQL
- Spring RestClient
- Google Gen AI SDK or supported Decisions API REST integration
- Resilience4j
- JUnit 5
- Mockito
- Springdoc OpenAPI

## Frontend

- Next.js
- JavaScript
- Tailwind CSS
- shadcn/ui
- Lucide React

## AI Models

### System One — Gemini Decision 2

Model ID: `gemini-decision-2`

Purpose:

- Intent classification
- Sentiment classification
- Escalation detection
- Customer response classification
- Workflow selection
- RTO risk assessment
- Decision scoring
- Message routing

API: Gemini Decisions API.

Supported question types:

- `choice`: Select one option from predefined choices.
- `noul`: Yes/no decision.
- `score`: Evaluate against an ordered scoring rubric.

It returns probability information rather than generated conversational text.

### System Two — Gemini Generative Model

Purpose:

- Understand complicated customer messages.
- Generate natural customer replies.
- Extract permitted non-sensitive delivery information.
- Understand conversational context.
- Ask customers for missing information.
- Communicate in English, Hindi, Hinglish and Tamil.
- Clarify ambiguous customer requests.

The exact generative model version will be selected after checking API access, latency and cost.

### Java Decision Engine

Java is responsible for:

- Business rules.
- Conversation state.
- STOP enforcement.
- Pincode validation.
- Delivery date and slot validation.
- Confirmation requirements.
- Duplicate prevention.
- TMS operations.
- Human handover.
- Retry and idempotency.

**Important:** Neither AI model should directly execute unchecked shipment operations.

---

# 3. Overall Architecture

```text
                    DELLIVERY TMS
                         |
                         |
                 NDR EVENT / POLLING
                         |
                         v
              SPRING BOOT BACKEND
                         |
                         v
                NDR EVENT HANDLER
                         |
                         v
                CONVERSATION MANAGER
                         |
                         v
                  JAVA SAFETY LAYER
                 /       |        \
              STOP     PII       OPT-OUT
                         |
                         v
               GEMINI DECISION 2
                  SYSTEM ONE
                         |
          +--------------+--------------+
          |              |              |
          v              v              v
       INTENT         SENTIMENT       ROUTING
     CLASSIFICATION  CLASSIFICATION   DECISION
          |              |              |
          +--------------+--------------+
                         |
                         v
                JAVA DECISION ENGINE
                         |
                +--------+--------+
                |                 |
                v                 v
        GEMINI GENERATIVE      JAVA RULES
             MODEL
                |                 |
                v                 v
        UNDERSTANDING /       VALIDATION /
        REPLY GENERATION      BUSINESS LOGIC
                |                 |
                +--------+--------+
                         |
                         v
                 ACTION DISPATCHER
                         |
             +-----------+-----------+
             |           |           |
             v           v           v
          CUSTOMER     HUMAN        DELLIVERY
           REPLY       HANDOVER       TMS
             |           |           |
             +-----------+-----------+
                         |
                         v
                    POSTGRESQL
                         |
                         v
                    OPS DASHBOARD
```

This is a logical architecture. The Conversation Orchestrator decides which components need to run for each message. Both models are not required for every customer message.

---

# 4. How System One and System Two Work Together

## System One: Gemini Decision 2

Think of this as the decision-making layer.

Example customer message:

"I have called you ten times! Why haven't you delivered?"

Decision questions can include:

- Is the customer angry?
- Is the customer frustrated?
- Does the customer want to reschedule?
- Is human intervention required?
- Should the conversation continue automatically?

All these questions can be evaluated in one request against the same input.

Example conceptual result:

```json
{
  "sentiment": {
    "ANGRY": 0.92,
    "FRUSTRATED": 0.07,
    "CALM": 0.01
  },
  "escalation": {
    "HUMAN_HANDOVER": 0.96,
    "CONTINUE_AI": 0.04
  }
}
```

The actual API response contains typed answer objects and probability information. Java interprets those answers and applies calibrated thresholds.

## System Two: Gemini Generative Model

Think of this as the language and communication layer.

It handles:

- Understanding complicated messages.
- Asking clarification questions.
- Generating natural responses.
- Extracting permitted information.
- Handling multilingual communication.

Example:

Customer:
"Can you send it tomorrow evening?"

Gemini can understand the request and help produce a natural reply.

Java validates the requested date and slot.

## Important Difference

| Capability            | Decision 2            | Generative Gemini       | Java                     |
| --------------------- | --------------------- | ----------------------- | ------------------------ |
| Intent classification | Yes                   | Possible                | Rules when deterministic |
| Sentiment detection   | Yes                   | Possible                | Limited rules            |
| Escalation prediction | Yes                   | Possible                | Enforces decision        |
| Exact text extraction | Not its native output | Yes, subject to privacy | Local extraction         |
| Natural replies       | No                    | Yes                     | Templates                |
| Date validation       | No                    | Not authoritative       | Yes                      |
| Pincode validation    | No                    | No                      | TMS                      |
| STOP enforcement      | Not required          | Not required            | Yes                      |
| TMS write-back        | No                    | No                      | Yes                      |

---

# 5. Customer Conversation Scenarios

## Scenario 1: Customer Accepts a Delivery Slot

Customer:

"Okay, tomorrow evening is fine."

Decision 2:

```json
{
  "intent": "RESCHEDULE",
  "sentiment": "CALM",
  "customer_agreed": true
}
```

Java:

1. Loads the current conversation state.
2. Checks the offered delivery date and slot.
3. Determines whether explicit confirmation is still required.
4. Saves the pending delivery slot.

Gemini:

"Great! Would you like me to confirm tomorrow evening for your delivery?"

After confirmation, Java validates the date and calls the TMS reattempt endpoint.

## Scenario 2: Angry Customer

Customer:

"I have called you ten times! Why haven't you delivered?"

Decision 2:

- Sentiment: ANGRY
- Escalation: HUMAN_HANDOVER

Java:

1. Changes status to ESCALATED.
2. Assigns the conversation to the operations desk.
3. Stops automated negotiation.
4. Displays the conversation in the dashboard.

Gemini may generate a short apology if appropriate.

## Scenario 3: Address Correction

Customer:

"My address is wrong. It is Flat 302, Shanti Apartments, near SBI ATM."

Decision 2:

- Intent: ADDRESS_UPDATE
- Sentiment: CALM
- Next action: COLLECT_ADDRESS_DETAILS

Java checks which required fields are missing.

Customer is asked for the pincode.

**Privacy requirement:** The client brief prohibits sending customer phone numbers and addresses to third-party AI logs. Therefore, raw address information must not be sent to Decision 2 or Gemini. Use local Java extraction or structured customer input.

Java validates the pincode using Dellivery's pincode endpoint before updating TMS.

Required address fields:

- House number.
- Street or address line.
- Landmark.
- City.
- Pincode.

## Scenario 4: Prepaid Conversion

Customer:

"I don't have cash right now. Can I pay online?"

Decision 2:

- Intent: SWITCH_TO_PREPAID
- Sentiment: CALM
- Recommended action: OFFER_PREPAID

Gemini:

"Yes, you can switch to online payment. Would you like to proceed?"

Customer agrees.

Java calls the TMS payment-mode endpoint and handles the payment-link flow.

No discounts or refunds should be promised.

## Scenario 5: Customer Refuses Delivery

Customer:

"I don't want this product anymore."

Decision 2:

- Intent: REFUSE_DELIVERY
- Recommended action: CONFIRM_REFUSAL

Gemini asks for confirmation.

After confirmation, Java calls the TMS RTO endpoint.

## Scenario 6: STOP / Opt-Out

Customer:

"Stop messaging me."

Java handles this immediately, without waiting for an AI response.

```text
1. Detect STOP / opt-out.
2. Mark conversation OPTED_OUT.
3. Call TMS opt-out endpoint.
4. Block future outbound messages.
5. Record the opt-out event.
```

No further messages should be sent.

## Scenario 7: Abusive Customer

Customer sends abusive language.

Decision 2:

- Sentiment: ABUSIVE
- Escalation: TRUE
- Recommended action: CLOSE_POLITELY

Java closes or escalates according to the policy.

Gemini may generate a polite closing message, or Java may use a fixed template.

## Scenario 8: Customer Doesn't Recognize the Order

Customer:

"I never ordered this parcel."

Decision 2:

- Intent: ORDER_NOT_RECOGNIZED
- Next action: VERIFY_ORDER

Gemini:

"Sometimes another family member may have placed an order. Could you please check with them?"

If the customer insists they did not order it, Java follows the RTO policy.

Do not argue with the customer.

## Scenario 9: No Customer Response

This is a Java scheduling problem, not an AI conversation.

```text
NDR CREATED
     |
     v
INITIAL MESSAGE
     |
     v
WAIT FOR CUSTOMER
     |
     v
NO RESPONSE
     |
     v
SEND ONE REMINDER
     |
     v
STILL NO RESPONSE
     |
     v
HUMAN HANDOVER
```

Do not call either model repeatedly while waiting.

---

# 6. Language Support

The pilot requires:

- English.
- Hindi.
- Hinglish.
- Tamil.

The system should maintain the customer's preferred language throughout the conversation.

Example:

```json
{
  "language": "ta",
  "intent": "RESCHEDULE",
  "sentiment": "CALM"
}
```

The generative model produces the actual reply in the appropriate language.

Decision 2 has multilingual capabilities, but we must benchmark accuracy for all four languages instead of assuming equal performance.

We will test:

- Native Tamil.
- Native Hindi.
- Roman-script Hinglish.
- English.
- Spelling errors.
- Mixed-language messages.
- Informal language.

---

# 7. Conversation State Management

We should not start a separate persistent AI process for every customer.

Instead, maintain one conversation record per shipment rescue.

Suggested statuses:

```java
public enum ConversationStatus {
    CREATED,
    WAITING_FOR_CUSTOMER,
    COLLECTING_DETAILS,
    WAITING_FOR_CONFIRMATION,
    ACTION_PENDING,
    RESOLVED,
    ESCALATED,
    OPTED_OUT
}
```

Conversation example:

```json
{
  "conversation_id": "CONV001",
  "awb": "DLVSAMPLE100000",
  "status": "COLLECTING_DETAILS",
  "reason": "ADDRESS_ISSUE",
  "language": "en",
  "current_intent": "ADDRESS_UPDATE",
  "last_action": "ASKED_FOR_PINCODE"
}
```

For each incoming message:

1. Load the conversation from PostgreSQL.
2. Check STOP and privacy rules.
3. Retrieve relevant previous context.
4. Call Decision 2 when a decision is required.
5. Call Gemini when language understanding or response generation is required.
6. Validate the output in Java.
7. Save the message and updated conversation state.

Do not blindly send the entire conversation history every time. Use a concise context summary and relevant recent messages.

---

# 8. TMS Integration

Base URL:

`https://d2fx6o52qv8n2b.cloudfront.net`

Authentication:

```http
Authorization: Bearer YOUR_TMS_API_KEY
```

Important endpoints:

| Operation         | Method | Endpoint                           |
| ----------------- | ------ | ---------------------------------- |
| List NDR events   | GET    | `/v1/ndr`                          |
| Get shipment      | GET    | `/v1/shipments/{awb}`              |
| Reschedule        | POST   | `/v1/shipments/{awb}/reattempt`    |
| Update address    | POST   | `/v1/shipments/{awb}/address`      |
| Switch to prepaid | POST   | `/v1/shipments/{awb}/payment-mode` |
| Confirm RTO       | POST   | `/v1/shipments/{awb}/rto`          |
| Opt out           | POST   | `/v1/shipments/{awb}/opt-out`      |
| Check pincode     | GET    | `/v1/pincodes/{pincode}`           |
| Register webhook  | POST   | `/v1/webhooks`                     |

## Important TMS Rules

- Rate limit: 30 requests per minute per API key.
- NDR feed is paginated.
- Webhooks can drop events, so polling is also required.
- Retry transient 5xx failures with backoff.
- Respect `Retry-After` on 429 responses.
- Every write operation must use an `Idempotency-Key`.
- Reuse the same key when retrying the same logical operation.
- Never double-book a reattempt.
- Delivery dates must be today through three days ahead.
- Sundays are not allowed.
- Slots: morning, afternoon and evening.
- Check pincode serviceability before writing address changes.

## Idempotency Example

```http
Idempotency-Key: RESCHEDULE-CONV001-AWB100000
```

A retry of the same logical write must reuse the same key.

---

# 9. Database Design

Recommended PostgreSQL tables:

## shipments

Stores shipment and NDR details.

Fields:

- id
- awb
- ndr_id
- brand
- reason_code
- payment_mode
- cod_amount
- shipment_status
- attempted_at

## conversations

Stores conversation state.

Fields:

- id
- shipment_id
- status
- language
- current_intent
- escalation_status
- created_at
- updated_at

## messages

Stores conversation messages.

Fields:

- id
- conversation_id
- sender
- message_content
- created_at

Apply PII masking and retention controls to stored messages.

## shipment_events

Stores shipment activity and timeline.

Fields:

- id
- shipment_id
- event_type
- description
- created_at

## rescue_outcomes

Stores final rescue results.

Fields:

- id
- shipment_id
- conversation_id
- outcome
- rescued
- resolution_time
- estimated_cost

## idempotency_records

Stores logical write operations.

Fields:

- id
- idempotency_key
- operation_type
- shipment_id
- status
- created_at

Add a unique constraint to `idempotency_key`.

## brand_configs

Stores brand-specific settings.

Fields:

- id
- brand_name
- enabled_languages
- reminder_settings
- conversation_settings

---

# 10. Backend Package Structure

```text
backend/
└── src/main/java/com/dellivery/
    |
    ├── config/
    |
    ├── shipment/
    |   ├── ShipmentController.java
    |   ├── ShipmentService.java
    |   ├── ShipmentRepository.java
    |   └── Shipment.java
    |
    ├── conversation/
    |   ├── ConversationController.java
    |   ├── ConversationManager.java
    |   ├── ConversationRepository.java
    |   ├── Conversation.java
    |   └── Message.java
    |
    ├── agent/
    |   ├── ConversationOrchestrator.java
    |   ├── GeminiDecisionService.java
    |   ├── GeminiConversationService.java
    |   └── DecisionResult.java
    |
    ├── safety/
    |   ├── StopDetectionService.java
    |   ├── PiiProtectionService.java
    |   └── EscalationService.java
    |
    ├── tms/
    |   ├── TmsClient.java
    |   ├── TmsService.java
    |   ├── TmsRetryService.java
    |   └── IdempotencyService.java
    |
    ├── rescue/
    |   ├── RescueDecisionService.java
    |   └── RescueActionService.java
    |
    ├── timeline/
    |
    ├── analytics/
    |
    └── common/
```

---

# 11. Frontend — Operations Console

The operations team should have the ability to monitor and manage all NDR conversations.

## Dashboard

Metrics:

- Total NDR shipments.
- Customers contacted.
- Customers reached.
- Successful reattempts.
- Rescued shipments.
- RTO confirmations.
- Rescue percentage.
- Median resolution time.
- Estimated cost per rescued shipment.

## Shipments Page

Filter by:

- Brand.
- NDR reason.
- Shipment status.
- Conversation status.
- Language.
- Date.

## Conversation View

Display:

- Customer conversation.
- Shipment information.
- NDR reason.
- AI classification results.
- Current conversation state.
- Collected information.
- Shipment timeline.
- Human takeover button.

## Human Takeover

The operations agent can:

1. Open a conversation.
2. Review the message history.
3. Take over the conversation.
4. Pause automated replies.
5. Send manual messages.
6. Resolve or escalate the case.

## Analytics Page

Show:

- Brand-level RTO trends.
- NDR reason distribution.
- Rescue rate.
- Language distribution.
- Average resolution time.
- Cost per rescued shipment.

---

# 12. AI Cost and Token Optimization

Our objective is to avoid unnecessary generative model calls.

## Decision 2

Use one request to evaluate multiple questions:

- Intent.
- Sentiment.
- Escalation.
- Workflow.
- Customer agreement.

Decision 2 returns probabilities with zero generated output tokens.

Its announced price is $0.10 per million input tokens, and Google has announced a no-cost AI Studio tier for prototyping. Confirm the current applicable quota and billing before deployment.

## Generative Gemini

Call only when needed:

- Complex customer understanding.
- Non-sensitive information extraction.
- Multilingual response generation.
- Clarification.
- Ambiguous requests.

## Java

No AI calls required for:

- STOP detection.
- Date validation.
- Pincode checks.
- Reminder scheduling.
- Idempotency.
- TMS write-back.
- Metrics calculations.
- Conversation state transitions.

---

# 13. Privacy and Safety

These requirements are mandatory.

1. Never send customer phone numbers to third-party AI models.
2. Never send customer addresses to third-party AI models.
3. Mask PII in application logs.
4. Process sensitive address information locally.
5. STOP must be enforced immediately by Java.
6. Never message an opted-out customer again.
7. Never promise discounts.
8. Never promise refunds.
9. Never promise free delivery.
10. Never perform a shipment write without validation.
11. Confirm customer consent before rescheduling or changing payment mode.
12. Hand over unresolved conversations to humans.
13. Politely close abusive conversations.
14. Do not argue with customers who say they did not order the shipment.

**Additional model-provider consideration:** Gemini Decision 2 is currently Preview, and its documentation says there is no data residency commitment during Preview. Do not send customer PII or other restricted data to it. Evaluate the competition's privacy requirements before sending even pseudonymized conversation content.

---

# 14. Evaluation Strategy

The pilot pack contains:

- 2,000 NDR events.
- 300 sample conversations.
- English, Hindi, Hinglish and Tamil.
- Multiple NDR reason categories.
- Expected gold outcomes for the 300 sample conversations.

We will use these conversations to evaluate the agent.

## Evaluation Metrics

### Decision Model

- Intent accuracy.
- Sentiment accuracy.
- Escalation precision.
- Escalation recall.
- Language-specific accuracy.
- Confidence calibration.

### Generative Model

- Reply relevance.
- Correct information extraction.
- Multilingual response quality.
- No false promises.
- Appropriate clarification questions.

### End-to-End Agent

- Gold outcome match.
- Successful TMS write-backs.
- Duplicate write prevention.
- Correct STOP enforcement.
- Conversation resolution time.

Suggested split:

- 240 development examples.
- 60 holdout examples.

Stratify by language and gold action where possible. Do not repeatedly tune against the holdout set.

---

# 15. Five-Day Implementation Plan

## Day 1 — Foundation and Discovery

- Create public GitHub repository.
- Create Spring Boot project.
- Create Next.js project.
- Configure PostgreSQL.
- Create database entities.
- Create `.env.example`.
- Read and document TMS API.
- Implement TMS client.
- Build NDR ingestion.
- Write discovery documentation.

## Day 2 — AI Decision and Conversation Engine

- Integrate Gemini Decision 2.
- Integrate Gemini generative model.
- Implement intent classification.
- Implement sentiment classification.
- Implement escalation classification.
- Implement multilingual handling.
- Implement conversation state management.
- Create WhatsApp-style simulator.

## Day 3 — Rescue Operations

- Implement reason-specific conversation flows.
- Implement address collection and local extraction.
- Implement pincode verification.
- Implement rescheduling.
- Implement prepaid conversion.
- Implement RTO confirmation.
- Implement idempotent write-backs.
- Implement STOP and PII protections.

## Day 4 — Operations Dashboard

- Build dashboard.
- Build shipment list.
- Build conversation view.
- Build human takeover.
- Build shipment timeline.
- Build analytics.
- Implement reminder scheduling.
- Test complete workflows.

## Day 5 — Evaluation and Deployment

- Evaluate all 300 sample conversations.
- Test all four languages.
- Test TMS failure and retry scenarios.
- Test idempotency.
- Test STOP enforcement.
- Fix critical bugs.
- Deploy frontend and backend.
- Complete README.
- Add architecture diagram.
- Add test logins.
- Add AI usage log.
- Record demo.

---

# 16. Competition Deliverables

Mandatory:

- Discovery document (maximum two pages).
- Architecture document.
- Data model.
- Spring Boot backend.
- Next.js operations dashboard.
- TMS integration.
- Reason-specific AI conversation flows.
- Multilingual communication.
- Human takeover.
- Timeline and write-back.
- Safety and PII protection.
- README.
- `.env.example`.
- Test logins.
- Test log.
- AI usage log.

Good-to-have:

- Evaluation harness.
- Cost per rescue calculation.
- Per-brand configuration.
- Voice fallback.
- Pincode serviceability.
- Native Tamil and Hindi scripts.

---

# 17. Important Architectural Decisions

| Decision                             | Reason                                                                 |
| ------------------------------------ | ---------------------------------------------------------------------- |
| Modular monolith                     | Faster to build and maintain in five days                              |
| Spring Boot                          | Existing Java expertise                                                |
| PostgreSQL                           | Persistent conversation and shipment data                              |
| Decision 2                           | Fast structured classification and routing                             |
| Gemini generative model              | Natural multilingual conversation                                      |
| Java state machine                   | Reliable business-rule enforcement                                     |
| No separate Python service initially | Avoid extra deployment complexity                                      |
| No Kafka initially                   | Not necessary for the pilot                                            |
| No Kubernetes initially              | Avoid unnecessary infrastructure                                       |
| WhatsApp-style simulator             | Demonstrate workflow without requiring production WhatsApp integration |

---

# 18. Final System Design

Our final design has five main responsibilities:

**1. Gemini Decision 2 — System One**

Fast decisions, classification, routing, escalation and prediction.

**2. Gemini Generative Model — System Two**

Natural language understanding, permitted extraction and multilingual replies.

**3. Java Spring Boot — Application Brain**

Business rules, conversation state, validation, safety and action execution.

**4. PostgreSQL — Persistent Memory**

Shipment data, conversations, messages, decisions and event timelines.

**5. Next.js — Operations Interface**

Dashboard, shipment monitoring, human takeover and analytics.

The fundamental rule:

**AI understands and recommends. Java validates and executes. TMS performs the actual shipment operation.**

The project's success is measured by the number of preventable COD returns rescued, not by how many AI calls or conversations we generate.
