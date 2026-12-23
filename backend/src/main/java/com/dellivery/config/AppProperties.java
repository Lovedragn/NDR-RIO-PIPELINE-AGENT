package com.dellivery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Cors cors,
        Jwt jwt,
        Tms tms,
        Gemini gemini,
        Rescue rescue,
        Seed seed
) {
    public record Cors(String allowedOrigins) {}

    public record Jwt(String secret, long expirationHours) {}

    public record Tms(
            String baseUrl,
            String apiKey,
            int rateLimitPerMinute,
            boolean pollEnabled,
            long pollIntervalMs
    ) {
        public boolean isLiveConfigured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }

    public record Gemini(
            String apiKey,
            String decisionModel,
            String generativeModel,
            String decisionUrl,
            String generativeUrl,
            double escalationThreshold
    ) {
        public boolean isLiveConfigured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }

    public record Rescue(
            int estimatedRtoCostInr,
            int estimatedRescueCostInr,
            int reminderDelayMinutes,
            int maxReminders,
            boolean seedDemoData
    ) {}

    public record Seed(
            String adminEmail,
            String adminPassword,
            String agentEmail,
            String agentPassword
    ) {}
}
