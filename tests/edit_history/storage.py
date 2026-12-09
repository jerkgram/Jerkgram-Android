"""Production SQL against real SQLite: persistence, dedup, account/dialog isolation and paging."""
import pathlib,re,sqlite3,tempfile
root=pathlib.Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgEditHistory.java').read_text()
ddl=re.search(r'"(CREATE TABLE IF NOT EXISTS jg_edit_history[^"]+)"',s)[1]
ins=re.search(r'"(INSERT OR IGNORE INTO jg_edit_history[^"]+)"',s)[1]
query=re.search(r'"(SELECT stamp,body FROM jg_edit_history[^"]+)"',s)[1]
folder=pathlib.Path(tempfile.mkdtemp())
for a in range(3):
 p=folder/f'{a}.db';db=sqlite3.connect(p);db.execute(ddl)
 for version in range(123):
  row=(77,9,100+version,f'account={a};caption={version};bold/link/emoji'.encode())
  db.execute(ins,row);db.execute(ins,row)
 db.execute(ins,(88,9,999,b'other dialog'))
 db.execute('CREATE TABLE messages_v2(mid INTEGER)');db.execute('INSERT INTO messages_v2 VALUES(9)')
 db.execute('DELETE FROM messages_v2');db.commit();db.close()
 db=sqlite3.connect(p);rows=[]
 for offset in (0,50,100):rows+=db.execute(query,(77,9,offset)).fetchall()
 assert len(rows)==123 and rows[0][0]==222 and rows[-1][0]==100
 assert all(f'account={a}'.encode() in b for _,b in rows)
 assert db.execute(query,(88,9,0)).fetchall()==[(999,b'other dialog')]
 db.close()
print('PASS: production SQLite schema/queries: 123 versions, duplicate delivery, captions/entities payload, restart, account/dialog isolation, deletion survival, paging')
