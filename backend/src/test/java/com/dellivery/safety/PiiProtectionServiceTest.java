package com.dellivery.safety;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PiiProtectionServiceTest {

    private final PiiProtectionService service = new PiiProtectionService();

    @Test
    void scrubsPhonePincodeEmailAndAddressFragments() {
        String raw = "Call me at +91 9876543210 or mail foo@bar.com, Flat 302 Shanti Apartments near SBI ATM 560034";
        PiiScrubResult res = service.scrub(raw);

        assertTrue(res.redacted());
        assertFalse(res.sanitizedText().contains("9876543210"));
        assertFalse(res.sanitizedText().contains("560034"));
        assertFalse(res.sanitizedText().contains("foo@bar.com"));
        assertFalse(res.sanitizedText().contains("Flat 302"));
        assertTrue(res.sanitizedText().contains("[PHONE]"));
        assertTrue(res.sanitizedText().contains("[PINCODE]"));
        assertTrue(res.sanitizedText().contains("[EMAIL]"));
        assertTrue(res.sanitizedText().contains("[ADDRESS]"));
    }

    @Test
    void leavesCleanMessageUntouched() {
        PiiScrubResult res = service.scrub("Tomorrow evening works fine for me.");
        assertFalse(res.redacted());
        assertEquals("Tomorrow evening works fine for me.", res.sanitizedText());
    }
}
