package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

// JG: repair only a proven legacy loss of the optional from_id field. Explicit send-as,
// anonymous admin and channel authors remain authoritative, regardless of the out flag.
public final class JgDeletedIdentity {
    public static void restoreOutgoing(int account, TLRPC.Message message, boolean outgoing,
                                       long savedSender, long dialogId) {
        if (message == null || !outgoing || savedSender <= 0
                || savedSender != UserConfig.getInstance(account).getClientUserId()
                || (message.flags & TLRPC.MESSAGE_FLAG_HAS_FROM_ID) != 0) return;
        long decoded = MessageObject.getPeerId(message.from_id);
        if (decoded != 0 && decoded != dialogId) return;
        TLRPC.TL_peerUser author = new TLRPC.TL_peerUser();
        author.user_id = savedSender;
        message.from_id = author;
        message.flags |= TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
    }

    private JgDeletedIdentity() {}
}
