# JG: actual production insertion/window methods. No Android scrolling/GPU claim.
from pathlib import Path
import subprocess,tempfile,sqlite3,random
root=Path(__file__).resolve().parents[2];src=root/'TMessagesProj/src/main/java/org/telegram'
ui=(src/'ui/ChatActivity.java').read_text();media=(src/'messenger/JgGhostMedia.java').read_text()
def block(s,marker):
 a=s.index(marker);i=s.index('{',a)+1;depth=1
 while depth:
  depth+=(s[i]=='{')-(s[i]=='}');i+=1
 return s[a:i]
old=subprocess.check_output(['git','show','4e7894dd:TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java'],cwd=root,text=True)
legacy=block(old,'    private void jgInsertTombstoneIntoLists(').replace('jgInsertTombstoneIntoLists','legacyInsert')
methods=''.join(block(ui,m) for m in ['    private void jgRemoveTombstoneFromLists(', '    private int jgDeleteLoadIndex(', '    private void jgInsertTombstoneIntoLists(','    private void jgInsertIntoDayList(','    private boolean jgTombstoneInOrder('])
window=block(media,'    public static final class Window')
entry_start=ui.index('        try {',ui.index('final long expectedGeneration) {'))
entry_end=ui.index('            boolean injected = false;',entry_start)
entry=ui[entry_start:entry_end].replace('return;', 'return false;').replace('JgGhostMedia.Window', 'Window')
row_start=ui.index('                if (tm.dialogId != snapshotDialogId)',entry_end)
row_end=ui.index('                injected |=',row_start)
row=ui[row_start:row_end]
accept='boolean accepts(long expectedDialogId,int expectedAccount,int loadIndexLocal,ArrayList<Tombstone> tombstones,boolean live,long expectedGeneration){'+entry+'for(Tombstone tm:tombstones){'+row+'return true;}return false;}catch(Exception e){throw new RuntimeException(e);}}'
d=Path(tempfile.mkdtemp(prefix='jg-ghost-identity-'))
(d/'Test.java').write_text('''import java.util.*;public class Test {
static class MessageObject {int id,dateKeyInt;long dialog=99;boolean isDateObject,jgDeleted;String dateKey="day";Owner messageOwner=new Owner();static class Owner{int date;}MessageObject(int i){id=i;}int getId(){return id;}long getDialogId(){return dialog;}}
boolean isFinished,currentChat;static class ChatObject {static boolean isChannel(boolean c){return c;}}int currentAccount=3;long jgHistoryGeneration=1;Object chatAdapter=new Object();Object[] messagesDict=new Object[2];boolean[] forwardEndReached={false,false};static class JgSettingsStore{static boolean enabled=true;static boolean deletedMessagesEnabled(int a){return enabled;}}static class JgLog{static void i(String s){}}static class Tombstone{long dialogId;int messageId;Tombstone(long d,int m){dialogId=d;messageId=m;}}long dialog_id=99,mergeDialogId=88;ArrayList<MessageObject> messages=new ArrayList<>();Map<String,ArrayList<MessageObject>> messagesByDays=new HashMap<>();Map<Integer,ArrayList<MessageObject>> messagesByDaysSorted=new HashMap<>();
'''+legacy+methods+window+accept+'''
static void check(boolean b){if(!b)throw new AssertionError();}static MessageObject m(int i){return new MessageObject(i);}static MessageObject header(int key,int date){MessageObject m=m(0);m.isDateObject=true;m.dateKeyInt=key;m.messageOwner.date=date;return m;}
void seed(){messages.clear();messagesByDays.clear();messagesByDaysSorted.clear();messages.add(header(1,200));messages.add(m(28500));messages.add(header(1,50));messages.add(m(27000));}
void checkIds(){int last=Integer.MAX_VALUE;for(MessageObject m:messages)if(m.getId()>0&&m.getDialogId()==99){check(m.getId()<last);last=m.getId();}}
void run(){
currentChat=false;check(jgDeleteLoadIndex(123)==-1&&jgDeleteLoadIndex(0)==0);currentChat=true;dialog_id=-4328334106L;mergeDialogId=0;check(jgDeleteLoadIndex(4328334106L)==0&&jgDeleteLoadIndex(999)==-1&&jgDeleteLoadIndex(0)==-1);mergeDialogId=-88;check(jgDeleteLoadIndex(0)==1);currentChat=false;dialog_id=99;mergeDialogId=88;System.out.println("PASS: actual notification router rejects foreign-channel IDs before lookup, handles current and migrated owner");
messages.add(m(100));messages.add(m(200));ArrayList<Tombstone> rows=new ArrayList<>();rows.add(new Tombstone(99,150));check(accepts(99,3,0,rows,false,1));check(!accepts(99,3,0,rows,false,0));check(!accepts(99,2,0,rows,false,1));check(!accepts(88,3,0,rows,false,1));check(!accepts(99,3,1,rows,false,1));rows.clear();rows.add(new Tombstone(99,250));check(!accepts(99,3,0,rows,false,1));check(accepts(99,3,0,rows,true,1));forwardEndReached[0]=true;check(accepts(99,3,0,rows,false,1));forwardEndReached[0]=false;JgSettingsStore.enabled=false;check(!accepts(99,3,0,rows,true,1));JgSettingsStore.enabled=true;System.out.println("PASS: production UI callback rejects stale generation/account/dialog/namespace/window and OFF; live/latest allowed");
MessageObject g=m(27371);g.jgDeleted=true;g.dateKeyInt=999;g.messageOwner.date=100;seed();legacyInsert(g,g.id);check(messages.indexOf(g)==0&&!jgTombstoneInOrder(g,0));for(int i=0;i<3;i++){jgRemoveTombstoneFromLists(g);legacyInsert(g,g.id);check(!jgTombstoneInOrder(g,messages.indexOf(g)));}System.out.println("REPRO v23: date header wins over mid; repeated normalization never fixes placement");
seed();jgInsertTombstoneIntoLists(g,g.id);check(messages.indexOf(g)==2&&jgTombstoneInOrder(g,2));for(int i=0;i<100;i++){jgRemoveTombstoneFromLists(g);jgInsertTombstoneIntoLists(g,g.id);check(messages.indexOf(g)==2&&jgTombstoneInOrder(g,2));}checkIds();System.out.println("PASS: same reproduction fixed; 100 repeat insertions preserve exact slot");
// ID wins even if a missing-content snapshot has a newer date than its neighbors.
seed();g.messageOwner.date=100000;jgInsertTombstoneIntoLists(g,g.id);checkIds();
Random random=new Random(42);for(int trial=0;trial<100;trial++){messages.clear();messagesByDays.clear();messagesByDaysSorted.clear();for(int id=1000;id>0;id-=10){messages.add(m(id));messages.add(header(random.nextInt(),random.nextInt(100000)));}ArrayList<Integer> ids=new ArrayList<>();for(int id=999;id>0;id-=10)ids.add(id);Collections.shuffle(ids,random);for(int id:ids){MessageObject ghost=m(id);ghost.jgDeleted=true;ghost.dateKeyInt=random.nextInt();ghost.messageOwner.date=random.nextInt(100000);jgInsertTombstoneIntoLists(ghost,id);checkIds();}for(int i=0;i<messages.size();i++)if(messages.get(i).jgDeleted)check(jgTombstoneInOrder(messages.get(i),i));}System.out.println("PASS: 100 shuffled batches / 10000 ghosts, arbitrary date keys/timestamps, descending IDs preserved");
ArrayList<MessageObject> mixed=new ArrayList<>();mixed.add(m(200));mixed.add(m(100));MessageObject foreign=m(1);foreign.dialog=88;mixed.add(foreign);Window w=new Window(mixed,99,false);check(w.oldestId()==100&&w.newestId()==200&&w.includes(150)&&!w.includes(99)&&!w.includes(201));Window tail=new Window(mixed,99,true);check(tail.includes(201)&&!tail.includes(99));Window previous=new Window(mixed,88,false);check(previous.oldestId()==1&&previous.newestId()==1&&!previous.includes(100));System.out.println("PASS: dialog-scoped min/max, history jump upper bound, latest-page tail, channel-local ID isolation");
messages.clear();messages.add(m(200));messages.add(header(999,100));MessageObject prior=m(1000);prior.dialog=88;messages.add(prior);MessageObject now=m(150);now.messageOwner.date=200;jgInsertTombstoneIntoLists(now,150);check(messages.indexOf(now)<messages.indexOf(prior));MessageObject oldGhost=m(1100);oldGhost.dialog=88;jgInsertTombstoneIntoLists(oldGhost,1100);check(messages.indexOf(oldGhost)>messages.indexOf(now)&&messages.indexOf(oldGhost)<messages.indexOf(prior));System.out.println("PASS: migrated chat keeps distinct ID namespaces in the same list");}
public static void main(String[] args){new Test().run();}}
''')
subprocess.run(['javac',str(d/'Test.java')],check=True);subprocess.run(['java','-cp',str(d),'Test'],check=True)
# Verify production reader/callback contract and actual SQLite composite identity.
store=(src/'messenger/JgDeletedMessagesStore.java').read_text()
assert 'message_id >= ? AND message_id <= ?' in store
assert 'getGhostMessagesForDialog(jgSnapshotDialogId, jgWindow)' in ui
assert 'MessageObject jgDeletedObject = jgDeletedLoadIndex >= 0 ? messagesDict[jgDeletedLoadIndex].get(msg_id) : null;' in ui
assert 'obj.getDialogId() != snapshotDialogId' in ui
assert 'jgHandleDeletedInOpenChat(jgDeletedObjects, scheduled, jgDeletedLoadIndex)' in ui
assert 'new JgDeletedCapture.CapturedMessage(snapshotDialogId, mid' in ui
assert 'final long jgSnapshotDialogId = did;' in ui
assert 'jgHistoryGeneration != expectedGeneration' in ui
assert 'tm.dialogId != snapshotDialogId' in ui
assert 'existing.getDialogId() != tm.dialogId || existing.getId() != tm.messageId' in ui
assert 'new JgGhostMedia.Window(messages,\n                    snapshotDialogId' in ui
assert 'jgInjectTombstonesOnUi(jgDialogId, jgAccount, jgLoadIndex, tombstones, false, jgGeneration)' in ui
conn=sqlite3.connect(':memory:');conn.execute('CREATE TABLE deleted_messages(dialog_id INT,message_id INT, UNIQUE(dialog_id,message_id))');conn.executemany('INSERT INTO deleted_messages VALUES(?,?)',[(99,100),(99,150),(99,200),(99,250),(88,1),(88,150)]);assert conn.execute('SELECT dialog_id,message_id FROM deleted_messages WHERE dialog_id=? AND message_id>=? AND message_id<=? ORDER BY message_id DESC',(99,100,200)).fetchall()==[(99,200),(99,150),(99,100)]
print('PASS: real SQLite composite key/range; production page-dialog, generation, current-window and identity guards present')
print('Harness:',d)
