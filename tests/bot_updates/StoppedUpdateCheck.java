import org.telegram.tgnet.*;
import org.telegram.tgnet.tl.TL_update;

public class StoppedUpdateCheck {
    public static void main(String[] args) {
        for(boolean stopped:new boolean[]{false,true}) {
            SerializedData out=new SerializedData();
            out.writeInt32(0xc4870a49);out.writeInt64(123456789012L);
            out.writeInt32(1700000000);out.writeBool(stopped);out.writeInt32(108);
            byte[] expected=out.toByteArray();out.writeInt32(0x12345678);
            SerializedData in=new SerializedData(out.toByteArray());
            TL_update.TL_updateBotStopped update=(TL_update.TL_updateBotStopped)
                TLRPC.Update.TLdeserialize(in,in.readInt32(true),true);
            if(update.user_id!=123456789012L || update.stopped!=stopped || update.qts!=108
                || in.readInt32(true)!=0x12345678 || in.remaining()!=0)throw new AssertionError("stopped fields/boundaries");
            SerializedData copy=new SerializedData();update.serializeToStream(copy);
            if(!java.util.Arrays.equals(expected,copy.toByteArray()))throw new AssertionError("roundtrip");
        }
        for(boolean populated:new boolean[]{false,true}) {
            TL_update.TL_updateBotMessageReactions update=new TL_update.TL_updateBotMessageReactions();
            update.peer=new TLRPC.TL_peerChannel();update.peer.channel_id=123456789012L;
            update.msg_id=77;update.date=1700000000;update.qts=109;
            if(populated) {
                TLRPC.ReactionCount count=new TLRPC.TL_reactionCount();
                TLRPC.TL_reactionEmoji reaction=new TLRPC.TL_reactionEmoji();reaction.emoticon="👍";
                count.reaction=reaction;count.count=3;update.reactions.add(count);
            }
            SerializedData out=new SerializedData();update.serializeToStream(out);byte[] expected=out.toByteArray();
            out.writeInt32(0x12345678);SerializedData in=new SerializedData(out.toByteArray());
            TL_update.TL_updateBotMessageReactions parsed=(TL_update.TL_updateBotMessageReactions)
                TLRPC.Update.TLdeserialize(in,in.readInt32(true),true);
            if(parsed.qts!=109 || parsed.reactions.size()!=(populated?1:0) || in.readInt32(true)!=0x12345678)
                throw new AssertionError("reactions boundaries");
            SerializedData copy=new SerializedData();parsed.serializeToStream(copy);
            if(!java.util.Arrays.equals(expected,copy.toByteArray()))throw new AssertionError("reactions roundtrip");
        }
        for(int magic:new int[]{0xcd78e586,0x5e2ad36e,0xa43ad8b7}) {
            SerializedData out=new SerializedData();
            if(magic==0xa43ad8b7){out.writeInt64(987654321L);out.writeInt32(3);out.writeInt32(4096);}
            out.writeInt32(0x12345678);SerializedData in=new SerializedData(out.toByteArray());
            TLRPC.TL_error error=JgRpcCancellation.read(in,magic);
            if(error==null || error.code!=-2000 || in.readInt32(true)!=0x12345678 || in.remaining()!=0)
                throw new AssertionError("cancellation boundaries");
        }
        SerializedData untouched=new SerializedData(new byte[]{1,2,3,4});
        if(JgRpcCancellation.read(untouched,0x096a18d5)!=null || untouched.remaining()!=4)
            throw new AssertionError("normal file must reach API parser");
        boolean rejected=false;
        try {JgRpcCancellation.read(new SerializedData(new byte[0]),0xa43ad8b7);}catch(RuntimeException e){rejected=true;}
        if(!rejected)throw new AssertionError("truncated transport payload accepted");
        System.out.println("PASS bot stopped/reactions and cancellation: booleans, 64-bit IDs, qts, vectors, roundtrips, boundaries, malformed payload");
    }
}
