package org.telegram.ui.Components.Reactions;

import org.telegram.messenger.JgFilterRules;
import org.telegram.messenger.JgFiltering;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

public final class VisibleMessageReactions {
    // UI thread only. A replacement Telegram update gets a different key.
    private static final WeakHashMap<TLRPC.MessageReactions, ArrayList<TLRPC.MessagePeerReaction>> extraPeers = new WeakHashMap<>();

    private VisibleMessageReactions() {}

    public static boolean recordPage(MessageObject message, TLRPC.MessageReactions requested,
                                     List<TLRPC.MessagePeerReaction> page) {
        if (requested == null || requested != message.messageOwner.reactions || requested.reactions_as_tags) return false;
        int account = message.currentAccount;
        JgFilterRules policy = JgFiltering.policy(account);
        if (!policy.enabled || policy.rules.isEmpty()) return false;
        String scope = JgFiltering.dialog(account, message.getDialogId());
        if (!policy.filtersSenders(scope)) return false;

        ArrayList<TLRPC.MessagePeerReaction> extra = extraPeers.get(requested);
        boolean changed = false;
        for (TLRPC.MessagePeerReaction peer : page) {
            if (peer == null || peer.reaction == null || peer.reaction instanceof TLRPC.TL_reactionPaid
                    || !policy.hidden(JgFiltering.peer(peer.peer_id), scope)
                    || contains(requested.recent_reactions, peer)) continue;
            if (extra == null) {
                if (extraPeers.size() >= 128) {
                    java.util.Iterator<TLRPC.MessageReactions> keys = extraPeers.keySet().iterator();
                    if (keys.hasNext()) {
                        keys.next();
                        keys.remove();
                    }
                }
                extra = new ArrayList<>();
                extraPeers.put(requested, extra);
            }
            if (extra.size() >= 100) break;
            if (!contains(extra, peer)) {
                extra.add(peer);
                changed = true;
            }
        }
        return changed;
    }

    public static TLRPC.MessageReactions forMessage(MessageObject message) {
        if (message == null || message.messageOwner == null) return null;
        TLRPC.MessageReactions source = message.messageOwner.reactions;
        if (source == null || source.reactions_as_tags) return source;
        int account = message.currentAccount;
        JgFilterRules policy = JgFiltering.policy(account);
        if (!JgFiltering.ready(account)) return new TLRPC.TL_messageReactions();
        if (!policy.enabled || policy.rules.isEmpty()) return source;
        String scope = JgFiltering.dialog(account, message.getDialogId());
        if (!policy.filtersSenders(scope)) return source;

        List<TLRPC.MessagePeerReaction> preview = extraPeers.get(source);
        ArrayList<TLRPC.MessagePeerReaction> hidden = null;
        for (int pass = 0; pass < 2; pass++) {
            List<TLRPC.MessagePeerReaction> peers = pass == 0 ? source.recent_reactions : preview;
            if (peers == null) continue;
            for (int i = 0; i < peers.size(); i++) {
                TLRPC.MessagePeerReaction peer = peers.get(i);
                if (peer == null || peer.reaction == null || !policy.hidden(JgFiltering.peer(peer.peer_id), scope)) continue;
                if (hidden == null) hidden = new ArrayList<>();
                if (!contains(hidden, peer)) hidden.add(peer);
            }
        }
        if (hidden == null) return source;

        // Telegram may send only a sample of reactors. Only subtract identified votes.
        TLRPC.TL_messageReactions visible = new TLRPC.TL_messageReactions();
        visible.can_see_list = source.can_see_list;
        if (source.recent_reactions != null) {
            for (TLRPC.MessagePeerReaction peer : source.recent_reactions) {
                if (peer != null && peer.reaction != null && !contains(hidden, peer)) visible.recent_reactions.add(peer);
            }
        }
        for (TLRPC.ReactionCount raw : source.results) {
            int count = raw.count;
            for (TLRPC.MessagePeerReaction peer : hidden) {
                if (peer.reaction.equals(raw.reaction)) count--;
            }
            // Paid counts represent stars, not the number of people.
            if (raw.reaction instanceof TLRPC.TL_reactionPaid) count = raw.count;
            if (raw.chosen) count = Math.max(1, count);
            if (count <= 0) continue;
            TLRPC.TL_reactionCount copy = new TLRPC.TL_reactionCount();
            copy.flags = raw.flags;
            copy.reaction = raw.reaction;
            copy.count = count;
            copy.chosen = raw.chosen;
            copy.chosen_order = raw.chosen_order;
            copy.lastDrawnPosition = raw.lastDrawnPosition;
            visible.results.add(copy);
        }
        return visible;
    }

    private static boolean contains(List<TLRPC.MessagePeerReaction> peers, TLRPC.MessagePeerReaction candidate) {
        if (peers == null) return false;
        long id = MessageObject.getPeerId(candidate.peer_id);
        for (TLRPC.MessagePeerReaction peer : peers) {
            if (peer != null && peer.reaction != null && MessageObject.getPeerId(peer.peer_id) == id && (peer == candidate || peer.reaction.equals(candidate.reaction))) {
                return true;
            }
        }
        return false;
    }
}
