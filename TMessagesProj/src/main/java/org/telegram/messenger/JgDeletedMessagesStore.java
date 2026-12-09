package org.telegram.messenger;

import android.content.ContentValues;
import android.util.Base64;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.ArrayList;

public class JgDeletedMessagesStore {

    // JG: локальное хранилище копий сообщений, сохранённых до их удаления в Telegram
    // (фича "Deleted Messages" из ROADMAP). Per-account SQLite-база — изолирована от
    // основного хранилища Telegram, bounded по числу сообщений.
    //
    // v2: снапшоты текста (text snapshot), персистентные tombstones, лимит 50k записей.
    //
    // Все операции с базой выполняются ТОЛЬКО на queue (serial), чтобы не было
    // конкурентного доступа к SQLiteDatabase. Сеть/UI-поток не блокируются.

    private static volatile JgDeletedMessagesStore[] instances = new JgDeletedMessagesStore[UserConfig.MAX_ACCOUNT_COUNT];

    private static final String DB_PREFIX = "jg_deleted_";
    private static final int DB_VERSION = 4;
    private static final int MAX_TEXT_LENGTH = 20480; // 20KB
    // JG v4-media: суммарный лимит копий медиа на аккаунт (eviction — самые старые по deleted_at)
    private static final long MEDIA_BUDGET_BYTES = 500L * 1024 * 1024;
    // JG: лимит одного полного файла равен общему бюджету; более крупный файл — метаданные.
    // сохраняем исходный файл без уменьшения в пределах общего бюджета.
    // JG: preserve full videos/documents up to the existing per-account storage budget.
    private static final long MAX_MEDIA_FILE_BYTES = MEDIA_BUDGET_BYTES;
    // JG v7: превью (base64) хранится инлайн в БД — жёстко ограничиваем размер и суммарный бюджет.
    private static final long MAX_THUMB_BYTES = 256 * 1024;
    private static final long MAX_THUMB_BUDGET_BYTES = 64L * 1024 * 1024;
    // JG v7: маленький файл (<=512KB) сам служит превью, если у Telegram нет photoSmall.
    private static final long MAX_INLINE_THUMB_FILE_BYTES = 512 * 1024;
    private static final String MEDIA_DIR_PREFIX = "jg_deleted_media";
    private static final String BACKUP_DIR_NAME = "jg_backup";

    private final int account;
    private final DispatchQueue queue;
    private SQLiteDatabase db;
    // JG: downloaded snapshots cannot survive account data clear/logout.
    private volatile long mediaGeneration;
    public long getMediaGeneration() { return mediaGeneration; }
    // JG: a failed restore must not immediately overwrite the last usable backup.
    private boolean backupAllowed = true;

    private JgDeletedMessagesStore(int account) {
        this.account = account;
        this.queue = new DispatchQueue("jgDeletedMessages_" + account);
        // JG: сначала restore (если основная БД пуста), потом backup — иначе backup
        // успеет затереть хорошую копию пустой базой до восстановления.
        restoreIfNeeded();
        backupDatabase();
    }

