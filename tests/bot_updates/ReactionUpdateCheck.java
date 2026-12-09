import org.telegram.tgnet.*;
import org.telegram.tgnet.tl.TL_update;

// Host binary fixture: consume the entire update without swallowing the next object.
public class ReactionUpdateCheck {
    public static void main(String[] args) {
        for (boolean populated : new boolean[]{false, true}) {
            SerializedData out = new SerializedData();
            out.writeInt32(0xac21d3ce);
            TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
            peer.user_id = 123456789012L;
            peer.serializeToStream(out);
            out.writeInt32(42);
            out.writeInt32(1700000000);
            peer.serializeToStream(out);
            out.writeInt32(0x1cb5c415); out.writeInt32(0);
            out.writeInt32(0x1cb5c415); out.writeInt32(populated ? 1 : 0);
            if (populated) {
                TLRPC.TL_reactionEmoji reaction = new TLRPC.TL_reactionEmoji();
                reaction.emoticon = "👍";
                reaction.serializeToStream(out);
            }
            out.writeInt32(99);
            byte[] expected = out.toByteArray();
            out.writeInt32(0x12345678);
            SerializedData in = new SerializedData(out.toByteArray());
            TL_update.TL_updateBotMessageReaction update = (TL_update.TL_updateBotMessageReaction)
                TLRPC.Update.TLdeserialize(in, in.readInt32(true), true);
            if (update.qts != 99 || update.msg_id != 42 || update.actor.user_id != peer.user_id
                    || update.new_reactions.size() != (populated ? 1 : 0)
                    || in.readInt32(true) != 0x12345678 || in.remaining() != 0)
                throw new AssertionError("Update boundaries/fields");
            SerializedData roundtrip = new SerializedData();
            update.serializeToStream(roundtrip);
            if (!java.util.Arrays.equals(expected, roundtrip.toByteArray()))
                throw new AssertionError("Round trip");
        }
        System.out.println("PASS bot reaction binary fixture: empty/populated vectors, round trip, following object");
    }
}
