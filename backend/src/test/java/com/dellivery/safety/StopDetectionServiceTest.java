package com.dellivery.safety;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StopDetectionServiceTest {

    private final StopDetectionService service = new StopDetectionService();

    @Test
    void detectsOptOutAcrossLanguages() {
        assertTrue(service.isOptOut("STOP"));
        assertTrue(service.isOptOut("Please stop messaging me immediately"));
        assertTrue(service.isOptOut("msg mat karo bhai"));
        assertTrue(service.isOptOut("मैसेज बंद करो"));
        assertTrue(service.isOptOut("செய்தி அனுப்ப வேண்டாம்"));
        assertTrue(service.isOptOut("unsubscribe"));
    }

    @Test
    void doesNotFlagNormalMessages() {
        assertFalse(service.isOptOut("Tomorrow evening is fine"));
        assertFalse(service.isOptOut("Can I switch to online payment?"));
        assertFalse(service.isOptOut("My address is wrong"));
    }
}
