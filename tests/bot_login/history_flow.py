"""Execute production bot pagination metadata SQL against SQLite; messages remain intact."""
from pathlib import Path
import sqlite3,re
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java').read_text()
block=s.split('if (jgBotArchive) {',1)[1].split('ArrayList<Long> usersToLoad',1)[0]
expressions=re.findall(r'database.executeFast\((.*?)\).stepThis',block)
db=sqlite3.connect(':memory:')
db.executescript('CREATE TABLE messages_holes(uid,start,end,PRIMARY KEY(uid,start)); CREATE TABLE messages_v2(uid,mid,text); INSERT INTO messages_holes VALUES(10,0,100),(10,105,110),(20,0,200); INSERT INTO messages_v2 VALUES(10,95,"older"),(10,100,"newer"),(20,200,"other");')
before=db.execute('SELECT * FROM messages_v2').fetchall()
for expression in expressions:
    db.execute(eval(expression.replace('dialogId','str(10)')))
assert db.execute('SELECT * FROM messages_holes WHERE uid=10').fetchall()==[(10,1,1)]
assert db.execute('SELECT * FROM messages_holes WHERE uid=20').fetchall()==[(20,0,200)]
assert db.execute('SELECT * FROM messages_v2').fetchall()==before
print('PASS: native SQL removes bot pagination gaps, marks local start, preserves message archive and other dialogs')
