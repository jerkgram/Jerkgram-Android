package org.telegram.messenger;

import android.util.Base64;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;

// JG: outgoing replies to retained TEXT. No fabricated reply_from, user IDs or server messages.
// Native composer/storage own the source and outgoing message. This helper only prepares transport.
public final class JgDeletedReply {
    private static final int[] pending = new int[UserConfig.MAX_ACCOUNT_COUNT]; // UI thread only
    private static final String FALLBACK = "jg_deleted_reply_fallback_v1";
    private static final int MAX_PENDING = 16;
    private static final HashSet<TLObject> looking = new HashSet<>(); // at most MAX_PENDING per account
    private static final LinkedHashMap<String, Boolean>[] rejected = new LinkedHashMap[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] rejectedSession = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final String MISSING = "jg_deleted_reply_missing_v1", AUTHOR = "jg_deleted_reply_author_v1", SESSION = "jg_deleted_reply_account_user_v1";

    public static boolean isText(int account, MessageObject message) {
        if (message == null || message.currentAccount != account || message.messageOwner == null
                || message.getId() <= 0 || !JgSettingsStore.deletedMessagesEnabled(account)) return false;
        TLRPC.Message m = message.messageOwner;
        return !message.contentNeverLoaded && (message.jgMediaType == null || "text".equals(message.jgMediaType))
                && !DialogObject.isEncryptedDialog(message.getDialogId()) && !message.isEphemeral()
                && m.action == null && m.message != null && !m.message.isEmpty()
                && (m.media == null || m.media instanceof TLRPC.TL_messageMediaEmpty
                || m.media instanceof TLRPC.TL_messageMediaWebPage);
    }

    public static boolean isDeletedText(int account, MessageObject message) {
        return message != null && message.jgDeleted && isText(account, message);
    }

    // JG: native generated action text is the quote payload; an action is never re-sent or executed.
    public static boolean isService(int account, MessageObject message) {
        return message != null && message.currentAccount == account && message.messageOwner instanceof TLRPC.TL_messageService
                && message.getId() > 0 && !message.contentNeverLoaded && JgSettingsStore.deletedMessagesEnabled(account)
                && !DialogObject.isEncryptedDialog(message.getDialogId()) && !message.isEphemeral()
                && message.messageOwner.action != null && !(message.messageOwner.action instanceof TLRPC.TL_messageActionEmpty)
                && message.messageText != null && message.messageText.length() > 0;
    }

    public static boolean isDeletedService(int account, MessageObject message) {
        return message != null && message.jgDeleted && isService(account, message);
    }

    public static boolean isQuoteSource(int account, MessageObject message) {
        return isText(account, message) || isService(account, message);
    }

    public static boolean isDeletedQuote(int account, MessageObject message) {
        return message != null && message.jgDeleted && isQuoteSource(account, message);
    }

    private static String originalText(MessageObject source) {
        return source.messageOwner.action != null ? source.messageText.toString() : source.messageOwner.message;
    }

    public static MessageObject composerSnapshot(int account, MessageObject source) {
        TLRPC.Message original = source.messageOwner;
        if (isService(account, source)) {
            // JG: detach real TL action and freeze the already localized display text/reply context for the composer.
            SerializedData data = new SerializedData(); original.serializeToStream(data);
            SerializedData input = new SerializedData(data.toByteArray());
            TLRPC.Message copy;
            try { copy = TLRPC.Message.TLdeserialize(input, input.readInt32(true), true); }
            finally { input.cleanup(); data.cleanup(); }
            copy.dialog_id = source.getDialogId();
            MessageObject result = new MessageObject(account, copy, false, false);
            result.messageText = source.messageText.toString(); result.replyMessageObject = source.replyMessageObject;
            result.jgDeleted = true; result.jgMediaType = source.jgMediaType;
            return result;
        }
        TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = original.id; message.dialog_id = source.getDialogId(); message.date = original.date;
        message.from_id = original.from_id; message.peer_id = original.peer_id; message.out = original.out;
        message.message = original.message;
        if (message.from_id != null) message.flags |= TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        for (TLRPC.MessageEntity entity : original.entities) message.entities.add(copy(entity));
        if (!message.entities.isEmpty()) message.flags |= TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
        MessageObject result = new MessageObject(account, message, false, false); result.jgDeleted = true;
        return result;
    }

    // Same Telegram name owner as the native reply preview; cached contacts already contain local names.
    public static String authorName(int account, long author) {
        MessagesController controller = MessagesController.getInstance(account);
        TLRPC.User user = author > 0 ? controller.getUser(author) : null;
        String name = user != null ? UserObject.getUserName(user) : controller.getFullName(author);
        return name == null || name.isEmpty() ? LocaleController.getString(R.string.JgDeletedReplyUnknownAuthor) : name;
    }

