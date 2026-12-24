package com.dellivery.tms;

public enum IdempotencyStatus {
    IN_PROGRESS,
    COMPLETED,
    UNCERTAIN,
    FAILED
}
