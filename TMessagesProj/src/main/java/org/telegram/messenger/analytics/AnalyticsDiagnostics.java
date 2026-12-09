package org.telegram.messenger.analytics;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;

// JG: no logging backend in release. Only the debug source set supplies an installer.
public final class AnalyticsDiagnostics {
    private static volatile BiConsumer<String, String> sink;
    private AnalyticsDiagnostics() {}
    public static void installDebug() {
        try {
            Class.forName("org.telegram.messenger.analytics.AnalyticsDebugLog").getMethod("install").invoke(null);
        } catch (ReflectiveOperationException ignored) { /* intentionally absent in non-debug variants */ }
    }
    public static void setSink(BiConsumer<String, String> value) { sink = value; }
    public static void emit(String stage, String details) {
        BiConsumer<String, String> logger = sink;
        if (logger != null) logger.accept(stage, details);
    }
    public static void payload(byte[] bytes) {
        if (sink != null) emit("request.size", "bytes=" + bytes.length);
    }
    public static void error(String stage, Exception exception) {
        if (sink != null) emit(stage, exception.getClass().getSimpleName());
    }
}
