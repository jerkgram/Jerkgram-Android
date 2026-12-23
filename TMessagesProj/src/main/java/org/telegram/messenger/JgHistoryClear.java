package org.telegram.messenger;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

// a private history can disappear without a delete update for every message.
final class JgHistoryClear {
    private static final int PAGE = 64;
    private static final String LAST_LOCAL =
            "SELECT MAX(mid) FROM (SELECT MAX(mid) AS mid FROM jg_received_messages WHERE uid=? AND mid>0"
            + " UNION ALL SELECT MAX(mid) FROM messages_v2 WHERE uid=? AND mid>0)";
    private static final String ORIGINALS =
            "SELECT mid,data,path,0 FROM jg_received_messages WHERE uid=? AND mid>0 AND mid<=?"
            + " UNION ALL SELECT m.mid,m.data,NULL,1 FROM messages_v2 m WHERE m.uid=? AND m.mid>0 AND m.mid<=?"
            + " AND NOT EXISTS (SELECT 1 FROM jg_received_messages r WHERE r.uid=m.uid AND r.mid=m.mid)"
            + " ORDER BY 1 DESC LIMIT ?";

    private final MessagesStorage storage;
    private final JgDeletedMessagesStore store;
    private final int account;
    private final long did, owner, generation;
    private int maxId, nextId;
    private boolean refreshed, superseded;

    private JgHistoryClear(MessagesStorage storage, int account, long did) {
        this.storage = storage;
        this.account = account;
        this.did = did;
        store = JgDeletedMessagesStore.getInstance(account);
        owner = UserConfig.getInstance(account).getClientUserId();
        generation = store.getMediaGeneration();
    }

    private boolean valid() {
        return owner != 0 && owner == UserConfig.getInstance(account).getClientUserId()
                && generation == store.getMediaGeneration() && JgSettingsStore.deletedMessagesEnabled(account);
    }

    // queue the upper bound before sending getHistory. Both callbacks run in FIFO order.
    static JgHistoryClear beforeRequest(int account, long did, TLRPC.TL_messages_getHistory req) {
        if (!DialogObject.isUserDialog(did) || !JgSettingsStore.deletedMessagesEnabled(account)
                || req.limit <= 0 || req.offset_id != 0 || req.offset_date != 0 || req.add_offset != 0
                || req.min_id != 0 || req.max_id != 0 || req.hash != 0) return null;
        MessagesStorage storage = MessagesStorage.getInstance(account);
        JgHistoryClear check = new JgHistoryClear(storage, account, did);
        storage.getStorageQueue().postRunnable(check::snapshot);
        return check;
    }

    private void snapshot() {
        if (!valid()) return;
        try {
            SQLiteDatabase db = storage.getDatabase();
            JgReceivedMessages.ensure(db);
            SQLiteCursor cursor = db.queryFinalized(LAST_LOCAL, did, did);
            try {
                if (cursor.next() && !cursor.isNull(0)) maxId = cursor.intValue(0);
            } finally { cursor.dispose(); }
        } catch (Exception e) {
            FileLog.e("JG history boundary lookup failed", e);
        }
    }

    void onResponse(TLRPC.messages_Messages result) {
        if (!result.messages.isEmpty() || result.inexact || result.count != 0
                || !(result instanceof TLRPC.TL_messages_messages || result instanceof TLRPC.TL_messages_messagesSlice)) return;
        storage.getStorageQueue().postRunnable(this::start);
    }

    // a history-clear action can reuse the last original's ID.
    static void marker(MessagesStorage storage, int account, long did, int mid) {
        if (mid <= 0 || !DialogObject.isUserDialog(did) || !JgSettingsStore.deletedMessagesEnabled(account)) return;
        JgHistoryClear check = new JgHistoryClear(storage, account, did);
        check.maxId = mid;
        check.start();
    }

