package com.dellivery.shipment;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "shipments")
public class Shipment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String awb;

    @Column(nullable = false)
    private String ndrId;

    @Column(nullable = false)
    private String brand;

    @Column(nullable = false)
    private String customerDisplayName;

    @Column(nullable = false)
    private String customerPhoneMasked;

    @Column(nullable = false)
    private String customerPincode;

    private String customerCity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NdrReason reasonCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMode paymentMode;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal codAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShipmentStatus shipmentStatus = ShipmentStatus.NDR_OPEN;

    @Column(nullable = false)
    private Instant attemptedAt;

    private LocalDate scheduledDate;

    private String scheduledSlot;

    private boolean enrichedFromTms = false;

    @Column(length = 500)
    private String localAddressSummary;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Shipment() {}

    public Shipment(String awb, String ndrId, String brand, String customerDisplayName,
                    String customerPhoneMasked, String customerPincode, String customerCity,
                    NdrReason reasonCode, PaymentMode paymentMode, BigDecimal codAmount,
                    Instant attemptedAt) {
        this.awb = awb;
        this.ndrId = ndrId;
        this.brand = brand;
        this.customerDisplayName = customerDisplayName;
        this.customerPhoneMasked = customerPhoneMasked;
        this.customerPincode = customerPincode;
        this.customerCity = customerCity;
        this.reasonCode = reasonCode;
        this.paymentMode = paymentMode;
        this.codAmount = codAmount;
        this.attemptedAt = attemptedAt;
        this.shipmentStatus = ShipmentStatus.NDR_OPEN;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getAwb() { return awb; }
    public String getNdrId() { return ndrId; }
    public String getBrand() { return brand; }
    public String getCustomerDisplayName() { return customerDisplayName; }
    public String getCustomerPhoneMasked() { return customerPhoneMasked; }
    public String getCustomerPincode() { return customerPincode; }
    public void setCustomerPincode(String customerPincode) { this.customerPincode = customerPincode; }
    public String getCustomerCity() { return customerCity; }
    public void setCustomerCity(String customerCity) { this.customerCity = customerCity; }
    public NdrReason getReasonCode() { return reasonCode; }
    public void setReasonCode(NdrReason reasonCode) { this.reasonCode = reasonCode; }
    public PaymentMode getPaymentMode() { return paymentMode; }
    public void setPaymentMode(PaymentMode paymentMode) { this.paymentMode = paymentMode; }
    public BigDecimal getCodAmount() { return codAmount; }
    public ShipmentStatus getShipmentStatus() { return shipmentStatus; }
    public void setShipmentStatus(ShipmentStatus shipmentStatus) { this.shipmentStatus = shipmentStatus; }
    public Instant getAttemptedAt() { return attemptedAt; }
    public LocalDate getScheduledDate() { return scheduledDate; }
    public void setScheduledDate(LocalDate scheduledDate) { this.scheduledDate = scheduledDate; }
    public String getScheduledSlot() { return scheduledSlot; }
    public void setScheduledSlot(String scheduledSlot) { this.scheduledSlot = scheduledSlot; }
    public boolean isEnrichedFromTms() { return enrichedFromTms; }
    public void setEnrichedFromTms(boolean enrichedFromTms) { this.enrichedFromTms = enrichedFromTms; }
    public String getLocalAddressSummary() { return localAddressSummary; }
    public void setLocalAddressSummary(String localAddressSummary) { this.localAddressSummary = localAddressSummary; }
    public Instant getCreatedAt() { return createdAt; }
}
