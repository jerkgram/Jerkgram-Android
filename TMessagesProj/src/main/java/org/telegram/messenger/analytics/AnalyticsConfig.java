package org.telegram.messenger.analytics;

import java.util.List;
import java.util.Set;

// JG: contract pinned to owner-provided v3Ingest / iOS d5c7f6f3. Release transport remains disabled.
public final class AnalyticsConfig {
    public static final String ENDPOINT = "https://jerkgram-telemetry.cronusk1809.workers.dev/v3/events";
    public static final boolean ENABLED = true;
    public static final boolean DEFAULT_ENABLED = true;
    private static final boolean PRODUCTION_ALLOWED = hasDebugTransport();

    public static boolean productionAllowed() {
        return PRODUCTION_ALLOWED;
    }

    // JG: the signed afatDebug APK can send. Release still requires a separate rollout.
    private static boolean hasDebugTransport() {
        try { Class.forName("org.telegram.messenger.analytics.AnalyticsDebugLog"); return true; }
        catch (ClassNotFoundException absent) { return false; }
    }
    private AnalyticsConfig() {}

    public interface Recorder { void event(AnalyticsQueue.Name name); }
    public interface Contract {
        // Application-wide lifecycle; thresholds match the supplied iOS v3 implementation.
        void foreground(long elapsedMillis, Recorder recorder);
        void background(long elapsedMillis, Recorder recorder);
        // Return next foreground-only engagement deadline, or -1. No polling.
        long engagementDeadline();
        void engagement(long elapsedMillis, Recorder recorder);
        // Compatibility hook; delivery uses authoritative HTTP 2xx acknowledgement.
        Set<String> acknowledged(AnalyticsTransport.Reply response, List<AnalyticsQueue.Event> submitted) throws Exception;
    }
    public static Contract verifiedContract() {
        return new AnalyticsSession(null);
    }
}
