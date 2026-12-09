package org.telegram.messenger;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import java.util.LinkedHashMap;

// JG: a bounded local display projection, never a replacement for server unread state.
// Called on UI; disk work runs on the owning account's storage queue. Unknown senders
// cannot produce a mention badge. Paged local reads never fetch remotely or mark anything read.
public final class JgFilteredMentions {
    public static final class Result {
        public final int count, nextId;
        Result(int count, int nextId) { this.count=count; this.nextId=nextId; }
    }
    private static final Result NONE = new Result(0,0);
    private static long revision;
    public static long revision(){return revision;}
    public static Result get(int account,long dialog,long topic,int rawCount) {
        return project(account,dialog,topic,rawCount,2);
    }
    // JG: unread/reaction projection uses local payloads, not server aggregate counts.
    // Work is keyset-paged on storageQueue; an incomplete/unknown result produces no badge.
    private static final java.util.Map<String,CountEntry> counts=java.util.Collections.synchronizedMap(
        new LinkedHashMap<String,CountEntry>(32,.75f,true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,CountEntry> e){return size()>2048;}
        });
    private static final class CountEntry {
        final long user; final JgFilterRules policy; final int raw,top,read;
        volatile Result result=NONE;
        int count,next; long cursor=Long.MIN_VALUE;
        CountEntry(long user,JgFilterRules policy,int raw,int top,int read) {
            this.user=user;this.policy=policy;this.raw=raw;this.top=top;this.read=read;
        }
    }
    public static void invalidateReactions(int account,long dialog) { // JG: equal totals may have a different actor.
        String prefix=account+":"+dialog+":";
        synchronized(counts){counts.keySet().removeIf(key->key.startsWith(prefix)&&key.endsWith(":1"));}
    }
    public static Result unread(int account,long dialog,long topic,int raw) { return project(account,dialog,topic,raw,0); }
    public static Result reactions(int account,long dialog,long topic,int raw) { return project(account,dialog,topic,raw,1); }
    private static Result project(int account,long dialog,long topic,int raw,int kind) {
        JgFilterRules policy=JgFiltering.policy(account);
        if(!JgFiltering.ready(account) || JgFiltering.chatHidden(account,dialog))return NONE;
        if(!policy.filtersSenders(JgFiltering.dialog(account,dialog)))return new Result(raw,0);
        // JG: forum badges count visible topics, not messages from hidden participants.
        if(topic==0 && MessagesController.getInstance(account).isForum(dialog)) {
            java.util.ArrayList<TLRPC.TL_forumTopic> topics=MessagesController.getInstance(account).getTopicsController().getTopics(-dialog);
            int visible=0;
            if(topics!=null)for(TLRPC.TL_forumTopic item:topics) {
                if(item.id==0)continue;
                int total=kind==0?item.unread_count:kind==1?item.unread_reactions_count:item.unread_mentions_count;
                if(project(account,dialog,item.id,total,kind).count>0)visible++;
            }
            return new Result(visible,0);
        }
        if(raw<=0)return NONE;
        long user=UserConfig.getInstance(account).getClientUserId();
        TLRPC.Dialog nativeDialog=MessagesController.getInstance(account).dialogs_dict.get(dialog);
        int top=nativeDialog==null?0:nativeDialog.top_message,read=nativeDialog==null?0:nativeDialog.read_inbox_max_id;
        String key=account+":"+dialog+":"+topic+":"+kind;
        CountEntry old=counts.get(key);
        if(old!=null && old.user==user && old.policy==policy && old.raw==raw && old.top==top && old.read==read)return old.result;
        CountEntry pending=new CountEntry(user,policy,raw,top,read);
        // JG: retain the last verified projection while a new event is read; hidden spam cannot flicker badges.
        if(old!=null && old.user==user && old.policy==policy)pending.result=new Result(Math.min(raw,old.result.count),old.result.nextId);
        counts.put(key,pending);
        page(account,dialog,topic,kind,key,pending);
        return pending.result;
    }
    private static void page(int account,long dialog,long topic,int kind,String key,CountEntry pending) {
        MessagesStorage storage=MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(()->{
            if(counts.get(key)!=pending || UserConfig.getInstance(account).getClientUserId()!=pending.user || JgFiltering.policy(account)!=pending.policy)return;
            SQLiteCursor cursor=null;
            int rows=0;
            try {
                String table=topic==0?"messages_v2":"messages_topics";
                String scope=topic==0?"":" AND m.topic_id = "+topic;
                String predicate=kind==1
                    ? " AND EXISTS(SELECT 1 FROM "+(topic==0?"reaction_mentions":"reaction_mentions_topics")+" r WHERE r.dialog_id=m.uid AND r.message_id=m.mid AND r.state=1"+(topic==0?"":" AND r.topic_id=m.topic_id")+")"
                    : kind==2?" AND m.mention=1 AND m.read_state IN(0, 1)":" AND m.read_state IN(0, 2) AND m.out=0";
                cursor=storage.getDatabase().queryFinalized("SELECT m.mid,m.data FROM "+table+" m INDEXED BY uid_mid_read_out_idx_"+table+" WHERE m.uid="+dialog+scope
                    +" AND m.mid>"+pending.cursor+predicate+" ORDER BY m.mid LIMIT 256");
                while(cursor.next()) {
                    rows++;int id=cursor.intValue(0);pending.cursor=id;
                    NativeByteBuffer data=cursor.byteBufferValue(1);
                    if(data==null)continue;
                    TLRPC.Message message;
                    try {message=TLRPC.Message.TLdeserialize(data,data.readInt32(false),false);}finally{data.reuse();}
                    if(message==null)continue;
                    message.id=id;message.dialog_id=dialog;
                    if(JgFiltering.hidden(account,message))continue;
                    boolean visible=kind!=1;
                    if(kind==1 && message.reactions!=null) {
                        for(TLRPC.MessagePeerReaction reaction:message.reactions.recent_reactions)
                            if(reaction.unread && !pending.policy.eventHidden(JgFiltering.peer(reaction.peer_id),JgFiltering.dialog(account,dialog),reaction.peer_id!=null)) {visible=true;break;}
                    }
                    if(visible){pending.count++;if(pending.next==0)pending.next=id;}
                }
            } catch(Exception e){FileLog.e(e);pending.count=0;pending.next=0;rows=0;}
            finally{if(cursor!=null)cursor.dispose();}
            if(rows==256){page(account,dialog,topic,kind,key,pending);return;}
            AndroidUtilities.runOnUIThread(()->{
                if(counts.get(key)!=pending || UserConfig.getInstance(account).getClientUserId()!=pending.user || JgFiltering.policy(account)!=pending.policy)return;
                pending.result=new Result(Math.min(pending.raw,pending.count),pending.next);
                NotificationsController.getInstance(account).updateBadge(); // JG: async projection must refresh launcher counts too.
                revision++;
                JgFiltering.refreshWidgets(account);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgFilteredMentionsLoaded,account,dialog,topic);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
            });
        });
    }
    // JG: find an actual previous visible message; never synthesize a replacement preview.
    private static final java.util.Map<String,PreviewEntry> previews=java.util.Collections.synchronizedMap(
        new LinkedHashMap<String,PreviewEntry>(32,.75f,true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,PreviewEntry> e){return size()>512;}
        });
    private static final class PreviewEntry {
        final long user;final JgFilterRules policy;final int id,date;
        volatile MessageObject result;
        long beforeDate=Long.MAX_VALUE,beforeId=Long.MAX_VALUE;
        PreviewEntry(long user,JgFilterRules policy,MessageObject source){this.user=user;this.policy=policy;id=source.getId();date=source.messageOwner.date;}
    }
    public static MessageObject preview(int account,long dialog,MessageObject source) {
        if(source==null || !JgFiltering.hidden(source))return source;
        if(!JgFiltering.ready(account) || JgFiltering.chatHidden(account,dialog))return null;
        long user=UserConfig.getInstance(account).getClientUserId();JgFilterRules policy=JgFiltering.policy(account);
        String key=account+":"+dialog;
        PreviewEntry old=previews.get(key);
        if(old!=null && old.user==user && old.policy==policy && old.id==source.getId() && old.date==source.messageOwner.date)return old.result;
        PreviewEntry entry=new PreviewEntry(user,policy,source);
        if(old!=null && old.user==user && old.policy==policy)entry.result=old.result; // JG: stable preview during hidden activity.
        previews.put(key,entry);
        previewPage(account,dialog,key,entry);
        return entry.result;
    }
    private static void previewPage(int account,long dialog,String key,PreviewEntry entry) {
        MessagesStorage storage=MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(()->{
            if(previews.get(key)!=entry || JgFiltering.policy(account)!=entry.policy || UserConfig.getInstance(account).getClientUserId()!=entry.user)return;
            SQLiteCursor cursor=null;TLRPC.Message found=null;int rows=0;
            try {
                cursor=storage.getDatabase().queryFinalized("SELECT mid,data,date FROM messages_v2 WHERE uid="+dialog
                    +" AND (date<"+entry.beforeDate+" OR (date="+entry.beforeDate+" AND mid<"+entry.beforeId+")) AND date<="+entry.beforeDate+" ORDER BY date DESC,mid DESC LIMIT 64");
                while(cursor.next()) {
                    rows++;entry.beforeId=cursor.intValue(0);entry.beforeDate=cursor.intValue(2);
                    NativeByteBuffer data=cursor.byteBufferValue(1);if(data==null)continue;
                    TLRPC.Message message;
                    try{message=TLRPC.Message.TLdeserialize(data,data.readInt32(false),false);}finally{data.reuse();}
                    if(message==null)continue;
                    message.id=(int)entry.beforeId;message.dialog_id=dialog;
                    if(JgFiltering.hidden(account,message))continue;
                    found=message;break;
                }
            }catch(Exception e){FileLog.e(e);rows=0;}
            finally{if(cursor!=null)cursor.dispose();}
            if(found==null && rows==64){previewPage(account,dialog,key,entry);return;}
            final TLRPC.Message result=found;
            AndroidUtilities.runOnUIThread(()->{
                if(previews.get(key)!=entry || JgFiltering.policy(account)!=entry.policy || UserConfig.getInstance(account).getClientUserId()!=entry.user)return;
                entry.result=result==null?null:new MessageObject(account,result,false,false);
                revision++;
                JgFiltering.invalidateDialogs(account);
                JgFiltering.refreshWidgets(account);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgFilteredMentionsLoaded,account,dialog,0L);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
            });
        });
    }
    private JgFilteredMentions() {}
}
