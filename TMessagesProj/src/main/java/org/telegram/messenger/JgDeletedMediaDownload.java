package org.telegram.messenger;

import android.graphics.BitmapFactory;
import android.os.SystemClock;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicIntegerArray;

// JG: bounded original downloads for deleted snapshots and live voice/round receipts.
// Never a history/scroll scan; uses the existing per-account archive settings/budget.
// State and native loader calls live on UI; verification/copy/SQLite live on the store queue.
public final class JgDeletedMediaDownload implements NotificationCenter.NotificationCenterDelegate {
    private static final JgDeletedMediaDownload[] instances = new JgDeletedMediaDownload[UserConfig.MAX_ACCOUNT_COUNT];
    private static final AtomicIntegerArray admitted = new AtomicIntegerArray(UserConfig.MAX_ACCOUNT_COUNT);
    private static final int MAX_PENDING = 64, MAX_RECENT = 128;
    private static final long MAX_BYTES = 500L * 1024 * 1024, TIMEOUT = 180_000, COOLDOWN = 300_000;
    private final int account;
    private final ArrayDeque<Job> waiting = new ArrayDeque<>();
    private final HashSet<String> pending = new HashSet<>();
    private final LinkedHashMap<String, Long> recent = new LinkedHashMap<>();
    private Job active;
    private boolean observing;
    private volatile long epoch;
    private Runnable timeout;

    private static final class Job {
        JgDeletedMessagesStore.DeletedMessage snapshot;
        TLRPC.Message message, parent;
        TLRPC.PhotoSize photo;
        TLRPC.Document document;
        String key, fileName;
        long expected, generation, epoch, user;
        boolean owned, retaining, receipt, explicitReply;
    }

    // JG: stable native parent marker lets OFF cancel a video preload promoted by recovery.
    private static final class RecoveryParent extends TLRPC.TL_message {
        RecoveryParent(TLRPC.Message original) {
            id = original.id; peer_id = original.peer_id; from_scheduled = original.from_scheduled;
            media = original.media;
            // JG: completion must keep the encrypted dialog namespace and receipt stamp.
            dialog_id = original.dialog_id; date = original.date; edit_date = original.edit_date;
        }
    }
    static boolean isRecoveryParent(Object parent) { return parent instanceof RecoveryParent; }

    private JgDeletedMediaDownload(int account) { this.account = account; }

    // JG: only the largest downloadable photo; stripped/cached/path bytes are never the original.
    static TLRPC.PhotoSize largest(TLRPC.Message message) {
        if (message == null || message.media == null || message.media.photo == null) return null;
        TLRPC.PhotoSize best = null;
        for (TLRPC.PhotoSize size : message.media.photo.sizes) {
            if (size == null || size.location == null || size.bytes != null || size.w <= 0 || size.h <= 0
                    || size instanceof TLRPC.TL_photoStrippedSize || size instanceof TLRPC.TL_photoPathSize) continue;
            if (best == null || (long) size.w * size.h > (long) best.w * best.h) best = size;
        }
        return best;
    }

    // JG: called only on store queue; no filesystem/deserialize work in chat bind.
    static void request(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        try { requestOnStoreQueue(account, snapshot, false); }
        catch (Throwable t) {
            JgLog.force("JG original request failed a" + account
                    + " reason=" + t.getClass().getSimpleName());
        }
    }

    // JG: an explicit reply may also need an uncached document outside automatic media types.
    static void requestForReply(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        try { requestOnStoreQueue(account, snapshot, true); }
        catch (Throwable t) { JgLog.force("JG original reply request a" + account + " result=FAILED"); }
    }

    // JG: live receipt, before deletion and independent of chat visibility/native auto-download.
    static void received(int account, long did, int mid, byte[] raw) {
        received(account, did, mid, raw, 0);
    }

