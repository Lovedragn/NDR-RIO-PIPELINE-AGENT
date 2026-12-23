package com.dellivery.tms;

import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "idempotency_records", indexes = {
        @Index(name = "idx_idempotency_status", columnList = "status"),
        @Index(name = "idx_idempotency_awb", columnList = "awb")
})
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String idempotencyKey;

    @Column(nullable = false)
    private String operationType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false)
    private Shipment shipment;

    @Column(length = 255)
    private String awb;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IdempotencyStatus status;

    @Column(name = "tms_response_reference", length = 255)
    private String tmsResponseReference;

    @Column(length = 1000)
    private String responseSummary;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();

    public IdempotencyRecord() {}

    public IdempotencyRecord(String idempotencyKey, String operationType, Shipment shipment, IdempotencyStatus status) {
        this(idempotencyKey, operationType, shipment, null, status);
    }

    public IdempotencyRecord(String idempotencyKey, String operationType, Shipment shipment,
                             String requestHash, IdempotencyStatus status) {
        this.idempotencyKey = idempotencyKey;
        this.operationType = operationType;
        this.shipment = shipment;
        this.awb = shipment != null ? shipment.getAwb() : null;
        this.requestHash = requestHash;
        this.status = status;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getOperationType() { return operationType; }
    public Shipment getShipment() { return shipment; }
    public String getAwb() { return awb; }
    public String getRequestHash() { return requestHash; }
    public IdempotencyStatus getStatus() { return status; }
    public void setStatus(IdempotencyStatus status) { this.status = status; }
    public String getTmsResponseReference() { return tmsResponseReference; }
    public void setTmsResponseReference(String tmsResponseReference) { this.tmsResponseReference = tmsResponseReference; }
    public String getResponseSummary() { return responseSummary; }
    public void setResponseSummary(String responseSummary) { this.responseSummary = responseSummary; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
