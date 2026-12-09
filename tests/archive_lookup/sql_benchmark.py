"""SQLite fixture, not Android latency. Compare the old full-dialog read to keyed batches."""
from pathlib import Path
import argparse,json,sqlite3,statistics,time,tempfile,re,platform
root=Path(__file__).resolve().parents[2]
source=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
start=source.index('db.execSQL("CREATE TABLE IF NOT EXISTS deleted_messages ("')
expr=source[start:source.index(');',start)]
expr=re.sub(r'//[^\n]*','',expr)
schema=''.join(json.loads(x) for x in re.findall(r'"(?:[^"\\]|\\.)*"',expr))
index=re.search(r'db.execSQL\("(CREATE UNIQUE INDEX IF NOT EXISTS idx_jg_dm_dialog_msg[^\"]+)"\)',source)[1]
assert 'new StringBuilder("dialog_id = ? AND message_id IN (")' in source
assert 'start += 64' in source and 'String.valueOf(count)' in source
old='SELECT * FROM deleted_messages WHERE dialog_id = ? ORDER BY deleted_at DESC'
def keyed(count):return 'SELECT * FROM deleted_messages WHERE dialog_id = ? AND message_id IN ('+','.join('?' for _ in range(count))+') LIMIT '+str(count)
parser=argparse.ArgumentParser();parser.add_argument('--output');args=parser.parse_args()
report={'scope':'Host SQLite synthetic fixture; warm queries + Python cursor materialization; no Android FPS/RAM/battery claim','sqlite':sqlite3.sqlite_version,'platform':platform.platform(),'cases':[]}
with tempfile.TemporaryDirectory() as tmp:
 for size in (10000,100000):
  db=sqlite3.connect(Path(tmp)/f'{size}.db');db.execute(schema);db.execute(index)
  db.executemany('INSERT INTO deleted_messages(dialog_id,message_id,raw,deleted_at,text) VALUES(?,?,?,?,?)',((77,i,b'x'*512,i,'fixture') for i in range(1,size+1)))
  db.execute('INSERT INTO deleted_messages(dialog_id,message_id,raw,deleted_at) VALUES(88,10,?,1)',(b'other dialog',));db.commit()
  wanted=list(range(10,31));sql=keyed(len(wanted));params=[77]+wanted
  before_plan=[r[3] for r in db.execute('EXPLAIN QUERY PLAN '+old,[77])];after_plan=[r[3] for r in db.execute('EXPLAIN QUERY PLAN '+sql,params)]
  assert any('idx_jg_dm_dialog_msg' in p for p in after_plan) and not any('TEMP B-TREE' in p for p in after_plan)
  assert len(db.execute(sql,params).fetchall())==len(wanted)
  samples={'before':[],'after':[]}
  # Alternate order to avoid always giving the second query a cache advantage.
  for run in range(10):
   for name in (('before','after') if run%2==0 else ('after','before')):
    t=time.perf_counter();rows=db.execute(old if name=='before' else sql,[77] if name=='before' else params).fetchall();elapsed=(time.perf_counter()-t)*1000
    assert len(rows)==(size if name=='before' else len(wanted))
    del rows  # Release the prior result outside the next query's timed interval.
    if run>=2:samples[name].append(elapsed)
  report['cases'].append(dict(rows=size,requested=len(wanted),db_bytes=(Path(tmp)/f'{size}.db').stat().st_size,before_plan=before_plan,after_plan=after_plan,samples_ms=samples,median_ms={k:statistics.median(v) for k,v in samples.items()}))
  # Persistent data, ID collisions, no deletion/migration, repeated batch selection.
  count=db.execute('SELECT count(*) FROM deleted_messages').fetchone()[0];db.close();db=sqlite3.connect(Path(tmp)/f'{size}.db')
  assert db.execute('SELECT count(*) FROM deleted_messages').fetchone()[0]==count
  assert db.execute('SELECT raw FROM deleted_messages WHERE dialog_id=88 AND message_id=10').fetchone()[0]==b'other dialog'
  for off in range(0,150,64):
   ids=list(range(off+1,min(150,off+64)+1));assert len(db.execute(keyed(len(ids)),[77]+ids).fetchall())==len(ids)
  db.close()
if args.output:Path(args.output).write_text(json.dumps(report,indent=2)+'\n')
for c in report['cases']:print(c['rows'],c['median_ms'],c['after_plan'])
print('PASS indexed SQL: scoped IDs, bounded batches, untouched rows, restart; raw samples recorded')
