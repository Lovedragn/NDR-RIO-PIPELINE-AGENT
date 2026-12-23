package com.dellivery.tms;

import com.dellivery.config.AppProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Centralized sliding-window rate limiter enforcing TMS quota
 * (default 30 requests per minute per API key).
 */
@Component
public class TmsRateLimiter {

    private final int maxRequestsPerMinute;
    private final Deque<Instant> timestamps = new ArrayDeque<>();
    private volatile Instant blockedUntil = Instant.EPOCH;

    public TmsRateLimiter(AppProperties properties) {
        this.maxRequestsPerMinute = Math.max(1, properties.tms().rateLimitPerMinute());
    }

    public synchronized boolean tryAcquire() {
        Instant now = Instant.now();
        if (now.isBefore(blockedUntil)) {
            return false;
        }
        prune(now);
        if (timestamps.size() >= maxRequestsPerMinute) {
            return false;
        }
        timestamps.addLast(now);
        return true;
    }

    public synchronized void recordRetryAfterSeconds(long seconds) {
        Instant target = Instant.now().plusSeconds(Math.max(1, seconds));
        if (target.isAfter(blockedUntil)) {
            blockedUntil = target;
        }
    }

    public synchronized int availableSlots() {
        Instant now = Instant.now();
        if (now.isBefore(blockedUntil)) {
            return 0;
        }
        prune(now);
        return Math.max(0, maxRequestsPerMinute - timestamps.size());
    }

    private void prune(Instant now) {
        Instant cutoff = now.minusSeconds(60);
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
            timestamps.pollFirst();
        }
    }
}
