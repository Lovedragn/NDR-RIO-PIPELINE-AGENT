package com.dellivery.tms;

import com.dellivery.shipment.Shipment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    public String buildKey(String operationType, String conversationCode, String awb) {
        return operationType.toUpperCase() + "-" + conversationCode + "-" + awb;
    }

    public String hashRequest(String canonicalPayload) {
        if (canonicalPayload == null) {
            canonicalPayload = "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(canonicalPayload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public Optional<IdempotencyRecord> findExisting(String key) {
        return repository.findByIdempotencyKey(key);
    }

    @Transactional
    public IdempotencyRecord begin(String key, String operationType, Shipment shipment) {
        return begin(key, operationType, shipment, null);
    }

    @Transactional
    public IdempotencyRecord begin(String key, String operationType, Shipment shipment, String requestHash) {
        return repository.findByIdempotencyKey(key)
                .orElseGet(() -> repository.save(
                        new IdempotencyRecord(key, operationType, shipment, requestHash, IdempotencyStatus.IN_PROGRESS)));
    }

    @Transactional
    public void complete(IdempotencyRecord record, String responseSummary) {
        complete(record, null, responseSummary);
    }

    @Transactional
    public void complete(IdempotencyRecord record, String tmsResponseReference, String responseSummary) {
        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setTmsResponseReference(tmsResponseReference);
        record.setResponseSummary(responseSummary);
        repository.save(record);
    }

    @Transactional
    public void markUncertain(IdempotencyRecord record, String reason) {
        record.setStatus(IdempotencyStatus.UNCERTAIN);
        record.setResponseSummary(reason);
        repository.save(record);
    }

    @Transactional
    public void fail(IdempotencyRecord record, String errorSummary) {
        record.setStatus(IdempotencyStatus.FAILED);
        record.setResponseSummary(errorSummary);
        repository.save(record);
    }
}
