package org.telegram.messenger.export;

import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.JSONObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.*;
import org.telegram.tgnet.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

// JG: bounded history pages and one FileLoader subscription at a time; all I/O off UI.
final class ChatExportEngine {
    interface Progress { void update(long count, String phase); }
    static final class ExportError extends IOException { ExportError(String reason) { super(reason); } }
    private static final int PAGE = 100;
    private final ChatExportOptions options;
    private final AtomicBoolean cancelled;
    private final Progress progress;
    long count;
    ChatExportEngine(ChatExportOptions o, AtomicBoolean cancelled, Progress progress) { options = o; this.cancelled = cancelled; this.progress = progress; }
    private void check() throws InterruptedException, ExportError {
        if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (!UserConfig.getInstance(options.account).isClientActivated() || UserConfig.getInstance(options.account).getClientUserId() != options.userId) throw new ExportError("account_changed");
    }
    private static final class Page {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final Map<Long, String> names = new HashMap<>();
    }
    void export(ChatExportWriter writer) throws Exception {
        long[] dialogs = !options.secret && options.migratedDialogId != 0 ? new long[]{options.dialogId, options.migratedDialogId} : new long[]{options.dialogId};
        for (long dialog : dialogs) {
            int offset = 0, localDate = Integer.MAX_VALUE; long localMid = Long.MAX_VALUE;
            while (true) {
                check();
                Page page = options.secret ? localPage(dialog, localDate, localMid) : remotePage(dialog, offset);
                if (page.messages.isEmpty()) break;
                if (!options.secret) enrichLocal(page, dialog);
                int nextOffset = Integer.MAX_VALUE;
                boolean older = false, pageOpened = false;
                for (TLRPC.Message m : page.messages) {
                    check();
                    if (m.id > 0) nextOffset = Math.min(nextOffset, m.id);
                    if (m.date < options.from) { older = true; continue; }
                    if (m.date >= options.until || m instanceof TLRPC.TL_messageEmpty) continue;
                    if (!pageOpened) { writer.beginPage(); pageOpened = true; }
                    m.dialog_id = dialog;
                    JSONObject record = writer.describe(m, page.names);
                    JSONObject media = exportMedia(writer, m);
                    if (media != null) record.put("media", media);
                    writer.message(record, m); count++; progress.update(count, "exporting");
                }
                if (pageOpened) writer.endPage();
                if (options.secret) {
                    TLRPC.Message last = page.messages.get(page.messages.size() - 1);
                    if (last.date == localDate && last.id == localMid) throw new ExportError("local_cursor_stalled");
                    localDate = last.date; localMid = last.id;
                } else {
                    if (nextOffset == Integer.MAX_VALUE || (offset != 0 && nextOffset >= offset)) throw new ExportError("history_cursor_stalled");
                    offset = nextOffset;
                }
                // Imported cloud histories can have non-monotonic dates; only local SQL is date-sorted.
                if (options.secret && older) break;
                // No polling/retry loop: each iteration consumes one new page.
            }
        }
    }
    private Page remotePage(long dialog, int offset) throws Exception {
        TLRPC.TL_messages_getHistory request = new TLRPC.TL_messages_getHistory();
        // Controller-owned peer resolution happens on UI; the worker alone waits for it.
        CompletableFuture<TLRPC.InputPeer> peer = new CompletableFuture<>();
        AndroidUtilities.runOnUIThread(() -> {
            try { peer.complete(MessagesController.getInstance(options.account).getInputPeer(dialog)); }
            catch (Exception e) { peer.completeExceptionally(e); }
        });
        request.peer = peer.get(30, TimeUnit.SECONDS); request.limit = PAGE; request.offset_id = offset;
        if (request.peer == null || request.peer instanceof TLRPC.TL_inputPeerEmpty) throw new ExportError("peer_unavailable");
        while (true) {
            check();
            CompletableFuture<Object> future = new CompletableFuture<>();
            // JG: Java names native RequestFlagIgnoreFloodWait (1024) DoNotWaitFloodWait.
            // Return the error to this worker, which waits the server-specified interval below.
            int token = ConnectionsManager.getInstance(options.account).sendRequest(request, (response, error) -> future.complete(error != null ? error : response),
                    ConnectionsManager.RequestFlagFailOnServerErrors | ConnectionsManager.RequestFlagDoNotWaitFloodWait);
            Object response;
            try { response = future.get(120, TimeUnit.SECONDS); }
            finally { if (!future.isDone()) { future.cancel(false); ConnectionsManager.getInstance(options.account).cancelRequest(token, true); } }
            if (response instanceof TLRPC.TL_error) {
                String error = ((TLRPC.TL_error)response).text;
                Matcher wait = Pattern.compile("^FLOOD_(?:PREMIUM_)?WAIT_([0-9]+)$").matcher(error == null ? "" : error);
                if (wait.matches()) {
                    long seconds;
                    try { seconds = Long.parseLong(wait.group(1)); } catch (NumberFormatException e) { throw new ExportError("invalid_flood_wait"); }
                    if (seconds <= 0 || seconds > 86400) throw new ExportError("flood_wait_too_long");
                    progress.update(count, "waiting");
                    // Interruptible wait; no busy retries, Handler polling or wake lock.
                    new CountDownLatch(1).await(seconds, TimeUnit.SECONDS);
                    continue;
                }
                throw new ExportError("history_" + (error == null ? "error" : error.replaceAll("[^A-Z0-9_]", "_")));
            }
            if (!(response instanceof TLRPC.messages_Messages)) throw new ExportError("history_response_invalid");
            TLRPC.messages_Messages result = (TLRPC.messages_Messages)response;
            Page page = new Page(); page.messages.addAll(result.messages);
            for (TLRPC.User user : result.users) page.names.put(user.id, UserObject.getUserName(user));
            for (TLRPC.Chat chat : result.chats) page.names.put(-chat.id, chat.title);
            return page;
        }
    }
    private <T> T storage(Callable<T> read) throws Exception {
        FutureTask<T> task = new FutureTask<>(read);
        MessagesStorage.getInstance(options.account).getStorageQueue().postRunnable(task);
        try { return task.get(60, TimeUnit.SECONDS); }
        finally { if (!task.isDone()) task.cancel(false); }
    }
    private Page localPage(long dialog, int date, long mid) throws Exception {
        return storage(() -> {
            Page p = new Page();
            SQLiteCursor cursor = MessagesStorage.getInstance(options.account).getDatabase().queryFinalized(
                    "SELECT m.data, m.mid, m.date, m.custom_params, (SELECT r.random_id FROM randoms_v2 AS r WHERE r.mid = m.mid AND r.uid = m.uid LIMIT 1) "
                            + "FROM messages_v2 AS m WHERE m.uid = ? AND (m.date < ? OR (m.date = ? AND m.mid < ?)) ORDER BY m.date DESC, m.mid DESC LIMIT " + PAGE,
                    dialog, date, date, mid);
            try {
                while (cursor.next()) {
                    NativeByteBuffer data = cursor.byteBufferValue(0);
                    if (data == null) throw new ExportError("local_message_unreadable");
                    TLRPC.Message m;
                    try {
                        m = TLRPC.Message.TLdeserialize(data, data.readInt32(true), true);
                        if (m == null) throw new ExportError("local_message_unreadable");
                        m.readAttachPath(data, options.userId);
                    } finally { data.reuse(); }
                    m.id = cursor.intValue(1); m.date = cursor.intValue(2); m.dialog_id = dialog;
                    m.random_id = cursor.longValue(4);
                    NativeByteBuffer params = cursor.byteBufferValue(3);
                    try { MessageCustomParamsHelper.readLocalParams(m, params); } finally { if (params != null) params.reuse(); }
                    p.messages.add(m);
                }
            } finally { cursor.dispose(); }
            HashSet<Long> ids = new HashSet<>();
            for (TLRPC.Message m : p.messages) if (m.from_id != null && m.from_id.user_id != 0) ids.add(m.from_id.user_id);
            ArrayList<TLRPC.User> users = new ArrayList<>();
            MessagesStorage.getInstance(options.account).getUsersInternal(ids, users);
            for (TLRPC.User user : users) p.names.put(user.id, UserObject.getUserName(user));
            return p;
        });
    }
    private void enrichLocal(Page page, long dialog) throws Exception {
        storage(() -> {
            HashMap<Integer, TLRPC.Message> messages = new HashMap<>(); StringBuilder ids = new StringBuilder();
            for (TLRPC.Message m : page.messages) {
                if (ids.length() > 0) ids.append(','); ids.append(m.id); messages.put(m.id, m);
            }
            if (ids.length() == 0) return null;
            SQLiteCursor cursor = MessagesStorage.getInstance(options.account).getDatabase().queryFinalized(
                    "SELECT mid, custom_params FROM messages_v2 WHERE uid = ? AND mid IN (" + ids + ")", dialog);
            try {
                while (cursor.next()) {
                    NativeByteBuffer params = cursor.byteBufferValue(1);
                    try { MessageCustomParamsHelper.readLocalParams(messages.get(cursor.intValue(0)), params); }
                    finally { if (params != null) params.reuse(); }
                }
            } finally { cursor.dispose(); }
            return null;
        });
    }
    private JSONObject exportMedia(ChatExportWriter writer, TLRPC.Message m) throws Exception {
        TLRPC.MessageMedia media = MessageObject.getMedia(m);
        if (media == null) return null;
        TLRPC.Document doc = media.document;
        TLRPC.PhotoSize photo = media.photo == null ? null : FileLoader.getClosestPhotoSizeWithSize(media.photo.sizes, Integer.MAX_VALUE, false, null, true);
        if (photo != null && photo.location == null) photo = null; // No downloadable original, not a stripped thumbnail.
        int type; String original; long bytes; org.telegram.tgnet.TLObject attachment;
        if (doc != null) {
            type = MessageObject.isVoiceDocument(doc) ? 2 : MessageObject.isRoundVideoDocument(doc) ? 3
                    : MessageObject.isStickerDocument(doc) || MessageObject.isAnimatedStickerDocument(doc, true) || MessageObject.isVideoStickerDocument(doc) ? 5
                    : MessageObject.isVideoDocument(doc) ? 1 : 4;
            original = FileLoader.getDocumentFileName(doc); bytes = doc.size; attachment = doc;
        } else if (photo != null) { type = 0; original = FileLoader.getAttachFileName(photo); bytes = photo.size; attachment = photo; }
        else return null;
        if (original == null || original.isEmpty()) original = FileLoader.getAttachFileName(attachment);
        String[] types = {"photo", "video", "voice", "round_video", "file", "sticker"};
        JSONObject out = new JSONObject().put("type", types[type]).put("original_name", original).put("size_bytes", bytes);
        if ((options.mediaMask & (1 << type)) == 0) return out.put("status", "excluded_by_user");
        if (bytes > options.maxBytes || options.maxBytes == 0) return out.put("status", "size_limit");
        FileLoader loader = FileLoader.getInstance(options.account);
        File cached = loader.getPathToAttach(attachment);
        if (!usable(cached)) cached = loader.getPathToAttach(attachment, true);
        if (!usable(cached) && m.attachPath != null && !m.attachPath.isEmpty()) cached = new File(m.attachPath);
        // JG: encrypted-at-rest cache is still local. Never copy ciphertext as a JPEG/voice file.
        File key = null;
        File encrypted = new File(loader.getPathToAttach(attachment, true).getAbsolutePath() + ".enc");
        if (!usable(cached)) {
            File candidateKey = new File(FileLoader.getInternalCacheDir(), encrypted.getName() + ".key");
            if (usable(encrypted) && candidateKey.isFile() && candidateKey.length() == 48) { cached = encrypted; key = candidateKey; }
        } else if (cached.equals(encrypted)) {
            File candidateKey = new File(FileLoader.getInternalCacheDir(), cached.getName() + ".key");
            if (candidateKey.isFile() && candidateKey.length() == 48) key = candidateKey;
            else return out.put("status", "cache_key_unavailable");
        }
        if (!usable(cached)) {
            if (options.secret) return out.put("status", "not_available_locally");
            if (media.ttl_seconds != 0) return out.put("status", "expiring_media_not_downloaded");
            if (bytes <= 0) return out.put("status", "unknown_size");
            try { cached = download(m, doc, photo, media.photo); }
            catch (InterruptedException e) { throw e; }
            catch (Exception e) { check(); return out.put("status", "download_failed"); }
        }
        if (!usable(cached)) return out.put("status", "file_missing");
        if (cached.length() > options.maxBytes) return out.put("status", "size_limit");
        if (key != null && cached.length() > Integer.MAX_VALUE - 16) return out.put("status", "encrypted_cache_too_large");
        String safe = original == null ? "media" : original.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isEmpty()) safe = "media";
        if (safe.length() > 120) safe = safe.substring(safe.length() - 120);
        String mime = type == 0 ? "image/jpeg" : doc.mime_type;
        if (mime == null || mime.isEmpty()) mime = "application/octet-stream";
        Uri target = writer.create(writer.directory, mime, "m" + m.id + "_" + UUID.randomUUID().toString().substring(0, 8) + "_" + safe);
        boolean copied = false;
        try {
            long expected = cached.length(), total = 0;
            // Read exact chunks: native AES-CTR helper uses an int byte offset.
            byte[] cacheKey = null, cacheIv = null;
            if (key != null) {
                cacheKey = new byte[32]; cacheIv = new byte[16];
                try (DataInputStream k = new DataInputStream(new FileInputStream(key))) { k.readFully(cacheKey); k.readFully(cacheIv); }
            }
            try (InputStream in = new BufferedInputStream(new FileInputStream(cached)); OutputStream dst = writer.resolver.openOutputStream(target, "wt")) {
                if (dst == null) throw new IOException("destination_open_failed");
                byte[] buffer = new byte[65536]; int n;
                while ((n = in.read(buffer)) != -1) {
                    check();
                    if (total + n > options.maxBytes) throw new ExportError("file_grew_over_limit");
                    if (cacheKey != null) Utilities.aesCtrDecryptionByteArray(buffer, cacheKey, cacheIv, 0, n, (int) total);
                    dst.write(buffer, 0, n); total += n;
                }
            }
            if (total != expected || cached.length() != expected) throw new ExportError("cache_changed_during_copy");
            out.put("file", writer.name(target)).put("size_bytes", total).put("status", "saved"); copied = true;
            return out;
        } finally { if (!copied) try { DocumentsContract.deleteDocument(writer.resolver, target); } catch (Exception ignored) {} }
    }
    private boolean usable(File file) { return file != null && file.isFile() && file.length() > 0; }
    private File download(TLRPC.Message message, TLRPC.Document doc, TLRPC.PhotoSize photo, TLRPC.Photo fullPhoto) throws Exception {
        FileLoader loader = FileLoader.getInstance(options.account);
        String name = FileLoader.getAttachFileName(doc != null ? doc : photo);
        CompletableFuture<File> result = new CompletableFuture<>();
        AtomicBoolean owned = new AtomicBoolean();
        NotificationCenter.NotificationCenterDelegate listener = (id, account, args) -> {
            if (args.length == 0 || !name.equals(args[0])) return;
            if (id == NotificationCenter.fileLoaded) result.complete(args.length > 1 && args[1] instanceof File ? (File)args[1] : loader.getPathToAttach(doc != null ? doc : photo, true));
            else result.completeExceptionally(new IOException("download_failed"));
        };
        AndroidUtilities.runOnUIThread(() -> {
            if (cancelled.get() || result.isDone()) return;
            try {
                check();
                NotificationCenter center = NotificationCenter.getInstance(options.account);
                center.addObserver(listener, NotificationCenter.fileLoaded); center.addObserver(listener, NotificationCenter.fileLoadFailed);
                // Cache stats/copy run on the export thread; FileLoader handles a completion race.
                if (!loader.isLoadingFile(name)) {
                    owned.set(true);
                    MessageObject parent = new MessageObject(options.account, message, false, false);
                    if (doc != null) loader.loadFile(doc, parent, FileLoader.PRIORITY_LOW, 1);
                    else loader.loadFile(ImageLocation.getForPhoto(photo, fullPhoto), parent, "jpg", FileLoader.PRIORITY_LOW, 1);
                }
            } catch (Exception e) { result.completeExceptionally(e); }
        });
        try { return result.get(30, TimeUnit.MINUTES); }
        finally {
            boolean unfinished = !result.isDone(); result.cancel(false);
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter center = NotificationCenter.getInstance(options.account);
                center.removeObserver(listener, NotificationCenter.fileLoaded); center.removeObserver(listener, NotificationCenter.fileLoadFailed);
                if (unfinished && owned.get()) { if (doc != null) loader.cancelLoadFile(doc); else loader.cancelLoadFile(photo); }
            });
        }
    }
}
