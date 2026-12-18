package org.telegram.messenger;

import android.os.SystemClock;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Objects;

final class JgGhostMediaCache {
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private static int bytes;
    private static long epoch;

    private static int budget() {
        int quality = JgPerformance.tier();
        if (quality == JgPerformance.EMERGENCY) return 0;
        int target = quality == JgPerformance.HIGH ? MAX_BYTES : quality == JgPerformance.BALANCED ? MAX_BYTES / 2 : MAX_BYTES / 8;
        return (int) Math.min(target, Runtime.getRuntime().maxMemory() / 32);
    }

    static synchronized void releaseMemory() {
        epoch++;
        entries.clear();
        bytes = 0;
    }

    static synchronized void trim() {
        int limit = budget();
        Iterator<Entry> iterator = entries.values().iterator();
        while ((entries.size() > MAX_ENTRIES || bytes > limit) && iterator.hasNext()) {
            bytes -= iterator.next().cost;
            iterator.remove();
        }
    }

    private static final class Entry {
        final int account;
        final byte[] raw, prepared;
        final String copy, original, thumb, mode, filePath, photoPath;
        final boolean fromRaw;
        final long randomId;
        final int retainedTtl;
        final String[] documentThumbPaths;
        final long expires;
        final int cost;

        Entry(int account, JgDeletedMessagesStore.DeletedMessage snapshot, JgGhostMedia media,
              byte[] prepared) {
            this.account = account;
            raw = snapshot.raw != null ? snapshot.raw.clone() : null;
            this.prepared = prepared;
            copy = snapshot.mediaPath;
            original = snapshot.localPath;
            thumb = snapshot.thumbB64;
            mode = media.mode;
            filePath = media.filePath;
            fromRaw = media.fromRaw;
            randomId = media.message.random_id; retainedTtl = media.retainedTtl;
            photoPath = media.message.media != null && media.message.media.photo != null
                    && !media.message.media.photo.sizes.isEmpty()
                    ? media.message.media.photo.sizes.get(0).localPath : null;
            TLRPC.Document document = media.message.media != null ? media.message.media.document : null;
            documentThumbPaths = new String[document != null ? Math.min(64, document.thumbs.size()) : 0];
            for (int i = 0; i < documentThumbPaths.length; i++) documentThumbPaths[i] = document.thumbs.get(i).localPath;
            expires = SystemClock.uptimeMillis() + ("COPY".equals(mode) ? 30000 : 3000);
            int pathBytes = 0;
            for (String path : documentThumbPaths) if (path != null) pathBytes += path.length() * 2;
            cost = prepared.length + (raw != null ? raw.length : 0)
                    + (thumb != null ? thumb.length() * 2 : 0) + pathBytes + 1024;
        }

        boolean matches(JgDeletedMessagesStore.DeletedMessage snapshot) {
            return expires > SystemClock.uptimeMillis() && Arrays.equals(raw, snapshot.raw)
                    && Objects.equals(copy, snapshot.mediaPath) && Objects.equals(original, snapshot.localPath)
                    && Objects.equals(thumb, snapshot.thumbB64);
        }
    }

    private static String key(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        return account + ":" + snapshot.dialogId + ":" + snapshot.messageId;
    }

    static JgGhostMedia get(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        String key = key(account, snapshot);
        Entry entry;
        synchronized (JgGhostMediaCache.class) { entry = entries.get(key); }
        if (entry == null) return null;
        if (entry.matches(snapshot)) {
            // No shared mutable TL between cache, store queue and existing MessageObjects.
            TLRPC.Message message = JgGhostMedia.deserialize(account, entry.prepared);
            if (message != null) {
                message.attachPath = entry.filePath != null ? entry.filePath : "";
                if (message.media != null && message.media.document != null) {
                    message.media.document.localPath = entry.filePath;
                    for (int i = 0; i < Math.min(entry.documentThumbPaths.length, message.media.document.thumbs.size()); i++) {
                        message.media.document.thumbs.get(i).localPath = entry.documentThumbPaths[i];
                    }
                }
                if (entry.photoPath != null && message.media != null && message.media.photo != null
                        && !message.media.photo.sizes.isEmpty()) {
                    message.media.photo.sizes.get(0).localPath = entry.photoPath;
                }
                message.dialog_id = snapshot.dialogId; message.random_id = entry.randomId;
                JgGhostMedia copy = new JgGhostMedia(message, entry.filePath, entry.mode, entry.fromRaw);
                copy.retainedTtl = entry.retainedTtl;
                return copy;
            }
        }
        synchronized (JgGhostMediaCache.class) {
            if (entries.get(key) == entry) {
                entries.remove(key);
                bytes -= entry.cost;
            }
        }
        return null;
    }

    static void put(int account, JgDeletedMessagesStore.DeletedMessage snapshot, JgGhostMedia media) {
        long generation;
        synchronized (JgGhostMediaCache.class) { generation = epoch; }
        int limit = budget();
        if (limit == 0) return;
        // Missing files must be retried; never cache a LABEL failure.
        if (!media.rendered() || media.message.peer_id == null
                || (snapshot.raw != null && snapshot.raw.length > 4 * 1024 * 1024)
                || (snapshot.thumbB64 != null && snapshot.thumbB64.length() > 350000)) return;
        SerializedData data = null;
        try {
            // Synthesized preview media needs TL presence bits for the detached clone.
            if (media.message.media != null) media.message.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA;
            if (media.message.media instanceof TLRPC.TL_messageMediaPhoto && media.message.media.photo != null) {
                media.message.media.flags |= 1;
            }
            if (media.message.media != null && media.message.media.document != null) {
                TLRPC.Document d = media.message.media.document;
                if (!d.thumbs.isEmpty()) d.flags |= 1;
                else d.flags &= ~1;
                if (d.video_thumbs.isEmpty()) d.flags &= ~2;
            }
            int size = media.message.getObjectSize();
            long estimated = (long) size + (snapshot.raw == null ? 0 : snapshot.raw.length)
                    + (snapshot.thumbB64 == null ? 0 : 2L * snapshot.thumbB64.length()) + 1024;
            if (size <= 0 || size > 4 * 1024 * 1024 || estimated > limit) return;
            data = new SerializedData(size);
            media.message.serializeToStream(data);
            Entry entry = new Entry(account, snapshot, media, data.toByteArray());
            synchronized (JgGhostMediaCache.class) {
                if (generation != epoch || entry.cost > budget()) return;
                Entry previous = entries.put(key(account, snapshot), entry);
                if (previous != null) bytes -= previous.cost;
                bytes += entry.cost;
                trim();
            }
        } catch (RuntimeException error) {
            FileLog.e(error);
        } finally {
            if (data != null) data.cleanup();
        }
    }

    static synchronized void invalidate(int account, long dialogId, int messageId) {
        epoch++;
        Entry entry = entries.remove(account + ":" + dialogId + ":" + messageId);
        if (entry != null) bytes -= entry.cost;
    }

    static synchronized void clear(int account) {
        epoch++;
        Iterator<Entry> iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (entry.account == account) {
                bytes -= entry.cost;
                iterator.remove();
            }
        }
    }

    private JgGhostMediaCache() {}
}
