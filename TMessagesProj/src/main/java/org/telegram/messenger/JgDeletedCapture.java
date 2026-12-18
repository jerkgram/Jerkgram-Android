package org.telegram.messenger;

import android.text.TextUtils;
import android.util.SparseArray;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Locale;

public class JgDeletedCapture {

    public static void capture(int account, long dialogId, ArrayList<Integer> mids, boolean scheduled) {
        try {
            if (mids == null || mids.isEmpty() || scheduled) {
                return;
            }
            MessagesController messagesController = MessagesController.getInstance(account);
            ArrayList<CapturedMessage> captured = new ArrayList<>();
            // Capture from memory here. The archive owns all disk writes.
            SparseArray<MessageObject> dialogMessagesByIds = messagesController.dialogMessagesByIds;
            for (int a = 0, size = mids.size(); a < size; a++) {
                Integer mid = mids.get(a);
                if (mid == null) {
                    continue;
                }
                try {
                    MessageObject obj = dialogMessagesByIds != null ? dialogMessagesByIds.get(mid) : null;
                    if (obj != null && dialogId != 0 && obj.getDialogId() != dialogId) obj = null;
                    if (obj == null) {
                        obj = findInDialogBuckets(messagesController.dialogMessage, dialogId, mid);
                    }
                    if (obj == null || !isCapturable(obj)) {
                        continue;
                    }
                    TLRPC.Message message = obj.messageOwner;
                    if (message == null) {
                        continue;
                    }
                    byte[] raw = JgDeletedMessagesStore.serializeMessage(message);
                    if (raw == null) {
                        JgLog.w("JG deleted messages: skip id=" + mid + ", serialization failed");
                        continue;
                    }
                    captured.add(new CapturedMessage(
                            obj.getDialogId(),
                            obj.getId(),
                            message.date,
                            message.out,
                            getSenderPeerId(message),
                            describeMessage(message),
                            message.message != null ? message.message : "",
                            raw
                    ));
                    attachMediaInfo(captured.get(captured.size() - 1), message);
                    captured.get(captured.size() - 1).mediaGroupId = message.grouped_id;
                } catch (Throwable t) {
                    JgLog.w("JG deleted messages: capture skip mid=" + mid + ": " + t);
                }
            }
            if (captured.isEmpty()) {
                return;
            }
            JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
            store.getQueue().postRunnable(() -> {
                try {
                    store.addCaptured(captured);
                    if (JgLog.isVerboseEnabled()) JgLog.i("JG deleted messages: captured " + captured.size());
                } catch (Throwable t) {
                    JgLog.w("JG deleted messages: store write failed: " + t);
                }
            });
        } catch (Throwable t) {
            JgLog.w("JG deleted messages: capture failed: " + t);
        }
    }

