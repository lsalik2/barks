package net.slk.barks.core.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client: the server's rules for bubbles.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel.
 * {@link net.slk.barks.api.BarkShape} and {@link net.slk.barks.api.BarkOutcome} travel by ordinal, so their constants are
 * append-only: new ones go at the end, and none is removed or reordered. An ordinal this version doesn't know reads as
 * {@code SPEECH} for a shape and {@code INTERRUPTED} for an outcome.
 */
public record ServerRulesPayload(boolean allowSeeThrough) implements CustomPacketPayload {
    public static final Type<ServerRulesPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "rules"));
    public static final StreamCodec<FriendlyByteBuf, ServerRulesPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeBoolean(p.allowSeeThrough), ServerRulesPayload::read);

    private static ServerRulesPayload read(FriendlyByteBuf buf) {
        boolean allowSeeThrough = buf.readBoolean();
        Extras.read(buf, (field, body) -> {});
        return new ServerRulesPayload(allowSeeThrough);
    }

    @Override
    public Type<ServerRulesPayload> type() {
        return TYPE;
    }
}