    public static JgDeletedMessagesStore getInstance(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) {
            throw new IllegalArgumentException("JG: invalid account number " + account);
        }
        JgDeletedMessagesStore instance = instances[account];
        if (instance == null) {
            synchronized (JgDeletedMessagesStore.class) {
                if (instances[account] == null) {
                    instances[account] = new JgDeletedMessagesStore(account);
                }
                instance = instances[account];
            }
        }
        return instance;
    }

    public DispatchQueue getQueue() {
        return queue;
    }

    public int getAccount() {
        return account;
    }

    // Вызывать только с queue. Сохраняет переданные лёгкие снапшоты Deleted Messages v2.
    // JG: a failed row rolls back the batch; cleanup callers require a committed result.
    // JG: permanent local dismissals prevent late capture and queued UI snapshots resurrecting a row.
    private final java.util.Set<String> dismissed = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public boolean isDismissed(long dialogId, int messageId) {
        return dismissed.contains(dialogId + ":" + messageId);
    }

    // JG: called only on this store's serial queue; no network deletion of a retained copy.
    public boolean dismissRetained(long dialogId, int messageId) {
        return dismissRetained(dialogId, messageId, false);
    }

    // JG: an explicitly selected retained UI row can outlive a failed/evicted archive snapshot.
    public boolean dismissRetained(long dialogId, int messageId, boolean explicitlyRetained) {
        SQLiteDatabase database = getDatabase();
        if (database == null) throw new IllegalStateException("Archive unavailable");
        if (isDismissed(dialogId, messageId)) return true;
        DeletedMessage row;
        try (Cursor cursor = database.query("deleted_messages", null, "dialog_id=? AND message_id=?",
                new String[]{String.valueOf(dialogId), String.valueOf(messageId)}, null, null, null, "1")) {
            row = cursor.moveToFirst() ? readDeletedMessage(cursor) : null;
            if (row == null && !explicitlyRetained) return false;
        }
        database.beginTransaction();
        try {
            database.execSQL("INSERT OR IGNORE INTO dismissed_messages(dialog_id,message_id) VALUES(?,?)", new Object[]{dialogId, messageId});
            String[] args = {String.valueOf(dialogId), String.valueOf(messageId)};
            database.delete("deleted_messages", "dialog_id=? AND message_id=?", args);
            database.delete("deleted_secret_randoms", "dialog_id=? AND message_id=?", args);
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
        dismissed.add(dialogId + ":" + messageId);
        JgGhostMedia.deletePreview(account, dialogId, messageId);
        JgGhostMediaCache.clear(account);
        // Only remove the archive-owned file, never the shared Telegram cache.
        if (row != null && row.mediaFile != null && getMediaDir() != null) {
            File file = new File(getMediaDir(), row.mediaFile);
            if (file.getParentFile().equals(getMediaDir())) file.delete();
        }
        return true;
    }

    public boolean addCaptured(@NonNull ArrayList<JgDeletedCapture.CapturedMessage> captured) {
        // JG: final queue-owned guard covers every capture caller, including open-chat deletions.
        captured = new ArrayList<>(captured);
        java.util.Iterator<JgDeletedCapture.CapturedMessage> iterator = captured.iterator();
        while (iterator.hasNext()) {
            JgDeletedCapture.CapturedMessage item = iterator.next();
            TLRPC.Message original = item == null ? null : deserializeMessage(item.raw);
            if (original != null) original.dialog_id = item.dialogId;
            if (!JgProtectedContent.canArchive(original)) iterator.remove();
        }
        if (captured.isEmpty()) {
            return true;
        }
        SQLiteDatabase database = null;
        try {
            database = getDatabase();
        } catch (SQLiteException e) {
            JgLog.w("JG: deleted messages getDatabase (write) failed: " + e);
        }
        if (database == null) {
            return false;
        }
        boolean committed = false;
        database.beginTransaction();
        try {
            for (int a = 0, size = captured.size(); a < size; a++) {
                try {
                    JgDeletedCapture.CapturedMessage item = captured.get(a);
                    if (item == null || item.raw == null || item.raw.length == 0) {
                        continue;
                    }
                    if (isDismissed(item.dialogId, item.messageId)) continue; // JG: never resurrect a dismissed copy.
                    // Обрезаем текст до 20KB
                    String textSnapshot = item.text;
                    if (textSnapshot != null && textSnapshot.length() > MAX_TEXT_LENGTH) {
                        textSnapshot = textSnapshot.substring(0, MAX_TEXT_LENGTH);
                    }
                    ContentValues values = new ContentValues();
                    values.put("dialog_id", item.dialogId);
                    values.put("message_id", item.messageId);
                    values.put("date", item.date);
                    values.put("out", item.out ? 1 : 0);
                    values.put("sender_id", item.senderId);
                    values.put("msg_type", item.msgType);
                    values.put("text", textSnapshot);
                    values.put("raw", item.raw);
                    values.put("deleted_at", System.currentTimeMillis());
                    values.put("content_never_loaded", item.contentNeverLoaded ? 1 : 0);
                    // JG v4-media: метаданные медиа-снапшота (media_file пишется после копии)
                    if (item.mediaType != null) {
                        values.put("media_type", item.mediaType);
                        values.put("media_name", item.mediaName);
                        values.put("media_duration", item.mediaDuration);
                        values.put("media_size", item.mediaSize);
                        values.put("grouped_id", item.mediaGroupId);
                        values.put("media_w", item.mediaW);
                        values.put("media_h", item.mediaH);
                    }
                    // JG v7 fix (device logs 16): одно и то же сообщение снимается ДВАЖДЫ
                    // (ChatActivity open-chat persist + MessagesController capture) в одном
                    // delete-событии. Второй insert отсекается UNIQUE, но media-pass раньше
                    // всё равно повторялся (лишнее копирование до 20 МБ + спам логов
                    // «media not in cache»). Помечаем item флагом — копируем только при
                    // фактически вставленной строке.
                    long insertResult = database.insertWithOnConflict("deleted_messages", null, values, SQLiteDatabase.CONFLICT_IGNORE);
                    if (DialogObject.isEncryptedDialog(item.dialogId) && item.randomId != 0) {
                        database.execSQL("INSERT OR REPLACE INTO deleted_secret_randoms(dialog_id,random_id,message_id) VALUES(?,?,?)",
                                new Object[]{item.dialogId, item.randomId, item.messageId});
                    }
                    item.alreadyStored = insertResult == -1;
                    if (item.alreadyStored && !item.contentNeverLoaded) {
                        // JG: a cache/DB miss placeholder must yield to a later real snapshot.
                        // Keep existing retained-file columns and real snapshots intact.
                        int repaired = database.update("deleted_messages", values,
                                "dialog_id = ? AND message_id = ? AND (content_never_loaded != 0 OR raw IS NULL)",
                                new String[]{String.valueOf(item.dialogId), String.valueOf(item.messageId)});
                        if (repaired > 0) item.alreadyStored = false;
                    }
                } catch (Throwable t) {
                    throw new IllegalStateException("JG archive batch failed", t);
                }
            }
            // JG: metadata is an archive, not a rolling 50k cache. Only explicit clear removes it.
            database.setTransactionSuccessful();
            committed = true;
        } catch (Throwable t) {
            JgLog.e("JG: deleted messages store transaction failed: " + t);
        } finally {
            database.endTransaction();
        }
        // JG v4-media: копии файлов и бюджет — вне транзакции, на том же queue-потоке.
        if (!committed) return false;
        boolean hasMedia = false;
        for (JgDeletedCapture.CapturedMessage item : captured) {
            if (item != null && item.mediaType != null && !isDismissed(item.dialogId, item.messageId)) {
                hasMedia = true;
                break;
            }
        }
        // JG: text inserts cannot increase file/thumbnail budgets; do not rescan the archive for them.
        if (hasMedia) {
            copyMediaFiles(captured, database);
            enforceMediaBudget(database);
            enforceThumbBudget(database);
        }
        return true;

    }

    // Вызывать только с queue. Копирует медиа из кэша Telegram в собственную директорию
    // Jerkgram (files/jg_deleted_media/a{account}) — кэш Telegram может быть вытеснен,
    // собственная копия живёт дольше. Ошибка копии = media_file остаётся NULL →
    // tombstone честно покажет «не было загружено».
    private void copyMediaFiles(ArrayList<JgDeletedCapture.CapturedMessage> captured, SQLiteDatabase database) {
        if (database == null || !JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)) {
            return;
        }
        File mediaDir = getMediaDir();
        if (mediaDir == null) {
            // JG: force photo copy failure even when directory creation failed before the loop.
            for (JgDeletedCapture.CapturedMessage item : captured) {
                if (item != null && "photo".equals(item.mediaType)) {
                    JgGhostPhotoDiagnostics.copyResult(account, item.messageId, null, null, 0, "FAIL:MEDIA_DIR_UNAVAILABLE");
                }
            }
            return;
        }
        for (int a = 0, size = captured.size(); a < size; a++) {
            JgDeletedCapture.CapturedMessage item = captured.get(a);
            if (item == null || item.mediaType == null || isDismissed(item.dialogId, item.messageId)) {
                continue;
            }
            // JG: use the persisted key/date for retries; preserve full bytes from earlier capture.
            String retainedName = null;
            String retainedInline = null;
            if (item.alreadyStored) {
                try (Cursor stored = database.rawQuery("SELECT media_file, thumb_b64 FROM deleted_messages WHERE dialog_id = ? AND message_id = ?",
                        new String[]{String.valueOf(item.dialogId), String.valueOf(item.messageId)})) {
                    if (stored.moveToFirst()) {
                        retainedName = stored.getString(0);
                        retainedInline = stored.getString(1);
                    }
                }
            }
            // JG: retain the attempted photo destination for skip/failure diagnostics too.
            File photoDestination = "photo".equals(item.mediaType) ? new File(mediaDir, retainedName != null ? retainedName : buildMediaFileName(item)) : null;
            // JG: retry incomplete copies for every document kind, including voice.
            try {
                // JG: every native media type needs the serialized local attachPath.
                TLRPC.Message message = JgGhostMedia.deserialize(account, item.raw);
                if (message != null) message.dialog_id = item.dialogId; // JG: TL serialization omits local dialog identity.
                if (message != null && item.sourcePath != null) message.attachPath = item.sourcePath;
                // JG: receipt file may finish before its asynchronous journal path update.
                File receivedOriginal = JgReceivedMedia.retainedFile(account, item.dialogId, item.messageId, message);
                if (message != null && receivedOriginal != null) message.attachPath = receivedOriginal.getAbsolutePath();
                // JG: keep the best retained photo too; duplicate capture cannot downgrade it.
                File source = photoDestination != null
                        ? JgGhostPhoto.find(account, message, photoDestination.getAbsolutePath(), null).file
                        : resolveCachedMediaFile(message);
                // JG: secret files may be encrypted at rest; resolve the full file before native cleanup.
                if (source == null && DialogObject.isEncryptedDialog(item.dialogId)) {
                    source = JgProtectedResources.complete(account, message);
                }
                // JG: diagnose full document capture independently from thumbnail bytes.
                if (message != null && message.media != null && message.media.document != null
                        && !"voice".equals(item.mediaType)) {
                    JgLog.force("JG media capture a" + account + " mid=" + item.messageId
                            + " type=" + item.mediaType + " expected=" + message.media.document.size
                            + " sourceBytes=" + (source != null ? source.length() : 0)
                            + " complete=" + (source != null));
                }
                File retainedPhoto = null;
                ContentValues values = new ContentValues();
                String localPath = null;
                String thumbB64 = null;
                if (isUsableSource(source)) {
                    // JG v7: путь в кэше Telegram сохраняем даже без копии — это точная
                    // ссылка на оригинал, полезна для диагностики и повторного копирования.
                    localPath = source.getAbsolutePath();
                    if (source.length() > MAX_MEDIA_FILE_BYTES) {
                        // JG: bounded-copy cap is a distinct outcome, not a silent failure.
                        if (photoDestination != null) {
                            JgGhostPhotoDiagnostics.copyResult(account, item.messageId, source, photoDestination,
                                    source.length(), "SKIP:SIZE_LIMIT");
                        }
                        JgLog.i("JG deleted messages: media too big, metadata only mid=" + item.messageId
                                + " type=" + item.mediaType + " size=" + source.length());
                    } else {
                        File dest = new File(mediaDir, retainedName != null ? retainedName : buildMediaFileName(item));
                        // JG: photo-only force trace; voice/sticker/backup copier behavior unchanged.
                        boolean copied;
                        if (DialogObject.isEncryptedDialog(item.dialogId) && source.getName().endsWith(".enc")) {
                            JgProtectedFiles.copy(source, dest, JgProtectedResources.expected(message));
                            copied = true;
                        } else {
                            copied = photoDestination != null
                                    ? JgGhostPhotoDiagnostics.copy(account, item.messageId, source, dest)
                                    : copyGhostFile(source, dest, "voice".equals(item.mediaType));
                        }
                        if (copied) {
                            if (photoDestination != null) retainedPhoto = dest;
                            values.put("media_file", dest.getName());
                            values.put("media_size", dest.length());
                            // JG: diagnostic actual source/copy dimensions and bytes, on store queue.
                            if ("photo".equals(item.mediaType)) {
                                JgGhostPhotoDiagnostics.capture(account, item.messageId, message, source, dest);
                            }
                            JgLog.i("JG deleted messages: media copied mid=" + item.messageId + " type=" + item.mediaType + " size=" + dest.length());
                        } else {
                            JgLog.w("JG deleted messages: media copy failed mid=" + item.messageId
                                    + " type=" + item.mediaType + " (continuing with preview only)");
                        }
                    }
                } else {
                    if (photoDestination != null) {
                        JgGhostPhotoDiagnostics.copyResult(account, item.messageId, source, photoDestination, 0, "FAIL:SOURCE_UNAVAILABLE");
                    }
                    // JG: файла нет в кэше (никогда не скачивался / уже вытеснен) — честная метка
                    JgLog.i("JG deleted messages: media not in cache, no copy mid=" + item.messageId + " type=" + item.mediaType);
                }
                // JG v7: превью для ghost-рендера (из TL-превью Telegram, иначе — из маленькой копии)
                // JG: full original bytes precede stripped fallback; read the stable retained file.
                thumbB64 = buildThumbBase64(message, retainedPhoto != null ? retainedPhoto : source);
                if (localPath != null) {
                    values.put("local_path", localPath);
                }
                // JG: compare actual preview pixels, not Base64/compressed byte length.
                if (thumbB64 != null) {
                    byte[] previous = null;
                    try { if (retainedInline != null) previous = Base64.decode(retainedInline, Base64.NO_WRAP); }
                    catch (IllegalArgumentException ignored) { }
                    byte[] selected = JgGhostPreview.prefer(previous, Base64.decode(thumbB64, Base64.NO_WRAP));
                    String best = encodeThumb(selected);
                    if (best != null) values.put("thumb_b64", best);
                }
                if (values.size() > 0) {
                    database.update("deleted_messages", values, "dialog_id = ? AND message_id = ?", new String[]{String.valueOf(item.dialogId), String.valueOf(item.messageId)});
                }
            } catch (Throwable t) {
                if (photoDestination != null) {
                    JgGhostPhotoDiagnostics.copyResult(account, item.messageId, null, photoDestination, 0,
                            "FAIL:" + t.getClass().getSimpleName());
                }
                JgLog.w("JG deleted messages: media copy failed mid=" + item.messageId + ": " + t);
            }
            // JG: if only a preview was available, fetch the actual original without requiring a tap.
            JgDeletedMediaDownload.request(account, getMediaMessage(item.dialogId, item.messageId));
        }
    }

    // JG v7 fix (device logs 16): getPathToMessage для фото проверяет РОВНО ОДИН размер
    // ("closest to getPhotoSize") и почти всегда указывает на файл, которого на диске нет:
    // клиент держит фото в RAM-кэше/stripped и никогда не пишет полный размер. В логах:
    //   get file path cached null id=-5319...795 type=0 path=null
    //   media not in cache, no copy mid=168803 type=photo
    //   media copy failed ... Telegram Images/-5319...795_121.jpg: ENOENT
    // Поэтому перебираем ВСЕ размеры фото (от большого к малому) и сам документ и берём
    // первый реально существующий файл. useFileDatabaseQueue=false — мы на store queue,
    // блокирующее ожидание FileLoader-queue отсюда запрещено (OWNERS: threading rule).
    private File resolveCachedMediaFile(TLRPC.Message message) {
        if (message == null || message.media == null) {
            return null;
        }
        try {
            // JG: reject partial round/voice copies and recover completed local recording paths.
            if (message.media.document != null) {
                return JgGhostDocument.find(account, message, null, null);
            }
            FileLoader fileLoader = FileLoader.getInstance(account);
            if (message.media instanceof TLRPC.TL_messageMediaPhoto) {
                // JG: byte size is not resolution (progressive sizes often have size=0).
                JgGhostPhoto.Result selected = JgGhostPhoto.find(account, message, null, null);
                JgGhostPhoto.trace(message.id, selected, selected.file != null ? "ORIG" : "THUMB");
                return selected.file;
            }
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: cached media resolve failed: " + t);
        }
        return null;
    }

    // JG: original encoded media bytes, verified publication; backup/voice helper unchanged.
    private static boolean copyGhostFile(File source, File destination, boolean voice) {
        if (voice) return copyFile(source, destination);
        try {
            JgGhostPhotoFiles.copy(source, destination);
            return true;
        } catch (Exception e) {
            JgLog.force("JG media byte copy failed reason=" + e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isUsableSource(File file) {
        if (file == null) {
            return false;
        }
        try {
            // exists() может совпасть, а open() — нет: файл успевают вычистить
            // (Telegram checkMediaExistance) между проверкой и копированием. Поэтому
            // проверяем именно читаемость, а не только наличие.
            return file.exists() && file.isFile() && file.canRead() && file.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    // JG: unchanged encoded photo bytes, otherwise largest existing bounded preview.
    // Resolve without waiting on FileLoader's database queue; stripped data is last fallback.
    // Всё I/O — на store queue. Возвращает null, если превью нет.
    private String buildThumbBase64(TLRPC.Message message, File cacheFile) {
        if (message == null || message.media == null) {
            return null;
        }
        try {
            // JG: photos keep full encoded bytes unchanged within the existing 256KiB inline cap.
            // This is a recovery copy, not a resized/recompressed bitmap.
            if (message.media instanceof TLRPC.TL_messageMediaPhoto && isUsableSource(cacheFile)
                    && cacheFile.length() <= MAX_THUMB_BYTES) {
                return encodeThumb(readSmallFile(cacheFile));
            }
            // JG: rank existing pixels, including quality thumbs, before stripped fallback.
            return encodeThumb(JgGhostPreview.best(account, message, null));
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: thumb build failed: " + t);
        }
        return null;
    }

    private static String encodeThumb(byte[] data) {
        if (data == null || data.length == 0 || data.length > MAX_THUMB_BYTES) {
            return null;
        }
        return android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
    }

    private static byte[] readSmallFile(File file) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(file);
        try {
            byte[] buffer = new byte[(int) file.length()];
            int read = in.read(buffer);
            if (read <= 0) {
                return null;
            }
            if (read == buffer.length) {
                return buffer;
            }
            byte[] exact = new byte[read];
            System.arraycopy(buffer, 0, exact, 0, read);
            return exact;
        } finally {
            in.close();
        }
    }

    // JG v7: бюджет суммарного объёма превью в БД (base64). При превышении самые старые
    // thumb_b64 → NULL (ghost деградирует до метки типа, файл копии при этом остаётся).
    private void enforceThumbBudget(SQLiteDatabase database) {
        if (database == null) {
            return;
        }
        Cursor cursor = null;
        try {
            cursor = database.rawQuery("SELECT _id, length(thumb_b64), dialog_id, message_id FROM deleted_messages WHERE thumb_b64 IS NOT NULL ORDER BY deleted_at DESC", null);
            long total = 0;
            ArrayList<Long> overBudgetIds = new ArrayList<>();
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                // JG: Base64 is ASCII: SQLite length equals String.length without copying/decode allocations.
                long size = cursor.getLong(1);
                if (total + size > MAX_THUMB_BUDGET_BYTES) {
                    overBudgetIds.add(id);
                    JgGhostMedia.deletePreview(account, cursor.getLong(2), cursor.getInt(3));
                } else {
                    total += size;
                }
            }
            cursor.close();
            cursor = null;
            if (overBudgetIds.isEmpty()) {
                return;
            }
            database.beginTransaction();
            try {
                for (int a = 0, size = overBudgetIds.size(); a < size; a++) {
                    database.execSQL("UPDATE deleted_messages SET thumb_b64 = NULL WHERE _id = " + overBudgetIds.get(a));
                }
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            JgLog.i("JG deleted messages: thumb budget eviction cleared " + overBudgetIds.size() + " thumb(s)");
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: thumb budget enforcement failed: " + t);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // Вызывать только с queue. Держим суммарный объём копий в пределах MEDIA_BUDGET_BYTES:
    // превышение вытесняет самые старые копии (по deleted_at), media_file → NULL (tombstone
    // остаётся, честно показывая «не было загружено»).
    public static long mediaBudgetBytes(int account) {
        return Math.max(100, Math.min(1000, JgSettingsStore.account(account)
                .getInt(JgSettingsStore.Keys.DELETED_MEDIA_LIMIT_MB, 500))) * 1024L * 1024L;
    }

    // JG: settings call this only on the store queue.
    public long mediaUsageBytes() {
        long size = 0;
        File dir = getMediaDir();
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) for (File file : files) size += file.length();
        return size;
    }

    // JG: deletion may be persisted while the receipt copy is still running.
    void linkReceivedOriginal(long did, int mid, long mediaId, File file) {
        DeletedMessage snapshot = getMediaMessage(did, mid);
        if (snapshot == null) return;
        TLRPC.Message message = deserializeMessage(snapshot.raw);
        if (message == null || message.media == null) return;
        long savedId = message.media.document != null ? message.media.document.id
                : message.media.photo != null ? message.media.photo.id : 0;
        if (savedId != mediaId) return;
        ContentValues values = new ContentValues();
        values.put("local_path", file.getAbsolutePath());
        getDatabase().update("deleted_messages", values, "dialog_id=? AND message_id=?",
                new String[]{String.valueOf(did), String.valueOf(mid)});
        JgGhostMediaCache.invalidate(account, did, mid);
        long generation = mediaGeneration;
        AndroidUtilities.runOnUIThread(() -> {
            if (generation == mediaGeneration) NotificationCenter.getInstance(account)
                    .postNotificationName(NotificationCenter.jgDeletedMediaReady, did, mid, generation);
        });
    }

    public void applyMediaBudget() {
        try { enforceMediaBudget(getDatabase()); }
        catch (Exception e) { FileLog.e(e); }
    }

    private void enforceMediaBudget(SQLiteDatabase database) {
        if (database == null) {
            return;
        }
        Cursor cursor = null;
        try {
            cursor = database.rawQuery("SELECT _id, media_file, media_size FROM deleted_messages WHERE media_file IS NOT NULL ORDER BY deleted_at DESC", null);
            final long budget = mediaBudgetBytes(account); // JG: one preference read per pass, not per archived row.
            long total = JgReceivedMedia.enforceBudget(getMediaDir(), budget);
            ArrayList<Long> overBudgetIds = new ArrayList<>();
            ArrayList<String> overBudgetFiles = new ArrayList<>();
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                long size = cursor.getLong(2);
                if (total + size > budget) {
                    overBudgetIds.add(id);
                    String name = cursor.getString(1);
                    if (name != null && !name.isEmpty()) {
                        overBudgetFiles.add(name);
                    }
                } else {
                    total += size;
                }
            }
            cursor.close();
            cursor = null;
            if (overBudgetIds.isEmpty()) {
                return;
            }
            database.beginTransaction();
            try {
                for (int a = 0, size = overBudgetIds.size(); a < size; a++) {
                    database.execSQL("UPDATE deleted_messages SET media_file = NULL WHERE _id = " + overBudgetIds.get(a));
                }
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            deleteMediaFiles(overBudgetFiles);
            JgLog.i("JG deleted messages: media budget eviction removed " + overBudgetFiles.size() + " file(s)");
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: media budget enforcement failed: " + t);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private void deleteMediaFiles(ArrayList<String> names) {
        // JG: retained-file eviction invalidates prepared account templates.
        JgGhostMediaCache.clear(account);
        File mediaDir = getMediaDir();
        if (mediaDir == null || names == null) {
            return;
        }
        for (int a = 0, size = names.size(); a < size; a++) {
            try {
                File file = new File(mediaDir, names.get(a));
                if (file.exists()) {
                    file.delete();
                }
            } catch (Throwable t) {
                JgLog.w("JG deleted messages: media file delete failed: " + names.get(a));
            }
        }
    }

    // JG v7 fix: копирование НЕ бросает исключение наружу. Раньше падение копии
    // (FileNotFoundException из-за гонки с Telegram checkMediaExistance — файл вычистили
    // между exists() и open()) вылетало в catch внешнего цикла и теряло ALSO превью:
    // ghost оставался вообще без картинки. Теперь копия пишется во временный .part,
    // ошибка возвращает false, а thumb_b64/local_path всё равно сохраняются.
    private static boolean copyFile(File source, File dest) {
        try {
            // JG: no same-length shortcut, no deletion of destination before publication.
            JgSnapshotFiles.copy(source, dest);
            return true;
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: copy source -> dest failed: " + t);
            return false;
        }
    }

    // JG: backup/restore must treat failed copies as failures, never report success.
    private static void copyBackupFile(File source, File dest) throws IOException {
        if (!copyFile(source, dest)) {
            throw new IOException("Snapshot backup/restore copy failed");
        }
    }

    private static String buildMediaFileName(JgDeletedCapture.CapturedMessage item) {
        String ext = "dat";
        String name = item.mediaName != null ? item.mediaName : "";
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1 && name.length() - dot <= 6) {
            ext = name.substring(dot + 1);
        } else if ("photo".equals(item.mediaType)) {
            ext = "jpg";
        } else if ("video".equals(item.mediaType) || "round".equals(item.mediaType) || "gif".equals(item.mediaType)) {
            ext = "mp4";
        } else if ("voice".equals(item.mediaType)) {
            ext = "oga";
        } else if ("sticker".equals(item.mediaType)) {
            ext = "webp";
        }
        return "a" + item.dialogId + "_" + item.messageId + "_" + item.date + "." + ext;
    }

    @Nullable
    public File getMediaDir() {
        try {
            File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), MEDIA_DIR_PREFIX + "/a" + account);
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            return dir;
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: media dir create failed: " + t);
            return null;
        }
    }

    // Вызывать только с queue. Количество сохранённых сообщений для этого аккаунта.
    public int getCount() {
        int count = 0;
        Cursor cursor = null;
        try {
            SQLiteDatabase database;
            try {
                database = getDatabase();
            } catch (SQLiteException e) {
                database = null;
            }
            if (database == null) {
                return 0;
            }
            cursor = database.rawQuery("SELECT COUNT(*) FROM deleted_messages", null);
            if (cursor.moveToFirst()) {
                count = cursor.getInt(0);
            }
        } catch (Exception e) {
            String line = "JG: deleted messages count failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return count;
    }

    // Вызывать только с queue. Возвращает сохранённые сообщения для конкретного диалога (для ре-инъекции при открытии чата).
    @NonNull
    public ArrayList<DeletedMessage> getMessagesForDialog(long dialogId) {
        ArrayList<DeletedMessage> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            SQLiteDatabase database;
            try {
                database = getDatabase();
            } catch (SQLiteException e) {
                database = null;
            }
            if (database == null) {
                return result;
            }
            cursor = database.query("deleted_messages", null, "dialog_id = ?", new String[]{String.valueOf(dialogId)}, null, null, "deleted_at DESC");
            while (cursor.moveToNext()) {
                result.add(readDeletedMessage(cursor));
            }
        } catch (Exception e) {
            String line = "JG: deleted messages read failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    // JG: bounded dialog preview lookup using the existing (dialog_id,message_id) index.
    // Store queue only; no archive scan and no FileLoader request.
    public DeletedMessage getLastMessageForDialog(long dialogId) {
        if (Thread.currentThread() != queue) throw new IllegalStateException("Archive lookup outside store queue");
        SQLiteDatabase database = getDatabase();
        if (database == null) throw new IllegalStateException("Archive unavailable");
        try (Cursor cursor = database.query("deleted_messages", null, "dialog_id = ?",
                new String[]{String.valueOf(dialogId)}, null, null,
                DialogObject.isEncryptedDialog(dialogId) ? "message_id ASC" : "message_id DESC", "1")) {
            return cursor.moveToFirst() ? readDeletedMessage(cursor) : null;
        }
    }

    // JG: adapt AyuGram's identity-scoped lookup, retaining our existing unique index/DB.
    // See docs/ayu-audit/REPORT.md for source revision and attribution. Store queue only.
    ArrayList<DeletedMessage> getMessagesByIds(long dialogId, java.util.Collection<Integer> messageIds) {
        if (Thread.currentThread() != queue) throw new IllegalStateException("Archive lookup outside store queue");
        ArrayList<DeletedMessage> result = new ArrayList<>();
        if (messageIds.isEmpty()) return result;
        ArrayList<Integer> unique = new ArrayList<>(new java.util.LinkedHashSet<>(messageIds));
        SQLiteDatabase database = getDatabase();
        if (database == null) return result;
        // JG: bounded bind count/cursor, independent of the number of archived messages.
        for (int start = 0; start < unique.size(); start += 64) {
            int count = Math.min(64, unique.size() - start);
            StringBuilder selection = new StringBuilder("dialog_id = ? AND message_id IN (");
            String[] args = new String[count + 1];
            args[0] = String.valueOf(dialogId);
            for (int i = 0; i < count; i++) {
                if (i != 0) selection.append(',');
                selection.append('?');
                args[i + 1] = String.valueOf(unique.get(start + i));
            }
            selection.append(')');
            try (Cursor cursor = database.query("deleted_messages", null, selection.toString(), args,
                    null, null, null, String.valueOf(count))) {
                while (cursor.moveToNext()) result.add(readDeletedMessage(cursor));
            }
        }
        return result;
    }

    // JG: ghost-only media preparation on the serial store queue; replies reader stays unchanged.
    public ArrayList<DeletedMessage> getGhostMessagesForDialog(long dialogId, JgGhostMedia.Window window) {
        ArrayList<DeletedMessage> messages = new ArrayList<>();
        ArrayList<DeletedMessage> result = new ArrayList<>();
        // JG: indexed loaded-window query, never read every historical raw snapshot.
        // JG: an entirely deleted chat still needs a bounded initial restore page.
        boolean emptyWindow = window.oldestId() == Integer.MAX_VALUE;
        try {
            SQLiteDatabase database = getDatabase();
            if (database == null) return result;
            try (Cursor cursor = database.query("deleted_messages", null,
                    "dialog_id = ? AND message_id >= ? AND message_id <= ?",
                    new String[]{String.valueOf(dialogId), String.valueOf(emptyWindow ? (DialogObject.isEncryptedDialog(dialogId) ? Integer.MIN_VALUE : 0) : window.oldestId()),
                            String.valueOf(emptyWindow ? (DialogObject.isEncryptedDialog(dialogId) ? -1 : Integer.MAX_VALUE) : window.newestId())},
                    null, null, DialogObject.isEncryptedDialog(dialogId) ? "message_id ASC" : "message_id DESC", emptyWindow ? "100" : null)) {
                while (cursor.moveToNext()) messages.add(readDeletedMessage(cursor));
            }
        } catch (Exception e) {
            JgLog.force("JG loaded ghost query failed a" + account);
            return result;
        }
        int skipped = 0;
        for (DeletedMessage message : messages) {
            // JG: one loaded window for text AND media. Preserve raw text/entities too;
            // do not inject unrelated old text rows every time a page arrives.
            if (!emptyWindow && !window.includes(message.messageId)) {
                skipped++;
                continue;
            }
            message.ghostMedia = JgGhostMedia.prepare(account, message);
            // JG: bounded loaded window retries legacy missing originals with download cooldown.
            JgDeletedMediaDownload.request(account, message);
            result.add(message);
        }
        if (skipped > 0) {
            JgLog.force("JG DM: restore skip out-of-range before media prep a" + account + " count=" + skipped);
        }
        return result;
    }

    // JG: upgrade an old thumbnail copy from a better available original, on store queue only.
    public String retainGhostPhoto(DeletedMessage snapshot, File source) {
        if (Thread.currentThread() != queue || source == null || source.length() > MAX_MEDIA_FILE_BYTES) return null;
        try {
            File directory = getMediaDir();
            if (directory == null) return null;
            String name = snapshot.mediaFile != null ? snapshot.mediaFile
                    : "a" + snapshot.dialogId + "_" + snapshot.messageId + "_" + snapshot.date + ".jpg";
            File destination = new File(directory, name);
            // JG: photo repair uses the same byte-preserving copier, never bitmap compression.
            if (!source.equals(destination) && !JgGhostPhotoDiagnostics.copy(account, snapshot.messageId, source, destination)) return null;
            ContentValues values = new ContentValues();
            values.put("media_file", name);
            values.put("media_size", destination.length());
            values.put("local_path", source.getAbsolutePath());
            SQLiteDatabase database = getDatabase();
            if (database == null) return null;
            database.update("deleted_messages", values, "dialog_id = ? AND message_id = ?",
                    new String[]{String.valueOf(snapshot.dialogId), String.valueOf(snapshot.messageId)});
            enforceMediaBudget(database);
            return destination.isFile() ? destination.getAbsolutePath() : null;
        } catch (Throwable t) {
            JgLog.w("JG ghost photo retain failed mid=" + snapshot.messageId);
            return null;
        }
    }

    // JG: repair a missing/partial retained round/voice file using a complete local original.
    String retainGhostDocument(DeletedMessage snapshot, File source, TLRPC.Document document) {
        if (Thread.currentThread() != queue || !JgGhostDocument.complete(source, document)
                || source.length() > MAX_MEDIA_FILE_BYTES) return null;
        try {
            File directory = getMediaDir();
            SQLiteDatabase database = getDatabase();
            if (directory == null || database == null) return null;
            String name = snapshot.mediaFile != null ? snapshot.mediaFile
                    : "a" + snapshot.dialogId + "_" + snapshot.messageId + "_" + snapshot.date + ("voice".equals(snapshot.mediaType) ? ".ogg" : ".mp4");
            File destination = new File(directory, name);
            if (!source.equals(destination) && !copyGhostFile(source, destination, "voice".equals(snapshot.mediaType))) return null;
            if (!JgGhostDocument.complete(destination, document)) return null;
            ContentValues values = new ContentValues();
            values.put("media_file", name);
            values.put("media_size", destination.length());
            values.put("local_path", source.getAbsolutePath());
            database.update("deleted_messages", values, "dialog_id = ? AND message_id = ?",
                    new String[]{String.valueOf(snapshot.dialogId), String.valueOf(snapshot.messageId)});
            enforceMediaBudget(database);
            return destination.isFile() ? destination.getAbsolutePath() : null;
        } catch (Throwable t) {
            JgLog.w("JG ghost document retain failed mid=" + snapshot.messageId);
            return null;
        }
    }

    // Вызывать только с queue. Возвращает страницу сохранённых сообщений (для экрана списка).
    @NonNull
    public ArrayList<DeletedMessage> getMessages(DeletedMessage before) {
        ArrayList<DeletedMessage> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            SQLiteDatabase database;
            try {
                database = getDatabase();
            } catch (SQLiteException e) {
                database = null;
            }
            if (database == null) {
                return result;
            }
            String selection = before == null ? null : "deleted_at <= ? AND (deleted_at < ? OR (deleted_at = ? AND dialog_id < ?) OR (deleted_at = ? AND dialog_id = ? AND message_id < ?))";
            String[] args = before == null ? null : new String[]{"" + before.deletedAt, "" + before.deletedAt, "" + before.deletedAt,
                    "" + before.dialogId, "" + before.deletedAt, "" + before.dialogId, "" + before.messageId};
            cursor = database.query("deleted_messages", null, selection, args, null, null,
                    "deleted_at DESC, dialog_id DESC, message_id DESC", "100");
            while (cursor.moveToNext()) {
                result.add(readDeletedMessage(cursor));
            }
        } catch (Exception e) {
            String line = "JG: deleted messages read failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    // Вызывать только с queue. Удаляет все данные аккаунта (при logout).
    public void clearAll() {
        // JG: invalidate both queued and finishing original downloads before clearing account data.
        mediaGeneration++;
        JgDeletedMediaDownload.stop(account);
        // JG: no stale prepared media after account clear/logout.
        JgGhostMediaCache.clear(account);
        try {
            SQLiteDatabase database;
            try {
                database = getDatabase();
            } catch (SQLiteException e) {
                database = null;
            }
            if (database == null) {
                return;
            }
            // JG: discard derived previews along with account snapshots.
            try (Cursor previews = database.rawQuery("SELECT dialog_id, message_id FROM deleted_messages WHERE thumb_b64 IS NOT NULL", null)) {
                while (previews.moveToNext()) {
                    JgGhostMedia.deletePreview(account, previews.getLong(0), previews.getInt(1));
                }
            }
            database.execSQL("DELETE FROM deleted_messages");
            database.execSQL("DELETE FROM deleted_secret_randoms");
            // JG v4-media: при logout/очистке удаляем и копии медиа
            File mediaDir = getMediaDir();
            File[] files = mediaDir != null ? mediaDir.listFiles() : null;
            if (files != null) {
                for (int a = 0; a < files.length; a++) {
                    try {
                        files[a].delete();
                    } catch (Throwable ignore) {
                    }
                }
            }
        } catch (Exception e) {
            String line = "JG: clear all failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
        }
    }

    private SQLiteDatabase getDatabase() {
        if (db == null) {
            // JG: БД открывается лениво и ТОЛЬКО на queue-потоке (см. OWNERS.md).
            // На UI-потоке при неоткрытой БД — null (не блокируем main синхронным I/O);
            // вызывающая сторона обязана работать через getQueue().postRunnable.
            if (Thread.currentThread() != queue) {
                return null;
            }
            try {
                File dbFile = ApplicationLoader.applicationContext.getDatabasePath(DB_PREFIX + account + ".db");
                File parent = dbFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                db = SQLiteDatabase.openOrCreateDatabase(dbFile, null);
                int currentVersion = db.getVersion();
                if (currentVersion < DB_VERSION) {
                    // JG: миграция идемпотентная — v1-схема уже содержала колонку text,
                    // безусловный ALTER падал с "duplicate column name" и убивал весь store.
                    // Смотрим фактические колонки через PRAGMA и добавляем только отсутствующие.
                    java.util.HashSet<String> existingColumns = new java.util.HashSet<>();
                    Cursor pragmaCursor = db.rawQuery("PRAGMA table_info(deleted_messages)", null);
                    if (pragmaCursor != null) {
                        while (pragmaCursor.moveToNext()) {
                            existingColumns.add(pragmaCursor.getString(1));
                        }
                        pragmaCursor.close();
                    }
                    if (!existingColumns.isEmpty()) {
                        if (!existingColumns.contains("text")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN text TEXT");
                        }
                        if (!existingColumns.contains("content_never_loaded")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN content_never_loaded INTEGER NOT NULL DEFAULT 0");
                        }
                        // JG v4-media: колонки медиа-снапшотов (idempotent, как выше)
                        if (!existingColumns.contains("media_type")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_type TEXT");
                        }
                        if (!existingColumns.contains("media_file")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_file TEXT");
                        }
                        if (!existingColumns.contains("media_name")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_name TEXT");
                        }
                        if (!existingColumns.contains("media_size")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_size INTEGER NOT NULL DEFAULT 0");
                        }
                        if (!existingColumns.contains("media_duration")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_duration INTEGER NOT NULL DEFAULT 0");
                        }
                        if (!existingColumns.contains("grouped_id")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN grouped_id INTEGER NOT NULL DEFAULT 0");
                        }
                        // JG v7: превью и размеры для нативного рендера ghost-медиа
                        if (!existingColumns.contains("local_path")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN local_path TEXT");
                        }
                        if (!existingColumns.contains("thumb_b64")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN thumb_b64 TEXT");
                        }
                        if (!existingColumns.contains("media_w")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_w INTEGER NOT NULL DEFAULT 0");
                        }
                        if (!existingColumns.contains("media_h")) {
                            db.execSQL("ALTER TABLE deleted_messages ADD COLUMN media_h INTEGER NOT NULL DEFAULT 0");
                        }
                    }
                    db.setVersion(DB_VERSION);
                }
                // JG: additive, account-local reply identity; older snapshots remain readable.
                // JG: additive schema, preserved across app updates and repeated server deletes.
                db.execSQL("CREATE TABLE IF NOT EXISTS dismissed_messages (dialog_id INTEGER NOT NULL, message_id INTEGER NOT NULL, PRIMARY KEY(dialog_id,message_id))");
                try (Cursor hidden = db.rawQuery("SELECT dialog_id,message_id FROM dismissed_messages", null)) {
                    while (hidden.moveToNext()) dismissed.add(hidden.getLong(0) + ":" + hidden.getInt(1));
                }
                db.execSQL("CREATE TABLE IF NOT EXISTS deleted_secret_randoms (dialog_id INTEGER NOT NULL, random_id INTEGER NOT NULL, message_id INTEGER NOT NULL, PRIMARY KEY(dialog_id,random_id))");
                db.execSQL("CREATE INDEX IF NOT EXISTS deleted_secret_mid ON deleted_secret_randoms(dialog_id,message_id)");
                db.execSQL("CREATE TABLE IF NOT EXISTS deleted_messages (" +
                        "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "dialog_id INTEGER NOT NULL," +
                        "message_id INTEGER NOT NULL," +
                        "date INTEGER NOT NULL DEFAULT 0," +
                        "out INTEGER NOT NULL DEFAULT 0," +
                        "sender_id INTEGER NOT NULL DEFAULT 0," +
                        "msg_type TEXT," +
                        "text TEXT," + // v2: текстовый снапшот
                        "raw BLOB NOT NULL," +
                        "deleted_at INTEGER NOT NULL," +
                        "content_never_loaded INTEGER NOT NULL DEFAULT 0," + // v2: флаг "никогда не было загружено"
                        "media_type TEXT," + // v4-media: photo/video/gif/voice/round/sticker/audio/document
                        "media_file TEXT," + // v4-media: имя файла копии в jg_deleted_media (NULL = не было загружено)
                        "media_name TEXT," + // v4-media: имя файла / emoji стикера
                        "media_size INTEGER NOT NULL DEFAULT 0," + // v4-media: байты
                        "media_duration INTEGER NOT NULL DEFAULT 0," + // v4-media: секунды (duration)
                        "grouped_id INTEGER NOT NULL DEFAULT 0," + // v4-media: альбом (group_id)
                        "local_path TEXT," + // v7: путь в кэше Telegram на момент capture (null = файла не было)
                        "thumb_b64 TEXT," + // v7: base64 JPEG-превью для ghost-рендера без файла
                        "media_w INTEGER NOT NULL DEFAULT 0," + // v7: ширина (фото/видео)
                        "media_h INTEGER NOT NULL DEFAULT 0" + // v7: высота (фото/видео)
                        ")");
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_jg_dm_dialog_msg ON deleted_messages(dialog_id, message_id)");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_jg_dm_archive_page ON deleted_messages(deleted_at DESC, dialog_id DESC, message_id DESC)");
                // JG: repair the exact legacy synthetic-placeholder shape, never empty real text.
                db.execSQL("UPDATE deleted_messages SET content_never_loaded=1 WHERE content_never_loaded=0 AND text IS NULL AND sender_id=0 AND msg_type='text' AND media_type IS NULL");
                // JG: grouped_id is the existing archive column. A reply-only optimization must
                // never disable core capture/restore if index creation fails.
                try {
                    db.execSQL("CREATE INDEX IF NOT EXISTS idx_jg_dm_dialog_group ON deleted_messages(dialog_id, grouped_id, message_id)");
                } catch (SQLiteException e) {
                    JgLog.e("JG: optional deleted album index unavailable: " + e.getClass().getSimpleName());
                }
            } catch (Throwable t) {
                String line = "JG: open deleted messages DB failed: " + t;
                JgLog.e(line);
                FileLog.e(line);
                // JG: release a partially opened connection before retrying core initialization.
                if (db != null) {
                    try { db.close(); } catch (Throwable ignored) { }
                }
                db = null;
                return null;
            }
        }
        return db;
    }

    // JG: each observing chat receives its own detached TL owner, never a shared mutable media object.
    public void loadRetainedMedia(long dialogId, int messageId, long expectedGeneration,
                                  Utilities.Callback<DeletedMessage> callback) {
        queue.postRunnable(() -> {
            DeletedMessage message = null;
            try {
                if (mediaGeneration == expectedGeneration && JgSettingsStore.deletedMessagesEnabled(account)) {
                    message = getMediaMessage(dialogId, messageId);
                    if (message != null) message.ghostMedia = JgGhostMedia.prepare(account, message);
                }
            } catch (Throwable t) {
                JgLog.force("JG original refresh failed a" + account + " mid=" + messageId);
                message = null;
            }
            final DeletedMessage result = message;
            AndroidUtilities.runOnUIThread(() -> callback.run(mediaGeneration == expectedGeneration ? result : null));
        });
    }

    // JG: one composite-key snapshot, no full-history query, queue only.
    DeletedMessage getMediaMessage(long dialogId, int messageId) {
        if (Thread.currentThread() != queue) return null;
        SQLiteDatabase database = getDatabase();
        if (database == null) return null;
        try (Cursor cursor = database.query("deleted_messages", null, "dialog_id = ? AND message_id = ?",
                new String[]{String.valueOf(dialogId), String.valueOf(messageId)}, null, null, null, "1")) {
            return cursor.moveToFirst() ? readDeletedMessage(cursor) : null;
        } catch (Exception e) {
            JgLog.force("JG original snapshot read failed a" + account + " mid=" + messageId);
            return null;
        }
    }

    // JG: whole retained album in original ID order, on the same account queue. No schema/export change.
    ArrayList<DeletedMessage> getMediaReplyMessages(long dialogId, int messageId) {
        ArrayList<DeletedMessage> result = new ArrayList<>();
        DeletedMessage selected = getMediaMessage(dialogId, messageId);
        if (selected == null) return result;
        if (selected.groupId == 0) { result.add(selected); return result; }
        SQLiteDatabase database = getDatabase();
        if (database == null) return result;
        try (Cursor cursor = database.query("deleted_messages", null, "dialog_id = ? AND grouped_id = ?",
                new String[]{String.valueOf(dialogId), String.valueOf(selected.groupId)}, null, null, "message_id ASC", "11")) {
            while (cursor.moveToNext()) result.add(readDeletedMessage(cursor));
        }
        return result;
    }

    // JG: native full-completion may return .temp after rename failure. Copy/verify into our
    // final private name first; ordinary JgGhostDocument.complete still rejects all .temp files.
    DeletedMessage retainDownloadedOriginal(DeletedMessage snapshot, File source, TLRPC.Document document) {
        if (Thread.currentThread() != queue || source == null || source.length() > MAX_MEDIA_FILE_BYTES) return null;
        DeletedMessage current = getMediaMessage(snapshot.dialogId, snapshot.messageId);
        if (current == null || !java.util.Arrays.equals(current.raw, snapshot.raw)) return null;
        try {
            File directory = getMediaDir();
            SQLiteDatabase database = getDatabase();
            if (directory == null || database == null) return null;
            String name = current.mediaFile != null ? current.mediaFile
                    : "a" + current.dialogId + "_" + current.messageId + "_" + current.date
                        + (document == null ? ".jpg" : ".mp4");
            File dest = new File(directory, name);
            boolean copied;
            if (document == null) copied = JgGhostPhotoDiagnostics.copy(account, current.messageId, source, dest);
            else { JgGhostPhotoFiles.copy(source, dest); copied = true; }
            if (!copied || document != null && !JgGhostDocument.complete(dest, document)) return null;
            ContentValues values = new ContentValues();
            values.put("media_file", name); values.put("media_size", dest.length());
            values.put("local_path", dest.getAbsolutePath());
            if (database.update("deleted_messages", values, "dialog_id = ? AND message_id = ?",
                    new String[]{String.valueOf(current.dialogId), String.valueOf(current.messageId)}) != 1) return null;
            enforceMediaBudget(database);
            if (!dest.isFile()) return null;
            DeletedMessage updated = getMediaMessage(current.dialogId, current.messageId);
            updated.ghostMedia = JgGhostMedia.refreshOriginal(account, updated);
            JgLog.force("JG original retained a" + account + " mid=" + current.messageId
                    + " dst=" + dest.getAbsolutePath() + " bytes=" + dest.length());
            return updated;
        } catch (Throwable t) {
            JgLog.force("JG original retain failed a" + account + " mid=" + snapshot.messageId
                    + " reason=" + t.getClass().getSimpleName());
            return null;
        }
    }

    // JG: only one indexed round snapshot, on the store queue after a user tap/download.
    DeletedMessage getRoundMessage(long dialogId, int messageId) {
        if (Thread.currentThread() != queue) return null;
        Cursor cursor = null;
        try {
            SQLiteDatabase database = getDatabase();
            if (database == null) return null;
            cursor = database.query("deleted_messages", null,
                    "dialog_id = ? AND message_id = ? AND media_type = ?",
                    new String[]{String.valueOf(dialogId), String.valueOf(messageId), "round"},
                    null, null, null, "1");
            return cursor.moveToFirst() ? readDeletedMessage(cursor) : null;
        } catch (Exception e) {
            JgLog.force("JG round snapshot read failed mid=" + messageId);
            return null;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    // JG: one original visual document after an explicit download, account queue only.
    DeletedMessage getVisualMessage(long dialogId, int messageId) {
        if (Thread.currentThread() != queue) return null;
        Cursor cursor = null;
        try {
            SQLiteDatabase database = getDatabase();
            if (database == null) return null;
            cursor = database.query("deleted_messages", null,
                    "dialog_id = ? AND message_id = ? AND media_type IN ('video', 'gif')",
                    new String[]{String.valueOf(dialogId), String.valueOf(messageId)},
                    null, null, null, "1");
            return cursor.moveToFirst() ? readDeletedMessage(cursor) : null;
        } catch (Exception e) {
            JgLog.force("JG visual snapshot read failed mid=" + messageId);
            return null;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    // JG: store-queue lookup; never used in a cell bind/draw.
    long secretRandomId(long did, int mid) {
        SQLiteDatabase database = getDatabase();
        if (database == null) return 0;
        try (Cursor cursor = database.rawQuery("SELECT random_id FROM deleted_secret_randoms WHERE dialog_id=? AND message_id=? LIMIT 1",
                new String[]{String.valueOf(did), String.valueOf(mid)})) {
            return cursor.moveToFirst() ? cursor.getLong(0) : 0;
        }
    }

    // JG: indexed secret reply lookup; called only on this account's store queue.
    DeletedMessage getSecretReply(long did, long randomId) {
        SQLiteDatabase database = getDatabase();
        if (database == null || randomId == 0) return null;
        try (Cursor cursor = database.rawQuery("SELECT m.* FROM deleted_messages m INNER JOIN deleted_secret_randoms r ON m.dialog_id=r.dialog_id AND m.message_id=r.message_id WHERE r.dialog_id=? AND r.random_id=? LIMIT 1",
                new String[]{String.valueOf(did), String.valueOf(randomId)})) {
            if (!cursor.moveToFirst()) return null;
            DeletedMessage snapshot = readDeletedMessage(cursor);
            snapshot.ghostMedia = JgGhostMedia.prepare(account, snapshot);
            return snapshot;
        }
    }

    // JG v4-media: чтение строки снапшота (текст + медиа-метаданные), null-safe по колонкам
    private DeletedMessage readDeletedMessage(Cursor cursor) {
        // JG: read original policy metadata without destroying stored copies.
        // Chat-wide auto-delete records are ordinary retained history, including older archives.
        long did = cursor.getLong(cursor.getColumnIndexOrThrow("dialog_id"));
        byte[] raw = cursor.getBlob(cursor.getColumnIndexOrThrow("raw"));
        TLRPC.Message original = deserializeMessage(raw);
        if (original != null) {
            original.dialog_id = did;
            if (!JgProtectedContent.canArchive(original)) {
                return new DeletedMessage(did, cursor.getInt(cursor.getColumnIndexOrThrow("message_id")),
                        cursor.getInt(cursor.getColumnIndexOrThrow("date")), false, 0, "text", null, null,
                        cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at")), true);
            }
        }
        String mediaType = null;
        String mediaFile = null;
        String mediaName = null;
        long mediaSize = 0;
        int mediaDuration = 0;
        long groupId = 0;
        int mediaTypeIdx = cursor.getColumnIndex("media_type");
        if (mediaTypeIdx >= 0 && !cursor.isNull(mediaTypeIdx)) {
            mediaType = cursor.getString(mediaTypeIdx);
        }
        int mediaFileIdx = cursor.getColumnIndex("media_file");
        if (mediaFileIdx >= 0 && !cursor.isNull(mediaFileIdx)) {
            mediaFile = cursor.getString(mediaFileIdx);
        }
        int mediaNameIdx = cursor.getColumnIndex("media_name");
        if (mediaNameIdx >= 0 && !cursor.isNull(mediaNameIdx)) {
            mediaName = cursor.getString(mediaNameIdx);
        }
        int mediaSizeIdx = cursor.getColumnIndex("media_size");
        if (mediaSizeIdx >= 0) {
            mediaSize = cursor.getLong(mediaSizeIdx);
        }
        int mediaDurationIdx = cursor.getColumnIndex("media_duration");
        if (mediaDurationIdx >= 0) {
            mediaDuration = cursor.getInt(mediaDurationIdx);
        }
        int groupedIdx = cursor.getColumnIndex("grouped_id");
        if (groupedIdx >= 0) {
            groupId = cursor.getLong(groupedIdx);
        }
        // JG v7: путь в кэше Telegram на момент capture (только строка, без I/O)
        String localPath = null;
        int localPathIdx = cursor.getColumnIndex("local_path");
        if (localPathIdx >= 0 && !cursor.isNull(localPathIdx)) {
            localPath = cursor.getString(localPathIdx);
        }
        // JG v7: base64-превью (может отсутствовать у старых строк)
        String thumbB64 = null;
        int thumbIdx = cursor.getColumnIndex("thumb_b64");
        if (thumbIdx >= 0 && !cursor.isNull(thumbIdx)) {
            thumbB64 = cursor.getString(thumbIdx);
        }
        int mediaW = 0;
        int mediaWIdx = cursor.getColumnIndex("media_w");
        if (mediaWIdx >= 0) {
            mediaW = cursor.getInt(mediaWIdx);
        }
        int mediaH = 0;
        int mediaHIdx = cursor.getColumnIndex("media_h");
        if (mediaHIdx >= 0) {
            mediaH = cursor.getInt(mediaHIdx);
        }
        // Абсолютный путь к копии: строка, без дискового I/O здесь
        String mediaPath = null;
        if (mediaType != null && mediaFile != null && !mediaFile.isEmpty()) {
            mediaPath = new File(ApplicationLoader.applicationContext.getFilesDir(), MEDIA_DIR_PREFIX + "/a" + account + "/" + mediaFile).getAbsolutePath();
        }
        // JG: log media restore info
        if (mediaType != null) {
            JgLog.force("JG restore: mid=" + cursor.getLong(cursor.getColumnIndexOrThrow("message_id")) + 
                       ", media_type=" + mediaType + 
                       ", media_file=" + mediaFile + 
                       ", media_size=" + mediaSize);
        }
        return new DeletedMessage(
                cursor.getLong(cursor.getColumnIndexOrThrow("dialog_id")),
                cursor.getInt(cursor.getColumnIndexOrThrow("message_id")),
                cursor.getInt(cursor.getColumnIndexOrThrow("date")),
                cursor.getInt(cursor.getColumnIndexOrThrow("out")) != 0,
                cursor.getLong(cursor.getColumnIndexOrThrow("sender_id")),
                cursor.getString(cursor.getColumnIndexOrThrow("msg_type")),
                cursor.getString(cursor.getColumnIndexOrThrow("text")),
                cursor.getBlob(cursor.getColumnIndexOrThrow("raw")),
                cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at")),
                cursor.getInt(cursor.getColumnIndexOrThrow("content_never_loaded")) != 0,
                mediaType, mediaFile, mediaPath, mediaName, mediaSize, mediaDuration, groupId,
                localPath, thumbB64, mediaW, mediaH
        );
    }

    public static byte[] serializeMessage(TLRPC.Message message) {
        // JG: сериализация НЕ должна ломаться на неполных message (from_id/peer_id == null
        // при установленном flag — встречается на некоторых удалённых/локальных сообщениях).
        // Патчим peers только на время сериализации и восстанавливаем оригинал в finally.
        // ТЕКСТ ТОЖЕ: TLRPC.TL_message.serializeToStream пишет message БЕЗУСЛОВНО
        // (writeString(message)), а у сообщений без текста (медиа/сервисные/синтетические
        // placeholder'ы) message == null → SerializedData.writeString глотает NPE и пишет
        // НЕПОЛНЫЙ буфер. В логе устройства это давало битый raw-снапшот (21 NPE) и молчаливую
        // потерю восстановления. Патчим на "" и восстанавливаем в finally.
        int originalFlags = message.flags;
        TLRPC.Peer originalFrom = message.from_id;
        TLRPC.Peer originalPeer = message.peer_id;
        String originalMessage = message.message;
        boolean patchedFrom = false;
        boolean patchedPeer = false;
        boolean patchedMessage = false;
        try {
            // JG: local outgoing messages can have a real from_id before the wire flag
            // is set. Without the flag TLdeserialize replaces that author with peer_id.
            if (originalFrom != null && (originalFrom.user_id != 0 || originalFrom.chat_id != 0 || originalFrom.channel_id != 0)) {
                message.flags |= TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
            }
            if (message.from_id == null) {
                TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
                peer.user_id = 0;
                message.from_id = peer;
                patchedFrom = true;
            }
            if (message.peer_id == null) {
                TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
                peer.user_id = 0;
                message.peer_id = peer;
                patchedPeer = true;
            }
            if (message.message == null) {
                message.message = "";
                patchedMessage = true;
            }
            SerializedData data = new SerializedData(message.getObjectSize());
            message.serializeToStream(data);
            return data.toByteArray();
        } catch (Exception e) {
            String line = "JG: serialize deleted message failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
            return null;
        } finally {
            message.flags = originalFlags;
            if (patchedFrom) {
                message.from_id = originalFrom;
            }
            if (patchedPeer) {
                message.peer_id = originalPeer;
            }
            if (patchedMessage) {
                message.message = originalMessage;
            }
        }
    }

    @Nullable
    public static TLRPC.Message deserializeMessage(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            SerializedData stream = new SerializedData(bytes);
            return TLRPC.Message.TLdeserialize(stream, stream.readInt32(true), true);
        } catch (Exception e) {
            String line = "JG: deserialize deleted message failed: " + e;
            JgLog.e(line);
            FileLog.e(line);
            return null;
        }
    }

    private static long getSenderPeerId(TLRPC.Message message) {
        TLRPC.Peer from = message.from_id;
        if (from == null) {
            return 0;
        }
        if (from instanceof TLRPC.TL_peerUser) {
            return ((TLRPC.TL_peerUser) from).user_id;
        }
        if (from instanceof TLRPC.TL_peerChat) {
            return ((TLRPC.TL_peerChat) from).chat_id;
        }
        if (from instanceof TLRPC.TL_peerChannel) {
            return ((TLRPC.TL_peerChannel) from).channel_id;
        }
        return 0;
    }

    private static String describeMessage(TLRPC.Message message) {
        if (message.action != null) {
            return "action";
        }
        if (message.media != null) {
            return message.media.getClass().getSimpleName();
        }
        return "text";
    }

    // JG: backup/restore. БД живёт в databases dir (getDatabasePath), НЕ в files dir —
    // путь обязан совпадать с getDatabase(). SQLite в WAL-режиме держит .db-wal/.db-shm —
    // копируем их тоже, иначе копия теряет свежие транзакции. Restore идёт РАНЬШЕ backup,
    // иначе backup пустой базы затрёт последнюю хорошую копию.
    private static File[] jgDbSidecars(File dbFile) {
        return new File[]{
                new File(dbFile.getAbsolutePath() + "-wal"),
                new File(dbFile.getAbsolutePath() + "-shm")
        };
    }

    private static boolean jgDbHasRows(File dbFile) {
        if (!dbFile.exists() || dbFile.length() == 0) {
            return false;
        }
        SQLiteDatabase database = null;
        try {
            database = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            Cursor cursor = database.rawQuery("SELECT COUNT(*) FROM deleted_messages", null);
            boolean hasRows = false;
            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    hasRows = cursor.getInt(0) > 0;
                }
                cursor.close();
            }
            return hasRows;
        } catch (Exception e) {
            return false;
        } finally {
            if (database != null) {
                try {
                    database.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void restoreIfNeeded() {
        queue.postRunnable(() -> {
            try {
                File mainDb = ApplicationLoader.applicationContext.getDatabasePath(DB_PREFIX + account + ".db");
                File backupDir = new File(ApplicationLoader.applicationContext.getFilesDir(), BACKUP_DIR_NAME);
                File backupDb = new File(backupDir, DB_PREFIX + account + ".db");

                // Restore: основная БД отсутствует/пуста/битая, а бэкап живой
                if (!jgDbHasRows(mainDb) && jgDbHasRows(backupDb)) {
                    if (db != null) {
                        // JG: если БД уже открыта — закрываем, иначе восстановленный файл не подхватится
                        try {
                            db.close();
                        } catch (Exception ignored) {
                        }
                        db = null;
                    }
                    copyBackupFile(backupDb, mainDb);
                    String mainPath = mainDb.getAbsolutePath();
                    String backupPath = backupDb.getAbsolutePath();
                    // JG: -wal/-shm копируем только существующие; битые остатки на месте — чистим
                    for (String suffix : new String[]{"-wal", "-shm"}) {
                        File srcSidecar = new File(backupPath + suffix);
                        File dstSidecar = new File(mainPath + suffix);
                        if (srcSidecar.exists()) {
                            copyBackupFile(srcSidecar, dstSidecar);
                        } else if (dstSidecar.exists()) {
                            dstSidecar.delete();
                        }
                    }
                    // JG: копим и медиа-файлы снапшотов — без них ghost'ы после вайпа теряют картинки
                    File mediaDir = new File(ApplicationLoader.applicationContext.getFilesDir(), MEDIA_DIR_PREFIX + "/a" + account);
                    File backupMedia = new File(backupDir, MEDIA_DIR_PREFIX + "/a" + account);
                    if (backupMedia.exists()) {
                        jgCopyDir(backupMedia, mediaDir);
                    }
                    // JG: validate the restored rows before allowing the following backup job.
                    if (!jgDbHasRows(mainDb)) {
                        throw new IOException("Restored snapshot database has no readable rows");
                    }
                    JgLog.force("JG restore: from backup, account " + account);
                }
            } catch (Exception e) {
                backupAllowed = false;
                JgLog.e("JG restore failed: " + e);
                FileLog.e(e);
            }
        });
    }

    private void backupDatabase() {
        queue.postRunnable(() -> {
            // JG: restore/backup run FIFO on this same queue.
            if (!backupAllowed) {
                JgLog.force("JG backup skipped after failed restore, account " + account);
                return;
            }
            try {
                File mainDb = ApplicationLoader.applicationContext.getDatabasePath(DB_PREFIX + account + ".db");
                File backupDir = new File(ApplicationLoader.applicationContext.getFilesDir(), BACKUP_DIR_NAME);
                File backupDb = new File(backupDir, DB_PREFIX + account + ".db");

                // JG: НЕ бэкапим пустую/битую базу — иначе затрём последнюю хорошую копию
                if (!jgDbHasRows(mainDb)) {
                    return;
                }
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }
                if (db != null) {
                    // JG: сбрасываем WAL в основной файл перед копией
                    try {
                        Cursor c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null);
                        if (c != null) {
                            c.close();
                        }
                    } catch (Exception ignored) {
                    }
                }
                // JG: retain existing backup media until every new media copy succeeds.
                File mediaDir = new File(ApplicationLoader.applicationContext.getFilesDir(), MEDIA_DIR_PREFIX + "/a" + account);
                File backupMedia = new File(backupDir, MEDIA_DIR_PREFIX + "/a" + account);
                if (mediaDir.exists()) {
                    jgCopyDir(mediaDir, backupMedia);
                }
                copyBackupFile(mainDb, backupDb);
                for (File sidecar : jgDbSidecars(mainDb)) {
                    if (sidecar.exists()) {
                        copyBackupFile(sidecar, new File(backupDir, sidecar.getName()));
                    } else {
                        File backupSidecar = new File(backupDir, sidecar.getName());
                        if (backupSidecar.exists()) {
                            backupSidecar.delete();
                        }
                    }
                }
                // JG: after all copies succeed, remove stale backup media (bounded mirror).
                if (mediaDir.exists()) {
                    jgPruneBackupMedia(mediaDir, backupMedia);
                }
                JgLog.force("JG backup: done, account " + account);
            } catch (Exception e) {
                JgLog.e("JG backup failed: " + e);
                FileLog.e(e);
            }
        });
    }

    // JG: уникальные имена — copyFile(File,File) в этом классе уже занят
    private static void jgCopyDir(File source, File dest) throws IOException {
        if (!source.exists()) {
            return;
        }
        // JG: unreadable/missing destination must be a reported backup failure.
        if (!dest.isDirectory() && !dest.mkdirs()) {
            throw new IOException("Snapshot media directory unavailable");
        }
        File[] files = source.listFiles();
        if (files == null) {
            throw new IOException("Snapshot media directory unreadable");
        }
        for (File file : files) {
            File target = new File(dest, file.getName());
            if (file.isDirectory()) {
                jgCopyDir(file, target);
            } else {
                copyBackupFile(file, target);
            }
        }
    }

    // JG: clean a successful backup mirror without touching any source media.
    private static void jgPruneBackupMedia(File source, File backup) throws IOException {
        File[] files = backup.listFiles();
        if (files == null) {
            if (backup.exists()) {
                throw new IOException("Backup media directory unreadable");
            }
            return;
        }
        for (File file : files) {
            File original = new File(source, file.getName());
            if (!original.exists()) {
                jgDeleteDir(file);
            } else if (file.isDirectory()) {
                jgPruneBackupMedia(original, file);
            }
        }
    }

    private static void jgDeleteDir(File dir) throws IOException {
        if (dir == null || !dir.exists()) {
            return;
        }
        // JG: prune may also receive a single stale media file.
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    jgDeleteDir(file);
                } else if (!file.delete()) {
                    throw new IOException("Stale backup media removal failed");
                }
            }
        } else if (dir.isDirectory()) {
            throw new IOException("Stale backup media directory unreadable");
        }
        if (!dir.delete()) {
            throw new IOException("Stale backup media removal failed");
        }
    }

    public static final class DeletedMessage {
        public final long dialogId;
        public final int messageId;
        public final int date;
        public final boolean out;
        public final long senderId;
        public final String msgType;
        public final String text; // v2: текстовый снапшот (null = не было загружено/нет текста)
        public final byte[] raw;
        public final long deletedAt;
        public final boolean contentNeverLoaded; // v2: true = контент никогда не был загружен
        // JG v4-media: метаданные медиа-снапшота
        public final String mediaType; // null = не медиа
        public final String mediaFile; // имя файла копии (null = копии нет)
        public final String mediaPath; // абсолютный путь к копии (null = копии нет)
        public final String mediaName;
        public final long mediaSize;
        public final int mediaDuration;
        public final long groupId;
        // JG v7: данные для нативного ghost-рендера медиа
        public final String localPath; // путь в кэше Telegram на момент capture (null = не было)
        public final String thumbB64; // base64 JPEG-превью (null = превью нет)
        public final int mediaW; // ширина (0 = неизвестно)
        public final int mediaH; // высота (0 = неизвестно)
        // JG: detached media, prepared before posting this snapshot to UI (not persisted).
        public JgGhostMedia ghostMedia;

        public DeletedMessage(long dialogId, int messageId, int date, boolean out, long senderId, String msgType, String text, byte[] raw, long deletedAt, boolean contentNeverLoaded) {
            this(dialogId, messageId, date, out, senderId, msgType, text, raw, deletedAt, contentNeverLoaded, null, null, null, null, 0, 0, 0, null, null, 0, 0);
        }

        public DeletedMessage(long dialogId, int messageId, int date, boolean out, long senderId, String msgType, String text, byte[] raw, long deletedAt, boolean contentNeverLoaded,
                              String mediaType, String mediaFile, String mediaPath, String mediaName, long mediaSize, int mediaDuration, long groupId,
                              String localPath, String thumbB64, int mediaW, int mediaH) {
            this.dialogId = dialogId;
            this.messageId = messageId;
            this.date = date;
            this.out = out;
            this.senderId = senderId;
            this.msgType = msgType;
            this.text = text;
            this.raw = raw;
            this.deletedAt = deletedAt;
            this.contentNeverLoaded = contentNeverLoaded;
            this.mediaType = mediaType;
            this.mediaFile = mediaFile;
            this.mediaPath = mediaPath;
            this.mediaName = mediaName;
            this.mediaSize = mediaSize;
            this.mediaDuration = mediaDuration;
            this.groupId = groupId;
            this.localPath = localPath;
            this.thumbB64 = thumbB64;
            this.mediaW = mediaW;
            this.mediaH = mediaH;
        }

        // Совместимость с v1
        public DeletedMessage(long dialogId, int messageId, int date, boolean out, long senderId, String msgType, String text, byte[] raw, long deletedAt) {
            this(dialogId, messageId, date, out, senderId, msgType, text, raw, deletedAt, false);
        }
    }
}
