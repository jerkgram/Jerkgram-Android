"""Run the production cutoff SQL against separate account DBs and real cache gaps."""
from pathlib import Path
import sqlite3,re
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgReceivedMessages.java').read_text()
query=re.search(r'queryFinalized\("(SELECT r.data,r.path FROM jg_received_messages r[^"\n]+)"',s)[1]
for owner in (1,2):
 db=sqlite3.connect(':memory:')
 db.execute('CREATE TABLE jg_received_messages(uid INTEGER,mid INTEGER,data BLOB,path TEXT,PRIMARY KEY(uid,mid))')
 db.execute('CREATE TABLE messages_v2(uid INTEGER,mid INTEGER,data BLOB,PRIMARY KEY(uid,mid))')
 db.executemany('INSERT INTO jg_received_messages VALUES(?,?,?,?)', [(-9,1,f'{owner}:text'.encode(),''),(-9,2,b'voice','/voice'),(-9,3,b'newer',''),(-10,1,b'other peer','')])
 db.execute('INSERT INTO messages_v2 VALUES(-9,2,?)',(b'voice',))
 assert db.execute(query,(-9,2)).fetchall()==[(f'{owner}:text'.encode(),'')]
 # Cache was cleaned before server deletion: both originals are still discoverable.
 db.execute('DELETE FROM messages_v2')
 assert db.execute(query,(-9,2)).fetchall()==[(f'{owner}:text'.encode(),''),(b'voice','/voice')]
 assert db.execute(query,(-9,0)).fetchall()==[]
 plan=db.execute('EXPLAIN QUERY PLAN '+query,(-9,2)).fetchall()
 assert sum('USING INDEX' in str(row) or 'USING COVERING INDEX' in str(row) for row in plan)>=2
ms=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java').read_text()
a=ms.index('private ArrayList<Long> markMessagesAsDeletedInternal(long channelId, int mid, boolean deleteFiles)')
b=ms.index('public ArrayList<Long> markMessagesAsDeleted(long channelId, int mid,',a)
cut=ms[a:b]
assert cut.index('JgReceivedMessages.archiveCutoff')<cut.index('DELETE FROM messages_v2')
assert '!deleteFiles && !jgCaptureHistory' in cut
assert 'if (jgCaptureHistory && !DialogObject.isEncryptedDialog(did))' in cut
assert 'if (deleteFiles || DialogObject.isEncryptedDialog(did))' in cut
print('PASS cutoff SQL: text/voice, cache gaps, boundary, peer/account isolation, indexed lookups; capture independent of file deletion')

mc=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java').read_text()
a=mc.index('if (clearHistoryMessagesFinal != null)')
b=mc.index('if (updateMask != 0)',a)
assert 'long did = key;' in mc[a:b] and 'long did = -key;' not in mc[a:b]
a=mc.index('if (clearHistoryMessages != null)',b)
b=mc.index('if (tasks != null)',a)
assert 'markMessagesAsDeleted(-key, id, false, true)' in mc[a:b]
chat=(root/'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
a=chat.index('id == NotificationCenter.historyCleared')
b=chat.index('id == NotificationCenter.messagesDeleted',a)
assert 'jgKeepCutoff && obj.jgDeleted' in chat[a:b]
assert 'jgHandleDeletedInOpenChat(jgCutoffOriginals, false, 0)' in chat[a:b]
print('PASS range routing: negative dialog ID for UI, positive channel ID for storage, retained rows survive repeated cutoffs')
