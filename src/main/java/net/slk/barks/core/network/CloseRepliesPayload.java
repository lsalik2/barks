package net.slk.barks.core.network;

import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client, from 0.11.0, to a reader on protocol 6 or later: a set of replies closes, because one was picked or
 * because none will be.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes. Extra field 1 carries the
 * place of a speaker that isn't an entity, as {@link SpeakerPlace} describes; an entity's replies leave it out.
 *
 * @param setId  the set that closes, as its show payload gave it
 * @param picked the index of the reply that was picked, -1 if none was
 * @param place  where the speaker is when it isn't an entity, empty for an entity
 */
public record CloseRepliesPayload(int setId, int picked, Optional<SpeakerPlace> place) implements CustomPacketPayload {
    public static final Type<CloseRepliesPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "replies_closed"));
    public static final StreamCodec<FriendlyByteBuf, CloseRepliesPayload> STREAM_CODEC = StreamCodec.of(
            CloseRepliesPayload::write, CloseRepliesPayload::read);

    /** The extra field that carries the place. */
    private static final int PLACE_FIELD = 1;

    private static void write(FriendlyByteBuf buf, CloseRepliesPayload p) {
        buf.writeVarInt(p.setId);
        buf.writeVarInt(p.picked);
        p.place.ifPresent(place -> Extras.write(buf, PLACE_FIELD, place::write));
    }

    private static CloseRepliesPayload read(FriendlyByteBuf buf) {
        int setId = buf.readVarInt();
        int picked = buf.readVarInt();
        SpeakerPlace[] place = {null};
        Extras.read(buf, (field, body) -> {
            if (field == PLACE_FIELD) {
                try {
                    place[0] = SpeakerPlace.read(body).orElse(null);
                } catch (RuntimeException e) {
                    // A place this version can't read leaves the close without one, which the client ignores.
                }
            }
        });
        return new CloseRepliesPayload(setId, picked, Optional.ofNullable(place[0]));
    }

    @Override
    public Type<CloseRepliesPayload> type() {
        return TYPE;
    }
}
