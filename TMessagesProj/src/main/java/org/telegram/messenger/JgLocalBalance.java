package org.telegram.messenger;

import java.math.BigDecimal;
import org.telegram.tgnet.tl.TL_stars;

// JG: presentation boundary only. Never call from payment or wallet authorization code.
public final class JgLocalBalance {
    private JgLocalBalance() {}
    private static String key(long peer, boolean gram, String field) {
        return "jerkgram.account." + peer + ".setting.jerkgram." + (gram ? "Gram" : "Stars") + ".LocalBalance." + field;
    }
    public static boolean enabled(int account, boolean gram) {
        long peer = UserConfig.getInstance(account).getClientUserId();
        return peer != 0 && JgSettingsStore.account(account).getBoolean(key(peer, gram, "Enabled"), false);
    }
    public static String saved(int account, boolean gram) {
        long peer = UserConfig.getInstance(account).getClientUserId();
        String value = JgBalanceAmount.parse(JgSettingsStore.account(account).getString(key(peer, gram, "Amount"), "0"), gram);
        return value == null ? "0" : value;
    }
    public static void commit(int account, long owner, boolean gram, boolean enabled, String valid) {
        if (owner == 0 || owner != UserConfig.getInstance(account).getClientUserId()) return;
        String parsed = JgBalanceAmount.parse(valid, gram);
        if (parsed == null) return;
        if (enabled(account, gram) == enabled && saved(account, gram).equals(parsed)) return;
        JgSettingsStore.account(account).setLocalBalance(key(owner, gram, "Enabled"), enabled, key(owner, gram, "Amount"), parsed);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.jgLocalBalanceChanged);
    }
    public static TL_stars.StarsAmount stars(int account, TL_stars.StarsAmount real) {
        if (!enabled(account, false)) return real;
        BigDecimal n = new BigDecimal(saved(account, false));
        TL_stars.TL_starsAmount visual = new TL_stars.TL_starsAmount();
        visual.amount = n.longValue();
        visual.nanos = n.remainder(BigDecimal.ONE).movePointRight(9).intValueExact();
        return visual;
    }
    public static long gram(int account, long real) {
        return enabled(account, true) ? JgBalanceAmount.nano(saved(account, true)) : real;
    }
}
