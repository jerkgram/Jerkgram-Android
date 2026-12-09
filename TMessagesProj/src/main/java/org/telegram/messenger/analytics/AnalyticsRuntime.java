package org.telegram.messenger.analytics;

import android.app.Activity;
import android.app.Application;
import android.content.pm.PackageInfo;
import android.os.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

// JG: one application lifecycle, one serial IO worker, installation-wide analytics preference.
public final class AnalyticsRuntime implements Application.ActivityLifecycleCallbacks {
    private static volatile AnalyticsRuntime instance;
    private final Application app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "JG-Analytics"); thread.setPriority(Thread.MIN_PRIORITY); return thread;
    });
    private final AnalyticsVisibility visibility = new AnalyticsVisibility();
    private final Random random = new Random();
    private volatile boolean consent, ready, foreground;
    private volatile long generation;
    private volatile AnalyticsTransport transport;
    private AnalyticsQueue queue;
    private AnalyticsSession session;
    private AnalyticsTransport.Metadata metadata;
    private ScheduledFuture<?> upload, engagement;

    public static synchronized void initialize(Application app) {
        if (instance == null) instance = new AnalyticsRuntime(app);
    }
    public static boolean isConsented() { return instance != null && instance.consent; }
    public static boolean isReady() { return instance != null && instance.ready; }
    public static boolean available() { return AnalyticsConfig.ENABLED && AnalyticsConfig.productionAllowed(); }
    private boolean allowed() { return ready && consent && available(); }
    private static File directory(Application app) { return new File(app.getNoBackupFilesDir(), "jg_analytics_v3"); }
    private AnalyticsRuntime(Application app) {
        this.app = app;
        AnalyticsDiagnostics.installDebug();
        AnalyticsDiagnostics.emit("startup", "feature=" + AnalyticsConfig.ENABLED + " productionTransport=" + AnalyticsConfig.productionAllowed());
        worker.setRemoveOnCancelPolicy(true); worker.setKeepAliveTime(30, TimeUnit.SECONDS); worker.allowCoreThreadTimeOut(true);
        app.registerActivityLifecycleCallbacks(this);
        worker.execute(() -> {
            try {
                PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
                // Fresh only when PackageManager proves this is the original install and no
                // existing Telegram preferences/databases predate this analytics startup.
                File data = new File(app.getApplicationInfo().dataDir);
                boolean legacy = new File(data, "shared_prefs").exists() || new File(data, "databases").exists();
                boolean fresh = info.firstInstallTime > 0 && info.firstInstallTime == info.lastUpdateTime && !legacy;
                boolean available = available();
                File journalDir = directory(app);
                if (!available && !journalDir.exists()) return;
                queue = new AnalyticsQueue(journalDir, fresh, available && AnalyticsConfig.DEFAULT_ENABLED);
                if (!available) {
                    // JG: clear pending telemetry while the feature is off, preserving the saved choice.
                    queue.clear();
                    return;
                }
                consent = queue.consent;
                String os = cleanVersion(Build.VERSION.RELEASE);
                int major;
                try { major = Integer.parseInt(os.split("\\.")[0]); } catch (NumberFormatException e) { throw new IllegalStateException("Unsupported Android release"); }
                android.content.res.Configuration system = android.content.res.Resources.getSystem().getConfiguration();
                Locale locale = Build.VERSION.SDK_INT >= 24 ? system.getLocales().get(0) : system.locale;
                metadata = new AnalyticsTransport.Metadata(cleanVersion(info.versionName),
                        Long.toString(Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode),
                        os, major, locale.getCountry(), Build.MANUFACTURER + " " + Build.MODEL);
                session = new AnalyticsSession(queue); ready = true;
                AnalyticsDiagnostics.emit("ready", "consent=" + consent + " fresh=" + queue.fresh + " queue=" + queue.size());
            } catch (Exception e) { ready = false; AnalyticsDiagnostics.error("initialization.failed", e); }
        });
    }
    private static String cleanVersion(String value) {
        if (value == null) throw new IllegalArgumentException("Missing version");
        String result = value.replaceAll("[^0-9A-Za-z._+\\-]", "_");
        return result.substring(0, Math.min(32, result.length()));
    }
    public static void setConsent(boolean value) { setConsent(value, null); }
    public static void setConsent(boolean value, Runnable completion) {
        AnalyticsRuntime r = instance;
        if (r == null || !r.ready || (value && !available())) return;
        // Immediate volatile gate + cancellation before any queued persistence work.
        r.consent = false;
        long token = ++r.generation;
        AnalyticsTransport active = r.transport;
        if (active != null) active.cancel();
        r.worker.execute(() -> {
            try {
                r.cancelTimers(); r.queue.consent(value);
                r.session = new AnalyticsSession(r.queue);
                if (token != r.generation) return;
                r.consent = value;
                AnalyticsDiagnostics.emit("consent", "enabled=" + value);
                if (value && r.foreground) r.startForeground(SystemClock.elapsedRealtime());
            } catch (Exception e) { r.ready = false; AnalyticsDiagnostics.error("consent.failed", e); }
            finally { if (completion != null) r.main.post(completion); }
        });
    }
    public static void disable(Application app) { setConsent(false); }
    private void record(AnalyticsQueue.Name name) {
        if (!allowed()) return;
        try { queue.enqueue(name, System.currentTimeMillis()); }
        catch (Exception e) { ready = false; AnalyticsDiagnostics.error("enqueue.failed", e); }
    }
    private void cancelTimers() {
        if (upload != null) upload.cancel(false);
        if (engagement != null) engagement.cancel(false);
    }
    private void scheduleUpload() {
        if (!allowed() || !foreground || queue.failures() >= 5) return;
        try { queue.prune(System.currentTimeMillis()); } catch (Exception e) { ready = false; return; }
        List<AnalyticsQueue.Event> batch = queue.batch();
        if (batch.isEmpty()) return;
        if (upload != null) upload.cancel(false);
        long due = Math.max(batch.get(0).occurredAt + 60_000, queue.nextAttempt());
        long delay = Math.max(2_000, due - System.currentTimeMillis());
        AnalyticsDiagnostics.emit("upload.scheduled", "delayMs=" + delay + " queue=" + queue.size());
        upload = worker.schedule(this::send, delay, TimeUnit.MILLISECONDS);
    }
    private void send() {
        if (!allowed() || !foreground) return;
        long token = generation;
        try {
            AnalyticsTransport request = new AnalyticsTransport(AnalyticsConfig.ENDPOINT);
            transport = request;
            // Recheck after publishing the cancellable request to close OFF/BG races.
            if (!allowed() || !foreground || token != generation) { request.cancel(); return; }
            AnalyticsDelivery.send(queue, metadata, request, session, System.currentTimeMillis(), random,
                    () -> allowed() && foreground && token == generation);
        } catch (Exception e) { ready = false; AnalyticsDiagnostics.error("delivery.failed", e); }
        finally { transport = null; }
        scheduleUpload();
    }
    private void startForeground(long elapsed) {
        if (!allowed() || !foreground) return;
        try {
            queue.resumeRetry(System.currentTimeMillis());
            record(AnalyticsQueue.Name.install_registered);
            session.foreground(elapsed, this::record);
            long deadline = session.engagementDeadline();
            if (deadline >= 0) engagement = worker.schedule(() -> {
                if (!allowed() || !foreground) return;
                try { session.engagement(SystemClock.elapsedRealtime(), this::record); scheduleUpload(); }
                catch (Exception e) { ready = false; AnalyticsDiagnostics.error("session.failed", e); }
            }, Math.max(0, deadline - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
            scheduleUpload();
        } catch (Exception e) { ready = false; AnalyticsDiagnostics.error("foreground.failed", e); }
    }
    private final Runnable background = () -> {
        if (!visibility.settleBackground()) return;
        foreground = false; generation++;
        AnalyticsTransport active = transport; if (active != null) active.cancel();
        long elapsed = SystemClock.elapsedRealtime();
        AnalyticsDiagnostics.emit("lifecycle", "background");
        worker.execute(() -> {
            cancelTimers();
            if (allowed()) try { session.background(elapsed, this::record); }
            catch (Exception e) { ready = false; AnalyticsDiagnostics.error("background.failed", e); }
        });
    };
    public void onActivityStarted(Activity activity) {
        main.removeCallbacks(background);
        if (!visibility.start()) return;
        foreground = true;
        long elapsed = SystemClock.elapsedRealtime();
        AnalyticsDiagnostics.emit("lifecycle", "foreground");
        worker.execute(() -> startForeground(elapsed));
    }
    public void onActivityStopped(Activity activity) { if (visibility.stop(activity.isChangingConfigurations())) main.postDelayed(background, 700); }
    public void onActivityCreated(Activity a, Bundle b) {}
    public void onActivityResumed(Activity a) {}
    public void onActivityPaused(Activity a) {}
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    public void onActivityDestroyed(Activity a) {}
}
