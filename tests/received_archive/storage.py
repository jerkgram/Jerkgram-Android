"""Execute production receipt SQL on SQLite; no claims about Android/network runtime."""
from pathlib import Path
import re, sqlite3, tempfile
root = Path(__file__).resolve().parents[2]
source = (root/'TMessagesProj/src/main/java/org/telegram/messenger/JgReceivedMessages.java').read_text()
sql = re.search(r'"(INSERT OR REPLACE INTO jg_received_messages[^"\n]+)"', source)[1]
schema = re.search(r'executeFast\("(CREATE TABLE IF NOT EXISTS jg_received_messages[^"\n]+)"\)', source)[1]
with tempfile.TemporaryDirectory() as tmp:
 for account in range(2):
  path=Path(tmp)/f'{account}.db'
  db=sqlite3.connect(path);db.execute(schema)
  def put(did,mid,channel,stamp,payload):
   db.execute(sql,(did,mid,channel,stamp,payload,'/private/original',did,mid,stamp))
  for did,channel in [(-50,1),(-51,1),(70,0)]:
   for kind in ('text','photo','video','voice','audio','document','sticker','gif','caption+entities+reply'):
    put(did,12,channel,100,f'{account}:{did}:{kind}'.encode())
   put(did,12,channel,101,f'{account}:{did}:edited+entities+reply'.encode())
   put(did,12,channel,99,b'stale history')
  assert db.execute('SELECT count(*) FROM jg_received_messages').fetchone()[0]==3
  for i in range(20):put(-50,12,1,101,f'{account}:-50:edited+entities+reply'.encode())
  live=sql.replace('stamp>=?', '(stamp>? OR (stamp=? AND data=?))')
  db.execute(live,(-51,12,1,101,b'same-second edit','/private/original',-51,12,101,101,b'same-second edit'))
  assert db.execute('SELECT data FROM jg_received_messages WHERE uid=-51').fetchone()[0]==b'same-second edit'
  db.execute('CREATE TABLE messages_v2(mid INTEGER,uid INTEGER,data BLOB)')
  db.execute('INSERT INTO messages_v2 VALUES(12,-50,?)',(b'cache',))
  db.execute('DELETE FROM messages_v2');db.commit();db.close()
  db=sqlite3.connect(path)
  rows=db.execute('SELECT uid,data,path FROM jg_received_messages WHERE mid IN(12) AND uid=-50').fetchall()
  assert rows==[(-50,f'{account}:-50:edited+entities+reply'.encode(),'/private/original')]
  assert db.execute('SELECT uid FROM jg_received_messages WHERE mid IN(12) AND is_channel=0').fetchall()==[(70,)]
  db.close()
print('PASS receipt SQL: repeated receipt, stale page, edits, account/channel isolation, native cache removal and restart')
store=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
repair=re.search(r'db.execSQL\("(UPDATE deleted_messages SET content_never_loaded=1[^"\n]+)"\)',store)[1]
db=sqlite3.connect(':memory:');db.execute('CREATE TABLE deleted_messages(content_never_loaded INTEGER,text TEXT,sender_id INTEGER,msg_type TEXT,media_type TEXT)')
db.executemany('INSERT INTO deleted_messages VALUES(?,?,?,?,?)',[(0,None,0,'text',None),(0,'',0,'text',None),(0,None,7,'text',None),(0,None,0,'photo','photo')])
db.execute(repair);db.execute(repair)
assert db.execute('SELECT content_never_loaded FROM deleted_messages').fetchall()==[(1,),(0,),(0,),(0,)]
assert 'item.alreadyStored && !item.contentNeverLoaded' in store
assert 'values.put("content_never_loaded", item.contentNeverLoaded ? 1 : 0)' in store
mc=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java').read_text()
a=mc.index('public boolean processUpdateArray(')
assert mc.index('JgReceivedMessages.captureUpdates',a)<mc.index('JgDeletedCapture.captureRemote',a)
ms=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java').read_text()
for source in ('messages', 'messages.messages', 'dialogs.messages'):
 assert f'JgReceivedMessages.record(this, currentAccount, {source});' in ms
print('PASS legacy placeholder migration: idempotent, empty real message preserved; receipt-before-delete source wiring')
