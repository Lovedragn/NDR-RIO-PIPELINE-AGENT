package com.dellivery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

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
            boolean seedDemoData,
            String customerKeySecret
    ) {
        @ConstructorBinding
        public Rescue {}

        public Rescue(
                int estimatedRtoCostInr,
                int estimatedRescueCostInr,
                int reminderDelayMinutes,
                int maxReminders,
                boolean seedDemoData
        ) {
            this(estimatedRtoCostInr, estimatedRescueCostInr, reminderDelayMinutes, maxReminders, seedDemoData, null);
        }
    }

    public record Seed(
            String adminEmail,
            String adminPassword,
            String agentEmail,
            String agentPassword
    ) {}
}
