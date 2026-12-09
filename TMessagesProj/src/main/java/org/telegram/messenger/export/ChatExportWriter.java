package org.telegram.messenger.export;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.*;
import org.telegram.tgnet.TLRPC;
import org.telegram.messenger.DialogObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

// JG: bounded, independently readable pages; exports never rewrite the chat database.
final class ChatExportWriter implements Closeable {
    final ContentResolver resolver;
    final Uri directory;
    final ChatExportOptions options;
    private final Uri status;
    private final BufferedWriter index, pages;
    private final String pagesName;
    private BufferedWriter jsonPage, htmlPage;
    private int inPage, pageNumber;
    private String jsonName, htmlName;
    private boolean closed;
    private long savedMedia, skippedMedia, unavailableMedia;
    private final SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);

    ChatExportWriter(ContentResolver resolver, ChatExportOptions options) throws Exception {
        this.resolver = resolver; this.options = options; utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        Uri tree = Uri.parse(options.tree);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        directory = create(parent, DocumentsContract.Document.MIME_TYPE_DIR,
                "Jerkgram_export_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + "_" + UUID.randomUUID().toString().substring(0, 8));
        status = create(directory, "application/json", "status.json");
        // Both selected formats use a small streaming page index; no all-chat object in memory.
        Uri pagesUri = create(directory, "application/x-ndjson", "pages.jsonl");
        pagesName = name(pagesUri);
        writeStatus("in_progress_or_interrupted", 0, null);
        pages = open(pagesUri);
        BufferedWriter openedIndex = null;
        try {
            if (options.html) {
                openedIndex = open(create(directory, "text/html", "index.html"));
                header(openedIndex, options.title);
                openedIndex.write("<p>" + esc(options.secret ? "Secret chat: local history and local media only." : "Available server history; newest messages first.") + "</p><p>status.json contains completion status. Each link below is a completed page.</p><ol>");
                openedIndex.flush();
            }
        } catch (Exception e) { pages.close(); if (openedIndex != null) openedIndex.close(); throw e; }
        index = openedIndex;
    }

    Uri create(Uri parent, String mime, String name) throws IOException {
        Uri uri = DocumentsContract.createDocument(resolver, parent, mime, name);
        if (uri == null) throw new IOException("destination_create_failed");
        return uri;
    }
    String name(Uri uri) throws IOException {
        try (Cursor c = resolver.query(uri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        }
        throw new IOException("destination_name_unavailable");
    }
    BufferedWriter open(Uri uri) throws IOException {
        OutputStream out = resolver.openOutputStream(uri, "wt");
        if (out == null) throw new IOException("destination_open_failed");
        return new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8), 32768);
    }
    void beginPage() throws Exception {
        pageNumber++; inPage = 0;
        if (options.json) {
            Uri page = create(directory, "application/json", String.format(Locale.US, "messages-%06d.json", pageNumber));
            jsonName = name(page); jsonPage = open(page); jsonPage.write("{\"messages\":[\n");
        }
        if (options.html) {
            Uri page = create(directory, "text/html", String.format(Locale.US, "messages-%06d.html", pageNumber));
            htmlName = name(page); htmlPage = open(page); header(htmlPage, options.title);
        }
    }
    void message(JSONObject message, TLRPC.Message source) throws Exception {
        String encoded = message.toString(); // One message, never a whole chat.
        if (jsonPage != null) { if (inPage > 0) jsonPage.write(",\n"); jsonPage.write(encoded); }
        if (htmlPage != null) {
            htmlPage.write("<article id=\"m" + source.id + "\"><h2>" + esc(message.optString("author")) + "</h2><time>" + esc(message.optString("date")) + "</time>");
            if (source.reply_to != null) htmlPage.write("<p>Reply to " + (source.reply_to.reply_to_msg_id != 0 ? "#" + source.reply_to.reply_to_msg_id : "random ID " + source.reply_to.reply_to_random_id) + "</p>");
            htmlPage.write("<div class=\"text\">" + formatted(source.message, source.entities) + "</div>");
            JSONObject poll = message.optJSONObject("poll");
            if (poll != null) {
                htmlPage.write("<section><strong>" + esc(poll.optString("question")) + "</strong><ul>");
                JSONArray answers = poll.getJSONArray("answers");
                for (int i = 0; i < answers.length(); i++) {
                    JSONObject answer = answers.getJSONObject(i);
                    htmlPage.write("<li>" + esc(answer.optString("text")) + (answer.has("voters") ? " (" + answer.getInt("voters") + ")" : "") + "</li>");
                }
                htmlPage.write("</ul></section>");
            }
            JSONObject media = message.optJSONObject("media");
            if (media != null && media.has("file")) {
                String file = esc(Uri.encode(media.getString("file")));
                String type = media.optString("type");
                if ("photo".equals(type)) htmlPage.write("<img loading=\"lazy\" src=\"" + file + "\" alt=\"photo\">");
                else if ("video".equals(type) || "round_video".equals(type)) htmlPage.write("<video controls preload=\"none\" src=\"" + file + "\"></video>");
                else if ("voice".equals(type)) htmlPage.write("<audio controls preload=\"none\" src=\"" + file + "\"></audio>");
                htmlPage.write("<p><a href=\"" + file + "\">" + esc(media.optString("original_name", media.getString("file"))) + "</a></p>");
            }
            if (message.has("transcription")) htmlPage.write("<blockquote>" + esc(message.getString("transcription")) + "</blockquote>");
            htmlPage.write("<details><summary>Message information, reactions and poll</summary><pre>" + esc(message.toString(2)) + "</pre></details></article>\n");
        }
        inPage++;
        JSONObject media = message.optJSONObject("media");
        if (media != null) {
            String state = media.optString("status");
            if ("saved".equals(state)) savedMedia++;
            else if ("excluded_by_user".equals(state) || "size_limit".equals(state)) skippedMedia++;
            else unavailableMedia++;
        }
    }
    void endPage() throws Exception {
        if (jsonPage != null) { jsonPage.write("\n]}\n"); jsonPage.close(); jsonPage = null; }
        if (htmlPage != null) { htmlPage.write("</body></html>"); htmlPage.close(); htmlPage = null; }
        JSONObject page = new JSONObject().put("page", pageNumber).put("messages", inPage);
        if (options.json) page.put("json", jsonName);
        if (options.html) page.put("html", htmlName);
        pages.write(page.toString()); pages.newLine(); pages.flush();
        if (index != null) { index.write("<li><a href=\"" + esc(Uri.encode(htmlName)) + "\">" + pageNumber + "</a> (" + inPage + ")</li>\n"); index.flush(); }
    }
    void finish(String state, long count, String error) throws Exception {
        // Closing the active page makes cancellation/error output readable as well.
        if (jsonPage != null || htmlPage != null) endPage();
        if (index != null) { index.write("</ol><p>" + esc(state) + ": " + count + "</p></body></html>"); index.flush(); }
        writeStatus(state, count, error);
    }
    private void writeStatus(String state, long count, String error) throws Exception {
        JSONObject j = new JSONObject().put("format", "Jerkgram paged chat export").put("version", 1)
                .put("chat", options.title).put("dialog_id", options.dialogId).put("local_only", options.secret)
                .put("state", state).put("messages", count).put("pages_index", pagesName)
                .put("media_saved", savedMedia).put("media_skipped_by_options", skippedMedia).put("media_unavailable", unavailableMedia)
                .put("from_unix", options.from).put("until_exclusive_unix", options.until)
                .put("order", options.secret ? "date_desc" : "message_id_desc_per_dialog").put("updated", utc.format(new Date()));
        if (error != null) j.put("error", error);
        try (BufferedWriter out = open(status)) { out.write(j.toString(2)); }
    }
    boolean hasUnavailableMedia() { return unavailableMedia != 0; }
    @Override public void close() {
        if (closed) return; closed = true;
        for (Writer w : new Writer[]{jsonPage, htmlPage, index, pages}) if (w != null) try { w.close(); } catch (IOException ignored) {}
    }
    JSONObject describe(TLRPC.Message m, Map<Long, String> names) throws Exception {
        long author = m.from_id != null ? DialogObject.getPeerDialogId(m.from_id) : DialogObject.getPeerDialogId(m.peer_id);
        if (m.from_id == null && m.out && (options.secret || options.dialogId > 0)) author = options.userId;
        JSONObject j = new JSONObject().put("id", m.id).put("dialog_id", m.dialog_id).put("author_id", author)
                .put("author", names.containsKey(author) ? names.get(author) : Long.toString(author))
                .put("date_unix", m.date).put("date", utc.format(new Date(m.date * 1000L)))
                .put("text", m.message == null ? "" : m.message).put("entities", entities(m.entities)).put("outgoing", m.out);
        if (m.post_author != null) j.put("post_author", m.post_author);
        if (m.edit_date != 0) j.put("edited_unix", m.edit_date);
        if (m.grouped_id != 0) j.put("grouped_id", Long.toString(m.grouped_id));
        if (m.random_id != 0) j.put("random_id", Long.toString(m.random_id));
        if (m.media != null) j.put("media_type", m.media.getClass().getSimpleName());
        if (m.action != null) j.put("service_action", m.action.getClass().getSimpleName());
        if (m.reply_to != null) j.put("reply_to", new JSONObject().put("message_id", m.reply_to.reply_to_msg_id)
                .put("peer_id", m.reply_to.reply_to_peer_id == null ? m.dialog_id : DialogObject.getPeerDialogId(m.reply_to.reply_to_peer_id))
                .put("topic_message_id", m.reply_to.reply_to_top_id).put("random_id", Long.toString(m.reply_to.reply_to_random_id))
                .put("quote", m.reply_to.quote_text).put("quote_entities", entities(m.reply_to.quote_entities))
                .put("story_id", m.reply_to.story_id).put("story_peer_id", DialogObject.getPeerDialogId(m.reply_to.peer)));
        if (m.fwd_from != null) j.put("forwarded", new JSONObject().put("from_id", m.fwd_from.from_id == null ? JSONObject.NULL : DialogObject.getPeerDialogId(m.fwd_from.from_id))
                .put("name", m.fwd_from.from_name).put("date_unix", m.fwd_from.date).put("channel_post", m.fwd_from.channel_post).put("post_author", m.fwd_from.post_author));
        if (m.voiceTranscription != null && !m.voiceTranscription.isEmpty()) j.put("transcription", m.voiceTranscription)
                .put("transcription_final", m.voiceTranscriptionFinal)
                .put("transcription_source", m.voiceTranscriptionLocal ? "on_device_recognition" : "cached_transcription");
        JSONArray reactions = new JSONArray();
        if (m.reactions != null) for (TLRPC.ReactionCount c : m.reactions.results) {
            if (c == null || c.reaction == null) continue;
            JSONObject reaction = new JSONObject().put("count", c.count).put("type", c.reaction.getClass().getSimpleName());
            if (c.reaction instanceof TLRPC.TL_reactionEmoji) reaction.put("emoji", ((TLRPC.TL_reactionEmoji)c.reaction).emoticon);
            if (c.reaction instanceof TLRPC.TL_reactionCustomEmoji) reaction.put("document_id", Long.toString(((TLRPC.TL_reactionCustomEmoji)c.reaction).document_id));
            reactions.put(reaction);
        }
        j.put("reactions", reactions);
        if (m.media instanceof TLRPC.TL_messageMediaPoll) {
            TLRPC.TL_messageMediaPoll p = (TLRPC.TL_messageMediaPoll)m.media;
            JSONArray answers = new JSONArray();
            for (TLRPC.PollAnswer a : p.poll.answers) {
                JSONObject answer = new JSONObject().put("text", a.text.text).put("entities", entities(a.text.entities))
                        .put("option", android.util.Base64.encodeToString(a.option, android.util.Base64.NO_WRAP));
                if (p.results != null) for (TLRPC.PollAnswerVoters v : p.results.results) if (Arrays.equals(a.option, v.option))
                    answer.put("voters", v.voters).put("chosen", v.chosen).put("correct", v.correct);
                answers.put(answer);
            }
            JSONObject poll = new JSONObject().put("id", Long.toString(p.poll.id)).put("question", p.poll.question.text)
                    .put("entities", entities(p.poll.question.entities)).put("answers", answers).put("closed", p.poll.closed)
                    .put("quiz", p.poll.quiz).put("multiple_choice", p.poll.multiple_choice);
            if (p.results != null) poll.put("total_voters", p.results.total_voters).put("solution", p.results.solution)
                    .put("solution_entities", entities(p.results.solution_entities));
            j.put("poll", poll);
        }
        return j;
    }
    private static JSONArray entities(List<TLRPC.MessageEntity> entities) throws Exception {
        JSONArray result = new JSONArray();
        if (entities != null) for (TLRPC.MessageEntity e : entities) {
            JSONObject j = new JSONObject().put("type", e.getClass().getSimpleName()).put("offset_utf16", e.offset).put("length_utf16", e.length);
            if (e.url != null) j.put("url", e.url);
            if (e.language != null) j.put("language", e.language);
            if (e instanceof TLRPC.TL_messageEntityBlockquote) j.put("collapsed", e.collapsed);
            if (e instanceof TLRPC.TL_messageEntityMentionName) j.put("user_id", ((TLRPC.TL_messageEntityMentionName)e).user_id);
            if (e instanceof TLRPC.TL_messageEntityCustomEmoji) j.put("document_id", Long.toString(((TLRPC.TL_messageEntityCustomEmoji)e).document_id));
            result.put(j);
        }
        return result;
    }
    static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }
    private static void header(Writer out, String title) throws IOException {
        out.write("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src 'self' data:; media-src 'self'; style-src 'unsafe-inline'\"><title>" + esc(title)
                + "</title><style>body{font:16px sans-serif;max-width:900px;margin:24px auto;padding:12px;background:#fafafa;color:#222}article{padding:16px;border-bottom:1px solid #ccc}.text,pre{white-space:pre-wrap;overflow-wrap:anywhere}img,video{max-width:100%;max-height:70vh}h2{font-size:17px}time{color:#555}.spoiler{background:#ddd}</style></head><body><h1>" + esc(title) + "</h1>");
    }
    private static String formatted(String text, List<TLRPC.MessageEntity> entities) {
        if (text == null) return "";
        TreeSet<Integer> cuts = new TreeSet<>(); cuts.add(0); cuts.add(text.length());
        if (entities != null) for (TLRPC.MessageEntity e : entities) if (e.offset >= 0 && e.length > 0 && (long)e.offset + e.length <= text.length()) { cuts.add(e.offset); cuts.add(e.offset + e.length); }
        StringBuilder result = new StringBuilder(); int start = 0;
        for (int end : cuts) {
            if (end == start) continue;
            ArrayList<String> closes = new ArrayList<>(); boolean linked = false;
            if (entities != null) for (TLRPC.MessageEntity e : entities) if (e.offset >= 0 && e.length > 0 && (long)e.offset + e.length <= text.length() && e.offset <= start && (long)e.offset + e.length >= end) {
                String tag = null, close = null;
                if (e instanceof TLRPC.TL_messageEntityBold) { tag = "<strong>"; close = "</strong>"; }
                else if (e instanceof TLRPC.TL_messageEntityItalic) { tag = "<em>"; close = "</em>"; }
                else if (e instanceof TLRPC.TL_messageEntityUnderline) { tag = "<u>"; close = "</u>"; }
                else if (e instanceof TLRPC.TL_messageEntityStrike) { tag = "<s>"; close = "</s>"; }
                else if (e instanceof TLRPC.TL_messageEntityCode || e instanceof TLRPC.TL_messageEntityPre) { tag = "<code>"; close = "</code>"; }
                else if (e instanceof TLRPC.TL_messageEntitySpoiler) { tag = "<span class=\"spoiler\">"; close = "</span>"; }
                else if (e instanceof TLRPC.TL_messageEntityBlockquote) { tag = "<span style=\"border-left:3px solid #999;padding-left:8px\">"; close = "</span>"; }
                else if (!linked && (e instanceof TLRPC.TL_messageEntityTextUrl || e instanceof TLRPC.TL_messageEntityUrl)) {
                    String url = e.url != null ? e.url : text.substring(Math.max(0, e.offset), Math.min(text.length(), e.offset + e.length));
                    if (url.startsWith("https://") || url.startsWith("http://")) { tag = "<a rel=\"noreferrer\" href=\"" + esc(url) + "\">"; close = "</a>"; linked = true; }
                }
                if (tag != null) { result.append(tag); closes.add(close); }
            }
            result.append(esc(text.substring(start, end)));
            for (int i = closes.size() - 1; i >= 0; i--) result.append(closes.get(i));
            start = end;
        }
        return result.toString();
    }
}
