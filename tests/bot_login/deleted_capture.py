"""Bot/auto-delete dispatch and production cold-row SQL; no device/server simulation."""
from pathlib import Path
import re, sqlite3, subprocess, tempfile
root = Path(__file__).resolve().parents[2]
mc = (root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java').read_text()
start = mc.index('            if (mode == ChatActivity.MODE_DEFAULT && taskId == 0\n')
end = mc.index('            JgLog.i(', start)
branch = mc[start:end]
assert end < mc.index('getMessagesStorage().markMessagesAsDeleted', start)
folder = Path(tempfile.mkdtemp(prefix='jg-bot-delete-'))
java = '''import java.util.*;
public class CaptureDispatch {
static class ChatActivity { static final int MODE_DEFAULT=0; }
static class DialogObject { static boolean isEncryptedDialog(long id){return (id & 0x4000000000000000L)!=0 && (id & 0x8000000000000000L)==0;} }
static class JgDeletedCapture {
 static String route; static int account; static long dialog; static ArrayList<Integer> ids;
 static void captureRemote(int a,long d,ArrayList<Integer> m){route="database";account=a;dialog=d;ids=m;}
 static void capture(int a,long d,ArrayList<Integer> m,boolean s){route="stock";account=a;dialog=d;ids=m;}
}
boolean bot; int currentAccount=2; boolean jgBotAccount(){return bot;}
void capture(int mode,long taskId,long dialogId,ArrayList<Integer> messages,boolean cacheOnly){boolean scheduled=mode==1;
''' + branch + '''}
public static void main(String[]args){var owner=new CaptureDispatch();var ids=new ArrayList<Integer>();ids.add(17);
for(boolean bot:new boolean[]{false,true})for(int mode:new int[]{0,1,2,3})for(long retry:new long[]{0,1})
for(boolean cacheOnly:new boolean[]{false,true})for(long dialog:new long[]{99,-99,0x4000000000000063L}){
 owner.bot=bot;owner.capture(mode,retry,dialog,ids,cacheOnly);
 String expected=mode==0&&retry==0&&(bot||cacheOnly&&!DialogObject.isEncryptedDialog(dialog))?"database":"stock";
 if(!expected.equals(JgDeletedCapture.route)||JgDeletedCapture.account!=2||JgDeletedCapture.dialog!=dialog||JgDeletedCapture.ids!=ids)throw new AssertionError();
}
System.out.println("PASS production delete dispatch: bot and regular auto-delete cold snapshots; user/scheduled/retry/secret routes; owning account/dialog/IDs");}}
'''
(folder/'CaptureDispatch.java').write_text(java)
subprocess.run(['javac','-d',str(folder),str(folder/'CaptureDispatch.java')],check=True)
subprocess.run(['java','-cp',str(folder),'CaptureDispatch'],check=True)
source=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedCapture.java').read_text()
queries=re.findall(r'"(SELECT mid, uid, data FROM messages_v2 WHERE mid IN\(%s\)[^"]+)"',source)
assert len(queries)==2
# Same message ID in other accounts and channels must never supply the bot snapshot.
for account in range(4):
 db=sqlite3.connect(folder/f'account{account}.db')
 db.execute('CREATE TABLE messages_v2(mid INTEGER,uid INTEGER,data BLOB,is_channel INTEGER)')
 payload=f'account{account}:full serialized media/entities/reply'.encode()
 db.executemany('INSERT INTO messages_v2 VALUES(?,?,?,?)',[(17,-99,payload,1),(17,-100,b'foreign-channel',1),(17,77,b'private',0)])
 db.commit();db.close();db=sqlite3.connect(folder/f'account{account}.db')
 # FIFO: cold read runs before native delete; persisted snapshot survives native row removal.
 row=db.execute(queries[0] % ('17',-99)).fetchall()
 assert row==[(17,-99,payload)]
 db.execute('DELETE FROM messages_v2 WHERE uid=-99 AND mid=17');db.commit()
 assert row[0][2]==payload and not db.execute(queries[0] % ('17',-99)).fetchall()
 assert db.execute(queries[1] % '17').fetchall()==[(17,77,b'private')]
 db.close()
print('PASS production capture SQL: cold restart, exact dialog/account, regular vs channel IDs, snapshot bytes survive native deletion')
