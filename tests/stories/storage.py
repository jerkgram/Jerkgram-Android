from pathlib import Path
import sqlite3,tempfile,re
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgStoryArchive.java').read_text()
ddl=re.search(r'"(CREATE TABLE IF NOT EXISTS stories[^"\n]+)"',s)[1]
pending=re.search(r'"(SELECT peer,id,data,state,path,export[^"\n]+)"',s)[1]
base=Path(tempfile.mkdtemp())
for account in range(3):
 folder=base/str(account);folder.mkdir();p=folder/'archive.db';db=sqlite3.connect(p);db.execute(ddl)
 for peer in (10,20):db.execute('INSERT INTO stories(peer,id,data) VALUES(?,?,?)',(peer,1,f'{account}:{peer}:caption/entities/photo-video'.encode()))
 original=folder/'10_1.mp4';original.write_bytes(bytes(range(256))*10)
 db.execute('UPDATE stories SET state=1,path=? WHERE peer=10',(str(original),));db.commit();db.close()
 cache=folder/'cache';cache.mkdir();(cache/'transient').write_bytes(b'preview');(cache/'transient').unlink();cache.rmdir()
 db=sqlite3.connect(p);assert db.execute('SELECT state,path FROM stories WHERE peer=10').fetchone()==(1,str(original));assert original.read_bytes()==bytes(range(256))*10
 # Android rawQuery binds String[] as TEXT, even when the value looks numeric.
 assert db.execute(pending,('1',)).fetchone()[0]==20
 assert db.execute(pending,('0',)).fetchone() is None
 assert db.execute(pending,(1,)).fetchone()[0]==20
 for attempt in range(3):
  assert db.execute(pending,(1,)).fetchone()[0]==20
  db.execute('UPDATE stories SET attempts=attempts+1,state=2 WHERE peer=20')
 assert db.execute(pending,(1,)).fetchone() is None
 db.execute('UPDATE stories SET state=0,attempts=0,export=1 WHERE peer=20');assert db.execute(pending,(1,)).fetchone()[0]==20
 db.execute('UPDATE stories SET state=3,export=0 WHERE peer=20');assert db.execute(pending,(1,)).fetchone() is None
 assert db.execute('SELECT data FROM stories WHERE peer=10').fetchone()[0].startswith(f'{account}:10'.encode())
 # Explicit export must not be blocked by older automatic jobs with auto disabled.
 db.execute('UPDATE stories SET state=0,attempts=0,export=0')
 db.execute('UPDATE stories SET export=1 WHERE peer=20')
 assert db.execute(pending,(0,)).fetchone()[0]==20
 db.execute('UPDATE stories SET state=2,attempts=1 WHERE peer=20')
 assert db.execute(pending,(0,)).fetchone()[0]==20
 db.execute('UPDATE stories SET attempts=3 WHERE peer=20')
 assert db.execute(pending,(0,)).fetchone() is None
 db.close()
print('PASS production schema/queue SQL: restart, cache cleanup, distinct authors/accounts, bounded retries, manual retry and cancellation; synthetic metadata/file fixtures')
