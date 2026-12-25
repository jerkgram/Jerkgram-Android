package org.telegram.messenger;

import android.graphics.BitmapFactory;
import org.telegram.tgnet.TLRPC;
import java.io.File;

public final class JgGhostPhoto {
    public static final class Result {
        public File file;
        public int width, height;
        public String sizes = "[]";
        private long area;
        void consider(File candidate) {
            if (candidate == null || candidate.equals(file) || !candidate.isFile() || !candidate.canRead()) return;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(candidate.getAbsolutePath(), bounds);
            long pixels = (long) bounds.outWidth * bounds.outHeight;
            if (bounds.outWidth > 0 && bounds.outHeight > 0 && pixels > area) {
                file = candidate; width = bounds.outWidth; height = bounds.outHeight; area = pixels;
            }
        }
    }
    public static Result find(int account, TLRPC.Message message, String copy, String original) {
        Result result = new Result();
        try {
            if (copy != null) result.consider(new File(copy));
            if (message != null) result.consider(JgReceivedMedia.retainedFile(
                    account, MessageObject.getDialogId(message), message.id, message));
            if (original != null) result.consider(new File(original));
            if (message != null && message.attachPath != null && !message.attachPath.isEmpty()) result.consider(new File(message.attachPath));
            if (message != null && message.media != null && message.media.photo != null) {
                StringBuilder sizes = new StringBuilder("[");
                FileLoader loader = FileLoader.getInstance(account);
                int count = Math.min(64, message.media.photo.sizes.size());
                for (int i = 0; i < count; i++) {
                    TLRPC.PhotoSize size = message.media.photo.sizes.get(i);
                    if (size == null) continue;
                    if (sizes.length() > 1) sizes.append(',');
                    sizes.append(size.type).append(' ').append(size.w).append('x').append(size.h);
                    if (size.localPath != null) result.consider(new File(size.localPath));
                    if (size.location == null || size instanceof TLRPC.TL_photoStrippedSize
                            || size instanceof TLRPC.TL_photoPathSize) continue;
                    result.consider(JgGhostPaths.mapped(account, size));
                    result.consider(loader.getPathToAttach(size, null, true, false));
                    String base = FileLoader.getAttachFileName(size);
                    result.consider(new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_IMAGE), base));
                    result.consider(new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), base));
                }
                result.sizes = sizes.append(']').toString();
            }
        } catch (Throwable t) {
            JgLog.w("JG ghost photo resolve failed: " + t.getClass().getSimpleName());
        }
        return result;
    }
    public static void trace(int mid, Result result, String source) {
        JgLog.force("JG ghost photo mid=" + mid + ": sizes available=" + result.sizes
                + ", selected=[x " + result.width + "x" + result.height + "], source=" + source);
    }
    private JgGhostPhoto() {}
}
