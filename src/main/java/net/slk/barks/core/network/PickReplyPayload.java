package net.slk.barks.core.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client to server, from 0.11.0: the player clicked a reply. It only asks: the server decides whether the pick counts, and a
 * refused one is ignored quietly.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes.
 *
 * @param setId the set the reply is in, as its show payload gave it
 * @param index the reply's index in the set
 */
public record PickReplyPayload(int setId, int index) implements CustomPacketPayload {
    public static final Type<PickReplyPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "pick"));
    public static final StreamCodec<FriendlyByteBuf, PickReplyPayload> STREAM_CODEC = StreamCodec.of(
            PickReplyPayload::write, PickReplyPayload::read);

    private static void write(FriendlyByteBuf buf, PickReplyPayload p) {
        buf.writeVarInt(p.setId);
        buf.writeVarInt(p.index);
        // No extra fields yet.
    }

    private static PickReplyPayload read(FriendlyByteBuf buf) {
        int setId = buf.readVarInt();
        int index = buf.readVarInt();
        Extras.read(buf, (field, body) -> { });
        return new PickReplyPayload(setId, index);
    }

    @Override
    public Type<PickReplyPayload> type() {
        return TYPE;
    }
}
