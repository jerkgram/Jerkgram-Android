package org.telegram.messenger;

import android.util.SparseArray;

import androidx.annotation.NonNull;

import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

import org.telegram.ui.ChatActivity;

// Recover replies on history load, live delivery and deletion in the open chat.
public class JgRecoveredReplies {

    public static void recoverSecret(int account, long did,
            androidx.collection.LongSparseArray<ArrayList<MessageObject>> unresolved) {
        if (!enabled(account) || !DialogObject.isEncryptedDialog(did) || unresolved.isEmpty()) return;
        final long user = UserConfig.getInstance(account).getClientUserId();
        final androidx.collection.LongSparseArray<ArrayList<MessageObject>> owners = new androidx.collection.LongSparseArray<>();
        for (int i = 0; i < unresolved.size(); i++) owners.put(unresolved.keyAt(i), new ArrayList<>(unresolved.valueAt(i)));
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            for (int i = 0; i < owners.size(); i++) {
                final long randomId = owners.keyAt(i);
                final ArrayList<MessageObject> targets = owners.valueAt(i);
                final JgDeletedMessagesStore.DeletedMessage saved;
                try { saved = store.getSecretReply(did, randomId); }
                catch (Exception e) { FileLog.e("JG secret reply lookup failed", e); continue; }
                if (saved == null || saved.ghostMedia == null) continue;
                AndroidUtilities.runOnUIThread(() -> {
                    if (UserConfig.getInstance(account).getClientUserId() != user || !enabled(account)) return;
                    TLRPC.Message message = saved.ghostMedia.message;
                    message.dialog_id = did; message.random_id = randomId;
                    MessageObject reply = new MessageObject(account, message, false, false);
                    reply.jgDeleted = true;
                    reply.attachPathExists = saved.ghostMedia.filePath != null;
                    reply.mediaExists = saved.ghostMedia.mediaExists();
                    for (MessageObject target : targets) {
                        if (target.getDialogId() != did || target.currentAccount != account
                                || target.messageOwner.reply_to == null
                                || target.messageOwner.reply_to.reply_to_random_id != randomId) continue;
                        target.replyMessageObject = reply;
                        target.applyTimestampsHighlightForReplyMsg();
                    }
                    ArrayList<MessageObject> loaded = new ArrayList<>(); loaded.add(reply);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.replyMessagesDidLoad, did, loaded, null);
                });
            }
        });
    }

    public static boolean enabled(int account) {
        return JgSettingsStore.deletedMessagesEnabled(account);
    }

    private static boolean gatesPass(ChatActivity chat) {
        if (chat == null) {
            return false;
        }
        if (!enabled(chat.getCurrentAccount())) {
            return false;
        }
        long dialogId = chat.getDialogId();
        return dialogId != 0 && !DialogObject.isEncryptedDialog(dialogId);
    }

    // Deduplicate within a request so a reopened chat receives fresh results.
    private static final class Target {
        final MessageObject owner;
        final int messageId, replyId;
        Target(MessageObject owner, int replyId) {
            this.owner = owner; this.messageId = owner.getId(); this.replyId = replyId;
        }
    }

    private static boolean unresolved(MessageObject owner) {
        return owner.replyMessageObject == null
                || owner.replyMessageObject.messageOwner instanceof TLRPC.TL_messageEmpty;
    }

    private static boolean matches(MessageObject owner, int account, long dialogId, int replyId) {
        return owner != null && owner.messageOwner != null && owner.currentAccount == account
                && owner.getDialogId() == dialogId && owner.messageOwner.reply_to != null
                && owner.getReplyMsgId() == replyId && unresolved(owner);
    }

    private static void recoverTargets(ChatActivity chat, ArrayList<Target> targets) {
        if (targets.isEmpty()) return;
        final int account = chat.getCurrentAccount();
        final long dialogId = chat.getDialogId();
        final long user = UserConfig.getInstance(account).getClientUserId();
        final JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        final long generation = store.getMediaGeneration();
        final java.util.HashSet<Integer> ids = new java.util.HashSet<>();
        for (Target target : targets) ids.add(target.replyId);
        store.getQueue().postRunnable(() -> {
            if (user != UserConfig.getInstance(account).getClientUserId()
                    || generation != store.getMediaGeneration() || !enabled(account)) return;
            try {
                final ArrayList<JgDeletedMessagesStore.DeletedMessage> found = store.getMessagesByIds(dialogId, ids);
                if (found.isEmpty()) return;
                AndroidUtilities.runOnUIThread(() -> {
                    if (chat.isFinished || chat.getCurrentAccount() != account || chat.getDialogId() != dialogId
                            || user != UserConfig.getInstance(account).getClientUserId()
                            || generation != store.getMediaGeneration() || !enabled(account)) return;
                    try {
                        SparseArray<JgDeletedMessagesStore.DeletedMessage> byId = new SparseArray<>();
                        for (JgDeletedMessagesStore.DeletedMessage row : found) byId.put(row.messageId, row);
                        SparseArray<MessageObject> built = new SparseArray<>();
                        boolean changed = false;
                        for (Target target : targets) {
                            MessageObject live = chat.getMessagesDict().get(target.messageId);
                            if (live != target.owner || !matches(live, account, dialogId, target.replyId)) continue;
                            JgDeletedMessagesStore.DeletedMessage snapshot = byId.get(target.replyId);
                            if (snapshot == null || snapshot.dialogId != dialogId) continue;
                            MessageObject reply = built.get(target.replyId);
                            if (reply == null) {
                                reply = buildRecoveredMessageObject(account, snapshot);
                                if (reply == null) continue;
                                built.put(target.replyId, reply);
                            }
                            live.replyMessageObject = reply;
                            live.applyTimestampsHighlightForReplyMsg();
                            changed = true;
                        }
                        if (changed) chat.updateVisibleRows();
                    } catch (Exception e) { FileLog.e("JG reply recovery apply failed", e); }
                });
            } catch (Exception e) { FileLog.e("JG reply recovery lookup failed", e); }
        });
    }

    public static void onMessagesLoaded(ChatActivity chat, ArrayList<MessageObject> messages) {
        if (!gatesPass(chat) || messages == null || messages.isEmpty()) return;
        ArrayList<Target> targets = new ArrayList<>();
        for (MessageObject owner : messages) {
            if (owner != null && owner.getReplyMsgId() > 0
                    && matches(owner, chat.getCurrentAccount(), chat.getDialogId(), owner.getReplyMsgId())) {
                targets.add(new Target(owner, owner.getReplyMsgId()));
            }
        }
        recoverTargets(chat, targets);
    }

    public static boolean recoverReply(ChatActivity chat, MessageObject owner, int replyId) {
        if (!gatesPass(chat) || replyId <= 0
                || !matches(owner, chat.getCurrentAccount(), chat.getDialogId(), replyId)) return false;
        ArrayList<Target> targets = new ArrayList<>();
        targets.add(new Target(owner, replyId));
        recoverTargets(chat, targets);
        return true;
    }

    private static MessageObject buildRecoveredMessageObject(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        try {
            TLRPC.Message message = JgDeletedCapture.deserializeSnapshot(snapshot.raw);
            if (message == null) {
                JgLog.d("JG recovered replies [jg:] build FAILED (raw unusable) mid=" + snapshot.messageId + " dialog=" + snapshot.dialogId + " rawLen=" + (snapshot.raw == null ? -1 : snapshot.raw.length));
                return null;
            }
            if (message.dialog_id == 0) {
                message.dialog_id = snapshot.dialogId;
            }
            if (message.id <= 0) {
                message.id = snapshot.messageId;
            }
            if (message.date <= 0) {
                message.date = snapshot.date;
            }
            if (message.from_id == null && snapshot.senderId != 0) {
                TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
                peer.user_id = snapshot.senderId;
                message.from_id = peer;
            }
            if (message.peer_id == null) {
                message.peer_id = JgDeletedCapture.peerForDialog(account, snapshot.dialogId);
            }
            message.out = snapshot.out;
            if (message.media != null && message.media instanceof TLRPC.TL_messageMediaEmpty) {
                message.media = null;
            }
            MessageObject obj = new MessageObject(account, message, false, false);
            obj.jgRecovered = true;
            return obj;
        } catch (Throwable t) {
            JgLog.w("JG recovered replies: build failed: " + t);
            return null;
        }
    }

    public static void onDeletedInOpenChat(ChatActivity chat, int deletedMid) {
        if (!gatesPass(chat) || deletedMid <= 0) return;
        java.util.HashSet<Integer> ids = new java.util.HashSet<>();
        ArrayList<Integer> scanned = chat.jgGetDependByReplyTarget(deletedMid);
        if (scanned != null) ids.addAll(scanned);
        ArrayList<Integer> owners = chat.getReplyMessageOwners(deletedMid);
        if (owners != null) ids.addAll(owners);
        ArrayList<Target> targets = new ArrayList<>();
        for (int id : ids) {
            MessageObject owner = chat.getMessagesDict().get(id);
            if (matches(owner, chat.getCurrentAccount(), chat.getDialogId(), deletedMid)) {
                targets.add(new Target(owner, deletedMid));
            }
        }
        recoverTargets(chat, targets);
    }

    public static boolean isRecovered(@NonNull MessageObject replyMessageObject) {
        return replyMessageObject.jgRecovered;
    }
}