    public static int fallbackLength(int account, MessageObject source, CharSequence answer) {
        return authorName(account, source.getFromChatId()).length() + 1
                + originalText(source).length() + 2 + answer.length();
    }

    public static int countParts(int length, int limit) {
        // Reserve one UTF-16 unit at boundaries for a surrogate pair; confirmation must not undercount.
        return Math.max(1, (length + Math.max(2, limit) - 2) / (Math.max(2, limit) - 1));
    }

    public static final class Body {
        public String text;
        public ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        Body(String text) { this.text = text; }
    }

    private static TLRPC.MessageEntity copy(TLRPC.MessageEntity entity) {
        SerializedData data = new SerializedData();
        entity.serializeToStream(data);
        SerializedData input = new SerializedData(data.toByteArray());
        TLRPC.MessageEntity result = TLRPC.MessageEntity.TLdeserialize(input, input.readInt32(true), true);
        data.cleanup(); input.cleanup();
        if (result instanceof TLRPC.TL_inputMessageEntityMentionName && entity instanceof TLRPC.TL_inputMessageEntityMentionName) {
            ((TLRPC.TL_inputMessageEntityMentionName) result).user_id.user_id = ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id.user_id;
        }
        return result;
    }

    private static TLRPC.MessageEntity sendable(int account, TLRPC.MessageEntity entity) {
        if (entity instanceof TLRPC.TL_messageEntityMentionName) {
            long id = ((TLRPC.TL_messageEntityMentionName) entity).user_id;
            TLRPC.MessageEntity result = mention(account, id);
            if (result != null) { result.offset = entity.offset; result.length = entity.length; }
            return result;
        }
        return copy(entity);
    }

    private static TLRPC.MessageEntity mention(int account, long id) {
        MessagesController controller = MessagesController.getInstance(account);
        TLRPC.User user = controller.getUser(id);
        // Never reference the deleted message to obtain an access hash or invent a hash for an unknown user.
        if (id > 0 && user != null && (user.access_hash != 0 || id == UserConfig.getInstance(account).getClientUserId())) {
            TLRPC.TL_inputMessageEntityMentionName entity = new TLRPC.TL_inputMessageEntityMentionName();
            entity.user_id = controller.getInputUser(user);
            entity.user_id.user_id = id;
            return entity;
        }
        // tg://user?id is a Bot API abstraction, explicitly unsupported by normal clients.
        // Without a usable InputUser we keep the text; never manufacture a clickable but broken link.
        return null;
    }

    public static Body fallback(int account, MessageObject source, SendMessagesHelper.SendMessageParams params) {
        return body(account, source.getFromChatId(), originalText(source),
                source.messageOwner.action == null ? source.messageOwner.entities : null, params.message, params.entities);
    }

    // JG: share native author/entities formatting with media captions; text transport stays unchanged.
    public static Body body(int account, long author, String original, ArrayList<TLRPC.MessageEntity> originalEntities,
                            String answer, ArrayList<TLRPC.MessageEntity> answerEntities) {
        String name = authorName(account, author);
        // JG: media without a caption quotes the author alone, without an empty type-label line.
        String quote = original.isEmpty() ? name : name + "\n" + original;
        Body body = new Body(quote + "\n\n" + answer);
        int quoteEnd = quote.length();
        TLRPC.TL_messageEntityBlockquote block = new TLRPC.TL_messageEntityBlockquote();
        block.offset = 0; block.length = quoteEnd;
        body.entities.add(block);
        if (author != 0) {
            TLRPC.MessageEntity entity = mention(account, author);
            if (entity != null) { entity.offset = 0; entity.length = name.length(); body.entities.add(entity); }
        }
        // JG: author styling is transmitted to official clients together with the existing profile mention.
        TLRPC.TL_messageEntityBold authorBold = new TLRPC.TL_messageEntityBold();
        authorBold.offset = 0; authorBold.length = name.length(); body.entities.add(authorBold);
        appendEntities(account, body.entities, originalEntities, name.length() + 1, original.length(), true);
        appendEntities(account, body.entities, answerEntities, quoteEnd + 2, answer.length(), false);
        return body;
    }

    private static void appendEntities(int account, ArrayList<TLRPC.MessageEntity> target,
            ArrayList<TLRPC.MessageEntity> source, int offset, int length, boolean quoted) {
        if (source == null) return;
        for (TLRPC.MessageEntity entity : source) {
            if (entity == null || entity.offset < 0 || entity.length <= 0
                    || entity.offset > length - entity.length) continue;
            // Blockquotes cannot nest. A pre/code entity cannot overlap the outer blockquote either.
            if (quoted && (entity instanceof TLRPC.TL_messageEntityBlockquote
                    || entity instanceof TLRPC.TL_messageEntityPre || entity instanceof TLRPC.TL_messageEntityCode
                    || entity instanceof TLRPC.TL_messageEntityFormattedDate)) continue;
            // JG: a body quote is a new outgoing message, not an entitlement to send another user's premium emoji.
            if (quoted && entity instanceof TLRPC.TL_messageEntityCustomEmoji && !UserConfig.getInstance(account).isPremium()) continue;
            TLRPC.MessageEntity result = sendable(account, entity);
            if (result != null) { result.offset += offset; target.add(result); }
        }
    }