    // JG: secret random_id is local metadata, absent from the serialized TL body.
    static void received(int account, long did, int mid, byte[] raw, long randomId) {
        if (!JgSettingsStore.deletedMessagesEnabled(account)
                || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)
                || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD, true)) return;
        final long user = UserConfig.getInstance(account).getClientUserId();
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        final long generation = store.getMediaGeneration();
        store.getQueue().postRunnable(() -> {
            if (user != UserConfig.getInstance(account).getClientUserId()
                    || generation != store.getMediaGeneration()) return;
            try {
                TLRPC.Message message = JgGhostMedia.deserialize(account, raw);
                if (message == null || message.media == null
                        || message.media.document == null && message.media.photo == null) return;
                // JG: all downloadable document kinds share FileLoader, including audio,
                // stickers and files. Do not confuse live capture with post-delete recovery.
                String kind = MessageObject.isVoiceMessage(message) ? "voice"
                        : MessageObject.isRoundVideoMessage(message) ? "round"
                        : message.media.photo != null ? "photo" : "document";
                JgDeletedMessagesStore.DeletedMessage snapshot = new JgDeletedMessagesStore.DeletedMessage(
                        did, mid, message.date, message.out, 0, kind, message.message, raw, 0, false,
                        kind, null, null, null, 0, 0, 0, message.attachPath, null, 0, 0);
                requestOnStoreQueue(account, snapshot, false, true, randomId);
            } catch (Exception e) { FileLog.e("JG received voice download failed", e); }
        });
    }

    private static void requestOnStoreQueue(int account, JgDeletedMessagesStore.DeletedMessage snapshot, boolean explicitReply) {
        requestOnStoreQueue(account, snapshot, explicitReply, false);
    }

    private static void requestOnStoreQueue(int account, JgDeletedMessagesStore.DeletedMessage snapshot, boolean explicitReply, boolean receipt) {
        requestOnStoreQueue(account, snapshot, explicitReply, receipt, 0);
    }

    private static void requestOnStoreQueue(int account, JgDeletedMessagesStore.DeletedMessage snapshot, boolean explicitReply, boolean receipt, long randomId) {
        if (snapshot == null || !JgSettingsStore.deletedMessagesEnabled(account)) return;
        if (!JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)) return;
        if (!explicitReply && !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD, true)) return;
        if (!receipt && !explicitReply && !("photo".equals(snapshot.mediaType) || "video".equals(snapshot.mediaType)
                || "gif".equals(snapshot.mediaType) || "round".equals(snapshot.mediaType)
                || "voice".equals(snapshot.mediaType))) return;
        TLRPC.Message message = JgGhostMedia.deserialize(account, snapshot.raw);
        if (message == null || message.media == null) return;
        message.dialog_id = snapshot.dialogId;
        if (!JgProtectedContent.canArchive(message)) return; // JG: no receipt/explicit bypass of TTL.
        // JG: live secret/TTL files still have valid native encrypted descriptors.
        // Preserve them before expiry; never try a post-expiry server refetch.
        if (!receipt && (message.media.ttl_seconds != 0
                || message instanceof TLRPC.TL_message_secret || DialogObject.isEncryptedDialog(snapshot.dialogId))) return;
        Job job = new Job();
        message.dialog_id = snapshot.dialogId; // JG: local identity is absent from TL serialization.
        if (receipt) message.random_id = randomId;
        job.snapshot = snapshot; job.message = message; job.parent = new RecoveryParent(message);
        job.receipt = receipt;
        job.explicitReply = explicitReply;
        job.user = UserConfig.getInstance(account).getClientUserId();
        job.generation = JgDeletedMessagesStore.getInstance(account).getMediaGeneration();
        job.photo = largest(message);
        if (job.photo != null) {
            JgGhostPhoto.Result available = JgGhostPhoto.find(account, message, snapshot.mediaPath, snapshot.localPath);
            if (available.width >= job.photo.w && available.height >= job.photo.h) return;
            job.expected = job.photo.size;
            job.fileName = FileLoader.getAttachFileName(job.photo);
        } else if (message.media.document != null) {
            job.document = message.media.document;
            if (JgGhostDocument.find(account, message, snapshot.mediaPath, snapshot.localPath) != null) return;
            job.expected = job.document.size;
            job.fileName = FileLoader.getAttachFileName(job.document);
        } else return;
        if (job.expected <= 0 || job.expected > Math.min(MAX_BYTES, JgDeletedMessagesStore.mediaBudgetBytes(account)) || job.fileName.isEmpty()) return;
        job.key = snapshot.dialogId + ":" + snapshot.messageId;
        // JG: cap includes not-yet-delivered UI runnables, not only the active/waiting queue.
        if (admitted.incrementAndGet(account) > MAX_PENDING) {
            admitted.decrementAndGet(account);
            JgLog.force("JG original queue full a" + account + " mid=" + snapshot.messageId);
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (!JgSettingsStore.deletedMessagesEnabled(account)
                    || job.generation != JgDeletedMessagesStore.getInstance(account).getMediaGeneration()) {
                admitted.decrementAndGet(account);
                return;
            }
            JgDeletedMediaDownload downloader = instances[account];
            if (downloader == null) instances[account] = downloader = new JgDeletedMediaDownload(account);
            downloader.enqueue(job);
        });
    }

    private void enqueue(Job job) {
        Long previous = recent.get(job.key);
        if (pending.contains(job.key) || previous != null && SystemClock.elapsedRealtime() - previous < COOLDOWN) {
            admitted.decrementAndGet(account);
            return;
        }
        job.epoch = epoch;
        pending.add(job.key); waiting.add(job);
        startNext();
    }

    private void startNext() {
        if (active != null) return;
        if (!JgSettingsStore.deletedMessagesEnabled(account)) { reset(); return; }
        active = waiting.poll();
        if (active == null) { observe(false); return; }
        Job job = active;
        if (job.generation != JgDeletedMessagesStore.getInstance(account).getMediaGeneration()
                || job.user != UserConfig.getInstance(account).getClientUserId()) { finish(job, "STALE"); return; }
        if (!JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)
                || !job.explicitReply && !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD, true)) {
            finish(job, "DISABLED"); return;
        }
        observe(true);
        FileLoader loader = FileLoader.getInstance(account);
        // JG: join existing native download without owning/canceling a regular user's download.
        job.owned = !loader.isLoadingFile(job.fileName);
        timeout = () -> {
            if (active != job) return;
            if (job.owned) cancel(job);
            finish(job, "TIMEOUT");
        };
        AndroidUtilities.runOnUIThread(timeout, TIMEOUT);
        JgLog.force("JG original download a" + account + " mid=" + job.snapshot.messageId
                + " type=" + job.snapshot.mediaType + " expected=" + job.expected);
        try {
            // JG: original reference, cache-only, low priority; never a preview or video preload.
            if (!job.owned) return; // JG: keep an existing user's native priority/download untouched.
            if (job.photo != null) loader.loadFile(ImageLocation.getForPhoto(job.photo, job.message.media.photo),
                    job.parent, "jpg", FileLoader.PRIORITY_LOW, 1);
            else loader.loadFile(job.document, job.parent, FileLoader.PRIORITY_LOW, 1);
        } catch (Throwable t) { finish(job, "START_FAILED:" + t.getClass().getSimpleName()); }
    }

    @Override public void didReceivedNotification(int id, int eventAccount, Object... args) {
        Job job = active;
        if (job == null || job.retaining || eventAccount != account || args.length < 2 || !job.fileName.equals(args[0])) return;
        if (id == NotificationCenter.fileLoadFailed) { finish(job, "NATIVE_FAILED:" + args[1]); return; }
        if (id != NotificationCenter.fileLoaded || !(args[1] instanceof File)) return;
        if (timeout != null) AndroidUtilities.cancelRunOnUIThread(timeout);
        job.retaining = true;
        File source = (File) args[1];
        // JG: only native full-completion event can publish a complete .temp rename fallback.
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            JgDeletedMessagesStore.DeletedMessage updated = null;
            try {
            if (job.epoch == epoch && job.generation == store.getMediaGeneration()
                    && job.user == UserConfig.getInstance(account).getClientUserId()
                    && JgSettingsStore.deletedMessagesEnabled(account) && verified(job, source)) {
                if (job.receipt) {
                    // JG: publish the actual TL owner, not RecoveryParent's routing-only
                    // TL_message descriptor (secret TTL/random-id/author live on the owner).
                    JgRetainedMedia.onComplete(account, job.message, source);
                    // JG: publish to receipt archive, without manufacturing a deleted row.
                    JgReceivedMedia.capture(account, job.snapshot.dialogId, job.snapshot.messageId,
                            Math.max(job.message.date, job.message.edit_date), job.snapshot.raw, source.getAbsolutePath());
                    updated = job.snapshot; // JG: queued for private receipt copy, not a deleted-row insertion.
                } else updated = store.retainDownloadedOriginal(job.snapshot, source, job.document);
            }
            } catch (Throwable t) {
                JgLog.force("JG original verify failed a" + account + " mid=" + job.snapshot.messageId
                        + " reason=" + t.getClass().getSimpleName());
            }
            final JgDeletedMessagesStore.DeletedMessage result = updated;
            AndroidUtilities.runOnUIThread(() -> {
                if (active != job || job.epoch != epoch) return;
                if (!job.receipt && result != null && JgSettingsStore.deletedMessagesEnabled(account)
                        && job.generation == store.getMediaGeneration()) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.jgDeletedMediaReady,
                            result.dialogId, result.messageId, job.generation);
                }
                finish(job, result == null ? "VERIFY_OR_COPY_FAILED" : job.receipt ? "RECEIPT_COPY_QUEUED" : "OK");
            });
        });
    }

    private static boolean verified(Job job, File source) {
        if (!source.isFile() || !source.canRead() || source.length() < job.expected || source.length() > MAX_BYTES) return false;
        if (job.photo == null) return true;
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
        return bounds.outWidth >= job.photo.w && bounds.outHeight >= job.photo.h;
    }

    private void finish(Job job, String result) {
        if (active != job) return;
        if (timeout != null) AndroidUtilities.cancelRunOnUIThread(timeout);
        timeout = null; pending.remove(job.key); admitted.decrementAndGet(account); active = null;
        recent.remove(job.key); recent.put(job.key, SystemClock.elapsedRealtime());
        while (recent.size() > MAX_RECENT) recent.remove(recent.keySet().iterator().next());
        JgLog.force("JG original result a" + account + " mid=" + job.snapshot.messageId + " result=" + result);
        startNext();
    }

    private void observe(boolean enabled) {
        if (observing == enabled) return;
        NotificationCenter center = NotificationCenter.getInstance(account);
        if (enabled) { center.addObserver(this, NotificationCenter.fileLoaded); center.addObserver(this, NotificationCenter.fileLoadFailed); }
        else { center.removeObserver(this, NotificationCenter.fileLoaded); center.removeObserver(this, NotificationCenter.fileLoadFailed); }
        observing = enabled;
    }

    private void cancel(Job job) {
        // JG: cancel only an operation still owned by this detached snapshot parent.
        FileLoader.getInstance(account).cancelJgDeletedDownload(job.fileName, job.parent);
    }

    private void reset() {
        epoch++;
        if (timeout != null) AndroidUtilities.cancelRunOnUIThread(timeout);
        Job job = active; active = null; waiting.clear();
        admitted.addAndGet(account, -pending.size());
        pending.clear(); recent.clear(); timeout = null;
        observe(false);
        if (job != null && job.owned) cancel(job);
    }

    public static void stop(int account) {
        AndroidUtilities.runOnUIThread(() -> {
            if (instances[account] != null) instances[account].reset();
            // JG: already-open chat fragments drop their optional ready observers on OFF/logout.
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.jgDeletedMediaReady);
        });
    }
}
