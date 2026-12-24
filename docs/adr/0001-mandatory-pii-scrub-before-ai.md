# Mandatory Local PII Scrub Before All AI Calls

The client brief forbids sending customer phone numbers or raw addresses to third-party AI logs, and Gemini Decision 2 carries no data-residency commitment during Preview. Every inbound customer message passes through `PiiProtectionService` in Java to replace phones, pincodes, and address fragments with tokens (`[PHONE]`, `[PINCODE]`, `[ADDRESS]`) before any call to Decision 2 or the generative Gemini model. Raw values stay strictly local in Java/PostgreSQL (masked in logs) and address corrections are collected via structured inputs rather than free-text AI parsing.

## Considered Options

- **Send raw messages except on address-update turns**: rejected because customers often paste addresses or phone numbers before intent is classified.
- **Rely on AI prompts to ignore PII**: rejected because prompts cannot prevent sensitive data from reaching provider API logs.
