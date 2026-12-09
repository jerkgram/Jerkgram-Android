package org.telegram.ui.jerkgram;

import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.NotificationCenter;

// JG: global theme policy cached once, with no preferences access in rendering.
// Video-avatar playback remains a separate per-account setting.
public final class JgAppearance {
    private static volatile boolean enabled = JgSettingsStore.global().getBoolean(JgSettingsStore.Keys.GLASS_INTERFACE, true);
    private static volatile int transparency = clamp(JgSettingsStore.global().getInt(JgSettingsStore.Keys.GLASS_TRANSPARENCY, 70));

    private static int clamp(int value) { return Math.max(0, Math.min(90, value)); }
    public static boolean enabled() { return enabled; }
    public static int transparency() { return transparency; }
    public static int panelAlpha() { return enabled ? Math.round(255 * (100 - transparency) / 100f) : 255; }

    public static void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        JgSettingsStore.global().setBoolean(JgSettingsStore.Keys.GLASS_INTERFACE, value);
        changed();
    }

    public static void setTransparency(int value) {
        value = clamp(value);
        if (transparency == value) return;
        transparency = value;
        JgSettingsStore.global().setInt(JgSettingsStore.Keys.GLASS_TRANSPARENCY, value);
        changed();
    }

    private static void changed() {
        JgGlass.refreshColors();
        JgSettingsSurface.refreshPanels();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgAppearanceChanged);
    }

    private JgAppearance() {}
}
