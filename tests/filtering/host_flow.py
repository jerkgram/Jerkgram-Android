"""Compile the production policy/store against deterministic Android owners.
Preference maps survive a simulated process reload; this is not an Android disk/device test.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[2]
JAVA=ROOT/'TMessagesProj/src/main/java/org/telegram'
def method(source, signature):
    start=source.index(signature); brace=source.index('{',start);level=1;i=brace+1
    while level:
        if source[i]=='{':level+=1
        elif source[i]=='}':level-=1
        i+=1
    return source[start:i]
prune=method((JAVA/'messenger/NotificationsController.java').read_text(),'private void jgPruneNotifications()').replace('private void','public void',1)

with tempfile.TemporaryDirectory(prefix='jg-filter-') as tmp:
    d=Path(tmp)
    def put(pkg,name,body):
        p=d/pkg.replace('.','/')/(name+'.java');p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text('package '+pkg+';\n'+body)
    def messenger(name,body): put('org.telegram.messenger',name,body)
    put('android.content','SharedPreferences','''public interface SharedPreferences {
boolean getBoolean(String key,boolean value);java.util.Set<String> getStringSet(String key,java.util.Set<String> value);Editor edit();
interface Editor {Editor putBoolean(String k,boolean v);Editor putStringSet(String k,java.util.Set<String> v);boolean commit();}}''')
    put('android.content','Context','''public class Context {public static final int MODE_PRIVATE=0;
public android.content.SharedPreferences getSharedPreferences(String n,int mode){if(!org.telegram.messenger.DispatchQueue.running)throw new AssertionError("UI preferences read");return org.telegram.messenger.FakePrefs.files.computeIfAbsent(n,k->new org.telegram.messenger.FakePrefs());}}''')
    put('android.widget','Toast','''public class Toast {public static int LENGTH_LONG=1;public static Toast makeText(android.content.Context c,String s,int n){return new Toast();}public void show(){}}''')
    messenger('FakePrefs','''public class FakePrefs implements android.content.SharedPreferences,android.content.SharedPreferences.Editor {
public static java.util.Map<String,FakePrefs> files=new java.util.HashMap<>();public static boolean fail;
java.util.Map<String,Object> values=new java.util.HashMap<>(),pending=new java.util.HashMap<>();
public boolean getBoolean(String k,boolean v){return (Boolean)values.getOrDefault(k,v);}
@SuppressWarnings("unchecked") public java.util.Set<String> getStringSet(String k,java.util.Set<String> v){return new java.util.HashSet<>((java.util.Set<String>)values.getOrDefault(k,v));}
public android.content.SharedPreferences.Editor edit(){pending.clear();return this;}
public android.content.SharedPreferences.Editor putBoolean(String k,boolean v){pending.put(k,v);return this;}
public android.content.SharedPreferences.Editor putStringSet(String k,java.util.Set<String> v){pending.put(k,new java.util.HashSet<>(v));return this;}
public boolean commit(){if(!org.telegram.messenger.DispatchQueue.running)throw new AssertionError("UI write");if(fail)return false;values.putAll(pending);return true;}}''')
    messenger('DispatchQueue','''public class DispatchQueue {public static boolean running;static java.util.ArrayDeque<Runnable> tasks=new java.util.ArrayDeque<>();public DispatchQueue(String n){}public void postRunnable(Runnable r){tasks.add(r);}public static void drain(){running=true;try{while(!tasks.isEmpty())tasks.remove().run();}finally{running=false;}}}''')
    messenger('ChatsWidgetProvider','public class ChatsWidgetProvider {public static void refreshFiltering(int a){}}')
    messenger('ApplicationLoader','public class ApplicationLoader {public static android.content.Context applicationContext=new android.content.Context();}')
    messenger('JgPerformance','public class JgPerformance {public static final int LOW=3;public static int tier(){return LOW;}}')
    messenger('AndroidUtilities','public class AndroidUtilities {public static void runOnUIThread(Runnable r){r.run();}public static void runOnUIThread(Runnable r,long delay){r.run();}}')
    messenger('UserConfig','''public class UserConfig {public static int MAX_ACCOUNT_COUNT=8;public long user=100;static UserConfig[] a={new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig()};public static UserConfig getInstance(int i){return a[i];}public long getClientUserId(){return user;}}''')
    messenger('NotificationCenter','''public class NotificationCenter {public static int jgFilteringChanged=1,dialogsNeedReload=2,jgFilteredMentionsLoaded=3;static NotificationCenter n=new NotificationCenter();public static NotificationCenter getGlobalInstance(){return n;}public static NotificationCenter getInstance(int a){return n;}public void postNotificationName(int id,Object...args){}}''')
    messenger('MediaDataController','public class MediaDataController {public static MediaDataController getInstance(int a){return new MediaDataController();}public void jgRefreshFiltering(){}}')
    messenger('SparseArray','''public class SparseArray<T> {private final java.util.TreeMap<Long,T> items=new java.util.TreeMap<>();public void put(long k,T v){items.put(k,v);}public int size(){return items.size();}public long keyAt(int i){return new java.util.ArrayList<>(items.keySet()).get(i);}public T valueAt(int i){return items.get(keyAt(i));}public void removeAt(int i){items.remove(keyAt(i));}public void delete(long k){items.remove(k);}}''')
    messenger('NotificationsController','''import java.util.ArrayList;public class NotificationsController {
public int currentAccount,personalCount;private boolean isPersonalMessage(MessageObject m){return m.getDialogId()>0;}
public static NotificationsController getInstance(int a){NotificationsController c=new NotificationsController();c.currentAccount=a;return c;}
public void jgRefreshFiltering(){}public void updateBadge(){}
public final ArrayList<MessageObject> pushMessages=new ArrayList<>(),delayedPushMessages=new ArrayList<>();
public final SparseArray<SparseArray<MessageObject>> pushMessagesDict=new SparseArray<>();
public final SparseArray<MessageObject> fcmRandomMessagesDict=new SparseArray<>();
public final ArrayList<StoryNotification> storyPushMessages=new ArrayList<>();public final SparseArray<StoryNotification> storyPushMessagesDict=new SparseArray<>();
public final SparseArray<Integer> wearNotificationsIds=new SparseArray<>(),lastWearNotifiedMessageId=new SparseArray<>();
public static class StoryNotification {public long dialogId;public StoryNotification(long d){dialogId=d;}}
public static class Manager {public java.util.HashSet<Integer> cancelled=new java.util.HashSet<>();public void cancel(int id){cancelled.add(id);}}
public final Manager notificationManager=new Manager();
'''+prune+'}')
    messenger('DialogObject','public class DialogObject {public static boolean isFolderDialogId(long id){return (id&0x2000000000000000L)!=0 && id>0;}public static boolean isEncryptedDialog(long id){return (id & 0x4000000000000000L) != 0 && id > 0;}}')
    messenger('ChatObject','public class ChatObject {public static boolean isChannel(org.telegram.tgnet.TLRPC.Chat c){return c!=null&&c.channel;}}')
    messenger('MessagesController','''public class MessagesController {public boolean isForum(long did){return false;}public static class Topics {public java.util.ArrayList<org.telegram.tgnet.TLRPC.TL_forumTopic> getTopics(long id){return null;}}public Topics getTopicsController(){return new Topics();}public java.util.Map<Long,java.util.ArrayList<MessageObject>> dialogMessage=new java.util.HashMap<>();public DialogFilter[] selectedDialogFilter=new DialogFilter[2];public static class DialogFilter {public java.util.ArrayList<org.telegram.tgnet.TLRPC.Dialog> dialogs=new java.util.ArrayList<>();public SparseArray<Integer> pinnedDialogs=new SparseArray<>();}public java.util.ArrayList<org.telegram.tgnet.TLRPC.Dialog> allDialogs=new java.util.ArrayList<>();public java.util.Map<Long,org.telegram.tgnet.TLRPC.Dialog> dialogs_dict=new java.util.HashMap<>();public void jgRefreshFilteringTyping(){}static MessagesController m=new MessagesController();public static MessagesController getInstance(int i){return m;}public org.telegram.tgnet.TLRPC.Chat getChat(long id){org.telegram.tgnet.TLRPC.Chat c=new org.telegram.tgnet.TLRPC.Chat();c.channel=true;return c;}public org.telegram.tgnet.TLRPC.User getUser(long id){org.telegram.tgnet.TLRPC.User u=new org.telegram.tgnet.TLRPC.User();u.name="user"+id;return u;}}''')
    messenger('LocaleController','public class LocaleController {public static String getString(int i){return "filtered";}}')
    messenger('R','public class R {public static class string {public static int ErrorOccurred=1,JgFilterHidden=2,JgFilterMembers=3,JgFilterShow=4,JgFilterHide=5;}}')
    messenger('UserObject','public class UserObject {public static String getUserName(org.telegram.tgnet.TLRPC.User u){return u.name;}}')
    messenger('MessageObject','''public class MessageObject {public int currentAccount;public boolean fcm;public boolean isFcmMessage(){return fcm;}public org.telegram.tgnet.TLRPC.Message messageOwner;public MessageObject replyMessageObject;public MessageObject(int a,org.telegram.tgnet.TLRPC.Message m,boolean x,boolean y){currentAccount=a;messageOwner=m;}public int getId(){return messageOwner.id;}public long getDialogId(){return messageOwner.dialog_id;}}''')
    put('org.telegram.tgnet','TLRPC','''public class TLRPC {
public static class Peer {public long user_id,chat_id,channel_id;}
public static class Chat {public long id;public boolean channel;}
public static class User {public long id;public String name;}
public static class Dialog {public long id;public int top_message,read_inbox_max_id,folder_id,unread_count,last_message_date;public boolean unread_mark,pinned;}public static class TL_dialogFolder extends Dialog {}public static class TL_forumTopic {public int id,unread_count,unread_mentions_count,unread_reactions_count;}
public static class Message {public static Message TLdeserialize(NativeByteBuffer b,int c,boolean e){return b.message;}public MessageReactions reactions;public int id,date;public long dialog_id;public Peer from_id,peer_id;public MessageFwdHeader fwd_from;public MessageReplyHeader reply_to;public MessageAction action;public String message;public Object entities,media;public boolean out,post;}
public static class TL_message extends Message {}
public static class MessageFwdHeader {public Peer from_id,saved_from_peer;public String from_name;}
public static class MessageReplyHeader {public MessageFwdHeader reply_from;}
public static class MessagePeerReaction {public boolean unread;public Peer peer_id;}public static class MessageReactions {public java.util.ArrayList<MessagePeerReaction> recent_reactions=new java.util.ArrayList<>();}
public static class MessageAction {public long user_id;public java.util.ArrayList<Long> users=new java.util.ArrayList<>();}
public static class TL_messageActionChatAddUser extends MessageAction {}
public static class TL_messageActionChatDeleteUser extends MessageAction {}
}''')
    put('org.telegram.tgnet','NativeByteBuffer',"public class NativeByteBuffer {public TLRPC.Message message;public NativeByteBuffer(TLRPC.Message m){message=m;}public int readInt32(boolean b){return 0;}public void reuse(){}}")
    messenger('FileLog','public class FileLog {public static void e(Exception e){throw new AssertionError(e);}}')
    messenger('MessagesStorage',"""public class MessagesStorage {public org.telegram.SQLite.SQLiteDatabase db=new org.telegram.SQLite.SQLiteDatabase();static MessagesStorage[] a={new MessagesStorage(),new MessagesStorage(),new MessagesStorage(),new MessagesStorage()};public static MessagesStorage getInstance(int i){return a[i];}public DispatchQueue getStorageQueue(){return new DispatchQueue("storage");}public org.telegram.SQLite.SQLiteDatabase getDatabase(){if(!DispatchQueue.running)throw new AssertionError("UI database");return db;}}""")
    put('org.telegram.SQLite','SQLiteDatabase',"""public class SQLiteDatabase {public java.util.ArrayList<org.telegram.tgnet.TLRPC.Message> rows=new java.util.ArrayList<>();public int queries;public String sql;public SQLiteCursor queryFinalized(String s){if(!org.telegram.messenger.DispatchQueue.running)throw new AssertionError("UI query");queries++;sql=s;java.util.ArrayList<org.telegram.tgnet.TLRPC.Message> selected=new java.util.ArrayList<>(rows);
if(s.contains("m.mid>")){String bound=s.split("m.mid>")[1].split(" ")[0];long after=Long.parseLong(bound);selected.removeIf(m->m.id<=after);selected.sort(java.util.Comparator.comparingInt(m->m.id));}
if(s.contains("ORDER BY date DESC")){long date=Long.parseLong(s.split("date<")[1].split(" ")[0]),id=Long.parseLong(s.split("mid<")[1].split("[)]")[0]);selected.removeIf(m->!(m.date<date || m.date==date&&m.id<id));selected.sort(java.util.Comparator.comparingInt((org.telegram.tgnet.TLRPC.Message m)->m.date).thenComparingInt(m->m.id).reversed());if(selected.size()>64)selected=new java.util.ArrayList<>(selected.subList(0,64));}
return new SQLiteCursor(selected);}}""")
    put('org.telegram.SQLite','SQLiteCursor',"""public class SQLiteCursor {java.util.ArrayList<org.telegram.tgnet.TLRPC.Message> rows;int index=-1;public SQLiteCursor(java.util.ArrayList<org.telegram.tgnet.TLRPC.Message> r){rows=new java.util.ArrayList<>(r);}public boolean next(){return ++index<Math.min(256,rows.size());}public int intValue(int c){return c==2?rows.get(index).date:rows.get(index).id;}public org.telegram.tgnet.NativeByteBuffer byteBufferValue(int c){return new org.telegram.tgnet.NativeByteBuffer(rows.get(index));}public void dispose(){}}""")
    for name in ['JgFilterRules','JgFiltering','JgFilteredMentions']:
        put('org.telegram.messenger',name,(JAVA/'messenger'/f'{name}.java').read_text().split('\n',1)[1])
    messenger('Check','''import org.telegram.tgnet.TLRPC;public class Check {
static void ok(boolean b){if(!b)throw new AssertionError();}
static TLRPC.Peer user(long id){TLRPC.Peer p=new TLRPC.Peer();p.user_id=id;return p;}
static MessageObject message(int account,long sender){TLRPC.TL_message m=new TLRPC.TL_message();m.id=55;m.dialog_id=-7;m.peer_id=new TLRPC.Peer();m.peer_id.channel_id=7;m.from_id=user(sender);return new MessageObject(account,m,false,false);}
static void rule(int a,String s){JgFiltering.change(a,s,true);DispatchQueue.drain();}
public static void main(String[]args){
UserConfig.getInstance(1).user=200;
JgFiltering.load(0);JgFiltering.load(1);ok(!JgFiltering.ready(0));
final boolean[] presented={false};JgFiltering.afterLoaded(0,()->presented[0]=true,null);ok(!presented[0]);DispatchQueue.drain();ok(presented[0]&&JgFiltering.ready(0));
MessageObject m=message(0,9);rule(0,"G|u9");ok(JgFiltering.hidden(m));ok(!JgFiltering.hidden(message(1,9)));
ok(!JgFiltering.policy(0).hidden("c9","c7"));ok(!JgFiltering.policy(0).hidden("g9","c7"));
rule(0,"E|c7|u9");ok(!JgFiltering.hidden(m));ok(JgFiltering.policy(0).hidden("u9","c8"));
rule(0,"L|g7|u10");ok(JgFiltering.policy(0).hidden("u10","g7"));ok(!JgFiltering.policy(0).hidden("u10","c7"));
JgFiltering.change(0,"E|c7|u9",false);DispatchQueue.drain();
// Cold startup, unknown sender, whole-dialog precedence, and slots six/seven.
ok(JgFiltering.notificationSuppressed(message(6,9)));
UserConfig.getInstance(5).user=500;UserConfig.getInstance(6).user=600;
JgFiltering.load(5);JgFiltering.load(6);DispatchQueue.drain();
rule(5,"G|u9");ok(JgFiltering.notificationSuppressed(message(5,9)));
ok(!JgFiltering.notificationSuppressed(message(6,9)));
MessageObject unknown=message(0,0);unknown.fcm=true;unknown.messageOwner.from_id=unknown.messageOwner.peer_id;
ok(JgFiltering.notificationSuppressed(unknown));ok(!JgFiltering.notificationSuppressed(message(0,10)));
rule(6,"C|c7");ok(JgFiltering.notificationSuppressed(message(6,10)));
ok(JgFiltering.policy(6).eventHidden("u10","c7",true));
rule(6,"E|c7|u9");ok(JgFiltering.notificationSuppressed(message(6,9)));
ok(!JgFiltering.canHidePeer(0,"u100"));ok(JgFiltering.canHidePeer(0,"u9"));
ok(JgFiltering.quickRule(0,100,true)==null);
JgFiltering.toggle(6,"C|c7");JgFiltering.toggle(6,"C|c7");DispatchQueue.drain();ok(JgFiltering.chatHidden(6,-7));
rule(6,"G|u12");ok(JgFiltering.chatHidden(6,12));ok(!JgFiltering.chatHidden(5,12));
// Payload kind/expiry/edits do not change sender visibility; names are never consulted.
m.messageOwner.message="changed caption";Object format=new Object(),media=new Object();m.messageOwner.entities=format;m.messageOwner.media=media;
for(int kind=0;kind<8;kind++){ok(JgFiltering.hidden(m));ok(m.messageOwner.entities==format&&m.messageOwner.media==media&&m.messageOwner.message.equals("changed caption"));}
ok(!JgFiltering.hidden(message(0,10))); // same message ID, another author
TLRPC.TL_message post=new TLRPC.TL_message();post.post=true;post.peer_id=new TLRPC.Peer();post.peer_id.channel_id=91;
rule(0,"G|c91");ok(JgFiltering.hidden(0,post));
try{JgFiltering.policy(0).rules.add("G|u100");throw new AssertionError("mutable snapshot");}catch(UnsupportedOperationException expected){}

MessageObject visible=message(0,10);visible.replyMessageObject=m;ok(JgFiltering.hiddenReply(visible));ok(!JgFiltering.hidden(visible));
visible.messageOwner.fwd_from=new TLRPC.MessageFwdHeader();visible.messageOwner.fwd_from.from_name="user9";ok(!JgFiltering.hidden(visible));
visible.messageOwner.fwd_from.from_id=user(9);ok(JgFiltering.hidden(visible));visible.messageOwner.fwd_from=null;
visible.messageOwner.reply_to=new TLRPC.MessageReplyHeader();visible.messageOwner.reply_to.reply_from=new TLRPC.MessageFwdHeader();visible.messageOwner.reply_to.reply_from.from_id=user(9);visible.replyMessageObject=null;ok(JgFiltering.hiddenReply(visible));
rule(0,"C|c7");ok(JgFiltering.suppressed(visible));
java.util.ArrayList<TLRPC.Dialog> dialogs=new java.util.ArrayList<>();TLRPC.Dialog hidden=new TLRPC.Dialog();hidden.id=-7;TLRPC.Dialog shown=new TLRPC.Dialog();shown.id=-8;dialogs.add(hidden);dialogs.add(shown);
java.util.ArrayList<TLRPC.Dialog> projected=JgFiltering.dialogs(0,dialogs);ok(projected.size()==1&&projected.get(0)==shown&&dialogs.size()==2);ok(JgFiltering.dialogs(0,dialogs)==projected);
JgFiltering.invalidateDialogs(0);ok(JgFiltering.dialogs(0,dialogs)!=projected);
ok(!JgFiltering.hidden(visible)); // explicit open keeps content
JgFiltering.enabled(0,false);DispatchQueue.drain();ok(!JgFiltering.hidden(m));ok(!JgFiltering.chatHidden(0,-7));ok(JgFiltering.policy(0).rules.contains("G|u9"));
JgFiltering.enabled(0,true);DispatchQueue.drain();ok(JgFiltering.hidden(m));
// Simulate cold process preference reload rather than carrying the snapshot.
try{java.lang.reflect.Field f=JgFiltering.class.getDeclaredField("states");f.setAccessible(true);((java.util.concurrent.atomic.AtomicReferenceArray<?>)f.get(null)).set(0,null);java.lang.reflect.Field pending=JgFiltering.class.getDeclaredField("requested");pending.setAccessible(true);((java.util.concurrent.atomic.AtomicLongArray)pending.get(null)).set(0,0);}catch(Exception e){throw new AssertionError(e);}
JgFiltering.load(0);DispatchQueue.drain();ok(JgFiltering.hidden(m));
// Same account slot, different logged-in user cannot inherit another user's rules.
UserConfig.getInstance(0).user=300;ok(!JgFiltering.hidden(m));DispatchQueue.drain();ok(!JgFiltering.hidden(m));
UserConfig.getInstance(0).user=100;JgFiltering.load(0);DispatchQueue.drain();ok(JgFiltering.hidden(m));
// An outstanding write may persist for its owner but must not publish into a new login.
JgFiltering.change(0,"G|u11",true);UserConfig.getInstance(0).user=400;DispatchQueue.drain();ok(!JgFiltering.policy(0).rules.contains("G|u11"));
UserConfig.getInstance(0).user=100;JgFiltering.load(0);DispatchQueue.drain();ok(JgFiltering.policy(0).rules.contains("G|u11"));
FakePrefs.fail=true;JgFiltering.change(0,"G|u12",true);DispatchQueue.drain();ok(!JgFiltering.policy(0).rules.contains("G|u12"));FakePrefs.fail=false;
// Mixed membership events keep other participants, without the hidden actor/name.
m.messageOwner.action=new TLRPC.TL_messageActionChatAddUser();m.messageOwner.action.users.add(9L);m.messageOwner.action.users.add(10L);
ok(JgFiltering.hidden(m));m.messageOwner.from_id=user(10);ok(!JgFiltering.hidden(m));String safe=JgFiltering.serviceText(m);ok(safe.contains("user10")&&!safe.contains("user9"));
m.messageOwner.action.users.set(1,11L);ok(JgFiltering.hidden(m));
MessageObject preview=JgFiltering.preview(visible);ok(preview!=visible&&preview.messageOwner!=visible.messageOwner&&preview.messageOwner.fwd_from==null&&preview.messageOwner.from_id==null);
// Strict mentions: no unknown/hidden badge, safe navigation, account and policy isolation.
JgFiltering.change(0,"C|c7",false);DispatchQueue.drain();
ok(JgFiltering.policy(0).filtersSenders("c7"));
org.telegram.SQLite.SQLiteDatabase db=MessagesStorage.getInstance(0).db;
m.messageOwner.action=null;m.messageOwner.from_id=user(9);m.messageOwner.id=10;
MessageObject allowed=message(0,12);allowed.messageOwner.id=20;
db.rows.add(m.messageOwner);db.rows.add(allowed.messageOwner);
ok(JgFilteredMentions.get(0,-7,0,2).count==0);DispatchQueue.drain();
JgFilteredMentions.Result mr=JgFilteredMentions.get(0,-7,0,2);ok(mr.count==1&&mr.nextId==20);
int queries=db.queries;for(int frame=0;frame<1000;frame++)ok(JgFilteredMentions.get(0,-7,0,2)==mr);ok(db.queries==queries&&DispatchQueue.tasks.isEmpty());
ok(db.sql.contains("m.mention=1 AND m.read_state IN(0, 1)")&&db.sql.endsWith("LIMIT 256"));System.out.println("SQL_BASIC:"+db.sql);
// Repeated tags by a hidden author never produce a visible mention or navigation target.
db.rows.clear();for(int i=0;i<300;i++){MessageObject spam=message(0,9);spam.messageOwner.id=1000+i;db.rows.add(spam.messageOwner);}
ok(JgFilteredMentions.get(0,-7,0,300).count==1);DispatchQueue.drain();ok(JgFilteredMentions.get(0,-7,0,300).count==0&&JgFilteredMentions.get(0,-7,0,300).nextId==0);
// Same server count with a new top message invalidates the snapshot.
TLRPC.Dialog nativeDialog=new TLRPC.Dialog();nativeDialog.top_message=301;MessagesController.getInstance(0).dialogs_dict.put(-7L,nativeDialog);
db.rows.clear();db.rows.add(allowed.messageOwner);ok(JgFilteredMentions.get(0,-7,0,300).count==0);DispatchQueue.drain();ok(JgFilteredMentions.get(0,-7,0,300).count==1);
// Unread projection scans beyond a full page of hidden senders, preserving raw totals.
db.rows.clear();for(int i=1;i<=600;i++){MessageObject x=message(0,9);x.messageOwner.id=i;db.rows.add(x.messageOwner);}
allowed.messageOwner.id=601;db.rows.add(allowed.messageOwner);
ok(JgFilteredMentions.unread(0,-7,0,601).count==0);DispatchQueue.drain();
ok(JgFilteredMentions.unread(0,-7,0,601).count==1);
MessageObject moreHidden=message(0,9);moreHidden.messageOwner.id=602;db.rows.add(moreHidden.messageOwner);
ok(JgFilteredMentions.unread(0,-7,0,602).count==1);DispatchQueue.drain();ok(JgFilteredMentions.unread(0,-7,0,602).count==1);
// Reactions count the actor, not the author of my message.
allowed.messageOwner.reactions=new TLRPC.MessageReactions();TLRPC.MessagePeerReaction reaction=new TLRPC.MessagePeerReaction();reaction.unread=true;reaction.peer_id=user(9);allowed.messageOwner.reactions.recent_reactions.add(reaction);
ok(JgFilteredMentions.reactions(0,-7,0,1).count==0);DispatchQueue.drain();ok(JgFilteredMentions.reactions(0,-7,0,1).count==0);
reaction.peer_id=user(12);nativeDialog.top_message++;
JgFilteredMentions.reactions(0,-7,0,1);DispatchQueue.drain();ok(JgFilteredMentions.reactions(0,-7,0,1).count==1);
rule(0,"C|c7");ok(JgFilteredMentions.unread(0,-7,0,601).count==0);ok(JgFilteredMentions.get(0,-7,0,300).count==0);JgFiltering.change(0,"C|c7",false);DispatchQueue.drain();
// Preview walks past 130 hidden messages and returns a real predecessor without modifying the source.
db.rows.clear();for(int i=2;i<=131;i++){MessageObject x=message(0,9);x.messageOwner.id=i;x.messageOwner.date=i;db.rows.add(x.messageOwner);}
MessageObject prior=message(0,12);prior.messageOwner.id=1;prior.messageOwner.date=1;prior.messageOwner.message="visible predecessor";db.rows.add(prior.messageOwner);
MessageObject last=message(0,9);last.messageOwner.id=131;last.messageOwner.date=131;
ok(JgFilteredMentions.preview(0,-7,last)==null);DispatchQueue.drain();MessageObject previewResult=JgFilteredMentions.preview(0,-7,last);ok(previewResult!=null&&previewResult.getId()==1&&last.getId()==131);
// Scoped exceptions can leave no active sender rule in a chat; native count then remains intact.
JgFilterRules only=new JgFilterRules(true,new java.util.HashSet<>(java.util.Arrays.asList("G|u9","E|c7|u9")));
ok(!only.filtersSenders("c7")&&only.filtersSenders("g7"));
ok(!new JgFilterRules(false,only.rules).filtersSenders("g7"));
JgFiltering.enabled(0,false);DispatchQueue.drain();ok(JgFilteredMentions.get(0,-7,0,300).count==300);
JgFiltering.enabled(0,true);DispatchQueue.drain();
JgFilteredMentions.get(0,-7,42,1);DispatchQueue.drain();ok(db.sql.contains("messages_topics")&&db.sql.contains("topic_id = 42"));System.out.println("SQL_TOPIC:"+db.sql);
JgFilteredMentions.get(0,-7,0,3);UserConfig.getInstance(0).user=999;DispatchQueue.drain();ok(JgFilteredMentions.get(0,-7,0,3).count==0);DispatchQueue.drain();ok(JgFilteredMentions.get(0,-7,0,3).count==3);
UserConfig.getInstance(0).user=100;JgFiltering.load(0);DispatchQueue.drain();
rule(0,"C|c90");rule(0,"C|u91");rule(0,"G|u92");rule(1,"C|c90");
ok(!JgFiltering.canHideDialog(0,100));ok(JgFiltering.canHideDialog(0,-90));
ok(!JgFiltering.canHideDialog(0,0x4000000000000001L));
JgFiltering.restoreChats(0);DispatchQueue.drain();
ok(!JgFiltering.chatHidden(0,-90)&&JgFiltering.policy(0).rules.contains("G|u92"));
ok(JgFiltering.policy(1).rules.contains("C|c90"));
JgFiltering.load(0);DispatchQueue.drain();ok(!JgFiltering.chatHidden(0,-90));
// Execute the actual notification pruning method against mixed visible/hidden batches.
NotificationsController nc=NotificationsController.getInstance(0);
MessageObject blocked=message(0,9),kept=message(0,12),group=message(0,12);group.messageOwner.dialog_id=-88;group.messageOwner.peer_id.channel_id=88;
rule(0,"C|c88");
nc.pushMessages.add(blocked);nc.pushMessages.add(kept);nc.pushMessages.add(group);nc.delayedPushMessages.addAll(nc.pushMessages);
SparseArray<MessageObject> batch=new SparseArray<>();batch.put(1,blocked);batch.put(2,kept);nc.pushMessagesDict.put(-7,batch);
nc.fcmRandomMessagesDict.put(42,blocked);nc.fcmRandomMessagesDict.put(43,kept);
nc.wearNotificationsIds.put(-88,88);nc.wearNotificationsIds.put(-7,7);nc.lastWearNotifiedMessageId.put(-88,55);
NotificationsController.StoryNotification story=new NotificationsController.StoryNotification(9);nc.storyPushMessages.add(story);nc.storyPushMessagesDict.put(9,story);
nc.jgPruneNotifications();ok(nc.pushMessages.size()==1&&nc.pushMessages.get(0)==kept);ok(nc.delayedPushMessages.size()==1);
ok(batch.size()==1&&nc.fcmRandomMessagesDict.size()==1);ok(nc.storyPushMessages.isEmpty()&&nc.storyPushMessagesDict.size()==0);
ok(nc.notificationManager.cancelled.contains(88)&&!nc.notificationManager.cancelled.contains(7));
JgFiltering.restoreAll(0);DispatchQueue.drain();nc.jgPruneNotifications();ok(nc.pushMessages.size()==1);ok(JgFiltering.policy(0).rules.isEmpty());ok(!JgFiltering.policy(1).rules.isEmpty());
JgFiltering.enabled(6,false);DispatchQueue.drain();JgFiltering.toggle(6,"G|u77");DispatchQueue.drain();ok(JgFiltering.policy(6).enabled&&JgFiltering.chatHidden(6,77));
System.out.println("PASS production notification pruning: pending/dictionary/story/child cleanup, preserve other sender, no replay on restore");
System.out.println("PASS strict mentions: repeated hidden tags, visible target, bounded rows, cached frames, topic, exception, toggle, login race");
System.out.println("PASS filtering production policy/store: rules, typed peers, captions, forwards/replies, mixed events, account/user isolation, reload, failed writes, no UI preferences I/O");
}}''')
    sources=[str(p) for p in d.rglob('*.java')]
    subprocess.run(['javac','-encoding','UTF-8','-d',str(d/'out')]+sources,check=True)
    result=subprocess.run(['java','-cp',str(d/'out'),'org.telegram.messenger.Check'],check=False,capture_output=True,text=True)
    if result.returncode:
        print(result.stdout,result.stderr)
        # Keep failing fixture line available in the traceback without retaining payload files.
        lines=(d/'org/telegram/messenger/Check.java').read_text().splitlines()
        import re
        for number in re.findall(r'Check.java:(\d+)',result.stderr):
            print(number,lines[int(number)-1])
        result.check_returncode()
    queries={line.split(':',1)[0]:line.split(':',1)[1] for line in result.stdout.splitlines() if line.startswith('SQL_')}
    print('\n'.join(line for line in result.stdout.splitlines() if not line.startswith('SQL_')))

# Check actual native owner placement; these are source checks, not device UI tests.
chat=(JAVA/'ui/ChatActivity.java').read_text()
assert chat.index('if (org.telegram.messenger.JgFiltering.hidden(obj)) continue;',chat.index('int messageId = obj.getId();',chat.index('private void didReceivedNotification_messagesDidLoad'))) > chat.index('maxMessageId[loadIndex] = Math.min',chat.index('private void didReceivedNotification_messagesDidLoad'))
assert 'maxMessageId[0] == Integer.MAX_VALUE ? 0 : maxMessageId[0]' in chat
assert 'jgFilterPageBudget <= 0' in chat and 'if (allHidden) jgFilterPageBudget--' in chat
for f,markers in {
 'ui/Cells/ChatMessageCell.java':['JgFiltering.hiddenReply(messageObject)','replyImageReceiver.setImageBitmap((android.graphics.Bitmap)null)'],
 'ui/Adapters/DialogsSearchAdapter.java':['JgFiltering.suppressed(messageObjects.get(a))','JgFiltering.chatHidden(currentAccount,did)','jgForumOffset=req.add_offset+res.messages.size()','MessageObject lastMessage = jgGlobalSearchCursor'],
 'ui/DialogsActivity.java':['JgFiltering.dialogs(currentAccount,source)','jgFilterPicker'],
 'messenger/NotificationsController.java':['if (JgFiltering.notificationSuppressed(messageObject)) continue;','pushMessages.removeIf(JgFiltering::notificationSuppressed)'],
 'messenger/MediaDataController.java':['if (JgFiltering.suppressed(m)) continue;','searchResultMessages.isEmpty() && searchServerResultMessages.isEmpty()'],
}.items():
    text=(JAVA/f).read_text()
    for marker in markers:assert marker in text,(f,marker)
for f in ['messenger/JgDeletedCapture.java','messenger/JgDeletedMessagesStore.java','messenger/JgEditHistory.java','messenger/MessagesStorage.java']:
    assert 'JgFiltering' not in (JAVA/f).read_text(),f
print('PASS source wiring: native cursors before visibility, bounded history pages, notification/search/reply owners, capture/storage unaffected')

# Exercise the production SQL on real host SQLite; no Android/device claim.
import re
import sqlite3
source=(JAVA/'messenger/JgFilteredMentions.java').read_text()
# Execute the SQL actually emitted by production Java against real host SQLite.
with sqlite3.connect(':memory:') as db:
    for table in ['messages_v2','messages_topics']:
        db.execute(f'CREATE TABLE {table}(mid INTEGER, uid INTEGER, topic_id INTEGER, mention INTEGER, read_state INTEGER, data BLOB, out INTEGER DEFAULT 0)')
        order='uid,mid,read_state,out' if table=='messages_v2' else 'uid,topic_id,mid,read_state,out'
        db.execute(f'CREATE INDEX uid_mid_read_out_idx_{table} ON {table}({order})')
        cols='uid, mention, read_state' if table=='messages_v2' else 'uid, topic_id, mention, read_state'
        db.execute(f'CREATE INDEX unread_idx_{table} ON {table}({cols})')
        db.executemany(f'INSERT INTO {table}(mid,uid,topic_id,mention,read_state,data) VALUES(?,?,?,?,?,?)',[
            (i,-7,42,0,0,b'ordinary') for i in range(10000)])
        db.executemany(f'INSERT INTO {table}(mid,uid,topic_id,mention,read_state,data) VALUES(?,?,?,?,?,?)',[
            (10001,-7,42,1,0,b'unread'),(10002,-7,42,1,1,b'unread'),
            (10003,-7,42,1,2,b'read'),(10004,-7,42,1,3,b'read'),
            (10005,-8,42,1,0,b'other dialog'),(10006,-7,99,1,0,b'other topic')])
        scope='' if table=='messages_v2' else ' AND topic_id = 42'
        query=queries['SQL_BASIC' if table=='messages_v2' else 'SQL_TOPIC']
        rows=db.execute(query).fetchall()
        assert {r[0] for r in rows}==({10001,10002,10006} if not scope else {10001,10002})
        plan=str(db.execute('EXPLAIN QUERY PLAN '+query).fetchall())
        assert 'SEARCH' in plan and 'uid_mid_read_out_idx_' in plan and 'TEMP B-TREE' not in plan,plan
        db.executemany(f'INSERT INTO {table}(mid,uid,topic_id,mention,read_state,data) VALUES(?,?,?,?,?,?)',[(20000+i,-7,42,1,0,b'spam') for i in range(1000)])
        assert len(db.execute(query).fetchall())==256
assert 'markMessageAsMention' not in source and 'sendRequest' not in source
cell=(JAVA/'ui/Cells/ChatMessageCell.java').read_text()
block=cell.split('if (org.telegram.messenger.JgFiltering.hiddenReply(messageObject)) {',1)[1].split('} else {',1)[0]
assert 'replyNameLayout=null; replyTextLayout=null;' in block and 'namesOffset+=' not in block
print('PASS strict display source and production SQLite query: indexed/bounded, dialog/topic/read-state isolation, no quote gap/read requests')
