package net.slk.barks.core.network;

import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkOutcome;

/**
 * Server to client: a bark ended.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel.
 * {@link net.slk.barks.api.BarkShape} and {@link net.slk.barks.api.BarkOutcome} travel by ordinal, so their constants are
 * append-only: new ones go at the end, and none is removed or reordered. An ordinal this version doesn't know reads as
 * {@code SPEECH} for a shape and {@code INTERRUPTED} for an outcome.
 *
 * <p>Extra field 1, from 0.9.0, carries the place of a speaker that isn't an entity, as {@link SpeakerPlace} describes; an
 * entity's end leaves it out, so its bytes are as in 0.8.0.
 *
 * <p>Extra field 2, from 0.10.0, carries how a scene's line ended early, a varint, for a reader on protocol 5 or later: one of
 * {@link #HOW_CUT}, {@link #HOW_KNOCKED} and {@link #HOW_STILL}. An end with nothing more to say, and every end to an older
 * reader, has a how of 0 and leaves the field out, so its bytes are as in 0.9.0. A cut line's outcome is
 * {@code INTERRUPTED} either way, which an older client fades out quickly. A how this version can't read reads as 0, and one
 * it doesn't know means nothing to it.
 *
 * @param place where the speaker is when it isn't an entity, empty for an entity
 * @param how   how a scene's line ended early, one of the {@code HOW_} constants, or 0 for an end that says nothing more
 */
public record EndBarkPayload(int entityId, int lineId, BarkOutcome outcome, Optional<SpeakerPlace> place, int how)
        implements CustomPacketPayload {
    public static final Type<EndBarkPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "end"));
    public static final StreamCodec<FriendlyByteBuf, EndBarkPayload> STREAM_CODEC = StreamCodec.of(
            EndBarkPayload::write, EndBarkPayload::read);

    /** The line was cut short, by a cut in or an interruption that cuts it off: its bubble stops typing, with a dash, and holds. */
    public static final int HOW_CUT = 1;
    /** The line was shouted over: its bubble is knocked aside and fades out. */
    public static final int HOW_KNOCKED = 2;
    /** The line was paused, and its scene ended: its bubble stays as it is, and doesn't resume. */
    public static final int HOW_STILL = 3;

    /** The extra field that carries the place. */
    private static final int PLACE_FIELD = 1;

    /** The extra field that carries how the line ended. */
    private static final int HOW_FIELD = 2;

    private static void write(FriendlyByteBuf buf, EndBarkPayload p) {
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.lineId);
        buf.writeVarInt(p.outcome.ordinal());
        p.place.ifPresent(place -> Extras.write(buf, PLACE_FIELD, place::write));
        if (p.how != 0) {
            Extras.write(buf, HOW_FIELD, body -> body.writeVarInt(p.how));
        }
    }

    private static EndBarkPayload read(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int lineId = buf.readVarInt();
        BarkOutcome outcome = outcomeOf(buf.readVarInt());
        SpeakerPlace[] place = {null};
        int[] how = {0};
        Extras.read(buf, (field, body) -> {
            if (field == PLACE_FIELD) {
                try {
                    place[0] = SpeakerPlace.read(body).orElse(null);
                } catch (RuntimeException e) {
                    // A place this version can't read leaves the end without one, which the client ignores.
                }
            } else if (field == HOW_FIELD) {
                try {
                    how[0] = body.readVarInt();
                } catch (RuntimeException e) {
                    // A how this version can't read leaves the end a plain one.
                }
            }
        });
        return new EndBarkPayload(entityId, lineId, outcome, Optional.ofNullable(place[0]), how[0]);
    }

    /** The outcome for a wire ordinal; one from a later Barks, which this version doesn't know, reads as interrupted. */
    static BarkOutcome outcomeOf(int ordinal) {
        BarkOutcome[] outcomes = BarkOutcome.values();
        return ordinal >= 0 && ordinal < outcomes.length ? outcomes[ordinal] : BarkOutcome.INTERRUPTED;
    }

    @Override
    public Type<EndBarkPayload> type() {
        return TYPE;
    }
}
