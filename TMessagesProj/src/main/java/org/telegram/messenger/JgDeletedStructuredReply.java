package org.telegram.messenger;

import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.ui.iv.RichMessageButtonUsers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

// JG: retained non-file payloads use stock native cards and the existing durable NEW-ID reply link.
public final class JgDeletedStructuredReply {
    private static final int[] preparing = new int[UserConfig.MAX_ACCOUNT_COUNT]; // UI only

    public static boolean isStructured(int account, MessageObject source) {
        if (source == null || source.currentAccount != account || source.messageOwner == null || source.getId() <= 0
                || source.contentNeverLoaded || !JgSettingsStore.deletedMessagesEnabled(account)
                || DialogObject.isEncryptedDialog(source.getDialogId()) || source.isEphemeral()) return false;
        TLRPC.Message m = source.messageOwner;
        if (m.action != null) return m.action instanceof TLRPC.TL_messageActionTodoAppendTasks
                || m.action instanceof TLRPC.TL_messageActionTodoCompletions;
        if (m.rich_message != null) return true;
        return m.media != null && m.media.ttl_seconds == 0 && (m.media instanceof TLRPC.TL_messageMediaGeo
                || m.media instanceof TLRPC.TL_messageMediaGeoLive || m.media instanceof TLRPC.TL_messageMediaVenue
                || m.media instanceof TLRPC.TL_messageMediaContact || m.media instanceof TLRPC.TL_messageMediaToDo);
    }

    public static boolean isDeleted(int account, MessageObject source) {
        return source != null && source.jgDeleted && isStructured(account, source);
    }

    public static MessageObject composerSnapshot(int account, MessageObject source) {
        MessageObject result = JgDeletedMediaReply.composerSnapshot(account, source);
        result.messageText = source.messageText; result.replyMessageObject = source.replyMessageObject;
        return result;
    }

    public static final class Plan {
        private final int account, id;
        private final long did, author, session, generation;
        private final StringBuilder original = new StringBuilder();
        private final ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        private TLRPC.MessageMedia location;
        private TLRPC.User contact;
        private TLRPC.TL_messageMediaToDo todo;
        private TL_iv.RichMessage article;
        private boolean sent;
        private Plan(int account, MessageObject source, long generation) {
            this.account = account; id = source.getId(); did = source.getDialogId(); author = source.getFromChatId();
            session = UserConfig.getInstance(account).getClientUserId(); this.generation = generation;
        }
        private boolean current() {
            return JgSettingsStore.deletedMessagesEnabled(account) && session == UserConfig.getInstance(account).getClientUserId()
                    && generation == JgDeletedMessagesStore.getInstance(account).getMediaGeneration();
        }
        public boolean matches(int account, MessageObject source) {
            return !sent && this.account == account && source != null && source.getId() == id && source.getDialogId() == did && current();
        }
        private boolean card() { return location != null || contact != null || todo != null || article != null; }
        private JgDeletedReply.Body body(String answer, ArrayList<TLRPC.MessageEntity> answerEntities) {
            return JgDeletedReply.body(account, author, original.toString(), entities, answer, answerEntities);
        }
        public int messageCount(CharSequence answer) {
            return (card() ? 1 : 0) + JgDeletedReply.countParts(body(answer.toString(), null).text.length(), MessagesController.getInstance(account).getMaxMessageLength());
        }
        public boolean needsSeparate() { return card(); }
        public boolean send(SendMessagesHelper.SendMessageParams template) {
            if (sent || !current() || card() && (template.scheduleDate != 0 || template.scheduleRepeatPeriod != 0)) return false;
            JgDeletedReply.Body body = body(template.message, template.entities);
            MessageObject[] anchor = {null};
            if (card()) {
                HashMap<String, String> meta = new HashMap<>();
                meta.put("jg_media_reply_anchor_v1", Long.toString(session)); meta.put("jg_structured_reply_v1", "1");
                SendMessagesHelper.SendMessageParams p;
                if (location != null) p = SendMessagesHelper.SendMessageParams.of(location, template.peer, null, template.replyToTopMsg,
                        null, meta, template.notify, 0, 0);
                else if (contact != null) p = SendMessagesHelper.SendMessageParams.of(contact, template.peer, null, template.replyToTopMsg,
                        null, meta, template.notify, 0, 0);
                else if (article != null) {
                    p = SendMessagesHelper.SendMessageParams.ofRichMessage(article, template.peer, null,
                            template.replyToTopMsg, null, meta, template.notify, 0, 0);
                    p.richMessageInputUsers = RichMessageButtonUsers.collect(account, article.blocks);
                }
                else {
                    p = SendMessagesHelper.SendMessageParams.of("", template.peer, null, template.replyToTopMsg, null, false,
                            null, null, meta, template.notify, 0, 0, null, false);
                    p.todo = todo;
                }
                context(template, p, true); p.jgMediaReplyPrepared = object -> anchor[0] = object;
                SendMessagesHelper.getInstance(account).sendMessage(p);
                if (anchor[0] == null) return false; // native destination unavailable; never send a dead source-ID reply
            }
            sent = true;
            int index = 0;
            for (JgDeletedReply.Body part : JgDeletedReply.split(body, MessagesController.getInstance(account).getMaxMessageLength())) {
                HashMap<String, String> meta = null;
                if (anchor[0] != null) {
                    meta = new HashMap<>(); meta.put(JgMediaReplyLink.PARENT, Long.toString(anchor[0].messageOwner.random_id));
                    meta.put(JgMediaReplyLink.SESSION, Long.toString(session));
                }
                SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(part.text, template.peer, null,
                        template.replyToTopMsg, index == 0 ? template.webPage : null, template.searchLinks, part.entities, null, meta,
                        template.notify, template.scheduleDate, template.scheduleRepeatPeriod, null, false);
                p.mediaWebPage = index == 0 ? template.mediaWebPage : null;
                context(template, p, !card() && index == 0); index++;
                SendMessagesHelper.getInstance(account).sendMessage(p);
            }
            JgLog.force("JG structured reply a" + account + " mid=" + id + " card=" + card() + " sourceIdSent=false");
            return true;
        }
        private void line(String text) {
            if (text == null || text.isEmpty()) return;
            if (original.length() > 0) original.append('\n'); original.append(text);
        }
        private void text(TLRPC.TL_textWithEntities text, String prefix) {
            if (text == null || text.text == null) return;
            if (original.length() > 0) original.append('\n'); original.append(prefix);
            int offset = original.length(); original.append(text.text);
            for (TLRPC.MessageEntity entity : text.entities) {
                SerializedData data = new SerializedData(); entity.serializeToStream(data);
                SerializedData input = new SerializedData(data.toByteArray());
                TLRPC.MessageEntity copy;
                try { copy = TLRPC.MessageEntity.TLdeserialize(input, input.readInt32(true), true); }
                finally { data.cleanup(); input.cleanup(); }
                if (copy.offset >= 0 && copy.length > 0 && copy.offset <= text.text.length() - copy.length) {
                    copy.offset += offset; entities.add(copy);
                }
            }
        }
    }

