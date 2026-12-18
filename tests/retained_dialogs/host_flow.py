#!/usr/bin/env python3
"""Production restore coordinator with deterministic queues, plus native SQLite retention."""
from pathlib import Path
import re
import sqlite3
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
java = root / 'TMessagesProj/src/main/java/org/telegram/messenger'
controller = (java / 'MessagesController.java').read_text()
start = controller.index('    private void jgRestoreArchivedDialog(')
end = controller.index('\n    protected void checkLastDialogMessage', start)
method = controller[start:end]
harness = r'''
import java.util.*;
class Queue { ArrayDeque<Runnable> tasks = new ArrayDeque<>(); void postRunnable(Runnable r){tasks.add(r);} void drain(){while(!tasks.isEmpty())tasks.remove().run();} }
class TLRPC {static class Dialog{long id=7;int top_message,last_message_date;} static class Message{}}
class JgSettingsStore {static boolean enabled=true;static boolean deletedMessagesEnabled(int a){return enabled;}}
class AndroidUtilities {static Queue ui=new Queue();static void runOnUIThread(Runnable r){ui.postRunnable(r);}}
class JgDeletedMessagesStore {
 static class DeletedMessage{int date=100;}
 static JgDeletedMessagesStore instance=new JgDeletedMessagesStore(); Queue queue=new Queue(); DeletedMessage row=new DeletedMessage(); boolean fail; long generation; long getMediaGeneration(){return generation;}
 static JgDeletedMessagesStore getInstance(int a){return instance;} Queue getQueue(){return queue;}
 DeletedMessage getLastMessageForDialog(long d){if(fail)throw new IllegalStateException();return row;}
}
class JgGhostMedia {TLRPC.Message message=new TLRPC.Message();static JgGhostMedia prepare(int a,JgDeletedMessagesStore.DeletedMessage r){return new JgGhostMedia();}}
class MessageObject {boolean jgDeleted;MessageObject(int a,TLRPC.Message m,boolean b,boolean c){}}
class FileLog {static void e(String s,Exception e){}}
class NotificationCenter {static int dialogsNeedReload;void postNotificationName(int n){}}
class Config {long owner=5;long getClientUserId(){return owner;}}
class Storage {Queue queue=new Queue();Queue getStorageQueue(){return queue;}}
public class RetainedCheck {
 int currentAccount,deleted; Config config=new Config(); Storage storage=new Storage();
 HashMap<Long,TLRPC.Dialog> dialogs_dict=new HashMap<>();HashMap<Long,ArrayList<MessageObject>> dialogMessage=new HashMap<>();
 Config getUserConfig(){return config;} Storage getMessagesStorage(){return storage;} NotificationCenter getNotificationCenter(){return new NotificationCenter();}
 void deleteDialog(long d,int mode){if(mode!=3)throw new AssertionError();deleted++;dialogs_dict.remove(d);}
 void sortDialogs(Object ignored){}
 METHOD
 static void check(boolean value){if(!value)throw new AssertionError();}
 static RetainedCheck setup(){JgSettingsStore.enabled=true;JgDeletedMessagesStore.instance=new JgDeletedMessagesStore();AndroidUtilities.ui=new Queue();RetainedCheck t=new RetainedCheck();t.dialogs_dict.put(7L,new TLRPC.Dialog());return t;}
 void begin(){jgRestoreArchivedDialog(dialogs_dict.get(7L),true);storage.queue.drain();JgDeletedMessagesStore.instance.queue.drain();}
 public static void main(String[] args){
  RetainedCheck t=setup();t.begin();AndroidUtilities.ui.drain();check(t.deleted==0&&t.dialogMessage.get(7L).get(0).jgDeleted&&t.dialogs_dict.get(7L).last_message_date==100);
  t=setup();JgDeletedMessagesStore.instance.row=null;t.begin();AndroidUtilities.ui.drain();check(t.deleted==1);
  t=setup();JgDeletedMessagesStore.instance.fail=true;t.begin();AndroidUtilities.ui.drain();check(t.deleted==0&&t.dialogs_dict.size()==1);
  t=setup();t.begin();t.dialogs_dict.clear();AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty()&&t.dialogs_dict.isEmpty());
  t=setup();t.begin();t.config.owner++;AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty());
  t=setup();t.begin();JgDeletedMessagesStore.instance.generation++;AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty());
  t=setup();t.begin();t.dialogs_dict.get(7L).top_message=9;AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty());
  t=setup();t.begin();t.dialogs_dict.put(7L,new TLRPC.Dialog());AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty());
  t=setup();t.begin();JgSettingsStore.enabled=false;AndroidUtilities.ui.drain();check(t.dialogMessage.isEmpty());
  t=setup();JgSettingsStore.enabled=false;t.begin();AndroidUtilities.ui.drain();check(t.deleted==1);
  t=setup();JgDeletedMessagesStore.instance.row=null;t.jgRestoreArchivedDialog(t.dialogs_dict.get(7L),false);t.storage.queue.drain();JgDeletedMessagesStore.instance.queue.drain();AndroidUtilities.ui.drain();check(t.deleted==0);
  System.out.println("PASS production coordinator: retained/empty/error, explicit delete, logout, new message, replaced dialog, OFF, cache reload");
 }
}
'''.replace('METHOD', method)
with tempfile.TemporaryDirectory() as td:
    path = Path(td)
    (path / 'RetainedCheck.java').write_text(harness)
    subprocess.run(['javac', str(path / 'RetainedCheck.java')], check=True)
    subprocess.run(['java', '-cp', td, 'RetainedCheck'], check=True)
    storage = (java / 'MessagesStorage.java').read_text()
    flush = storage.split('public void jgClearRetainedSecretUnread(', 1)[1].split('public void jgArchiveSecretHistory(', 1)[0]
    sql = re.findall(r'database.executeFast\("([^"]+)" \+ did\)', flush)
    assert len(sql) == 2
    dbfile = path / 'account.sqlite'
    db = sqlite3.connect(dbfile)
    db.executescript('CREATE TABLE dialogs(did INTEGER PRIMARY KEY,unread_count INTEGER); CREATE TABLE messages_v2(uid INTEGER,mid INTEGER,read_state INTEGER,data BLOB,PRIMARY KEY(uid,mid)); CREATE TABLE randoms_v2(uid INTEGER,mid INTEGER,random_id INTEGER);')
    did = (1 << 62) | 17
    db.executemany('INSERT INTO dialogs VALUES(?,2)', [(did,), (did+1,)])
    db.executemany('INSERT INTO messages_v2 VALUES(?,-10,2,?)', [(did,b'voice'), (did+1,b'other')])
    db.execute('INSERT INTO randoms_v2 VALUES(?,-10,123)', (did,))
    for _ in range(2):
        for query in sql:
            db.execute(query+str(did))
    db.commit(); db.close(); db=sqlite3.connect(dbfile)
    assert db.execute('SELECT data,read_state FROM messages_v2 WHERE uid=?',(did,)).fetchone()==(b'voice',3)
    assert db.execute('SELECT read_state FROM messages_v2 WHERE uid=?',(did+1,)).fetchone()==(2,)
    assert db.execute('SELECT unread_count FROM dialogs WHERE did=?',(did,)).fetchone()==(0,)
    assert db.execute('SELECT random_id FROM randoms_v2').fetchone()==(123,)
    db.close()
