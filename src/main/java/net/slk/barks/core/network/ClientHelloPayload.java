package net.slk.barks.core.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client to server, during configuration: the client's protocol and Barks version.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel. It shares the name {@code barks:hello} with {@link ServerHelloPayload}, since each direction
 * has its own registry.
 */
public record ClientHelloPayload(int protocol, String modVersion) implements CustomPacketPayload {
    public static final Type<ClientHelloPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "hello"));
    private static final StreamCodec<ByteBuf, String> NAME = ByteBufCodecs.stringUtf8(BarksProtocol.MAX_NAME_LENGTH);
    public static final StreamCodec<FriendlyByteBuf, ClientHelloPayload> STREAM_CODEC = StreamCodec.of(
            ClientHelloPayload::write, ClientHelloPayload::read);

    private static void write(FriendlyByteBuf buf, ClientHelloPayload p) {
        buf.writeVarInt(p.protocol);
        NAME.encode(buf, p.modVersion);
    }

    private static ClientHelloPayload read(FriendlyByteBuf buf) {
        int protocol = buf.readVarInt();
        String modVersion = NAME.decode(buf);
        Extras.read(buf, (field, body) -> {});
        return new ClientHelloPayload(protocol, modVersion);
    }

    @Override
    public Type<ClientHelloPayload> type() {
        return TYPE;
    }
}
