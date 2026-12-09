package org.telegram.messenger;

import android.util.Log;

public class JgLog {

    // JG: локальное логирование Jerkgram (тег "Jerkgram"). Ноль telemetry:
    // только android.util.Log в локальный logcat, ничего не отправляется наружу.
    private static final String TAG = "Jerkgram";

    public static boolean isVerboseEnabled() {
        return JgSettingsStore.global().getBoolean(JgSettingsStore.Keys.VERBOSE_LOGGING, false);
    }

    public static void d(String message) {
        if (isVerboseEnabled()) {
            Log.d(TAG, message);
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d(message);
            }
        }
    }

    public static void i(String message) {
        Log.i(TAG, message);
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d(message);
        }
    }

    public static void w(String message) {
        if (isVerboseEnabled()) {
            Log.w(TAG, message);
            if (BuildVars.LOGS_ENABLED) {
                FileLog.w(message);
            }
        }
    }

    public static void e(String message) {
        Log.e(TAG, message);
        if (BuildVars.LOGS_ENABLED) {
            FileLog.e(message);
        }
    }
    
    // JG: безусловный лог — всегда в logcat И в буфер FileLog (тег tmessages),
    // чтобы владелец видел его в "отправить логи" без verbose-переключателя.
    public static void force(String message) {
        Log.i(TAG, message);
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d(message);
        }
    }
}
