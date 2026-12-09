package org.telegram.messenger;

// JG: server timestamps remain seconds since epoch; presentation uses Telegram's
// locale, time zone and 12/24-hour preference. No inferred receipt/deletion time.
public final class JgMessageTime {
    private JgMessageTime() {}

    public static boolean showsSeconds(int account) {
        return JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.MESSAGE_SECONDS, false);
    }

    public static String time(int account, long seconds) {
        if (seconds <= 0) return LocaleController.getString(R.string.JgTimestampUnavailable);
        LocaleController locale = LocaleController.getInstance();
        return (showsSeconds(account)
                ? locale.getFormatterDayWithSeconds() : locale.getFormatterDay()).format(seconds * 1000L);
    }

    public static String details(int account, int seconds) {
        if (seconds <= 0) return LocaleController.getString(R.string.JgTimestampUnavailable);
        LocaleController locale = LocaleController.getInstance();
        boolean precise = JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.EXTENDED_TIMESTAMPS, false);
        return LocaleController.formatDateChat(seconds) + " " + (precise
                ? locale.getFormatterDayWithSeconds().format(seconds * 1000L) : time(account, seconds));
    }
}
