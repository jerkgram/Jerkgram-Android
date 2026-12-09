package org.telegram.messenger;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import java.io.File;
import java.util.ArrayList;

// JG: persistent, account/user-owned originals. All disk work stays on QUEUE.
public final class JgStoryArchive {
    public static final String AUTO="JgStoryArchiveAuto", ACCESS="JgStoryArchiveAccess";
    private static final DispatchQueue QUEUE=new DispatchQueue("jg-stories");
    private static final boolean[] busy=new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    public static final class Entry {
        public long peer; public int id,state; public String path,caption; public long bytes;
        public TL_stories.StoryItem story;
    }
    private static File root(int a,long user) {
        return new File(ApplicationLoader.applicationContext.getFilesDir(),"jg_stories/a"+a+"/u"+user);
    }
    private static SQLiteDatabase open(int a,long user) {
        File dir=root(a,user);dir.mkdirs();
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(dir,"archive.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS stories(peer INTEGER,id INTEGER,data BLOB,state INTEGER DEFAULT 0,path TEXT DEFAULT '',attempts INTEGER DEFAULT 0,export INTEGER DEFAULT 0,PRIMARY KEY(peer,id))");
        return db;
    }
    public static void capture(int a,long peer,TL_stories.StoryItem story) { capture(a,peer,story,false); }
    public static void capture(int a,long peer,TL_stories.StoryItem story,boolean export) {
        if(story==null||story.media==null||story.id<=0||(!export&&!JgSettingsStore.account(a).getBoolean(AUTO,false)))return;
        long user=UserConfig.getInstance(a).getClientUserId();if(user==0)return;
        SerializedData data=new SerializedData();story.serializeToStream(data);byte[] raw=data.toByteArray();data.cleanup();
        QUEUE.postRunnable(()->{
            try(SQLiteDatabase db=open(a,user)) {
                ContentValues v=new ContentValues();v.put("peer",peer);v.put("id",story.id);v.put("data",raw);v.put("export",export?1:0);
                db.insertWithOnConflict("stories",null,v,SQLiteDatabase.CONFLICT_IGNORE);
                // JG: refresh serialized references even for an existing pending/failed story.
                ContentValues metadata=new ContentValues();metadata.put("data",raw);
                db.update("stories",metadata,"peer=? AND id=?",new String[]{""+peer,""+story.id});
                if(export)db.execSQL("UPDATE stories SET export=1,attempts=0,state=CASE WHEN state=1 THEN 1 ELSE 0 END WHERE peer=? AND id=?",new Object[]{peer,story.id});
            }catch(Exception e){FileLog.e(e);}
            // JG: ready local exports must not wait for another story's network download.
            if(export) {
                try(SQLiteDatabase db=open(a,user);Cursor c=db.rawQuery("SELECT peer,id,data,state,path FROM stories WHERE peer=? AND id=? AND state=1",new String[]{""+peer,""+story.id})) {
                    if(c.moveToFirst()) {
                        Entry entry=read(c);
                        if(new File(entry.path).isFile()) {
                            db.execSQL("UPDATE stories SET export=0 WHERE peer=? AND id=?",new Object[]{peer,story.id});
                            exportFile(a,user,entry,new File(entry.path));
                            return;
                        }
                    }
                }catch(Exception error){FileLog.e(error);}
            }
            pump(a,user);
        });
    }
    public static void resume(int a) {
        long user=UserConfig.getInstance(a).getClientUserId();if(user==0)return;
        QUEUE.postRunnable(()->pump(a,user));
    }
    private static Entry read(Cursor c) {
        Entry e=new Entry();e.peer=c.getLong(0);e.id=c.getInt(1);e.state=c.getInt(3);e.path=c.getString(4);
        SerializedData d=new SerializedData(c.getBlob(2));
        try{e.story=TL_stories.StoryItem.TLdeserialize(d,d.readInt32(true),true);}finally{d.cleanup();}
        e.story.dialogId=e.peer;e.caption=e.story.caption==null?"":e.story.caption;
        e.bytes=new File(e.path).length();return e;
    }
    private static void pump(int a,long user) {
        if(busy[a]||user!=UserConfig.getInstance(a).getClientUserId())return;
        Entry e=null;boolean export=false;
        try(SQLiteDatabase db=open(a,user);Cursor c=db.rawQuery("SELECT peer,id,data,state,path,export FROM stories WHERE ((state IN(0,2) AND attempts<3) OR (state=1 AND export=1)) AND (export=1 OR ?=1) ORDER BY export DESC,rowid LIMIT 1",new String[]{JgSettingsStore.account(a).getBoolean(AUTO,false)?"1":"0"})) {
            if(c.moveToFirst()){e=read(c);export=c.getInt(5)!=0;
                db.execSQL("UPDATE stories SET attempts=attempts+1 WHERE peer=? AND id=?",new Object[]{e.peer,e.id});}
        }catch(Exception error){FileLog.e(error);}
        if(e==null)return;
        busy[a]=true;Entry entry=e;boolean save=export;
        if(entry.state==1&&new File(entry.path).isFile()){complete(a,user,entry,new File(entry.path),save);return;}
        AndroidUtilities.runOnUIThread(()->{
            TLRPC.TL_message m=new TLRPC.TL_message();m.id=entry.id;m.date=entry.story.date;m.dialog_id=entry.peer;
            m.peer_id=MessagesController.getInstance(a).getPeer(entry.peer);m.media=entry.story.media;m.message=entry.caption;
            MessageObject object=new MessageObject(a,m,false,false);
            JgProtectedResources.acquireStory(object,entry.story,(file,error)->QUEUE.postRunnable(()->{
                File target=null;
                try {
                    if(file!=null&&user==UserConfig.getInstance(a).getClientUserId()) {
                        target=new File(root(a,user),entry.peer+"_"+entry.id+(entry.story.media.document==null?".jpg":".mp4"));
                        JgProtectedFiles.copy(file,target,file.length());
                    }
                }catch(Exception ex){FileLog.e(ex);target=null;}
                finally{if(file!=null)file.delete();}
                complete(a,user,entry,target,save);
            }));
        });
    }
    private static void complete(int a,long user,Entry e,File file,boolean export) {
        boolean canceled=false;
        try(SQLiteDatabase db=open(a,user)) {
            try(Cursor c=db.rawQuery("SELECT state FROM stories WHERE peer=? AND id=?",new String[]{""+e.peer,""+e.id})) {canceled=!c.moveToFirst()||c.getInt(0)==3;}
            if(!canceled){ContentValues v=new ContentValues();v.put("state",file==null?2:1);v.put("path",file==null?"":file.getPath());v.put("export",file==null&&export?1:0);db.update("stories",v,"peer=? AND id=?",new String[]{""+e.peer,""+e.id});}
        }catch(Exception ex){FileLog.e(ex);}
        if(canceled&&file!=null)file.delete();
        if(export&&!canceled&&user==UserConfig.getInstance(a).getClientUserId()) {
            exportFile(a,user,e,file);
        }
        busy[a]=false;
        if(file==null) QUEUE.postRunnable(()->pump(a,user),30_000); else pump(a,user);
    }
    // JG: caller is QUEUE; MediaController.saveFile intentionally rejects private originals.
    private static void exportFile(int a,long user,Entry e,File file) {
        if(user!=UserConfig.getInstance(a).getClientUserId())return;
        boolean success=false;
        try {
            if(file!=null)success=JgStoryExport.save(ApplicationLoader.applicationContext.getContentResolver(),root(a,user),file,e.story.media.document!=null)!=null;
        }catch(Exception error){FileLog.e(error);}
        final boolean saved=success;
        JgLog.force("JG story gallery a"+a+" result="+(saved?"OK":"FAILED"));
        AndroidUtilities.runOnUIThread(()->{
            if(user!=UserConfig.getInstance(a).getClientUserId())return;
            android.widget.Toast.makeText(ApplicationLoader.applicationContext,LocaleController.getString(saved?(e.story.media.document==null?R.string.PhotoSavedHint:R.string.VideoSavedHint):R.string.JgProtectedUnavailable),android.widget.Toast.LENGTH_LONG).show();
        });
    }
    // JG: validate the local original off the UI thread; grant only its read URI.
    public static void openLocal(int a,Entry e,android.app.Activity activity) {
        if(activity==null)return;
        long user=UserConfig.getInstance(a).getClientUserId();
        QUEUE.postRunnable(()->{
            android.net.Uri uri=null;
            try {
                if(e.state!=1||user!=UserConfig.getInstance(a).getClientUserId())return;
                File file=JgStoryExport.validate(root(a,user),new File(e.path),e.story.media.document!=null);
                uri=androidx.core.content.FileProvider.getUriForFile(ApplicationLoader.applicationContext,ApplicationLoader.getApplicationId()+".provider",file);
            }catch(Exception error){FileLog.e(error);}
            final android.net.Uri result=uri;
            AndroidUtilities.runOnUIThread(()->{
                if(activity.isFinishing()||user!=UserConfig.getInstance(a).getClientUserId())return;
                try {
                    if(result==null)throw new IllegalStateException("Local story unavailable");
                    activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(result,e.story.media.document==null?"image/jpeg":"video/mp4")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION));
                }catch(Exception error){
                    FileLog.e(error);
                    android.widget.Toast.makeText(activity,LocaleController.getString(R.string.JgProtectedUnavailable),android.widget.Toast.LENGTH_LONG).show();
                }
            });
        });
    }
    public static void list(int a,int offset,java.util.function.Consumer<ArrayList<Entry>> callback) {
        long user=UserConfig.getInstance(a).getClientUserId();
        QUEUE.postRunnable(()->{
            ArrayList<Entry> rows=new ArrayList<>();
            try(SQLiteDatabase db=open(a,user);Cursor c=db.rawQuery("SELECT peer,id,data,state,path FROM stories ORDER BY rowid DESC LIMIT 50 OFFSET ?",new String[]{""+offset})){
                while(c.moveToNext())try{rows.add(read(c));}catch(Exception e){FileLog.e(e);}
            }catch(Exception e){FileLog.e(e);}
            AndroidUtilities.runOnUIThread(()->{if(user==UserConfig.getInstance(a).getClientUserId())callback.accept(rows);});
        });
    }
    public static void cancel(int a,Entry e,boolean delete) {
        long user=UserConfig.getInstance(a).getClientUserId();
        QUEUE.postRunnable(()->{try(SQLiteDatabase db=open(a,user)){
            db.execSQL("UPDATE stories SET state=CASE WHEN state=1 THEN 1 ELSE 3 END,export=0 WHERE peer=? AND id=?",new Object[]{e.peer,e.id});
            AndroidUtilities.runOnUIThread(()->JgProtectedResources.cancelStory(a,e.peer,e.id));
            if(delete){new File(e.path).delete();db.delete("stories","peer=? AND id=?",new String[]{""+e.peer,""+e.id});}
        }catch(Exception ex){FileLog.e(ex);}});
    }
    private JgStoryArchive(){}
}
