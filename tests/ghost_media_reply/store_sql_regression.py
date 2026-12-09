"""Reproduce logs (13) using the actual production DDL/query against real SQLite, including upgrade data."""
from pathlib import Path
import json,re,sqlite3,tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
a=source.index('db.execSQL("CREATE TABLE IF NOT EXISTS deleted_messages ("')
b=source.index('db.execSQL("CREATE UNIQUE INDEX',a)
table=''.join(json.loads('"'+s+'"') for s in re.findall(r'"((?:[^"\\]|\\.)*)"',source[a:b]))
index=re.search(r'db.execSQL\("(CREATE INDEX IF NOT EXISTS idx_jg_dm_dialog_group[^"\n]+)"\)',source).group(1)
method=source[source.index('ArrayList<DeletedMessage> getMediaReplyMessages('):source.index('// JG: native full-completion')]
selection=re.search(r'database.query\("deleted_messages", null, "([^"]+)"',method).group(1)
assert '"message_id ASC", "11"' in method
folder=Path(tempfile.mkdtemp(prefix='jg-store-sql-'))
for account in range(4):
 path=folder/f'account{account}.db'
 db=sqlite3.connect(path)
 db.execute(table)
 db.execute('CREATE UNIQUE INDEX idx_jg_dm_dialog_msg ON deleted_messages(dialog_id, message_id)')
 # Existing native archive schema predates v29, with text, media, huge group IDs and separate dialogs.
 rows=[(100,7,0,b'text-a'+bytes([account])),(100,8,9223372036854700000,b'photo-a'),(100,9,9223372036854700000,b'video-a'),(200,8,9223372036854700000,b'other-dialog')]
 db.executemany('INSERT INTO deleted_messages(dialog_id,message_id,grouped_id,raw,deleted_at) VALUES(?,?,?,?,1)',rows)
 db.execute('PRAGMA user_version=7');db.commit()
 before=db.execute('SELECT dialog_id,message_id,grouped_id,raw FROM deleted_messages ORDER BY dialog_id,message_id').fetchall()
 db.close()
 # Exact v29 bug on unchanged persisted rows: failed index, no SQL deletion; records survive reopening.
 db=sqlite3.connect(path)
 try:
  db.execute('CREATE INDEX idx_broken_repro ON deleted_messages(dialog_id,group_id,message_id)')
  raise AssertionError('Expected logs (13) failure')
 except sqlite3.OperationalError as error: assert 'no such column: group_id' in str(error)
 assert db.execute('SELECT dialog_id,message_id,grouped_id,raw FROM deleted_messages ORDER BY dialog_id,message_id').fetchall()==before
 try: db.execute(index)
 except sqlite3.OperationalError as error:
  raise AssertionError(f'REPRO logs (13), account {account}: production index blocks all archive opens: {error}') from error
 members=db.execute(f'SELECT message_id,raw FROM deleted_messages WHERE {selection} ORDER BY message_id ASC LIMIT 11',(100,9223372036854700000)).fetchall()
 assert members==[(8,b'photo-a'),(9,b'video-a')],members
 assert db.execute('SELECT dialog_id,message_id,grouped_id,raw FROM deleted_messages ORDER BY dialog_id,message_id').fetchall()==before
 assert db.execute('PRAGMA user_version').fetchone()==(7,)
 db.execute('INSERT INTO deleted_messages(dialog_id,message_id,raw,deleted_at) VALUES(100,10,?,2)',(b'new-capture',));db.commit();db.close()
 db=sqlite3.connect(path);db.execute(index)
 assert db.execute('SELECT raw FROM deleted_messages WHERE dialog_id=100 AND message_id=10').fetchone()==(b'new-capture',)
 db.close()
print('PASS production SQL: v29 failure reproduced without deleting data; all four persisted archives reopen, old rows/raw/version survive; native album keys/order/dialog isolation and new capture persist')

# Execute the complete production Android getDatabase owner with injected optional/core DDL errors.
# Real schema/query above uses real SQLite; this part checks the Java exception/lifecycle boundary.
import subprocess
start=source.index('    private SQLiteDatabase getDatabase() {')
brace=source.index('{',start);end=brace+1;depth=1
while depth:
 depth+=(source[end]=='{')-(source[end]=='}');end+=1
method=source[start:end]
version=re.search(r'DB_VERSION\s*=\s*(\d+)',source).group(1)
java=folder/'StoreOpenTest.java'
java.write_text('''import java.io.*;import java.util.*;
class SQLiteException extends RuntimeException{}
class Cursor implements AutoCloseable{boolean moveToNext(){return false;}String getString(int i){return "";}public void close(){}}
class SQLiteDatabase{static int opens,closes;static boolean indexError,coreError;boolean closed;
static SQLiteDatabase openOrCreateDatabase(File file,Object factory){opens++;return new SQLiteDatabase();}
int getVersion(){return '''+version+''';}void setVersion(int version){}Cursor rawQuery(String query,String[] args){return new Cursor();}
void execSQL(String query){if(coreError&&query.startsWith("CREATE TABLE"))throw new SQLiteException();if(indexError&&query.contains("idx_jg_dm_dialog_group"))throw new SQLiteException();}
void close(){closed=true;closes++;}}
class ApplicationLoader{static ApplicationLoader applicationContext=new ApplicationLoader();File getDatabasePath(String name){return new File(System.getProperty("java.io.tmpdir"),name);}}
class JgLog{static int errors;static void e(String s){errors++;}}class FileLog{static void e(String s){}}
public class StoreOpenTest{int account;Thread queue;SQLiteDatabase db;static final String DB_PREFIX="jg-open-test-";static final int DB_VERSION='''+version+''';
'''+method+'''
public static void main(String[]args)throws Exception{
var store=new StoreOpenTest();if(store.getDatabase()!=null||SQLiteDatabase.opens!=0)throw new AssertionError("UI must not open archive");
Throwable[] failure={null};var worker=new Thread(()->{try{
store.queue=Thread.currentThread();SQLiteDatabase.indexError=true;var database=store.getDatabase();
if(database==null||database.closed||SQLiteDatabase.opens!=1||JgLog.errors!=1)throw new AssertionError("Optional reply index blocked archive");
if(store.getDatabase()!=database||SQLiteDatabase.opens!=1)throw new AssertionError("Failed index reopened/leaked core database");
var broken=new StoreOpenTest();broken.queue=Thread.currentThread();SQLiteDatabase.coreError=true;
if(broken.getDatabase()!=null||broken.db!=null||SQLiteDatabase.closes!=1)throw new AssertionError("Core open must close partial connection");
SQLiteDatabase.coreError=false;SQLiteDatabase.indexError=false;
if(broken.getDatabase()==null)throw new AssertionError("Core open cannot retry");
}catch(Throwable t){failure[0]=t;}});worker.start();worker.join();if(failure[0]!=null)throw new AssertionError(failure[0]);
System.out.println("PASS actual getDatabase Java owner: optional index failure preserves cached core DB; fatal core failure closes/retries; no UI open");}}
''')
subprocess.run(['javac','-d',str(folder),str(java)],check=True)
subprocess.run(['java','-cp',str(folder),'StoreOpenTest'],check=True)
