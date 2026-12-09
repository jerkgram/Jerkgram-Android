package org.telegram.messenger;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import java.io.File;

// JG: ghost paths belong to the snapshot account, never UserConfig.selectedAccount.
final class JgGhostPaths {
    static File mapped(int account, TLObject object) {
        long id;
        int dc, type;
        if (object instanceof TLRPC.PhotoSize) {
            TLRPC.PhotoSize size = (TLRPC.PhotoSize) object;
            if (size.location == null) return null;
            id = size.location.volume_id;
            dc = size.location.dc_id + (size.location.local_id << 16);
            type = size.location.key != null || id == Integer.MIN_VALUE && size.location.local_id < 0 || size.size < 0
                    ? FileLoader.MEDIA_DIR_CACHE : FileLoader.MEDIA_DIR_IMAGE;
        } else if (object instanceof TLRPC.Document) {
            TLRPC.Document doc = (TLRPC.Document) object;
            id = doc.id; dc = doc.dc_id;
            type = doc.key != null ? FileLoader.MEDIA_DIR_CACHE : MessageObject.isVoiceDocument(doc)
                    ? FileLoader.MEDIA_DIR_AUDIO : MessageObject.isVideoDocument(doc)
                    ? FileLoader.MEDIA_DIR_VIDEO : FileLoader.MEDIA_DIR_DOCUMENT;
        } else return null;
        String path = id == 0 ? null : FileLoader.getInstance(account).getFileDatabase().getPath(id, dc, type, false);
        return path == null ? null : new File(path);
    }
    private JgGhostPaths() {}
}
