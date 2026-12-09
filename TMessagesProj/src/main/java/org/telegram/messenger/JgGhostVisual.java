package org.telegram.messenger;

// JG: normal GIF/video ghosts share stock explicit downloads, never auto-stream previews.
public final class JgGhostVisual {
    public static boolean isGhost(MessageObject message) {
        return message != null && message.jgDeleted && !message.isSecretMedia()
                && (message.type == MessageObject.TYPE_VIDEO || message.type == MessageObject.TYPE_GIF)
                && message.getDocument() != null
                && JgSettingsStore.deletedMessagesEnabled(message.currentAccount);
    }

    public static boolean previewOnly(MessageObject message) {
        return isGhost(message) && !message.attachPathExists && !message.mediaExists;
    }

    public static void resolve(int account, long dialogId, int messageId,
                               Utilities.Callback<JgGhostMedia> callback) {
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            JgGhostMedia prepared = null;
            try {
                prepared = JgGhostMedia.refreshVisual(account, store.getVisualMessage(dialogId, messageId));
                if (prepared != null && prepared.filePath == null) prepared = null;
            } catch (Throwable t) {
                prepared = null;
                JgLog.force("JG visual resolve failed a" + account + " mid=" + messageId
                        + " reason=" + t.getClass().getSimpleName());
            }
            JgLog.force("JG visual ready a" + account + " mid=" + messageId
                    + " complete=" + (prepared != null));
            final JgGhostMedia result = prepared;
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }
    private JgGhostVisual() {}
}
