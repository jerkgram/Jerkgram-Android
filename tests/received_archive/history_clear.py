"""Private history clear regression checks. SQLite and source only, no Android runtime."""
from pathlib import Path
import re
import sqlite3

src = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram"
java = src / "messenger"
clear = (java / "JgHistoryClear.java").read_text()
store = (java / "JgDeletedMessagesStore.java").read_text()
receipts = (java / "JgReceivedMessages.java").read_text()
policy = (java / "JgProtectedContent.java").read_text()
storage = (java / "MessagesStorage.java").read_text()
controller = (java / "MessagesController.java").read_text()
chat = (src / "ui/ChatActivity.java").read_text()


def sql(name):
    value = clear.split("String " + name + " =", 1)[1].split(";", 1)[0]
    return "".join(re.findall(r'"([^"]+)"', value))


bound = sql("LAST_LOCAL")
page = sql("ORIGINALS")
limit = int(re.search(r"int PAGE = (\d+);", clear)[1])
assert 0 < limit <= 64
schema = re.search(r'executeFast\("(CREATE TABLE IF NOT EXISTS jg_received_messages[^"]+)"', receipts)[1]
repair = re.search(r'"(dialog_id = \? AND message_id = \? AND msg_type=\'action\')"', store)[1]
for owner in (1, 2):
    db = sqlite3.connect(":memory:")
    db.execute(schema)
    db.execute("CREATE TABLE messages_v2(uid INTEGER,mid INTEGER,data BLOB,PRIMARY KEY(uid,mid))")
    db.execute("CREATE TABLE deleted_messages(dialog_id INTEGER,message_id INTEGER,msg_type TEXT,raw BLOB,PRIMARY KEY(dialog_id,message_id))")
    db.execute("CREATE TABLE dismissed_messages(dialog_id INTEGER,message_id INTEGER,PRIMARY KEY(dialog_id,message_id))")
    peer = 9000000011
    assert db.execute(bound, (peer, peer)).fetchone() == (None,)
    for mid in range(1, 162):
        if mid % 3:
            db.execute("INSERT INTO jg_received_messages VALUES(?,?,0,0,?,?)",
                       (peer, mid, f"{owner}/{mid}".encode(), f"media/{mid}"))
        if mid % 3 != 1:
            db.execute("INSERT INTO messages_v2 VALUES(?,?,?)", (peer, mid, b"native"))
    db.executemany("INSERT INTO messages_v2 VALUES(?,?,?)",
                   [(peer, -4, b"pending"), (peer + 1, 300, b"foreign"), (-peer, 1, b"channel")])
    db.execute("INSERT INTO jg_received_messages VALUES(?,?,0,0,?,NULL)", (peer + 1, 2, b"other"))
    last, = db.execute(bound, (peer, peer)).fetchone()
    assert last == 161
    db.execute("INSERT INTO messages_v2 VALUES(?,?,?)", (peer, 162, b"new arrival"))
    db.execute("UPDATE messages_v2 SET data=? WHERE uid=? AND mid=161", (b"marker", peer))
    db.execute("INSERT INTO dismissed_messages VALUES(?,2)", (peer,))
    db.executemany("INSERT INTO deleted_messages VALUES(?,?,?,?)", [
        (peer, 161, "action", b"marker"), (peer, 159, "action", b"real service"),
        (peer + 1, 161, "action", b"marker")])
    for cutoff in (last, last, 95):
        before = cutoff
        mids = []
        while before > 0:
            rows = db.execute(page, (peer, before, peer, before, limit)).fetchall()
            assert len(rows) <= limit
            if not rows:
                break
            for mid, raw, path, native in rows:
                mids.append(mid)
                if mid % 3:
                    assert (raw, path, native) == (f"{owner}/{mid}".encode(), f"media/{mid}", 0)
                else:
                    assert (raw, path, native) == (b"native", None, 1)
                if db.execute("SELECT 1 FROM dismissed_messages WHERE dialog_id=? AND message_id=?", (peer, mid)).fetchone():
                    continue
                old = db.execute("SELECT raw FROM deleted_messages WHERE dialog_id=? AND message_id=?", (peer, mid)).fetchone()
                if old == (b"marker",):
                    db.execute("UPDATE deleted_messages SET raw=?,msg_type='text' WHERE " + repair, (raw, peer, mid))
                else:
                    db.execute("INSERT OR IGNORE INTO deleted_messages VALUES(?,?,'text',?)", (peer, mid, raw))
            before = rows[-1][0] - 1
        assert mids == list(range(cutoff, 0, -1))
    saved = dict(db.execute("SELECT message_id,raw FROM deleted_messages WHERE dialog_id=?", (peer,)))
    assert len(saved) == 160 and 2 not in saved and 162 not in saved
    assert saved[161] == f"{owner}/161".encode() and saved[159] == b"real service"
    assert db.execute("SELECT raw FROM deleted_messages WHERE dialog_id=?", (peer + 1,)).fetchall() == [(b"marker",)]
    plan = list(db.execute("EXPLAIN QUERY PLAN " + page, (peer, last, peer, last, limit)))
    assert not any("TEMP B-TREE" in row[3] for row in plan), plan
    db.close()
print("PASS SQLite: private cutoff, journal/cache gaps, marker collision, cursor pages, late arrivals, repeated clears, dismissals and account isolation")

assert "!(message.action instanceof TLRPC.TL_messageActionHistoryClear)" in policy
assert "old.action instanceof TLRPC.TL_messageActionHistoryClear" in store
assert "if (isDismissed(item.dialogId, item.messageId)) continue;" in store
assert "generation == store.getMediaGeneration()" in clear
assert "owner == UserConfig.getInstance(account).getClientUserId()" in clear
for field in ("offset_id", "offset_date", "add_offset", "min_id", "max_id", "hash"):
    assert f"req.{field} != 0" in clear
assert "result.inexact || result.count != 0" in clear and "!result.messages.isEmpty()" in clear
assert controller.count("historyCheck.onResponse(res);") == 2
for part in controller.split("historyCheck.onResponse(res);")[1:]:
    assert part.lstrip().startswith("removeDeletedMessagesFromArray(")
cleanup = storage.split("public void deleteDialog(long did, int messagesOnly)", 1)[1].split("public void onDeleteQueryComplete", 1)[0]
assert cleanup.index("JgReceivedMessages.archiveDialog") < cleanup.rindex("DELETE FROM messages_v2") < cleanup.index("JgHistoryClear.notifyReady")
assert "window.includeOlder && after <= window.oldestId()" in chat
assert "older.waitingForScroll = false;" in chat and "older.enqueue();" in chat
assert "cleared || endReached[loadIndex]" in chat
print("PASS source guards: explicit clear, raw server response, archive policies and on-demand scroll continuation")
