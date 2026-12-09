package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;
import java.io.File;

// JG: native round preview and playback have different availability; no invented playable file.
public final class JgGhostRound {
    public static boolean isGhost(MessageObject message) {
        return message != null && message.jgDeleted && message.isRoundVideo()
                && !message.isSecretMedia() && !message.isRoundOnce()
                && JgSettingsStore.deletedMessagesEnabled(message.currentAccount);
    }

    public static boolean previewOnly(MessageObject message) {
        return isGhost(message)
                && !message.attachPathExists && !message.mediaExists;
    }

    // JG: resolve and retain only complete original MP4 bytes on the existing account queue.
    // No native player/ChatActivity mutation or file I/O on the UI thread.
    public static void resolve(int account, long dialogId, int messageId,
                               Utilities.Callback<JgGhostMedia> callback) {
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            JgGhostMedia prepared = null;
            try {
                prepared = JgGhostMedia.refreshRound(account, store.getRoundMessage(dialogId, messageId));
                if (prepared != null && (prepared.filePath == null
                        || !MessageObject.isRoundVideoMessage(prepared.message))) prepared = null;
            } catch (Throwable t) {
                prepared = null;
                JgLog.force("JG round resolve failed a" + account + " mid=" + messageId
                        + " reason=" + t.getClass().getSimpleName());
            }
            JgLog.force("JG round ready a" + account + " mid=" + messageId
                    + " complete=" + (prepared != null)
                    + " mode=" + (prepared != null ? prepared.mode : "MISSING"));
            final JgGhostMedia result = prepared;
            AndroidUtilities.runOnUIThread(() -> callback.run(result));
        });
    }

    static void trace(int account, JgDeletedMessagesStore.DeletedMessage snapshot,
                      TLRPC.Message message, File resolved) {
        if (!"round".equals(snapshot.mediaType)) return;
        StringBuilder attributes = new StringBuilder("[");
        TLRPC.Document document = message.media != null ? message.media.document : null;
        if (document != null) {
            for (int i = 0; i < Math.min(32, document.attributes.size()); i++) {
                TLRPC.DocumentAttribute attribute = document.attributes.get(i);
                if (i > 0) attributes.append(',');
                attributes.append(attribute == null ? "null" : attribute.getClass().getSimpleName());
                if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                    attributes.append("{round_message=").append(attribute.round_message)
                            .append(",w=").append(attribute.w).append(",h=").append(attribute.h)
                            .append(",duration=").append(attribute.duration).append('}');
                }
            }
        }
        JgLog.force("JG ghost round prepare a" + account + " mid=" + snapshot.messageId
                + " round_message=" + (MessageObject.isRoundVideoMessage(message) ? "y" : "n")
                + " attributes=" + attributes.append(']')
                + " expectedBytes=" + (document != null ? document.size : 0)
                + " copy=" + file(snapshot.mediaPath) + " original=" + file(snapshot.localPath)
                + " resolved=" + (resolved != null ? "COMPLETE" : "MISSING_OR_PARTIAL"));
    }

    // Store queue only. No content, credentials or absolute paths in diagnostic output.
    private static String file(String path) {
        if (path == null || path.isEmpty()) return "none";
        try {
            File file = new File(path);
            return "{exists=" + file.isFile() + ",bytes=" + file.length()
                    + ",temp=" + file.getName().endsWith(".temp") + "}";
        } catch (Throwable t) {
            return "error=" + t.getClass().getSimpleName();
        }
    }

    private JgGhostRound() {}
}
