package com.dellivery.common;

import com.dellivery.config.AppProperties;
import com.dellivery.tms.TmsRateLimiter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
public class HealthController {

    private final AppProperties properties;
    private final TmsRateLimiter rateLimiter;

    public HealthController(AppProperties properties, TmsRateLimiter rateLimiter) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "service", "dellivery-ndr-rescue",
                "tmsMode", properties.tms().isLiveConfigured() ? "LIVE" : "MOCK",
                "tmsAvailableQuotaPerMin", rateLimiter.availableSlots(),
                "geminiMode", properties.gemini().isLiveConfigured() ? "LIVE" : "FALLBACK_RULES",
                "timestamp", Instant.now().toString()
        );
    }
}
