package org.telegram.messenger;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

// JG: separate private archive. Telegram messages/TTL/consumed state are never rewritten for retention.
public final class JgRetainedMedia {
    private static final DispatchQueue queue = new DispatchQueue("jg-retained-media");
    private static final AtomicInteger pending = new AtomicInteger(); // bounded accepted copy jobs
    public interface Callback { void run(Entry entry); }
    public interface ListCallback { void run(ArrayList<Entry> entries); }
    public static final class Entry {
        public final int account, mid; public final long user, dialog, randomId;
        public final String path; public final boolean viewed; public final byte[] raw;
        Entry(int a, long u, long d, int m, String p, boolean v, byte[] r, long rid) {
            account=a;user=u;dialog=d;mid=m;path=p;viewed=v;raw=r;randomId=rid;
        }
        // JG: presentation-only copy. The archive retains the original TTL and server state.
        public MessageObject chatObject() {
            MessageObject original=object();
            TLRPC.Message message=original.messageOwner;
            int originalTtl=message.media!=null && message.media.ttl_seconds>0?message.media.ttl_seconds:message.ttl;
            message.ttl=0;message.destroyTime=0;message.destroyTimeMillis=0;
            message.media_unread=false;
            if(message.media!=null){message.media.ttl_seconds=0;message.media.flags&=~4;}
            MessageObject local=new MessageObject(account,message,true,false);
            local.jgRetainedTtl=originalTtl;
            local.jgRetainedView=true;local.attachPathExists=true;local.mediaExists=true;
            return local;
        }
        public MessageObject object() {
            SerializedData data = new SerializedData(raw);
            TLRPC.Message message;
            try { message = TLRPC.Message.TLdeserialize(data, data.readInt32(true), true); }
            finally { data.cleanup(); }
            message.dialog_id = dialog; message.attachPath = path;
            message.random_id = randomId; // JG: secret wire serialization omits local reply identity.
            // This detached local viewer object carries original TTL/media attributes; no RPC owners use it.
            MessageObject object = new MessageObject(account, message, false, false);
            object.jgRetainedTtl=message.media!=null && message.media.ttl_seconds>0?message.media.ttl_seconds:message.ttl;
            object.jgRetainedView = true; object.attachPathExists = true; object.mediaExists = true;
            return object;
        }
    }
    private static File directory(int account, long user) {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "jg_protected/a"+account+"/u"+user+"/retained");
    }
    private static SQLiteDatabase db(int account, long user) {
        File dir = directory(account, user);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("No private archive");
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(dir, "index.db"), null);
        db.execSQL("CREATE TABLE IF NOT EXISTS retained (did INTEGER NOT NULL, mid INTEGER NOT NULL, path TEXT NOT NULL, viewed INTEGER NOT NULL DEFAULT 0, raw BLOB NOT NULL, saved INTEGER NOT NULL, PRIMARY KEY(did,mid))");
        // JG: additive migration; existing archived originals remain intact.
        if (db.getVersion() < 1) {
            db.beginTransaction();
            try {
                db.execSQL("ALTER TABLE retained ADD COLUMN random_id INTEGER NOT NULL DEFAULT 0");
                db.setVersion(1);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        return db;
    }
    public static void beforeView(MessageObject object) {
        if (object != null && !object.jgRetainedView) {
            JgLog.force("JG retained before-view a" + object.currentAccount + " mid=" + object.getId()
                    + " ttl=" + (object.messageOwner.media == null ? 0 : object.messageOwner.media.ttl_seconds));
            capture(object.currentAccount, object.messageOwner, null);
        }
    }
    // Resolve the complete resource before the first view starts Telegram's expiry lifecycle.
    // The archive queue serializes publication before the callback; failure falls back to stock viewing.
    public static void retainBeforeView(MessageObject object, Callback callback) {
        if (object == null || !JgProtectedContent.preserveEphemeral(object.currentAccount)
                || !JgProtectedContent.ephemeral(object.messageOwner)) {
            callback.run(null);
            return;
        }
        int account = object.currentAccount;
        long dialog = object.getDialogId();
        int mid = object.getId();
        JgProtectedResources.acquire(object, JgSettingsStore.Keys.RETAIN_EPHEMERAL, (file, error) -> {
            if (file == null) {
                callback.run(null);
                return;
            }
            capture(account, object.messageOwner, file);
            queue.postRunnable(file::delete);
            load(account, dialog, mid, callback);
        });
    }
    public static void onComplete(int account, Object parent, File finalFile) {
        if (JgDeletedMediaDownload.isRecoveryParent(parent)) return; // JG: routing marker is not a serializable secret owner.
        if (parent instanceof MessageObject) {
            MessageObject object = (MessageObject) parent;
            if (object.currentAccount == account && !object.jgRetainedView) capture(account, object.messageOwner, finalFile);
        } else if (parent instanceof TLRPC.Message) {
            capture(account, (TLRPC.Message) parent, finalFile); // JG: secret/background downloads.
        }
    }
    public static void beforeExpiry(int account, TLRPC.Message message) { capture(account, message, null); }
    private static void capture(int account, TLRPC.Message message, File completed) {
        if (!JgProtectedContent.retain(account) || !JgProtectedContent.ephemeral(message)) {
            JgLog.force("JG retained skip a" + account + " mid=" + (message == null ? 0 : message.id)
                    + " enabled=" + JgProtectedContent.retain(account)
                    + " ephemeral=" + JgProtectedContent.ephemeral(message));
            return;
        }
        if (pending.incrementAndGet() > 32) {
            pending.decrementAndGet();
            JgLog.force("JG retained skip a" + account + " mid=" + message.id + " reason=queue-full");
            return;
        }
        long user = UserConfig.getInstance(account).getClientUserId();
        long dialog = MessageObject.getDialogId(message); int mid = message.id;
        if (user == 0 || dialog == 0 || mid == 0 || mid < 0 && !DialogObject.isEncryptedDialog(dialog)) {
            pending.decrementAndGet();
            JgLog.force("JG retained skip a" + account + " mid=" + mid + " reason=identity");
            return;
        }
        SerializedData data = new SerializedData();
        byte[] raw;
        try { message.serializeToStream(data); raw=data.toByteArray(); }
        catch (Exception ignored) { pending.decrementAndGet(); return; }
        finally { data.cleanup(); }
        String attach = message.attachPath;
        final long randomId = message.random_id; // JG: preserve before the detached TL round trip.
        queue.postRunnable(() -> {
            try {
                if (user != UserConfig.getInstance(account).getClientUserId() || !JgProtectedContent.retain(account)) return;
                SerializedData input = new SerializedData(raw); TLRPC.Message copy;
                try { copy=TLRPC.Message.TLdeserialize(input,input.readInt32(true),true); } finally { input.cleanup(); }
                copy.dialog_id=dialog;copy.attachPath=attach;
                try (SQLiteDatabase database = db(account,user)) {
                    try (Cursor cursor = database.rawQuery("SELECT path FROM retained WHERE did=? AND mid=?",new String[]{""+dialog,""+mid})) {
                        if (cursor.moveToFirst() && new File(cursor.getString(0)).length()>0) return;
                    }
                    File source = completed != null ? completed : JgProtectedResources.complete(account, copy);
                    if (source == null) {
                        JgLog.force("JG retained result a" + account + " mid=" + mid + " result=NO_SOURCE");
                        return;
                    }
                    String ext = copy.media.document == null ? "jpg" : extension(copy.media.document.mime_type);
                    File target = new File(directory(account,user),dialog+"_"+mid+"."+ext);
                    JgProtectedFiles.copy(source,target,JgProtectedResources.expected(copy));
                    if (user != UserConfig.getInstance(account).getClientUserId()) { target.delete(); return; }
                    ContentValues values=new ContentValues();values.put("did",dialog);values.put("mid",mid);
                    values.put("path",target.getAbsolutePath());values.put("raw",raw);
                    values.put("random_id",randomId);
                    values.put("viewed",copy.destroyTime>0?1:0);values.put("saved",System.currentTimeMillis());
                    database.insertWithOnConflict("retained",null,values,SQLiteDatabase.CONFLICT_REPLACE);
                    JgLog.force("JG retained result a" + account + " mid=" + mid + " result=OK bytes=" + target.length());
                    Entry retained=new Entry(account,user,dialog,mid,target.getPath(),copy.destroyTime>0,raw,randomId);
                    AndroidUtilities.runOnUIThread(()->{
                        if(user!=UserConfig.getInstance(account).getClientUserId()||!JgProtectedContent.preserveEphemeral(account))return;
                        ArrayList<MessageObject> rows=new ArrayList<>();rows.add(retained.chatObject());
                        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.replaceMessagesObjects,dialog,rows);
                    });
                }
            } catch (Exception error) {
                JgLog.force("JG retained result a" + account + " mid=" + mid + " result=FAILED type="
                        + error.getClass().getSimpleName());
                // No success is published; stock expiry still completes even if retention fails.
            } finally { pending.decrementAndGet(); }
        });
    }
    private static String extension(String mime) {
        if ("video/mp4".equals(mime)) return "mp4";
        if ("audio/ogg".equals(mime)) return "ogg";
        if ("image/jpeg".equals(mime)) return "jpg";
        if ("image/gif".equals(mime)) return "gif";
        return "bin";
    }
    public static void viewed(MessageObject object) {
        if (object==null || object.jgRetainedView || !JgProtectedContent.retain(object.currentAccount)) return;
        int account=object.currentAccount,mid=object.getId();long did=object.getDialogId();
        long user=UserConfig.getInstance(account).getClientUserId();
        queue.postRunnable(() -> {
            try (SQLiteDatabase database=db(account,user)) {
                ContentValues v=new ContentValues();v.put("viewed",1);
                database.update("retained",v,"did=? AND mid=?",new String[]{""+did,""+mid});
            } catch (Exception ignored) {}
        });
    }
    // FileLoader calls this barrier before unlinking. Only deletion waits; UI/storage semantic expiry proceeds.
    public static void beforeDelete(Runnable unlink) {
        if (pending.get()==0) unlink.run(); else queue.postRunnable(unlink);
    }
    public static void load(int account,long dialog,int mid,Callback callback) {
        if (!JgProtectedContent.reopen(account)) { AndroidUtilities.runOnUIThread(() -> callback.run(null)); return; }
        long user=UserConfig.getInstance(account).getClientUserId();
        queue.postRunnable(() -> {
            Entry found=null;
            try (SQLiteDatabase database=db(account,user);
                 Cursor cursor=database.rawQuery("SELECT did,mid,path,viewed,raw,random_id FROM retained WHERE did=? AND mid=?",new String[]{""+dialog,""+mid})) {
                if(cursor.moveToFirst()) found=entry(account,user,cursor);
            } catch(Exception ignored){}
            Entry result=found;
            JgLog.force("JG retained load a" + account + " mid=" + mid + " result=" + (result == null ? "MISS" : "OK"));
            AndroidUtilities.runOnUIThread(() -> callback.run(user==UserConfig.getInstance(account).getClientUserId()
                    && JgProtectedContent.enabled(account,JgSettingsStore.Keys.REOPEN_EPHEMERAL)?result:null));
        });
    }
    public static void list(int account,int offset,ListCallback callback) {
        if (!JgProtectedContent.reopen(account)) { AndroidUtilities.runOnUIThread(() -> callback.run(new ArrayList<>())); return; }
        long user=UserConfig.getInstance(account).getClientUserId();
        queue.postRunnable(() -> {
            ArrayList<Entry> entries=new ArrayList<>();
            try(SQLiteDatabase database=db(account,user);
                Cursor cursor=database.rawQuery("SELECT did,mid,path,viewed,raw,random_id FROM retained ORDER BY saved DESC LIMIT 50 OFFSET ?",new String[]{""+Math.max(0,offset)})) {
                while(cursor.moveToNext()){Entry e=entry(account,user,cursor);if(e!=null)entries.add(e);}
            }catch(Exception ignored){}
            AndroidUtilities.runOnUIThread(() -> callback.run(user==UserConfig.getInstance(account).getClientUserId()?entries:new ArrayList<>()));
        });
    }
    private static Entry entry(int account,long user,Cursor cursor) throws Exception {
        File file=new File(cursor.getString(2));
        if(!file.getCanonicalPath().startsWith(directory(account,user).getCanonicalPath()+File.separator)||file.length()<=0)return null;
        return new Entry(account,user,cursor.getLong(0),cursor.getInt(1),file.getPath(),cursor.getInt(3)!=0,cursor.getBlob(4),cursor.getLong(5));
    }
    private JgRetainedMedia() {}
}
