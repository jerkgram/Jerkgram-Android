package org.telegram.messenger;

import android.graphics.BitmapFactory;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.io.FileInputStream;

final class JgGhostPreview {
    private static final int MAX_BYTES = 256 * 1024;
    private byte[] best;
    private long pixels;

    static byte[] jpegBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 3 || bytes[0] != 1) return bytes;
        if (bytes[1] == 0 || bytes[2] == 0) return null;
        byte[] jpeg = new byte[Bitmaps.header.length + bytes.length - 3 + Bitmaps.footer.length];
        System.arraycopy(Bitmaps.header, 0, jpeg, 0, Bitmaps.header.length);
        System.arraycopy(bytes, 3, jpeg, Bitmaps.header.length, bytes.length - 3);
        System.arraycopy(Bitmaps.footer, 0, jpeg, Bitmaps.header.length + bytes.length - 3, Bitmaps.footer.length);
        jpeg[164] = bytes[1];
        jpeg[166] = bytes[2];
        return jpeg;
    }

    private void consider(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) return;
        byte[] image = jpegBytes(bytes);
        if (image == null) return;
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, b);
        long area = (long) b.outWidth * b.outHeight;
        if (b.outWidth > 0 && b.outHeight > 0 && area > pixels) {
            best = bytes; pixels = area;
        }
    }

    static byte[] prefer(byte[] first, byte[] second) {
        JgGhostPreview result = new JgGhostPreview();
        result.consider(first); result.consider(second);
        return result.best;
    }

    private void consider(File file) {
        if (file == null || !file.isFile() || file.length() <= 0 || file.length() > MAX_BYTES) return;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int n = 0, count;
            while (n < bytes.length && (count = in.read(bytes, n, bytes.length - n)) > 0) n += count;
            if (n == bytes.length && in.read() == -1) consider(bytes);
        } catch (Exception ignored) { }
    }

    // JG: the photo resolver already ranked the files. Compare inline bytes only once.
    static byte[] betterInlinePhoto(TLRPC.Message message, byte[] retained, long pixels) {
        JgGhostPreview result = new JgGhostPreview();
        result.pixels = pixels;
        result.consider(retained);
        if (message.media != null && message.media.photo != null) {
            java.util.ArrayList<TLRPC.PhotoSize> sizes = message.media.photo.sizes;
            for (int i = 0; i < Math.min(64, sizes.size()); i++) {
                TLRPC.PhotoSize size = sizes.get(i);
                if (size != null) result.consider(size.bytes);
            }
        }
        return result.best;
    }

    static byte[] best(int account, TLRPC.Message message, byte[] retained) {
        JgGhostPreview result = new JgGhostPreview();
        result.consider(retained);
        if (message == null || message.media == null) return result.best;
        java.util.ArrayList<TLRPC.PhotoSize> sizes = message.media.photo != null ? message.media.photo.sizes
                : message.media.document != null ? message.media.document.thumbs : null;
        FileLoader loader = FileLoader.getInstance(account);
        if (sizes != null) {
            for (int i = 0; i < Math.min(64, sizes.size()); i++) {
                TLRPC.PhotoSize size = sizes.get(i);
                if (size == null) continue;
                try {
                    result.consider(size.bytes);
                    if (size.localPath != null) result.consider(new File(size.localPath));
                    if (size.location != null && !(size instanceof TLRPC.TL_photoStrippedSize)
                            && !(size instanceof TLRPC.TL_photoPathSize)) {
                        result.consider(loader.getPathToAttach(size, null, false, false));
                        result.consider(loader.getPathToAttach(size, null, true, false));
                    }
                } catch (Throwable ignored) { /* Invalid optional thumb cannot discard other candidates. */ }
            }
        }
        if (message.media.document != null) {
            TLRPC.Document d = message.media.document;
            result.consider(new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "q_" + d.dc_id + "_" + d.id + ".jpg"));
        }
        return result.best;
    }
    private JgGhostPreview() { }
}
