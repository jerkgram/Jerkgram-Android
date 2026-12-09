package org.telegram.messenger;

/** JG: local capabilities, never a replacement for UserConfig.isPremium() or User.premium. */
public final class JgLocalPremium {
    // JG: require a fresh explicit opt-in; legacy enablement must not force a model download.
    public static final String TRANSCRIBE = "Jg_LocalSpeechOfflineOptIn";
    public static final String SPEECH_LANGUAGE = "Jg_LocalSpeechLanguage";
    public static boolean transcribe(int account) {
        return enabled(account) && JgSettingsStore.account(account).getBoolean(TRANSCRIBE, false);
    }
    public static final String OWNER = "Jg_LocalPremiumUser";
    public static final String MASTER = "Jg_LocalPremium";
    public static final String TRANSLATE = "Jg_LocalTranslate";
    public static final String AUTO = "Jg_LocalTranslateAuto";
    public static final String WIFI_MODELS = "Jg_LocalTranslateWifiModels";
    public static final String DOWNLOAD_WIFI = "Jg_DownloadWifiOnly"; // JG: preserve legacy automatic mode.
    public static final String UPLOAD = "Jg_UploadAcceleration";
    public static final String DOWNLOAD = "Jg_LocalDownloadMode";
    public static final String EFFECTS = "Jg_LocalEffects";
    public static final String TARGET = "Jg_LocalTargetLanguage";
    public static final String TINT = "Jg_LocalBackdropTint";
    public static final String APPEARANCE = "Jg_LocalAppearance";
    public static boolean enabled(int account) {
        long user = UserConfig.getInstance(account).getClientUserId();
        return user != 0 && JgSettingsStore.account(account).getLong(OWNER, 0) == user
                && JgSettingsStore.account(account).getBoolean(MASTER, false);
    }
    public static String dialogKey(int account, long did, String option) {
        return "Jg_LocalChat_" + UserConfig.getInstance(account).getClientUserId() + "_" + did + "_" + option;
    }
    public static boolean translate(int account) {
        return enabled(account) && JgSettingsStore.account(account).getBoolean(TRANSLATE, false);
    }
    public static boolean effects(int account) {
        return enabled(account) && JgSettingsStore.account(account).getBoolean(EFFECTS, false);
    }
    public static int downloadMode(int account) {
        // JG: transfer scheduling is independent of cosmetic Local Premium and subscriptions.
        // Preserve existing explicit modes; accelerated is the default for an unset preference.
        int mode = JgSettingsStore.account(account).getInt(DOWNLOAD, 1);
        // JG: 2 remains legacy Wi-Fi-only fast; 3 is explicit Ultra.
        if (mode < 0 || mode > 3) return 0;
        if (JgSettingsStore.account(account).getBoolean(DOWNLOAD_WIFI, mode == 2)
                && !ApplicationLoader.isConnectedToWiFi()) return 0;
        return mode == 2 ? 1 : mode;
    }
    public static int backdropTint(int account) {
        if (account < 0 || !enabled(account) || !JgSettingsStore.account(account).getBoolean(APPEARANCE, false)) return 0;
        switch (JgSettingsStore.account(account).getInt(TINT, 0)) {
            case 1: return 0x183e86ff;
            case 2: return 0x186d45cf;
            case 3: return 0x18e4a335;
            default: return 0;
        }
    }
    private JgLocalPremium() {}
}
