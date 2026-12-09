package org.telegram.messenger;

import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;

/** JG: bounded, off-main retention of already downloaded originals; never starts downloads. */
public final class JgReceivedMedia {
    private static final DispatchQueue copyQueue = new DispatchQueue("jg_received_media");
    private static boolean stagingCleaned; // copyQueue only
    private static final AtomicInteger pending = new AtomicInteger();

    // JG: copying publishes onto store queue before native unlink can be enqueued there.
    static void beforeDelete(Runnable next) {
        copyQueue.postRunnable(next);
    }

    public static void onComplete(int account, Object parent, File file) {
        if (JgDeletedMediaDownload.isRecoveryParent(parent)) return; // JG: coordinator publishes the complete original owner.
        TLRPC.Message message = parent instanceof MessageObject ? ((MessageObject) parent).messageOwner
                : parent instanceof TLRPC.Message ? (TLRPC.Message) parent : null;
        if (!JgProtectedContent.canArchive(message) || message.media == null || !JgSettingsStore.deletedMessagesEnabled(account)) return;
        MessagesStorage storage = MessagesStorage.getInstance(account);
        // Serialize on the storage owner, never on FileLoader's/UI callback.
        storage.getStorageQueue().postRunnable(() -> {
            byte[] raw = JgDeletedMessagesStore.serializeMessage(message);
            capture(account, MessageObject.getDialogId(message), message.id,
                    Math.max(message.date, message.edit_date), raw, file == null ? message.attachPath : file.getAbsolutePath());
        });
    }

