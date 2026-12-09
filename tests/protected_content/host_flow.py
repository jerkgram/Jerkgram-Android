#!/usr/bin/env python3
from pathlib import Path

root = Path(__file__).resolve().parents[2]
settings = (root / "TMessagesProj/src/main/java/org/telegram/ui/jerkgram/JgProtectedSettingsFragment.java").read_text()
policy = (root / "TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedContent.java").read_text()
forward = (root / "TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedForward.java").read_text()
resources = (root / "TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedResources.java").read_text()
actions = (root / "TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedActions.java").read_text()
chat = (root / "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java").read_text()
voice = (root / "TMessagesProj/src/main/java/org/telegram/ui/SecretVoicePlayer.java").read_text()
viewer = (root / "TMessagesProj/src/main/java/org/telegram/ui/SecretMediaViewer.java").read_text()
photo_viewer = (root / "TMessagesProj/src/main/java/org/telegram/ui/PhotoViewer.java").read_text()
controller = (root / "TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java").read_text()

assert "i != 0 && i != 5" in settings
assert "index != 0 && index != 5" in settings
assert "PROTECTED_BYPASS, false" in policy
assert "PROTECTED_NO_AUTHOR.equals(key)" in policy
assert "b.sources.add(original)" in forward
assert "JgProtectedResources.acquire(source" in forward
assert "JgProtectedResources.acquire(object" not in forward
assert "parentObject" in (root / "TMessagesProj/src/main/java/org/telegram/messenger/FileLoadOperation.java").read_text()
assert "loader.loadFile((TLRPC.Document) j.resource, j.parent" in resources
# Source wiring guard: both original media kinds keep the StoryItem parent.
archive = (root / "TMessagesProj/src/main/java/org/telegram/messenger/JgStoryArchive.java").read_text()
assert "start(object, object, setting, callback)" in resources
assert "start(object, story, JgStoryArchive.ACCESS, callback)" in resources
assert "j.object.messageOwner.media.photo), j.parent," in resources
assert "e.story.dialogId=e.peer" in archive
assert "JgProtectedResources.acquireStory(object,entry.story," in archive
assert "JgProtectedContent.allow(messageObject, org.telegram.messenger.JgSettingsStore.Keys.PROTECTED_COPY)" in chat
assert "share(MessageObject.GroupedMessages group)" in actions
assert "putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)" in actions
assert "JgProtectedActions.save(selectedObjectGroup)" in chat
assert "JgProtectedActions.share(selectedObjectGroup)" in chat
assert "JgProtectedContent.enabled(messageObject," in voice
assert "updateCaptureSecurity();" in viewer
assert "!(currentMessageObject.messageOwner instanceof TLRPC.TL_message_secret)" not in viewer
assert "JgProtectedContent.enabled(currentMessageObject," in viewer
assert "return MessageObject.isSecretMedia(m) || m != null" in policy
assert "m.ttl > 0 || m.media.ttl_seconds > 0" in policy
assert "preserveEphemeral(int account)" in policy
assert "JgRetainedMedia.load(currentAccount, message.getDialogId(), message.getId()" in chat
assert "JgRetainedMedia.retainBeforeView(message" in chat
assert "openJgSecretVisual(cell, entry.object(), true)" in chat
assert "JgProtectedActions::saveRetained" in viewer
assert "ImageLocation.getForPath(messageObject.messageOwner.attachPath)" in viewer
assert "!JgProtectedContent.preserveEphemeral(currentAccount)" in controller
assert "JG retained preserve-once" in controller
assert "JG retained preserve-viewer-expiry" in controller
assert "JgProtectedActions.save(protectedGroup)" in photo_viewer
assert "(noforwards && !jgProtectedSave)" in photo_viewer
assert "PROTECTED_SAVE" in photo_viewer
assert "one-time retention is its own feature" in chat
print("PASS protected content: portable actions and retained one-time reopen owners are wired")
