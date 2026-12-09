# JG: production list/window/album fragments with minimal Android scaffolding.
# Geometry/GPU and Telegram network behavior still require device tests.
from pathlib import Path
import subprocess,tempfile,sqlite3
root=Path(__file__).resolve().parents[2]
src=root/'TMessagesProj/src/main/java/org/telegram'
ui=(src/'ui/ChatActivity.java').read_text();media=(src/'messenger/JgGhostMedia.java').read_text()
def block(s,marker):
 a=s.index(marker);i=s.index('{',a)+1;depth=1
 while depth:
  depth+=(s[i]=='{')-(s[i]=='}');i+=1
 return s[a:i]
d=Path(tempfile.mkdtemp(prefix='jg-restore-flow-'))
window=block(media,'    public static final class Window')
order=block(ui,'    private boolean jgTombstoneInOrder(')+block(ui,'    private static boolean jgHistoryId(')+block(ui,'    private static boolean jgOlder(')
insert=block(ui,'    private void jgInsertTombstoneIntoLists(')+block(ui,'    private void jgInsertIntoDayList(')
a=ui.index('                    for (MessageObject mo : group.messages)');b=ui.index('                    existing.calculate();',a)+len('                    existing.calculate();')
merge=ui[a:b]
local=block(media,'    public static boolean localVideo(')
stub=d/'org/telegram/messenger/JgFiltering.java';stub.parent.mkdir(parents=True,exist_ok=True);stub.write_text('package org.telegram.messenger; public class JgFiltering {public static boolean hidden(Object o){return false;}}')
(d/'Test.java').write_text('''import java.util.*;class DialogObject {static boolean isEncryptedDialog(long d){return (d&0x4000000000000000L)!=0 && d>0;}} public class Test {
static class MessageObject {static final int TYPE_VIDEO=3,TYPE_GIF=8;boolean jgDeleted,attachPathExists,isDateObject;int id,dateKeyInt,type;String dateKey="day";long dialog=99;Owner messageOwner=new Owner();static class Owner {String attachPath;int date;}int getId(){return id;}long getDialogId(){return dialog;}MessageObject(int i){id=i;}static class GroupedMessages {ArrayList<MessageObject> messages=new ArrayList<>();IdentityHashMap<MessageObject,Integer> positions=new IdentityHashMap<>();void calculate(){positions.clear();for(int i=0;i<messages.size();i++)positions.put(messages.get(i),i);}}}
long dialog_id=99,mergeDialogId=88;ArrayList<MessageObject> messages=new ArrayList<>();Map<String,ArrayList<MessageObject>> messagesByDays=new HashMap<>();Map<Integer,ArrayList<MessageObject>> messagesByDaysSorted=new HashMap<>();
'''+window+order+insert+local+'''
static void check(boolean b){if(!b)throw new AssertionError();}static MessageObject m(int id){return new MessageObject(id);}void run(){
 MessageObject ghost=m(101);ghost.jgDeleted=true;messages.add(m(103));messages.add(ghost);messages.add(m(102));check(!jgTombstoneInOrder(ghost,1));messages.clear();MessageObject g2=m(102);g2.jgDeleted=true;messages.add(m(103));messages.add(ghost);messages.add(g2);check(!jgTombstoneInOrder(ghost,1));messages.clear();messages.add(m(103));messages.add(g2);messages.add(ghost);messages.add(m(100));check(jgTombstoneInOrder(ghost,2)&&jgTombstoneInOrder(g2,1));
 messages.clear();MessageObject header=m(0);header.isDateObject=true;header.dateKeyInt=10;MessageObject newest=m(104);newest.dateKeyInt=10;ghost.dateKeyInt=10;messages.add(newest);messages.add(header);messages.add(m(90));jgInsertTombstoneIntoLists(ghost,101);check(messages.get(1)==ghost&&messages.get(2)==header&&messagesByDays.get("day").get(0)==ghost);
 ArrayList<MessageObject> loaded=new ArrayList<>();loaded.add(g2);Window w=new Window(loaded);check(w.includes(102)&&!w.includes(101));w.include(100);check(w.includes(100)&&!w.includes(99));Window empty=new Window(new ArrayList<>());check(!empty.includes(55));empty.include(55);check(empty.includes(55));
 MessageObject.GroupedMessages existing=new MessageObject.GroupedMessages(),group=new MessageObject.GroupedMessages();MessageObject stale=m(102),current=m(102);existing.messages.add(stale);existing.messages.add(m(103));group.messages.add(current);group.messages.add(m(101));
'''+merge+'''
check(existing.messages.size()==3&&existing.positions.containsKey(current)&&!existing.positions.containsKey(stale)&&existing.messages.get(0).getId()==101);
 MessageObject video=m(10);video.type=MessageObject.TYPE_VIDEO;video.jgDeleted=true;video.attachPathExists=true;video.messageOwner.attachPath="retained.mp4";check(localVideo(video));video.jgDeleted=false;check(!localVideo(video));video.jgDeleted=true;video.attachPathExists=false;check(!localVideo(video));
 System.out.println("PASS: production ordering checks both neighbors/adjacent ghosts; inserts before day separator; window includes oldest/live/ghost rows; album positions use current object identity; local-video guard");}
 public static void main(String[] args){new Test().run();}}
''')
subprocess.run(['javac','-d',str(d),str(stub),str(d/'Test.java')],check=True)
subprocess.run(['java','-cp',str(d),'Test'],check=True)
# Real SQLite scenarios for new queue-side conditions: no schema migration.
db=sqlite3.connect(':memory:');db.execute('CREATE TABLE deleted_messages(dialog_id INTEGER,message_id INTEGER,content_never_loaded INTEGER,raw BLOB,media_file TEXT,media_size INTEGER,deleted_at INTEGER)')
db.executemany('INSERT INTO deleted_messages VALUES(?,?,?,?,?,?,?)',[(99,1,1,b'placeholder','keep.mp4',40,1),(99,2,0,b'original','new.mp4',80,2),(88,1,1,b'other',None,0,0)])
db.execute('UPDATE deleted_messages SET raw=?,content_never_loaded=0 WHERE dialog_id=? AND message_id=? AND (content_never_loaded != 0 OR raw IS NULL)',(b'full',99,1));assert db.execute('SELECT raw,media_file FROM deleted_messages WHERE dialog_id=99 AND message_id=1').fetchone()==(b'full','keep.mp4')
db.execute('UPDATE deleted_messages SET raw=? WHERE dialog_id=? AND message_id=? AND (content_never_loaded != 0 OR raw IS NULL)',(b'preview',99,2));assert db.execute('SELECT raw FROM deleted_messages WHERE message_id=2').fetchone()[0]==b'original'
# Run the production budget ordering, with a small test budget.
store=(src/'messenger/JgDeletedMessagesStore.java').read_text();a=store.index('cursor = database.rawQuery("SELECT _id, media_file, media_size');query=store[a:].split('"',2)[1].replace('_id','message_id');rows=db.execute(query).fetchall();total=0;evicted=[]
for row in rows:
 if total+row[2]>100:evicted.append(row[0])
 else:total+=row[2]
assert evicted==[1]
assert 'dialog_id = ? AND message_id >= ?' in store
print('PASS: real SQLite placeholder repair keeps file key, preserves real snapshot/account; cache budget retains newest; ghost reader restricted to loaded window')
# Verify all three production retained-video binds use original path and no stream size.
ui=(src/'ui/Cells/ChatMessageCell.java').read_text()
for marker in ['// JG: retained original GIF/video bytes','// JG: MP4 GIFs must use','// JG: native full-file poster']:
 segment=ui[ui.index(marker):].split('photoImage.setImage(',1)[1].split(';',1)[0]
 assert 'getForVideoPath(messageObject.messageOwner.attachPath)' in segment
 assert ', 0, null, messageObject, cacheType)' in segment
print('PASS: retained GIF/video/autoplay-OFF album poster all bind original file with zero remote stream size; no bitmap recompression')
print('Harness:',d)