    private void start() {
        if (maxId <= 0 || !valid()) return;
        JgHistoryClear previous = storage.jgHistoryClears.get(did);
        if (previous != null && previous.valid() && previous.maxId >= maxId) return;
        if (previous != null) previous.superseded = true;
        storage.jgHistoryClears.put(did, this);
        nextId = maxId;
        readPage();
    }

    private void readPage() {
        // eviction of a completed-boundary cache entry must not truncate an active scan.
        if (!valid() || superseded) return;
        ArrayList<JgDeletedCapture.CapturedMessage> batch = new ArrayList<>(PAGE);
        int count = 0;
        try {
            SQLiteDatabase db = storage.getDatabase();
            JgReceivedMessages.ensure(db);
            SQLiteCursor cursor = db.queryFinalized(ORIGINALS, did, nextId, did, nextId, PAGE);
            try {
                while (cursor.next()) {
                    int mid = cursor.intValue(0);
                    nextId = mid - 1;
                    count++;
                    TLRPC.Message message = readOriginal(cursor);
                    if (message == null || message.id != mid) continue;
                    message.dialog_id = did;
                    JgDeletedCapture.CapturedMessage row = JgDeletedCapture.fromMessage(did, message);
                    if (row != null) {
                        row.sourcePath = message.attachPath;
                        batch.add(row);
                    }
                }
            } finally { cursor.dispose(); }
        } catch (Exception e) {
            FileLog.e("JG cleared history read failed", e);
            forget();
            return;
        }
        final boolean more = count == PAGE && nextId > 0;
        // one outstanding page per dialog. Never block Telegram storage on media copies.
        if (!store.getQueue().postRunnable(() -> {
            if (!valid()) return;
            boolean saved = false;
            try {
                saved = batch.isEmpty() || store.addClearedPage(did, batch);
            } catch (Exception e) {
                FileLog.e("JG cleared history write failed", e);
            }
            final boolean committed = saved;
            storage.getStorageQueue().postRunnable(() -> {
                if (superseded || !valid()) return;
                if (!committed) {
                    forget();
                    return;
                }
                if (!more || !refreshed && !batch.isEmpty()) {
                    refreshed = true;
                    notifyReady(account, did, owner, generation);
                }
                if (more) readPage();
            });
        })) forget();
    }

    private void forget() {
        if (storage.jgHistoryClears.get(did) == this) storage.jgHistoryClears.remove(did);
    }

    private TLRPC.Message readOriginal(SQLiteCursor cursor) throws Exception {
        if (cursor.intValue(3) != 0) return readNative(cursor, 1);
        TLRPC.Message message = JgDeletedMessagesStore.deserializeMessage(cursor.byteArrayValue(1));
        if (message != null && !(message.action instanceof TLRPC.TL_messageActionHistoryClear)) {
            message.attachPath = cursor.stringValue(2);
            return message;
        }
        // old clients could journal the marker while the native original still existed.
        SQLiteCursor cached = storage.getDatabase().queryFinalized(
                "SELECT data FROM messages_v2 WHERE uid=? AND mid=?", did, cursor.intValue(0));
        try {
            return cached.next() ? readNative(cached, 0) : null;
        } finally { cached.dispose(); }
    }

    private TLRPC.Message readNative(SQLiteCursor cursor, int column) throws Exception {
        NativeByteBuffer data = cursor.byteBufferValue(column);
        if (data == null) return null;
        try {
            TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
            if (message != null) message.readAttachPath(data, owner);
            return message;
        } finally { data.reuse(); }
    }

    static void notifyReady(int account, long did, long owner, long generation) {
        AndroidUtilities.runOnUIThread(() -> {
            if (owner != 0 && owner == UserConfig.getInstance(account).getClientUserId()
                    && generation == JgDeletedMessagesStore.getInstance(account).getMediaGeneration()
                    && JgSettingsStore.deletedMessagesEnabled(account)) {
                NotificationCenter.getInstance(account).postNotificationName(
                        NotificationCenter.jgDeletedMediaReady, did, 0, generation);
            }
        });
    }
}
