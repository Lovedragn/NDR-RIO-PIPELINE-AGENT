package com.dellivery.tms;

import com.dellivery.config.AppProperties;
import com.dellivery.tms.TmsDtos.TmsReattemptRequest;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TmsClientTest {

    private MockRestServiceServer server;
    private TmsClient client;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties(
                new AppProperties.Cors("*"),
                new AppProperties.Jwt("secret", 24),
                new AppProperties.Tms("https://tms.example.test", "test-key", 30, false, 60000),
                new AppProperties.Gemini("", "", "", "", "", 0.8),
                new AppProperties.Rescue(180, 5, 60, 2, false),
                new AppProperties.Seed("a@b.c", "p", "c@d.e", "p")
        );
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new TmsClient(props, new TmsRateLimiter(props), builder);
    }

    @Test
    void postReattemptClassifies409ConflictAsTypedResult() {
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV123/reattempt"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andExpect(header("Idempotency-Key", "idem-1"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"slot_full\"}"));

        TmsWriteResult res = client.postReattempt(
                "DLV123",
                new TmsReattemptRequest(LocalDate.of(2026, 12, 24), "evening", "note"),
                "idem-1");

        assertFalse(res.success());
        assertEquals("CONFLICT_409", res.mode());
        assertEquals("idem-1", res.idempotencyKey());
        server.verify();
    }

    @Test
    void postReattemptClassifies422UnprocessableAsTypedResult() {
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV123/reattempt"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andExpect(header("Idempotency-Key", "idem-2"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"invalid_slot\"}"));

        TmsWriteResult res = client.postReattempt(
                "DLV123",
                new TmsReattemptRequest(LocalDate.of(2026, 12, 24), "evening", "note"),
                "idem-2");

        assertFalse(res.success());
        assertEquals("REJECTED_422", res.mode());
        server.verify();
    }

    @Test
    void postRtoHandlesNullReasonWithoutNpe() {
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV123/rto"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andExpect(header("Idempotency-Key", "idem-rto"))
                .andExpect(jsonPath("$.reason").value("CUSTOMER_REFUSED"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        TmsWriteResult res = client.postRto("DLV123", null, "idem-rto");
        assertTrue(res.success());
        server.verify();
    }
}
