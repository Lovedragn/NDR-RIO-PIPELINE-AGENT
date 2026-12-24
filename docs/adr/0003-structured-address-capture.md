# Structured Address Capture Over Multilingual Free-Text Parsing

Required address fields (house number, street, landmark, city, pincode) cannot be sent to Gemini under ADR-0001, making free-text extraction across English, Hindi, Hinglish, and Tamil brittle in Java. When address correction is triggered, the UI offers a structured address card in the WhatsApp-style simulator (and step-by-step field prompts with deterministic Java validation as fallback), validating the pincode against TMS `/v1/pincodes/{pincode}` before any write-back.

## Consequences

- Address updates succeed reliably across all four languages with zero PII sent to AI providers.
- Simulator UX feels guided rather than pure free-text, matching real WhatsApp Flow / interactive form patterns.