    // Lossless splitting: no end+1, trimming, or UTF-16 surrogate damage. Each entity belongs to its chunk.
    public static ArrayList<Body> split(Body body, int limit) {
        ArrayList<Body> parts = new ArrayList<>();
        for (int start = 0; start < body.text.length();) {
            int end = Math.min(body.text.length(), start + Math.max(2, limit));
            if (end < body.text.length() && Character.isHighSurrogate(body.text.charAt(end - 1))
                    && Character.isLowSurrogate(body.text.charAt(end))) end--;
            Body part = new Body(body.text.substring(start, end));
            for (TLRPC.MessageEntity entity : body.entities) {
                int lo = Math.max(start, entity.offset), hi = Math.min(end, entity.offset + entity.length);
                if (lo < hi) {
                    TLRPC.MessageEntity result = copy(entity);
                    result.offset = lo - start; result.length = hi - lo; part.entities.add(result);
                }
            }
            parts.add(part); start = end;
        }
        return parts;
    }

    private static final String SOURCE = "jg_deleted_reply_source_v1";

    // Native pending message/params are persisted immediately. Killing the app during lookup does not lose the answer.
    public static boolean send(int account, MessageObject source, SendMessagesHelper.SendMessageParams params) {
        if (!isDeletedQuote(account, source)) return false;
        Body body = fallback(account, source, params);
        int limit = MessagesController.getInstance(account).getMaxMessageLength();
        // JG: generated service text has no corresponding server quote_text; send the compatible body directly.
        if (isDeletedText(account, source) && body.text.length() <= limit && params.scheduleDate == 0 && params.webPage == null && params.mediaWebPage == null
                && source.messageOwner.message.getBytes(StandardCharsets.UTF_8).length <= MessagesController.getInstance(account).config.quoteLengthMax.get()) {
            params.params = params.params == null ? new HashMap<>() : new HashMap<>(params.params);
            params.params.put(FALLBACK, encode(body));
            SerializedData data = new SerializedData();
            data.writeInt32(source.getId()); data.writeInt64(source.getDialogId());
            data.writeInt64(source.getFromChatId()); data.writeString(source.messageOwner.message);
            data.writeString(params.message); data.writeInt32(params.entities == null ? 0 : params.entities.size());
            if (params.entities != null) for (TLRPC.MessageEntity entity : params.entities) entity.serializeToStream(data);
            ArrayList<TLRPC.MessageEntity> quoteEntities = ChatActivity.ReplyQuote.from(source, 0, source.messageOwner.message.length()).getEntities();
            data.writeInt32(quoteEntities == null ? 0 : quoteEntities.size());
            if (quoteEntities != null) for (TLRPC.MessageEntity entity : quoteEntities) entity.serializeToStream(data);
            params.params.put(SOURCE, Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)); data.cleanup();
            params.params.put(AUTHOR, Long.toString(source.getFromChatId()));
            params.params.put(SESSION, Long.toString(UserConfig.getInstance(account).getClientUserId()));
        }
        if (isDeletedService(account, source)) JgLog.force("JG deleted service reply a" + account + " mid=" + source.getId()
                + " variant=3 transport=QUOTE_BODY");
        dispatch(account, params, body, limit);
        return true;
    }

    // Native sender invokes this after optimistic message + local storage creation, immediately before the RPC.
    // At most 16 lookups/account, each times out after 15s. No render scans, observers or UI SQLite/file I/O.
    public static boolean prepareRequest(int account, TLObject request, MessageObject object, Runnable resume) {
        if (!(request instanceof TLRPC.TL_messages_sendMessage) || object.messageOwner.params == null) return false;
        HashMap<String, String> params = object.messageOwner.params;
        String encoded = params.get(SOURCE);
        if (encoded == null) return false;
        if (!sameSession(account, params)) { params.remove(SOURCE); return true; }
        if (encoded.length() > 128 * 1024) { params.remove(SOURCE); return false; }
        if (looking.contains(request)) return true;
        if (pending[account] >= MAX_PENDING || !JgSettingsStore.deletedMessagesEnabled(account)) {
            params.remove(SOURCE); return false; // already safe body fallback
        }
        final int mid; final long did, author; final String original, answer;
        final ArrayList<TLRPC.MessageEntity> answerEntities = new ArrayList<>(), originalEntities = new ArrayList<>();
        SerializedData data;
        try { data = new SerializedData(Base64.decode(encoded, Base64.NO_WRAP)); }
        catch (RuntimeException e) { params.remove(SOURCE); return false; }
        try {
            mid = data.readInt32(true); did = data.readInt64(true); author = data.readInt64(true);
            original = data.readString(true); answer = data.readString(true);
            int count = data.readInt32(true);
            if (count < 0 || count > 1024) { params.remove(SOURCE); return false; }
            for (int i = 0; i < count; i++) answerEntities.add(TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(true), true));
            count = data.readInt32(true);
            if (count < 0 || count > 1024) { params.remove(SOURCE); return false; }
            for (int i = 0; i < count; i++) originalEntities.add(TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(true), true));
        } catch (RuntimeException e) { params.remove(SOURCE); return false; }
        finally { data.cleanup(); }
        pending[account]++; looking.add(request);
        long session = UserConfig.getInstance(account).getClientUserId();
        boolean[] done = {false}; int[] id = {0};
        Runnable timeout = () -> {
            if (done[0]) return;
            done[0] = true; pending[account]--; looking.remove(request); params.remove(SOURCE);
            ConnectionsManager.getInstance(account).cancelRequest(id[0], true);
            if (session == UserConfig.getInstance(account).getClientUserId()) resume.run();
            JgLog.force("JG deleted reply a" + account + " mid=" + mid + " variant=3 probe=TIMEOUT");
        };
        Runnable startLookup = () -> {
            if (done[0]) return;
            if (session != UserConfig.getInstance(account).getClientUserId() || !JgSettingsStore.deletedMessagesEnabled(account)) {
                done[0] = true; pending[account]--; looking.remove(request); params.remove(SOURCE); AndroidUtilities.cancelRunOnUIThread(timeout);
                if (session == UserConfig.getInstance(account).getClientUserId()) resume.run();
                return;
            }
            // JG: bot replies use the durable formatted body, including the locally hydrated
            // author. Do not probe a deleted server ID or depend on user history RPCs.
            if (JgGhostMode.isBotSession(account)) {
                done[0] = true; pending[account]--; looking.remove(request); params.remove(SOURCE);
                AndroidUtilities.cancelRunOnUIThread(timeout);
                resume.run();
                JgLog.force("JG deleted reply a" + account + " variant=3 transport=BOT_LOCAL_BODY");
                return;
            }
            TLObject lookup = lookup(account, did, mid);
            id[0] = ConnectionsManager.getInstance(account).sendRequest(lookup, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (done[0]) return;
                done[0] = true; pending[account]--; looking.remove(request); params.remove(SOURCE); AndroidUtilities.cancelRunOnUIThread(timeout);
                if (session != UserConfig.getInstance(account).getClientUserId()) return;
                if (response instanceof TLRPC.messages_Messages) {
                    TLRPC.messages_Messages peers = (TLRPC.messages_Messages) response;
                    for (TLRPC.User user : peers.users) if (MessagesController.getInstance(account).getUser(user.id) == null) MessagesController.getInstance(account).putUser(user, true);
                    MessagesController.getInstance(account).putChats(peers.chats, true);
                }
                TLRPC.Message found = findMessage(response, did, mid);
                // A missing getMessages result alone is not proof that sendMessage rejects a saved quote.
                // Try the TRUE saved ID once, unless this server already rejected that ID in this session.
                boolean nativeReply = error == null && response instanceof TLRPC.messages_Messages
                        && (found != null ? original.equals(found.message) && MessageObject.getFromChatId(found) == author : isEmptyResult(response))
                        && did == object.getDialogId() && !wasRejected(account, did, mid) && JgSettingsStore.deletedMessagesEnabled(account);
                if (found == null) params.put(MISSING, "1"); else params.remove(MISSING);
                if (nativeReply) {
                    TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) request;
                    int top = req.reply_to instanceof TLRPC.TL_inputReplyToMessage ? ((TLRPC.TL_inputReplyToMessage) req.reply_to).reply_to_msg_id : 0;
                    TLRPC.TL_inputReplyToMessage reply = new TLRPC.TL_inputReplyToMessage();
                    reply.reply_to_msg_id = mid; reply.flags = 4 | 16; reply.quote_text = original; reply.quote_offset = 0;
                    ArrayList<TLRPC.MessageEntity> quoteEntities = originalEntities;
                    if (quoteEntities != null && !quoteEntities.isEmpty()) { reply.quote_entities = quoteEntities; reply.flags |= 8; }
                    if (top > 0 && top != mid) { reply.flags |= 1; reply.top_msg_id = top; }
                    if (did != object.getDialogId()) { reply.flags |= 2; reply.reply_to_peer_id = MessagesController.getInstance(account).getInputPeer(did); }
                    req.reply_to = reply; req.flags |= 1; req.message = answer; req.entities = answerEntities;
                    req.flags = answerEntities.isEmpty() ? req.flags & ~8 : req.flags | 8;
                    TLRPC.Message message = object.messageOwner;
                    boolean forumTopic = message.reply_to != null && message.reply_to.forum_topic;
                    message.message = answer; message.entities = answerEntities;
                    message.flags = answerEntities.isEmpty() ? message.flags & ~TLRPC.MESSAGE_FLAG_HAS_ENTITIES : message.flags | TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
                    message.reply_to = new TLRPC.TL_messageReplyHeader(); message.flags |= TLRPC.MESSAGE_FLAG_REPLY;
                    message.reply_to.flags = 16 | 64 | 1024 | 512; message.reply_to.reply_to_msg_id = mid;
                    if (did != object.getDialogId()) { message.reply_to.flags |= 1; message.reply_to.reply_to_peer_id = MessagesController.getInstance(account).getPeer(did); }
                    message.reply_to.quote = true; message.reply_to.quote_text = original;
                    if (quoteEntities != null && !quoteEntities.isEmpty()) { message.reply_to.quote_entities = quoteEntities; message.reply_to.flags |= 128; }
                    if (top > 0 && top != mid) {
                        message.reply_to.flags |= 2; message.reply_to.reply_to_top_id = top;
                        if (forumTopic) { message.reply_to.flags |= 8; message.reply_to.forum_topic = true; }
                    }
                    if (found != null) object.replyMessageObject = new MessageObject(account, found, false, false);
                    publish(account, object);
                }
                // Failed lookup / already rejected ID: send the durable standard body without that reply ID.
                resume.run();
                JgLog.force("JG deleted reply a" + account + " mid=" + mid + " variant=" + (nativeReply ? "1_REQUESTED" : "3")
                        + " probe=" + (error != null ? "ERROR" : found == null ? "MISSING" : "PRESENT"));
            }));
        };
        AndroidUtilities.runOnUIThread(timeout, 15_000);
        if (author > 0 && MessagesController.getInstance(account).getUser(author) == null) {
            // A missing memory peer is not necessarily lost: consult Telegram's existing account database off main.
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                TLRPC.User user = MessagesStorage.getInstance(account).getUser(author);
                AndroidUtilities.runOnUIThread(() -> {
                    if (done[0] || session != UserConfig.getInstance(account).getClientUserId()) return;
                    if (user != null) {
                        MessagesController.getInstance(account).putUser(user, true);
                        hydrateAuthor(account, author, (TLRPC.TL_messages_sendMessage) request, object);
                    }
                    startLookup.run();
                });
            });
        } else startLookup.run();
        return true;
    }

    private static void hydrateAuthor(int account, long author, TLRPC.TL_messages_sendMessage request, MessageObject object) {
        Body body;
        try { body = decode(object.messageOwner.params.get(FALLBACK)); }
        catch (RuntimeException e) { return; }
        if (body == null) return;
        int oldName = body.text.indexOf('\n');
        String name = authorName(account, author);
        int delta = name.length() - oldName;
        if (body.text.length() + delta <= MessagesController.getInstance(account).getMaxMessageLength()) {
            body.text = name + body.text.substring(oldName);
            body.entities.get(0).length += delta;
            for (int i = 1; i < body.entities.size(); i++) {
                TLRPC.MessageEntity entity = body.entities.get(i);
                // JG: the author bold span follows the displayed name, rather than shifting into the quote.
                if (entity instanceof TLRPC.TL_messageEntityBold && entity.offset == 0 && entity.length == oldName) entity.length = name.length();
                else entity.offset += delta;
            }
        } else name = body.text.substring(0, oldName); // do not create unconfirmed extra paid/slowmode messages
        TLRPC.MessageEntity mention = mention(account, author);
        if (mention != null) { mention.offset = 0; mention.length = name.length(); body.entities.add(mention); }
        object.messageOwner.params.put(FALLBACK, encode(body));
        request.message = body.text; request.entities = body.entities;
        object.messageOwner.message = body.text; object.messageOwner.entities = body.entities;
        publish(account, object);
    }

    private static boolean sameSession(int account, HashMap<String, String> params) {
        String user = params.get(SESSION);
        return user == null || user.equals(Long.toString(UserConfig.getInstance(account).getClientUserId()));
    }

    private static LinkedHashMap<String, Boolean> rejections(int account) {
        long session = UserConfig.getInstance(account).getClientUserId();
        if (rejected[account] == null || rejectedSession[account] != session) {
            rejected[account] = new LinkedHashMap<>(); rejectedSession[account] = session;
        }
        return rejected[account];
    }

    private static boolean wasRejected(int account, long did, int mid) { return rejections(account).containsKey(did + "_" + mid); }

    private static void reject(int account, long did, int mid) {
        LinkedHashMap<String, Boolean> cache = rejections(account);
        cache.put(did + "_" + mid, true);
        while (cache.size() > 128) cache.remove(cache.keySet().iterator().next());
    }

    private static TLObject lookup(int account, long did, int mid) {
        TLRPC.Chat chat = did < 0 ? MessagesController.getInstance(account).getChat(-did) : null;
        if (ChatObject.isChannel(chat)) {
            TLRPC.TL_channels_getMessages req = new TLRPC.TL_channels_getMessages();
            req.channel = MessagesController.getInstance(account).getInputChannel(-did); req.id.add(mid); return req;
        }
        TLRPC.TL_messages_getMessages req = new TLRPC.TL_messages_getMessages(); req.id.add(mid); return req;
    }

    private static boolean isEmptyResult(TLObject response) {
        if (!(response instanceof TLRPC.messages_Messages)) return false;
        for (TLRPC.Message message : ((TLRPC.messages_Messages) response).messages) {
            if (!(message instanceof TLRPC.TL_messageEmpty)) return false;
        }
        return true;
    }

    private static TLRPC.Message findMessage(TLObject response, long did, int mid) {
        if (!(response instanceof TLRPC.messages_Messages)) return null;
        for (TLRPC.Message message : ((TLRPC.messages_Messages) response).messages) {
            if (!(message instanceof TLRPC.TL_messageEmpty) && message.id == mid
                    && MessageObject.getDialogId(message) == did) return message;
        }
        return null;
    }

    static void publish(int account, MessageObject object) {
        object.applyNewText();
        ArrayList<TLRPC.Message> messages = new ArrayList<>(); messages.add(object.messageOwner);
        MessagesStorage.getInstance(account).putMessages(messages, false, true, false, 0, object.scheduled ? 1 : 0, 0);
        ArrayList<MessageObject> objects = new ArrayList<>(); objects.add(object);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.replaceMessagesObjects, object.getDialogId(), objects);
    }

    private static final int[] verifying = new int[UserConfig.MAX_ACCOUNT_COUNT];

    // A short send acknowledgement contains NO reply header. Never treat the optimistic header as server evidence.
    public static void verifySent(int account, TLObject request, MessageObject object, TLObject response, TLRPC.Message sent) {
        if (!(request instanceof TLRPC.TL_messages_sendMessage) || object.messageOwner.params == null
                || !object.messageOwner.params.containsKey(FALLBACK) || !sameSession(account, object.messageOwner.params)) return;
        Body fallback;
        try { fallback = decode(object.messageOwner.params.get(FALLBACK)); }
        catch (RuntimeException e) { return; }
        if (fallback == null || sent == null || sent.id <= 0) return;
        TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) request;
        if (!(response instanceof TLRPC.TL_updateShortSentMessage)) {
            inspectSent(account, req, sent, fallback, object); return;
        }
        // JG: a bot's short ACK confirms sending, not a canonical reply header.
        // Its retained quote is already in the body; avoid a history read-back RPC.
        if (JgGhostMode.isBotSession(account)) {
            JgLog.force("JG deleted reply a" + account + " server=ACK_ONLY transport=BOT_LOCAL_BODY");
            return;
        }
        if (verifying[account] >= MAX_PENDING) {
            JgLog.force("JG deleted reply a" + account + " server=UNVERIFIED reason=BUSY"); return;
        }
        verifying[account]++;
        long did = object.getDialogId(), session = UserConfig.getInstance(account).getClientUserId();
        boolean[] done = {false}; int[] id = {0};
        Runnable timeout = () -> {
            if (done[0]) return;
            done[0] = true; verifying[account]--; ConnectionsManager.getInstance(account).cancelRequest(id[0], true);
            JgLog.force("JG deleted reply a" + account + " server=UNVERIFIED reason=TIMEOUT");
        };
        id[0] = ConnectionsManager.getInstance(account).sendRequest(lookup(account, did, sent.id), (canonical, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (done[0]) return;
            done[0] = true; verifying[account]--; AndroidUtilities.cancelRunOnUIThread(timeout);
            if (session != UserConfig.getInstance(account).getClientUserId()) return;
            TLRPC.Message message = error == null ? findMessage(canonical, did, sent.id) : null;
            if (message == null) { JgLog.force("JG deleted reply a" + account + " server=UNVERIFIED reason=LOOKUP"); return; }
            inspectSent(account, req, message, fallback, object);
        }));
        AndroidUtilities.runOnUIThread(timeout, 15_000);
    }

    private static void inspectSent(int account, TLRPC.TL_messages_sendMessage request, TLRPC.Message message, Body fallback, MessageObject object) {
        HashMap<String, String> params = object.messageOwner.params;
        int quoteEnd = fallback.entities.get(0).length;
        String answer = fallback.text.substring(quoteEnd + 2);
        if (!fallback.text.equals(message.message) && !answer.equals(message.message)) return; // another client/user edit wins
        object.messageOwner.message = message.message; object.messageOwner.entities = message.entities;
        object.messageOwner.reply_to = message.reply_to;
        object.messageOwner.flags = message.reply_to == null ? object.messageOwner.flags & ~TLRPC.MESSAGE_FLAG_REPLY : object.messageOwner.flags | TLRPC.MESSAGE_FLAG_REPLY;
        object.messageOwner.flags = message.entities.isEmpty() ? object.messageOwner.flags & ~TLRPC.MESSAGE_FLAG_HAS_ENTITIES : object.messageOwner.flags | TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
        if (message.reply_to == null) object.replyMessageObject = null;
        publish(account, object);
        if (fallback.text.equals(message.message)) {
            boolean block = false, authorMention = false;
            for (TLRPC.MessageEntity entity : message.entities) {
                block |= entity instanceof TLRPC.TL_messageEntityBlockquote;
                authorMention |= entity instanceof TLRPC.TL_messageEntityMentionName && entity.offset == 0;
            }
            JgLog.force("JG deleted reply a" + account + " variant=3 server=BODY_CONFIRMED quote_entity=" + block + " author_mention=" + authorMention); return;
        }
        String original = null;
        if (request.reply_to instanceof TLRPC.TL_inputReplyToMessage) original = ((TLRPC.TL_inputReplyToMessage) request.reply_to).quote_text;
        boolean authorRetained = !params.containsKey(MISSING);
        if (!authorRetained && message.reply_to != null && message.reply_to.reply_from != null) {
            try { authorRetained = MessageObject.getPeerId(message.reply_to.reply_from.from_id) == Long.parseLong(params.get(AUTHOR)); }
            catch (RuntimeException ignored) { }
        }
        if (original != null && authorRetained && message.reply_to != null && original.equals(message.reply_to.quote_text)) {
            int wanted = ((TLRPC.TL_inputReplyToMessage) request.reply_to).reply_to_msg_id;
            if (message.reply_to.reply_to_msg_id == wanted || message.reply_to.reply_from != null) {
                JgLog.force("JG deleted reply a" + account + " variant=" + (message.reply_to.reply_to_msg_id > 0 ? "1" : "2") + " server=HEADER_CONFIRMED");
                return;
            }
        }
        // Explicit successful send with a stripped quote: edit THIS message, never resend/add a duplicate.
        TLRPC.TL_messages_editMessage edit = new TLRPC.TL_messages_editMessage();
        edit.peer = request.peer; edit.id = message.id; edit.message = fallback.text;
        edit.entities = fallback.entities; edit.flags = 2048 | 8; edit.no_webpage = true;
        long session = UserConfig.getInstance(account).getClientUserId();
        ConnectionsManager.getInstance(account).sendRequest(edit, (updates, error) -> {
            if (session != UserConfig.getInstance(account).getClientUserId()) return;
            if (error == null && updates instanceof TLRPC.Updates) {
                MessagesController.getInstance(account).processUpdates((TLRPC.Updates) updates, false);
                JgLog.force("JG deleted reply a" + account + " variant=3 server=EDIT_CONFIRMED");
            } else {
                JgLog.force("JG deleted reply a" + account + " server=UNVERIFIED reason=EDIT");
                AndroidUtilities.runOnUIThread(() -> {
                    if (session == UserConfig.getInstance(account).getClientUserId() && UserConfig.selectedAccount == account) {
                        BulletinFactory.global().createErrorBulletin(LocaleController.getString(R.string.JgDeletedReplyQuoteUnverified)).show();
                    }
                });
            }
        });
    }

    private static void dispatch(int account, SendMessagesHelper.SendMessageParams template, Body body, int limit) {
        int index = 0;
        for (Body part : split(body, limit)) {
            SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(part.text, template.peer, null,
                    template.replyToTopMsg, index == 0 ? template.webPage : null, index == 0 && template.webPage != null && template.searchLinks, part.entities, template.replyMarkup, template.params,
                    template.notify, template.scheduleDate, template.scheduleRepeatPeriod,
                    index == 0 ? template.sendAnimationData : null, template.updateStickersOrder);
            p.mediaWebPage = index == 0 ? template.mediaWebPage : null;
            p.sendMessageChatArguments = template.sendMessageChatArguments;
            p.payStars = template.payStars; p.monoForumPeer = template.monoForumPeer;
            p.suggestionParams = template.suggestionParams; p.effect_id = index++ == 0 ? template.effect_id : 0;
            p.invert_media = template.invert_media;
            SendMessagesHelper.getInstance(account).sendMessage(p);
        }
    }

    private static String encode(Body body) {
        SerializedData data = new SerializedData();
        data.writeString(body.text); data.writeInt32(body.entities.size());
        for (TLRPC.MessageEntity entity : body.entities) entity.serializeToStream(data);
        String result = Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP); data.cleanup(); return result;
    }

    // Native local send params already persist across restart. This is not another deleted-message database.
    private static Body decode(String value) {
        if (value == null || value.length() > 128 * 1024) return null;
        SerializedData data = new SerializedData(Base64.decode(value, Base64.NO_WRAP));
        try {
            Body body = new Body(data.readString(true)); int count = data.readInt32(true);
            if (count <= 0 || count > 1024) return null;
            for (int i = 0; i < count; i++) {
                TLRPC.MessageEntity entity = TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(true), true);
                if (entity == null || entity.offset < 0 || entity.length <= 0 || entity.offset > body.text.length() - entity.length) return null;
                body.entities.add(entity);
            }
            TLRPC.MessageEntity quote = body.entities.get(0);
            if (!(quote instanceof TLRPC.TL_messageEntityBlockquote) || quote.offset != 0
                    || quote.length > body.text.length() - 2 || !body.text.startsWith("\n\n", quote.length)) return null;
            return body;
        } finally { data.cleanup(); }
    }

    // JG: only our pending native text replies; same local/random ID, once, after an explicit server rejection.
    public static boolean isReplyError(TLRPC.TL_error error) {
        // JG: device logs (12): deleted originals also reject with QUOTED_MESSAGE_INVALID.
        return error != null && ("REPLY_MESSAGE_ID_INVALID".equals(error.text) || "REPLY_TO_INVALID".equals(error.text)
                || "QUOTE_TEXT_INVALID".equals(error.text) || "QUOTED_MESSAGE_INVALID".equals(error.text)
                || "MSG_ID_INVALID".equals(error.text));
    }

    public static boolean retryRejected(int account, TLObject request, MessageObject object, TLRPC.TL_error error) {
        if (!(request instanceof TLRPC.TL_messages_sendMessage) || !isReplyError(error) || object.messageOwner.params == null
                || !sameSession(account, object.messageOwner.params)) return false;
        TLRPC.TL_messages_sendMessage input = (TLRPC.TL_messages_sendMessage) request;
        if (!(input.reply_to instanceof TLRPC.TL_inputReplyToMessage)) return false;
        TLRPC.TL_inputReplyToMessage originalReply = (TLRPC.TL_inputReplyToMessage) input.reply_to;
        if ((originalReply.flags & 4) == 0) return false;
        long sourceDialog = originalReply.reply_to_peer_id == null ? object.getDialogId() : DialogObject.getPeerDialogId(originalReply.reply_to_peer_id);
        reject(account, sourceDialog, originalReply.reply_to_msg_id);
        String encoded = object.messageOwner.params.get(FALLBACK);
        if (encoded == null) return false;
        try {
            Body body = decode(encoded); if (body == null) return false;
            TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) request;
            req.message = body.text; req.entities = body.entities; req.flags |= 8;
            int top = req.reply_to instanceof TLRPC.TL_inputReplyToMessage ? ((TLRPC.TL_inputReplyToMessage) req.reply_to).top_msg_id : 0;
            int original = req.reply_to instanceof TLRPC.TL_inputReplyToMessage ? ((TLRPC.TL_inputReplyToMessage) req.reply_to).reply_to_msg_id : 0;
            req.reply_to = top > 0 && top != original ? SendMessagesHelper.getInstance(account).createReplyInput(req.peer, top, top, null) : null;
            req.flags = req.reply_to == null ? req.flags & ~1 : req.flags | 1;
            TLRPC.Message message = object.messageOwner;
            boolean forumTopic = message.reply_to != null && message.reply_to.forum_topic;
            message.message = body.text; message.entities = body.entities; message.flags |= TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
            if (req.reply_to == null) { message.reply_to = null; message.flags &= ~TLRPC.MESSAGE_FLAG_REPLY; }
            else {
                message.reply_to = new TLRPC.TL_messageReplyHeader(); message.reply_to.reply_to_msg_id = top;
                message.reply_to.reply_to_top_id = top; message.reply_to.forum_topic = forumTopic; message.reply_to.flags = 16 | 2 | (forumTopic ? 8 : 0);
            }
            object.replyMessageObject = null; publish(account, object);
            JgLog.force("JG deleted reply a" + account + " variant=3 rejected=" + error.text);
            return true;
        } catch (RuntimeException e) { JgLog.w("JG deleted reply invalid fallback: " + e.getClass().getSimpleName()); return false; }
    }
}
