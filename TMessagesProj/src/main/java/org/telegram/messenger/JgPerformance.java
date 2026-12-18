package org.telegram.messenger;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;

import org.telegram.ui.jerkgram.JgAppearance;

// Memory pressure can lower the active tier without changing the saved preference.
public final class JgPerformance {
    public static final int AUTO = 0, HIGH = 1, BALANCED = 2, LOW = 3, EMERGENCY = 4;
    private static final String KEY = "jg_performance_mode";
    private static final long MIB = 1024 * 1024;
    private static volatile int tier = LOW;
    private static int selected = -1;
    private static int baseline = LOW, measured = HIGH, pressure = HIGH;
    private static boolean sampling;
    private static long pressureUntil, lastSample;
    private static int pressureGeneration;

    private JgPerformance() {}

    public static int tier() { return tier; }
    public static int downsample() { return tier == HIGH ? 4 : tier == BALANCED ? 6 : 8; }
    public static boolean animated() { return tier <= BALANCED; }

    public static int selection() {
        if (selected < 0) {
            int value = JgSettingsStore.global().getInt(KEY, AUTO);
            selected = value >= AUTO && value <= EMERGENCY ? value : AUTO;
        }
        return selected;
    }

    public static void select(int value) {
        if (value < AUTO || value > EMERGENCY || selection() == value) return;
        JgSettingsStore.global().setInt(KEY, value);
        selected = value;
        measured = HIGH;
        apply();
    }

    private static void apply() {
        int requested = selection() == AUTO ? Math.max(baseline, measured) : selected;
        int next = Math.max(requested, pressure);
        if (next == tier) return;
        tier = next;
        JgGhostMediaCache.trim();
        JgAppearance.changed();
    }

    public static void trim(int level) {
        boolean hidden = level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN;
        boolean critical = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                || level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE;
        if (!hidden && !critical && level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return;
        if (!hidden) {
            pressureGeneration++;
            pressureUntil = SystemClock.uptimeMillis() + 30000;
            pressure = Math.max(pressure, critical ? EMERGENCY : LOW);
            apply();
        }
        JgFiltering.trimCaches();
        JgGhostMediaCache.releaseMemory();
        ImageLoader.trimInactive(critical);
    }

    private static void sampleMemory() {
        if (sampling) return;
        sampling = true;
        lastSample = SystemClock.uptimeMillis();
        int generation = pressureGeneration;
        Utilities.globalQueue.postRunnable(() -> {
            int device = LOW, signal = HIGH;
            try {
                ActivityManager manager = (ActivityManager) ApplicationLoader.applicationContext
                        .getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                manager.getMemoryInfo(info);
                Runtime runtime = Runtime.getRuntime();
                long heap = runtime.maxMemory();
                long free = heap - runtime.totalMemory() + runtime.freeMemory();
                long ram = info.totalMem / MIB;
                int cores = runtime.availableProcessors();
                if (!manager.isLowRamDevice() && ram >= 3600 && heap >= 160 * MIB
                        && cores >= 4 && Build.VERSION.SDK_INT >= 29) {
                    device = ram >= 5600 && heap >= 256 * MIB && cores >= 6
                            && Build.VERSION.SDK_INT >= 33 ? HIGH : BALANCED;
                }
                if (info.lowMemory || info.availMem <= info.threshold || free < heap / 16) {
                    signal = EMERGENCY;
                } else if (info.availMem < info.threshold * 2 || free < heap / 6) {
                    signal = LOW;
                }
            } catch (RuntimeException error) {
                FileLog.e(error);
            }
            int result = device, memory = signal;
            AndroidUtilities.runOnUIThread(() -> {
                sampling = false;
                baseline = result;
                if (generation == pressureGeneration && (memory > pressure
                        || SystemClock.uptimeMillis() >= pressureUntil)) {
                    if (memory > pressure) {
                        JgFiltering.trimCaches();
                        JgGhostMediaCache.releaseMemory();
                        ImageLoader.trimInactive(memory == EMERGENCY);
                    }
                    pressure = memory;
                    if (memory > HIGH) pressureUntil = SystemClock.uptimeMillis() + 30000;
                }
                apply();
            });
        });
    }

    public static final class Monitor {
        private Frames frames;
        private Runnable pending;
        private int generation;
        public void resume(Window window) {
            sampleMemory();
            if (Build.VERSION.SDK_INT >= 24 && frames == null && pending == null) {
                int token = ++generation;
                pending = () -> {
                    if (token != generation || pending == null) return;
                    pending = null;
                    if (!window.getDecorView().isHardwareAccelerated()) return;
                    frames = new Frames();
                    frames.attach(window);
                };
                window.getDecorView().post(pending);
            }
        }
        public void pause(Window window) {
            generation++;
            if (pending != null) {
                window.getDecorView().removeCallbacks(pending);
                pending = null;
            }
            if (Build.VERSION.SDK_INT >= 24 && frames != null) {
                frames.detach(window);
                frames = null;
            }
        }
    }

    @android.annotation.TargetApi(24)
    private static final class Frames implements Window.OnFrameMetricsAvailableListener {
        private int count, slow, badWindows, goodWindows;
        private boolean attached;

        void attach(Window window) {
            try {
                window.addOnFrameMetricsAvailableListener(this, ApplicationLoader.applicationHandler);
                attached = true;
            } catch (IllegalStateException | IllegalArgumentException error) {
                FileLog.e(error);
            }
        }

        void detach(Window window) {
            if (!attached) return;
            attached = false;
            try {
                window.removeOnFrameMetricsAvailableListener(this);
            } catch (IllegalStateException | IllegalArgumentException error) {
                FileLog.e(error);
            }
        }

        @Override public void onFrameMetricsAvailable(Window window, FrameMetrics metrics, int dropped) {
            if (!attached || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
            long duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
            if (duration <= 0) return;
            if (duration > 1500000000L / Math.max(30f, AndroidUtilities.screenRefreshRate)) slow++;
            if (++count < 90) return;
            if (SystemClock.uptimeMillis() - lastSample >= 30000) sampleMemory();
            badWindows = slow >= 18 ? Math.min(2, badWindows + 1) : 0;
            goodWindows = slow <= 3 ? Math.min(6, goodWindows + 1) : 0;
            count = slow = 0;
            if (selection() != AUTO || pressure > HIGH) {
                badWindows = goodWindows = 0;
            } else if (badWindows >= 2 && tier < LOW) {
                measured = tier + 1;
                badWindows = 0;
                apply();
            } else if (goodWindows >= 6 && measured > HIGH) {
                measured--;
                goodWindows = 0;
                apply();
            }
        }
    }
}
