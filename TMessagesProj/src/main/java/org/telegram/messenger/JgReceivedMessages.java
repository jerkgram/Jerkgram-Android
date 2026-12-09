package org.telegram.messenger;

import android.text.TextUtils;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;
import java.util.ArrayList;

/** JG: receipt journal in the account's private database, exclusively on storageQueue.
 * Separate from messages_v2: cache clearing does not remove received originals.
 * No network requests, read receipts, or media downloads originate here. */
public final class JgReceivedMessages {
    private JgReceivedMessages() {}

    private static void ensure(SQLiteDatabase db) throws Exception {
        db.executeFast("CREATE TABLE IF NOT EXISTS jg_received_messages (uid INTEGER NOT NULL, mid INTEGER NOT NULL, is_channel INTEGER NOT NULL, stamp INTEGER NOT NULL, data BLOB NOT NULL, path TEXT, PRIMARY KEY(uid,mid))").stepThis().dispose();
        db.executeFast("CREATE INDEX IF NOT EXISTS jg_received_mid ON jg_received_messages(is_channel,mid)").stepThis().dispose();
    }

    public static void captureUpdates(int account, ArrayList<TLRPC.Update> updates) {
        if (!JgSettingsStore.deletedMessagesEnabled(account)) return;
        ArrayList<TLRPC.Message> received = new ArrayList<>();
        for (TLRPC.Update update : updates) {
            TLRPC.Message message = null;
            if (update instanceof TL_update.TL_updateNewMessage) message = ((TL_update.TL_updateNewMessage) update).message;
            else if (update instanceof TL_update.TL_updateNewChannelMessage) message = ((TL_update.TL_updateNewChannelMessage) update).message;
            else if (update instanceof TL_update.TL_updateEditMessage) message = ((TL_update.TL_updateEditMessage) update).message;
            else if (update instanceof TL_update.TL_updateEditChannelMessage) message = ((TL_update.TL_updateEditChannelMessage) update).message;
            if (message != null) received.add(message);
        }
        captureDelivery(account, received);
    }

    // JG: difference responses are delivery too, including while all chats are closed.
    public static void captureDelivery(int account, ArrayList<TLRPC.Message> messages) {
        if (!messages.isEmpty() && JgSettingsStore.deletedMessagesEnabled(account)) {
            MessagesStorage storage = MessagesStorage.getInstance(account);
            ArrayList<TLRPC.Message> received = new ArrayList<>(messages);
            // Enqueued before captureRemote and native deletion, including a single mixed batch.
            storage.getStorageQueue().postRunnable(() -> record(storage, account, received, true));
        }
    }

    public static void record(MessagesStorage storage, int account, ArrayList<TLRPC.Message> messages) {
        record(storage, account, messages, false);
    }

    // JG: difference handler already owns storageQueue; do not enqueue behind its deletes.
    public static void recordDelivery(MessagesStorage storage, int account, ArrayList<TLRPC.Message> messages) {
        record(storage, account, messages, true);
    }