    private static void context(SendMessagesHelper.SendMessageParams from, SendMessagesHelper.SendMessageParams to, boolean first) {
        to.payStars = from.payStars; to.sendMessageChatArguments = from.sendMessageChatArguments;
        to.monoForumPeer = from.monoForumPeer; to.suggestionParams = from.suggestionParams;
        to.effect_id = first ? from.effect_id : 0; to.invert_media = from.invert_media;
    }
    public interface Callback { void run(Plan plan, int error); }

    // JG: exact current-account archive row; serialization, text formatting and parent lookup stay on its store queue.
    public static void prepare(int account, MessageObject source, Callback callback) {
        if (!isDeleted(account, source) || preparing[account] >= 2) { callback.run(null, R.string.JgDeletedReplyStructuredUnavailable); return; }
        preparing[account]++;
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        Plan plan = new Plan(account, source, store.getMediaGeneration());
        final String actionText = source.messageText == null ? "" : source.messageText.toString();
        final MessageObject loadedParent = source.replyMessageObject;
        final boolean premium = UserConfig.getInstance(account).isPremium();
        final boolean articleAllowed = MessagesController.getInstance(account).richEditorAllowed();
        store.getQueue().postRunnable(() -> {
            Plan result = null;
            try {
                JgDeletedMessagesStore.DeletedMessage row = store.getMediaMessage(plan.did, plan.id);
                TLRPC.Message m = row == null || row.contentNeverLoaded ? null : JgGhostMedia.deserialize(account, row.raw);
                if (m == null || !plan.current()) throw new IllegalStateException("No complete retained snapshot");
                describe(plan, m, actionText, premium, articleAllowed);
                if (m.action instanceof TLRPC.TL_messageActionTodoCompletions) {
                    TLRPC.Message parent = null;
                    if (m.reply_to != null) {
                        long parentDid = m.reply_to.reply_to_peer_id == null ? plan.did : MessageObject.getPeerId(m.reply_to.reply_to_peer_id);
                        int parentId = m.reply_to.reply_to_msg_id;
                        if (loadedParent != null && loadedParent.getId() == parentId && loadedParent.getDialogId() == parentDid)
                            parent = loadedParent.messageOwner;
                        else {
                            JgDeletedMessagesStore.DeletedMessage saved = store.getMediaMessage(parentDid, parentId);
                            if (saved != null) parent = JgGhostMedia.deserialize(account, saved.raw);
                        }
                    }
                    TLRPC.TL_messageActionTodoCompletions action = (TLRPC.TL_messageActionTodoCompletions) m.action;
                    if (parent != null && parent.media instanceof TLRPC.TL_messageMediaToDo) {
                        for (TLRPC.TodoItem item : ((TLRPC.TL_messageMediaToDo) parent.media).todo.list) {
                            if (action.completed.contains(item.id)) plan.text(item.title, "☑ ");
                            else if (action.incompleted.contains(item.id)) plan.text(item.title, "☐ ");
                        }
                    }
                }
                if (plan.original.length() == 0 || !plan.current()) throw new IllegalStateException("Empty or stale snapshot");
                result = plan;
            } catch (Exception e) { JgLog.force("JG structured reply prepare a" + account + " mid=" + plan.id + " reason=" + e.getClass().getSimpleName()); }
            Plan ready = result;
            AndroidUtilities.runOnUIThread(() -> { preparing[account]--; callback.run(ready, R.string.JgDeletedReplyStructuredUnavailable); });
        });
    }

