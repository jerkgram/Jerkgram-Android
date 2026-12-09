package org.telegram.messenger.analytics;

import java.io.*;
import java.util.*;

// JG: single-worker durable queue. Directory must be inside Context.getNoBackupFilesDir().
public final class AnalyticsQueue {
    public static final int LIMIT = 500, BATCH = 20;
    public enum Name { install_registered, app_opened, session_started, session_engaged }
    public static final class Event {
        public final String id;
        public final Name name;
        public final long occurredAt;
        private boolean rejected;
        Event(String id, Name name, long occurredAt, boolean rejected) {
            this.id = id; this.name = name; this.occurredAt = occurredAt; this.rejected = rejected;
        }
    }
    private final File file, backup, temporary;
    private String installationId;
    private boolean registered;
    private String registrationId = "";
    private long registrationTime;
    private int failures;
    private long nextAttempt;
    // JG: journal v2 persists consent, provenance and session alongside events.
    boolean consent, fresh, registrationConsidered;
    long lastSeen, foregroundMillis;
    boolean sessionExists, engaged;
    private final List<Event> events = new ArrayList<>();

    public AnalyticsQueue(File directory) throws IOException {
        this(directory, false);
    }
    public AnalyticsQueue(File directory, boolean provenFresh) throws IOException {
        this(directory, provenFresh, false);
    }

