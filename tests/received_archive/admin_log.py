"""Execute admin-log snapshot path before synthetic UI IDs; no network or device claim."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedCapture.java').read_text()
a=s.index('    public static void captureAdminLog(');b=s.index('    private static int textLen',a)
method=s[a:b]
code='''import java.util.*;
class TLRPC {
 static class Peer {long channel_id;}
 static class Message {int id;String text;Peer peer_id;}
 static class TL_messageEmpty extends Message {}
 static class TL_channelAdminLogEventActionDeleteMessage {Message message;}
 static class TL_channelAdminLogEvent {Object action;}
 static class TL_channels_adminLogResults {ArrayList<TL_channelAdminLogEvent> events=new ArrayList<>();}
}
class JgSettingsStore {static boolean enabled=true;static boolean deletedMessagesEnabled(int a){return enabled;}}
class Queue {ArrayList<Runnable> jobs=new ArrayList<>();void postRunnable(Runnable r){jobs.add(r);}void drain(){while(!jobs.isEmpty())jobs.remove(0).run();}}
class AndroidUtilities {static Queue ui=new Queue();static void runOnUIThread(Runnable r){ui.postRunnable(r);}}
class NotificationCenter {static int jgDeletedMediaReady=1,count;static NotificationCenter getInstance(int a){return new NotificationCenter();}void postNotificationName(int e,Object... args){count++;}}
class JgGhostMediaCache {static void clear(int a){}}
class JgDeletedMessagesStore {
 static JgDeletedMessagesStore[] stores={new JgDeletedMessagesStore(),new JgDeletedMessagesStore()};
 static JgDeletedMessagesStore getInstance(int a){return stores[a];}Queue q=new Queue();long generation;
 Queue getQueue(){return q;}long getMediaGeneration(){return generation;}
 Map<String,String> rows=new HashMap<>();
 void addCaptured(ArrayList<AdminLog.CapturedMessage> items){for(var i:items){String key=i.dialogId+":"+i.messageId;i.alreadyStored=rows.containsKey(key)&&rows.get(key)!=null;if(!i.alreadyStored)rows.put(key,i.text);}}
}
public class AdminLog {
 static class CapturedMessage {long dialogId;int messageId;String text;boolean alreadyStored;}
 static CapturedMessage fromMessage(long d,TLRPC.Message m){CapturedMessage c=new CapturedMessage();c.dialogId=d;c.messageId=m.id;c.text=m.text;return c;}
METHOD
 static void check(boolean b){if(!b)throw new AssertionError();}
 static TLRPC.Message add(TLRPC.TL_channels_adminLogResults r,int id,long channel){TLRPC.Message m=new TLRPC.Message();m.id=id;m.text="original";m.peer_id=new TLRPC.Peer();m.peer_id.channel_id=channel;var e=new TLRPC.TL_channelAdminLogEvent();var a=new TLRPC.TL_channelAdminLogEventActionDeleteMessage();a.message=m;e.action=a;r.events.add(e);return m;}
 public static void main(String[] args){
 var result=new TLRPC.TL_channels_adminLogResults();var m=add(result,5,42);add(result,5,43);add(result,-1,42);
 var store=JgDeletedMessagesStore.getInstance(0);store.rows.put("-42:5",null);
 captureAdminLog(0,42,result);m.id=999;m.text="synthetic";store.q.drain();AndroidUtilities.ui.drain();
 check("original".equals(store.rows.get("-42:5")));check(store.rows.size()==1&&NotificationCenter.count==1);
 check(JgDeletedMessagesStore.getInstance(1).rows.isEmpty());
 m.id=5;m.text="original";captureAdminLog(0,42,result);store.q.drain();AndroidUtilities.ui.drain();check(NotificationCenter.count==1&&store.rows.size()==1);
 JgSettingsStore.enabled=false;captureAdminLog(1,42,result);check(JgDeletedMessagesStore.getInstance(1).q.jobs.isEmpty());
 JgSettingsStore.enabled=true;captureAdminLog(1,42,result);var other=JgDeletedMessagesStore.getInstance(1);other.q.drain();other.generation++;AndroidUtilities.ui.drain();check(NotificationCenter.count==1);
 System.out.println("PASS admin-log repair: original IDs, placeholder upgrade, duplicate, peer/account isolation, OFF, clear-generation guard");
 }
}
'''.replace('METHOD',method)
ui=(root/'TMessagesProj/src/main/java/org/telegram/ui/ChannelAdminLogActivity.java').read_text()
assert ui.count('JgDeletedCapture.captureAdminLog(currentAccount, currentChat.id, res)')==2
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'AdminLog.java';p.write_text(code)
 subprocess.run(['javac',str(p)],check=True);subprocess.run(['java','-cp',d,'AdminLog'],check=True)
