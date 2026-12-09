"""Source integration contract. It does NOT simulate Android menu gestures."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]/'TMessagesProj/src/main/java/org/telegram'
def read(path):return (ROOT/path).read_text()
chat=read('ui/ChatActivity.java')
assert 'options.add(OPTION_JG_FILTER)' in chat
assert 'JgFiltering.canHidePeer(currentAccount,' in chat
handler=chat.split('case OPTION_JG_FILTER: {',1)[1].split('break;',1)[0]
assert 'JgFiltering.toggle' in handler and 'showActions' not in handler
profile=read('ui/ProfileActivity.java')
assert 'addSubItem(9920' in profile and 'id == 9920' in profile
assert 'JgFiltering.quickRule(currentAccount,userId!=0?userId:-chatId,userId!=0)' in profile
assert 'canRestrict || allowKick || !self' in profile
assert '.addIf(!self, R.drawable.msg_block' in profile
members=read('ui/ChatUsersActivity.java')
assert 'canEditAdmin) || peerId>0' in members
assert members.count('JgFiltering.toggle(currentAccount,"G|u"+peerId)')==2
assert 'JgFiltering.quickRule(currentAccount,dialog.id,false)' in read('ui/DialogsActivity.java')
settings=read('ui/jerkgram/JgSettingsFragment.java')
assert 'filtering.setCurrentAccount(currentAccount)' in settings
management=read('ui/jerkgram/JgFilteringFragment.java')
assert 'JgFiltering.restoreAll(currentAccount)' in management
assert '(label+" "+rule)' in management
policy=read('messenger/JgFiltering.java')
for forbidden in ['deleteDialog(', 'blockPeer(', 'markDialogAsRead(', 'markMessagesAsRead(', 'sendRequest(']:
    assert forbidden not in policy,forbidden
notifications=read('messenger/NotificationsController.java')
assert notifications.index('if (JgFiltering.notificationSuppressed(messageObject)) continue;') < notifications.index('VoIPGroupNotification.request(')
assert 'afterLoaded(currentAccount, () -> processLoadedUnreadMessages(' in notifications
assert 'm.read_state IN(0, 2) AND m.out=0' in read('messenger/JgFilteredMentions.java')
for f in ['messenger/MessagesStorage.java','messenger/JgDeletedMessagesStore.java','messenger/JgEditHistory.java']:
    assert 'JgFiltering' not in read(f),f
print('PASS menu/source contracts: fast action routes, self exclusion, non-admin participants, owner-scoped restore, no server mutation, early notification barrier')

for f in ['messenger/ChatsWidgetService.java','messenger/ContactsWidgetService.java']:
    text=read(f)
    assert 'dids.removeIf' in text and 'JgFiltering.unread' in text
assert 'if(!JgFiltering.suppressed(message))messages.add(message)' in read('messenger/FeedWidgetService.java')
print('PASS widget source contracts: owner-scoped policy, visible rows/counters, feed suppression')
