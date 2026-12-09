package org.telegram.messenger;

import android.content.Context;

/** JG: persisted capacity shared by all per-account arrays, independent of Premium. */
public final class JgAccountSlots {
    private JgAccountSlots() {}

    static int capacity() {
        return Math.max(5, ApplicationLoader.applicationContext
                .getSharedPreferences("jg_account_slots", Context.MODE_PRIVATE).getInt("capacity", 5));
    }

    public static boolean expandAfterRestart() {
        // Do not grow repeatedly when the restart prompt is opened more than once.
        if (UserConfig.MAX_ACCOUNT_COUNT == Integer.MAX_VALUE) return false;
        int next = UserConfig.MAX_ACCOUNT_COUNT + 1;
        return ApplicationLoader.applicationContext
                .getSharedPreferences("jg_account_slots", Context.MODE_PRIVATE)
                .edit().putInt("capacity", Math.max(capacity(), next)).commit();
    }
}
