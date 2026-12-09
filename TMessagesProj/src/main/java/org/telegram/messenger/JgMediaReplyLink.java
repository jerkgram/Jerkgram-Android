package org.telegram.messenger;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;

// JG: native durable text rows wait for the NEW uploaded media's real server ID. No deleted-ID reply.
final class JgMediaReplyLink {
    static final String PARENT = "jg_media_reply_parent_v1", SESSION = "jg_media_reply_session_v1";
    private static final ArrayList<Wait> waiting = new ArrayList<>(); // UI only, <=16/account
    private static final LinkedHashMap<String, Integer> accepted = new LinkedHashMap<>(); // <=128
    private static final LinkedHashMap<String, Boolean> failed = new LinkedHashMap<>(); // <=128
    private static final class Wait {
        int account; long session, parent, dialog;
        TLObject request; MessageObject object; Runnable resume, fail, timeout;
        String key() { return account + ":" + session + ":" + dialog + ":" + parent; }
    }

    static boolean prepareRequest(int account, TLObject request, MessageObject object, Runnable resume, Runnable fail) {
        HashMap<String, String> params = object.messageOwner.params;
        if (params == null || !params.containsKey(PARENT)
                || !(request instanceof TLRPC.TL_messages_sendMessage || request instanceof TLRPC.TL_messages_sendMedia)) return false;
        for (Wait w : waiting) if (w.request == request) return true;
        Wait w = new Wait(); w.account = account; w.request = request; w.object = object;
        w.resume = resume; w.fail = fail; w.dialog = object.getDialogId();
        try { w.parent = Long.parseLong(params.get(PARENT)); w.session = Long.parseLong(params.get(SESSION)); }
        catch (RuntimeException e) { fail.run(); return true; }
        int count = 0; for (Wait other : waiting) if (other.account == account) count++;
        if (w.parent == 0 || w.session != UserConfig.getInstance(account).getClientUserId() || count >= 16) { fail.run(); return true; }
        Integer id = accepted.get(w.key());
        if (id != null) { link(w, id); return true; }
        if (failed.containsKey(w.key())) { fail.run(); return true; }
        waiting.add(w);
        w.timeout = () -> { if (waiting.remove(w)) { JgLog.force("JG media reply link a" + account + " result=TIMEOUT"); fail.run(); } };
        AndroidUtilities.runOnUIThread(w.timeout, 900_000);
        // On restart an already acknowledged upload is resolved from stock randoms_v2, off main.
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            int found = 0; SQLiteCursor cursor = null;
            try {
                cursor = storage.getDatabase().queryFinalized(String.format(Locale.US,
                        "SELECT mid FROM randoms_v2 WHERE random_id = %d AND uid = %d AND mid > 0 LIMIT 1", w.parent, w.dialog));
                if (cursor.next()) found = cursor.intValue(0);
            } catch (Exception e) { JgLog.force("JG media reply link lookup a" + account + " result=FAILED"); }
            finally { if (cursor != null) cursor.dispose(); }
            int serverId = found;
            AndroidUtilities.runOnUIThread(() -> { if (serverId > 0 && waiting.contains(w)) link(w, serverId); });
        });
        return true;
    }

    static void onMediaSent(int account, MessageObject object, TLRPC.Message sent) {
        HashMap<String, String> params = object.messageOwner.params;
        if (params == null || sent == null || sent.id <= 0 || MessageObject.getDialogId(sent) != object.getDialogId()
                || !Long.toString(UserConfig.getInstance(account).getClientUserId()).equals(params.get("jg_media_reply_anchor_v1"))) return;
        long session = UserConfig.getInstance(account).getClientUserId();
        String key = account + ":" + session + ":" + object.getDialogId() + ":" + object.messageOwner.random_id;
        failed.remove(key); accepted.put(key, sent.id);
        while (accepted.size() > 128) accepted.remove(accepted.keySet().iterator().next());
        for (Wait w : new ArrayList<>(waiting)) if (key.equals(w.key())) link(w, sent.id);
    }

    // JG: native upload/send errors unblock linked text as a normal retryable send error.
    static void onMediaFailed(int account, TLRPC.Message message) {
        if (message == null || message.params == null || !Long.toString(UserConfig.getInstance(account).getClientUserId())
                .equals(message.params.get("jg_media_reply_anchor_v1"))) return;
        String key = account + ":" + UserConfig.getInstance(account).getClientUserId() + ":"
                + MessageObject.getDialogId(message) + ":" + message.random_id;
        failed.put(key, true); while (failed.size() > 128) failed.remove(failed.keySet().iterator().next());
        for (Wait w : new ArrayList<>(waiting)) if (key.equals(w.key())) {
            waiting.remove(w); AndroidUtilities.cancelRunOnUIThread(w.timeout); w.fail.run();
        }
    }

    static void cancel(int account, MessageObject object) {
        for (Wait w : new ArrayList<>(waiting)) if (w.account == account && w.object.getId() == object.getId()
                && w.dialog == object.getDialogId()) {
            waiting.remove(w); AndroidUtilities.cancelRunOnUIThread(w.timeout);
        }
        onMediaFailed(account, object.messageOwner);
    }

    static void cleanup(int account) {
        for (Wait w : new ArrayList<>(waiting)) if (w.account == account) {
            waiting.remove(w); AndroidUtilities.cancelRunOnUIThread(w.timeout);
        }
        String prefix = account + ":";
        accepted.keySet().removeIf(key -> key.startsWith(prefix));
        failed.keySet().removeIf(key -> key.startsWith(prefix));
    }

    private static void link(Wait w, int id) {
        waiting.remove(w); if (w.timeout != null) AndroidUtilities.cancelRunOnUIThread(w.timeout);
        if (id <= 0 || w.session != UserConfig.getInstance(w.account).getClientUserId()) { w.fail.run(); return; }
        TLRPC.InputReplyTo prior = w.request instanceof TLRPC.TL_messages_sendMessage
                ? ((TLRPC.TL_messages_sendMessage) w.request).reply_to : ((TLRPC.TL_messages_sendMedia) w.request).reply_to;
        TLRPC.TL_inputReplyToMessage reply = new TLRPC.TL_inputReplyToMessage(); reply.reply_to_msg_id = id;
        if (prior instanceof TLRPC.TL_inputReplyToMessage) {
            TLRPC.TL_inputReplyToMessage old = (TLRPC.TL_inputReplyToMessage) prior;
            int top = (old.flags & 1) != 0 ? old.top_msg_id : old.reply_to_msg_id;
            if (top > 0 && top != id) { reply.top_msg_id = top; reply.flags |= 1; }
        }
        if (w.request instanceof TLRPC.TL_messages_sendMessage) {
            TLRPC.TL_messages_sendMessage req = (TLRPC.TL_messages_sendMessage) w.request; req.reply_to = reply; req.flags |= 1;
        } else { TLRPC.TL_messages_sendMedia req = (TLRPC.TL_messages_sendMedia) w.request; req.reply_to = reply; req.flags |= 1; }
        TLRPC.Message message = w.object.messageOwner;
        boolean forum = message.reply_to != null && message.reply_to.forum_topic;
        message.reply_to = new TLRPC.TL_messageReplyHeader(); message.reply_to.flags = 16;
        message.reply_to.reply_to_msg_id = id; message.flags |= TLRPC.MESSAGE_FLAG_REPLY;
        if ((reply.flags & 1) != 0) {
            message.reply_to.flags |= 2; message.reply_to.reply_to_top_id = reply.top_msg_id;
            if (forum) { message.reply_to.flags |= 8; message.reply_to.forum_topic = true; }
        }
        message.params.remove(PARENT); message.params.remove(SESSION);
        JgDeletedReply.publish(w.account, w.object);
        JgLog.force("JG media reply link a" + w.account + " result=SERVER_ID mid=" + id);
        w.resume.run();
    }

    private JgMediaReplyLink() {}
}
