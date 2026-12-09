package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;
import java.util.ArrayList;
import java.util.HashMap;

/** JG: apply translations to a detached TL owner, preserving UTF-16 entities and literal tokens. */
public final class JgTranslationLayout {
    public interface Translator { String translate(String text) throws Exception; }
    public static TLRPC.TL_textWithEntities apply(TLRPC.TL_textWithEntities source, Translator translator) throws Exception {
            int[] boundaries = new int[source.entities.size() * 2];
            for (int i = 0; i < source.entities.size(); i++) {
                boundaries[i * 2] = source.entities.get(i).offset;
                boundaries[i * 2 + 1] = source.entities.get(i).offset + source.entities.get(i).length;
            }
            ArrayList<Integer> cuts = JgTranslationChunks.boundaries(source.text, boundaries);
            if (cuts.size() > 1024) return null;
            HashMap<Integer, Integer> offsets = new HashMap<>();
            StringBuilder text = new StringBuilder();
            for (int i = 0; i + 1 < cuts.size(); i++) {
                int start = cuts.get(i), end = cuts.get(i + 1);
                offsets.put(start, text.length());
                String part = source.text.substring(start, end);
                boolean literal = part.trim().isEmpty();
                for (TLRPC.MessageEntity entity : source.entities) {
                    if (entity.offset <= start && entity.offset + entity.length >= end && literal(entity)) literal = true;
                }
                if (literal) text.append(part);
                else {
                    int leading = 0, trailing = part.length();
                    while (leading < trailing && Character.isWhitespace(part.charAt(leading))) leading++;
                    while (trailing > leading && Character.isWhitespace(part.charAt(trailing - 1))) trailing--;
                    text.append(part, 0, leading);
                    String translated = translator.translate(part.substring(leading, trailing));
                    if (translated == null || translated.isEmpty()) throw new IllegalStateException("Missing local translation");
                    if (text.length() + translated.length() > 131072) throw new IllegalStateException("Local translation too large");
                    text.append(translated);
                    text.append(part, trailing, part.length());
                }
            }
            offsets.put(source.text.length(), text.length());
            TLRPC.TL_textWithEntities result = new TLRPC.TL_textWithEntities(); result.text = text.toString();
            for (TLRPC.MessageEntity entity : source.entities) {
                Integer start = offsets.get(entity.offset), end = offsets.get(entity.offset + entity.length);
                if (start != null && end != null && end > start) {
                    entity.offset = start; entity.length = end - start; result.entities.add(entity);
                }
            }
            return result;
    }
    public static boolean hasTranslatableText(TLRPC.TL_textWithEntities source) {
        for (int i = 0; i < source.text.length(); i++) {
            if (!Character.isLetter(source.text.codePointAt(i))) continue;
            boolean protectedToken = false;
            for (TLRPC.MessageEntity entity : source.entities) {
                if (entity.offset <= i && entity.offset + entity.length > i && literal(entity)) { protectedToken = true; break; }
            }
            if (!protectedToken) return true;
        }
        return false;
    }
    private static boolean literal(TLRPC.MessageEntity entity) {
        return entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityEmail
                            || entity instanceof TLRPC.TL_messageEntityMention || entity instanceof TLRPC.TL_messageEntityMentionName
                            || entity instanceof TLRPC.TL_messageEntityCustomEmoji || entity instanceof TLRPC.TL_messageEntityCode
                            || entity instanceof TLRPC.TL_messageEntityPhone || entity instanceof TLRPC.TL_messageEntityBankCard
                            || entity instanceof TLRPC.TL_messageEntityCashtag || entity instanceof TLRPC.TL_messageEntityBotCommand
                            || entity instanceof TLRPC.TL_messageEntityPre || entity instanceof TLRPC.TL_messageEntityHashtag;
    }
    private JgTranslationLayout() {}
}
