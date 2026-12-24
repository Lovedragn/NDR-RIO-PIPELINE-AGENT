package com.dellivery.conversation;

import com.dellivery.config.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * Generates compact, salted HMAC-SHA256 keys for cross-shipment {@link CustomerProfile} records.
 *
 * <p>Callers that possess the raw phone number (e.g., at ingest or inbound chat time) receive
 * exact, non-colliding HMAC keys without storing or logging the raw phone number anywhere.
 * Callers that only have a legacy masked phone string from {@code Shipment#getCustomerPhoneMasked()}
 * still hash deterministically without exposing raw phone digits. When the phone is missing, blank,
 * {@code "unknown"}, or contains no digits, a scoped fallback key ({@code cka_...}) based on the
 * shipment AWB (or a random UUID if AWB is absent) is returned so unrelated anonymous shipments
 * never share opted-out state or preference history.
 */
@Service
public class CustomerProfileKeyService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String DEFAULT_DEV_SECRET = "dev-only-customer-key-hmac-salt-change-in-prod";
    private static final String PHONE_KEY_PREFIX = "ck_";
    private static final String FALLBACK_KEY_PREFIX = "cka_";
    private static final int MAX_KEY_LENGTH = 120;
    private static final HexFormat HEX = HexFormat.of();

    private final byte[] secretBytes;

    @Autowired
    public CustomerProfileKeyService(AppProperties appProperties) {
        this(appProperties != null && appProperties.rescue() != null
                ? appProperties.rescue().customerKeySecret()
                : null);
    }

    public CustomerProfileKeyService(String secret) {
        String effective = (secret != null && !secret.isBlank()) ? secret : DEFAULT_DEV_SECRET;
        this.secretBytes = effective.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Computes a salted HMAC-SHA256 customer profile key for the given brand and phone string.
     * Falls back to a unique non-colliding key if the phone is null, blank, {@code "unknown"},
     * or contains no digits.
     */
    public String computeKey(String brand, String phoneOrMasked) {
        return computeKey(brand, phoneOrMasked, null);
    }

    /**
     * Computes a salted HMAC-SHA256 customer profile key for the given brand and phone string,
     * falling back to an AWB-scoped HMAC key if the phone is unusable.
     */
    public String computeKey(String brand, String phoneOrMasked, String fallbackAwb) {
        String normalizedPhone = normalizePhone(phoneOrMasked);
        if (normalizedPhone == null) {
            return buildFallbackKey(brand, fallbackAwb);
        }
        String normalizedBrand = normalizeBrand(brand);
        String key = PHONE_KEY_PREFIX + hmacHex(normalizedBrand + ":" + normalizedPhone);
        return truncateIfNeeded(key);
    }

    /**
     * Builds a non-colliding scoped key for anonymous/missing-phone shipments.
     * Uses AWB when present (deterministic per shipment), otherwise a random UUID.
     */
    public String buildFallbackKey(String brand, String awb) {
        String normalizedBrand = normalizeBrand(brand);
        String scope = (awb != null && !awb.isBlank())
                ? awb.trim().toLowerCase(Locale.ROOT)
                : UUID.randomUUID().toString();
        String key = FALLBACK_KEY_PREFIX + hmacHex(normalizedBrand + ":awb:" + scope);
        return truncateIfNeeded(key);
    }

    private String normalizeBrand(String brand) {
        if (brand == null || brand.isBlank()) {
            return "default";
        }
        return brand.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizePhone(String phoneOrMasked) {
        if (phoneOrMasked == null || phoneOrMasked.isBlank()) {
            return null;
        }
        String trimmed = phoneOrMasked.trim();
        if ("unknown".equalsIgnoreCase(trimmed)) {
            return null;
        }
        String digits = trimmed.replaceAll("\\D+", "");
        if (digits.isEmpty()) {
            return null;
        }
        if (digits.length() > 10) {
            return digits.substring(digits.length() - 10);
        }
        return digits;
    }

    private String hmacHex(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 customer profile key", ex);
        }
    }

    private String truncateIfNeeded(String key) {
        return key.length() <= MAX_KEY_LENGTH ? key : key.substring(0, MAX_KEY_LENGTH);
    }
}
