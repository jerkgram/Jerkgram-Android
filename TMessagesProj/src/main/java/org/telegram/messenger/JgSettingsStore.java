package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.HashMap;

public class JgSettingsStore {


    public enum Scope {
        GLOBAL,
        PER_ACCOUNT
    }

    public static final class Keys {
        public static final String VERBOSE_LOGGING = "Jg_VerboseLogging";
        public static final String MESSAGE_SECONDS = "Jg_MessageSeconds";
        public static final String LAST_SEEN_SECONDS = "Jg_LastSeenSeconds";
        public static final String EXTENDED_TIMESTAMPS = "Jg_ExtendedTimestamps";
        public static final String PROFILE_INFO = "Jg_ProfileInfo";
        public static final String ANIMATED_BACKGROUND = "Jg_AnimatedBackground";
        public static final String GLASS_INTERFACE = "Jg_GlassInterface";
        public static final String HIDE_CONTACTS_TAB = "Jg_HideContactsTab";
        public static final String HIDE_NEWS_TAB = "Jg_HideNewsTab";
        public static final String GLASS_TRANSPARENCY = "Jg_GlassTransparency";
        public static final String DELETED_MESSAGES = "Jg_DeletedMessages";
        public static final String DELETED_MESSAGES_IN_CHAT = "Jg_DeletedMessagesInChat";
        public static final String DELETED_MEDIA = "Jg_DeletedMedia";
        public static final String DELETED_AUTO_DOWNLOAD = "Jg_DeletedAutoDownload";
        public static final String DELETED_MEDIA_LIMIT_MB = "Jg_DeletedMediaLimitMb";
        public static final String DELETED_MESSAGES_V2 = "Jg_DeletedMessagesV2";

        public static final String PRELOGIN_GHOST = "Jg_PreloginGhost";
        private static final String GHOST_SEEDED = "Jg_GhostSeeded";
        public static final String READ_GHOST = "Jg_ReadGhost";
        public static final String HIDE_ONLINE = "Jg_HideOnline";
        public static final String HIDE_TYPING = "Jg_HideTyping";
        public static final String HIDE_RECORDING = "Jg_HideRecording";
        public static final String HIDE_UPLOADING = "Jg_HideUploading";
        public static final String HIDE_STICKER_ACTIVITY = "Jg_HideStickerActivity";
        public static final String HIDE_GAME_ACTIVITY = "Jg_HideGameActivity";
        public static final String HIDE_EMOJI_ACTIVITY = "Jg_HideEmojiActivity";
        public static final String DELAYED_SEND = "Jg_DelayedSend";

        public static final String PROTECTED_BYPASS = "Jg_ProtectedBypass";
        public static final String PROTECTED_COPY = "Jg_ProtectedCopy";
        public static final String PROTECTED_SAVE = "Jg_ProtectedSave";
        public static final String PROTECTED_SHARE = "Jg_ProtectedShare";
        public static final String PROTECTED_FORWARD = "Jg_ProtectedForward";
        public static final String PROTECTED_NO_AUTHOR = "Jg_ProtectedNoAuthor";
        public static final String PROTECTED_STORIES = "Jg_ProtectedStories";
        public static final String PROTECTED_CAPTURE = "Jg_ProtectedCapture";
        public static final String RETAIN_EPHEMERAL = "Jg_RetainEphemeral";
        public static final String REOPEN_EPHEMERAL = "Jg_ReopenEphemeral";

        public static String crossPlatformName(String jgKey) {
            return null;
        }
    }

    private static final String GLOBAL_PREFS_NAME = "jerkgram_prefs";
    private static final String ACCOUNT_PREFS_PREFIX = "jerkgram_prefs_account_";

