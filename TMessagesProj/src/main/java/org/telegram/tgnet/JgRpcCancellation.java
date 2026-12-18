package org.telegram.tgnet;

public final class JgRpcCancellation {
    public static TLRPC.TL_error read(InputSerializedData stream, int constructor) {
        switch (constructor) {
            case 0x5e2ad36e: // rpc_answer_unknown
            case 0xcd78e586: // rpc_answer_dropped_running
                break;
            case 0xa43ad8b7: // rpc_answer_dropped msg_id:long seq_no:int bytes:int
                if (stream.remaining() < 16) throw new IllegalArgumentException("Truncated rpc_answer_dropped");
                stream.readInt64(true);
                stream.readInt32(true);
                stream.readInt32(true);
                break;
            default:
                return null;
        }
        TLRPC.TL_error error=new TLRPC.TL_error();
        error.code=-2000; // existing native cancellation branch, including FileLoadOperation
        error.text="REQUEST_CANCELED";
        return error;
    }
    private JgRpcCancellation() {}
}
