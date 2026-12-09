package org.telegram.messenger;

import android.os.SystemClock;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Objects;

// JG: bounded prepared templates; fresh TL ownership at every UI handoff. Store queues only.
final class JgGhostMediaCache {
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private static int bytes;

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
            // JG: local document thumbs are not serialized by TL; explicitly detach every path.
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

    static synchronized JgGhostMedia get(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        String key = key(account, snapshot);
        Entry entry = entries.get(key);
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
        entries.remove(key);
        bytes -= entry.cost;
        return null;
    }

    static synchronized void put(int account, JgDeletedMessagesStore.DeletedMessage snapshot, JgGhostMedia media) {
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
            // JG: reconstructed local document thumbs require their native presence bit.
            if (media.message.media != null && media.message.media.document != null) {
                TLRPC.Document d = media.message.media.document;
                if (!d.thumbs.isEmpty()) d.flags |= 1;
                else d.flags &= ~1;
                if (d.video_thumbs.isEmpty()) d.flags &= ~2;
            }
            int size = media.message.getObjectSize();
            if (size <= 0 || size > 4 * 1024 * 1024) return;
            data = new SerializedData(size);
            media.message.serializeToStream(data);
            Entry entry = new Entry(account, snapshot, media, data.toByteArray());
            if (entry.cost > MAX_BYTES) return;
            Entry previous = entries.put(key(account, snapshot), entry);
            if (previous != null) bytes -= previous.cost;
            bytes += entry.cost;
            Iterator<Entry> iterator = entries.values().iterator();
            while ((entries.size() > MAX_ENTRIES || bytes > MAX_BYTES) && iterator.hasNext()) {
                bytes -= iterator.next().cost;
                iterator.remove();
            }
        } catch (Throwable ignore) {
            // Cache is optional; uncached prepared media is already usable.
        } finally {
            if (data != null) data.cleanup();
        }
    }

    // JG: one completed download must not evict all other prepared bubbles in this account.
    static synchronized void invalidate(int account, long dialogId, int messageId) {
        Entry entry = entries.remove(account + ":" + dialogId + ":" + messageId);
        if (entry != null) bytes -= entry.cost;
    }

    static synchronized void clear(int account) {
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
