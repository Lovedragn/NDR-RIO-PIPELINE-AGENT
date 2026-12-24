# Decision Classifier Interface with Resilience4j Fallback

`gemini-decision-2` is a Preview API whose access, quota, and latency can vary during a 5-day build and live demo. `ConversationOrchestrator` depends on a `DecisionClassifier` interface with `GeminiDecisionService` as primary, backed by a Resilience4j circuit breaker and `FallbackDecisionService` (using deterministic multilingual rules, and optional generative structured JSON fallback). This keeps the probability contract intact while guaranteeing critical flows still route cleanly if the Preview API is unavailable or unconfigured.

## Considered Options

- **Hard-couple directly to Gemini Decision 2**: rejected because a single Preview API outage or missing key breaks all message routing.
- **Drop Decision 2 and use only generative Gemini**: rejected because Decision 2 avoids generated output tokens and cleanly separates classification from prose.
