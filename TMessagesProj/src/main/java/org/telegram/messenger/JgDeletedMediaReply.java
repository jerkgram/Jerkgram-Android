package org.telegram.messenger;

import android.graphics.BitmapFactory;
import android.util.Base64;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;

// JG: explicit media replies. Store queue resolves/stages full originals; native sender owns every outgoing row/upload.
public final class JgDeletedMediaReply {
    private static final int[] preparing = new int[UserConfig.MAX_ACCOUNT_COUNT]; // UI only
    private static final long MAX_STAGED_BYTES = 1024L * 1024 * 1024;

    public static boolean isMedia(int account, MessageObject source) {
        if (source == null || source.currentAccount != account || source.messageOwner == null || source.getId() <= 0
                || source.contentNeverLoaded || !JgSettingsStore.deletedMessagesEnabled(account)
                || DialogObject.isEncryptedDialog(source.getDialogId()) || source.isEphemeral()) return false;
        TLRPC.Message m = source.messageOwner;
        return m.action == null && m.media != null && m.media.ttl_seconds == 0
                && (m.media.photo != null || m.media.document != null);
    }

    public static boolean isDeletedMedia(int account, MessageObject source) {
        return source != null && source.jgDeleted && isMedia(account, source);
    }

    public static MessageObject composerSnapshot(int account, MessageObject source) {
        SerializedData data = new SerializedData(); source.messageOwner.serializeToStream(data);
        SerializedData input = new SerializedData(data.toByteArray());
        TLRPC.Message copy;
        try { copy = TLRPC.Message.TLdeserialize(input, input.readInt32(true), true); }
        finally { data.cleanup(); input.cleanup(); }
        copy.dialog_id = source.getDialogId();
        MessageObject result = new MessageObject(account, copy, false, false);
        result.jgDeleted = true; result.jgMediaType = source.jgMediaType;
        result.jgMediaGroupCount = source.jgMediaGroupCount;
        return result;
    }

    private static final class Item {
        TLRPC.TL_photo photo;
        TLRPC.TL_document document;
        String path;
        boolean round;
    }

    public static final class Plan {
        public final int account, sourceId;
        public final long sourceDialog, session, generation;
        private final long author;
        private final ArrayList<Item> items = new ArrayList<>();
        private final ArrayList<File> staged = new ArrayList<>();
        private final StringBuilder original = new StringBuilder();
        private final ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        private boolean handedOff;

        private Plan(int account, int id, long did, long author, long session, long generation) {
            this.account = account; sourceId = id; sourceDialog = did; this.author = author;
            this.session = session; this.generation = generation;
        }

        public boolean matches(int account, MessageObject source) {
            return !handedOff && this.account == account && source != null && sourceId == source.getId()
                    && sourceDialog == source.getDialogId() && current();
        }

        private boolean current() {
            return session == UserConfig.getInstance(account).getClientUserId()
                    && generation == JgDeletedMessagesStore.getInstance(account).getMediaGeneration()
                    && JgSettingsStore.deletedMessagesEnabled(account);
        }

        private JgDeletedReply.Body body(String answer, ArrayList<TLRPC.MessageEntity> answerEntities) {
            return JgDeletedReply.body(account, author, original.toString(), entities, answer, answerEntities);
        }

        private boolean separate(JgDeletedReply.Body body, boolean webPreview) {
            return items.get(0).round || webPreview || body.text.length() > MessagesController.getInstance(account).getCaptionMaxLengthLimit();
        }

        public int messageCount(CharSequence answer, boolean preview) {
            JgDeletedReply.Body body = body(answer.toString(), null);
            return items.size() + (separate(body, preview)
                    ? JgDeletedReply.countParts(body.text.length(), MessagesController.getInstance(account).getMaxMessageLength()) : 0);
        }

        public boolean canSchedule(CharSequence answer, boolean preview) {
            return !separate(body(answer.toString(), null), preview);
        }

