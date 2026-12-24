package com.dellivery.tms;

import com.fasterxml.jackson.annotation.JsonAlias;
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
            String landmark,
            String city,
            String pincode
    ) {
        public TmsAddress(String line1, String city, String pincode) {
            this(line1, null, city, pincode);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsOrderItem(
            String sku,
            String name,
            Integer qty
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsNextAttempt(
            LocalDate date,
            String slot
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
            TmsAddress address,
            List<TmsOrderItem> items
    ) {
        public TmsNdrSummary(String ndrId, String awb, String brand, String reasonCode,
                             String courierRemark, Integer attemptNo, Instant attemptedAt,
                             String paymentMode, BigDecimal codAmount, TmsCustomer customer,
                             TmsAddress address) {
            this(ndrId, awb, brand, reasonCode, courierRemark, attemptNo, attemptedAt,
                    paymentMode, codAmount, customer, address, null);
        }

        public String customerName() { return customer != null ? customer.name() : null; }
        public String customerPhone() { return customer != null ? customer.phone() : null; }
        public String customerCity() { return address != null ? address.city() : null; }
        public String customerPincode() { return address != null ? address.pincode() : null; }
        public String preferredLanguage() { return customer != null ? customer.preferredLanguage() : null; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TmsNdrPage(
            List<TmsNdrSummary> data,
            @JsonProperty("page") Integer page,
            @JsonProperty("per_page") Integer perPage,
            @JsonProperty("next_page") Integer nextPage
    ) {
        public TmsNdrPage(List<TmsNdrSummary> data, Integer nextPage) {
            this(data, null, null, nextPage);
        }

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
            List<TmsTimelineEntry> timeline,
            @JsonProperty("payment_link") String paymentLink,
            @JsonProperty("next_attempt") TmsNextAttempt nextAttempt
    ) {
        public TmsShipmentDetail(String awb, String brand, String status, String paymentMode,
                                 BigDecimal codAmount, TmsAddress address, Boolean optedOut,
                                 List<TmsTimelineEntry> timeline) {
            this(awb, brand, status, paymentMode, codAmount, address, optedOut, timeline, null, null);
        }

        public TmsShipmentDetail(String awb, String brand, String status, String paymentMode,
                                 BigDecimal codAmount, TmsAddress address, Boolean optedOut,
                                 List<TmsTimelineEntry> timeline, String paymentLink) {
            this(awb, brand, status, paymentMode, codAmount, address, optedOut, timeline, paymentLink, null);
        }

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
            @JsonProperty("cod_available") @JsonAlias("codAvailable") Boolean codAvailable
    ) {
        public boolean isValidAndServiceable() {
            return !Boolean.FALSE.equals(valid) && serviceable;
        }

        public boolean isCodBlocked() {
            return Boolean.FALSE.equals(codAvailable);
        }
    }

    public record TmsWriteResult(
            boolean success,
            boolean deduplicated,
            String idempotencyKey,
            String message,
            String mode,
            String paymentLink
    ) {
        public TmsWriteResult(boolean success, boolean deduplicated, String idempotencyKey, String message, String mode) {
            this(success, deduplicated, idempotencyKey, message, mode, null);
        }
    }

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
            Instant attemptedAt,
            @JsonProperty("preferred_language") @JsonAlias("preferredLanguage") String preferredLanguage
    ) {
        public TmsWebhookPayload(
                String eventType, String ndrId, String awb, String brand, String reasonCode,
                String paymentMode, BigDecimal codAmount, String customerName, String customerPhone,
                String customerPincode, String customerCity, Instant attemptedAt) {
            this(eventType, ndrId, awb, brand, reasonCode, paymentMode, codAmount,
                    customerName, customerPhone, customerPincode, customerCity, attemptedAt, null);
        }
    }
}
