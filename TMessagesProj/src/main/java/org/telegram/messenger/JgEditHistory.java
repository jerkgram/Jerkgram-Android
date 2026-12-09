package org.telegram.messenger;

import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.util.ArrayList;
import java.util.Arrays;

// JG: account-owned native database; all reads/writes run on its storage queue.
public final class JgEditHistory {
    private static void schema(SQLiteDatabase db) throws Exception {
        db.executeFast("CREATE TABLE IF NOT EXISTS jg_edit_history(did INTEGER, mid INTEGER, stamp INTEGER, body BLOB, PRIMARY KEY(did,mid,stamp,body))").stepThis().dispose();
    }
    private static byte[] encode(TLRPC.Message m) {
        SerializedData d = new SerializedData();
        d.writeString(m.message == null ? "" : m.message);
        d.writeInt32(m.entities.size());
        for (TLRPC.MessageEntity e : m.entities) e.serializeToStream(d);
        byte[] b = d.toByteArray(); d.cleanup(); return b;
    }
    private static void insert(SQLiteDatabase db, long did, int mid, TLRPC.Message m, byte[] bytes) throws Exception {
        // JG: reuse the bytes already encoded for comparison; edits were serialized twice.
        NativeByteBuffer buffer = new NativeByteBuffer(bytes.length);
        SQLitePreparedStatement st = null;
        try {
            buffer.writeBytes(bytes);
            st = db.executeFast("INSERT OR IGNORE INTO jg_edit_history VALUES(?,?,?,?)");
            st.bindLong(1,did); st.bindInteger(2,mid); st.bindInteger(3,m.edit_date > 0 ? m.edit_date : m.date);
            st.bindByteBuffer(4,buffer); st.step();
        } finally { if(st != null) st.dispose(); buffer.reuse(); }
    }
    // JG: invoked before replacement, inside the native write transaction. No server history queries.
    public static void capture(SQLiteDatabase db, TLRPC.Message next) {
        if(!JgProtectedContent.canArchive(next) || next.id <= 0 || next.edit_date <= 0 || next.action != null) return;
        long did = MessageObject.getDialogId(next);
        if(DialogObject.isEncryptedDialog(did)) return;
        SQLiteCursor c = null; NativeByteBuffer data = null;
        try {
            c = db.queryFinalized("SELECT data FROM messages_v2 WHERE uid = ? AND mid = ?",did,next.id);
            if(!c.next()) return;
            data = c.byteBufferValue(0); if(data == null) return;
            TLRPC.Message old = TLRPC.Message.TLdeserialize(data,data.readInt32(false),false);
            if(!JgProtectedContent.canArchive(old) || old instanceof TLRPC.TL_messageEmpty || old.edit_date > next.edit_date) return;
            byte[] oldBytes = encode(old), nextBytes = encode(next);
            if (Arrays.equals(oldBytes, nextBytes)) return;
            schema(db); insert(db,did,next.id,old,oldBytes); insert(db,did,next.id,next,nextBytes);
        } catch(Exception e) { FileLog.e(e); }
        finally { if(data != null) data.reuse(); if(c != null) c.dispose(); }
    }
    public static void load(int account,long did,int mid,int offset,java.util.function.Consumer<ArrayList<TLRPC.Message>> callback) {
        long session = UserConfig.getInstance(account).getClientUserId();
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            ArrayList<TLRPC.Message> result = new ArrayList<>(); SQLiteCursor c = null;
            try {
                SQLiteDatabase db = storage.getDatabase(); schema(db);
                c = db.queryFinalized("SELECT stamp,body FROM jg_edit_history WHERE did = ? AND mid = ? ORDER BY stamp DESC,rowid DESC LIMIT 50 OFFSET ?",did,mid,offset);
                while(c.next()) {
                    NativeByteBuffer b = c.byteBufferValue(1);
                    try {
                        TLRPC.Message m = new TLRPC.TL_message(); m.id=mid; m.dialog_id=did; m.date=c.intValue(0);
                        m.message=b.readString(true); int count=b.readInt32(true);
                        if(count < 0 || count > 4096) continue;
                        for(int i=0;i<count;i++) m.entities.add(TLRPC.MessageEntity.TLdeserialize(b,b.readInt32(true),true));
                        result.add(m);
                    } finally { if(b != null)b.reuse(); }
                }
            } catch(Exception e) { FileLog.e(e); }
            finally { if(c != null)c.dispose(); }
            AndroidUtilities.runOnUIThread(() -> {if(session == UserConfig.getInstance(account).getClientUserId())callback.accept(result);});
        });
    }
    private JgEditHistory() {}
}
