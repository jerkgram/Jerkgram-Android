package org.telegram.messenger;

import android.graphics.BitmapFactory;
import android.util.Base64;

import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

// JG: prepares detached snapshot media on the store queue. No disk work at bind/injection.
public final class JgGhostMedia {
    private static final int MAX_RAW_BYTES = 4 * 1024 * 1024;
    private static final int MAX_THUMB_BYTES = 256 * 1024;

    public final TLRPC.Message message;
    public final String filePath;
    public final String mode;
    public final boolean fromRaw;
    public int retainedTtl; // JG: presentation marker survives clearing the detached timer.

    JgGhostMedia(TLRPC.Message message, String filePath, String mode, boolean fromRaw) {
        this.message = message;
        this.filePath = filePath;
        this.mode = mode;
        this.fromRaw = fromRaw;
    }

    // JG: capture only loaded in-memory IDs on UI; queue never inspects mutable chat lists.
    public static final class Window {
        private int oldestRealId = Integer.MAX_VALUE;
        private int newestId = Integer.MIN_VALUE;
        private final long dialogId;
        private final boolean allowNewer;
        private final java.util.HashSet<Integer> loadedIds = new java.util.HashSet<>();

        public Window(java.util.ArrayList<MessageObject> loaded) {
            this(loaded, 0, true);
        }

        // JG: message IDs are comparable only inside their own dialog namespace.
        public Window(java.util.ArrayList<MessageObject> loaded, long dialogId, boolean allowNewer) {
            this.dialogId = dialogId;
            this.allowNewer = allowNewer;
            for (MessageObject message : loaded) {
                if (message == null || message.messageOwner == null
                        || (dialogId != 0 && message.getDialogId() != dialogId)) continue;
                include(message.getId());
            }
        }

        public void include(int messageId) {
            if (messageId == 0 || messageId < 0 && !DialogObject.isEncryptedDialog(dialogId)) return;
            loadedIds.add(messageId);
            oldestRealId = Math.min(oldestRealId, messageId);
            newestId = Math.max(newestId, messageId);
        }

        public int oldestId() {
            return DialogObject.isEncryptedDialog(dialogId) && allowNewer && !loadedIds.isEmpty()
                    ? Integer.MIN_VALUE : oldestRealId;
        }
        public int newestId() {
            return !DialogObject.isEncryptedDialog(dialogId) && allowNewer ? Integer.MAX_VALUE : newestId;
        }

        public boolean includes(int messageId) {
            return loadedIds.contains(messageId)
                    || (messageId >= oldestId() && messageId <= newestId());
        }
    }

    public boolean rendered() {
        return !"LABEL".equals(mode);
    }

    // JG: a round still is rendered media, but must not advertise a complete video file.
    public boolean mediaExists() {
        return rendered() && !"ROUND_PREVIEW".equals(mode) && !"DOCUMENT_PREVIEW".equals(mode)
                && !"SERVICE".equals(mode);
    }

    // JG: a native document still is not a downloadable/playable deleted original.
    public static boolean previewOnly(MessageObject message) {
        return message != null && message.jgDeleted && message.getDocument() != null
                && !message.attachPathExists && !message.mediaExists;
    }

    // JG: only verified retained visual documents; rounds retain their tested route.
    public static boolean localVideo(MessageObject message) {
        return message != null && message.jgDeleted && message.attachPathExists
                && (message.type == MessageObject.TYPE_VIDEO || message.type == MessageObject.TYPE_GIF)
                && message.messageOwner != null && message.messageOwner.attachPath != null
                && !message.messageOwner.attachPath.isEmpty();
    }

    public static JgGhostMedia prepare(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        // JG: exact restore endpoint on store queue, including prepared-cache hits.
        if ("photo".equals(snapshot.mediaType)) JgGhostPhotoDiagnostics.expect(account, snapshot);
        // JG: cache preparation off main; cloning a prepared TL keeps UI objects detached.
        JgGhostMedia cached = JgGhostMediaCache.get(account, snapshot);
        if (cached != null) return cached;
        JgGhostMedia prepared = prepareUncached(account, snapshot);
        // JG: round still thumbs have local-only TL fields; keep each UI owner detached.
        JgGhostMediaCache.put(account, snapshot, prepared);
        return prepared;
    }