    private static boolean record(MessagesStorage storage, int account, ArrayList<TLRPC.Message> messages, boolean live) {
        if (messages == null || messages.isEmpty()
                || !JgSettingsStore.deletedMessagesEnabled(account)) return true;
        SQLitePreparedStatement state = null;
        SQLiteDatabase db = storage.getDatabase();
        boolean ownTransaction = false;
        boolean success = false;
        try {
            ensure(db);
            ownTransaction = !db.isInTransaction();
            if (ownTransaction) db.beginTransaction();
            // Reject stale history pages and repeated updates without rewriting the blob.
            String statement = "INSERT OR REPLACE INTO jg_received_messages(uid,mid,is_channel,stamp,data,path) SELECT ?,?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM jg_received_messages WHERE uid=? AND mid=? AND stamp>=?)";
            // Live updates can carry two edits in the same second; old history pages cannot.
            if (live) statement = statement.replace("stamp>=?", "(stamp>? OR (stamp=? AND data=?))");
            state = db.executeFast(statement);
            for (TLRPC.Message message : messages) {
                if (!JgProtectedContent.canArchive(message) || message.id == 0 || message instanceof TLRPC.TL_messageEmpty
                        || MessageObject.isQuickReply(message) || MessageObject.isWelcomeMessage(message)) continue;
                long did = MessageObject.getDialogId(message);
                // JG: negative IDs are durable IDs in secret chats, not pending cloud messages.
                if (did == 0 || message.id < 0 && !DialogObject.isEncryptedDialog(did)) continue;
                byte[] raw = JgDeletedMessagesStore.serializeMessage(message);
                if (raw == null) throw new IllegalStateException("Unable to serialize receipt");
                NativeByteBuffer data = new NativeByteBuffer(raw.length);
                try {
                    data.writeBytes(raw);
                    int stamp = Math.max(message.date, message.edit_date);
                    state.requery();
                    state.bindLong(1, did);
                    state.bindInteger(2, message.id);
                    state.bindInteger(3, message.peer_id != null && message.peer_id.channel_id != 0 ? 1 : 0);
                    state.bindInteger(4, stamp);
                    state.bindByteBuffer(5, data);
                    state.bindString(6, message.attachPath == null ? "" : message.attachPath);
                    state.bindLong(7, did);
                    state.bindInteger(8, message.id);
                    state.bindInteger(9, stamp);
                    if (live) { state.bindInteger(10, stamp); state.bindByteBuffer(11, data); }
                    state.step();
                    // JG: only live delivery; never scan/download old pages on opening a chat.
                    if (live && message.media != null && (message.media.document != null || message.media.photo != null))
                        JgDeletedMediaDownload.received(account, did, message.id, raw, message.random_id);
                    if (message.media != null && (message.media.photo != null || message.media.document != null))
                        JgReceivedMedia.capture(account, did, message.id, stamp, raw, message.attachPath);
                } finally { data.reuse(); }
            }
            success = true;
        } catch (Exception e) {
            FileLog.e("JG receipt journal write failed", e);
        } finally {
            if (state != null) state.dispose();
            if (ownTransaction) {
                if (success) db.commitTransaction();
                else {
                    try { db.rollbackTransaction(); }
                    catch (Exception e) { success = false; FileLog.e(e); }
                }
            }
        }
        return success;
    }

    // JG: storageQueue owns the source; native deletion resumes only after archive commit.
    static boolean archiveDialog(MessagesStorage storage, int account, long did) throws Exception {
        SQLiteDatabase db = storage.getDatabase();
        ensure(db);
        SQLiteCursor cursor = db.queryFinalized("SELECT data FROM messages_v2 WHERE uid=?", did);
        ArrayList<TLRPC.Message> originals = new ArrayList<>();
        try {
            while (cursor.next()) {
                NativeByteBuffer data = cursor.byteBufferValue(0);
                if (data == null) continue;
                try {
                    TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                    if (message == null) throw new IllegalStateException("Unable to decode cached message");
                    message.readAttachPath(data, UserConfig.getInstance(account).getClientUserId());
                    message.dialog_id = did;
                    originals.add(message);
                    if (originals.size() == 64) {
                        if (!record(storage, account, originals, false)) throw new IllegalStateException("Receipt commit failed");
                        originals.clear();
                    }
                } finally { data.reuse(); }
            }
            if (!record(storage, account, originals, false)) throw new IllegalStateException("Receipt commit failed");
        } finally { cursor.dispose(); }
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        long owner = UserConfig.getInstance(account).getClientUserId();
        long generation = store.getMediaGeneration();
        java.util.concurrent.atomic.AtomicBoolean success = new java.util.concurrent.atomic.AtomicBoolean(true);
        cursor = db.queryFinalized("SELECT data,path FROM jg_received_messages WHERE uid=? ORDER BY mid", did);
        ArrayList<JgDeletedCapture.CapturedMessage> batch = new ArrayList<>();
        try {
            while (cursor.next()) {
                TLRPC.Message message = JgDeletedMessagesStore.deserializeMessage(cursor.byteArrayValue(0));
                if (message == null) throw new IllegalStateException("Unreadable receipt during dialog archive");
                message.dialog_id = did;
                message.attachPath = cursor.stringValue(1);
                JgDeletedCapture.CapturedMessage row = JgDeletedCapture.fromMessage(did, message);
                if (row == null && JgProtectedContent.canArchive(message)
                        && !(message instanceof TLRPC.TL_messageEmpty))
                    throw new IllegalStateException("Unable to create archive snapshot");
                if (row != null) { row.sourcePath = message.attachPath; batch.add(row); }
                if (batch.size() == 64) {
                    persistDialogBatch(store, batch, success);
                    batch = new ArrayList<>();
                }
            }
            persistDialogBatch(store, batch, success);
        } finally { cursor.dispose(); }
        java.util.concurrent.CountDownLatch committed = new java.util.concurrent.CountDownLatch(1);
        store.getQueue().postRunnable(committed::countDown);
        // Source queue stays ordered during publication; no UI thread waits.
        if (!committed.await(30, java.util.concurrent.TimeUnit.SECONDS)) return false;
        return success.get() && owner == UserConfig.getInstance(account).getClientUserId()
                && generation == store.getMediaGeneration();
    }

