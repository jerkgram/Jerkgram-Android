package org.telegram.messenger;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class JgLocalTranslator {
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), runnable -> new Thread(runnable, "jg_local_translate"));
    static { worker.allowCoreThreadTimeOut(true); }
    private static final HashMap<String, ArrayList<Utilities.Callback<TLRPC.TL_textWithEntities>>> pending = new HashMap<>();
    private static final Object completionSignal = new Object();
    private static final HashMap<String, Long> modelRetryAfter = new HashMap<>(); // worker only
    private static final int[] generation = new int[UserConfig.MAX_ACCOUNT_COUNT];

    public static void translate(int account, TLRPC.TL_textWithEntities source, String language,
                                 Utilities.Callback<TLRPC.TL_textWithEntities> callback) {
        if (!JgLocalPremium.translate(account) || source == null || source.text == null || source.text.length() > 32768 || source.entities == null || source.entities.size() > 256) {
            callback.run(null); return;
        }
        final String target = TranslateLanguage.fromLanguageTag(language == null ? "" : language.replace('_', '-'));
        if (target == null) { callback.run(null); return; }
        final byte[] input;
        try { input = serialize(source); } catch (Exception invalid) { callback.run(null); return; }
        final long user = UserConfig.getInstance(account).getClientUserId();
        final int epoch;
        final String key;
        try { key = digest(input, target); }
        catch (Exception e) { callback.run(null); return; }
        final String taskKey;
        synchronized (pending) {
            epoch = generation[account];
            taskKey = account + ":" + user + ":" + epoch + ":" + key;
            ArrayList<Utilities.Callback<TLRPC.TL_textWithEntities>> callbacks = pending.get(taskKey);
            if (callbacks != null) {
                if (callbacks.size() < 64) callbacks.add(callback);
                else AndroidUtilities.runOnUIThread(() -> callback.run(null));
                return;
            }
            if (pending.size() >= 65) {
                AndroidUtilities.runOnUIThread(() -> callback.run(null));
                return;
            }
            callbacks = new ArrayList<>(); callbacks.add(callback); pending.put(taskKey, callbacks);
        }
        try {
            worker.execute(() -> {
                TLRPC.TL_textWithEntities result = null;
                SQLiteDatabase db = null;
                try {
                    if (valid(account, user, epoch)) {
                        try {
                            db = open(account, user);
                            try (Cursor cursor = db.rawQuery("SELECT data FROM translations WHERE key=?", new String[]{key})) {
                                if (cursor.moveToFirst()) result = deserialize(cursor.getBlob(0));
                            }
                        } catch (Exception cacheError) {
                            FileLog.e("JG local translation cache unavailable");
                            if (db != null) db.close();
                            db = null; // Inference still works when storage is unavailable.
                        }
                        if (result == null) {
                            result = perform(account, deserialize(input), target, () -> valid(account, user, epoch));
                            if (result != null && db != null && valid(account, user, epoch)) {
                                db.execSQL("INSERT OR REPLACE INTO translations VALUES(?,?,?)", new Object[]{key, serialize(result), System.currentTimeMillis()});
                                db.execSQL("DELETE FROM translations WHERE key NOT IN (SELECT key FROM translations ORDER BY date DESC LIMIT 256)");
                            }
                        }
                    }
                } catch (Exception e) {
                    // Never log source, result or the SDK exception (it may include source text).
                    if (!(e instanceof java.util.concurrent.CancellationException))
                        FileLog.e("JG local translation unavailable: " + e.getClass().getSimpleName());
                } finally {
                    try {
                        if (db != null) db.close();
                    } catch (RuntimeException error) {
                        FileLog.e("JG translation cache close failed");
                    } finally {
                        finish(taskKey, account, user, epoch, result);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) { finish(taskKey, account, user, epoch, null); }
    }

    public static void translateMany(int account, ArrayList<TLRPC.TL_textWithEntities> sources, String language,
                                     Utilities.Callback<ArrayList<TLRPC.TL_textWithEntities>> done) {
        ArrayList<TLRPC.TL_textWithEntities> results = new ArrayList<>(java.util.Collections.nCopies(sources.size(), null));
        if (sources.isEmpty()) { done.run(results); return; }
        int[] left = {sources.size()}; boolean[] failed = {false};
        for (int i = 0; i < sources.size(); i++) {
            final int index = i;
            translate(account, sources.get(i), language, result -> {
                results.set(index, result); failed[0] |= result == null;
                if (--left[0] == 0) done.run(failed[0] ? null : results);
            });
        }
    }

    private static boolean valid(int account, long user, int epoch) {
        synchronized (pending) {
            return user == UserConfig.getInstance(account).getClientUserId() && generation[account] == epoch && JgLocalPremium.translate(account);
        }
    }

    private static void finish(String key, int account, long user, int epoch, TLRPC.TL_textWithEntities result) {
        AndroidUtilities.runOnUIThread(() -> {
            ArrayList<Utilities.Callback<TLRPC.TL_textWithEntities>> callbacks;
            synchronized (pending) { callbacks = pending.remove(key); }
            if (callbacks != null) for (Utilities.Callback<TLRPC.TL_textWithEntities> callback : callbacks)
                callback.run(valid(account, user, epoch) ? result : null);
        });
    }

    private static TLRPC.TL_textWithEntities perform(int account, TLRPC.TL_textWithEntities source, String language, java.util.function.BooleanSupplier active) throws Exception {
        String target = TranslateLanguage.fromLanguageTag(language.replace('_', '-'));
        if (target == null || source == null) return null;
        if (!JgTranslationLayout.hasTranslatableText(source)) return source;
        LanguageIdentifier identifier = LanguageIdentification.getClient();
        String detected;
        try { detected = await(identifier.identifyLanguage(source.text), 20, active); }
        finally { identifier.close(); }
        String from = TranslateLanguage.fromLanguageTag(detected);
        if (from == null) return null;
        if (from.equals(target)) return source;
        String pair = from + ":" + target;
        Long retryAfter = modelRetryAfter.get(pair);
        if (retryAfter != null && retryAfter > android.os.SystemClock.elapsedRealtime()) return null;
        Translator translator = Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(target).build());
        try {
            DownloadConditions.Builder conditions = new DownloadConditions.Builder();
            if (JgSettingsStore.account(account).getBoolean(JgLocalPremium.WIFI_MODELS, true)) conditions.requireWifi();
            try {
                await(translator.downloadModelIfNeeded(conditions.build()), 120, active);
                modelRetryAfter.remove(pair);
            } catch (java.util.concurrent.CancellationException e) { throw e; }
            catch (Exception e) {
                if (modelRetryAfter.size() > 64) modelRetryAfter.clear();
                modelRetryAfter.put(pair, android.os.SystemClock.elapsedRealtime() + 30000);
                throw e;
            }
            return JgTranslationLayout.apply(source, text -> {
                if (!active.getAsBoolean()) throw new java.util.concurrent.CancellationException();
                return await(translator.translate(text), 30, active);
            });
        } finally { translator.close(); }
    }

    private static <T> T await(com.google.android.gms.tasks.Task<T> task, int seconds, java.util.function.BooleanSupplier active) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + seconds * 1000L;
        task.addOnCompleteListener(Runnable::run, ignored -> {
            synchronized (completionSignal) { completionSignal.notifyAll(); }
        });
        synchronized (completionSignal) {
            while (!task.isComplete() && active.getAsBoolean()) {
                long remaining = deadline - android.os.SystemClock.elapsedRealtime();
                if (remaining <= 0) throw new java.util.concurrent.TimeoutException();
                completionSignal.wait(remaining);
            }
        }
        if (!active.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        return Tasks.await(task, 0, TimeUnit.MILLISECONDS);
    }

    public static int epoch(int account) { synchronized (pending) { return generation[account]; } }

    public static void invalidate(int account) {
        synchronized (pending) { generation[account]++; }
        synchronized (completionSignal) { completionSignal.notifyAll(); }
    }
    public static void clear(int account, Utilities.Callback<Boolean> done) {
        invalidate(account);
        long user = UserConfig.getInstance(account).getClientUserId();
        try {
            worker.execute(() -> {
                boolean cleared = false;
                try (SQLiteDatabase db = open(account, user)) {
                    db.execSQL("PRAGMA secure_delete=ON");
                    db.execSQL("DELETE FROM translations"); db.execSQL("VACUUM"); cleared = true;
                }
                catch (Exception e) { FileLog.e("JG translation cache clear failed"); }
                final boolean success = cleared;
                AndroidUtilities.runOnUIThread(() -> done.run(success));
            });
        } catch (java.util.concurrent.RejectedExecutionException e) { AndroidUtilities.runOnUIThread(() -> done.run(false)); }
    }
    private static SQLiteDatabase open(int account, long user) {
        File file = new File(ApplicationLoader.applicationContext.getNoBackupFilesDir(), "jg_translate_" + account + "_" + user + ".db");
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null);
        try {
            db.execSQL("CREATE TABLE IF NOT EXISTS translations(key TEXT PRIMARY KEY,data BLOB NOT NULL,date INTEGER NOT NULL)");
            return db;
        } catch (RuntimeException error) { db.close(); throw error; }
    }
    private static String digest(byte[] input, String language) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256"); digest.update(input); digest.update(language.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder key = new StringBuilder(64);
        for (byte b : digest.digest()) { key.append(hex[(b & 255) >>> 4]); key.append(hex[b & 15]); }
        return key.toString();
    }
    private static byte[] serialize(TLRPC.TL_textWithEntities source) { SerializedData data = new SerializedData(); source.serializeToStream(data); return data.toByteArray(); }
    private static TLRPC.TL_textWithEntities deserialize(byte[] input) { SerializedData data = new SerializedData(input); return TLRPC.TL_textWithEntities.TLdeserialize(data, data.readInt32(true), true); }
}
