package org.telegram.messenger;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.widget.Toast;
import org.json.JSONObject;
import org.telegram.ui.Components.TranscribeButton;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** JG: explicit offline file ASR. Never records a microphone or sends audio to a service. */
public final class JgLocalSpeech {
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new SynchronousQueue<>(), runnable -> new Thread(runnable, "jg-local-speech"));
    private static final AtomicIntegerArray generations = new AtomicIntegerArray(UserConfig.MAX_ACCOUNT_COUNT);
    private static volatile Job pending;
    private static volatile boolean installing, cancelInstall;

    public static boolean available(MessageObject message) {
        return message != null && message.messageOwner != null && JgLocalPremium.transcribe(message.currentAccount)
                && !preferServer(message)
                && (message.isVoice() || message.isRoundVideo());
    }
    // JG: prefer native ASR for Premium, eligible trials and boosted groups.
    // Secret/expired/deleted sources cannot be addressed by the cloud transcription RPC.
    public static boolean preferServer(MessageObject message) {
        return message != null && message.messageOwner != null
                && (message.isVoice() || message.isRoundVideo())
                && (UserConfig.getInstance(message.currentAccount).isPremium()
                    || TranscribeButton.canTranscribeTrial(message))
                && message.getId() > 0 && !DialogObject.isEncryptedDialog(message.getDialogId())
                && !message.jgDeleted && !message.jgRetainedView
                && !JgProtectedContent.ephemeral(message.messageOwner);
    }

    public static boolean clearLocalResultForServer(MessageObject message) {
        if (!preferServer(message) || !message.messageOwner.voiceTranscriptionFinal
                || message.messageOwner.voiceTranscriptionId != 0) return false;
        // JG: only local transcripts use final=true/id=0. Never discard a Telegram result.
        message.messageOwner.voiceTranscription = null;
        message.messageOwner.voiceTranscriptionFinal = false;
        message.messageOwner.voiceTranscriptionOpen = false;
        return true;
    }
    private static final class Job {
        final int account, messageId;
        final long user, dialog;
        Job(MessageObject message) {
            account = message.currentAccount;
            user = UserConfig.getInstance(account).getClientUserId();
            dialog = message.getDialogId();
            messageId = message.getId();
        }
        boolean matches(MessageObject message) {
            return message != null && account == message.currentAccount && user == UserConfig.getInstance(account).getClientUserId()
                    && dialog == message.getDialogId() && messageId == message.getId();
        }
    }
    public static boolean isTranscribing(MessageObject message) {
        Job job = pending;
        return job != null && job.matches(message); // No key strings/files/database work during cell binding.
    }
    public static void invalidate(int account) { generations.incrementAndGet(account); }
    public static boolean isInstalling() { return installing; }
    public static void cancelInstall() { cancelInstall = true; }
    public static String language(int account) {
        return "en".equals(JgSettingsStore.account(account).getString(JgLocalPremium.SPEECH_LANGUAGE, "ru")) ? "en" : "ru";
    }
    private static String modelName(String language) {
        return "en".equals(language) ? "vosk-model-small-en-us-0.15" : "vosk-model-small-ru-0.22";
    }
    private static File modelDirectory(String language) {
        return new File(ApplicationLoader.applicationContext.getNoBackupFilesDir(), "jg_speech/" + modelName(language));
    }
    private static void error(int resource) {
        Toast.makeText(ApplicationLoader.applicationContext, LocaleController.getString(resource), Toast.LENGTH_LONG).show();
    }

    // Called on UI; callbacks carry no Activity. One model installation or inference at a time.
    public static void install(String language, Utilities.Callback<Boolean> done) {
        if (installing || pending != null) { error(R.string.JgSpeechBusy); return; }
        installing = true;
        cancelInstall = false;
        try {
            worker.execute(() -> {
                final boolean result = prepareModel(language, () -> !cancelInstall);
                AndroidUtilities.runOnUIThread(() -> { installing = false; done.run(result); });
            });
        } catch (RejectedExecutionException busy) { installing = false; error(R.string.JgSpeechBusy); }
    }

    // JG: worker-only preparation shared by in-message ASR and optional prefetch.
    private static boolean prepareModel(String language, java.util.function.BooleanSupplier active) {
        boolean success = false;
        File destination = modelDirectory(language);
        File staging = new File(destination.getPath() + ".partial");
        File archive = new File(destination.getPath() + ".zip.partial");
        HttpURLConnection connection = null;
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            if (destination.isDirectory()) {
                try (Model ignored = new Model(destination.getAbsolutePath())) { /* reuse a valid model */ }
                catch (IOException damagedModel) { JgSpeechFiles.delete(destination); }
            }
            if (!destination.isDirectory()) {
                JgSpeechFiles.delete(staging);
                if (!staging.mkdirs()) throw new IOException("Model directory");
                connection = (HttpURLConnection) new URL("https://alphacephei.com/vosk/models/" + modelName(language) + ".zip").openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(20000);
                connection.setInstanceFollowRedirects(false);
                if (connection.getResponseCode() != 200) throw new IOException("Model HTTP status");
                long total = 0, deadline = SystemClock.elapsedRealtime() + 300000;
                try (InputStream input = connection.getInputStream(); OutputStream out = new FileOutputStream(archive)) {
                    byte[] buffer = new byte[32768];
                    int n;
                    while ((n = input.read(buffer)) != -1) {
                        total += n;
                        if (!active.getAsBoolean() || cancelInstall || total > 120L * 1024 * 1024 || SystemClock.elapsedRealtime() > deadline)
                            throw new IOException("Model download cancelled or limited");
                        out.write(buffer, 0, n);
                    }
                }
                if (!active.getAsBoolean() || cancelInstall) throw new IOException("Cancelled");
                JgSpeechFiles.extract(new FileInputStream(archive), staging, modelName(language));
                LibVosk.setLogLevel(LogLevel.WARNINGS);
                try (Model ignored = new Model(staging.getAbsolutePath())) { /* validate before publish */ }
                if (!active.getAsBoolean() || cancelInstall || !staging.renameTo(destination)) throw new IOException("Model publication");
            }
            success = true;
        } catch (Exception | LinkageError failure) {
            FileLog.e("JG speech model installation failed: " + failure.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
            try { JgSpeechFiles.delete(staging); JgSpeechFiles.delete(archive); }
            catch (IOException failure) { FileLog.e("JG speech model cleanup failed"); }
        }
        return success;
    }

    // JG: private staging permission, unrelated to protected-content switches.
    public static final String ACCESS = "jg_local_speech_file";

    public static void transcribe(MessageObject message) {
        if (!available(message)) return;
        if (pending != null || installing) { error(R.string.JgSpeechBusy); return; }
        final int account = message.currentAccount, generation = generations.get(account);
        final long user = UserConfig.getInstance(account).getClientUserId();
        final String language = language(account);
        final org.telegram.tgnet.TLRPC.Message source = message.messageOwner;
        final Job job = new Job(message);
        final java.util.function.BooleanSupplier active = () -> pending == job
                && generations.get(account) == generation
                && UserConfig.getInstance(account).getClientUserId() == user && JgLocalPremium.transcribe(account);
        pending = job;
        cancelInstall = false;
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, message);
        // JG: acquire/decrypt a complete private copy through native FileLoader. No
        // manual audio download, microphone, external application or audio upload.
        JgProtectedResources.acquire(message, ACCESS, (audio, acquireError) -> {
            if (audio == null || !active.getAsBoolean() || message.messageOwner != source) {
                if (audio != null) JgProtectedResources.QUEUE.postRunnable(audio::delete);
                if (pending == job) pending = null;
                if (audio == null && generations.get(account) == generation) error(R.string.JgSpeechDownloadFirst);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, message);
                return;
            }
            try {
                worker.execute(() -> {
                    String text = null;
                    int failure = R.string.JgSpeechFailed;
                    try {
                        installing = true;
                        boolean ready = prepareModel(language, active);
                        installing = false;
                        if (!ready) failure = R.string.JgSpeechModelFailed;
                        else if (active.getAsBoolean()) text = decode(audio, modelDirectory(language), active);
                    } catch (Exception | LinkageError e) {
                        FileLog.e("JG local speech failed: " + e.getClass().getSimpleName());
                    } finally {
                        installing = false;
                        if (!audio.delete()) FileLog.e("JG speech staging cleanup failed");
                    }
                    final String result = text;
                    final int errorResource = failure;
                    AndroidUtilities.runOnUIThread(() -> {
                        boolean current = active.getAsBoolean() && message.messageOwner == source && !preferServer(message);
                        if (pending == job) pending = null;
                        if (!current) {
                            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, message);
                            return;
                        }
                        if (result == null || result.trim().isEmpty()) {
                            error(errorResource);
                            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, message);
                        } else {
                            source.voiceTranscription = result;
                            source.voiceTranscriptionId = 0;
                            source.voiceTranscriptionFinal = true;
                            source.voiceTranscriptionOpen = true;
                            TranscribeButton.openVideoTranscription(message);
                            MessagesStorage.getInstance(account).updateMessageVoiceTranscription(message.getDialogId(), message.getId(), result, source);
                            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate,
                                    message, 0L, result, true, true);
                        }
                    });
                });
            } catch (RejectedExecutionException busy) {
                if (pending == job) pending = null;
                JgProtectedResources.QUEUE.postRunnable(audio::delete);
                error(R.string.JgSpeechBusy);
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, message);
            }
        });
    }

    private static String decode(File audio, File modelPath, java.util.function.BooleanSupplier active) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        Recognizer recognizer = null;
        Model model = null;
        try {
            extractor.setDataSource(audio.getAbsolutePath());
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { format = candidate; extractor.selectTrack(i); break; }
            }
            if (format == null || format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > 600000000L)
                throw new IOException("Missing audio or duration exceeds ten minutes");
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            model = new Model(modelPath.getAbsolutePath());
            boolean inputEnd = false, outputEnd = false;
            int sampleRate = 0, channels = 0;
            long samples = 0, deadline = SystemClock.elapsedRealtime() + 600000;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            StringBuilder text = new StringBuilder();
            while (!outputEnd) {
                if (!active.getAsBoolean() || SystemClock.elapsedRealtime() > deadline) throw new IOException("Speech cancelled or timed out");
                if (!inputEnd) {
                    int index = decoder.dequeueInputBuffer(10000);
                    if (index >= 0) {
                        ByteBuffer buffer = decoder.getInputBuffer(index);
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) { inputEnd = true; decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); }
                        else { decoder.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0); extractor.advance(); }
                    }
                }
                int index = decoder.dequeueOutputBuffer(info, 10000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat pcm = decoder.getOutputFormat();
                    int rate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (rate < 8000 || rate > 192000 || pcm.containsKey("pcm-encoding") && pcm.getInteger("pcm-encoding") != AudioFormat.ENCODING_PCM_16BIT)
                        throw new IOException("Unsupported PCM");
                    if (recognizer != null && sampleRate != rate) throw new IOException("Changed PCM rate");
                    sampleRate = rate;
                    if (recognizer == null) recognizer = new Recognizer(model, sampleRate);
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (recognizer == null) throw new IOException("Missing PCM format");
                            ByteBuffer pcm = decoder.getOutputBuffer(index);
                            pcm.position(info.offset); pcm.limit(info.offset + info.size);
                            short[] mono = JgSpeechFiles.mono(pcm, channels);
                            samples += mono.length;
                            if (samples > sampleRate * 600L) throw new IOException("Audio duration limit");
                            if (recognizer.acceptWaveForm(mono, mono.length)) append(text, recognizer.getResult());
                        }
                        outputEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally { decoder.releaseOutputBuffer(index, false); }
                }
            }
            if (recognizer == null) throw new IOException("No decoded audio");
            append(text, recognizer.getFinalResult());
            return text.toString();
        } finally {
            try { if (recognizer != null) recognizer.close(); }
            finally {
                try { if (model != null) model.close(); }
                finally {
                    try { if (decoder != null) decoder.release(); }
                    finally { extractor.release(); }
                }
            }
        }
    }
    private static void append(StringBuilder text, String json) throws Exception {
        String segment = new JSONObject(json).optString("text", "").trim();
        if (!segment.isEmpty()) { if (text.length() > 0) text.append(' '); text.append(segment); }
        if (text.length() > 65536) throw new IOException("Transcription length limit");
    }
    private JgLocalSpeech() {}
}
