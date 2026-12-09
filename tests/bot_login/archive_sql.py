"""Execute production archive SQL with SQLite; not an Android/device test."""
from pathlib import Path
import sqlite3,re,tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgBotHistory.java').read_text()
statements=re.findall(r'db\.execSQL\("([^"]+)"',s)
create=[q for q in statements if q.startswith('CREATE ')]
insert=next(q for q in statements if q.startswith('INSERT OR IGNORE INTO dialogs'))
update=next(q for q in statements if q.startswith('UPDATE dialogs SET account_id=?,last_message_id'))
search=re.search(r'db.rawQuery\("(SELECT d.peer_id[^"]+)"',s).group(1)
with tempfile.TemporaryDirectory() as tmp:
 def open_bot(bot):
  db=sqlite3.connect(str(Path(tmp)/f'{bot}.sqlite'))
  for q in create:db.execute(q)
  return db
 def record(db,mid,date,peer=44,text=b'original'):
  if db.execute('INSERT OR IGNORE INTO messages VALUES(?,?,?,?,?)',(peer,mid,date,text,'updates')).rowcount==0:return False
  db.execute(insert,(0,100,peer,'user' if peer>0 else 'group',str(peer),'',mid,date,123456,date,'updates'))
  db.execute(update,(0,mid,date,date,peer,date,date,mid));return True
 a=open_bot(100);b=open_bot(200)
 assert record(a,2,20);assert record(a,1,10)
 assert not record(a,2,999,text=b'changed')
 assert record(a,2,30,peer=-44)
 assert a.execute('SELECT last_message_id,last_message_date,first_observed_at FROM dialogs WHERE peer_id=44').fetchone()==(2,20,123456)
 assert a.execute('SELECT raw FROM messages WHERE peer_id=44 AND mid=2').fetchone()[0]==b'original'
 assert b.execute('SELECT COUNT(*) FROM messages').fetchone()[0]==0
 a.execute("UPDATE dialogs SET display_name='Алиса',search_key='алиса alice' WHERE peer_id=44")
 assert len(a.execute(search,(0,0,0,'алиса','Алиса',0)).fetchall())==1
 assert len(a.execute(search,(1,1,1,'44','44',0)).fetchall())==1
 assert len(a.execute(search,(2,2,2,'44','44',0)).fetchall())==1
 a.commit();a.close();a=open_bot(100)
 assert a.execute('SELECT COUNT(*) FROM messages').fetchone()[0]==3
 # A failed import is atomic, including the dialog index.
 try:
  a.execute('BEGIN');record(a,99,99,peer=999);raise ValueError('corrupt archive row')
 except ValueError:a.rollback()
 assert a.execute('SELECT COUNT(*) FROM messages WHERE peer_id=999').fetchone()[0]==0
 assert a.execute('SELECT COUNT(*) FROM dialogs WHERE peer_id=999').fetchone()[0]==0
 for n in range(1,1501):record(a,n,100+n,peer=500)
 q=re.search(r'db.rawQuery\("(SELECT peer_id,mid,raw FROM messages WHERE [^"]+)"',s).group(1)
 cursor=(-2**63,-2**31);seen=[]
 while True:
  page=a.execute(q,(cursor[0],cursor[0],cursor[0],cursor[1])).fetchall()
  if not page:break
  assert len(page)<=200
  seen.extend((r[0],r[1]) for r in page);cursor=page[-1][:2]
 assert len(seen)==1503 and len(set(seen))==1503
 a.execute('INSERT INTO removed VALUES(44,2)')
 assert (44,2) not in [(r[0],r[1]) for r in a.execute(q,(-2**63,-2**63,-2**63,-2**31)).fetchall()]
 a.execute('INSERT INTO removed_dialogs VALUES(-44)')
 assert not a.execute(search,(2,2,2,'','',0)).fetchall()
 print('PASS archive SQL: bot/peer isolation, replay dedup, insert-only import, dates, Unicode search, filters, restart, transaction rollback and 200-row restoration')
 plan=a.execute('EXPLAIN QUERY PLAN '+q,(-2**63,-2**63,-2**63,-2**31)).fetchall()
 assert 'SEARCH' in str(plan) and 'TEMP B-TREE' not in str(plan)
 print('Query plan:',plan)
# Guard every local production construction of the two user-only methods.
mc=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java').read_text()
assert 'if (jgBotAccount() || (threadMessageId' in mc
for name in ['migrateDialogs','checkLastDialogMessage','loadPinnedDialogs','resetDialogs']:
 block=mc[mc.index('void '+name+'('):]
 assert 'if (jgBotAccount())' in block[:600]
assert 'if (jgBotAccount())' in mc[mc.index('public void loadDialogs(final int folderId, int offset, int count, boolean fromCache, Runnable'):][:180]
chat=(root/'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
assert 'startLoadFromDate != 0 && org.telegram.messenger.JgBotHistory.botId(currentAccount) == 0' in chat
assert 'getUpdates' not in s and 'sendRequest' not in s
print('PASS source routing: bot history/dialog/reset/migration/date paths remain local; no competing polling')
