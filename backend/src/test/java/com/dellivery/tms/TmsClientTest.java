package com.dellivery.tms;

import com.dellivery.config.AppProperties;
import com.dellivery.tms.TmsDtos.TmsAddressRequest;
import com.dellivery.tms.TmsDtos.TmsNdrPage;
import com.dellivery.tms.TmsDtos.TmsPincodeResult;
import com.dellivery.tms.TmsDtos.TmsReattemptRequest;
import com.dellivery.tms.TmsDtos.TmsShipmentDetail;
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

    @Test
    void checkPincodeHandlesLiveResponseWithoutCodAvailable() {
        server.expect(requestTo("https://tms.example.test/v1/pincodes/226087"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andRespond(withSuccess(
                        "{\"pincode\":\"226087\",\"valid\":true,\"serviceable\":true}",
                        MediaType.APPLICATION_JSON));

        TmsPincodeResult res = client.checkPincode("226087");

        assertEquals("226087", res.pincode());
        assertEquals(Boolean.TRUE, res.valid());
        assertTrue(res.serviceable());
        assertNull(res.codAvailable());
        assertTrue(res.isValidAndServiceable());
        assertFalse(res.isCodBlocked());
        server.verify();
    }

    @Test
    void checkPincodeBlocksCodOnlyWhenExplicitlyFalse() {
        server.expect(requestTo("https://tms.example.test/v1/pincodes/226088"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"pincode\":\"226088\",\"valid\":true,\"serviceable\":true,\"cod_available\":false}",
                        MediaType.APPLICATION_JSON));

        TmsPincodeResult res = client.checkPincode("226088");

        assertTrue(res.isValidAndServiceable());
        assertEquals(Boolean.FALSE, res.codAvailable());
        assertTrue(res.isCodBlocked());
        server.verify();
    }

    @Test
    void checkPincodeHandles404AsInvalidUnserviceable() {
        server.expect(requestTo("https://tms.example.test/v1/pincodes/000001"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        TmsPincodeResult res = client.checkPincode("000001");

        assertEquals(Boolean.FALSE, res.valid());
        assertFalse(res.serviceable());
        assertFalse(res.isValidAndServiceable());
        assertTrue(res.isCodBlocked());
        server.verify();
    }

    @Test
    void fetchNdrEventsParsesPaginationAndOrderItems() {
        String body = """
                {
                  "page": 1,
                  "per_page": 50,
                  "next_page": 2,
                  "data": [
                    {
                      "ndr_id": "NDR-900",
                      "awb": "DLV900",
                      "brand": "DemoBrand",
                      "reason_code": "CUSTOMER_UNAVAILABLE",
                      "payment_mode": "COD",
                      "cod_amount": 1299,
                      "customer": { "name": "A. Customer", "phone": "***0000", "preferred_language": "en" },
                      "address": { "line1": "10 Park St", "landmark": "Near Clock Tower", "city": "Lucknow", "pincode": "226087" },
                      "items": [
                        { "sku": "SKU-1", "name": "Cotton Kurta", "qty": 2 }
                      ]
                    }
                  ]
                }
                """;
        server.expect(requestTo("https://tms.example.test/v1/ndr?status=open&page=1&per_page=50"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        TmsNdrPage page = client.fetchNdrEvents(1, 50);

        assertEquals(1, page.page());
        assertEquals(50, page.perPage());
        assertEquals(2, page.nextPage());
        assertEquals(1, page.items().size());
        assertEquals("Near Clock Tower", page.items().get(0).address().landmark());
        assertEquals(1, page.items().get(0).items().size());
        assertEquals("SKU-1", page.items().get(0).items().get(0).sku());
        assertEquals("Cotton Kurta", page.items().get(0).items().get(0).name());
        assertEquals(2, page.items().get(0).items().get(0).qty());
        server.verify();
    }

    @Test
    void fetchShipmentParsesNextAttemptAndAddressLandmark() {
        String body = """
                {
                  "awb": "DLV901",
                  "brand": "DemoBrand",
                  "status": "REATTEMPT_SCHEDULED",
                  "payment_mode": "COD",
                  "cod_amount": 599,
                  "opted_out": false,
                  "address": { "line1": "12 MG Road", "landmark": "Opposite Mall", "city": "Lucknow", "pincode": "226087" },
                  "next_attempt": { "date": "2026-12-25", "slot": "evening" },
                  "payment_link": null,
                  "timeline": []
                }
                """;
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV901"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        TmsShipmentDetail detail = client.fetchShipment("DLV901");

        assertEquals("REATTEMPT_SCHEDULED", detail.status());
        assertEquals("Opposite Mall", detail.address().landmark());
        assertNotNull(detail.nextAttempt());
        assertEquals(LocalDate.of(2026, 12, 25), detail.nextAttempt().date());
        assertEquals("evening", detail.nextAttempt().slot());
        server.verify();
    }

    @Test
    void executeWriteParsesUpdatedShipmentJsonForReattemptAddressOptOutAndPrepaid() {
        String reattemptResp = """
                {
                  "awb": "DLV902",
                  "status": "REATTEMPT_SCHEDULED",
                  "payment_mode": "COD",
                  "next_attempt": { "date": "2026-12-24", "slot": "morning" },
                  "opted_out": false
                }
                """;
        String addressResp = """
                {
                  "awb": "DLV902",
                  "status": "NDR",
                  "address": { "line1": "22 Civil Lines", "landmark": "Near Post Office", "city": "Lucknow", "pincode": "226087" },
                  "opted_out": false
                }
                """;
        String optOutResp = """
                {
                  "awb": "DLV902",
                  "status": "NDR",
                  "opted_out": true
                }
                """;
        String prepaidResp = """
                {
                  "awb": "DLV902",
                  "status": "NDR",
                  "payment_mode": "PREPAID_PENDING",
                  "payment_link": "https://pay.dellivery.example/DLV902",
                  "next_attempt": null
                }
                """;

        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV902/reattempt"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(reattemptResp, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV902/address"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(addressResp, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV902/opt-out"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(optOutResp, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://tms.example.test/v1/shipments/DLV902/payment-mode"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(prepaidResp, MediaType.APPLICATION_JSON));

        TmsWriteResult reattempt = client.postReattempt(
                "DLV902",
                new TmsReattemptRequest(LocalDate.of(2026, 12, 24), "morning", "confirmed"),
                "idem-re");
        assertTrue(reattempt.success());
        assertTrue(reattempt.message().contains("REATTEMPT_SCHEDULED"));

        TmsWriteResult address = client.postAddressUpdate(
                "DLV902",
                new TmsAddressRequest("22 Civil Lines", "Near Post Office", "Lucknow", "226087"),
                "idem-addr");
        assertTrue(address.success());
        assertTrue(address.message().contains("NDR"));

        TmsWriteResult optOut = client.postOptOut("DLV902", "idem-opt");
        assertTrue(optOut.success());
        assertTrue(optOut.message().contains("NDR"));

        TmsWriteResult prepaid = client.postSwitchToPrepaid("DLV902", "idem-pay");
        assertTrue(prepaid.success());
        assertEquals("PREPAID_PENDING", prepaid.message());
        assertEquals("https://pay.dellivery.example/DLV902", prepaid.paymentLink());
        server.verify();
    }
}