    // JG: automatic original completion invalidates the old preview, on store queue only.
    static JgGhostMedia refreshOriginal(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        if (snapshot == null) return null;
        JgGhostMedia prepared = prepareUncached(account, snapshot);
        JgGhostMediaCache.put(account, snapshot, prepared);
        return prepared;
    }

    // JG: round-only refresh after a completed download must bypass a cached local still.
    static JgGhostMedia refreshRound(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        if (snapshot == null || !"round".equals(snapshot.mediaType)) return null;
        JgGhostMedia prepared = prepareUncached(account, snapshot);
        JgGhostMediaCache.put(account, snapshot, prepared);
        return prepared;
    }

    // JG: refresh only the downloaded original; retained rounds keep their existing resolver.
    static JgGhostMedia refreshVisual(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        if (snapshot == null || !("video".equals(snapshot.mediaType) || "gif".equals(snapshot.mediaType))) return null;
        JgGhostMedia prepared = prepareUncached(account, snapshot);
        JgGhostMediaCache.put(account, snapshot, prepared);
        return prepared;
    }

    private static JgGhostMedia prepareUncached(int account, JgDeletedMessagesStore.DeletedMessage snapshot) {
        TLRPC.Message message = deserialize(account, snapshot.raw);
        boolean fromRaw = message != null;
        if (message == null) {
            message = new TLRPC.TL_message();
        }
        message.dialog_id = snapshot.dialogId;
        if (!JgProtectedContent.canArchive(message)) return new JgGhostMedia(message, null, "LABEL", true);
        if (DialogObject.isEncryptedDialog(snapshot.dialogId)) {
            message.random_id = JgDeletedMessagesStore.getInstance(account).secretRandomId(snapshot.dialogId, snapshot.messageId);
        }
        JgDeletedIdentity.restoreOutgoing(account, message, snapshot.out, snapshot.senderId, snapshot.dialogId);
        // JG: native service text/layout comes from the action, not message.message.
        // No synthetic photo/document or action replay when restoring a notification.
        if (fromRaw && message.action != null) {
            return new JgGhostMedia(message, null, "SERVICE", true);
        }
        // JG: text/entities and non-file native media (contact/location/poll/webpage)
        // already live in the original TL snapshot; do not erase them as missing files.
        if (fromRaw && snapshot.mediaType == null) {
            message.attachPath = "";
            boolean nativeMedia = message.media != null && !(message.media instanceof TLRPC.TL_messageMediaEmpty);
            return new JgGhostMedia(message, null, nativeMedia ? "NATIVE" : "LABEL", true);
        }
        // JG: separate actual copy bytes/bounds from stale SQLite metadata before resolution.
        if ("photo".equals(snapshot.mediaType)) JgGhostPhotoDiagnostics.prepare(account, snapshot, message);
        // JG: photo resolution may recover a larger cached original before clearing attachPath.
        JgGhostPhoto.Result photoSelection = "photo".equals(snapshot.mediaType)
                ? JgGhostPhoto.find(account, message, snapshot.mediaPath, snapshot.localPath) : null;
// JG: resolve complete native document before clearing the serialized original path.
        File documentFile = message.media != null && message.media.document != null
                ? JgGhostDocument.find(account, message, snapshot.mediaPath, snapshot.localPath) : null;
        if ("round".equals(snapshot.mediaType)) {
            JgLog.force("JG ghost round mid=" + snapshot.messageId + ": roundAttr="
                    + MessageObject.isRoundVideoMessage(message) + ", complete=" + (documentFile != null));
        }
        if (message.media != null && message.media.document != null && !"voice".equals(snapshot.mediaType)) {
            JgLog.force("JG native media prepare a" + account + " mid=" + snapshot.messageId
                    + " type=" + snapshot.mediaType + " expected=" + message.media.document.size
                    + " resolvedBytes=" + (documentFile != null ? documentFile.length() : 0)
                    + " complete=" + (documentFile != null));
        }
        // JG: diagnose full document attributes and actual resolution before clearing raw path.
        JgGhostRound.trace(account, snapshot, message, documentFile);
        // Never let the serialized Telegram attachPath win over the retained JG copy.
        message.attachPath = "";
        try {
            String path = usable(snapshot.mediaPath) ? snapshot.mediaPath : null;
            String mode = path != null ? "COPY" : "PATH";
            if (path == null && usable(snapshot.localPath)) {
                path = snapshot.localPath;
            }
            // JG: recover full photo bytes before considering stripped previews. Queue-side only.
            String inlinePhoto = null;
            try {
                inlinePhoto = fullPhotoBytes(account, snapshot, message, photoSelection);
            } catch (Throwable t) {
                // JG: optional full-byte recovery cannot discard an otherwise usable local photo.
                JgLog.force("JG ghost photo full-byte recovery failed mid=" + snapshot.messageId
                        + " reason=" + t.getClass().getSimpleName());
            }
            if (inlinePhoto != null) {
                String retained = JgDeletedMessagesStore.getInstance(account).retainGhostPhoto(snapshot, new File(inlinePhoto));
                path = retained != null ? retained : inlinePhoto;
                mode = retained != null ? "COPY" : "INLINE";
                photoSelection = JgGhostPhoto.find(account, message, path, snapshot.localPath);
            }
            // JG: prefer the largest actual local image; upgrade a previously small retained copy.
            if (photoSelection != null && photoSelection.file != null) {
                path = photoSelection.file.getAbsolutePath();
                mode = path.equals(snapshot.mediaPath) ? "COPY" : "PATH";
                if (!"COPY".equals(mode)) {
                    String retained = JgDeletedMessagesStore.getInstance(account).retainGhostPhoto(snapshot, photoSelection.file);
                    if (retained != null) { path = retained; mode = "COPY"; }
                }
                JgGhostPhoto.trace(snapshot.messageId, photoSelection, "COPY".equals(mode) ? "COPY" : "ORIG");
            }
            // JG: incomplete legacy round/voice copies fall back to a still, never a broken player.
            // JG: videos/GIFs/audio/files/stickers also require a complete document, never a thumbnail.
            if (message.media != null && message.media.document != null) {
                path = documentFile != null ? documentFile.getAbsolutePath() : null;
                mode = path != null && path.equals(snapshot.mediaPath) ? "COPY" : "PATH";
                if (path != null && !"COPY".equals(mode)) {
                    String retained = JgDeletedMessagesStore.getInstance(account)
                            .retainGhostDocument(snapshot, documentFile, message.media.document);
                    if (retained != null) { path = retained; mode = "COPY"; }
                }
            }
            // JG: keep native video/GIF/round metadata and album identity for still-only media.
            if (path == null && message.media != null && message.media.document != null
                    && ("round".equals(snapshot.mediaType) || "video".equals(snapshot.mediaType)
                    || "gif".equals(snapshot.mediaType))) {
                TLRPC.Document document = message.media.document;
                document.localPath = null;
                String still = preview(account, snapshot, message);
                if (still != null) {
                    BitmapFactory.Options bounds = imageBounds(still);
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        document.thumbs.clear();
                        int w = snapshot.mediaW > 0 ? snapshot.mediaW : bounds.outWidth;
                        int h = snapshot.mediaH > 0 ? snapshot.mediaH : bounds.outHeight;
                        document.thumbs.add(size(still, w, h));
                        document.video_thumbs.clear();
                        return new JgGhostMedia(message, null,
                                "round".equals(snapshot.mediaType) ? "ROUND_PREVIEW" : "DOCUMENT_PREVIEW", fromRaw);
                    }
                }
                if (!"round".equals(snapshot.mediaType)) {
                    // JG: original document identity remains downloadable even without a still.
                    // Dimensions are layout metadata; no generated image or conversion.
                    if (snapshot.mediaW > 0 && snapshot.mediaH > 0) {
                        document.thumbs.clear();
                        document.thumbs.add(size(null, snapshot.mediaW, snapshot.mediaH));
                    }
                    return new JgGhostMedia(message, null, "DOCUMENT_PREVIEW", fromRaw);
                }
                // No usable round still: keep its tested fallback unchanged.
                message.media = null;
                message.flags &= ~TLRPC.MESSAGE_FLAG_HAS_MEDIA;
                return new JgGhostMedia(message, null, "LABEL", fromRaw);
            }
            if (message.media instanceof TLRPC.TL_messageMediaDocument && message.media.document != null) {
                TLRPC.Document document = message.media.document;
                // Old captures could save q_*.jpg as a video. A preview is never a playable file.
                if (path != null && documentFileMatches(path, document)) {
                    // JG: preserve TL_documentAttributeAudio.voice through the same native path.
                    traceVoice(snapshot, message, fromRaw, "COPY".equals(mode) ? "COPY" : "PATH");
                    // JG: retain the best existing still for complete videos too; remote thumbs may be gone.
                    if ("round".equals(snapshot.mediaType) || "video".equals(snapshot.mediaType)
                            || "gif".equals(snapshot.mediaType)) {
                        try {
                            String still = preview(account, snapshot, message);
                            if (still != null) {
                                BitmapFactory.Options b = imageBounds(still);
                                document.thumbs.clear();
                                document.thumbs.add(size(still, snapshot.mediaW > 0 ? snapshot.mediaW : b.outWidth,
                                        snapshot.mediaH > 0 ? snapshot.mediaH : b.outHeight));
                                document.video_thumbs.clear();
                            }
                        } catch (Throwable t) {
                            // JG: optional still failure must never discard a valid full video.
                            JgLog.force("JG document still unavailable mid=" + snapshot.messageId
                                    + " reason=" + t.getClass().getSimpleName());
                        }
                    }
                    document.localPath = path;
                    message.attachPath = path;
                    return new JgGhostMedia(message, path, mode, fromRaw);
                }
            } else if ("photo".equals(snapshot.mediaType) && path != null) {
                BitmapFactory.Options bounds = imageBounds(path);
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    if (!(message.media instanceof TLRPC.TL_messageMediaPhoto) || message.media.photo == null) {
                        message.media = photo(path, bounds.outWidth, bounds.outHeight);
                    } else {
                        // All selected sizes point to the retained file; no stale remote thumbnail.
                        message.media.photo.sizes.clear();
                        message.media.photo.sizes.add(size(path, bounds.outWidth, bounds.outHeight));
                    }
                    message.attachPath = path;
                    return new JgGhostMedia(message, path, mode, fromRaw);
                }
            }
            // JG: missing bytes do not erase a real document's voice/audio attributes.
            // FileLoader and the recovery coordinator can still complete this exact owner.
            if (fromRaw && message.media != null && message.media.document != null) {
                message.media.document.localPath = null;
                message.attachPath = "";
                return new JgGhostMedia(message, null, "DOCUMENT_PREVIEW", true);
            }
            traceVoice(snapshot, message, fromRaw, "MISSING");
            // JG: without usable TL document metadata, only a decoded still image is safe.
            if (path != null && (!fromRaw || imageBounds(path).outWidth > 0)) {
                BitmapFactory.Options bounds = imageBounds(path);
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    message.media = photo(path, bounds.outWidth, bounds.outHeight);
                    return new JgGhostMedia(message, null, "THUMB", fromRaw);
                }
            }
            if (photoSelection != null && photoSelection.file == null) JgGhostPhoto.trace(snapshot.messageId, photoSelection, "THUMB");
            String preview = preview(account, snapshot, message);
            if (preview != null) {
                BitmapFactory.Options bounds = imageBounds(preview);
                // A real preview is displayed as a still photo, never a fabricated document/video.
                message.media = photo(preview, bounds.outWidth, bounds.outHeight);
                // JG: album layout uses original proportions, not rounded stripped-thumbnail bounds.
                if ("photo".equals(snapshot.mediaType) && snapshot.mediaW > 0 && snapshot.mediaH > 0) {
                    TLRPC.PhotoSize layoutSize = message.media.photo.sizes.get(0);
                    layoutSize.w = snapshot.mediaW;
                    layoutSize.h = snapshot.mediaH;
                }
                return new JgGhostMedia(message, null, "THUMB", fromRaw);
            }
        } catch (Throwable t) {
            JgLog.w("JG ghost media prepare failed mid=" + snapshot.messageId + ": " + t.getClass().getSimpleName());
        }
        // Remove unusable native media before MessageObject determines type/layout.
        message.media = null;
        message.flags &= ~TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        return new JgGhostMedia(message, null, "LABEL", fromRaw);
    }

    // JG: only decoded bytes covering the largest declared photo can replace a full copy.
    private static String fullPhotoBytes(int account, JgDeletedMessagesStore.DeletedMessage snapshot,
                                        TLRPC.Message message, JgGhostPhoto.Result selected) throws Exception {
        if (!"photo".equals(snapshot.mediaType) || snapshot.thumbB64 == null
                || snapshot.thumbB64.length() > MAX_THUMB_BYTES * 4 / 3 + 4
                || message.media == null || message.media.photo == null) return null;
        long requiredPixels = 0;
        for (TLRPC.PhotoSize size : message.media.photo.sizes) {
            if (size != null && !(size instanceof TLRPC.TL_photoStrippedSize)
                    && !(size instanceof TLRPC.TL_photoPathSize)) {
                requiredPixels = Math.max(requiredPixels, (long) size.w * size.h);
            }
        }
        if (requiredPixels <= 0 || (selected != null && selected.file != null
                && (long) selected.width * selected.height >= requiredPixels)) return null;
        byte[] bytes;
        try { bytes = Base64.decode(snapshot.thumbB64, Base64.NO_WRAP); }
        catch (IllegalArgumentException ignored) { return null; }
        if (bytes.length == 0 || bytes.length > MAX_THUMB_BYTES) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                || (long) bounds.outWidth * bounds.outHeight < requiredPixels) return null;
        JgLog.force("JG ghost photo full bytes mid=" + snapshot.messageId + " bytes=" + bytes.length
                + " dimensions=" + bounds.outWidth + "x" + bounds.outHeight);
        return preview(account, snapshot, message);
    }

    private static void traceVoice(JgDeletedMessagesStore.DeletedMessage snapshot,
                                   TLRPC.Message message, boolean fromRaw, String file) {
        if ("voice".equals(snapshot.mediaType)) {
            JgLog.force("JG ghost voice mid=" + snapshot.messageId + ": raw=" + (fromRaw ? "y" : "n")
                    + ", voiceAttr=" + (MessageObject.isVoiceMessage(message) ? "y" : "n") + ", file=" + file);
        }
    }

    static TLRPC.Message deserialize(int account, byte[] raw) {
        if (raw == null || raw.length < 4 || raw.length > MAX_RAW_BYTES) {
            return null;
        }
        NativeByteBuffer buffer = null;
        try {
            buffer = new NativeByteBuffer(raw.length);
            buffer.writeBytes(raw);
            buffer.position(0);
            TLRPC.Message message = TLRPC.Message.TLdeserialize(buffer, buffer.readInt32(true), true);
            if (message == null || message instanceof TLRPC.TL_messageEmpty) {
                return null;
            }
            message.readAttachPath(buffer, UserConfig.getInstance(account).clientUserId);
            return message;
        } catch (Throwable t) {
            return null;
        } finally {
            if (buffer != null) {
                buffer.reuse();
            }
        }
    }

    private static boolean usable(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        File file = new File(path);
        return file.isFile() && file.canRead() && file.length() > 0;
    }

    private static boolean documentFileMatches(String path, TLRPC.Document document) throws Exception {
        try (FileInputStream in = new FileInputStream(path)) {
            int first = in.read();
            int second = in.read();
            // JG: legacy JPEG/PNG posters must never masquerade as a complete video.
            boolean image = (first == 0xff && second == 0xd8) || (first == 0x89 && second == 0x50);
            return !image || (document.mime_type != null && document.mime_type.startsWith("image/"));
        }
    }

    private static BitmapFactory.Options imageBounds(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        return bounds;
    }

    private static TLRPC.PhotoSize size(String path, int width, int height) {
        TLRPC.TL_photoSize size = new TLRPC.TL_photoSize();
        size.type = "x";
        size.w = width;
        size.h = height;
        size.location = new TLRPC.TL_fileLocationUnavailable();
        size.localPath = path;
        return size;
    }

    private static TLRPC.MessageMedia photo(String path, int width, int height) {
        TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
        // JG: TL_photo requires a byte-array field even for a purely local preview.
        // SerializedData silently skips null arrays, shifting date/vector on read-back.
        media.flags = 1;
        media.photo = new TLRPC.TL_photo();
        media.photo.file_reference = new byte[0];
        media.photo.sizes.add(size(path, width, height));
        return media;
    }

    // Derived preview lives in Telegram cache, and can be regenerated from bounded DB bytes.
    private static File previewFile(int account, long dialogId, int messageId) {
        return new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE),
                "jg_ghost_preview_" + account + "_" + dialogId + "_" + messageId + ".jpg");
    }

    public static void deletePreview(int account, long dialogId, int messageId) {
        File legacy = previewFile(account, dialogId, messageId);
        legacy.delete();
        File directory = new File(legacy.getAbsolutePath() + "_files");
        File[] files = directory.listFiles();
        if (files != null) for (File file : files) file.delete();
        directory.delete();
    }

    private static String preview(int account, JgDeletedMessagesStore.DeletedMessage snapshot, TLRPC.Message message) throws Exception {
        byte[] bytes = null;
        if (snapshot.thumbB64 != null && !snapshot.thumbB64.isEmpty()
                && snapshot.thumbB64.length() <= (MAX_THUMB_BYTES * 4 / 3 + 4)) {
            try {
                bytes = Base64.decode(snapshot.thumbB64, Base64.NO_WRAP);
            } catch (IllegalArgumentException ignored) {
                // A malformed DB preview must not prevent the raw inline preview fallback.
            }
        }
        // JG: upgrade old inline stripped data when a higher-resolution existing thumb is available.
        bytes = JgGhostPreview.best(account, message, bytes);
        if (bytes == null) {
            return null;
        }
        if (bytes.length == 0 || bytes.length > MAX_THUMB_BYTES) {
            return null;
        }
        byte[] image = JgGhostPreview.jpegBytes(bytes);
        if (image == null) return null;
        // JG: content key prevents ImageLoader from reusing an older tiny preview at the same path.
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(image);
        StringBuilder name = new StringBuilder();
        for (byte b : digest) name.append(String.format(java.util.Locale.US, "%02x", b & 255));
        File legacy = previewFile(account, snapshot.dialogId, snapshot.messageId);
        File directory = new File(legacy.getAbsolutePath() + "_files");
        if (!directory.isDirectory() && !directory.mkdirs()) return null;
        File file = new File(directory, name + ".jpg");
        if (usable(file.getAbsolutePath()) && file.length() == image.length) return file.getAbsolutePath();
        File temp = new File(file.getAbsolutePath() + ".part");
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(image, 0, image.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            try (FileOutputStream out = new FileOutputStream(temp)) {
                // Plain JPEG/PNG bytes are unchanged; stripped JPEG only gets its stock header back.
                out.write(image);
                out.getFD().sync();
            }
            if (!temp.renameTo(file)) return null;
            // At most one derived version per message; retained encoded bytes regenerate it.
            legacy.delete();
            File[] previous = directory.listFiles();
            if (previous != null) for (File old : previous) if (!old.equals(file)) old.delete();
            return file.getAbsolutePath();
        } finally {
            temp.delete();
        }
    }

}
