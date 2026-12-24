# Paginated NDR Ingest with Centralized Rate Limiter and Lazy Enrichment

Dellivery's TMS enforces 30 requests/minute per API key and webhooks may drop events. Fetching full shipment details eagerly for all 2,000 pilot NDR events would take over 66 minutes and risk exhausting quota needed for live customer write-backs. We ingest NDR summaries via paginated `GET /v1/ndr` under a centralized token-bucket rate limiter (honoring `Retry-After` on 429) and call `GET /v1/shipments/{awb}` lazily only when a conversation is opened or dispatched.
