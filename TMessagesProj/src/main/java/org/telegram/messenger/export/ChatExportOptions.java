package org.telegram.messenger.export;

import org.json.JSONObject;

// JG: durable picker hand-off, independent of the visible chat and selected account.
public final class ChatExportOptions {
    public int account;
    public long userId, dialogId, migratedDialogId;
    public String title, tree;
    public boolean secret, json = true, html = true;
    public long from, until, maxBytes = 100L * 1024 * 1024;
    public int mediaMask = 63;

    public JSONObject toJson() throws Exception {
        return new JSONObject().put("account", account).put("user", userId).put("dialog", dialogId)
                .put("migrated", migratedDialogId).put("title", title).put("tree", tree)
                .put("secret", secret).put("json", json).put("html", html).put("from", from)
                .put("until", until).put("limit", maxBytes).put("media", mediaMask);
    }

    public static ChatExportOptions parse(String value) throws Exception {
        JSONObject j = new JSONObject(value);
        ChatExportOptions o = new ChatExportOptions();
        o.account = j.getInt("account"); o.userId = j.getLong("user"); o.dialogId = j.getLong("dialog");
        o.migratedDialogId = j.optLong("migrated"); o.title = j.getString("title"); o.tree = j.optString("tree");
        o.secret = j.getBoolean("secret"); o.json = j.getBoolean("json"); o.html = j.getBoolean("html");
        o.from = j.getLong("from"); o.until = j.getLong("until"); o.maxBytes = j.getLong("limit"); o.mediaMask = j.getInt("media");
        if ((!o.json && !o.html) || o.from < 0 || o.until <= o.from || o.maxBytes < 0
                || o.maxBytes > 4L * 1024 * 1024 * 1024 || o.dialogId == 0
                || o.mediaMask < 0 || o.mediaMask > 63) throw new IllegalArgumentException("export options");
        return o;
    }
}
