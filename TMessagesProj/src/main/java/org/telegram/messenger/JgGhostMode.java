package org.telegram.messenger;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tgnet.tl.TL_stories;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

// JG: account-local policy at native Telegram read/activity/presence/send boundaries.
public final class JgGhostMode {
    public static final String[] SETTING_KEYS = {
        JgSettingsStore.Keys.READ_GHOST, JgSettingsStore.Keys.HIDE_ONLINE,
        JgSettingsStore.Keys.HIDE_TYPING, JgSettingsStore.Keys.HIDE_RECORDING,
        JgSettingsStore.Keys.HIDE_UPLOADING, JgSettingsStore.Keys.HIDE_STICKER_ACTIVITY,
        JgSettingsStore.Keys.HIDE_GAME_ACTIVITY, JgSettingsStore.Keys.HIDE_EMOJI_ACTIVITY,
        JgSettingsStore.Keys.DELAYED_SEND
    };
    static final String AUTO = "jg_ghost_delay_v1";
    static final String BYTES = "jg_ghost_upload_bytes_v1";
    private static final String PENDING = "pending";
    private static final long MIB = 1024L * 1024L;

    private JgGhostMode() {}

    public static boolean readGhost(int account) {
        return enabled(account, JgSettingsStore.Keys.READ_GHOST);
    }

    private static boolean enabled(int account, String key) {
        return JgSettingsStore.ghostEnabled(account, key);
    }

    public static boolean suppressRequest(int account, TLObject request) {
        if (request instanceof TL_stories.TL_stories_readStories || request instanceof TL_stories.TL_stories_incrementStoryViews) return JgStoryPrivacy.suppress(account, request);
        // JG: secret history receipts follow the same account-local read policy.
        if (request instanceof TLRPC.TL_messages_readEncryptedHistory
                || request instanceof TLRPC.TL_messages_readHistory
                || request instanceof TLRPC.TL_channels_readHistory
                || request instanceof TLRPC.TL_messages_readDiscussion
                || request instanceof TLRPC.TL_messages_readSavedHistory
                || request instanceof TLRPC.TL_messages_readMessageContents
                || request instanceof TLRPC.TL_channels_readMessageContents
                || request instanceof TLRPC.TL_messages_readMentions
) {
            return readGhost(account);
        }
        if (request instanceof TLRPC.TL_messages_setTyping) {
            return suppressAction(account, ((TLRPC.TL_messages_setTyping) request).action);
        }
        if (request instanceof TLRPC.TL_messages_setEncryptedTyping) {
            // JG: activity hiding is independent of the stock secret-chat READ contract.
            return ((TLRPC.TL_messages_setEncryptedTyping) request).typing
                    && enabled(account, JgSettingsStore.Keys.HIDE_TYPING);
        }
        return false;
    }

    static boolean suppressAction(int account, TLRPC.SendMessageAction action) {
        String key;
        if (action instanceof TLRPC.TL_sendMessageTypingAction) {
            key = JgSettingsStore.Keys.HIDE_TYPING;
        } else if (action instanceof TLRPC.TL_sendMessageRecordAudioAction
                || action instanceof TLRPC.TL_sendMessageRecordRoundAction
                || action instanceof TLRPC.TL_sendMessageRecordVideoAction) {
            key = JgSettingsStore.Keys.HIDE_RECORDING;
        } else if (action instanceof TLRPC.TL_sendMessageUploadPhotoAction
                || action instanceof TLRPC.TL_sendMessageUploadVideoAction
                || action instanceof TLRPC.TL_sendMessageUploadDocumentAction
                || action instanceof TLRPC.TL_sendMessageUploadAudioAction
                || action instanceof TLRPC.TL_sendMessageUploadRoundAction) {
            key = JgSettingsStore.Keys.HIDE_UPLOADING;
        } else if (action instanceof TLRPC.TL_sendMessageChooseStickerAction) {
            key = JgSettingsStore.Keys.HIDE_STICKER_ACTIVITY;
        } else if (action instanceof TLRPC.TL_sendMessageGamePlayAction) {
            key = JgSettingsStore.Keys.HIDE_GAME_ACTIVITY;
        } else if (action instanceof TLRPC.TL_sendMessageEmojiInteraction
                || action instanceof TLRPC.TL_sendMessageEmojiInteractionSeen) {
            key = JgSettingsStore.Keys.HIDE_EMOJI_ACTIVITY;
        } else {
            // JG: CANCEL/STOP, draft updates, contact/location choice, imports and calls stay stock.
            return false;
        }
        return enabled(account, key);
    }

    public static void applyPresence(int account, TLObject request) {
        if (request instanceof TL_account.updateStatus && enabled(account, JgSettingsStore.Keys.HIDE_ONLINE)) {
            ((TL_account.updateStatus) request).offline = true;
        }
    }

    // JG: integer MiB: <=2 / <=10 / <=50 / <200 / >=200; unknown/remote = base 11s.
    static int delaySeconds(long bytes) {
        if (bytes <= 2 * MIB) return 11;
        if (bytes <= 10 * MIB) return 12;
        if (bytes <= 50 * MIB) return 15;
        if (bytes < 200 * MIB) return 20;
        return 30;
    }

    // JG: keep automatic delay in the ordinary chat; explicit scheduling keeps stock UI.
    public static boolean isAutomatic(MessageObject message) {
        return message != null && message.messageOwner != null && message.messageOwner.params != null
                && message.messageOwner.params.containsKey(AUTO);
    }

    // JG: automatic Ghost delay uses server scheduling, unavailable to bot sessions.
    public static boolean isBotSession(int account) {
        TLRPC.User self = UserConfig.getInstance(account).getCurrentUser();
        return self != null && self.bot;
    }

