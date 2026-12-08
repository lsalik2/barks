package net.slk.barks.core.network;

import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client, from 0.10.0, to a reader on protocol 5 or later: a scene's line pauses, as its scene is interrupted. Its
 * bubble gives way to thinking dots for the pause, then shows the text it had typed again and finishes typing, every later
 * time of the bubble moved by the pause. A reader on an older Barks is never sent one: for them the line keeps going.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel. Extra field 1 carries the place of a speaker that isn't an entity, as {@link SpeakerPlace}
 * describes and as the end payload carries it; an entity's pause leaves it out.
 *
 * @param entityId the speaker's entity id, as the line's show payload gave it
 * @param lineId   the line that pauses
 * @param ticks    how long it pauses for, in ticks
 * @param place    where the speaker is when it isn't an entity, empty for an entity
 */
public record PauseBarkPayload(int entityId, int lineId, int ticks, Optional<SpeakerPlace> place) implements CustomPacketPayload {
    public static final Type<PauseBarkPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "pause"));
    public static final StreamCodec<FriendlyByteBuf, PauseBarkPayload> STREAM_CODEC = StreamCodec.of(
            PauseBarkPayload::write, PauseBarkPayload::read);

    /** The extra field that carries the place. */
    private static final int PLACE_FIELD = 1;

    private static void write(FriendlyByteBuf buf, PauseBarkPayload p) {
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.lineId);
        buf.writeVarInt(p.ticks);
        p.place.ifPresent(place -> Extras.write(buf, PLACE_FIELD, place::write));
    }

    private static PauseBarkPayload read(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int lineId = buf.readVarInt();
        int ticks = buf.readVarInt();
        SpeakerPlace[] place = {null};
        Extras.read(buf, (field, body) -> {
            if (field == PLACE_FIELD) {
                try {
                    place[0] = SpeakerPlace.read(body).orElse(null);
                } catch (RuntimeException e) {
                    // A place this version can't read leaves the pause without one, which the client ignores.
                }
            }
        });
        return new PauseBarkPayload(entityId, lineId, ticks, Optional.ofNullable(place[0]));
    }

    @Override
    public Type<PauseBarkPayload> type() {
        return TYPE;
    }
}