    private static void persistDialogBatch(JgDeletedMessagesStore store,
            ArrayList<JgDeletedCapture.CapturedMessage> batch, java.util.concurrent.atomic.AtomicBoolean success) {
        if (batch.isEmpty()) return;
        store.getQueue().postRunnable(() -> {
            try { if (!store.addCaptured(batch)) success.set(false); }
            catch (Exception e) { success.set(false); FileLog.e(e); }
        });
    }

    // JG: promote received originals missing from native cache before a remote cutoff.
    // Called on storageQueue, before native deletion; each store task holds at most 64 rows.
    static void archiveCutoff(MessagesStorage storage, int account, long did, int maxId) {
        if (!JgSettingsStore.deletedMessagesEnabled(account)) return;
        SQLiteCursor cursor = null;
        try {
            SQLiteDatabase db = storage.getDatabase();
            ensure(db);
            cursor = db.queryFinalized("SELECT r.data,r.path FROM jg_received_messages r WHERE r.uid=? AND r.mid<=? AND NOT EXISTS (SELECT 1 FROM messages_v2 m WHERE m.uid=r.uid AND m.mid=r.mid) ORDER BY r.mid", did, maxId);
            ArrayList<JgDeletedCapture.CapturedMessage> batch = new ArrayList<>();
            while (cursor.next()) {
                TLRPC.Message message = JgDeletedMessagesStore.deserializeMessage(cursor.byteArrayValue(0));
                if (message == null) continue;
                message.dialog_id = did;
                message.attachPath = cursor.stringValue(1);
                JgDeletedCapture.CapturedMessage row = JgDeletedCapture.fromMessage(did, message);
                if (row != null) { row.sourcePath = message.attachPath; batch.add(row); }
                if (batch.size() == 64) { queueCutoff(account, batch); batch = new ArrayList<>(); }
            }
            queueCutoff(account, batch);
        } catch (Exception e) { FileLog.e("JG received cutoff archive failed", e); }
        finally { if (cursor != null) cursor.dispose(); }
    }

    private static void queueCutoff(int account, ArrayList<JgDeletedCapture.CapturedMessage> batch) {
        if (batch.isEmpty()) return;
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            try { store.addCaptured(batch); }
            catch (Exception e) { FileLog.e("JG received cutoff persist failed", e); }
        });
    }

    // JG: explicit archive deletion runs in FIFO order after earlier receipt/capture work.
    public static void clear(int account, Runnable complete) {
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            try {
                ensure(storage.getDatabase());
                storage.getDatabase().executeFast("DELETE FROM jg_received_messages").stepThis().dispose();
            } catch (Exception e) { FileLog.e("JG receipt journal clear failed", e); }
            JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
            store.getQueue().postRunnable(() -> {
                store.clearAll();
                AndroidUtilities.runOnUIThread(complete);
            });
        });
    }

    static void restore(MessagesStorage storage, long did, ArrayList<Integer> missing,
                        ArrayList<JgDeletedCapture.CapturedMessage> output) {
        if (missing.isEmpty()) return;
        SQLiteCursor cursor = null;
        try {
            SQLiteDatabase db = storage.getDatabase();
            ensure(db);
            cursor = db.queryFinalized("SELECT uid,mid,data,path FROM jg_received_messages WHERE mid IN ("
                    + TextUtils.join(",", missing) + ") AND " + (did == 0 ? "is_channel=0" : "uid=" + did));
            while (cursor.next()) {
                TLRPC.Message message = JgDeletedMessagesStore.deserializeMessage(cursor.byteArrayValue(2));
                if (message == null) continue;
                message.dialog_id = cursor.longValue(0);
                message.attachPath = cursor.stringValue(3);
                JgDeletedCapture.CapturedMessage captured = JgDeletedCapture.fromMessage(message.dialog_id, message);
                if (captured != null) {
                    captured.sourcePath = message.attachPath;
                    output.add(captured);
                    missing.remove((Integer) cursor.intValue(1));
                }
            }
        } catch (Exception e) {
            FileLog.e("JG receipt journal restore failed", e);
        } finally { if (cursor != null) cursor.dispose(); }
    }
}
