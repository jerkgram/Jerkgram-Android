"""Execute the production enqueue wrappers across a slot-reuse race."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java').read_text()
def method(marker):
 a=s.index(marker);i=s.index('{',a)+1;depth=1
 while depth:
  depth+=(s[i]=='{')-(s[i]=='}');i+=1
 return s[a:i]
wrappers=method('    public void putUsersAndChats(List<TLRPC.User> users, List<TLRPC.Chat> chats, boolean withTransaction, boolean useQueue)')+method('    public void putMessages(ArrayList<TLRPC.Message> messages, boolean withTransaction, boolean useQueue, boolean doNotUpdateDialogDate, int downloadMask, boolean ifNoLastMessage, int mode, long threadMessageId)')
with tempfile.TemporaryDirectory() as temp:
 p=Path(temp)/'Test.java'
 p.write_text('''import java.util.*;
public class Test {
static class TLRPC {static class User {}static class Chat {}static class Message {}}
static class JgBotHistory {static long bot=100;static long botId(int account){return bot;}}
static class Queue {ArrayList<Runnable> jobs=new ArrayList<>();void postRunnable(Runnable r){jobs.add(r);}void drain(){for(Runnable r:jobs)r.run();jobs.clear();}}
Queue storageQueue=new Queue();int currentAccount=0;ArrayList<Long> owners=new ArrayList<>();
void putUsersAndChatsInternal(List<TLRPC.User> u,List<TLRPC.Chat> c,boolean tx,long bot){owners.add(bot);}
void putMessagesInternal(ArrayList<TLRPC.Message> m,boolean tx,boolean date,int mask,boolean noLast,int mode,long thread,long bot){owners.add(bot);}
'''+wrappers+'''
public static void main(String[]args){Test t=new Test();var messages=new ArrayList<TLRPC.Message>();messages.add(new TLRPC.Message());var users=new ArrayList<TLRPC.User>();users.add(new TLRPC.User());
t.putMessages(messages,true,true,false,0,false,0,0);t.putUsersAndChats(users,null,true,true);
JgBotHistory.bot=200;t.storageQueue.drain();if(!t.owners.equals(Arrays.asList(100L,100L)))throw new AssertionError(t.owners);
t.putMessages(messages,true,false,false,0,false,0,0);if(t.owners.get(2)!=200L)throw new AssertionError();
JgBotHistory.bot=0;t.putUsersAndChats(users,null,true,true);JgBotHistory.bot=300;t.storageQueue.drain();if(t.owners.get(3)!=0L)throw new AssertionError();
System.out.println("PASS production enqueue wrappers: old bot survives slot reuse, new bot isolated, normal account cannot be relabeled as bot");}}
''')
 subprocess.run(['javac',str(p)],check=True)
 subprocess.run(['java','-cp',temp,'Test'],check=True)
