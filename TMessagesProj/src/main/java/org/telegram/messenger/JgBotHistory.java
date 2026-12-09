package org.telegram.messenger;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;

// JG: bot-owned durable journal, independent of reusable login slots. No Bot API polling.
public final class JgBotHistory {
    private static final DispatchQueue queue = new DispatchQueue("jg-bot-history");
    private static final long[] waitingBot = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] ready = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final Map<Integer, ArrayList<Runnable>> waiting = new HashMap<>();
    public static long botId(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        return user != null && user.bot ? user.id : 0;
    }
    private static boolean same(int account, long bot) { return bot != 0 && botId(account) == bot; }
    private static SQLiteDatabase open(long bot) {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "bot_history");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Bot archive directory unavailable");
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(new File(dir, bot + ".sqlite"), null);
        if(db.getVersion()>1){db.close();throw new IllegalStateException("Unsupported bot archive version");}
        db.execSQL("CREATE TABLE IF NOT EXISTS identity(bot_id INTEGER PRIMARY KEY)");
        db.execSQL("INSERT OR IGNORE INTO identity VALUES(?)", new Object[]{bot});
        try(Cursor identity=db.rawQuery("SELECT bot_id FROM identity",null)) {
            if(!identity.moveToFirst()||identity.getLong(0)!=bot||identity.moveToNext()){db.close();throw new IllegalStateException("Bot archive identity mismatch");}
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS peers(peer_id INTEGER PRIMARY KEY, kind TEXT NOT NULL, name TEXT NOT NULL, username TEXT, raw BLOB)");
        db.execSQL("CREATE TABLE IF NOT EXISTS messages(peer_id INTEGER NOT NULL, mid INTEGER NOT NULL, date INTEGER NOT NULL, raw BLOB NOT NULL, source TEXT NOT NULL, PRIMARY KEY(peer_id,mid))");
        db.execSQL("CREATE TABLE IF NOT EXISTS dialogs(account_id INTEGER NOT NULL, bot_id INTEGER NOT NULL, peer_id INTEGER PRIMARY KEY, peer_type TEXT NOT NULL, display_name TEXT NOT NULL, username TEXT, last_message_id INTEGER NOT NULL, last_message_date INTEGER NOT NULL, first_observed_at INTEGER NOT NULL, last_activity_at INTEGER NOT NULL, source TEXT NOT NULL, search_key TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS removed(peer_id INTEGER NOT NULL,mid INTEGER NOT NULL,PRIMARY KEY(peer_id,mid))");
        db.execSQL("CREATE TABLE IF NOT EXISTS removed_dialogs(peer_id INTEGER PRIMARY KEY)");
        db.execSQL("CREATE INDEX IF NOT EXISTS bot_activity ON dialogs(last_activity_at DESC,peer_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS bot_messages_date ON messages(peer_id,date,mid)");
        if(db.getVersion()==0)db.setVersion(1);
        return db;
    }
    private static byte[] encode(TLObject object) {
        SerializedData data = new SerializedData(object.getObjectSize());
        try { object.serializeToStream(data); return data.toByteArray(); } finally { data.cleanup(); }
    }
    private static TLRPC.Message decode(byte[] bytes, long did) {
        SerializedData data = new SerializedData(bytes);
        try {
            TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(true), true);
            if (message == null || MessageObject.getDialogId(message) != did) throw new IllegalArgumentException("Peer mismatch");
            message.dialog_id = did;
            return message;
        } finally { data.cleanup(); }
    }
    // JG: capture actual delivered updates even if the native UI cannot resolve a peer yet.
    public static void captureUpdates(int account,List<TLRPC.Update> updates,List<TLRPC.User> users,List<TLRPC.Chat> chats) {
        long bot=botId(account);if(bot==0)return;
        ArrayList<TLRPC.Message> received=new ArrayList<>();
        for(TLRPC.Update update:updates) {
            if(update instanceof org.telegram.tgnet.tl.TL_update.TL_updateNewMessage)received.add(((org.telegram.tgnet.tl.TL_update.TL_updateNewMessage)update).message);
            else if(update instanceof org.telegram.tgnet.tl.TL_update.TL_updateNewChannelMessage)received.add(((org.telegram.tgnet.tl.TL_update.TL_updateNewChannelMessage)update).message);
            else if(update instanceof org.telegram.tgnet.tl.TL_update.TL_updateEditMessage)received.add(((org.telegram.tgnet.tl.TL_update.TL_updateEditMessage)update).message);
            else if(update instanceof org.telegram.tgnet.tl.TL_update.TL_updateEditChannelMessage)received.add(((org.telegram.tgnet.tl.TL_update.TL_updateEditChannelMessage)update).message);
        }
        ArrayList<TLRPC.User> userCopy=users==null?null:new ArrayList<>(users);
        ArrayList<TLRPC.Chat> chatCopy=chats==null?null:new ArrayList<>(chats);
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(()->{
            try{peers(account,bot,userCopy,chatCopy);record(account,bot,received,"updates");}catch(Exception e){FileLog.e(e);}
        });
    }
    // Called on native storage owner; detached bytes cross the queue boundary.
    public static void record(int account, List<TLRPC.Message> messages, String source) {
        record(account,botId(account),messages,source);
    }
    // The owner is captured before posting native work; a reused account slot cannot redirect it.
    public static void record(int account,long bot,List<TLRPC.Message> messages,String source) {
        if (bot == 0 || messages == null || messages.isEmpty()) return;
        ArrayList<byte[]> bytes = new ArrayList<>(); ArrayList<Long> peers = new ArrayList<>();
        for (TLRPC.Message m : messages) {
            if (m == null || m.id <= 0 || !JgProtectedContent.canArchive(m) || m instanceof TLRPC.TL_messageEmpty) continue;
            long did = MessageObject.getDialogId(m);
            if (did == 0 || DialogObject.isEncryptedDialog(did)) continue;
            try { bytes.add(encode(m)); peers.add(did); } catch (Exception e) { FileLog.e(e); }
        }
        queue.postRunnable(() -> {
            try (SQLiteDatabase db = open(bot)) {
                db.beginTransaction();
                try { for (int i = 0; i < bytes.size(); i++) store(db, account, bot, decode(bytes.get(i), peers.get(i)), bytes.get(i), source); db.setTransactionSuccessful(); }
                finally { db.endTransaction(); }
            } catch (Exception e) { FileLog.e(e); }
            AndroidUtilities.runOnUIThread(() -> { if(same(account,bot)) NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload); });
        });
    }
    private static TLRPC.Peer peer(TLRPC.Message m) {
        if(m.dialog_id > 0){TLRPC.TL_peerUser p=new TLRPC.TL_peerUser();p.user_id=m.dialog_id;return p;}
        if(m.peer_id!=null&&m.peer_id.channel_id!=0){TLRPC.TL_peerChannel p=new TLRPC.TL_peerChannel();p.channel_id=-m.dialog_id;return p;}
        TLRPC.TL_peerChat p=new TLRPC.TL_peerChat();p.chat_id=-m.dialog_id;return p;
    }
    private static boolean store(SQLiteDatabase db, int account, long bot, TLRPC.Message m, byte[] raw, String source) {
        long did = MessageObject.getDialogId(m);
        if (did == 0 || m.id <= 0 || m.date <= 0 || DialogObject.isEncryptedDialog(did) || DialogObject.isFolderDialogId(did) || !JgProtectedContent.canArchive(m)) return false;
        try(Cursor omitted=db.rawQuery("SELECT mid FROM removed WHERE peer_id=? AND mid=?",new String[]{""+did,""+m.id})) {if(omitted.moveToFirst())return false;}
        ContentValues row = new ContentValues(); row.put("peer_id", did); row.put("mid", m.id); row.put("date", m.date); row.put("raw", raw); row.put("source", source);
        boolean inserted = db.insertWithOnConflict("messages", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1;
        if (!inserted) {
            // JG: only actual newer edits/native state may refresh a live snapshot; imports stay insert-only.
            if ("updates".equals(source) || "native".equals(source) || "available-messages".equals(source)) {
                try(Cursor previous=db.rawQuery("SELECT raw FROM messages WHERE peer_id=? AND mid=?",new String[]{""+did,""+m.id})) {
                    if(previous.moveToFirst()) {
                        TLRPC.Message old=decode(previous.getBlob(0),did);
                        if(m.date==old.date&&(m.edit_date>old.edit_date||"native".equals(source)&&m.edit_date==old.edit_date))
                            db.update("messages",row,"peer_id=? AND mid=?",new String[]{""+did,""+m.id});
                    }
                }
            }
            return false;
        }
        if("updates".equals(source))db.delete("removed_dialogs","peer_id=?",new String[]{""+did});
        String kind = did > 0 ? "user" : m.peer_id != null && m.peer_id.channel_id != 0 ? "channel" : "group";
        long now = System.currentTimeMillis() / 1000;
        db.execSQL("INSERT OR IGNORE INTO dialogs(account_id,bot_id,peer_id,peer_type,display_name,username,last_message_id,last_message_date,first_observed_at,last_activity_at,source) VALUES(?,?,?,?,?,?,?,?,?,?,?)", new Object[]{account,bot,did,kind,""+did,"",m.id,m.date,now,m.date,source});
        db.execSQL("UPDATE dialogs SET account_id=?,last_message_id=?,last_message_date=?,last_activity_at=? WHERE peer_id=? AND (last_message_date<? OR (last_message_date=? AND last_message_id<?))", new Object[]{account,m.id,m.date,m.date,did,m.date,m.date,m.id});
        try(Cursor p=db.rawQuery("SELECT name,username FROM peers WHERE peer_id=?",new String[]{""+did})) {
            if(p.moveToFirst())updateName(db,did,p.getString(0),p.getString(1));
        }
        return inserted;
    }
    private static void updateName(SQLiteDatabase db,long did,String name,String username) {
        String normalized=((name==null?"":name)+" "+(username==null?"":username)).toLowerCase(Locale.ROOT);
        db.execSQL("UPDATE dialogs SET display_name=?,username=?,search_key=? WHERE peer_id=?",new Object[]{name==null?""+did:name,username,normalized,did});
    }
    public static void peers(int account, List<TLRPC.User> users, List<TLRPC.Chat> chats) {
        peers(account,botId(account),users,chats);
    }
    public static void peers(int account,long bot,List<TLRPC.User> users,List<TLRPC.Chat> chats) {
        if (bot == 0) return;
        ArrayList<ContentValues> values = new ArrayList<>();
        if (users != null) for (TLRPC.User u : users) {
            if (u == null || u.min) continue;
            ContentValues v = new ContentValues(); v.put("peer_id",u.id); v.put("kind","user"); v.put("name",UserObject.getUserName(u)); v.put("username",u.username); v.put("raw",encode(u)); values.add(v);
        }
        if (chats != null) for (TLRPC.Chat c : chats) {
            if (c == null || c.min) continue;
            ContentValues v = new ContentValues(); v.put("peer_id",-c.id); v.put("kind",ChatObject.isChannel(c)?"channel":"group"); v.put("name",c.title==null?""+c.id:c.title); v.put("username",c.username); v.put("raw",encode(c)); values.add(v);
        }
        queue.postRunnable(() -> {
            try (SQLiteDatabase db = open(bot)) {
                db.beginTransaction();
                try {
                    for (ContentValues v : values) {
                        db.insertWithOnConflict("peers",null,v,SQLiteDatabase.CONFLICT_REPLACE);
                        updateName(db,v.getAsLong("peer_id"),v.getAsString("name"),v.getAsString("username"));
                    }
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
            } catch (Exception e) { FileLog.e(e); }
            AndroidUtilities.runOnUIThread(() -> { if(same(account,bot)) NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload); });
        });
    }
    // UI owner. Calls are coalesced; normal accounts never enter this path.
    public static void ensure(int account, Runnable done) {
        long bot = botId(account); if (bot == 0 || ready[account] == bot) { done.run(); return; }
        ArrayList<Runnable> callbacks = waiting.get(account);
        if (callbacks != null && waitingBot[account] == bot) { callbacks.add(done); return; }
        waitingBot[account] = bot;
        callbacks = new ArrayList<>(); callbacks.add(done); waiting.put(account,callbacks);
        bootstrap(account, bot, Long.MIN_VALUE, Integer.MIN_VALUE);
    }
    public static void reset(int account) { AndroidUtilities.runOnUIThread(() -> ready[account] = 0); }
    private static void finish(int account, long bot, boolean success) {
        AndroidUtilities.runOnUIThread(() -> {
            if (same(account,bot) && success) ready[account] = bot;
            if (waitingBot[account] != bot) return;
            ArrayList<Runnable> callbacks = waiting.remove(account);
            if (callbacks != null && same(account,bot)) for (Runnable r : callbacks) r.run();
        });
    }
    private static void bootstrap(int account, long bot, long peer, int mid) {
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            if (!same(account,bot)) { finish(account,bot,false); return; }
            try {
                ArrayList<TLRPC.Message> page = new ArrayList<>();
                org.telegram.SQLite.SQLiteCursor c = storage.getDatabase().queryFinalized("SELECT uid,mid,data FROM messages_v2 WHERE uid >= ? AND (uid > ? OR (uid = ? AND mid > ?)) ORDER BY uid,mid LIMIT 200",peer,peer,peer,mid);
                long lastPeer=peer; int lastMid=mid;
                try { while(c.next()) {
                    lastPeer=c.longValue(0); lastMid=c.intValue(1); NativeByteBuffer data=c.byteBufferValue(2);
                    if(data!=null)try { TLRPC.Message m=TLRPC.Message.TLdeserialize(data,data.readInt32(false),false); if(m!=null){m.dialog_id=lastPeer;page.add(m);} } finally {data.reuse();}
                }} finally {c.dispose();}
                ArrayList<Long> ids = new ArrayList<>(); HashSet<Long> chatIds = new HashSet<>();
                for(TLRPC.Message m:page) { if(m.dialog_id>0)ids.add(m.dialog_id);else chatIds.add(-m.dialog_id); if(m.from_id!=null&&m.from_id.user_id>0)ids.add(m.from_id.user_id); }
                ArrayList<TLRPC.User> users=new ArrayList<>(); ArrayList<TLRPC.Chat> chats=new ArrayList<>();
                if(!ids.isEmpty())storage.getUsersInternal(ids,users);
                if(!chatIds.isEmpty())storage.getChatsInternal(android.text.TextUtils.join(",",chatIds),chats);
                peers(account,users,chats); record(account,page,"native");
                if(lastPeer!=peer || lastMid!=mid) bootstrap(account,bot,lastPeer,lastMid);
                else bootstrapDialogs(account,bot,Long.MIN_VALUE);
            } catch(Exception e) {FileLog.e(e);finish(account,bot,false);}
        });
    }
    private static void bootstrapDialogs(int account,long bot,long after) {
        MessagesStorage storage=MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(()->{
            if(!same(account,bot)){finish(account,bot,false);return;}
            try {
                ArrayList<long[]> rows=new ArrayList<>();long last=after;
                org.telegram.SQLite.SQLiteCursor c=storage.getDatabase().queryFinalized("SELECT did,last_mid,date FROM dialogs WHERE did>? ORDER BY did LIMIT 200",after);
                try{while(c.next()){last=c.longValue(0);if(last!=0&&!DialogObject.isEncryptedDialog(last)&&!DialogObject.isFolderDialogId(last))rows.add(new long[]{last,c.intValue(1),c.intValue(2)});}}finally{c.dispose();}
                ArrayList<Long> ids=new ArrayList<>();ArrayList<Long> chatIds=new ArrayList<>();
                for(long[] row:rows){if(row[0]>0)ids.add(row[0]);else chatIds.add(-row[0]);}
                ArrayList<TLRPC.User> users=new ArrayList<>();ArrayList<TLRPC.Chat> chats=new ArrayList<>();
                if(!ids.isEmpty())storage.getUsersInternal(ids,users);
                if(!chatIds.isEmpty())storage.getChatsInternal(android.text.TextUtils.join(",",chatIds),chats);
                HashSet<Long> channels=new HashSet<>();for(TLRPC.Chat chat:chats)if(ChatObject.isChannel(chat))channels.add(-chat.id);
                peers(account,users,chats);long next=last;
                queue.postRunnable(()->{
                    try(SQLiteDatabase db=open(bot)) {
                        db.beginTransaction();
                        try {for(long[] row:rows) {
                            long did=row[0];String kind=did>0?"user":channels.contains(did)?"channel":"group";
                            db.execSQL("INSERT OR IGNORE INTO dialogs(account_id,bot_id,peer_id,peer_type,display_name,username,last_message_id,last_message_date,first_observed_at,last_activity_at,source) VALUES(?,?,?,?,?,?,?,?,?,?,?)",new Object[]{account,bot,did,kind,""+did,"",row[1],row[2],System.currentTimeMillis()/1000,row[2],"native-dialog"});
                            try(Cursor peer=db.rawQuery("SELECT name,username FROM peers WHERE peer_id=?",new String[]{""+did})){if(peer.moveToFirst())updateName(db,did,peer.getString(0),peer.getString(1));}
                        }db.setTransactionSuccessful();}finally{db.endTransaction();}
                    }catch(Exception e){FileLog.e(e);finish(account,bot,false);return;}
                    if(next==after)restorePeers(account,bot);else bootstrapDialogs(account,bot,next);
                });
            }catch(Exception e){FileLog.e(e);finish(account,bot,false);}
        });
    }
    private static void restorePeers(int account,long bot) {
        if(!same(account,bot)){finish(account,bot,false);return;}
        // Peer records are paged independently to bound temporary TL allocations.
        try(SQLiteDatabase db=open(bot)){db.execSQL("UPDATE dialogs SET account_id=?",new Object[]{account});}
        catch(Exception e){FileLog.e(e);finish(account,bot,false);return;}
        restorePeerPage(account,bot,Long.MIN_VALUE);
    }
    private static void restorePeerPage(int account,long bot,long after) {
        try(SQLiteDatabase db=open(bot);Cursor c=db.rawQuery("SELECT peer_id,kind,raw FROM peers WHERE peer_id>? ORDER BY peer_id LIMIT 200",new String[]{""+after})) {
            ArrayList<TLRPC.User> users=new ArrayList<>();ArrayList<TLRPC.Chat> chats=new ArrayList<>();long last=after;
            while(c.moveToNext()) {last=c.getLong(0);SerializedData d=new SerializedData(c.getBlob(2));try {int constructor=d.readInt32(true);if("user".equals(c.getString(1)))users.add(TLRPC.User.TLdeserialize(d,constructor,true));else chats.add(TLRPC.Chat.TLdeserialize(d,constructor,true));}finally{d.cleanup();}}
            if(!same(account,bot)){finish(account,bot,false);return;}
            MessagesStorage.getInstance(account).putUsersAndChats(users,chats,true,true);
            AndroidUtilities.runOnUIThread(()->{if(same(account,bot)){MessagesController.getInstance(account).putUsers(users,true);MessagesController.getInstance(account).putChats(chats,true);}});
            final long next=last;
            if(last!=after)queue.postRunnable(()->restorePeerPage(account,bot,next));else restorePage(account,bot,Long.MIN_VALUE,Integer.MIN_VALUE);
        }catch(Exception e){FileLog.e(e);finish(account,bot,false);}
    }
    private static void restorePage(int account,long bot,long peer,int mid) {
        try(SQLiteDatabase db=open(bot);Cursor c=db.rawQuery("SELECT peer_id,mid,raw FROM messages WHERE peer_id>=? AND (peer_id>? OR (peer_id=? AND mid>?)) AND NOT EXISTS (SELECT 1 FROM removed r WHERE r.peer_id=messages.peer_id AND r.mid=messages.mid) AND NOT EXISTS (SELECT 1 FROM removed_dialogs r WHERE r.peer_id=messages.peer_id) ORDER BY peer_id,mid LIMIT 200",new String[]{""+peer,""+peer,""+peer,""+mid})) {
            ArrayList<TLRPC.Message> page=new ArrayList<>();long lastPeer=peer;int lastMid=mid;
            while(c.moveToNext()){lastPeer=c.getLong(0);lastMid=c.getInt(1);TLRPC.Message m=decode(c.getBlob(2),lastPeer);if(JgProtectedContent.canArchive(m))page.add(m);}
            long nextPeer=lastPeer;int nextMid=lastMid;
            MessagesStorage storage=MessagesStorage.getInstance(account);
            storage.getStorageQueue().postRunnable(()->{
                if(!same(account,bot)){finish(account,bot,false);return;}
                try {
                    ArrayList<TLRPC.Message> missing=new ArrayList<>();
                    TLRPC.TL_messages_dialogs dialogs=new TLRPC.TL_messages_dialogs();HashMap<Long,TLRPC.Message> latest=new HashMap<>();
                    for(TLRPC.Message m:page){
                        org.telegram.SQLite.SQLiteCursor exists=storage.getDatabase().queryFinalized("SELECT data FROM messages_v2 WHERE uid=? AND mid=?",m.dialog_id,m.id);
                        TLRPC.Message actual=m;
                        try{if(!exists.next()){m.unread=false;m.media_unread=false;missing.add(m);}else{
                            NativeByteBuffer data=exists.byteBufferValue(0);
                            if(data!=null)try{TLRPC.Message stored=TLRPC.Message.TLdeserialize(data,data.readInt32(false),false);if(stored!=null){stored.dialog_id=m.dialog_id;actual=stored;}}finally{data.reuse();}
                        }}finally{exists.dispose();}
                        TLRPC.Message old=latest.get(m.dialog_id);if(old==null||actual.date>old.date||actual.date==old.date&&actual.id>old.id)latest.put(m.dialog_id,actual);
                    }
                    if(!missing.isEmpty())storage.putMessages(missing,true,false,false,0,false,0,0);
                    for(TLRPC.Message m:latest.values()){TLRPC.TL_dialog d=new TLRPC.TL_dialog();d.id=m.dialog_id;d.peer=peer(m);d.top_message=m.id;d.last_message_date=m.date;d.flags=m.peer_id!=null&&m.peer_id.channel_id!=0?1:0;dialogs.dialogs.add(d);dialogs.messages.add(m);}
                    storage.putDialogs(dialogs,1);
                    storage.getStorageQueue().postRunnable(()->queue.postRunnable(()->{
                        if(nextPeer==peer&&nextMid==mid)restoreIndex(account,bot,Long.MIN_VALUE);else restorePage(account,bot,nextPeer,nextMid);
                    }));
                }catch(Exception e){FileLog.e(e);finish(account,bot,false);}
            });
        }catch(Exception e){FileLog.e(e);finish(account,bot,false);}
    }
    private static void restoreIndex(int account,long bot,long after) {
        try(SQLiteDatabase db=open(bot);Cursor c=db.rawQuery("SELECT peer_id,peer_type,last_message_date FROM dialogs WHERE peer_id>? AND NOT EXISTS (SELECT 1 FROM removed_dialogs r WHERE r.peer_id=dialogs.peer_id) ORDER BY peer_id LIMIT 200",new String[]{""+after})) {
            TLRPC.TL_messages_dialogs batch=new TLRPC.TL_messages_dialogs();long last=after;
            while(c.moveToNext()) {
                long did=last=c.getLong(0);TLRPC.TL_dialog d=new TLRPC.TL_dialog();d.id=did;d.last_message_date=c.getInt(2);
                if(did>0){TLRPC.TL_peerUser p=new TLRPC.TL_peerUser();p.user_id=did;d.peer=p;}
                else if("channel".equals(c.getString(1))){TLRPC.TL_peerChannel p=new TLRPC.TL_peerChannel();p.channel_id=-did;d.peer=p;d.flags=1;}
                else{TLRPC.TL_peerChat p=new TLRPC.TL_peerChat();p.chat_id=-did;d.peer=p;}
                batch.dialogs.add(d); // No fabricated message for metadata-only observations.
            }
            if(!same(account,bot)){finish(account,bot,false);return;}
            MessagesStorage storage=MessagesStorage.getInstance(account);storage.putDialogs(batch,1);long next=last;
            storage.getStorageQueue().postRunnable(()->queue.postRunnable(()->{if(next==after)finish(account,bot,true);else restoreIndex(account,bot,next);}));
        }catch(Exception e){FileLog.e(e);finish(account,bot,false);}
    }
    public static void openDialog(int account,long did,Runnable done) {
        long bot=botId(account);if(bot==0)return;
        queue.postRunnable(()->{
            int latest=0;
            try(SQLiteDatabase db=open(bot);Cursor c=db.rawQuery("SELECT mid FROM messages WHERE peer_id=? AND NOT EXISTS (SELECT 1 FROM removed r WHERE r.peer_id=messages.peer_id AND r.mid=messages.mid) ORDER BY date DESC,mid DESC LIMIT 1",new String[]{""+did})){if(c.moveToFirst())latest=c.getInt(0);}
            catch(Exception e){FileLog.e(e);return;}
            int mid=latest;MessagesStorage storage=MessagesStorage.getInstance(account);
            storage.getStorageQueue().postRunnable(()->{
                if(!same(account,bot))return;
                boolean exists=false;
                try{
                    org.telegram.SQLite.SQLiteCursor c=mid==0?storage.getDatabase().queryFinalized("SELECT did FROM dialogs WHERE did=?",did):storage.getDatabase().queryFinalized("SELECT mid FROM messages_v2 WHERE uid=? AND mid=?",did,mid);
                    try{exists=c.next();}finally{c.dispose();}
                }catch(Exception e){FileLog.e(e);}
                boolean cached=exists;
                AndroidUtilities.runOnUIThread(()->{if(same(account,bot)){if(cached)done.run();else{ready[account]=0;ensure(account,done);}}});
            });
        });
    }
    public static class Entry {public long peer;public String name,username,kind,preview;public int date;public TLObject object;}
    public static void list(int account,String query,int filter,int offset,Consumer<ArrayList<Entry>> callback) {
        long bot=botId(account);if(bot==0)return;
        queue.postRunnable(()->{
            ArrayList<Entry> result=new ArrayList<>();
            try(SQLiteDatabase db=open(bot);Cursor c=db.rawQuery("SELECT d.peer_id,d.display_name,d.username,d.peer_type,d.last_message_date,p.raw,m.raw FROM dialogs d LEFT JOIN peers p ON p.peer_id=d.peer_id LEFT JOIN messages m ON m.peer_id=d.peer_id AND m.mid=d.last_message_id AND NOT EXISTS (SELECT 1 FROM removed r WHERE r.peer_id=m.peer_id AND r.mid=m.mid) WHERE NOT EXISTS (SELECT 1 FROM removed_dialogs r WHERE r.peer_id=d.peer_id) AND (?=0 OR (?=1 AND d.peer_id>0) OR (?=2 AND d.peer_id<0)) AND (instr(d.search_key,?)>0 OR instr(CAST(d.peer_id AS TEXT),?)>0) ORDER BY d.last_activity_at DESC,d.peer_id LIMIT 100 OFFSET ?",new String[]{""+filter,""+filter,""+filter,query.toLowerCase(Locale.ROOT),query,""+offset})) {
                while(c.moveToNext()){Entry e=new Entry();e.peer=c.getLong(0);e.name=c.getString(1);e.username=c.getString(2);e.kind=c.getString(3);e.date=c.getInt(4);if(!c.isNull(5)){SerializedData d=new SerializedData(c.getBlob(5));try{int type=d.readInt32(true);e.object=e.peer>0?TLRPC.User.TLdeserialize(d,type,true):TLRPC.Chat.TLdeserialize(d,type,true);}finally{d.cleanup();}}e.preview="";if(!c.isNull(6)){TLRPC.Message m=decode(c.getBlob(6),e.peer);e.preview=m.message==null?"":m.message;if(e.preview.isEmpty()&&m.media!=null)e.preview="[media]";}result.add(e);}
            }catch(Exception e){FileLog.e(e);}
            AndroidUtilities.runOnUIThread(()->{if(same(account,bot))callback.accept(result);});
        });
    }
    // JG: native deletion remains authoritative. Spy owns deleted-message presentation;
    // reconnect/relogin must not turn a deleted message into an ordinary incoming one.
    public static void removed(int account,long did,List<Integer> ids,int cutoff,boolean hideDialog) {
        long bot=botId(account);if(bot==0||did==0)return;
        ArrayList<Integer> copy=ids==null?null:new ArrayList<>(ids);
        queue.postRunnable(()->{
            try(SQLiteDatabase db=open(bot)) {
                db.beginTransaction();
                try {
                    if(copy!=null)for(int mid:copy)db.execSQL("INSERT OR IGNORE INTO removed VALUES(?,?)",new Object[]{did,mid});
                    else db.execSQL("INSERT OR IGNORE INTO removed SELECT peer_id,mid FROM messages WHERE peer_id=? AND mid<=?",new Object[]{did,cutoff});
                    if(hideDialog)db.execSQL("INSERT OR IGNORE INTO removed_dialogs VALUES(?)",new Object[]{did});
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
            }catch(Exception e){FileLog.e(e);}
            AndroidUtilities.runOnUIThread(()->{if(same(account,bot))NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);});
        });
    }
    // Versioned TL JSON or this module's SQLite backup. Import is local and insert-only.
    public static void importFile(int account,Uri uri,Consumer<String> callback) {
        long bot=botId(account);if(bot==0)return;
        queue.postRunnable(()->{
            File temp=null;String result;
            try {
                temp=File.createTempFile("bot-import-",".data",ApplicationLoader.applicationContext.getCacheDir());
                try(InputStream in=ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(temp)) {
                    if(in==null)throw new IOException("Cannot open archive");byte[] buffer=new byte[32768];long total=0;int n;while((n=in.read(buffer))!=-1){total+=n;if(total>64L*1024*1024)throw new IOException("Archive exceeds 64 MiB");out.write(buffer,0,n);}
                }
                int inserted=0,skipped=0;byte[] header=new byte[16];try(InputStream in=new FileInputStream(temp)){in.read(header);}
                try(SQLiteDatabase db=open(bot)) {
                    db.beginTransaction();
                    try {
                        if(new String(header,java.nio.charset.StandardCharsets.US_ASCII).startsWith("SQLite format 3")) {
                            try(SQLiteDatabase input=SQLiteDatabase.openDatabase(temp.getPath(),null,SQLiteDatabase.OPEN_READONLY)) {
                                try(Cursor id=input.rawQuery("SELECT bot_id FROM identity",null)){if(!id.moveToFirst()||id.getLong(0)!=bot||id.moveToNext())throw new IOException("Wrong bot identity");}
                                try(Cursor rows=input.rawQuery("SELECT peer_id,mid,raw FROM messages ORDER BY peer_id,mid",null)){while(rows.moveToNext()){TLRPC.Message m=decode(rows.getBlob(2),rows.getLong(0));if(m.id!=rows.getInt(1))throw new IOException("Message ID mismatch");if(store(db,account,bot,m,rows.getBlob(2),"sqlite"))inserted++;else skipped++;}}
                                try(Cursor rows=input.rawQuery("SELECT peer_id,kind,raw FROM peers",null)){while(rows.moveToNext())importPeer(db,rows.getLong(0),rows.getString(1),rows.getBlob(2));}
                            }
                        } else {
                            if(temp.length()>16L*1024*1024)throw new IOException("JSON exceeds 16 MiB");
                            ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(InputStream in=new FileInputStream(temp)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)bytes.write(b,0,n);}
                            JSONObject json=new JSONObject(bytes.toString("UTF-8"));
                            if(json.getLong("bot_id")!=bot)throw new IOException("Wrong bot identity");
                            String format=json.getString("format");
                            if("jerkgram-bot-history-v1".equals(format)) {
                                JSONArray peers=json.optJSONArray("peers");
                                if(peers!=null)for(int i=0;i<peers.length();i++){JSONObject peer=peers.getJSONObject(i);importPeer(db,peer.getLong("peer_id"),peer.getString("kind"),Base64.decode(peer.getString("tl"),Base64.DEFAULT));}
                                JSONArray messages=json.getJSONArray("messages");
                                for(int i=0;i<messages.length();i++){JSONObject row=messages.getJSONObject(i);byte[] raw=Base64.decode(row.getString("tl"),Base64.DEFAULT);TLRPC.Message m=decode(raw,row.getLong("peer_id"));if(store(db,account,bot,m,raw,"json"))inserted++;else skipped++;}
                            } else if("bot-api-log-v1".equals(format)) {
                                JSONArray updates=json.getJSONArray("updates");
                                for(int i=0;i<updates.length();i++) {
                                    JSONObject update=updates.getJSONObject(i), message=null;
                                    for(String key:new String[]{"message","channel_post","edited_message","edited_channel_post"})if(update.has(key)){message=update.getJSONObject(key);break;}
                                    if(message==null){skipped++;continue;}
                                    TLRPC.Message m=botApiMessage(db,account,bot,message);
                                    if(m!=null&&store(db,account,bot,m,encode(m),"bot-api-log"))inserted++;else skipped++;
                                }
                            } else throw new IOException("Unsupported format");
                        }
                        try(Cursor peers=db.rawQuery("SELECT peer_id,name,username FROM peers",null)){while(peers.moveToNext())updateName(db,peers.getLong(0),peers.getString(1),peers.getString(2));}
                        if(!same(account,bot))throw new IOException("Account changed");
                        db.setTransactionSuccessful();
                    }finally{db.endTransaction();}
                }
                result=LocaleController.formatString(R.string.JgBotImportResult,inserted,skipped);
            }catch(Exception e){FileLog.e("JG bot import failed");result=LocaleController.getString(R.string.JgBotImportFailed);}
            finally{if(temp!=null)temp.delete();}
            String message=result;
            AndroidUtilities.runOnUIThread(()->{if(same(account,bot)){ready[account]=0;ensure(account,()->callback.accept(message));}});
        });
    }
    private static void importPeer(SQLiteDatabase db,long did,String kind,byte[] raw) throws Exception {
        SerializedData data=new SerializedData(raw);ContentValues v=new ContentValues();
        try {
            int constructor=data.readInt32(true);String name,username;
            if("user".equals(kind)) {
                TLRPC.User u=TLRPC.User.TLdeserialize(data,constructor,true);
                if(u==null||u.id!=did||did<=0)throw new IOException("User identity mismatch");
                name=UserObject.getUserName(u);username=u.username;
            }else if("group".equals(kind)||"channel".equals(kind)) {
                TLRPC.Chat c=TLRPC.Chat.TLdeserialize(data,constructor,true);
                if(c==null||c.id!=-did||did>=0||ChatObject.isChannel(c)!= "channel".equals(kind))throw new IOException("Chat identity mismatch");
                name=c.title;username=c.username;
            }else throw new IOException("Unsupported peer type");
            v.put("peer_id",did);v.put("kind",kind);v.put("name",name==null?""+did:name);v.put("username",username);v.put("raw",raw);
            db.insertWithOnConflict("peers",null,v,SQLiteDatabase.CONFLICT_IGNORE);
        }finally{data.cleanup();}
    }
    // JG: Bot API file_id is not an MTProto document. Import only representable text,
    // never invent access hashes, media payloads, delivery states or missing messages.
    private static TLRPC.Message botApiMessage(SQLiteDatabase db,int account,long bot,JSONObject input) throws Exception {
        JSONObject chat=input.getJSONObject("chat");
        long apiId=chat.getLong("id");String type=chat.getString("type");
        long did=apiId;
        if("supergroup".equals(type)||"channel".equals(type)) {
            if(apiId>=-1000000000000L)throw new IOException("Invalid channel ID");
            did=apiId+1000000000000L;
        } else if(!"private".equals(type)&&!"group".equals(type))throw new IOException("Unknown peer type");
        JSONObject from=input.optJSONObject("from");
        if(from!=null)storeBotApiUser(db,from);
        if("private".equals(type))storeBotApiUser(db,chat);
        else {
            ContentValues v=new ContentValues();v.put("peer_id",did);v.put("kind","group".equals(type)?"group":"channel");v.put("name",chat.optString("title",""+did));v.put("username",chat.optString("username",""));
            TLRPC.Chat c;
            if("group".equals(type)){TLRPC.TL_chat group=new TLRPC.TL_chat();group.id=-did;group.title=chat.optString("title", ""+did);group.photo=new TLRPC.TL_chatPhotoEmpty();c=group;}
            else{TLRPC.TL_channel channel=new TLRPC.TL_channel();channel.id=-did;channel.title=chat.optString("title",""+did);channel.megagroup="supergroup".equals(type);channel.broadcast=!channel.megagroup;channel.photo=new TLRPC.TL_chatPhotoEmpty();c=channel;}
            v.put("raw",encode(c));db.insertWithOnConflict("peers",null,v,SQLiteDatabase.CONFLICT_IGNORE);
        }
        if(!input.has("text")) {
            // The peer is known even when the Bot API media cannot be represented in MTProto.
            int mid=input.getInt("message_id"),date=input.getInt("date");
            if(mid<=0||date<=0)throw new IOException("Invalid message identity/date");
            db.execSQL("INSERT OR IGNORE INTO dialogs(account_id,bot_id,peer_id,peer_type,display_name,username,last_message_id,last_message_date,first_observed_at,last_activity_at,source) VALUES(?,?,?,?,?,?,?,?,?,?,?)",new Object[]{account,bot,did,did>0?"user":"group".equals(type)?"group":"channel",""+did,"",mid,date,System.currentTimeMillis()/1000,date,"bot-api-metadata"});
            return null;
        }
        TLRPC.TL_message m=new TLRPC.TL_message();m.id=input.getInt("message_id");m.date=input.getInt("date");m.message=input.getString("text");m.dialog_id=did;
        long sender=from==null?0:from.getLong("id");m.out=sender==bot;
        if(sender!=0){TLRPC.TL_peerUser user=new TLRPC.TL_peerUser();user.user_id=sender;m.from_id=user;m.flags|=256;}
        else if(input.has("sender_chat")){JSONObject sc=input.getJSONObject("sender_chat");long id=sc.getLong("id");if(id < -1000000000000L){TLRPC.TL_peerChannel p=new TLRPC.TL_peerChannel();p.channel_id=-id-1000000000000L;m.from_id=p;m.flags|=256;}}
        if(did>0){TLRPC.TL_peerUser peer=new TLRPC.TL_peerUser();peer.user_id=m.out?did:bot;m.peer_id=peer;}
        else if("group".equals(type)){TLRPC.TL_peerChat peer=new TLRPC.TL_peerChat();peer.chat_id=-did;m.peer_id=peer;}
        else{TLRPC.TL_peerChannel peer=new TLRPC.TL_peerChannel();peer.channel_id=-did;m.peer_id=peer;}
        if(input.has("reply_to_message")){TLRPC.TL_messageReplyHeader reply=new TLRPC.TL_messageReplyHeader();reply.flags=16;reply.reply_to_msg_id=input.getJSONObject("reply_to_message").getInt("message_id");m.reply_to=reply;m.flags|=8;}
        if(m.id<=0||m.date<=0)throw new IOException("Invalid message identity/date");
        return m;
    }
    private static void storeBotApiUser(SQLiteDatabase db,JSONObject json) throws Exception {
        long id=json.getLong("id");if(id<=0)throw new IOException("Invalid user ID");
        TLRPC.TL_user u=new TLRPC.TL_user();u.id=id;u.first_name=json.optString("first_name", ""+id);u.last_name=json.optString("last_name", "");u.username=json.optString("username", "");u.flags=2|4|8;u.bot=json.optBoolean("is_bot",false);
        ContentValues v=new ContentValues();v.put("peer_id",id);v.put("kind","user");v.put("name",UserObject.getUserName(u));v.put("username",u.username);v.put("raw",encode(u));db.insertWithOnConflict("peers",null,v,SQLiteDatabase.CONFLICT_IGNORE);
    }
    private JgBotHistory() {}
}