print('PASS native flush SQL: repeat, reopen, payload/reply map preserved, dialog isolation, unread cleared')

# Ensure the remote gates do not disable user-initiated deletion or falsify membership.
helper = (java / 'SecretChatHelper.java').read_text()
assert 'if (!retainHistory) getMessagesController().dialogMessage.remove' in helper
assert 'if (retainHistory)' in helper and 'jgClearRetainedSecretUnread(did)' in helper
remote = controller.rsplit('baseUpdate instanceof TL_update.TL_updateChannel)',1)[1].split('baseUpdate instanceof TL_update.TL_updateChatDefaultBannedRights',1)[0]
assert remote.count('if (!JgSettingsStore.deletedMessagesEnabled(currentAccount)) deleteDialog(dialog.id, 0);')==2
assert 'loadType == DIALOGS_LOAD_TYPE_CACHE && JgSettingsStore.deletedMessagesEnabled' in controller
assert 'fromCache && JgSettingsStore.deletedMessagesEnabled' in controller
print('PASS source wiring: remote group gates, cache loading, secret clear/discard, explicit delete path unchanged')

# Resolve static API names against the real fork, not a permissive host mock.
dialog_source = (java / 'DialogObject.java').read_text()
declared = set(re.findall(r'public static [\w<>\[\]]+ (\w+)\(', dialog_source))
for filename in ('MessagesController.java', 'MessagesStorage.java'):
    called = set(re.findall(r'DialogObject\.(\w+)\(', (java / filename).read_text()))
    assert not called - declared, (filename, called - declared)
print('PASS real DialogObject API resolution for controller and storage')
