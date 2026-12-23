package com.dellivery.tms;

import com.dellivery.config.AppProperties;
import com.dellivery.tms.TmsDtos.*;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Low-level client for Dellivery TMS API.
 * Enforces centralized 30 req/min rate limiting, Retry-After handling on 429,
 * transient 5xx backoff via Resilience4j, and Idempotency-Key headers on every write.
 * Falls back cleanly to deterministic MOCK mode when TMS_API_KEY is not configured.
 */
@Component
public class TmsClient {

    private static final Logger log = LoggerFactory.getLogger(TmsClient.class);

    private static final Set<String> UNSERVICEABLE_MOCK_PINCODES = Set.of("999999", "000000", "110000");

    private final AppProperties.Tms tmsProps;
    private final TmsRateLimiter rateLimiter;
    private final RestClient restClient;
    private final Retry retry;

    public TmsClient(AppProperties properties, TmsRateLimiter rateLimiter, RestClient.Builder builder) {
        this.tmsProps = properties.tms();
        this.rateLimiter = rateLimiter;
        this.restClient = builder
                .baseUrl(tmsProps.baseUrl())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();

        RetryConfig config = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(400))
                .retryExceptions(HttpServerErrorException.class)
                .build();
        this.retry = Retry.of("tmsClient", config);
    }

    public boolean isLive() {
        return tmsProps.isLiveConfigured();
    }

    public TmsNdrPage fetchNdrEvents(Integer pageNumber, int perPage) {
        if (!isLive()) {
            return new TmsNdrPage(List.of(), null);
        }
        acquireOrThrow();
        int safePage = pageNumber != null && pageNumber > 0 ? pageNumber : 1;
        int safePerPage = Math.max(1, Math.min(perPage, 50));
        return Retry.decorateSupplier(retry, () -> {
            try {
                String uri = "/v1/ndr?status=open&page=" + safePage + "&per_page=" + safePerPage;
                TmsNdrPage page = restClient.get()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tmsProps.apiKey())
                        .retrieve()
                        .body(TmsNdrPage.class);
                return page != null ? page : new TmsNdrPage(List.of(), null);
            } catch (HttpClientErrorException e) {
                handle429(e);
                throw e;
            }
        }).get();
    }

    public TmsShipmentDetail fetchShipment(String awb) {
        if (!isLive()) {
            return new TmsShipmentDetail(awb, "MOCK", "NDR", "COD", null,
                    new TmsAddress(null, "Bengaluru", "560034"), false, List.of());
        }
        acquireOrThrow();
        return Retry.decorateSupplier(retry, () -> {
            try {
                TmsShipmentDetail detail = restClient.get()
                        .uri("/v1/shipments/{awb}", awb)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tmsProps.apiKey())
                        .retrieve()
                        .body(TmsShipmentDetail.class);
                return detail != null ? detail : new TmsShipmentDetail(awb, null, "NDR", "COD", null, null, false, List.of());
            } catch (HttpClientErrorException e) {
                handle429(e);
                throw e;
            }
        }).get();
    }

    public TmsPincodeResult checkPincode(String pincode) {
        if (!isLive()) {
            boolean serviceable = pincode != null
                    && pincode.matches("[1-9]\\d{5}")
                    && !UNSERVICEABLE_MOCK_PINCODES.contains(pincode);
            String city = mockCityForPincode(pincode);
            return new TmsPincodeResult(pincode, serviceable, serviceable, city, serviceable ? "IN" : "UNKNOWN", serviceable);
        }
        acquireOrThrow();
        return Retry.decorateSupplier(retry, () -> {
            try {
                TmsPincodeResult res = restClient.get()
                        .uri("/v1/pincodes/{pincode}", pincode)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tmsProps.apiKey())
                        .retrieve()
                        .body(TmsPincodeResult.class);
                return res != null ? res : new TmsPincodeResult(pincode, false, false, null, null, false);
            } catch (HttpClientErrorException.NotFound e) {
                return new TmsPincodeResult(pincode, false, false, null, null, false);
            } catch (HttpClientErrorException e) {
                handle429(e);
                throw e;
            }
        }).get();
    }

    public TmsWriteResult postReattempt(String awb, TmsReattemptRequest body, String idempotencyKey) {
        return executeWrite("/v1/shipments/" + awb + "/reattempt", body, idempotencyKey,
                "Reattempt scheduled for " + body.date() + " (" + body.slot() + ")");
    }

    public TmsWriteResult postAddressUpdate(String awb, TmsAddressRequest body, String idempotencyKey) {
        return executeWrite("/v1/shipments/" + awb + "/address", body, idempotencyKey,
                "Address updated for pincode " + body.pincode());
    }

    public TmsWriteResult postSwitchToPrepaid(String awb, String idempotencyKey) {
        String path = "/v1/shipments/" + awb + "/payment-mode";
        Map<String, String> body = Map.of("mode", "prepaid");
        if (!isLive()) {
            String mockLink = "https://pay.dellivery.example/" + awb;
            log.info("[TMS MOCK] POST {} key={} payment_mode=PREPAID_PENDING payment_link={}", path, idempotencyKey, mockLink);
            return new TmsWriteResult(true, false, idempotencyKey, "PREPAID_PENDING", "MOCK", mockLink);
        }
        acquireOrThrow();
        return Retry.decorateSupplier(retry, () -> {
            try {
                TmsShipmentDetail detail = restClient.post()
                        .uri(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tmsProps.apiKey())
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(TmsShipmentDetail.class);
                String paymentMode = detail != null && detail.paymentMode() != null
                        ? detail.paymentMode()
                        : "PREPAID_PENDING";
                String paymentLink = detail != null ? detail.paymentLink() : null;
                return new TmsWriteResult(true, false, idempotencyKey, paymentMode, "LIVE", paymentLink);
            } catch (HttpClientErrorException.Conflict e) {
                log.warn("TMS returned 409 Conflict for POST {} key={}: {}", path, idempotencyKey, e.getResponseBodyAsString());
                return new TmsWriteResult(false, false, idempotencyKey, e.getResponseBodyAsString(), "CONFLICT_409");
            } catch (HttpClientErrorException.UnprocessableEntity e) {
                log.warn("TMS returned 422 Unprocessable for POST {} key={}: {}", path, idempotencyKey, e.getResponseBodyAsString());
                return new TmsWriteResult(false, false, idempotencyKey, e.getResponseBodyAsString(), "REJECTED_422");
            } catch (HttpClientErrorException e) {
                handle429(e);
                throw e;
            }
        }).get();
    }

    public TmsWriteResult postRto(String awb, String reason, String idempotencyKey) {
        String safeReason = (reason != null && !reason.isBlank()) ? reason : "CUSTOMER_REFUSED";
        return executeWrite("/v1/shipments/" + awb + "/rto",
                Map.of("reason", safeReason), idempotencyKey,
                "RTO confirmed for AWB " + awb);
    }

    public TmsWriteResult postOptOut(String awb, String idempotencyKey) {
        return executeWrite("/v1/shipments/" + awb + "/opt-out",
                Map.of(), idempotencyKey,
                "Customer opt-out synced to TMS for AWB " + awb);
    }

    private TmsWriteResult executeWrite(String path, Object body, String idempotencyKey, String successSummary) {
        if (!isLive()) {
            log.info("[TMS MOCK] POST {} key={} summary={}", path, idempotencyKey, successSummary);
            return new TmsWriteResult(true, false, idempotencyKey, successSummary, "MOCK");
        }
        acquireOrThrow();
        return Retry.decorateSupplier(retry, () -> {
            try {
                TmsShipmentDetail detail = restClient.post()
                        .uri(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tmsProps.apiKey())
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(TmsShipmentDetail.class);
                String message = (detail != null && detail.status() != null && !detail.status().isBlank())
                        ? successSummary + " (status=" + detail.status() + ")"
                        : successSummary;
                String paymentLink = detail != null ? detail.paymentLink() : null;
                return new TmsWriteResult(true, false, idempotencyKey, message, "LIVE", paymentLink);
            } catch (HttpClientErrorException.Conflict e) {
                log.warn("TMS returned 409 Conflict for POST {} key={}: {}", path, idempotencyKey, e.getResponseBodyAsString());
                return new TmsWriteResult(false, false, idempotencyKey, e.getResponseBodyAsString(), "CONFLICT_409");
            } catch (HttpClientErrorException.UnprocessableEntity e) {
                log.warn("TMS returned 422 Unprocessable for POST {} key={}: {}", path, idempotencyKey, e.getResponseBodyAsString());
                return new TmsWriteResult(false, false, idempotencyKey, e.getResponseBodyAsString(), "REJECTED_422");
            } catch (HttpClientErrorException e) {
                handle429(e);
                throw e;
            }
        }).get();
    }

    private void acquireOrThrow() {
        if (!rateLimiter.tryAcquire()) {
            throw new TmsRateLimitException("TMS rate limit reached (30 req/min budget exhausted). Retry shortly.");
        }
    }

    private void handle429(HttpClientErrorException e) {
        if (e.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
            String retryAfter = e.getResponseHeaders() != null
                    ? e.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)
                    : null;
            long seconds = 60;
            if (retryAfter != null) {
                try {
                    seconds = Long.parseLong(retryAfter.trim());
                } catch (NumberFormatException ignored) {
                    seconds = 60;
                }
            }
            rateLimiter.recordRetryAfterSeconds(seconds);
            log.warn("TMS returned 429; honoring Retry-After={}s", seconds);
        }
    }

    private String mockCityForPincode(String pincode) {
        if (pincode == null || pincode.length() < 2) return "Unknown";
        return switch (pincode.substring(0, 2)) {
            case "11", "12", "20" -> "Delhi NCR";
            case "40" -> "Mumbai";
            case "41" -> "Pune";
            case "50" -> "Hyderabad";
            case "56" -> "Bengaluru";
            case "60" -> "Chennai";
            case "70" -> "Kolkata";
            default -> "India";
        };
    }

    public static class TmsRateLimitException extends RuntimeException {
        public TmsRateLimitException(String message) {
            super(message);
        }
    }
}