        // JG: full caption when supported; rounds/long captions get durable normal text linked to the NEW media ID.
        public boolean send(SendMessagesHelper.SendMessageParams template) {
            if (handedOff || !current()) return false;
            JgDeletedReply.Body body = body(template.message, template.entities);
            boolean separate = separate(body, template.webPage != null || template.mediaWebPage != null);
            if (separate && template.scheduleDate != 0) return false;
            MessageObject[] anchor = {null};
            long group = items.size() > 1 ? Utilities.random.nextLong() : 0;
            if (group == 0 && items.size() > 1) group = 1;
            ArrayList<SendMessagesHelper.SendMessageParams> outgoing = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                Item item = items.get(i);
                HashMap<String, String> meta = new HashMap<>();
                meta.put("jg_media_reply_anchor_v1", Long.toString(session));
                if (item.photo != null) meta.put("jg_original_photo_v1", "1");
                if (group != 0) { meta.put("groupId", Long.toString(group)); if (i == items.size() - 1) meta.put("final", "1"); }
                String caption = !separate && i == 0 ? body.text : "";
                ArrayList<TLRPC.MessageEntity> captionEntities = !separate && i == 0 ? body.entities : new ArrayList<>();
                SendMessagesHelper.SendMessageParams p = item.photo != null
                        ? SendMessagesHelper.SendMessageParams.of(item.photo, item.path, template.peer, null, template.replyToTopMsg,
                            caption, captionEntities, null, meta, template.notify, template.scheduleDate, template.scheduleRepeatPeriod, 0, null, false)
                        : SendMessagesHelper.SendMessageParams.of(item.document, null, item.path, template.peer, null, template.replyToTopMsg,
                            caption, captionEntities, null, meta, template.notify, template.scheduleDate, template.scheduleRepeatPeriod, 0, null, null, false);
                context(template, p, i == 0);
                if (i == 0) p.jgMediaReplyPrepared = object -> anchor[0] = object;
                outgoing.add(p);
            }
            handedOff = true; // native pending rows now own the staged paths, including retries/restart
            for (SendMessagesHelper.SendMessageParams p : outgoing) SendMessagesHelper.getInstance(account).sendMessage(p);
            if (separate && anchor[0] != null) {
                int index = 0;
                for (JgDeletedReply.Body part : JgDeletedReply.split(body, MessagesController.getInstance(account).getMaxMessageLength())) {
                    HashMap<String, String> meta = new HashMap<>();
                    meta.put(JgMediaReplyLink.PARENT, Long.toString(anchor[0].messageOwner.random_id));
                    meta.put(JgMediaReplyLink.SESSION, Long.toString(session));
                    SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(part.text, template.peer,
                            null, template.replyToTopMsg, index == 0 ? template.webPage : null, false, part.entities,
                            null, meta, template.notify, 0, 0, null, false);
                    p.mediaWebPage = index == 0 ? template.mediaWebPage : null;
                    context(template, p, false); index++;
                    SendMessagesHelper.getInstance(account).sendMessage(p);
                }
            }
            JgLog.force("JG media reply a" + account + " mid=" + sourceId + " items=" + items.size()
                    + " upload=ORIGINAL_BYTES text=" + (separate ? "LINKED" : "CAPTION"));
            return !separate || anchor[0] != null;
        }
    }

    private static void context(SendMessagesHelper.SendMessageParams from, SendMessagesHelper.SendMessageParams to, boolean first) {
        to.sendMessageChatArguments = from.sendMessageChatArguments; to.payStars = from.payStars;
        to.monoForumPeer = from.monoForumPeer; to.suggestionParams = from.suggestionParams;
        to.effect_id = first ? from.effect_id : 0; to.invert_media = from.invert_media;
    }

    public static void discard(Plan plan) {
        if (plan == null || plan.handedOff) return;
        JgDeletedMessagesStore.getInstance(plan.account).getQueue().postRunnable(() -> {
            for (File file : plan.staged) file.delete();
        });
    }

    // JG: explicit native upload cancellation releases ONLY our staged payload, never the retained original.
    static void cancelUpload(int account, MessageObject object) {
        if (object == null || object.messageOwner.params == null || !Long.toString(UserConfig.getInstance(account).getClientUserId())
                .equals(object.messageOwner.params.get("jg_media_reply_anchor_v1"))) return;
        String path = object.messageOwner.attachPath;
        String prefix = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "jg_reply_a" + account).getAbsolutePath() + File.separator;
        if (path == null || !path.startsWith(prefix) || path.substring(prefix.length()).contains(File.separator)) return;
        JgDeletedMessagesStore.getInstance(account).getQueue().postRunnable(() -> new File(path).delete());
    }

    public interface Callback { void run(Plan plan, int errorString); }

    // JG: only an explicit send; all SQLite, full-file validation and verified copies stay off main.
    public static void prepare(int account, MessageObject source, Callback callback) {
        if (!isDeletedMedia(account, source) || preparing[account] >= 2) {
            callback.run(null, R.string.JgDeletedReplyMediaUnavailable); return;
        }
        preparing[account]++;
        int id = source.getId(), expected = Math.max(1, source.jgMediaGroupCount);
        long did = source.getDialogId(), user = UserConfig.getInstance(account).getClientUserId();
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        long generation = store.getMediaGeneration();
        store.getQueue().postRunnable(() -> {
            Plan plan = null;
            int error = R.string.JgDeletedReplyMediaUnavailable;
            try {
                ArrayList<JgDeletedMessagesStore.DeletedMessage> snapshots = store.getMediaReplyMessages(did, id);
                if (snapshots.isEmpty() || snapshots.size() > 10 || snapshots.size() < expected) throw new IllegalStateException("Incomplete album");
                long author = snapshots.get(0).senderId;
                plan = new Plan(account, id, did, author, user, generation);
                File directory = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "jg_reply_a" + account);
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("No staging directory");
                File[] prior = directory.listFiles(); long total = 0;
                if (prior == null || prior.length + snapshots.size() > 32) throw new IllegalStateException("Staging full");
                for (File file : prior) total += file.length();
                boolean selected = false;
                for (JgDeletedMessagesStore.DeletedMessage snapshot : snapshots) {
                    if (!plan.current() || snapshot.contentNeverLoaded || snapshot.senderId != author) throw new IllegalStateException("Stale snapshot");
                    selected |= snapshot.messageId == id;
                    TLRPC.Message message = JgGhostMedia.deserialize(account, snapshot.raw);
                    if (message == null || message.action != null || message.media == null || message.media.ttl_seconds != 0)
                        throw new IllegalStateException("No original TL");
                    Item item = new Item(); File original;
                    int width = 0, height = 0;
                    if (message.media.photo != null) {
                        TLRPC.PhotoSize largest = JgDeletedMediaDownload.largest(message);
                        JgGhostPhoto.Result photo = JgGhostPhoto.find(account, message, snapshot.mediaPath, snapshot.localPath);
                        if (largest == null || photo.file == null || photo.width < largest.w || photo.height < largest.h) {
                            JgDeletedMediaDownload.requestForReply(account, snapshot); continue; // JG: request every missing album original before refusing partial dispatch.
                        }
                        original = photo.file; width = photo.width; height = photo.height;
                    } else if (message.media.document instanceof TLRPC.TL_document) {
                        original = JgGhostDocument.find(account, message, snapshot.mediaPath, snapshot.localPath);
                        if (original == null) { JgDeletedMediaDownload.requestForReply(account, snapshot); continue; }
                        if (snapshots.size() > 1 && !MessageObject.isVideoDocument(message.media.document))
                            throw new IllegalStateException("Unsupported album member");
                        item.document = (TLRPC.TL_document) message.media.document;
                        if (item.document.mime_type == null || item.document.mime_type.isEmpty()) throw new IllegalStateException("No original MIME type");
                        item.round = MessageObject.isRoundVideoDocument(item.document);
                        if (item.round && snapshots.size() > 1) throw new IllegalStateException("Round is not an album member");
                        item.document.id = 0; item.document.access_hash = 0; item.document.file_reference = new byte[0];
                        item.document.thumbs.clear(); item.document.video_thumbs.clear(); item.document.flags &= ~3;
                    } else throw new IllegalStateException("Unsupported media");
                    long volume = -Math.max(1, Utilities.random.nextLong() & Long.MAX_VALUE);
                    String name = volume + "_0.jpg";
                    File upload = item.document == null ? new File(directory, name)
                            : new File(directory, volume + "." + extension(item.document.mime_type));
                    total += original.length();
                    if (original.length() <= 0 || total > MAX_STAGED_BYTES) throw new IllegalStateException("Staging byte limit");
                    plan.staged.add(upload); JgMediaReplyFiles.copy(original, upload);
                    item.path = upload.getAbsolutePath();
                    if (item.document == null) {
                        item.photo = new TLRPC.TL_photo(); item.photo.file_reference = new byte[0];
                        item.photo.sizes.add(size(volume, width, height, (int) upload.length()));
                    } else {
                        item.document.size = upload.length();
                        File thumb = null;
                        try { thumb = thumb(snapshot, item.document); } catch (Exception ignored) { /* JG: optional preview cannot discard a full original. */ }
                        if (thumb != null) plan.staged.add(thumb);
                    }
                    String caption = message.message == null ? "" : message.message;
                    // JG: quote real captions only; native media cards already identify the media type.
                    if (!caption.isEmpty() && plan.original.length() > 0) plan.original.append('\n');
                    int offset = plan.original.length(); plan.original.append(caption);
                    for (TLRPC.MessageEntity entity : message.entities) {
                        if (entity == null || entity.offset < 0 || entity.length <= 0 || (long) entity.offset + entity.length > caption.length()) continue;
                        SerializedData data = new SerializedData(); entity.serializeToStream(data);
                        SerializedData input = new SerializedData(data.toByteArray());
                        TLRPC.MessageEntity copy = TLRPC.MessageEntity.TLdeserialize(input, input.readInt32(true), true);
                        data.cleanup(); input.cleanup(); copy.offset += offset; plan.entities.add(copy);
                    }
                    plan.items.add(item);
                    JgLog.force("JG media reply prepared a" + account + " mid=" + snapshot.messageId
                            + " bytes=" + upload.length() + " copy=SHA256_OK");
                }
                if (!selected || !plan.current() || plan.items.size() != snapshots.size()) throw new IllegalStateException("Originals incomplete or stale");
            } catch (Exception e) {
                JgLog.force("JG media reply prepare failed a" + account + " mid=" + id + " reason=" + e.getMessage());
                if (plan != null) { for (File file : plan.staged) file.delete(); }
                plan = null;
            }
            Plan result = plan;
            AndroidUtilities.runOnUIThread(() -> { preparing[account]--; callback.run(result, error); });
        });
    }

    private static String extension(String mime) {
        if ("video/mp4".equals(mime)) return "mp4";
        if ("audio/ogg".equals(mime)) return "ogg";
        if ("image/gif".equals(mime)) return "gif";
        return "bin";
    }

    private static TLRPC.TL_photoSize size(long volume, int w, int h, int bytes) {
        TLRPC.TL_photoSize size = new TLRPC.TL_photoSize(); size.type = "x"; size.w = w; size.h = h; size.size = bytes;
        size.location = new TLRPC.TL_fileLocationToBeDeprecated(); size.location.volume_id = volume; size.location.local_id = 0;
        return size;
    }

    // Existing small JPEG is an upload thumbnail only. Never decode/re-encode the full payload to make it.
    private static File thumb(JgDeletedMessagesStore.DeletedMessage snapshot, TLRPC.Document document) throws Exception {
        if (snapshot.thumbB64 == null || snapshot.thumbB64.length() > 270000) return null;
        byte[] bytes = Base64.decode(snapshot.thumbB64, Base64.DEFAULT);
        if (bytes.length < 2 || bytes.length > 200000 || (bytes[0] & 255) != 255 || (bytes[1] & 255) != 216) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 320 || bounds.outHeight > 320) return null;
        long volume = -Math.max(1, Utilities.random.nextLong() & Long.MAX_VALUE);
        File file = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), volume + "_0.jpg");
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); out.getFD().sync(); }
        catch (Exception e) { file.delete(); throw e; }
        document.thumbs.add(size(volume, bounds.outWidth, bounds.outHeight, bytes.length)); document.flags |= 1;
        return file;
    }

    private JgDeletedMediaReply() {}
}
