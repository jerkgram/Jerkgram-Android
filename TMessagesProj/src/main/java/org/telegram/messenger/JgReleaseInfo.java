package org.telegram.messenger;

import android.content.pm.PackageInfo;
import android.os.Build;

public class JgReleaseInfo {

    // JG: OWNER APPROVAL REQUIRED (canonical version) — канонической версии Jerkgram
    // не существует; временная версия до решения владельца
    // JG: distinguish this Ghost test build in About without changing Telegram/package identity.
    public static final String JERKGRAM_VERSION = "0.1.0-dev-ghost.1";

    // JG: OWNER APPROVAL REQUIRED (release policy) — номер сборки Jerkgram временный
    public static final int JERKGRAM_BUILD = 2;

    public static String jerkgramVersion() {
        return JERKGRAM_VERSION;
    }

    public static int jerkgramBuild() {
        return JERKGRAM_BUILD;
    }

    public static String telegramVersion() {
        // JG: report the current source version even with an older private configuration.
        return BuildConfig.BUILD_VERSION_STRING;
    }

    public static String androidVersionName() {
        PackageInfo info = getPackageInfo();
        return info != null ? info.versionName : "unknown";
    }

    public static long androidVersionCode() {
        PackageInfo info = getPackageInfo();
        if (info == null) {
            return 0;
        }
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static PackageInfo getPackageInfo() {
        try {
            return ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
        } catch (Exception e) {
            return null;
        }
    }
}
