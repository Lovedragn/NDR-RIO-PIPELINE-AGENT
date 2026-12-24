package com.dellivery.agent;

import com.dellivery.config.AppProperties;
import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GeminiConversationServiceTest {

    private MockRestServiceServer server;
    private RoutingMetricsService metrics;
    private GeminiConversationService service;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties(
                new AppProperties.Cors("*"),
                new AppProperties.Jwt("secret", 24),
                new AppProperties.Tms("https://tms.example.test", "", 30, false, 60000),
                new AppProperties.Gemini(
                        "test-gemini-key",
                        "gemini-decision-test",
                        "gemini-test",
                        "https://gemini.example.test/models",
                        "https://gemini.example.test/models",
                        0.8
                ),
                new AppProperties.Rescue(180, 5, 60, 2, false),
                new AppProperties.Seed("a@b.c", "p", "c@d.e", "p")
        );
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        metrics = new RoutingMetricsService();
        service = new GeminiConversationService(props, metrics, builder);
    }

    @Test
    void templateOnlyHintsBypassGeminiCompletely() {
        String reply = service.generateReply(
                Language.EN, "REATTEMPT_CONFIRMED", "thanks", "DLV100",
                NdrReason.CUSTOMER_NOT_REACHABLE, LocalDate.of(2026, 12, 24), "evening",
                "", "", "", "RESOLVED", "COD", null
        );
        assertTrue(reply.contains("confirmed"));
        server.verify();
    }

    @Test
    void generateReplySendsApiKeyInHeaderWithoutQueryParamAndFallsBackWhenUnsafe() {
        String unsafeJson = """
                {
                  "candidates": [{
                    "finishReason": "STOP",
                    "content": { "parts": [{ "text": "You're all set! Here is a 50% discount." }] }
                  }]
                }
                """;
        server.expect(requestTo("https://gemini.example.test/models/gemini-test:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-gemini-key"))
                .andRespond(withSuccess(unsafeJson, MediaType.APPLICATION_JSON));

        String reply = service.generateReply(
                Language.EN, "EMPATHETIC_COMPLAINT", "need this for my birthday!", "DLV101",
                NdrReason.CUSTOMER_NOT_REACHABLE, LocalDate.of(2026, 12, 24), "evening",
                "", "", "", "WAITING_FOR_CONFIRMATION", "COD", null
        );

        assertTrue(reply.contains("for the birthday"));
        assertFalse(reply.contains("daughter"));
        assertFalse(reply.contains("discount"));
        server.verify();
    }

    @Test
    void refineSummaryUsesHeaderAuthAndRejectsOverlongSummary() {
        String overlong = "x".repeat(701);
        String okJson = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"" + overlong + "\"}]}}]}";

        server.expect(requestTo("https://gemini.example.test/models/gemini-test:generateContent"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-gemini-key"))
                .andRespond(withSuccess(okJson, MediaType.APPLICATION_JSON));

        assertNull(service.refineSummaryWithGemini("prev", "CUSTOMER: hi", "WAITING_FOR_CUSTOMER", "RESCHEDULE", "CALM"));
        server.verify();
    }

    @Test
    void reasonStarterReplyCoversAllFiveTmsReasonsAcrossAllThreeLanguages() {
        LocalDate date = LocalDate.of(2026, 12, 24);
        for (NdrReason reason : NdrReason.values()) {
            for (Language lang : Language.values()) {
                String msg = service.reasonStarterReply(lang, reason, "DLVA2ED100010", date, "evening");
                assertNotNull(msg);
                assertFalse(msg.isBlank(), "Expected non-blank starter for " + reason + " in " + lang);
                if (reason != NdrReason.ADDRESS_ISSUE) {
                    assertTrue(msg.contains("DLVA2ED100010"), "Expected AWB in starter for " + reason + " in " + lang);
                }
            }
        }
        String refusedEn = service.reasonStarterReply(Language.EN, NdrReason.CUSTOMER_REFUSED, "DLVA2ED100012", date, "evening");
        assertTrue(refusedEn.contains("RTO"));
        assertTrue(refusedEn.toLowerCase().contains("reschedule"));
        assertTrue(refusedEn.toLowerCase().contains("didn't place"));

        String codEn = service.reasonStarterReply(Language.EN, NdrReason.COD_NOT_READY, "DLVA2ED100010", date, "evening");
        assertTrue(codEn.toLowerCase().contains("prepaid"));
        assertTrue(codEn.toLowerCase().contains("cash"));
        server.verify();
    }
}
