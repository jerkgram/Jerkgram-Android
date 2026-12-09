"""Execute archive keyset query using SQLite, including tied timestamps and inserts."""
from pathlib import Path
import re, sqlite3, time
s=(Path(__file__).resolve().parents[2]/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
selection=re.search(r'String selection = before == null \? null : "([^"]+)"',s)[1]
index=re.search(r'db.execSQL\("(CREATE INDEX IF NOT EXISTS idx_jg_dm_archive_page[^"]+)"',s)[1]
db=sqlite3.connect(':memory:')
db.execute('CREATE TABLE deleted_messages(deleted_at INTEGER,dialog_id INTEGER,message_id INTEGER,body TEXT)')
db.executemany('INSERT INTO deleted_messages VALUES(?,?,?,?)',((i//3,-(i%7+1),i,'x'*100) for i in range(50000)))
db.execute(index)
order=' ORDER BY deleted_at DESC, dialog_id DESC, message_id DESC'
expected=db.execute('SELECT deleted_at,dialog_id,message_id FROM deleted_messages'+order).fetchall()
query='SELECT deleted_at,dialog_id,message_id FROM deleted_messages WHERE '+selection+order+' LIMIT 100'
seen=[];page=expected[:100];inserted=False;t=time.perf_counter()
while page:
 seen.extend(page);stamp,did,mid=page[-1]
 if not inserted:db.execute('INSERT INTO deleted_messages VALUES(999999,1,999999,?)',('new',));inserted=True
 page=db.execute(query,(stamp,stamp,stamp,did,stamp,did,mid)).fetchall()
assert seen==expected and len(set(seen))==50000
plan=db.execute('EXPLAIN QUERY PLAN '+query,(100,100,100,-1,100,-1,1)).fetchall()
assert any('SEARCH' in p[3] and 'idx_jg_dm_archive_page' in p[3] for p in plan),plan
assert not any('TEMP B-TREE' in p[3] for p in plan),plan
print('PASS 50k archive rows: bounded keyset pages, timestamp ties, concurrent newer insert, no duplicates/misses; indexed range, no temporary sort')
print('Host SQLite traversal (not phone benchmark): %.1f ms'%((time.perf_counter()-t)*1000))
print(plan)
