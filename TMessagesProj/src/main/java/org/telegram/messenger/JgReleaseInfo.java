package org.telegram.messenger;

import android.content.pm.PackageInfo;
import android.os.Build;

public class JgReleaseInfo {

    public static final String JERKGRAM_VERSION = "1.0.0 Stable";

    public static final int JERKGRAM_BUILD = 3;

    public static String jerkgramVersion() {
        return JERKGRAM_VERSION;
    }

    public static int jerkgramBuild() {
        return JERKGRAM_BUILD;
    }

    public static String telegramVersion() {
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