    public AnalyticsQueue(File directory, boolean provenFresh, boolean enabledByDefault) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Queue directory");
        file = new File(directory, "events.bin");
        backup = new File(directory, "events.bak");
        temporary = new File(directory, "events.tmp");
        // A previous committed journal survives interruption during replacement.
        if (!file.exists() && backup.exists() && !backup.renameTo(file)) throw new IOException("Queue recovery");
        if (file.exists()) {
            try (InputStream input = new FileInputStream(file)) { read(input); }
            // JG: v2 marks registration considered when the user turns analytics off.
            // Only untouched journals can inherit the new default. Legacy v1 is ambiguous.
            if (enabledByDefault && !consent && !registrationConsidered) {
                consent = true;
                save();
            }
        } else {
            if (temporary.exists()) throw new IOException("Incomplete identity journal; refusing replacement");
            fresh = provenFresh;
            consent = enabledByDefault;
            installationId = UUID.randomUUID().toString();
            save();
        }
    }
    public String installationId() { return installationId; }
    public long nextAttempt() { return nextAttempt; }
    public int failures() { return failures; }
    public int size() { return events.size(); }
    public List<Event> batch() {
        List<Event> result = new ArrayList<>();
        for (Event event : events) if (!event.rejected && result.size() < BATCH) result.add(event);
        return Collections.unmodifiableList(result);
    }
    private interface Mutation { void run(); }
    private void transaction(Mutation mutation) throws IOException {
        byte[] previous = encode();
        mutation.run();
        try { save(); } catch (IOException e) { read(new ByteArrayInputStream(previous)); throw e; }
    }
    public void enqueue(Name name, long now) throws IOException {
        List<Name> added = new ArrayList<>(2);
        transaction(() -> {
            if (name == Name.install_registered) {
                if (registrationConsidered) return;
                registrationConsidered = true;
                if (!fresh) return;
                registrationId = UUID.randomUUID().toString(); registrationTime = now;
                events.add(new Event(registrationId, name, now, false));
            } else events.add(new Event(UUID.randomUUID().toString(), name, now, false));
            added.add(name);
            while (events.size() > LIMIT) events.remove(0);
        });
        for (Name actual : added) AnalyticsDiagnostics.emit("event.enqueued", actual.name());
        AnalyticsDiagnostics.emit("queue", "size=" + events.size());
    }
    public void acknowledge(List<Event> submitted, Set<String> confirmed) throws IOException {
        Set<String> ids = new HashSet<>();
        for (Event event : submitted) if (confirmed.contains(event.id)) ids.add(event.id);
        transaction(() -> { if (ids.contains(registrationId)) registered = true; events.removeIf(e -> ids.contains(e.id)); failures = 0; nextAttempt = 0; });
    }
    public void reject(List<Event> submitted) throws IOException {
        Set<String> ids = new HashSet<>();
        for (Event event : submitted) ids.add(event.id);
        transaction(() -> {
            for (Event e : events) if (ids.contains(e.id)) e.rejected = true;
            failures = 0; nextAttempt = 0;
        });
    }
    public void retry(long now, long retryAfterMillis, Random random) throws IOException {
        transaction(() -> {
            failures = Math.min(5, failures + 1);
            long base = failures >= 5 ? 3_600_000L : 5_000L << (failures - 1);
            long delay = failures >= 5 ? base : base + (long) (random.nextDouble() * base / 4);
            delay = Math.max(delay, Math.min(3_600_000L, Math.max(0, retryAfterMillis)));
            nextAttempt = now + delay;
        });
    }
    public void clear() throws IOException {
        // Preserve installation identity/registration across an OFF/ON cycle.
        transaction(() -> { events.clear(); failures = 0; nextAttempt = 0; sessionExists = false; engaged = false; foregroundMillis = 0; lastSeen = 0; registrationConsidered = true; });
    }
    public void prune(long now) throws IOException {
        if (events.stream().anyMatch(e -> e.rejected || now - e.occurredAt > 604_800_000L || e.occurredAt - now > 300_000L))
            transaction(() -> events.removeIf(e -> e.rejected || now - e.occurredAt > 604_800_000L || e.occurredAt - now > 300_000L));
    }
    public void resumeRetry(long now) throws IOException {
        if (failures >= 5 && now >= nextAttempt) transaction(() -> { failures = 0; nextAttempt = 0; });
    }
    void persistSession() throws IOException { save(); }
    void consent(boolean value) throws IOException {
        transaction(() -> {
            consent = value;
            if (!value) { events.clear(); failures = 0; nextAttempt = 0; sessionExists = false;
                engaged = false; foregroundMillis = 0; lastSeen = 0; registrationConsidered = true; }
        });
    }
    private byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(2); out.writeUTF(installationId); out.writeBoolean(registered);
        out.writeUTF(registrationId); out.writeLong(registrationTime);
        out.writeInt(failures); out.writeLong(nextAttempt); out.writeInt(events.size());
        for (Event e : events) {
            out.writeUTF(e.id); out.writeUTF(e.name.name()); out.writeLong(e.occurredAt); out.writeBoolean(e.rejected);
        }
        out.writeBoolean(consent); out.writeBoolean(fresh); out.writeBoolean(registrationConsidered);
        out.writeLong(lastSeen); out.writeLong(foregroundMillis); out.writeBoolean(sessionExists); out.writeBoolean(engaged);
        out.flush(); return bytes.toByteArray();
    }
    private void read(InputStream stream) throws IOException {
        DataInputStream in = new DataInputStream(stream);
        int version = in.readInt();
        if (version != 1 && version != 2) throw new IOException("Unsupported analytics journal");
        installationId = in.readUTF();
        try { if (UUID.fromString(installationId).version() != 4) throw new IllegalArgumentException(); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid installation UUID", e); }
        registered = in.readBoolean(); registrationId = in.readUTF(); registrationTime = in.readLong();
        failures = in.readInt(); nextAttempt = in.readLong();
        int count = in.readInt();
        if (count < 0 || count > LIMIT || failures < 0 || failures > 16) throw new IOException("Invalid journal limits");
        events.clear();
        try {
            for (int i = 0; i < count; i++) events.add(new Event(in.readUTF(), Name.valueOf(in.readUTF()), in.readLong(), in.readBoolean()));
        } catch (IllegalArgumentException e) { throw new IOException("Invalid event", e); }
        if (version == 2) {
            consent = in.readBoolean(); fresh = in.readBoolean(); registrationConsidered = in.readBoolean();
            lastSeen = in.readLong(); foregroundMillis = in.readLong(); sessionExists = in.readBoolean(); engaged = in.readBoolean();
        } else { consent = false; fresh = false; registrationConsidered = true;
            // JG: legacy events predate explicit consent and reliable install classification.
            events.clear(); failures = 0; nextAttempt = 0; }

    }
    private void save() throws IOException {
        byte[] bytes = encode();
        try (FileOutputStream out = new FileOutputStream(temporary)) { out.write(bytes); out.getFD().sync(); }
        if (backup.exists() && !backup.delete()) throw new IOException("Old journal backup");
        if (file.exists() && !file.renameTo(backup)) throw new IOException("Journal backup");
        if (!temporary.renameTo(file)) {
            if (backup.exists()) backup.renameTo(file);
            throw new IOException("Journal commit");
        }
        // A crash before deletion is safe: the committed main file wins on recovery.
        backup.delete();
    }
}
