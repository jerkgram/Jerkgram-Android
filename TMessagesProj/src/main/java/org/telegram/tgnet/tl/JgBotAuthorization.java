package org.telegram.tgnet.tl;

import org.telegram.tgnet.InputSerializedData;
import org.telegram.tgnet.OutputSerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

// JG: auth.importBotAuthorization#67a3ff2c; token is sent only to Telegram MTProto.
public final class JgBotAuthorization extends TLObject {
    public int apiId;
    public String apiHash;
    public String token;

    @Override
    public TLObject deserializeResponse(InputSerializedData stream, int constructor, boolean exception) {
        return TLRPC.auth_Authorization.TLdeserialize(stream, constructor, exception);
    }

    @Override
    public void serializeToStream(OutputSerializedData stream) {
        stream.writeInt32(0x67a3ff2c);
        stream.writeInt32(0); // flags
        stream.writeInt32(apiId);
        stream.writeString(apiHash);
        stream.writeString(token);
    }
}
