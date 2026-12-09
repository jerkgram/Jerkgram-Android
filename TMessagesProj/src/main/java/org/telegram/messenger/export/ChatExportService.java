package org.telegram.messenger.export;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import android.os.Process;
import android.provider.DocumentsContract;
import androidx.core.app.NotificationCompat;
import org.telegram.messenger.*;
import java.util.concurrent.atomic.AtomicBoolean;

// JG: one explicit, user-visible export. No periodic worker, wake lock or restart loop.
public final class ChatExportService extends Service {
    private static final String CHANNEL = "jg_chat_export";
    private static final int NOTICE = 9147;
    private static volatile ChatExportService activeService;
    public static boolean isRunning() { return activeService != null; }
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private Thread worker;
    private boolean running; // JG: held until the UI-thread completion callback, not just worker exit.
    private ChatExportOptions options;
    private long lastNotice;
    private String lastPhase;
    private volatile Uri resultFolder;

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
                .createNotificationChannel(new NotificationChannel(CHANNEL, text(R.string.JgExportChat), NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "cancel".equals(intent.getAction())) {
            cancelled.set(true); if (worker != null && running) worker.interrupt(); else stopSelf();
            return START_NOT_STICKY;
        }
        if (running) {
            android.widget.Toast.makeText(this, text(R.string.JgExportBusy), android.widget.Toast.LENGTH_LONG).show();
            return START_NOT_STICKY;
        }
        try {
            if (intent == null) throw new IllegalArgumentException();
            options = ChatExportOptions.parse(intent.getStringExtra("options"));
            if (options.account < 0 || options.account >= UserConfig.MAX_ACCOUNT_COUNT
                    || !UserConfig.getInstance(options.account).isClientActivated()
                    || UserConfig.getInstance(options.account).getClientUserId() != options.userId
                    || options.secret != DialogObject.isEncryptedDialog(options.dialogId)) throw new IllegalArgumentException();
            cancelled.set(false);
            running = true;
            activeService = this;
            Notification notice = notice(R.string.JgExportRunning, 0, true, null);
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTICE, notice);
            worker = new Thread(() -> runExport(), "JG-ChatExport"); worker.start();
        } catch (Exception e) {
            // Even rejected foreground starts must leave promptly; never log chat data/options.
            running = false;
            if (activeService == this) activeService = null;
            stopSelf();
            android.widget.Toast.makeText(this, text(R.string.JgExportStartFailed), android.widget.Toast.LENGTH_LONG).show();
        }
        return START_NOT_STICKY;
    }
    private void runExport() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        ChatExportWriter writer = null;
        ChatExportEngine engine = new ChatExportEngine(options, cancelled, this::progress);
        String state = "failed", error = null;
        try {
            writer = new ChatExportWriter(getContentResolver(), options); resultFolder = writer.directory;
            engine.export(writer);
            state = "complete";
        } catch (InterruptedException e) { state = "cancelled"; }
        catch (Exception e) { state = cancelled.get() ? "cancelled" : "failed"; error = e instanceof ChatExportEngine.ExportError ? e.getMessage() : e.getClass().getSimpleName(); }
        finally {
            Thread.interrupted(); // Permit bounded best-effort closure of a cancelled partial page.
            if (writer != null) {
                try { writer.finish(state, engine.count, error); }
                catch (Exception e) { state = "failed"; }
                writer.close();
            }
            final int label = writer == null ? R.string.JgExportStartFailed : "complete".equals(state)
                    ? writer != null && writer.hasUnavailableMedia() ? R.string.JgExportCompleteMissingMedia : R.string.JgExportComplete
                    : "cancelled".equals(state) ? R.string.JgExportCancelled : R.string.JgExportFailed;
            AndroidUtilities.runOnUIThread(() -> {
                // A timed-out/destroyed service must not replace a newer export's notification.
                if (activeService != this) return;
                stopForeground(true);
                ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE, notice(label, engine.count, false, resultFolder));
                running = false;
                activeService = null;
                stopSelf();
            });
        }
    }
    private void progress(long messages, String phase) {
        if (cancelled.get() || activeService != this) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotice < 1000 && phase.equals(lastPhase)) return;
        lastNotice = now; lastPhase = phase;
        int label = "waiting".equals(phase) ? R.string.JgExportWaiting : R.string.JgExportRunning;
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE, notice(label, messages, true, null));
    }
    private Notification notice(int label, long count, boolean running, Uri folder) {
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.notification)
                .setContentTitle(text(label)).setContentText(text(R.string.JgExportMessages) + ": " + count)
                .setOnlyAlertOnce(true).setOngoing(running).setAutoCancel(!running).setCategory(NotificationCompat.CATEGORY_PROGRESS);
        int immutable = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        if (running) {
            Intent cancel = new Intent(this, ChatExportService.class).setAction("cancel");
            b.setProgress(0, 0, true).addAction(0, text(R.string.Cancel), PendingIntent.getService(this, NOTICE, cancel, PendingIntent.FLAG_UPDATE_CURRENT | immutable));
        } else if (folder != null) {
            Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (open.resolveActivity(getPackageManager()) == null) {
                open = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (Build.VERSION.SDK_INT >= 26) open.putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder);
            }
            PendingIntent action = PendingIntent.getActivity(this, NOTICE, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable);
            b.setContentIntent(action).addAction(0, text(R.string.JgExportOpenFolder), action);
        }
        return b.build();
    }
    private String text(int id) { return LocaleController.getString(id); }
    // Android 15 dataSync timeout: stop promptly, retain completed pages/status.
    @Override public void onTimeout(int startId, int fgsType) {
        cancelled.set(true); if (worker != null) worker.interrupt(); stopForeground(true); stopSelf();
    }
    @Override public void onDestroy() {
        if (activeService == this) activeService = null;
        cancelled.set(true); if (worker != null && worker.isAlive()) worker.interrupt();
        super.onDestroy();
    }
}
