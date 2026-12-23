package com.dellivery.tms;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public class TmsDtos {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsCustomer(
            String name,
            String phone,
            @JsonProperty("preferred_language") String preferredLanguage
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsAddress(
            String line1,
            String city,
            String pincode
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsNdrSummary(
            @JsonProperty("ndr_id") String ndrId,
            String awb,
            String brand,
            @JsonProperty("reason_code") String reasonCode,
            @JsonProperty("courier_remark") String courierRemark,
            @JsonProperty("attempt_no") Integer attemptNo,
            @JsonProperty("attempted_at") Instant attemptedAt,
            @JsonProperty("payment_mode") String paymentMode,
            @JsonProperty("cod_amount") BigDecimal codAmount,
            TmsCustomer customer,
            TmsAddress address
    ) {
        public String customerName() { return customer != null ? customer.name() : null; }
        public String customerPhone() { return customer != null ? customer.phone() : null; }
        public String customerCity() { return address != null ? address.city() : null; }
        public String customerPincode() { return address != null ? address.pincode() : null; }
        public String preferredLanguage() { return customer != null ? customer.preferredLanguage() : null; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsNdrPage(
            List<TmsNdrSummary> data,
            @JsonProperty("next_page") Integer nextPage
    ) {
        public List<TmsNdrSummary> items() { return data != null ? data : List.of(); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsTimelineEntry(
            Instant at,
            String event,
            String detail
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsShipmentDetail(
            String awb,
            String brand,
            String status,
            @JsonProperty("payment_mode") String paymentMode,
            @JsonProperty("cod_amount") BigDecimal codAmount,
            TmsAddress address,
            @JsonProperty("opted_out") Boolean optedOut,
            List<TmsTimelineEntry> timeline
    ) {
        public String city() { return address != null ? address.city() : null; }
        public String pincode() { return address != null ? address.pincode() : null; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsPincodeResult(
            String pincode,
            Boolean valid,
            boolean serviceable,
            String city,
            String state,
            boolean codAvailable
    ) {}

    public record TmsWriteResult(
            boolean success,
            boolean deduplicated,
            String idempotencyKey,
            String message,
            String mode
    ) {}

    public record TmsReattemptRequest(LocalDate date, String slot, String note) {}

    public record TmsAddressRequest(String line1, String landmark, String city, String pincode) {}

    public record TmsWebhookPayload(
            String eventType,
            String ndrId,
            String awb,
            String brand,
            String reasonCode,
            String paymentMode,
            BigDecimal codAmount,
            String customerName,
            String customerPhone,
            String customerPincode,
            String customerCity,
            Instant attemptedAt
    ) {}
}
