package org.telegram.messenger.analytics;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

// JG: no account clients, cookies, authorization headers or server secrets.
public final class AnalyticsTransport {
    public static final class Metadata {
        public final String appVersion, build, osVersion, deviceRegion, deviceModel;
        public final int osMajor;
        public Metadata(String appVersion, String build, String osVersion, int osMajor, String region, String model) {
            this.appVersion = appVersion; this.build = build; this.osVersion = osVersion;
            this.osMajor = osMajor; this.deviceRegion = region; this.deviceModel = model;
        }
    }
    public static final class Reply {
        public final int status;
        public final String body, retryAfter;
        Reply(int status, String body, String retryAfter) { this.status = status; this.body = body; this.retryAfter = retryAfter; }
    }
    private final URL endpoint;
    private volatile HttpURLConnection active;
    private volatile boolean cancelled;
    public AnalyticsTransport(String endpoint) throws MalformedURLException {
        this.endpoint = new URL(endpoint);
        boolean localTest = "http".equals(this.endpoint.getProtocol()) && "127.0.0.1".equals(this.endpoint.getHost());
        if (!"https".equals(this.endpoint.getProtocol()) && !localTest) throw new MalformedURLException("HTTPS required");
        if (this.endpoint.getUserInfo() != null) throw new MalformedURLException("Credentials forbidden");
    }
    public void cancel() {
        cancelled = true;
        HttpURLConnection connection = active;
        if (connection != null) connection.disconnect();
    }
    public Reply post(byte[] payload) throws IOException {
        if (cancelled) throw new IOException("Cancelled");
        // JG: never let a process-wide cookie jar attach session cookies.
        if (CookieHandler.getDefault() != null) throw new IOException("Global cookie handler unsupported");
        AnalyticsDiagnostics.emit("request", "POST " + endpoint.toExternalForm());
        AnalyticsDiagnostics.payload(payload);
        HttpURLConnection connection = (HttpURLConnection) endpoint.openConnection();
        active = connection;
        try {
            if (cancelled) throw new IOException("Cancelled");
            connection.setConnectTimeout(8_000); connection.setReadTimeout(8_000);
            connection.setInstanceFollowRedirects(false); connection.setUseCaches(false);
            connection.setRequestMethod("POST"); connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Cookie", "");
            connection.setRequestProperty("Cookie2", "");
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
            int status = connection.getResponseCode();
            AnalyticsDiagnostics.emit("response.status", Integer.toString(status));
            // JG: a successful status is authoritative even with an empty/malformed response body.
            if (status >= 200 && status < 300) return new Reply(status, "", connection.getHeaderField("Retry-After"));
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            if (stream != null) try (InputStream in = stream) {
                byte[] buffer = new byte[4096]; int count;
                while ((count = in.read(buffer)) != -1) {
                    if (body.size() + count > 65_536) throw new IOException("Oversized response");
                    body.write(buffer, 0, count);
                }
            }
            String response = new String(body.toByteArray(), StandardCharsets.UTF_8);
            java.util.regex.Matcher error = java.util.regex.Pattern.compile("\"error\"\\s*:\\s*\"([a-z_]{1,64})\"").matcher(response);
            AnalyticsDiagnostics.emit("response", "status=" + status + (error.find() ? " error=" + error.group(1) : ""));
            return new Reply(status, response, connection.getHeaderField("Retry-After"));
        } finally { active = null; connection.disconnect(); }
    }
    public static long retryAfter(String value, long now) {
        if (value == null) return 0;
        try { return Math.min(3_600L, Math.max(0L, Long.parseLong(value.trim()))) * 1000; }
        catch (NumberFormatException ignored) {
            try {
                SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
                format.setLenient(false);
                return Math.min(3_600_000L, Math.max(0, format.parse(value).getTime() - now));
            } catch (Exception invalid) { return 0; }
        }
    }
    public static byte[] payload(String installationId, Metadata m, List<AnalyticsQueue.Event> events) {
        if (events.isEmpty() || events.size() > AnalyticsQueue.BATCH) throw new IllegalArgumentException("Batch size");
        requireVersion(m.appVersion); requireVersion(m.build); requireVersion(m.osVersion);
        if (m.osMajor < 1 || m.osMajor > 99) throw new IllegalArgumentException("osMajor");
        requireUuid(installationId);
        Set<String> ids = new HashSet<>();
        for (AnalyticsQueue.Event event : events) {
            requireUuid(event.id);
            if (!ids.add(event.id)) throw new IllegalArgumentException("Duplicate eventId");
        }
        StringBuilder json = new StringBuilder("{\"schema\":3,\"platform\":\"android\"");
        field(json, "installationId", installationId); field(json, "appVersion", m.appVersion);
        field(json, "build", m.build); field(json, "osVersion", m.osVersion);
        json.append(",\"osMajor\":").append(m.osMajor);
        if (m.deviceRegion != null && m.deviceRegion.matches("[A-Za-z]{2}")) field(json, "deviceRegion", m.deviceRegion.toUpperCase(Locale.US));
        if (m.deviceModel != null && m.deviceModel.matches("[A-Za-z0-9_,. -]{2,64}")) field(json, "deviceModel", m.deviceModel);
        json.append(",\"events\":[");
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int i = 0; i < events.size(); i++) {
            AnalyticsQueue.Event e = events.get(i);
            if (i != 0) json.append(',');
            json.append("{\"eventId\":").append(quote(e.id));
            field(json, "eventName", e.name.name()); field(json, "occurredAt", utc.format(new Date(e.occurredAt)));
            json.append('}');
        }
        byte[] bytes = json.append("]}").toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 16384) throw new IllegalArgumentException("Body size");
        return bytes;
    }
    private static void requireVersion(String value) {
        if (value == null || !value.matches("[0-9A-Za-z._+\\-]{1,32}")) throw new IllegalArgumentException("Version format");
    }
    private static void requireUuid(String value) {
        if (value == null || !value.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")) throw new IllegalArgumentException("UUID v4");
    }
    private static void field(StringBuilder out, String key, String value) { out.append(',').append(quote(key)).append(':').append(quote(value)); }
    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format(Locale.US, "\\u%04x", (int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
