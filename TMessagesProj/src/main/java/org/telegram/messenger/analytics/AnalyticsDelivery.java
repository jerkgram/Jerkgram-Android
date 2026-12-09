package org.telegram.messenger.analytics;

import java.util.*;
import java.util.function.BooleanSupplier;

// JG: retry/ack policy shared by the Android worker and loopback-server tests.
public final class AnalyticsDelivery {
    private AnalyticsDelivery() {}
    public static void send(AnalyticsQueue queue, AnalyticsTransport.Metadata metadata,
            AnalyticsTransport transport, AnalyticsConfig.Contract contract, long now,
            Random random, BooleanSupplier enabled) throws java.io.IOException {
        queue.prune(now);
        List<AnalyticsQueue.Event> batch = queue.batch();
        if (batch.isEmpty() || !enabled.getAsBoolean() || now < queue.nextAttempt() || queue.failures() >= 5) {
            AnalyticsDiagnostics.emit("send.skipped", "batch=" + batch.size() + " enabled=" + enabled.getAsBoolean() + " nextAttempt=" + queue.nextAttempt());
            return;
        }
        long retryAfter = 0;

        try {
            AnalyticsTransport.Reply reply = transport.post(AnalyticsTransport.payload(queue.installationId(), metadata, batch));
            if (!enabled.getAsBoolean()) return;
            if (reply.status >= 200 && reply.status < 300) {
                // JG: owner-confirmed v3Ingest contract: every 2xx ACKs this batch,
                // including newEvents=0/null and responses without a body.
                Set<String> accepted = new HashSet<>();
                for (AnalyticsQueue.Event e : batch) accepted.add(e.id);
                queue.acknowledge(batch, accepted);
                AnalyticsDiagnostics.emit("ack", "confirmed=" + batch.size() + " queueSize=" + queue.size()); return;
            }
            if (reply.status != 429 && reply.status != 408 && reply.status < 500) {
                queue.reject(batch);
                AnalyticsDiagnostics.emit("quarantine", "reason=HTTP_" + reply.status + " queueSize=" + queue.size()); return;
            }
            AnalyticsDiagnostics.emit("retry.reason", "HTTP_" + reply.status);
            retryAfter = AnalyticsTransport.retryAfter(reply.retryAfter, now);
        } catch (Exception failure) { AnalyticsDiagnostics.error("retry.exception", failure); }
        if (!enabled.getAsBoolean()) return;
        queue.retry(now, retryAfter, random);
        AnalyticsDiagnostics.emit("retry.scheduled", "failures=" + queue.failures() + " nextAttempt=" + queue.nextAttempt() + " queueSize=" + queue.size());
    }
}
