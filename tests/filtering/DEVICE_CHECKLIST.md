# Local filtering validation

ROADMAP.md was absent from the checkout when this feature was implemented.

## Automated evidence

- `host_flow.py` compiles the production JgFilterRules and JgFiltering classes
  with deterministic Android owners. It exercises global/local/exception rules,
  immutable snapshots, typed user/basic-group/channel IDs, separate account slots
  and separate logged-in users in one slot, cold loading and deferred presentation,
  persistence reload from the preference owner, write failures and login races.
- Message checks cover stable IDs despite text/caption changes, preserving the
  original payload/entity references, identified versus name-only forwards,
  reply redaction, channel posts without from_id and mixed membership events.
- The preference owner asserts that reads and commits occur on the filter queue.
  Persistence uses a fake preference map surviving snapshot reset. This does not
  verify Android filesystem behavior or an actual app restart.
- Source checks locate the filter after native history cursor advancement, verify
  the empty-visible-page cursor and bounded continuation, verify search/reply/
  notification hooks, and assert capture/storage/edit-history owners are untouched.
  They do not execute RecyclerView or Telegram network pagination.

## Device checks still required

Use two normal accounts and a bot account where corresponding updates are
available. Enable filtering in Jerkgram settings for the account under test.

1. Hide a user from a group message and a profile. Test global hiding, a rule in
   one group, an exception, removing each rule, and OFF/ON without deleting rules.
   Existing rows should disappear immediately; removing a rule reloads a bounded
   native page around the previous visible anchor.
2. Repeat with text, formatted captions, photos, video, voice, round video,
   stickers, documents and albums. Check adjacent avatars, dates, album geometry,
   scroll anchoring and native edits. Display filtering must not mutate stored
   originals, delete messages or send block/leave/read requests of its own.
3. Reply to hidden messages. Check no hidden name, text, caption or image in the
   reply preview, including quotes and accessibility text. Other authors' replies
   remain. Test identified forwards, name-only forwards and channel send-as IDs;
   anonymous administrators must not be guessed as individual users.
4. Test already received deleted rows and retained one-time media. Hidden rows
   must not reappear when an asynchronous media restore or edit completes. Remove
   the rule and verify stored deleted messages/edit history are still available.
5. Test a complete history page from the hidden sender, including an initially
   empty visible chat. Native cursor must advance, not repeat offset 0. Automatic
   traversal is capped at four consecutive hidden pages; use the chat menu's
   "Load next history pages" to continue explicitly. Check merged/migrated chats,
   discussions and forum topics separately.
6. Search for hidden authors' messages, including a page with no visible hits;
   it must not crash or mark the raw search exhausted just because the projection
   is empty. Search auto-continuation is bounded; native continuation may fetch
   further pages explicitly. Test changing rules with search already open.
7. Hide a group and a broadcast channel. Verify main list, archive/folders, local
   search, previews, existing notifications and new notifications. Open a hidden
   chat explicitly from the rule list and check its messages remain accessible.
8. Test cold launch with a pending notification, lock-code notification privacy,
   popup notifications, per-dialog notification children and grouped summaries.
   Confirm no hidden text/media/name is exposed. Server unread counters and badge
   totals remain native; the filter does not claim a complete server unread count.
9. Restart the app, switch accounts, log out and log into a different user in the
   same slot. Rules must persist for their owner and never bleed to another login.
   Simulate failed preference writes; do not report successful persistence.
10. Check group-member service events involving multiple users. Keep visible
    participants while omitting hidden identities. Check pin previews/links and
    direct jumps to hidden messages. Check light/dark appearance and long lists.

## Build evidence

The shared Android resources and changed Java sources can be checked in this
workspace with the configured toolchain and cached dependencies. This is distinct
from the full Gradle app compile, signed APK assembly, installation and phone
runtime checks. Use the manual Build APK workflow on branch ui for a signed APK;
verify the run's commit matches the filtering commit before installing.

## Strict filtering follow-up, 2026-10-29 (phone checks pending)

- Send repeated @mentions/replies from a hidden sender. No @ in the chat/list,
  popup, sound or notification text should appear for them. Mix in a visible
  sender's mention and check the button count and navigation target.
- Repeat in a forum topic, after restart/account switch, with a group exception,
  and after toggling filtering. Local mention projection reads at most 256 indexed
  unread records on storageQueue and never marks a mention read. Mentions absent
  from that bounded local result are not included in its displayed count.
- Confirm no "Hidden by filter" or synthetic "DELETED:" preview, quoted block,
  name/media, typing label or pinned preview for a hidden sender. Visible reply
  bodies and drafts remain. Test accessibility and light/dark themes.
- Host fixtures now compile the production mention projection too: hidden spam,
  mixed visible/hidden targets, 1,000 cached reads without I/O, count/top-message
  invalidation, topics, toggle and a login race. The SQLite cursor is a test owner;
  a separate real SQLite query check covers its index/scope/read-state predicate.
- Changed Java compiles against cached Android dependencies. Full Gradle app
  compilation, APK assembly and device runtime are not covered by that check.
- The supplied log also contains upload_File constructor cd78e586 parse errors;
  this follow-up does not fix or diagnose that separate file-transfer issue.

## Total local silence follow-up — 2026-11-15 (all phone checks pending)

This section supersedes the earlier native-badge and 256-mention-limit notes.
Host fixtures now cover paged unread/mention/reaction projections and actual
notification pruning; `menu_contract.py` checks source wiring only.

- [ ] Group message → hide author immediately, without a second dialog.
- [ ] User profile and participant menus work for ordinary non-admin members;
      self has no hide action; hidden objects offer undo.
- [ ] Hide a private dialog, basic group, supergroup/forum and broadcast channel.
- [ ] Send 100 messages, 10 mentions, replies, pins and reactions while hidden:
      no sound, vibration, banner, popup, bubble, summary, launcher count,
      folder/archive/tab count, typing indicator or preview/date change.
- [ ] Mix a visible sender into the same group: their message and notification
      remain; hiding one sender does not hide the group.
- [ ] Repeat with app backgrounded, cold-start FCM before sender/chat hydration,
      network reconnect, process death and device restart.
- [ ] Check hidden reactor vs visible reactor on the same message; unread
      navigation and animations must not mark hidden reactions read as a side
      effect of changing a rule. Check aggregate reaction chips/list separately.
- [ ] Search names, user IDs, phone numbers, messages and recent suggestions;
      check contacts, widgets, folders, archive and community containers.
- [ ] Verify visible preview/date stays stable while a hidden author sends more.
- [ ] Restore one rule and restore all: history returns without duplicate rows
      or replayed notifications; explicit management picker remains usable.
- [ ] Repeat on accounts 6 and 7, then reuse one slot for a different login.
- [ ] Verify disabled filtering uses native behavior, and Ghost Mode, Local
      Premium, local archives and ordinary notifications remain intact.
