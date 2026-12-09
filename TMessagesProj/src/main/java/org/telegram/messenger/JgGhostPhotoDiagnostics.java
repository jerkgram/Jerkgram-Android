package org.telegram.messenger;

import android.graphics.BitmapFactory;
import org.telegram.tgnet.TLRPC;
import java.io.File;

// JG: diagnostic only. File metadata/bounds on store queue; bind only reads prepared objects.
public final class JgGhostPhotoDiagnostics {
    private static String sizes(TLRPC.Message message) {
        StringBuilder result = new StringBuilder("[");
        if (message != null && message.media != null && message.media.photo != null) {
            java.util.ArrayList<TLRPC.PhotoSize> sizes = message.media.photo.sizes;
            for (int i = 0; i < Math.min(64, sizes.size()); i++) {
                TLRPC.PhotoSize size = sizes.get(i);
                if (i > 0) result.append(',');
                result.append(size == null ? "null" : size.type + ":" + size.w + "x" + size.h
                        + ":size=" + size.size + ":" + size.getClass().getSimpleName());
            }
            if (sizes.size() > 64) result.append(",truncated,total=").append(sizes.size());
        }
        return result.append(']').toString();
    }

    // Called only by queue-side capture/prepare. DB size is distinct from actual file size.
    private static String file(String path) {
        if (path == null || path.isEmpty()) return "none";
        try {
            File file = new File(path);
            boolean exists = file.isFile();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            if (exists && file.canRead()) BitmapFactory.decodeFile(path, bounds);
            return "{exists=" + exists + ",read=" + file.canRead() + ",bytes=" + file.length()
                    + ",bounds=" + bounds.outWidth + "x" + bounds.outHeight + ",mime=" + bounds.outMimeType + "}";
        } catch (Throwable t) {
            return "error=" + t.getClass().getSimpleName();
        }
    }

    // JG: exact photo endpoints/outcome; delegates to the byte-preserving, opened-file photo copier.
    static boolean copy(int account, int mid, File source, File destination) {
        long expected = source.length();
        try {
            copyResult(account, mid, source, destination, expected, "BEGIN");
            JgGhostPhotoFiles.copy(source, destination);
            copyResult(account, mid, source, destination, destination.length(), "OK");
            return true;
        } catch (Throwable t) {
            String reason = t.getClass().getSimpleName();
            // JG: only copier's fixed diagnostic messages/errno, never arbitrary exception data.
            String detail = t.getMessage();
            if (detail != null && detail.startsWith("Snapshot ")) {
                reason += ":" + detail;
            } else if (detail != null) {
                for (String errno : new String[]{"EACCES", "ENOSPC", "EROFS", "EIO", "ENOENT"}) {
                    if (detail.contains(errno)) { reason += ":" + errno; break; }
                }
            }
            copyResult(account, mid, source, destination, expected, "FAIL:" + reason);
            return false;
        }
    }

    static void copyResult(int account, int mid, File source, File destination, long bytes, String result) {
        JgLog.force("JG capture copy mid=" + mid + ": a=" + account
                + " src=" + (source != null ? source.getAbsolutePath() : "NONE")
                + " dst=" + (destination != null ? destination.getAbsolutePath() : "NONE")
                + " bytes=" + bytes + " result=" + result);
    }

    static void expect(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        try {
            File destination = snapshot.mediaPath != null ? new File(snapshot.mediaPath) : null;
            JgLog.force("JG ghost photo mid=" + snapshot.messageId + ": a=" + account
                    + " expect dst=" + (destination != null ? destination.getAbsolutePath() : "NONE")
                    + " exists=" + (destination != null && destination.isFile() ? "y" : "n")
                    + " size=" + (destination != null ? destination.length() : 0));
        } catch (Throwable t) {
            JgLog.force("JG ghost photo mid=" + snapshot.messageId + ": expect error=" + t.getClass().getSimpleName());
        }
    }

    static void capture(int account, int mid, TLRPC.Message message, File source, File destination) {
        JgLog.force("JG ghost photo capture a" + account + " mid=" + mid + " sizes=" + sizes(message)
                + " original=" + file(source != null ? source.getAbsolutePath() : null)
                + " copy=" + file(destination != null ? destination.getAbsolutePath() : null));
    }

    static void prepare(int account, JgDeletedMessagesStore.DeletedMessage snapshot, TLRPC.Message message) {
        JgLog.force("JG ghost photo prepare a" + account + " mid=" + snapshot.messageId
                + " sizes=" + sizes(message) + " dbBytes=" + snapshot.mediaSize
                + " copy=" + file(snapshot.mediaPath) + " original=" + file(snapshot.localPath));
    }

    private static String location(ImageLocation location) {
        if (location == null) return "none";
        if (location.path != null) return "local";
        if (location.photoSize instanceof TLRPC.TL_photoStrippedSize) return "stripped";
        if (location.photo != null || location.location != null) return "getForPhoto/remote";
        return "other";
    }

    // Diagnostic signature prevents repeat logs on same-cell/same-media binds. Zero file I/O.
    public static String bind(MessageObject message, ImageReceiver image, TLRPC.PhotoSize selected, String previous) {
        if (!JgLog.isVerboseEnabled()) return null; // JG: avoid diagnostic strings on every recycled-cell bind.
        if (message == null || !message.jgDeleted || message.type != MessageObject.TYPE_PHOTO) return null;
        String signature = "a" + message.currentAccount + " mid=" + message.getId()
                + " ImageLocation={media=" + location(image.getMediaLocation())
                + ",image=" + location(image.getImageLocation()) + ",thumb=" + location(image.getThumbLocation())
                + "} selected=" + (selected == null ? "none" : selected.type + ":" + selected.w + "x" + selected.h
                + ":size=" + selected.size) + " attach=" + message.attachPathExists;
        if (!signature.equals(previous)) JgLog.force("JG ghost photo bind " + signature);
        return signature;
    }

    private JgGhostPhotoDiagnostics() {}
}
