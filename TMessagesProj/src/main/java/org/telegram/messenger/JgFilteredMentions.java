package org.telegram.messenger;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import java.util.LinkedHashMap;

public final class JgFilteredMentions {
    public static final class Result {
        public final int count, nextId;
        Result(int count, int nextId) { this.count=count; this.nextId=nextId; }
    }
    private static final Result NONE = new Result(0,0);
    private static final boolean[] scheduled = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private static final boolean[] badge = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private static void refresh(int account, boolean updateBadge) {
        badge[account] |= updateBadge;
        if (scheduled[account]) return;
        scheduled[account] = true;
        long user = UserConfig.getInstance(account).getClientUserId();
        AndroidUtilities.runOnUIThread(() -> {
            scheduled[account] = false;
            boolean refreshBadge = badge[account];
            badge[account] = false;
            if (user == 0 || user != UserConfig.getInstance(account).getClientUserId()) return;
            if (refreshBadge) NotificationsController.getInstance(account).updateBadge();
            JgFiltering.refreshWidgets(account);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
        }, 32);
    }

    static void trimCaches() {
        previews.clear();
        counts.clear();
    }

    private static volatile long revision;
    public static long revision(){return revision;}
    public static Result get(int account,long dialog,long topic,int rawCount) {
        return project(account,dialog,topic,rawCount,2);
    }
    private static final java.util.Map<String,CountEntry> counts=java.util.Collections.synchronizedMap(
        new LinkedHashMap<String,CountEntry>(32,.75f,true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,CountEntry> e){return size()>2048;}
        });
    private static final class CountEntry {
        final long user;
        final JgFilterRules policy;
        final int sourceCount, top, read;
        volatile Result result = NONE;
        boolean queued;
        int count, next;
        long cursor = Long.MIN_VALUE;

        CountEntry(long user, JgFilterRules policy, int sourceCount, int top, int read) {
            this.user = user;
            this.policy = policy;
            this.sourceCount = sourceCount;
            this.top = top;
            this.read = read;
        }

        Result capped(int limit) {
            Result current = result;
            return current.count <= limit ? current : new Result(limit, current.nextId);
        }
    }

    public static void invalidateReactions(int account,long dialog) {
        String prefix=account+":"+dialog+":";
        synchronized(counts){counts.keySet().removeIf(key->key.startsWith(prefix)&&key.endsWith(":1"));}
    }
    public static Result unread(int account,long dialog,long topic,int raw) { return project(account,dialog,topic,raw,0); }
    public static Result reactions(int account,long dialog,long topic,int raw) { return project(account,dialog,topic,raw,1); }
    private static Result project(int account,long dialog,long topic,int raw,int kind) {
        JgFilterRules policy=JgFiltering.policy(account);
        if(!JgFiltering.ready(account) || JgFiltering.chatHidden(account,dialog))return NONE;
        if(!policy.filtersSenders(JgFiltering.dialog(account,dialog)))return new Result(raw,0);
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
        // A chat can display a smaller local remainder than its dialog while scrolling.
        int sourceCount = kind == 0 && topic == 0 && nativeDialog != null ? nativeDialog.unread_count : raw;
        CountEntry pending;
        boolean defer;
        synchronized (counts) {
            CountEntry old = counts.get(key);
            boolean compatible = old != null && old.user == user && old.policy == policy;
            if (compatible && old.sourceCount == sourceCount && old.top == top && old.read == read) {
                return old.capped(raw);
            }
            pending = new CountEntry(user, policy, sourceCount, top, read);
            if (compatible) pending.result = old.result;
            defer = compatible && kind == 0;
            pending.queued = defer;
            counts.put(key, pending);
            if (defer && old.queued) return pending.capped(raw);
        }
        if (defer) {
            AndroidUtilities.runOnUIThread(() -> {
                CountEntry latest;
                synchronized (counts) {
                    latest = counts.get(key);
                    if (latest == null || !latest.queued) return;
                    latest.queued = false;
                }
                page(account, dialog, topic, kind, key, latest);
            }, 100);
        } else {
            page(account, dialog, topic, kind, key, pending);
        }
        return pending.capped(raw);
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
                    if ((rows & 15) == 0 && counts.get(key) != pending) return;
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
                Result previous = pending.result;
                pending.result = new Result(pending.count, pending.next);
                if (kind == 0 && previous.count == pending.count && previous.nextId == pending.next) return;
                revision++;
                refresh(account, true);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgFilteredMentionsLoaded,account,dialog,topic);
            });
        });
    }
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
        if(old!=null && old.user==user && old.policy==policy)entry.result=old.result;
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
                refresh(account, false);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgFilteredMentionsLoaded,account,dialog,0L);
            });
        });
    }
    private JgFilteredMentions() {}
}