    private static void describe(Plan p, TLRPC.Message m, String actionText, boolean premium, boolean articleAllowed) {
        if (m.action != null) {
            p.line(actionText);
            if (m.action instanceof TLRPC.TL_messageActionTodoAppendTasks) {
                for (TLRPC.TodoItem item : ((TLRPC.TL_messageActionTodoAppendTasks) m.action).list) p.text(item.title, "• ");
            }
            return;
        }
        if (m.rich_message != null) {
            // JG: full native formatter, not its 1024-character preview; all article text remains in the quote.
            CharSequence[] value = {MessageObject.formatRichMessage(m.rich_message, false, false, Integer.MAX_VALUE)};
            ArrayList<TLRPC.MessageEntity> styled = MediaDataController.getInstance(p.account).getEntities(value, false);
            p.line(value[0].toString()); if (styled != null) p.entities.addAll(styled);
            // Existing deleted media references may expire. Text-only articles can be re-created without such references.
            if (articleAllowed && !m.rich_message.part && m.rich_message.photos.isEmpty() && m.rich_message.documents.isEmpty()) p.article = m.rich_message;
        } else if (m.media instanceof TLRPC.TL_messageMediaContact) {
            TLRPC.MessageMedia media = m.media;
            if (media.phone_number == null || media.phone_number.isEmpty()) throw new IllegalStateException("No saved contact number");
            p.line(LocaleController.getString(R.string.AttachContact));
            p.line(ContactsController.formatName(media.first_name, media.last_name)); p.line(media.phone_number);
            TLRPC.TL_user user = new TLRPC.TL_user(); user.id = media.user_id;
            user.first_name = media.first_name; user.last_name = media.last_name; user.phone = media.phone_number;
            if (media.vcard != null && media.vcard.startsWith("BEGIN:VCARD")) {
                TLRPC.RestrictionReason reason = new TLRPC.RestrictionReason(); reason.text = media.vcard; reason.platform = ""; reason.reason = ""; user.restriction_reason.add(reason);
            }
            p.contact = user;
        } else if (m.media instanceof TLRPC.TL_messageMediaToDo) {
            TLRPC.TL_messageMediaToDo media = (TLRPC.TL_messageMediaToDo) m.media;
            if (media.todo == null) throw new IllegalStateException("No checklist");
            p.text(media.todo.title, ""); HashSet<Integer> completed = new HashSet<>();
            for (TLRPC.TodoCompletion item : media.completions) completed.add(item.id);
            for (TLRPC.TodoItem item : media.todo.list) p.text(item.title, completed.contains(item.id) ? "☑ " : "☐ ");
            if (premium && canCreateChecklist(p.account, media.todo)) {
                // InputMediaTodo creates a NEW list; historical completion state is preserved above, never replayed.
                media.completions.clear(); media.flags &= ~1; p.todo = media;
            }
        } else {
            TLRPC.MessageMedia media = m.media;
            if (media.geo == null || media.geo instanceof TLRPC.TL_geoPointEmpty || !Double.isFinite(media.geo.lat)
                    || !Double.isFinite(media.geo._long) || Math.abs(media.geo.lat) > 90 || Math.abs(media.geo._long) > 180)
                throw new IllegalStateException("No valid coordinates");
            p.line(LocaleController.getString(R.string.AttachLocation));
            p.line(media.title); p.line(media.address); p.line(Double.toString(media.geo.lat) + ", " + Double.toString(media.geo._long));
            if (media instanceof TLRPC.TL_messageMediaVenue) p.location = media;
            else { TLRPC.TL_messageMediaGeo point = new TLRPC.TL_messageMediaGeo(); point.geo = media.geo; p.location = point; }
            // JG: a retained live location is a fixed captured coordinate, not a new location subscription.
        }
    }
    // JG: an older retained checklist may exceed today's native limits; its complete text still sends.
    private static boolean canCreateChecklist(int account, TLRPC.TodoList list) {
        MessagesController controller = MessagesController.getInstance(account);
        if (list.title == null || list.title.text == null || list.title.text.isEmpty()
                || list.title.text.length() > controller.config.todoTitleLengthMax.get() || list.list.isEmpty()
                || list.list.size() > controller.config.todoItemsMax.get()) return false;
        HashSet<Integer> ids = new HashSet<>();
        for (TLRPC.TodoItem item : list.list) {
            if (item.id <= 0 || !ids.add(item.id) || item.title == null || item.title.text == null
                    || item.title.text.isEmpty() || item.title.text.length() > controller.config.todoItemLengthMax.get()) return false;
        }
        return true;
    }
    private JgDeletedStructuredReply() {}
}
