"""Small host SQLite fixtures for the production archive predicates. No Java execution."""
from pathlib import Path
import re
import sqlite3

src = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram"
store = (src / "messenger/JgDeletedMessagesStore.java").read_text()
chat = (src / "ui/ChatActivity.java").read_text()
journal = (src / "messenger/JgReceivedMessages.java").read_text()
page_code = store.split("public GhostPage readGhostPage", 1)[1].split("public ArrayList<DeletedMessage> readCaptured", 1)[0]
condition = re.search(r'"(dialog_id = [^"]+content_never_loaded=0)"', page_code)[1]
assert "if (secret) first = after + 1;" in page_code and "else last = after - 1;" in page_code
assert "String.valueOf(limit + 1)" in page_code
assert "page.next = page.rows.get(limit - 1).messageId" in page_code
assert "WeakReference<ChatActivity> screen" in chat and "previous.cancelled = true" in chat
assert "getGhostMessagesForDialog(" not in chat + store
assert "new java.util.concurrent.Semaphore(2)" in journal and "finally { slots.release(); }" in journal
assert "live ? null : historyStamps(db, messages)" in journal
assert journal.index("stamps.get(message.id") < journal.index("serializeMessage(message)")
assert "SELECT changes()" in journal

db = sqlite3.connect(":memory:")
db.execute("CREATE TABLE deleted_messages(dialog_id INTEGER,message_id INTEGER,content_never_loaded INTEGER,PRIMARY KEY(dialog_id,message_id))")
for dialog in (11, 12):
    db.executemany("INSERT INTO deleted_messages VALUES(?,?,?)",
                   ((dialog, i, int(i % 11 == 0)) for i in range(-130, 131)))
for secret in (False, True):
    for limit in (24, 48):
        start, end = (-125, -1) if secret else (1, 125)
        expected = [i for i in range(start, end + 1) if i % 11]
        if not secret:
            expected.reverse()
        query = "SELECT message_id FROM deleted_messages WHERE " + condition
        query += " ORDER BY message_id " + ("ASC" if secret else "DESC") + " LIMIT ?"
        plan = list(db.execute("EXPLAIN QUERY PLAN " + query, (11, start, end, limit + 1)))
        assert any("INDEX" in line[3] for line in plan)
        found = []
        for _ in range(10):
            page = [r[0] for r in db.execute(query, (11, start, end, limit + 1))]
            found.extend(page[:limit])
            if len(page) <= limit:
                break
            if secret:
                start = page[limit - 1] + 1
            else:
                end = page[limit - 1] - 1
        assert found == expected
assert "dialog_id=? AND message_id IN (" in store
rows = db.execute("SELECT message_id FROM deleted_messages WHERE dialog_id=? AND message_id IN (11,12,54) AND content_never_loaded=0 ORDER BY message_id DESC", (11,)).fetchall()
assert rows == [(54,), (12,)]
db.close()
print("PASS SQLite ghost pages, both ID directions, both page sizes, placeholders, indexed ranges and exact IDs")
