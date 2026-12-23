package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;

public final class JgProtectedContent {
    public static final String[] KEYS = {
        JgSettingsStore.Keys.PROTECTED_BYPASS, JgSettingsStore.Keys.PROTECTED_COPY,
        JgSettingsStore.Keys.PROTECTED_SAVE, JgSettingsStore.Keys.PROTECTED_SHARE,
        JgSettingsStore.Keys.PROTECTED_FORWARD, JgSettingsStore.Keys.PROTECTED_NO_AUTHOR,
        JgSettingsStore.Keys.PROTECTED_STORIES, JgSettingsStore.Keys.PROTECTED_CAPTURE,
        JgSettingsStore.Keys.RETAIN_EPHEMERAL, JgSettingsStore.Keys.REOPEN_EPHEMERAL
    };
    public static boolean enabled(int account, String key) {
        if (JgStoryArchive.ACCESS.equals(key)) return true;
        JgSettingsStore s = JgSettingsStore.account(account);
        return s.getBoolean(JgSettingsStore.Keys.PROTECTED_BYPASS, false)
                && s.getBoolean(key, !JgSettingsStore.Keys.PROTECTED_NO_AUTHOR.equals(key));
    }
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
    public static boolean localForward(MessageObject o) {
        return o != null && (o.jgDeleted || enabled(o, JgSettingsStore.Keys.PROTECTED_FORWARD)
                && (protectedMessage(o) || o.jgRetainedView || (retain(o.currentAccount) && ephemeral(o.messageOwner)
                    && o.messageOwner.media != null && (o.messageOwner.media.document != null || o.messageOwner.media.photo != null))));
    }
    public static boolean canAcquire(MessageObject o, String key) {
        if (o == null) return false;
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
        return MessageObject.isSecretMedia(m) || m != null
                && DialogObject.isEncryptedDialog(MessageObject.getDialogId(m))
                && m.media != null && (m.media.photo != null || m.media.document != null)
                && (m.ttl > 0 || m.media.ttl_seconds > 0);
    }
    public static boolean canArchive(TLRPC.Message message) {
        // history-clear actions reuse an original ID and have no message body.
        return message != null && !(message.action instanceof TLRPC.TL_messageActionHistoryClear)
                && !ephemeral(message)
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