    public static int forwardDate(int account, long peer, int explicitDate) {
        if (isBotSession(account) || explicitDate != 0 || DialogObject.isEncryptedDialog(peer)
                || !enabled(account, JgSettingsStore.Keys.DELAYED_SEND)) return explicitDate;
        return ConnectionsManager.getInstance(account).getCurrentTime() + delaySeconds(0);
    }

    public static void prepareSend(int account, SendMessagesHelper.SendMessageParams p) {
        if (isBotSession(account) || p.scheduleDate != 0 || p.retryMessageObject != null || p.peer == 0
                || DialogObject.isEncryptedDialog(p.peer) || p.ttl != 0
                || !enabled(account, JgSettingsStore.Keys.DELAYED_SEND)) return;
        // JG: only ordinary cloud sends. Template/ephemeral/poll paths are not scheduled messages.
        if (p.poll != null || p.pollSendParams != null || p.sendingStory != null
                || p.ephemeralReceiverBotId != 0 || p.replyToMsg != null && p.replyToMsg.isEphemeral()
                || p.quick_reply_shortcut != null || p.quick_reply_shortcut_id != 0
                || p.sendMessageChatArguments != null && (p.sendMessageChatArguments.welcomeMessageChatId != 0
                    || p.sendMessageChatArguments.quickReplyShortcut != null
                    || p.sendMessageChatArguments.quickReplyShortcutId != 0)) return;
        // JG: retained media/structured replies can wait for a NEW delivered-message anchor.
        // Native scheduled IDs are not delivered IDs; leave this special path stock (PENDING).
        if (p.params != null && (p.params.containsKey("jg_media_reply_anchor_v1")
                || p.params.containsKey(JgMediaReplyLink.PARENT))) return;
        if (p.params == null) p.params = new HashMap<>();
        p.params.put(AUTO, PENDING);
        p.scheduleDate = ConnectionsManager.getInstance(account).getCurrentTime() + delaySeconds(0);
    }

    static void uploaded(MessageObject object, long bytes) {
        HashMap<String, String> params = object.messageOwner.params;
        if (params != null && PENDING.equals(params.get(AUTO)) && bytes >= 0) {
            params.put(BYTES, Long.toString(bytes));
        }
    }

    static void finalizeSend(int account, TLObject request, List<MessageObject> objects) {
        if (isBotSession(account) || objects.isEmpty() || !supportsSchedule(request)) return;
        HashMap<String, String> first = objects.get(0).messageOwner.params;
        if (first == null || !first.containsKey(AUTO)) return; // Explicit scheduling is untouched.
        if (!PENDING.equals(first.get(AUTO))) {
            // JG: a file-reference retry/restart reuses the persisted date and random_id.
            setDate(request, objects.get(0).messageOwner.date);
            return;
        }
        long bytes = 0;
        for (MessageObject object : objects) {
            HashMap<String, String> params = object.messageOwner.params;
            // Never transform a mixed group containing an explicit/non-Ghost member.
            if (params == null || !PENDING.equals(params.get(AUTO))) return;
            try {
                long part = Long.parseLong(params.get(BYTES));
                if (part > 0) bytes = bytes > Long.MAX_VALUE - part ? Long.MAX_VALUE : bytes + part;
            } catch (RuntimeException ignored) {
                // Remote media/no trustworthy upload size: base 11s, never estimated duration/bitrate.
            }
        }
        int date = ConnectionsManager.getInstance(account).getCurrentTime() + delaySeconds(bytes);
        setDate(request, date);
        ArrayList<TLRPC.Message> rows = new ArrayList<>();
        ArrayList<MessageObject> changed = new ArrayList<>();
        for (MessageObject object : objects) {
            object.messageOwner.date = date;
            object.messageOwner.params.put(AUTO, Integer.toString(date));
            rows.add(object.messageOwner);
            changed.add(object);
        }
        // JG: stock storage queue owns disk IO. Keep native scheduled rows and UI date aligned.
        MessagesStorage.getInstance(account).putMessages(rows, false, true, false, 0, 1, 0);
        NotificationCenter.getInstance(account).postNotificationName(
                NotificationCenter.replaceMessagesObjects, objects.get(0).getDialogId(), changed);
    }

    private static boolean supportsSchedule(TLObject req) {
        return req instanceof TLRPC.TL_messages_sendMessage || req instanceof TLRPC.TL_messages_sendMedia
                || req instanceof TLRPC.TL_messages_sendMultiMedia || req instanceof TLRPC.TL_messages_sendInlineBotResult;
    }

    private static void setDate(TLObject request, int date) {
        if (request instanceof TLRPC.TL_messages_sendMessage) {
            TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) request;
            req.schedule_date = date; req.flags |= 1024;
        } else if (request instanceof TLRPC.TL_messages_sendMedia) {
            TLRPC.TL_messages_sendMedia req = (TLRPC.TL_messages_sendMedia) request;
            req.schedule_date = date; req.flags |= 1024;
        } else if (request instanceof TLRPC.TL_messages_sendMultiMedia) {
            TLRPC.TL_messages_sendMultiMedia req = (TLRPC.TL_messages_sendMultiMedia) request;
            req.schedule_date = date; req.flags |= 1024;
        } else if (request instanceof TLRPC.TL_messages_sendInlineBotResult) {
            TLRPC.TL_messages_sendInlineBotResult req = (TLRPC.TL_messages_sendInlineBotResult) request;
            req.schedule_date = date; req.flags |= 1024;
        }
    }
}
