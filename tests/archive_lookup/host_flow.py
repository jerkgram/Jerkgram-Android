"""Production reply coordinator with deterministic queues/owners (no device/network claim)."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
src=root/'TMessagesProj/src/main/java/org/telegram/messenger'
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 def put(pkg,name,s):
  p=d/pkg.replace('.','/')/(name+'.java');p.parent.mkdir(parents=True,exist_ok=True);p.write_text('package '+pkg+';\n'+s)
 def m(name,s):put('org.telegram.messenger',name,s)
 put('android.util','SparseArray','''public class SparseArray<T> {java.util.TreeMap<Integer,T> map=new java.util.TreeMap<>();public T get(int k){return map.get(k);}public void put(int k,T v){map.put(k,v);}}''')
 put('androidx.collection','LongSparseArray','''public class LongSparseArray<T> {java.util.TreeMap<Long,T> map=new java.util.TreeMap<>();public boolean isEmpty(){return map.isEmpty();}public int size(){return map.size();}public long keyAt(int i){return new java.util.ArrayList<>(map.keySet()).get(i);}public T valueAt(int i){return new java.util.ArrayList<>(map.values()).get(i);}public void put(long k,T v){map.put(k,v);}}''')
 put('androidx.annotation','NonNull','public @interface NonNull {}')
 put('org.telegram.tgnet','TLRPC','''public class TLRPC {
 public static class Peer {public long user_id;}public static class TL_peerUser extends Peer {}
 public static class Message {public int id,date;public long dialog_id,random_id;public boolean out;public Object media;public Peer from_id,peer_id;public Reply reply_to;}
 public static class Reply {public int reply_to_msg_id;public long reply_to_random_id;}
 public static class TL_messageEmpty extends Message {}public static class TL_messageMediaEmpty {}
 }''')
 m('MessageObject','''import org.telegram.tgnet.TLRPC;public class MessageObject {public int currentAccount;public boolean jgDeleted,jgRecovered,attachPathExists,mediaExists;public MessageObject replyMessageObject;public TLRPC.Message messageOwner;public MessageObject(int a,TLRPC.Message m,boolean x,boolean y){currentAccount=a;messageOwner=m;}public int getId(){return messageOwner.id;}public long getDialogId(){return messageOwner.dialog_id;}public int getReplyMsgId(){return messageOwner.reply_to==null?0:messageOwner.reply_to.reply_to_msg_id;}public void applyTimestampsHighlightForReplyMsg(){}}''')
 m('UserConfig','''public class UserConfig {static UserConfig[] all={new UserConfig(),new UserConfig()};public long user=1;public static UserConfig getInstance(int a){return all[a];}public long getClientUserId(){return user;}}''')
 m('JgSettingsStore','public class JgSettingsStore {public static boolean on=true;public static boolean deletedMessagesEnabled(int a){return on;}}')
 m('DialogObject','public class DialogObject {public static boolean isEncryptedDialog(long d){return d>0&&(d&0x4000000000000000L)!=0;}}')
 m('DispatchQueue','''public class DispatchQueue {java.util.ArrayDeque<Runnable> jobs=new java.util.ArrayDeque<>();public void postRunnable(Runnable r){jobs.add(r);}public void flush(){while(!jobs.isEmpty())jobs.remove().run();}}''')
 m('AndroidUtilities','public class AndroidUtilities {public static DispatchQueue ui=new DispatchQueue();public static void runOnUIThread(Runnable r){ui.postRunnable(r);}}')
 m('FileLog','public class FileLog {public static void e(String s,Exception e){throw new AssertionError(s,e);}}')
 m('JgLog','public class JgLog {public static void d(String s){}public static void w(String s){throw new AssertionError(s);}}')
 m('NotificationCenter','public class NotificationCenter {public static int replyMessagesDidLoad;public static NotificationCenter getInstance(int a){return new NotificationCenter();}public void postNotificationName(int n,Object...o){}}')
 m('JgDeletedCapture','''import org.telegram.tgnet.TLRPC;public class JgDeletedCapture {public static TLRPC.Message deserializeSnapshot(byte[] raw){return new TLRPC.Message();}public static TLRPC.Peer peerForDialog(int a,long d){return new TLRPC.Peer();}}''')
 m('JgDeletedMessagesStore','''import java.util.*;import org.telegram.tgnet.TLRPC;public class JgDeletedMessagesStore {
 public static class Ghost {public TLRPC.Message message;public String filePath;public boolean mediaExists(){return false;}}
 public static class DeletedMessage {public int messageId,date;public long dialogId,senderId;public boolean out;public byte[] raw=new byte[1];public Ghost ghostMedia;}
 static JgDeletedMessagesStore[] all={new JgDeletedMessagesStore(),new JgDeletedMessagesStore()};public static JgDeletedMessagesStore getInstance(int a){return all[a];}
 DispatchQueue queue=new DispatchQueue();public DispatchQueue getQueue(){return queue;}long generation;public long getMediaGeneration(){return generation;}
 ArrayList<DeletedMessage> rows=new ArrayList<>();Set<Integer> requested;int queries;
 public ArrayList<DeletedMessage> getMessagesByIds(long d,Collection<Integer> ids){queries++;requested=new HashSet<>(ids);ArrayList<DeletedMessage> result=new ArrayList<>();for(DeletedMessage r:rows)if(r.dialogId==d&&ids.contains(r.messageId))result.add(r);return result;}
 public DeletedMessage getSecretReply(long d,long r){return null;}
 }''')
 put('org.telegram.ui','ChatActivity','''import java.util.*;import org.telegram.messenger.*;public class ChatActivity {public boolean isFinished;public int account,updates;public long dialog=77;public android.util.SparseArray<MessageObject> messages=new android.util.SparseArray<>();public int getCurrentAccount(){return account;}public long getDialogId(){return dialog;}public android.util.SparseArray<MessageObject> getMessagesDict(){return messages;}public void updateVisibleRows(){updates++;}public ArrayList<Integer> jgGetDependByReplyTarget(int id){return new ArrayList<>(Arrays.asList(5,6));}public ArrayList<Integer> getReplyMessageOwners(int id){return null;}}''')
 m('JgRecoveredReplies',(src/'JgRecoveredReplies.java').read_text().split('\n',1)[1])
 m('Check','''import java.util.*;import org.telegram.tgnet.TLRPC;import org.telegram.ui.ChatActivity;
 public class Check {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static MessageObject owner(ChatActivity c,int mid,int reply){TLRPC.Message m=new TLRPC.Message();m.id=mid;m.dialog_id=c.dialog;m.reply_to=new TLRPC.Reply();m.reply_to.reply_to_msg_id=reply;MessageObject o=new MessageObject(c.account,m,false,false);c.messages.put(mid,o);return o;}
 static void row(int a,long d,int mid){JgDeletedMessagesStore.DeletedMessage r=new JgDeletedMessagesStore.DeletedMessage();r.dialogId=d;r.messageId=mid;JgDeletedMessagesStore.getInstance(a).rows.add(r);}
 static void flush(int a){JgDeletedMessagesStore.getInstance(a).queue.flush();AndroidUtilities.ui.flush();}
 public static void main(String[] args){
 row(0,77,10);row(1,77,10);row(0,88,10);ChatActivity c=new ChatActivity();MessageObject x=owner(c,5,10),y=owner(c,6,10);
 JgRecoveredReplies.onMessagesLoaded(c,new ArrayList<>(Arrays.asList(x,y)));flush(0);
 check(x.replyMessageObject!=null&&x.replyMessageObject==y.replyMessageObject&&c.updates==1);
 check(JgDeletedMessagesStore.getInstance(0).requested.equals(new HashSet<>(Arrays.asList(10))));
 ChatActivity other=new ChatActivity();other.account=1;MessageObject z=owner(other,5,10);check(JgRecoveredReplies.recoverReply(other,z,10));flush(1);check(z.replyMessageObject.currentAccount==1);
 // Reload identical IDs: no global dedup survives the old owner.
 x=owner(c,5,10);check(JgRecoveredReplies.recoverReply(c,x,10));flush(0);check(x.replyMessageObject!=null);
 // Callback with edited/replaced owner must not apply to a different reply or list generation.
 x=owner(c,5,10);JgRecoveredReplies.recoverReply(c,x,10);JgDeletedMessagesStore.getInstance(0).queue.flush();x.messageOwner.reply_to.reply_to_msg_id=99;AndroidUtilities.ui.flush();check(x.replyMessageObject==null);
 x=owner(c,5,10);JgRecoveredReplies.recoverReply(c,x,10);JgDeletedMessagesStore.getInstance(0).queue.flush();y=owner(c,5,10);AndroidUtilities.ui.flush();check(y.replyMessageObject==null);
 // Session, archive clear, settings and closed chat invalidate queued callbacks.
 for(int reason=0;reason<4;reason++){x=owner(c,5,10);JgRecoveredReplies.recoverReply(c,x,10);JgDeletedMessagesStore.getInstance(0).queue.flush();if(reason==0)UserConfig.getInstance(0).user++;if(reason==1)JgDeletedMessagesStore.getInstance(0).generation++;if(reason==2)JgSettingsStore.on=false;if(reason==3)c.isFinished=true;AndroidUtilities.ui.flush();check(x.replyMessageObject==null);JgSettingsStore.on=true;c.isFinished=false;}
 // Native reply wins a race; missing snapshot remains retryable.
 x=owner(c,5,10);JgRecoveredReplies.recoverReply(c,x,10);x.replyMessageObject=z;flush(0);check(x.replyMessageObject==z);
 x=owner(c,5,20);JgRecoveredReplies.recoverReply(c,x,20);flush(0);check(x.replyMessageObject==null);row(0,77,20);JgRecoveredReplies.recoverReply(c,x,20);flush(0);check(x.replyMessageObject!=null);
 x=owner(c,5,10);JgRecoveredReplies.onDeletedInOpenChat(c,10);flush(0);check(x.replyMessageObject!=null);
 System.out.println("PASS production recovery coordinator: bounded requested IDs, sharing, account isolation, reload, edited/replaced owner, logout, clear, OFF, closed chat, native race, retry, realtime");
 }}''')
 subprocess.run(['javac','-d',str(d),*[str(p) for p in d.rglob('*.java')]],check=True)
 subprocess.run(['java','-cp',str(d),'org.telegram.messenger.Check'],check=True)
