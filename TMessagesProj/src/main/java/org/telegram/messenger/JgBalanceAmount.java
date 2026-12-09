package org.telegram.messenger;

import java.math.BigDecimal;

// JG: exact, display-only amounts. No dependency on financial engines or Android.
public final class JgBalanceAmount {
    private JgBalanceAmount() {}
    public static String normalize(String input) {
        return input == null ? "" : input.replace(" ", "").replace("\u00a0", "").replace("\u202f", "").replace(',', '.');
    }
    public static String parse(String input, boolean gram) {
        String s = normalize(input);
        if (s.length() > 20 || !s.matches("[0-9]*([.][0-9]{1,9})?") || s.isEmpty()) return null;
        try {
            BigDecimal n = new BigDecimal(s);
            if (gram) n.movePointRight(9).longValueExact();
            else n.toBigInteger().longValueExact();
            return n.stripTrailingZeros().toPlainString();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }
    public static String add(String valid, long increment, boolean gram) {
        String value = new BigDecimal(valid).add(BigDecimal.valueOf(increment)).toPlainString();
        String parsed = parse(value, gram);
        return parsed == null ? valid : parsed;
    }
    public static long nano(String valid) {
        return new BigDecimal(valid).movePointRight(9).longValueExact();
    }
}
