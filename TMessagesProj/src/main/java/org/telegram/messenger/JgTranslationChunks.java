package org.telegram.messenger;

import java.util.ArrayList;
import java.util.TreeSet;

/** JG: UTF-16 boundaries shared with Telegram entity offsets; no Android or network work. */
public final class JgTranslationChunks {
    public static ArrayList<Integer> boundaries(String text, int[] entityBoundaries) {
        TreeSet<Integer> cuts = new TreeSet<>();
        cuts.add(0); cuts.add(text.length());
        for (int offset : entityBoundaries) {
            if (offset >= 0 && offset <= text.length() && !splitsSurrogate(text, offset)) cuts.add(offset);
        }
        for (int at = 0; at < text.length();) {
            int end = Math.min(text.length(), at + 1000);
            if (splitsSurrogate(text, end)) end--;
            if (end < text.length()) {
                int space = text.lastIndexOf(' ', end);
                if (space > at + 500) end = space + 1;
            }
            cuts.add(end); at = end;
        }
        // Paragraph breaks are retained verbatim by the engine.
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') { cuts.add(i); cuts.add(i + 1); }
        return new ArrayList<>(cuts);
    }
    private static boolean splitsSurrogate(String text, int at) {
        return at > 0 && at < text.length() && Character.isHighSurrogate(text.charAt(at - 1))
                && Character.isLowSurrogate(text.charAt(at));
    }
    private JgTranslationChunks() {}
}
