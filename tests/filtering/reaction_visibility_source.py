"""Static wiring checks and examples of the local counting rule. No Android execution."""
from pathlib import Path

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
components = ui / "Components"
reactions = components / "Reactions"
projection = (reactions / "VisibleMessageReactions.java").read_text()
bubble = (reactions / "ReactionsLayoutInBubble.java").read_text()
header = (components / "ReactedHeaderView.java").read_text()
people = (components / "ReactedUsersListView.java").read_text()
chat = (ui / "ChatActivity.java").read_text()
cell = (ui / "Cells/ChatMessageCell.java").read_text()

assert "JgFiltering.dialog(account, message.getDialogId())" in projection
assert "policy.hidden(JgFiltering.peer(peer.peer_id), scope)" in projection
assert "requested != message.messageOwner.reactions" in projection
assert "peer.reaction.equals(raw.reaction)" in projection
assert "if (raw.chosen) count = Math.max(1, count)" in projection
assert "if (count <= 0) continue;" in projection
assert "copy.count = count;" in projection and "raw.count =" not in projection
assert "sendRequest(" not in projection and "source.results.remove" not in projection
assert "extraPeers.size() >= 128" in projection and "extra.size() >= 100" in projection

bind = bubble.split("public void setMessage(", 1)[1].split("public void measure(", 1)[0]
assert "VisibleMessageReactions.forMessage(messageObject)" in bind
assert "messageObject.messageOwner.reactions.results" not in bind
assert "visible.recent_reactions.get(j)" in bind and "currentAccount = messageObject.currentAccount" in bind
assert "menuReactions.results" in chat and "did != dialog_id && did != mergeDialogId" in chat
assert "policy != reactionPolicy" in cell and "refreshReactions || groupChanged" in cell
assert "VisibleMessageReactions.recordPage" in header and "VisibleMessageReactions.recordPage" in people
assert people.index("reactionHidden(", people.index("res.reactions.size()")) < people.index("userReactions.add(peer)")
assert "VisibleMessageReactions.forMessage" in (reactions / "ReactionsEffectOverlay.java").read_text()
assert "VisibleMessageReactions.forMessage" in (ui / "Cells/ChatMessageAccessibilityNodeProvider.java").read_text()
assert "JgFiltering.visibleUnreadReaction(message)" in (ui / "Cells/DialogCell.java").read_text()


counts_source = (ui.parent / "messenger/JgFilteredMentions.java").read_text()
assert "nativeDialog.unread_count : raw" in counts_source
assert "old.sourceCount == sourceCount" in counts_source and "return old.capped(raw);" in counts_source
assert "if (defer && old.queued)" in counts_source and "latest = counts.get(key)" in counts_source
assert "if ((rows & 15) == 0 && counts.get(key) != pending) return;" in counts_source
assert "previous.count == pending.count && previous.nextId == pending.next" in counts_source


def expected(counts, mine, hidden, recent, page=()):
    voters = set(recent) | set(page)
    result = {}
    for kind, total in counts.items():
        remove = sum(actor in hidden and reaction == kind for actor, reaction in voters)
        count = max(int(kind in mine), total - remove)
        if count:
            result[kind] = count
    return result


raw = {"smile": 1, "custom:1": 2, "custom:2": 1}
sample = [(5, "smile"), (5, "custom:1"), (8, "custom:1")]
assert expected(raw, set(), {5}, sample, sample) == {"custom:1": 1, "custom:2": 1}
assert expected(raw, set(), set(), sample) == raw
assert expected({"x": 1}, set(), {5}, [], [(5, "x")]) == {}
assert expected({"x": 1}, {"x"}, {5}, [(5, "x")]) == {"x": 1}
assert expected({"x": 20}, set(), {5}, []) == {"x": 20}
print("PASS reaction display source contracts and 5 independent counting examples")