    // Enqueue the read before Telegram schedules deletion on the same storage queue.
    public static void captureRemote(int account, long dialogId, ArrayList<Integer> mids) {
        try {
            if (mids == null || mids.isEmpty() || DialogObject.isEncryptedDialog(dialogId)) {
                return;
            }
            MessagesController messagesController = MessagesController.getInstance(account);
            SparseArray<MessageObject> dialogMessagesByIds = messagesController.dialogMessagesByIds;
            if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + ": dialog=" + dialogId + " mids=" + mids
                    + " idsHave=" + (dialogMessagesByIds != null ? dialogMessagesByIds.size() : -1)
                    + " buckets=" + (messagesController.dialogMessage != null ? messagesController.dialogMessage.size() : -1));
            ArrayList<CapturedMessage> captured = new ArrayList<>();
            ArrayList<Integer> missed = new ArrayList<>();
            for (int a = 0, size = mids.size(); a < size; a++) {
                Integer midObj = mids.get(a);
                if (midObj == null) {
                    continue;
                }
                int mid = midObj;
                try {
                    MessageObject obj = dialogMessagesByIds != null ? dialogMessagesByIds.get(mid) : null;
                    if (obj != null && dialogId != 0 && obj.getDialogId() != dialogId) obj = null;
                    if (obj == null) {
                        obj = findInDialogBuckets(messagesController.dialogMessage, dialogId, mid);
                    }
                    CapturedMessage cm = null;
                    if (obj != null && obj.messageOwner != null && isCapturable(obj)) {
                        cm = fromMessage(obj.getDialogId(), obj.messageOwner);
                    }
                    if (cm != null) {
                        captured.add(cm);
                        if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " mid=" + mid + ": cache=HIT db=n/a saved=y textLen=" + textLen(cm));
                    } else {
                        missed.add(mid);
                    }
                } catch (Throwable t) {
                    missed.add(mid);
                    JgLog.e("JG remote capture mid=" + mid + ": cache lookup failed: " + t);
                }
            }
            if (!captured.isEmpty()) {
                persistCaptured(account, captured);
            }
            if (missed.isEmpty()) {
                if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " done: dialog=" + dialogId + " cacheHits=" + captured.size() + " dbHits=0 placeholders=0 noLocalCopy=0");
                return;
            }
            captureFromDatabase(account, dialogId, missed, captured.size());
        } catch (Throwable t) {
            JgLog.e("JG: remote capture failed: " + t);
        }
    }

    private static void captureFromDatabase(int account, long dialogId, ArrayList<Integer> missed, int cacheHits) {
        try {
            MessagesStorage storage = MessagesStorage.getInstance(account);
            storage.getStorageQueue().postRunnable(() -> {
                ArrayList<CapturedMessage> captured = new ArrayList<>();
                ArrayList<Integer> notFound = new ArrayList<>(missed);
                try {
                    SQLiteDatabase database = storage.getDatabase();
                    if (database != null) {
                        String ids = TextUtils.join(",", missed);
                        String query = dialogId != 0
                                ? String.format(Locale.US, "SELECT mid, uid, data FROM messages_v2 WHERE mid IN(%s) AND uid = %d", ids, dialogId)
                                : String.format(Locale.US, "SELECT mid, uid, data FROM messages_v2 WHERE mid IN(%s) AND is_channel = 0", ids);
                        SQLiteCursor cursor = database.queryFinalized(query);
                        try {
                            while (cursor.next()) {
                                int mid = cursor.intValue(0);
                                long rowDialogId = cursor.longValue(1);
                                if (DialogObject.isEncryptedDialog(rowDialogId)) {
                                    notFound.remove((Integer) mid);
                                    if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " mid=" + mid + ": cache=MISS db=SKIP(encrypted) saved=n textLen=0");
                                    continue;
                                }
                                CapturedMessage cm = null;
                                NativeByteBuffer data = cursor.byteBufferValue(2);
                                try {
                                    if (data != null) {
                                        TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                                        if (message != null) {
                                            // Keep attachPath for media that exists only on this device.
                                            message.readAttachPath(data, UserConfig.getInstance(account).clientUserId);
                                        }
                                        cm = fromMessage(rowDialogId, message);
                                    }
                                } finally {
                                    if (data != null) {
                                        data.reuse();
                                    }
                                }
                                if (cm != null) {
                                    notFound.remove((Integer) mid);
                                    captured.add(cm);
                                    if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " mid=" + mid + ": cache=MISS db=HIT saved=y textLen=" + textLen(cm));
                                }
                            }
                        } finally {
                            cursor.dispose();
                        }
                    }
                } catch (Throwable t) {
                    JgLog.e("JG: remote capture db fallback failed: " + t);
                }
                JgReceivedMessages.restore(storage, dialogId, notFound, captured);
                int placeholders = 0;
                if (dialogId != 0) {
                    for (int a = 0, size = notFound.size(); a < size; a++) {
                        try {
                            Integer mid = notFound.get(a);
                            if (mid == null) {
                                continue;
                            }
                            TLRPC.Message emptyMsg = new TLRPC.TL_message();
                            emptyMsg.id = mid;
                            emptyMsg.date = (int) (System.currentTimeMillis() / 1000L);
                            byte[] raw = JgDeletedMessagesStore.serializeMessage(emptyMsg);
                            if (raw != null) {
                                captured.add(new CapturedMessage(dialogId, mid, emptyMsg.date, false, 0, "text", null, raw));
                                captured.get(captured.size() - 1).contentNeverLoaded = true;
                                placeholders++;
                                if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " mid=" + mid + ": cache=MISS db=MISS saved=y(placeholder) textLen=0");
                            }
                        } catch (Throwable t) {
                            JgLog.e("JG remote capture placeholder failed: " + t);
                        }
                    }
                } else {
                    for (int a = 0, size = notFound.size(); a < size; a++) {
                        if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " mid=" + notFound.get(a) + ": cache=MISS db=MISS saved=n textLen=0 (no local copy)");
                    }
                }
                if (!captured.isEmpty()) {
                    persistCaptured(account, captured);
                }
                if (JgLog.isVerboseEnabled()) JgLog.force("JG remote capture a" + account + " done: dialog=" + dialogId + " cacheHits=" + cacheHits
                        + " dbHits=" + (captured.size() - placeholders)
                        + " placeholders=" + placeholders
                        + " noLocalCopy=" + (dialogId == 0 ? notFound.size() : 0));
            });
        } catch (Throwable t) {
            JgLog.e("JG: remote capture db post failed: " + t);
        }
    }

    private static void persistCaptured(int account, ArrayList<CapturedMessage> captured) {
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            try {
                store.addCaptured(captured);
                if (JgLog.isVerboseEnabled()) JgLog.i("JG remote capture a" + account + ": persisted " + captured.size());
            } catch (Throwable t) {
                JgLog.e("JG: store write failed: " + t);
            }
        });
    }

    public static void captureAdminLog(int account, long channelId, TLRPC.TL_channels_adminLogResults result) {
        if (channelId <= 0 || result == null || !JgSettingsStore.deletedMessagesEnabled(account)) return;
        ArrayList<CapturedMessage> captured = new ArrayList<>();
        for (TLRPC.TL_channelAdminLogEvent event : result.events) {
            if (!(event.action instanceof TLRPC.TL_channelAdminLogEventActionDeleteMessage)) continue;
            TLRPC.Message message = ((TLRPC.TL_channelAdminLogEventActionDeleteMessage) event.action).message;
            if (message == null || message.id <= 0 || message instanceof TLRPC.TL_messageEmpty) continue;
            if (message.peer_id != null && message.peer_id.channel_id != 0
                    && message.peer_id.channel_id != channelId) continue;
            CapturedMessage item = fromMessage(-channelId, message);
            if (item != null) captured.add(item);
        }
        // Existing unique(dialog,message) repair upgrades placeholders without duplicates.
        if (!captured.isEmpty()) {
            JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
            store.getQueue().postRunnable(() -> {
                store.addCaptured(captured);
                JgGhostMediaCache.clear(account);
                long generation = store.getMediaGeneration();
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != store.getMediaGeneration()) return;
                    for (CapturedMessage item : captured) {
                        if (!item.alreadyStored) NotificationCenter.getInstance(account).postNotificationName(
                                NotificationCenter.jgDeletedMediaReady, item.dialogId, item.messageId, generation);
                    }
                });
            });
        }
    }

    private static int textLen(CapturedMessage cm) {
        return cm != null && cm.text != null ? cm.text.length() : 0;
    }

    static CapturedMessage fromMessage(long dialogId, TLRPC.Message message) {
        if (!JgProtectedContent.canArchive(message) || message instanceof TLRPC.TL_messageEmpty
                || DialogObject.isEncryptedDialog(dialogId) && message.ttl > 0) {
            return null;
        }
        byte[] raw = JgDeletedMessagesStore.serializeMessage(message);
        if (raw == null) {
            JgLog.w("JG remote capture: skip mid=" + message.id + ", serialization failed");
            return null;
        }
        CapturedMessage cm = new CapturedMessage(
                dialogId,
                message.id,
                message.date,
                message.out,
                getSenderPeerId(message),
                describeMessage(message),
                message.message != null ? message.message : "",
                raw);
        attachMediaInfo(cm, message);
        cm.mediaGroupId = message.grouped_id;
        return cm;
    }

    private static MessageObject findInDialogBuckets(LongSparseArray<ArrayList<MessageObject>> dialogMessage, long targetDialogId, int mid) {
        if (dialogMessage == null) {
            return null;
        }
        for (int b = 0, dictSize = dialogMessage.size(); b < dictSize; b++) {
            long did = dialogMessage.keyAt(b);
            if (targetDialogId != 0 && did != targetDialogId) {
                continue;
            }
            ArrayList<MessageObject> bucket = dialogMessage.valueAt(b);
            if (bucket == null) {
                continue;
            }
            for (int c = 0, bucketSize = bucket.size(); c < bucketSize; c++) {
                MessageObject obj = bucket.get(c);
                if (obj != null && obj.getId() == mid) {
                    return obj;
                }
            }
        }
        return null;
    }

    private static boolean isCapturable(MessageObject messageObject) {
        TLRPC.Message message = messageObject.messageOwner;
        if (messageObject.jgDeleted || message == null || message instanceof TLRPC.TL_messageEmpty) {
            return false;
        }
        return JgProtectedContent.canArchive(messageObject.messageOwner);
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

    public static void attachMediaInfo(CapturedMessage target, TLRPC.Message message) {
        if (target != null && message != null) target.randomId = message.random_id;
        if (target == null || message == null || message.action != null || message.media == null) {
            return;
        }
        try {
            if (message.media instanceof TLRPC.TL_messageMediaPhoto) {
                target.mediaType = "photo";
                TLRPC.Photo photo = ((TLRPC.TL_messageMediaPhoto) message.media).photo;
                if (photo != null && photo.sizes != null) {
                    for (int a = 0, size = photo.sizes.size(); a < size; a++) {
                        TLRPC.PhotoSize ps = photo.sizes.get(a);
                        if (ps != null && ps.size > target.mediaSize) {
                            target.mediaSize = ps.size;
                        }
                        if (ps != null && ps.w > target.mediaW) {
                            target.mediaW = ps.w;
                            target.mediaH = ps.h;
                        }
                    }
                }
                return;
            }
            if (message.media instanceof TLRPC.TL_messageMediaDocument) {
                TLRPC.Document document = message.media.document;
                if (document == null) {
                    return;
                }
                target.mediaSize = document.size;
                target.mediaName = FileLoader.getDocumentFileName(document);
                boolean isAnimated = false;
                boolean isSticker = false;
                for (int a = 0, size = document.attributes.size(); a < size; a++) {
                    TLRPC.DocumentAttribute attr = document.attributes.get(a);
                    if (attr instanceof TLRPC.TL_documentAttributeAnimated) {
                        isAnimated = true;
                    } else if (attr instanceof TLRPC.TL_documentAttributeSticker) {
                        isSticker = true;
                        target.mediaName = ((TLRPC.TL_documentAttributeSticker) attr).alt;
                    } else if (attr instanceof TLRPC.TL_documentAttributeVideo) {
                        target.mediaDuration = (int) ((TLRPC.TL_documentAttributeVideo) attr).duration;
                        TLRPC.TL_documentAttributeVideo video = (TLRPC.TL_documentAttributeVideo) attr;
                        if (video.w > target.mediaW) {
                            target.mediaW = video.w;
                            target.mediaH = video.h;
                        }
                        if (video.round_message) {
                            target.mediaType = "round";
                        } else if (target.mediaType == null) {
                            target.mediaType = "video";
                        }
                    } else if (attr instanceof TLRPC.TL_documentAttributeAudio) {
                        TLRPC.TL_documentAttributeAudio audio = (TLRPC.TL_documentAttributeAudio) attr;
                        target.mediaDuration = (int) audio.duration;
                        if (audio.voice) {
                            target.mediaType = "voice";
                        } else if (target.mediaType == null) {
                            target.mediaType = "audio";
                            String title = audio.title != null ? audio.title : "";
                            String performer = audio.performer != null ? audio.performer : "";
                            if (!title.isEmpty() && !performer.isEmpty()) {
                                target.mediaName = performer + " — " + title;
                            } else if (!title.isEmpty()) {
                                target.mediaName = title;
                            }
                        }
                    }
                }
                if (isSticker) {
                    target.mediaType = "sticker";
                } else if (isAnimated) {
                    target.mediaType = "gif";
                } else if (target.mediaType == null) {
                    target.mediaType = "document";
                }
            }
        } catch (Throwable t) {
            target.mediaType = null;
            JgLog.w("JG deleted messages: media info extraction failed: " + t);
        }
    }

    public static final class CapturedMessage {
        public final long dialogId;
        public final int messageId;
        public final int date;
        public final boolean out;
        public final long senderId;
        public final String msgType;
        public final String text;
        public final byte[] raw;
        public long randomId;
        public String mediaType; // photo/video/gif/voice/round/sticker/audio/document
        public String mediaName;
        public int mediaDuration;
        public long mediaSize;
        public long mediaGroupId;
        public int mediaW;
        public int mediaH;
        public boolean alreadyStored;
        public boolean contentNeverLoaded;
        public String sourcePath;

        public CapturedMessage(long dialogId, int messageId, int date, boolean out, long senderId, String msgType, String text, byte[] raw) {
            this.dialogId = dialogId;
            this.messageId = messageId;
            this.date = date;
            this.out = out;
            this.senderId = senderId;
            this.msgType = msgType;
            this.text = text;
            this.raw = raw;
        }
    }

    public static TLRPC.Peer peerForDialog(int account, long dialogId) {
        if (dialogId > 0) {
            TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
            peer.user_id = (int) dialogId;
            return peer;
        }
        long chatId = -dialogId;
        try {
            TLRPC.Chat chat = MessagesController.getInstance(account).getChat(chatId);
            if (chat != null && ChatObject.isChannel(chat)) {
                TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
                peer.channel_id = (int) chatId;
                return peer;
            }
            if (chat != null) {
                TLRPC.TL_peerChat peer = new TLRPC.TL_peerChat();
                peer.chat_id = (int) chatId;
                return peer;
            }
        } catch (Throwable ignored) {
        }
        TLRPC.TL_peerChannel peer = new TLRPC.TL_peerChannel();
        peer.channel_id = (int) chatId;
        return peer;
    }

    public static TLRPC.Message deserializeSnapshot(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        try {
            return JgDeletedMessagesStore.deserializeMessage(raw);
        } catch (Throwable t) {
            JgLog.w("JG recovered replies: snapshot deserialize failed: " + t);
            return null;
        }
    }
}
