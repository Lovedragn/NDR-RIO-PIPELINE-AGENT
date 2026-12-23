package com.dellivery.agent;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight in-memory telemetry for hybrid routing cost and latency tracking.
 * Avoids external infrastructure (no Redis/Kafka needed for pilot).
 */
@Service
public class RoutingMetricsService {

    private final AtomicLong javaOnlyCount = new AtomicLong();
    private final AtomicLong decisionCalls = new AtomicLong();
    private final AtomicLong generativeCalls = new AtomicLong();
    private final AtomicLong aiFailures = new AtomicLong();
    private final AtomicLong lowConfidenceEscalations = new AtomicLong();
    private final AtomicLong totalLatencyMs = new AtomicLong();
    private final AtomicLong totalProcessed = new AtomicLong();

    public void recordJavaRule(long latencyMs) {
        javaOnlyCount.incrementAndGet();
        totalLatencyMs.addAndGet(Math.max(0, latencyMs));
        totalProcessed.incrementAndGet();
    }

    public void recordDecisionCall(long latencyMs, boolean lowConfidence) {
        decisionCalls.incrementAndGet();
        if (lowConfidence) {
            lowConfidenceEscalations.incrementAndGet();
        }
        totalLatencyMs.addAndGet(Math.max(0, latencyMs));
        totalProcessed.incrementAndGet();
    }

    public void recordGenerativeCall(long latencyMs) {
        generativeCalls.incrementAndGet();
        totalLatencyMs.addAndGet(Math.max(0, latencyMs));
        totalProcessed.incrementAndGet();
    }

    public void recordAiFailure() {
        aiFailures.incrementAndGet();
    }

    public Map<String, Object> snapshot() {
        long total = totalProcessed.get();
        long javaCount = javaOnlyCount.get();
        long decCount = decisionCalls.get();
        long genCount = generativeCalls.get();
        double avgLatency = total == 0 ? 0.0 : Math.round((totalLatencyMs.get() * 10.0) / total) / 10.0;
        double javaShare = total == 0 ? 0.0 : Math.round((javaCount * 1000.0) / total) / 10.0;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalProcessed", total);
        out.put("javaOnlyCount", javaCount);
        out.put("decisionModelCalls", decCount);
        out.put("generativeModelCalls", genCount);
        out.put("aiFailures", aiFailures.get());
        out.put("lowConfidenceEscalations", lowConfidenceEscalations.get());
        out.put("avgLatencyMs", avgLatency);
        out.put("javaRuleSharePct", javaShare);
        return out;
    }

    public void reset() {
        javaOnlyCount.set(0);
        decisionCalls.set(0);
        generativeCalls.set(0);
        aiFailures.set(0);
        lowConfidenceEscalations.set(0);
        totalLatencyMs.set(0);
        totalProcessed.set(0);
    }
}
