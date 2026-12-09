package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import org.telegram.tgnet.TLRPC;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;

// JG: account + logged-in user isolation; all preferences I/O is serialized off UI.
public final class JgFiltering {
    private static final DispatchQueue QUEUE = new DispatchQueue("jg-filtering");
    private static final class State {
        final long user;
        final JgFilterRules policy;
        State(long user, JgFilterRules policy) { this.user=user; this.policy=policy; }
    }
    private static final AtomicReferenceArray<State> states = new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);
    private static final java.util.concurrent.atomic.AtomicLongArray requested = new java.util.concurrent.atomic.AtomicLongArray(UserConfig.MAX_ACCOUNT_COUNT);
    private static final JgFilterRules EMPTY = new JgFilterRules(false, Collections.emptySet());
    public static synchronized void load(int account) {
        final long user=UserConfig.getInstance(account).getClientUserId();
        if(user==0 || ready(account) || requested.get(account)==user)return;
        requested.set(account,user);
        QUEUE.postRunnable(()->{
            SharedPreferences p=prefs(account,user);
            publish(account,user,new JgFilterRules(p.getBoolean("enabled",true),p.getStringSet("rules",Collections.emptySet())));
        });
    }
    private static SharedPreferences prefs(int account,long user) {
        return ApplicationLoader.applicationContext.getSharedPreferences("jg_filters_a"+account+"_u"+user,Context.MODE_PRIVATE);
    }
    public static boolean ready(int account) {
        State state=states.get(account);
        return state!=null && state.user==UserConfig.getInstance(account).getClientUserId();
    }
    // JG: defer presentation, never receipt/storage, until this login's policy is loaded.
    public static void afterLoaded(int account,Runnable action,Runnable discarded) {
        long user=UserConfig.getInstance(account).getClientUserId();
        load(account);
        QUEUE.postRunnable(()->AndroidUtilities.runOnUIThread(()->{
            if(user!=0 && user==UserConfig.getInstance(account).getClientUserId())action.run();
            else if(discarded!=null)discarded.run();
        }));
    }
    public static JgFilterRules policy(int account) {
        State state=states.get(account);
        long user=UserConfig.getInstance(account).getClientUserId();
        if((state==null || state.user!=user) && user!=0) {
            load(account);
        }
        return state!=null && state.user==UserConfig.getInstance(account).getClientUserId()?state.policy:EMPTY;
    }
    public static void change(int account,String rule,boolean add) {
        mutate(account,rule,add,null,false);
    }
    // JG: dialog operations share one eligibility policy; filtering authors remains separate.
    public static boolean canHideDialog(int account, long did) {
        return did != 0 && did != UserConfig.getInstance(account).getClientUserId()
                && !DialogObject.isEncryptedDialog(did) && !DialogObject.isFolderDialogId(did) && !dialog(account, did).isEmpty();
    }
    public static void restoreChats(int account) { mutate(account, null, false, null, true); }
    public static void enabled(int account,boolean enabled) { mutate(account,null,false,enabled,false); }
    private static void mutate(int account,String rule,boolean add,Boolean enabled,boolean restoreChats) {
        mutate(account,rule,add,enabled,restoreChats,false,false);
    }
    public static void restoreAll(int account) { mutate(account,null,false,null,false,false,true); }
    private static void mutate(int account,String rule,boolean add,Boolean enabled,boolean restoreChats,boolean toggle,boolean restoreAll) {
        final long user=UserConfig.getInstance(account).getClientUserId();
        if(user==0)return;
        QUEUE.postRunnable(()->{
            SharedPreferences p=prefs(account,user);
            Set<String> rules=new HashSet<>(p.getStringSet("rules",Collections.emptySet()));
            if (restoreAll) rules.clear();
            if (restoreChats) rules.removeIf(value -> value.startsWith("C|"));
            boolean quickHide=toggle && rule!=null && !rules.contains(rule); // JG: an explicit Hide action must work even if the master switch was off.
            if(rule!=null){if(toggle?!rules.contains(rule):add)rules.add(rule);else rules.remove(rule);}
            boolean on=enabled==null?(quickHide || p.getBoolean("enabled",true)):enabled;
            if(!p.edit().putBoolean("enabled",on).putStringSet("rules",rules).commit()) {
                AndroidUtilities.runOnUIThread(()->android.widget.Toast.makeText(ApplicationLoader.applicationContext,
                    LocaleController.getString(R.string.ErrorOccurred),android.widget.Toast.LENGTH_LONG).show());
                return;
            }
            publish(account,user,new JgFilterRules(on,rules));
        });
    }
    private static void publish(int account,long user,JgFilterRules policy) {
        if(user!=UserConfig.getInstance(account).getClientUserId()) {
            // JG: a write for the previous login may have reached disk; do not reuse its stale snapshot.
            State previous=states.get(account);
            if(previous!=null && previous.user==user)states.compareAndSet(account,previous,null);
            requested.compareAndSet(account,user,0);
            return;
        }
        states.set(account,new State(user,policy));
        AndroidUtilities.runOnUIThread(()->{
            if(user!=UserConfig.getInstance(account).getClientUserId())return;
            invalidateDialogs(account);
            MessagesController.getInstance(account).jgRefreshFilteringTyping();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgFilteringChanged,account);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
            NotificationsController.getInstance(account).jgRefreshFiltering();
            MediaDataController.getInstance(account).jgRefreshFiltering();
            refreshWidgets(account);
        });
    }
    public static String peer(TLRPC.Peer peer) {
        if(peer==null)return "";
        if(peer.user_id!=0)return "u"+peer.user_id;
        if(peer.channel_id!=0)return "c"+peer.channel_id;
        if(peer.chat_id!=0)return "g"+peer.chat_id;
        return "";
    }
    public static String sender(TLRPC.Message message) {
        if(message==null)return "";
        String from=peer(message.from_id);
        return from.isEmpty() && message.post?peer(message.peer_id):from;
    }
    public static String dialog(int account,long did) {
        if(did==0 || DialogObject.isEncryptedDialog(did))return "";
        if(did>0)return "u"+did;
        return (ChatObject.isChannel(MessagesController.getInstance(account).getChat(-did))?"c":"g")+(-did);
    }
    public static boolean chatHidden(int account,long did) {
        JgFilterRules p=policy(account);
        if(p.chatHidden(dialog(account,did)))return true;
        // JG: push may precede the Chat object; negative peer IDs must not depend on cache hydration.
        return did<0 && MessagesController.getInstance(account).getChat(-did)==null
            && (p.chatHidden("c"+(-did)) || p.chatHidden("g"+(-did)));
    }
    public static boolean reactionHidden(int account,long did,TLRPC.Peer actor) { // JG
        return !ready(account) || chatHidden(account,did)
            || policy(account).eventHidden(peer(actor),dialog(account,did),actor!=null && !peer(actor).isEmpty());
    }
    public static TLRPC.MessagePeerReaction visibleUnreadReaction(MessageObject message) {
        if(message==null || message.messageOwner==null || message.messageOwner.reactions==null)return null;
        for(TLRPC.MessagePeerReaction reaction:message.messageOwner.reactions.recent_reactions)
            if(reaction.unread && !reactionHidden(message.currentAccount,message.getDialogId(),reaction.peer_id))return reaction;
        return null;
    }
    public static boolean objectHidden(int account,Object object) { // JG: typed search/contact policy.
        long did=object instanceof TLRPC.User?((TLRPC.User)object).id:object instanceof TLRPC.Chat?-((TLRPC.Chat)object).id:0;
        return did!=0 && (!ready(account) || chatHidden(account,did));
    }
    public static boolean canHidePeer(int account,String peer) {
        return peer!=null && peer.matches("[ucg][1-9][0-9]*")
                && !peer.equals("u"+UserConfig.getInstance(account).getClientUserId());
    }
    public static String quickRule(int account,long did,boolean author) {
        String peer=dialog(account,did);
        return canHideDialog(account,did) && canHidePeer(account,peer)?(author?"G|":"C|")+peer:null;
    }
    public static int actionLabel(int account,String rule) {
        return rule!=null && policy(account).rules.contains(rule)?R.string.JgFilterShow:R.string.JgFilterHide;
    }
    public static void toggle(int account,String rule) {
        if(rule!=null)mutate(account,rule,false,null,false,true,false);
    }
    public static boolean notificationSuppressed(MessageObject object) {
        if(object==null)return true;
        int account=object.currentAccount;
        if(!ready(account) || suppressed(object))return true;
        String scope=dialog(account,object.getDialogId());
        String actor=sender(object.messageOwner);
        // JG: group pushes sometimes carry only the chat as their fallback sender.
        boolean known=!actor.isEmpty() && !(object.isFcmMessage() && object.getDialogId()<0
                && actor.equals(peer(object.messageOwner.peer_id)) && !object.messageOwner.post);
        return policy(account).eventHidden(actor,scope,known);
    }
    public static boolean suppressed(MessageObject object) {
        return object!=null && (hidden(object) || chatHidden(object.currentAccount,object.getDialogId())
            || object.messageOwner!=null && policy(object.currentAccount).chatHidden(peer(object.messageOwner.peer_id)));
    }
    public static boolean hidden(MessageObject object) {
        return object!=null && hidden(object.currentAccount,object.messageOwner);
    }
    public static boolean hidden(int account,TLRPC.Message message) {
        if(message==null)return false;
        return hiddenIn(account,message,peer(message.peer_id));
    }
    private static boolean hiddenIn(int account,TLRPC.Message message,String chat) {
        if(message==null)return false;
        JgFilterRules p=policy(account);
        if(!p.enabled)return false;

        // Mixed member events keep visible participants, with a separate redacted display string.
        boolean mixed=message.action instanceof TLRPC.TL_messageActionChatAddUser && message.action.users.size()>1;
        if(mixed) {
            boolean visible=false;
            for(long id:message.action.users)if(!p.hidden("u"+id,chat)){visible=true;break;}
            if(!visible)return true;
        }
        if(p.hidden(sender(message),chat))return true; // JG: actor precedence, even mixed membership events.
        if(message.fwd_from!=null && (p.hidden(peer(message.fwd_from.from_id),chat)
            || p.chatHidden(peer(message.fwd_from.from_id)) || p.chatHidden(peer(message.fwd_from.saved_from_peer))))return true; // JG: replies-service/forward origin.
        TLRPC.MessageAction action=message.action;
        if(action instanceof TLRPC.TL_messageActionChatDeleteUser)
            return p.hidden("u"+action.user_id,chat);
        if(action instanceof TLRPC.TL_messageActionChatAddUser && action.users.size()==1)
            return p.hidden("u"+action.users.get(0),chat);
        return false;
    }
    public static String serviceText(MessageObject object) {
        if(object==null || object.messageOwner==null || !(object.messageOwner.action instanceof TLRPC.TL_messageActionChatAddUser)
                || object.messageOwner.action.users.size()<2)return null;
        TLRPC.Message message=object.messageOwner;
        String chat=peer(message.peer_id);JgFilterRules p=policy(object.currentAccount);
        boolean hidden=p.hidden(sender(message),chat);
        StringBuilder names=new StringBuilder();
        for(long id:message.action.users) {
            if(p.hidden("u"+id,chat)){hidden=true;continue;}
            if(names.length()>0)names.append(", ");
            TLRPC.User user=MessagesController.getInstance(object.currentAccount).getUser(id);
            names.append(user==null?Long.toString(id):UserObject.getUserName(user));
        }
        return hidden?LocaleController.getString(R.string.JgFilterMembers)+": "+names:null;
    }
    public static MessageObject preview(MessageObject source) {
        TLRPC.TL_message message=new TLRPC.TL_message();
        message.id=source.getId(); message.date=source.messageOwner.date;
        message.dialog_id=source.getDialogId(); message.peer_id=source.messageOwner.peer_id;
        message.out=source.messageOwner.out;
        message.message=LocaleController.getString(R.string.JgFilterHidden);
        return new MessageObject(source.currentAccount,message,false,false);
    }
    public static boolean hiddenReply(MessageObject object) {
        if(object==null || object.messageOwner==null)return false;
        if(object.replyMessageObject!=null && hiddenIn(object.currentAccount,object.replyMessageObject.messageOwner,peer(object.messageOwner.peer_id)))return true;
        TLRPC.MessageReplyHeader reply=object.messageOwner.reply_to;
        if(reply==null)return false;
        String chat=peer(object.messageOwner.peer_id);
        return reply.reply_from!=null && policy(object.currentAccount).hidden(peer(reply.reply_from.from_id),chat);
    }
    // JG: getDialogsArray is called during layout/binding. Rebuild only on native dialog events,
    // policy changes or a source size change; never rescan the dialog list for each row/frame.
    private static final java.util.HashMap<Integer,java.util.IdentityHashMap<ArrayList<TLRPC.Dialog>,DialogProjection>> dialogCaches=new java.util.HashMap<>();
    private static final class DialogProjection {
        final int size;final JgFilterRules policy;final ArrayList<TLRPC.Dialog> visible;
        DialogProjection(int size,JgFilterRules policy,ArrayList<TLRPC.Dialog> visible){this.size=size;this.policy=policy;this.visible=visible;}
    }
    public static synchronized void invalidateDialogs(int account){dialogCaches.remove(account);}
    public static synchronized ArrayList<TLRPC.Dialog> dialogs(int account,ArrayList<TLRPC.Dialog> source) {
        if(source==null)return null;
        if(!ready(account)){policy(account);return new ArrayList<>();}
        JgFilterRules policy=policy(account);
        if(!policy.enabled || policy.rules.isEmpty())return source;
        java.util.IdentityHashMap<ArrayList<TLRPC.Dialog>,DialogProjection> cache=dialogCaches.get(account);
        if(cache==null){cache=new java.util.IdentityHashMap<>();dialogCaches.put(account,cache);}
        DialogProjection saved=cache.get(source);
        if(saved!=null && saved.size==source.size() && saved.policy==policy)return saved.visible;
        ArrayList<TLRPC.Dialog> result=new ArrayList<>(source.size());
        java.util.HashMap<Long,Integer> dates=new java.util.HashMap<>();
        boolean projectOrder=false;
        MessagesController controller=MessagesController.getInstance(account);
        for(TLRPC.Dialog d:source) {
            if(chatHidden(account,d.id))continue;
            result.add(d);
            ArrayList<MessageObject> top=controller.dialogMessage.get(d.id);
            MessageObject original=top==null || top.isEmpty()?null:top.get(0);
            if(hidden(original) && !d.pinned && !(d instanceof TLRPC.TL_dialogFolder)) {
                MessageObject visible=JgFilteredMentions.preview(account,d.id,original);
                dates.put(d.id,visible==null?0:visible.messageOwner.date);projectOrder=true;
            }
        }
        if(projectOrder) {
            // JG: keep folder/pinned slots intact, including custom folder pins.
            java.util.HashSet<Long> pinned=new java.util.HashSet<>();
            for(MessagesController.DialogFilter f:controller.selectedDialogFilter)if(f!=null && f.dialogs==source)
                for(int i=0;i<f.pinnedDialogs.size();i++)pinned.add(f.pinnedDialogs.keyAt(i));
            ArrayList<TLRPC.Dialog> moving=new ArrayList<>();
            for(TLRPC.Dialog d:result)if(!d.pinned && !(d instanceof TLRPC.TL_dialogFolder) && !pinned.contains(d.id))moving.add(d);
            moving.sort((a,b)->Integer.compare(dates.getOrDefault(b.id,b.last_message_date),dates.getOrDefault(a.id,a.last_message_date)));
            int next=0;
            for(int i=0;i<result.size();i++){TLRPC.Dialog d=result.get(i);if(!d.pinned && !(d instanceof TLRPC.TL_dialogFolder) && !pinned.contains(d.id))result.set(i,moving.get(next++));}
        }
        if(cache.size()>=32)cache.clear();
        cache.put(source,new DialogProjection(source.size(),policy,result));
        return result;
    }
    // JG: display-only counters. Do not write projected values into native dialog/storage state.
    public static int unread(int account,long did,long topic,int raw) {
        if(DialogObject.isFolderDialogId(did))return raw; // JG: caller already projected the archive's child dialogs.
        return JgFilteredMentions.unread(account,did,topic,raw).count;
    }
    public static int unreadDialogs(int account,int folder,int raw) {
        if(!ready(account))return 0;
        JgFilterRules p=policy(account);
        if(!p.enabled || p.rules.isEmpty())return raw;
        int count=0;
        for(TLRPC.Dialog d:MessagesController.getInstance(account).allDialogs) {
            if(d instanceof TLRPC.TL_dialogFolder || d.folder_id!=folder || chatHidden(account,d.id))continue;
            if(unread(account,d.id,0,d.unread_count)>0 || d.unread_mark)count++;
        }
        return count;
    }
    public static int folderCount(int account,ArrayList<TLRPC.Dialog> source,int raw) {
        if(!ready(account))return 0;
        JgFilterRules p=policy(account);
        if(!p.enabled || p.rules.isEmpty())return raw;
        int count=0;
        for(TLRPC.Dialog d:source)if(!(d instanceof TLRPC.TL_dialogFolder) && !chatHidden(account,d.id)
            && (unread(account,d.id,0,d.unread_count)>0 || d.unread_mark))count++;
        return count;
    }
    public static void refreshWidgets(int account) { // JG: widget preferences/Binder work stays off UI.
        QUEUE.postRunnable(() -> ChatsWidgetProvider.refreshFiltering(account));
    }
    private JgFiltering() {}
}
