package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;

// JG: operation-specific policy; raw Telegram protection, TTL and consumed flags remain authoritative.
public final class JgProtectedContent {
    public static final String[] KEYS = {
        JgSettingsStore.Keys.PROTECTED_BYPASS, JgSettingsStore.Keys.PROTECTED_COPY,
        JgSettingsStore.Keys.PROTECTED_SAVE, JgSettingsStore.Keys.PROTECTED_SHARE,
        JgSettingsStore.Keys.PROTECTED_FORWARD, JgSettingsStore.Keys.PROTECTED_NO_AUTHOR,
        JgSettingsStore.Keys.PROTECTED_STORIES, JgSettingsStore.Keys.PROTECTED_CAPTURE,
        JgSettingsStore.Keys.RETAIN_EPHEMERAL, JgSettingsStore.Keys.REOPEN_EPHEMERAL
    };
    public static boolean enabled(int account, String key) {
        if (JgStoryArchive.ACCESS.equals(key)) return true; // JG: explicit/local story archive acquisition.
        JgSettingsStore s = JgSettingsStore.account(account);
        return s.getBoolean(JgSettingsStore.Keys.PROTECTED_BYPASS, false)
                && s.getBoolean(key, !JgSettingsStore.Keys.PROTECTED_NO_AUTHOR.equals(key));
    }
    // JG: explicit chat override, isolated by account slot AND logged-in user. Zero inherits.
    private static String chatKey(int account,long dialog) {
        return "Jg_ProtectedChat_"+UserConfig.getInstance(account).getClientUserId()+"_"+dialog;
    }
    public static boolean enabled(int account,long dialog,String key) {
        if(dialog!=0 && (JgSettingsStore.Keys.PROTECTED_COPY.equals(key)
                || JgSettingsStore.Keys.PROTECTED_SAVE.equals(key)
                || JgSettingsStore.Keys.PROTECTED_SHARE.equals(key)
                || JgSettingsStore.Keys.PROTECTED_FORWARD.equals(key)
                || JgSettingsStore.Keys.PROTECTED_CAPTURE.equals(key))) {
            int mode=JgSettingsStore.account(account).getInt(chatKey(account,dialog),0);
            if(mode!=0)return mode>0;
        }
        return enabled(account,key);
    }
    public static boolean enabled(MessageObject object,String key) {
        return object!=null && enabled(object.currentAccount,object.getDialogId(),key);
    }
    public static void setChatAllowed(int account,long dialog,boolean allowed) {
        JgSettingsStore.account(account).setInt(chatKey(account,dialog),allowed?1:-1);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgProtectedChatChanged,account,dialog);
    }
    public static boolean protectedMessage(MessageObject o) {
        return o != null && o.messageOwner != null && (DialogObject.isEncryptedDialog(o.getDialogId()) || o.jgRetainedView || o.messageOwner.noforwards
                || MessagesController.getInstance(o.currentAccount).isPeerNoForwards(o.getDialogId()));
    }
    // JG: deleted ordinary messages require local-copy forwarding instead of a stale server ID.
    public static boolean localForward(MessageObject o) {
        // JG: a deleted server ID cannot be forwarded. Always intercept it; the
        // copy sender separately validates protected-source permission and file completeness.
        return o != null && (o.jgDeleted || enabled(o, JgSettingsStore.Keys.PROTECTED_FORWARD)
                && (protectedMessage(o) || o.jgRetainedView || (retain(o.currentAccount) && ephemeral(o.messageOwner)
                    && o.messageOwner.media != null && (o.messageOwner.media.document != null || o.messageOwner.media.photo != null))));
    }
    // JG: forwarding an ordinary local copy does not depend on the protected-chat
    // override. Also covers ordinary media in mixed selections with deleted messages.
    public static boolean canAcquire(MessageObject o, String key) {
        // JG: local speech reads an authorized message locally; it is not export/forward.
        if (o == null) return false;
        // JG: one-time resources follow the explicit retention setting.
        if (ephemeral(o.messageOwner) && !retain(o.currentAccount)) return false;
        if (JgLocalSpeech.ACCESS.equals(key)) return JgLocalSpeech.available(o);
        return o != null && (enabled(o, key) || JgSettingsStore.Keys.PROTECTED_FORWARD.equals(key)
                && !protectedMessage(o) && !ephemeral(o.messageOwner));
    }
    public static boolean allow(MessageObject o, String key) {
        return o != null && (!ephemeral(o.messageOwner) || retain(o.currentAccount))
                && enabled(o, key) && (protectedMessage(o) || ephemeral(o.messageOwner));
    }
    public static boolean ephemeral(TLRPC.Message m) {
        // JG: use Telegram's own owner for photo/video/voice/round TTL semantics. Keeping a
        // second approximation here can miss protected view-once media.
        // JG: secret-chat timers live on the message, including audio/documents.
        return MessageObject.isSecretMedia(m) || m != null
                && DialogObject.isEncryptedDialog(MessageObject.getDialogId(m))
                && m.media != null && (m.media.photo != null || m.media.document != null)
                && (m.ttl > 0 || m.media.ttl_seconds > 0);
    }
    // JG: chat-wide auto-delete (ttl_period) expires the server history, not the
    // client's retained copy. Keep the original timestamp/TTL in serialized data.
    // Per-message secret/view-once media still use the separate retention policy.
    public static boolean canArchive(TLRPC.Message message) {
        return message != null && !ephemeral(message)
                && !(DialogObject.isEncryptedDialog(MessageObject.getDialogId(message)) && message.ttl > 0);
    }
    public static boolean retain(int account) { return enabled(account, JgSettingsStore.Keys.RETAIN_EPHEMERAL); }
    public static boolean reopen(int account) { return enabled(account, JgSettingsStore.Keys.REOPEN_EPHEMERAL); }
    public static boolean preserveEphemeral(int account) { return retain(account) && reopen(account); }
    public static boolean capture(int account) { return enabled(account, JgSettingsStore.Keys.PROTECTED_CAPTURE); }
    public static boolean story(int account, TL_stories.StoryItem item) {
        return item != null && item.media != null && enabled(account, JgSettingsStore.Keys.PROTECTED_STORIES);
    }
    private JgProtectedContent() {}
}
