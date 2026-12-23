package com.dellivery.conversation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CustomerProfileKeyServiceTest {

    private final CustomerProfileKeyService service = new CustomerProfileKeyService("test-hmac-secret-salt-value-12345");

    @Test
    void distinctPhonesWithSameTailProduceDifferentKeys() {
        String k1 = service.computeKey("Acme", "9876540001");
        String k2 = service.computeKey("Acme", "9123450001");
        assertNotEquals(k1, k2);
        assertTrue(k1.startsWith("ck_"));
        assertTrue(k2.startsWith("ck_"));
    }

    @Test
    void sameBrandAndPhoneNormalizeToSameKey() {
        String base = service.computeKey("Acme", "9876543210");
        String withCountryCode = service.computeKey("acme", "+91 98765-43210");
        String withLeadingZero = service.computeKey("  ACME  ", "098765 43210");
        assertEquals(base, withCountryCode);
        assertEquals(base, withLeadingZero);
    }

    @Test
    void differentBrandsWithSamePhoneProduceDifferentKeys() {
        String k1 = service.computeKey("BrandA", "9876543210");
        String k2 = service.computeKey("BrandB", "9876543210");
        assertNotEquals(k1, k2);
    }

    @Test
    void differentSecretsProduceDifferentKeys() {
        CustomerProfileKeyService other = new CustomerProfileKeyService("different-hmac-secret-salt-67890");
        String k1 = service.computeKey("Acme", "9876543210");
        String k2 = other.computeKey("Acme", "9876543210");
        assertNotEquals(k1, k2);
    }

    @Test
    void missingOrUnknownPhoneReturnsNonCollidingFallbackKey() {
        String kNull1 = service.computeKey("Acme", null);
        String kNull2 = service.computeKey("Acme", null);
        String kBlank = service.computeKey("Acme", "   ");
        String kUnknown = service.computeKey("Acme", "unknown");
        String kNoDigits = service.computeKey("Acme", "******");

        assertNotEquals(kNull1, kNull2);
        assertNotEquals(kNull1, kBlank);
        assertNotEquals(kBlank, kUnknown);
        assertNotEquals(kUnknown, kNoDigits);
        assertTrue(kNull1.startsWith("cka_"));
        assertTrue(kUnknown.startsWith("cka_"));
    }

    @Test
    void awbScopedFallbackIsDeterministicPerAwbAndDistinctAcrossAwbs() {
        String a1 = service.computeKey("Acme", "unknown", "DLV-AWB-100");
        String a1Repeat = service.computeKey("Acme", null, "DLV-AWB-100");
        String a2 = service.computeKey("Acme", "unknown", "DLV-AWB-200");

        assertEquals(a1, a1Repeat);
        assertNotEquals(a1, a2);
        assertTrue(a1.startsWith("cka_"));
    }

    @Test
    void keyLengthFitsVarchar120AndNeverContainsRawPhoneDigits() {
        String rawPhone = "9876543210";
        String key = service.computeKey("Acme", "+91 " + rawPhone);
        String fallback = service.computeKey("Acme", "unknown", "AWB-1234567890");

        assertTrue(key.length() <= 120);
        assertTrue(fallback.length() <= 120);
        assertFalse(key.contains(rawPhone));
        assertFalse(key.contains("3210"));
    }
}
