package org.telegram.messenger;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

// JG: immutable, Android-independent local visibility policy. Typed peers avoid collisions.
public final class JgFilterRules {
    public final boolean enabled;
    public final Set<String> rules;
    public final boolean hasHiddenChats;
    public JgFilterRules(boolean enabled, Set<String> rules) {
        this.enabled = enabled;
        this.rules = Collections.unmodifiableSet(new HashSet<>(rules));
        boolean chats=false;
        for(String rule:rules)if(rule.startsWith("C|") || rule.startsWith("G|u")){chats=true;break;}
        hasHiddenChats=chats;
    }
    public boolean hidden(String peer, String chat) {
        if (!enabled || peer == null || peer.isEmpty()) return false;
        if (rules.contains("E|" + chat + "|" + peer)) return false;
        return rules.contains("G|" + peer) || rules.contains("L|" + chat + "|" + peer);
    }
    // JG: precomputed per-dialog decision; exceptions keep other participants' mentions intact.
    private final java.util.Map<String, Boolean> senderScopes = new java.util.concurrent.ConcurrentHashMap<>();
    public boolean filtersSenders(String chat) {
        if (!enabled) return false;
        return senderScopes.computeIfAbsent(chat, scope -> {
            for (String rule : rules) {
                String peer = rule.startsWith("G|") ? rule.substring(2)
                    : rule.startsWith("L|" + scope + "|") ? rule.substring(scope.length() + 3) : null;
                if (peer != null && hidden(peer, scope)) return true;
            }
            return false;
        });
    }
    public boolean chatHidden(String chat) {
        return enabled && chat != null && (rules.contains("C|" + chat)
                || chat.startsWith("u") && hidden(chat, chat));
    }
    // JG: every activity route uses dialog precedence, including sender exceptions.
    public boolean eventHidden(String sender, String chat, boolean senderKnown) {
        String scope=chat==null?"":chat;
        return chatHidden(scope) || hidden(sender, scope)
                || !senderKnown && filtersSenders(scope);
    }
}
