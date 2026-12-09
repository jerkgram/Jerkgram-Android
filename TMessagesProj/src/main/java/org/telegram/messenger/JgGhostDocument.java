package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;
import java.io.File;

// JG: complete local round/voice media only; never promote an unfinished download to playback.
final class JgGhostDocument {
    static boolean complete(File file, TLRPC.Document document) {
        return file != null && !file.getName().endsWith(".temp") && file.isFile()
                && file.canRead() && file.length() > 0
                && (document.size <= 0 || file.length() >= document.size);
    }

    static File find(int account, TLRPC.Message message, String copy, String original) {
        // JG: filesystem/cache failures preserve the fallback chain, never escape restore.
        try {
        TLRPC.Document document = message.media.document;
        // JG: resolve the independent receipt archive before Telegram's evictable cache.
        File received = JgReceivedMedia.retainedFile(account, MessageObject.getDialogId(message), message.id, message);
        if (complete(received, document)) return received;
        String[] paths = {copy, original, message.attachPath, document.localPath};
        for (String path : paths) {
            File file = path == null || path.isEmpty() ? null : new File(path);
            if (complete(file, document)) return file;
        }
        FileLoader loader = FileLoader.getInstance(account);
        File file = JgGhostPaths.mapped(account, document);
        if (complete(file, document)) return file;
        file = loader.getPathToAttach(document, null, true, false);
        if (complete(file, document)) return file;
        String base = FileLoader.getAttachFileName(document);
        int[] dirs = {FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_AUDIO,
                FileLoader.MEDIA_DIR_DOCUMENT, FileLoader.MEDIA_DIR_CACHE};
        for (int dir : dirs) {
            file = new File(FileLoader.getDirectory(dir), base);
            if (complete(file, document)) return file;
        }
        return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private JgGhostDocument() {}
}