    private static final Object instancesLock = new Object();
    private static volatile JgSettingsStore globalInstance;
    private static final java.util.concurrent.atomic.AtomicReferenceArray<JgSettingsStore> accountInstances =
            new java.util.concurrent.atomic.AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);

    private final Scope scope;
    private final int account; // -1 for GLOBAL
    private final String prefsName;
    private final HashMap<String, Object> cache = new HashMap<>();
    private SharedPreferences prefs;

    private JgSettingsStore(Scope scope, int account, String prefsName) {
        this.scope = scope;
        this.account = account;
        this.prefsName = prefsName;
        synchronized (cache) {
            cache.putAll(getPrefs().getAll());
        }
    }

    public static JgSettingsStore global() {
        JgSettingsStore instance = globalInstance;
        if (instance == null) {
            synchronized (instancesLock) {
                if (globalInstance == null) {
                    globalInstance = new JgSettingsStore(Scope.GLOBAL, -1, GLOBAL_PREFS_NAME);
                }
                instance = globalInstance;
            }
        }
        return instance;
    }

    public static JgSettingsStore account(int accountNum) {
        if (accountNum < 0 || accountNum >= UserConfig.MAX_ACCOUNT_COUNT) {
            throw new IllegalArgumentException("JG: invalid account number " + accountNum);
        }
        JgSettingsStore instance = accountInstances.get(accountNum);
        if (instance == null) {
            synchronized (instancesLock) {
                if (accountInstances.get(accountNum) == null) {
                    accountInstances.set(accountNum, new JgSettingsStore(Scope.PER_ACCOUNT, accountNum, ACCOUNT_PREFS_PREFIX + accountNum));
                }
                instance = accountInstances.get(accountNum);
            }
        }
        return instance;
    }

    public static JgSettingsStore currentAccount() {
        return account(UserConfig.selectedAccount);
    }

    public static boolean deletedMessagesEnabled(int account) {
        return account(account).getBoolean(Keys.DELETED_MESSAGES_V2, true);
    }

    public static boolean deletedMessagesInChat(int account) {
        return account(account).getBoolean(Keys.DELETED_MESSAGES_IN_CHAT, true);
    }

    public static boolean ghostEnabled(int account, String key) {
        if (JgGhostMode.isBotSession(account)) return false;
        return account(account).getBoolean(key, false);
    }

    public void seedGhostForNewAccount() {
        if (scope != Scope.PER_ACCOUNT) throw new IllegalStateException("JG: account scope required");
        boolean bootstrap = global().getBoolean(Keys.PRELOGIN_GHOST, false);
        synchronized (cache) {
            if (Boolean.TRUE.equals(cache.get(Keys.GHOST_SEEDED))) return;
            SharedPreferences.Editor editor = getPrefs().edit();
            for (String key : JgGhostMode.SETTING_KEYS) {
                if (!cache.containsKey(key)) {
                    cache.put(key, bootstrap);
                    editor.putBoolean(key, bootstrap);
                }
            }
            cache.put(Keys.GHOST_SEEDED, true);
            editor.putBoolean(Keys.GHOST_SEEDED, true).apply();
        }
    }

    public void clearGhostSettings() {
        SharedPreferences.Editor editor = getPrefs().edit();
        synchronized (cache) {
            cache.remove(Keys.GHOST_SEEDED);
            editor.remove(Keys.GHOST_SEEDED);
            for (String key : JgGhostMode.SETTING_KEYS) {
                cache.remove(key);
                editor.remove(key);
            }
        }
        editor.apply();
    }

    public static void warmUp() {
        global();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            account(a);
        }
    }

    public Scope getScope() {
        return scope;
    }

    public int getAccount() {
        return account;
    }

    public String getPrefsName() {
        return prefsName;
    }

    public File getPersistFile() {
        return new File(ApplicationLoader.applicationContext.getApplicationInfo().dataDir + "/shared_prefs/" + prefsName + ".xml");
    }

    public boolean getBoolean(String key, boolean def) {
        synchronized (cache) {
            Object v = cache.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }
    }

    public int getInt(String key, int def) {
        synchronized (cache) {
            Object v = cache.get(key);
            return v instanceof Integer ? (Integer) v : def;
        }
    }

    public long getLong(String key, long def) {
        synchronized (cache) {
            Object v = cache.get(key);
            return v instanceof Long ? (Long) v : def;
        }
    }

    public String getString(String key, String def) {
        synchronized (cache) {
            Object v = cache.get(key);
            return v instanceof String ? (String) v : def;
        }
    }

    public void setBoolean(String key, boolean value) {
        synchronized (cache) {
            cache.put(key, value);
        }
        getPrefs().edit().putBoolean(key, value).apply();
        if (scope == Scope.PER_ACCOUNT && (Keys.DELETED_MESSAGES_V2.equals(key) || Keys.DELETED_MEDIA.equals(key) || Keys.DELETED_AUTO_DOWNLOAD.equals(key)) && !value) {
            JgDeletedMediaDownload.stop(account);
        }
    }

    public void setInt(String key, int value) {
        synchronized (cache) {
            cache.put(key, value);
        }
        getPrefs().edit().putInt(key, value).apply();
    }

    public void setLong(String key, long value) {
        synchronized (cache) {
            cache.put(key, value);
        }
        getPrefs().edit().putLong(key, value).apply();
    }

    public void setString(String key, String value) {
        synchronized (cache) {
            cache.put(key, value);
        }
        getPrefs().edit().putString(key, value).apply();
    }

    public void setLocalBalance(String enabledKey, boolean enabled, String amountKey, String amount) {
        synchronized (cache) {
            cache.put(enabledKey, enabled);
            cache.put(amountKey, amount);
            getPrefs().edit().putBoolean(enabledKey, enabled).putString(amountKey, amount).apply();
        }
    }

    private SharedPreferences getPrefs() {
        if (prefs == null) {
            prefs = ApplicationLoader.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE);
        }
        return prefs;
    }
}