    static void capture(int account, long did, int mid, int stamp, byte[] raw, String path) {
        if (raw == null || did == 0 || mid == 0 || mid < 0 && !DialogObject.isEncryptedDialog(did)
                || !JgSettingsStore.deletedMessagesEnabled(account)
                || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)) return;
        if (pending.incrementAndGet() > 64) { pending.decrementAndGet(); return; }
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        long user = UserConfig.getInstance(account).getClientUserId();
        long generation = store.getMediaGeneration();
        copyQueue.postRunnable(() -> {
            File temporary = null;
            boolean handedOff = false;
            try {
                if (user != UserConfig.getInstance(account).getClientUserId() || generation != store.getMediaGeneration()
                        || !JgSettingsStore.deletedMessagesEnabled(account)
                        || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)) return;
                TLRPC.Message message = JgDeletedMessagesStore.deserializeMessage(raw);
                if (message == null || message.media == null) return;
                message.dialog_id = did;
                if (!JgProtectedContent.canArchive(message)) return; // JG: recheck on copy owner.
                message.attachPath = path;
                File original;
                if (message.media.photo != null) {
                    int width = 0, height = 0;
                    for (TLRPC.PhotoSize size : message.media.photo.sizes) {
                        if (size.w > width) { width = size.w; height = size.h; }
                    }
                    JgGhostPhoto.Result found = JgGhostPhoto.find(account, message, null, path);
                    if (width <= 0 || found.width < width || found.height < height) return;
                    original = found.file;
                } else if (message.media.document != null) {
                    original = JgGhostDocument.find(account, message, null, path);
                } else return;
                if (original == null || original.length() <= 0 || original.length() > JgDeletedMessagesStore.mediaBudgetBytes(account)) return;
                long mediaId = message.media.document != null ? message.media.document.id : message.media.photo.id;
                File dir = store.getMediaDir();
                if (dir == null) return;
                File destination = new File(dir, "received_" + did + "_" + mid + "_" + mediaId);
                if (!destination.isFile() || destination.length() != original.length()) {
                    File staging = new File(ApplicationLoader.applicationContext.getCacheDir(), "jg_received_staging");
                    if (!staging.isDirectory() && !staging.mkdirs()) throw new java.io.IOException("Cannot create receipt staging directory");
                    if (!stagingCleaned) {
                        File[] leftovers = staging.listFiles();
                        if (leftovers != null) for (File leftover : leftovers)
                            if (!leftover.delete()) FileLog.e("JG receipt staging recovery cleanup failed");
                        stagingCleaned = true;
                    }
                    if (staging.getUsableSpace() < original.length() + 16L * 1024 * 1024)
                        throw new java.io.IOException("Insufficient space for received media");
                    temporary = File.createTempFile("received_", ".part", staging);
                    if (!AndroidUtilities.copyFile(original, temporary) || temporary.length() != original.length())
                        throw new java.io.IOException("Received media copy incomplete");
                }
                File staged = temporary;
                store.getQueue().postRunnable(() -> {
                    try {
                        if (user != UserConfig.getInstance(account).getClientUserId() || generation != store.getMediaGeneration()
                                || !JgSettingsStore.deletedMessagesEnabled(account)
                                || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)) return;
                        if (staged != null) {
                            if (!staged.renameTo(destination)) throw new java.io.IOException("Received media commit failed");
                            store.applyMediaBudget();
                        }
                        if (!destination.isFile()) return;
                        store.linkReceivedOriginal(did, mid, mediaId, destination);
                        MessagesStorage storage = MessagesStorage.getInstance(account);
                        storage.getStorageQueue().postRunnable(() -> {
                            if (user != UserConfig.getInstance(account).getClientUserId() || generation != store.getMediaGeneration()) return;
                            SQLitePreparedStatement update = null;
                            org.telegram.tgnet.NativeByteBuffer data = null;
                            try {
                                update = storage.getDatabase().executeFast("UPDATE jg_received_messages SET path=? WHERE uid=? AND mid=? AND stamp=? AND data=?");
                                update.bindString(1, destination.getAbsolutePath());
                                update.bindLong(2, did); update.bindInteger(3, mid); update.bindInteger(4, stamp);
                                data = new org.telegram.tgnet.NativeByteBuffer(raw.length); data.writeBytes(raw);
                                update.bindByteBuffer(5, data); update.step();
                            } catch (Exception e) { FileLog.e("JG received media index failed", e); }
                            finally { if (update != null) update.dispose(); if (data != null) data.reuse(); }
                        });
                    } catch (Exception e) { FileLog.e("JG received media commit failed", e); }
                    finally {
                        if (staged != null && staged.exists() && !staged.delete()) FileLog.e("JG receipt staging cleanup failed");
                        pending.decrementAndGet();
                    }
                });
                handedOff = true;
            } catch (Exception e) { FileLog.e("JG received media retention failed", e); }
            finally {
                if (!handedOff) {
                    if (temporary != null && temporary.exists() && !temporary.delete()) FileLog.e("JG received media partial cleanup failed");
                    pending.decrementAndGet();
                }
            }
        });
    }

    static File retainedFile(int account, long did, int mid, TLRPC.Message message) {
        if (message == null || message.media == null) return null;
        long mediaId = message.media.document != null ? message.media.document.id
                : message.media.photo != null ? message.media.photo.id : 0;
        if (mediaId == 0) return null;
        File dir = JgDeletedMessagesStore.getInstance(account).getMediaDir();
        if (dir == null) return null;
        File file = new File(dir, "received_" + did + "_" + mid + "_" + mediaId);
        return file.isFile() ? file : null;
    }

    // JG: immutable snapshot for one eviction pass on the serial store queue.
    private static final class BudgetFile {
        final File file;
        final long modified, bytes;
        BudgetFile(File file) {
            this.file = file;
            modified = file.lastModified();
            bytes = file.length();
        }
    }

    // Called only on the same store queue as all copies/evictions. Shares the archive budget.
    static long enforceBudget(File dir, long budget) {
        File[] files = dir == null ? null : dir.listFiles((folder, name) -> name.startsWith("received_"));
        if (files == null) return 0;
        // JG: sort cached metadata; File.lastModified in the comparator did O(n log n) stat calls.
        BudgetFile[] entries = new BudgetFile[files.length];
        for (int i = 0; i < files.length; i++) entries[i] = new BudgetFile(files[i]);
        Arrays.sort(entries, Comparator.comparingLong((BudgetFile item) -> item.modified).reversed());
        long used = 0;
        for (BudgetFile entry : entries) {
            File file = entry.file;
            long size = entry.bytes;
            if (file.getName().endsWith(".part") || used + size > budget) {
                if (!file.delete()) { used += size; FileLog.e("JG received media eviction failed"); }
            } else used += size;
        }
        return used;
    }
}
