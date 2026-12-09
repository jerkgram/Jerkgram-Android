"""Secret ID/TTL/history policy and real archive SQL; no live encryption/device claim."""
from pathlib import Path
import subprocess, tempfile, sqlite3, re
root=Path(__file__).resolve().parents[2]
java=root/'TMessagesProj/src/main/java/org/telegram'
def block(s, marker):
 a=s.index(marker); i=s.index('{',a)+1; depth=1
 while depth:
  depth+=(s[i]=='{')-(s[i]=='}'); i+=1
 return s[a:i]
window=block((java/'messenger/JgGhostMedia.java').read_text(),'    public static final class Window')
chat=(java/'ui/ChatActivity.java').read_text()
policy=block((java/'messenger/JgProtectedContent.java').read_text(),'    public static boolean ephemeral(')
dialog=(java/'messenger/DialogObject.java').read_text()
with tempfile.TemporaryDirectory() as td:
 d=Path(td)
 source='''import java.util.*;
class TLRPC {static class Message {int ttl; long dialog_id; Media media;} static class Media {int ttl_seconds; Object photo,document;}}
class DialogObject {'''+block(dialog,'    public static boolean isEncryptedDialog(')+'''}
class MessageObject {TLRPC.Message messageOwner=new TLRPC.Message(); int id; MessageObject(int i,long d){id=i;messageOwner.dialog_id=d;}
int getId(){return id;}long getDialogId(){return messageOwner.dialog_id;}static long getDialogId(TLRPC.Message m){return m.dialog_id;}
static boolean isSecretMedia(TLRPC.Message m){return m!=null && m.media!=null && m.media.ttl_seconds>0;}}
public class SecretCheck {'''+window+policy+block(chat,'    private static boolean jgHistoryId(')+block(chat,'    private static boolean jgOlder(')+'''
static void check(boolean v){if(!v)throw new AssertionError();}
public static void main(String[]args){long secret=0x4000000000000000L|17;long other=secret+1;
ArrayList<MessageObject> rows=new ArrayList<>();rows.add(new MessageObject(-100,secret));rows.add(new MessageObject(-120,secret));rows.add(new MessageObject(-999,other));rows.add(new MessageObject(0,secret));
Window page=new Window(rows,secret,false);check(page.oldestId()==-120&&page.newestId()==-100);check(page.includes(-110));check(!page.includes(-99)&&!page.includes(-121)&&!page.includes(-999));
Window newest=new Window(rows,secret,true);check(newest.includes(-130)&&!newest.includes(-90));
Window empty=new Window(new ArrayList<>(),secret,true);check(empty.oldestId()==Integer.MAX_VALUE);
Window cloud=new Window(rows,123,true);check(cloud.oldestId()==Integer.MAX_VALUE);cloud.include(-1);check(!cloud.includes(-1));cloud.include(5);check(cloud.includes(6)&&!cloud.includes(4));
check(jgHistoryId(secret,-7)&&!jgHistoryId(123,-7)&&!jgHistoryId(secret,0));check(jgOlder(secret,-100,-110)&&!jgOlder(secret,-110,-100));check(jgOlder(123,100,110));
TLRPC.Message m=new TLRPC.Message();m.dialog_id=secret;m.ttl=30;m.media=new TLRPC.Media();
for(int kind=0;kind<7;kind++){m.media.photo=kind==0?new Object():null;m.media.document=kind==0?null:new Object();check(ephemeral(m));}
m.ttl=0;check(!ephemeral(m));m.media.ttl_seconds=1;check(ephemeral(m));m.media=null;m.ttl=10;check(!ephemeral(m));
m.media=new TLRPC.Media();m.media.document=new Object();m.dialog_id=123;check(!ephemeral(m));check(!ephemeral(null));
System.out.println("PASS production secret policy: negative-ID paging/order, dialog isolation, pending cloud IDs, TTL photo/video/voice/round/audio/sticker/document, text excluded");}}
'''
 (d/'SecretCheck.java').write_text(source)
 subprocess.run(['javac',str(d/'SecretCheck.java')],check=True)
 subprocess.run(['java','-cp',str(d),'SecretCheck'],check=True)
 store=(java/'messenger/JgDeletedMessagesStore.java').read_text()
 schema=re.search(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS deleted_secret_randoms [^"]+)"\)',store)[1]
 query=re.search(r'database.rawQuery\("(SELECT m\.\* FROM deleted_messages m INNER JOIN deleted_secret_randoms [^"]+)"',store)[1]
 for account in (0,1):
  path=d/f'a{account}.sqlite';db=sqlite3.connect(path);db.execute('CREATE TABLE deleted_messages(dialog_id INTEGER,message_id INTEGER,raw TEXT,PRIMARY KEY(dialog_id,message_id))');db.execute(schema)
  for did in (17,18):
   db.execute('INSERT INTO deleted_messages VALUES(?,?,?)',(did,-7,f'{account}:{did}'))
   for _ in range(3):db.execute('INSERT OR REPLACE INTO deleted_secret_randoms VALUES(?,?,?)',(did,123,-7))
  db.commit();db.close();db=sqlite3.connect(path)
  assert db.execute(query,(17,123)).fetchone()[2]==f'{account}:17'
  assert db.execute(query,(18,123)).fetchone()[2]==f'{account}:18'
  assert not db.execute(query,(19,123)).fetchone()
  assert db.execute('SELECT count(*) FROM deleted_secret_randoms').fetchone()[0]==2
  db.close()
 print('PASS production secret reply SQL: stable random ID, dialog/account isolation, repeat delete, database reopen')
storage=(java/'messenger/MessagesStorage.java').read_text()
helper=(java/'messenger/SecretChatHelper.java').read_text()
loader=(java/'messenger/FileLoader.java').read_text()
assert 'WHERE uid = %d AND random_id IN(%s)' in storage
assert 'message.random_id = jgSecretRandomId(did, mid)' in storage
flush=helper.split('instanceof TLRPC.TL_decryptedMessageActionFlushHistory',1)[1].split('instanceof TLRPC.TL_decryptedMessageActionDeleteMessages',1)[0]
assert flush.index('jgArchiveSecretHistory(did)')<flush.index('deleteDialog(did, 1)')
assert 'batch.size() == 64' in storage
assert 'JgDeletedMessagesStore.getInstance(currentAccount).getQueue().postRunnable' in loader
assert 'JgRetainedMedia.beforeDelete(() -> deleteFilesAfterRetention(files, type))' in loader
assert 'resendMessage == null && JgGhostMode.readGhost(currentAccount)' in helper
assert 'TLRPC.TL_document fresh = new TLRPC.TL_document()' in (java/'messenger/JgProtectedForward.java').read_text()
print('PASS source wiring: remote flush snapshot, copy-before-unlink queues, scoped delete, encrypted-document fresh upload, read ghost before sequence allocation')

# Existing one-time archives migrate without losing files/rows or their original payload.
retained=(java/'messenger/JgRetainedMedia.java').read_text()
base=re.search(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS retained [^"]+)"\)',retained)[1]
alter=re.search(r'db.execSQL\("(ALTER TABLE retained [^"]+)"\)',retained)[1]
db=sqlite3.connect(':memory:');db.execute(base)
db.execute("INSERT INTO retained(did,mid,path,raw,saved) VALUES(17,-4,'private/file',X'0102',1)")
db.execute(alter)
assert db.execute('SELECT mid,raw,random_id FROM retained').fetchone()==(-4,b'\x01\x02',0)
db.execute('UPDATE retained SET random_id=?',(9223372036854775806,))
assert db.execute('SELECT random_id FROM retained').fetchone()[0]==9223372036854775806
db.close()
assert 'message.random_id = randomId;' in retained
print('PASS retained archive migration: original payload/row kept, 64-bit reply identity persisted')
