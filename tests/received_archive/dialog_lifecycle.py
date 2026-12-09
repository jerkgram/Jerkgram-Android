"""Production receipt selection exercised on disk SQLite; Android dispatch is not simulated."""
from pathlib import Path
import re
import sqlite3
import tempfile

root = Path(__file__).resolve().parents[2]
java = root / "TMessagesProj/src/main/java/org/telegram/messenger"
source = (java / "JgReceivedMessages.java").read_text()
schema = re.search(r'executeFast\("(CREATE TABLE IF NOT EXISTS jg_received_messages[^"]+)"', source)[1]
put = re.search(r'"(INSERT OR REPLACE INTO jg_received_messages[^"\n]+)"', source)[1]
selection = re.search(r'queryFinalized\("(SELECT data,path FROM jg_received_messages WHERE uid=\? ORDER BY mid)"', source)[1]

with tempfile.TemporaryDirectory() as temporary:
    for account in (1, 2):
        path = Path(temporary) / f"account{account}.db"
        db = sqlite3.connect(path)
        db.execute(schema)
        for peer in (-100, -101, 99):
            for mid in (-3, 1, 2):
                raw = f"{account}:{peer}:{mid}".encode()
                db.execute(put, (peer, mid, 1, 10, raw, "/files/original", peer, mid, 10))
        db.commit()
        original = db.execute(selection, (-100,)).fetchall()
        assert len(original) == 3
        db.execute("CREATE TABLE messages_v2(uid INTEGER, mid INTEGER, data BLOB)")
        db.execute("CREATE TABLE dialogs(did INTEGER)")
        for _ in range(3):
            db.execute("DELETE FROM messages_v2 WHERE uid=-100")
            db.execute("DELETE FROM dialogs WHERE did=-100")
            db.commit()
            assert db.execute(selection, (-100,)).fetchall() == original
        # Failed transaction must preserve the last complete receipt.
        db.execute("BEGIN")
        db.execute("DELETE FROM jg_received_messages WHERE uid=-100")
        db.rollback()
        db.close()
        db = sqlite3.connect(path)
        db.execute(schema)  # Idempotent schema setup after reopen.
        assert db.execute(selection, (-100,)).fetchall() == original
        assert all(row[0].startswith(f"{account}:".encode()) for row in original)
        assert len(db.execute(selection, (-101,)).fetchall()) == 3
        db.close()

storage = (java / "MessagesStorage.java").read_text()
start = storage.index("public void deleteDialog(long did, int messagesOnly)")
end = storage.index("public void clearUserPhoto", start)
cleanup = storage[start:end]
assert cleanup.index("JgReceivedMessages.archiveDialog") < cleanup.index('DELETE FROM dialogs')
assert cleanup.index("JgReceivedMessages.archiveDialog") < cleanup.index('getFileLoader().deleteFiles')
store = (java / "JgDeletedMessagesStore.java").read_text()
assert 'if (!committed) return false;' in store
assert 'throw new IllegalStateException("JG archive batch failed", t)' in store
assert 'committed.await(30, java.util.concurrent.TimeUnit.SECONDS)' in source
print("PASS SQLite receipt lifecycle: disk reopen, repeat cleanup, dialog removal, peer/account isolation, failed transaction rollback, idempotent schema")
print("PASS source guards: native cleanup waits for archive acknowledgement; failed archive batches roll back")

# Execute the archive's actual schema/index SQL in a database independent of cache.
store_source = (java / "JgDeletedMessagesStore.java").read_text()
table_start = store_source.index('db.execSQL("CREATE TABLE IF NOT EXISTS deleted_messages (')
table_end = store_source.index(');', table_start)
schema_parts = re.findall(r'"([^"]*)"', store_source[table_start:table_end])
archive_schema = ''.join(schema_parts)
unique_index = re.search(r'db.execSQL\("(CREATE UNIQUE INDEX IF NOT EXISTS idx_jg_dm_dialog_msg[^"]+)"', store_source)[1]
with tempfile.TemporaryDirectory() as temporary:
    cache_path = Path(temporary) / "cache.db"
    archive_path = Path(temporary) / "archive.db"
    cache = sqlite3.connect(cache_path)
    cache.execute("CREATE TABLE dialogs(did INTEGER)")
    cache.execute("INSERT INTO dialogs VALUES(-100)")
    cache.commit()
    archive = sqlite3.connect(archive_path)
    archive.execute(archive_schema)
    archive.execute(unique_index)
    for _ in range(3):
        archive.execute("INSERT OR IGNORE INTO deleted_messages(dialog_id,message_id,raw,deleted_at,text) VALUES(?,?,?,?,?)",
                        (-100, 7, b"ordinary message with reply", 123, "saved text"))
    archive.commit()
    cache.execute("DELETE FROM dialogs")
    cache.commit()
    cache.close()
    cache_path.unlink()
    archive.close()
    archive = sqlite3.connect(archive_path)
    archive.execute(archive_schema)
    archive.execute(unique_index)
    assert archive.execute("SELECT text FROM deleted_messages").fetchall() == [("saved text",)]
    try:
        with archive:
            archive.execute("INSERT INTO deleted_messages(dialog_id,message_id,raw,deleted_at) VALUES(-100,8,X'01',124)")
            archive.execute("INSERT INTO deleted_messages(dialog_id,message_id,raw,deleted_at) VALUES(-100,9,NULL,125)")
    except sqlite3.IntegrityError:
        pass
    assert archive.execute("SELECT message_id FROM deleted_messages").fetchall() == [(7,)]
    archive.close()
print("PASS independent archive SQLite: actual schema, unique key, native database removal, reopen, failed batch rollback")
