package org.telegram.messenger.analytics;

import android.util.Log;
import java.util.regex.Pattern;

// JG: compiled ONLY for debug, never release/standalone/HA build types.
public final class AnalyticsDebugLog {
    private static final Pattern UUID = Pattern.compile("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern PRIVATE_FIELD = Pattern.compile(
            "(?i)(\"(?:installationId|eventId|token|access_token|authorization|secret|phone|username)\"\\s*:\\s*)\"(?:\\\\.|[^\"\\\\])*\"");
    public static String sanitize(String input) {
        String clean = UUID.matcher(input == null ? "null" : input).replaceAll("<uuid-masked>");
        clean = PRIVATE_FIELD.matcher(clean).replaceAll("$1\"<masked>\"");
        clean = clean.replace('\n', ' ').replace('\r', ' ');
        return clean.length() <= 8192 ? clean : clean.substring(0, 8192) + " [truncated]";
    }
    public static void install() {
        AnalyticsDiagnostics.setSink((stage, details) -> {
            String clean = sanitize(details);
            for (int offset = 0; offset < Math.max(1, clean.length()); offset += 2000) {
                Log.d("JGAnalytics", stage + " " + clean.substring(offset, Math.min(offset + 2000, clean.length())));
            }
        });
    }
}
