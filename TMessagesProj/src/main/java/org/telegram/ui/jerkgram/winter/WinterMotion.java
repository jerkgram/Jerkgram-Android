package org.telegram.ui.jerkgram.winter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.JgPerformance;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;

// JG: Observers exist only for a visible, enabled effect. No periodic power polling.
final class WinterMotion implements NotificationCenter.NotificationCenterDelegate {
    private final View host;
    private final Runnable changed;
    private final PowerManager power;
    private boolean listening, initialized;
    private boolean active;
    boolean saving, reduced, stopped, hot;
    private final Runnable update = this::refresh;
    private final Utilities.Callback<Boolean> lite = ignored -> hostUpdate();
    private final ContentObserver animations = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refresh(); }
    };
    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refresh(); }
    };
    private Object thermal;

    WinterMotion(View host, Runnable changed) {
        this.host = host;
        this.changed = changed;
        power = (PowerManager) host.getContext().getSystemService(Context.POWER_SERVICE);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.jgAppearanceChanged) refresh();
    }

    private void hostUpdate() {
        if (listening) host.post(update);
    }

    boolean running() {
        return listening;
    }

    void setActive(boolean value) {
        active = value;
        visibilityChanged();
    }

    void visibilityChanged() {
        boolean visible = active && host.isAttachedToWindow() && host.isShown()
                && host.getWindowVisibility() == View.VISIBLE;
        if (visible == listening) return;
        if (!visible) {
            detach();
            return;
        }
        listening = true;
        Context context = host.getContext();
        context.getContentResolver().registerContentObserver(Settings.Global.getUriFor(
                Settings.Global.ANIMATOR_DURATION_SCALE), false, animations);
        context.registerReceiver(battery, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        LiteMode.addOnPowerSaverAppliedListener(lite);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.jgAppearanceChanged);
        if (Build.VERSION.SDK_INT >= 29 && power != null) {
            try {
                thermal = Thermal.listen(power, this::refresh);
            } catch (RuntimeException unavailable) {
                FileLog.e(unavailable);
            }
        }
        refresh();
    }

    void detach() {
        if (!listening) return;
        listening = initialized = false;
        host.removeCallbacks(update);
        host.getContext().getContentResolver().unregisterContentObserver(animations);
        host.getContext().unregisterReceiver(battery);
        LiteMode.removeOnPowerSaverAppliedListener(lite);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.jgAppearanceChanged);
        if (Build.VERSION.SDK_INT >= 29 && thermal != null) {
            try {
                Thermal.remove(power, thermal);
            } catch (RuntimeException unavailable) {
                FileLog.e(unavailable);
            }
            thermal = null;
        }
        changed.run();
    }

    private void refresh() {
        if (!listening) return;
        float scale = Settings.Global.getFloat(host.getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        boolean stop = scale <= 0 || JgPerformance.tier() == JgPerformance.EMERGENCY;
        boolean reduce = scale < 1;
        boolean save = (power != null && power.isPowerSaveMode()) || LiteMode.isPowerSaverApplied();
        boolean severe = false;
        if (Build.VERSION.SDK_INT >= 29 && power != null) {
            try {
                severe = power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE;
            } catch (RuntimeException unavailable) {
                FileLog.e(unavailable);
            }
        }
        if (initialized && stopped == stop && reduced == reduce && saving == save && hot == severe) return;
        initialized = true;
        stopped = stop;
        reduced = reduce;
        saving = save;
        hot = severe;
        changed.run();
    }

    @android.annotation.TargetApi(29)
    private static class Thermal {
        static Object listen(PowerManager manager, Runnable callback) {
            PowerManager.OnThermalStatusChangedListener listener = status -> callback.run();
            manager.addThermalStatusListener(listener);
            return listener;
        }

        static void remove(PowerManager manager, Object listener) {
            manager.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener) listener);
        }
    }
}
