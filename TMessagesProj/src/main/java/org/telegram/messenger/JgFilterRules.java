package org.telegram.messenger;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class JgFilterRules {
    public final boolean enabled;
    public final Set<String> rules;
    public final boolean hasHiddenChats;
    private final Set<String> localScopes = new HashSet<>();
    private final java.util.Map<String, Integer> exceptions = new java.util.HashMap<>();
    private final int globalSenders;
    public JgFilterRules(boolean enabled, Set<String> rules) {
        this.enabled = enabled;
        this.rules = Collections.unmodifiableSet(new HashSet<>(rules));
        boolean chats = false;
        int globals = 0;
        for (String rule : this.rules) {
            if (rule.startsWith("C|") || rule.startsWith("G|u")) chats = true;
            if (rule.startsWith("G|") && rule.length() > 2) {
                globals++;
            } else if (rule.startsWith("L|") || rule.startsWith("E|")) {
                int split = rule.indexOf('|', 2);
                if (split < 0 || split == rule.length() - 1) continue;
                String scope = rule.substring(2, split), peer = rule.substring(split + 1);
                if (rule.startsWith("L|")) {
                    if (hidden(peer, scope)) localScopes.add(scope);
                } else if (this.rules.contains("G|" + peer)) {
                    Integer count = exceptions.get(scope);
                    exceptions.put(scope, count == null ? 1 : count + 1);
                }
            }
        }
        globalSenders = globals;
        hasHiddenChats = chats;
    }
    public boolean hidden(String peer, String chat) {
        if (!enabled || peer == null || peer.isEmpty()) return false;
        if (rules.contains("E|" + chat + "|" + peer)) return false;
        return rules.contains("G|" + peer) || rules.contains("L|" + chat + "|" + peer);
    }
    public boolean filtersSenders(String chat) {
        if (!enabled) return false;
        if (localScopes.contains(chat)) return true;
        Integer excluded = exceptions.get(chat);
        return globalSenders > (excluded == null ? 0 : excluded);
    }
    public boolean chatHidden(String chat) {
        return enabled && chat != null && (rules.contains("C|" + chat)
                || chat.startsWith("u") && hidden(chat, chat));
    }
    public boolean eventHidden(String sender, String chat, boolean senderKnown) {
        String scope=chat==null?"":chat;
        return chatHidden(scope) || hidden(sender, scope)
                || !senderKnown && filtersSenders(scope);
    }
}
