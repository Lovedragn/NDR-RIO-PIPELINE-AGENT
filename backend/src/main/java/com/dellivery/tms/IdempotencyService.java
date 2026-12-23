package com.dellivery.tms;

import com.dellivery.shipment.Shipment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public Optional<IdempotencyRecord> findExisting(String key) {
        return repository.findByIdempotencyKey(key);
    }

    @Transactional
    public IdempotencyRecord begin(String key, String operationType, Shipment shipment) {
        return repository.findByIdempotencyKey(key)
                .orElseGet(() -> repository.save(new IdempotencyRecord(key, operationType, shipment, IdempotencyStatus.IN_PROGRESS)));
    }

    @Transactional
    public void complete(IdempotencyRecord record, String responseSummary) {
        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setResponseSummary(responseSummary);
        repository.save(record);
    }

    @Transactional
    public void fail(IdempotencyRecord record, String errorSummary) {
        record.setStatus(IdempotencyStatus.FAILED);
        record.setResponseSummary(errorSummary);
        repository.save(record);
    }
}
