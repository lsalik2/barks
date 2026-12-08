package net.slk.barks.core.network;

import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkShape;
import net.slk.barks.core.values.ReaderValues;

/**
 * Server to client: show a bubble above an entity.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel. The channel was {@code barks:show_v2} in 0.4.0, for its new tags and emotions, and
 * {@code barks:show_v3} in 0.5.0, for {@code <b>}; its name has been final since 0.6.0.
 * {@link net.slk.barks.api.BarkShape} and {@link net.slk.barks.api.BarkOutcome} travel by ordinal, so their constants are
 * append-only: new ones go at the end, and none is removed or reordered. An ordinal this version doesn't know reads as
 * {@code SPEECH} for a shape and {@code INTERRUPTED} for an outcome.
 *
 * <p>Extra field 1, from 0.8.0, carries the reader's values for the line's value tags, as {@link ValueField} describes; it is
 * left out when there are none, and a reader that doesn't know it skips it.
 *
 * <p>Extra field 2, from 0.9.0, carries the place of a speaker that isn't an entity, as {@link SpeakerPlace} describes; such a
 * line has an {@code entityId} of -1. An entity's line leaves the field out, so its bytes are as in 0.8.0. A place of a kind
 * this version doesn't know reads as none, and the client drops a line that has neither an entity nor a place.
 *
 * <p>Extra field 3, from 0.10.0, carries which part of a line cut by {@code <next>} the bubble shows, as {@link LinePart}
 * describes, for a reader on protocol 5 or later: its text is the whole line. Every other line leaves the field out, so its
 * bytes are as in 0.9.0. A part this version can't read reads as none, and the line shows whole.
 *
 * <p>Extra field 4, from 0.10.0, carries a scene's line's cue, as {@link SceneCue} describes, for a reader on protocol 5 or
 * later. Every other line leaves the field out, so a line in no scene and in one part has the bytes it had in 0.9.0. A cue
 * this version can't read reads as none, and the line shows as an ordinary bubble.
 *
 * <p>Extra field 5, from 0.14.0, says that the speaker's name is its own: a name the line gives with {@code speakerName}, a
 * player's name, or an entity's custom name, which the client shows on the bubble's name tab. Its body is empty, and it is
 * sent to every reader, whatever its protocol. A line whose name isn't the speaker's own, as an unnamed mob's, a block's or
 * an empty given name, leaves the field out, so its bytes are as in 0.13.0. A reader that doesn't know the field skips it.
 *
 * <p>Extra field 6, from 0.15.0, carries the skin the line asks for: its body is the skin's id as a string. It is sent to
 * every reader, whatever its protocol, as a client that can't draw it draws its own style. A line that asks for no skin leaves
 * the field out, so its bytes are as in 0.14.0. A reader that doesn't know the field skips it, and a skin this version can't
 * read reads as none.
 *
 * @param values the reader's values for the line's value tags, empty if it has none
 * @param place where the speaker is when it isn't an entity, empty for an entity
 * @param part which part of a line cut by {@code <next>} this is, empty for a line in one part and for a reader on protocol
 *             4 or older, who is sent the part's own text
 * @param cue the line's scene and how it reacts there, empty for a line that isn't in a scene and for a reader on protocol 4
 *            or older
 * @param ownName whether {@code speakerName} is the speaker's own name, which gets the bubble a name tab
 * @param skin the skin the line asks for, empty for none
 */
public record ShowBarkPayload(int entityId, int lineId, Component text, BarkShape shape, Identifier emotion,
                              Optional<Identifier> voice, int thinkingTicks, int typingTicks, int holdTicks, float range,
                              OptionalInt tint, boolean copyToChat, Component speakerName, ReaderValues values,
                              Optional<SpeakerPlace> place, Optional<LinePart> part, Optional<SceneCue> cue, boolean ownName,
                              Optional<Identifier> skin)
        implements CustomPacketPayload {
    public static final Type<ShowBarkPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "show"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShowBarkPayload> STREAM_CODEC = StreamCodec.of(
            ShowBarkPayload::write, ShowBarkPayload::read);

    /** The extra field that carries the reader's values. */
    private static final int VALUES_FIELD = 1;

    /** The extra field that carries the place. */
    private static final int PLACE_FIELD = 2;

    /** The extra field that carries the line's part. */
    private static final int PART_FIELD = 3;

    /** The extra field that carries the line's scene cue. */
    private static final int CUE_FIELD = 4;

    /** The extra field that says the speaker's name is its own; its body is empty. */
    private static final int OWN_NAME_FIELD = 5;

    /** The extra field that carries the skin the line asks for. */
    private static final int SKIN_FIELD = 6;

    /** A bubble as 0.13.0 made one, whose speaker's name isn't its own. */
    public ShowBarkPayload(int entityId, int lineId, Component text, BarkShape shape, Identifier emotion, Optional<Identifier> voice,
                           int thinkingTicks, int typingTicks, int holdTicks, float range, OptionalInt tint, boolean copyToChat,
                           Component speakerName, ReaderValues values, Optional<SpeakerPlace> place, Optional<LinePart> part,
                           Optional<SceneCue> cue) {
        this(entityId, lineId, text, shape, emotion, voice, thinkingTicks, typingTicks, holdTicks, range, tint, copyToChat, speakerName,
                values, place, part, cue, false, Optional.empty());
    }

    /** A bubble as 0.14.0 made one, which asks for no skin. */
    public ShowBarkPayload(int entityId, int lineId, Component text, BarkShape shape, Identifier emotion, Optional<Identifier> voice,
                           int thinkingTicks, int typingTicks, int holdTicks, float range, OptionalInt tint, boolean copyToChat,
                           Component speakerName, ReaderValues values, Optional<SpeakerPlace> place, Optional<LinePart> part,
                           Optional<SceneCue> cue, boolean ownName) {
        this(entityId, lineId, text, shape, emotion, voice, thinkingTicks, typingTicks, holdTicks, range, tint, copyToChat, speakerName,
                values, place, part, cue, ownName, Optional.empty());
    }

    private static void write(RegistryFriendlyByteBuf buf, ShowBarkPayload p) {
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.lineId);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.text);
        buf.writeVarInt(p.shape.ordinal());
        Identifier.STREAM_CODEC.encode(buf, p.emotion);
        buf.writeBoolean(p.voice.isPresent());
        p.voice.ifPresent(v -> Identifier.STREAM_CODEC.encode(buf, v));
        buf.writeVarInt(p.thinkingTicks);
        buf.writeVarInt(p.typingTicks);
        buf.writeVarInt(p.holdTicks);
        buf.writeFloat(p.range);
        buf.writeBoolean(p.tint.isPresent());
        p.tint.ifPresent(buf::writeInt);
        buf.writeBoolean(p.copyToChat);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.speakerName);
        if (!p.values.isEmpty()) {
            Extras.write(buf, VALUES_FIELD, body -> ValueField.write(new RegistryFriendlyByteBuf(body, buf.registries(), buf.ids()), p.values));
        }
        p.place.ifPresent(place -> Extras.write(buf, PLACE_FIELD, place::write));
        p.part.ifPresent(part -> Extras.write(buf, PART_FIELD, part::write));
        p.cue.ifPresent(cue -> Extras.write(buf, CUE_FIELD, cue::write));
        if (p.ownName) {
            Extras.write(buf, OWN_NAME_FIELD, body -> {});
        }
        p.skin.ifPresent(skin -> Extras.write(buf, SKIN_FIELD, body -> body.writeUtf(skin.toString())));
    }

    private static ShowBarkPayload read(RegistryFriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int lineId = buf.readVarInt();
        Component text = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        BarkShape shape = shapeOf(buf.readVarInt());
        Identifier emotion = Identifier.STREAM_CODEC.decode(buf);
        Optional<Identifier> voice = buf.readBoolean() ? Optional.of(Identifier.STREAM_CODEC.decode(buf)) : Optional.empty();
        int thinking = buf.readVarInt();
        int typing = buf.readVarInt();
        int hold = buf.readVarInt();
        float range = buf.readFloat();
        OptionalInt tint = buf.readBoolean() ? OptionalInt.of(buf.readInt()) : OptionalInt.empty();
        boolean copyToChat = buf.readBoolean();
        Component speakerName = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        ReaderValues[] values = {ReaderValues.EMPTY};
        SpeakerPlace[] place = {null};
        LinePart[] part = {null};
        SceneCue[] cue = {null};
        boolean[] ownName = {false};
        Identifier[] skin = {null};
        Extras.read(buf, (field, body) -> {
            if (field == PLACE_FIELD) {
                try {
                    place[0] = SpeakerPlace.read(body).orElse(null);
                } catch (RuntimeException e) {
                    // A place this version can't read leaves the line without one, which the client drops.
                }
            } else if (field == VALUES_FIELD) {
                try {
                    values[0] = ValueField.read(new RegistryFriendlyByteBuf(body, buf.registries(), buf.ids()));
                } catch (RuntimeException e) {
                    // A values field this version can't read costs those values, which show as ?, never the whole line.
                }
            } else if (field == PART_FIELD) {
                try {
                    part[0] = LinePart.read(body);
                } catch (RuntimeException e) {
                    // A part this version can't read leaves the line without one: it shows whole.
                }
            } else if (field == CUE_FIELD) {
                try {
                    cue[0] = SceneCue.read(body);
                } catch (RuntimeException e) {
                    // A cue this version can't read leaves the line without one: it shows as an ordinary bubble.
                }
            } else if (field == OWN_NAME_FIELD) {
                // The field being there is what it says. Its body is empty; anything a later Barks puts in it is skipped.
                ownName[0] = true;
            } else if (field == SKIN_FIELD) {
                try {
                    skin[0] = Identifier.tryParse(body.readUtf());
                } catch (RuntimeException e) {
                    // A skin this version can't read leaves the line without one, as if it asked for none.
                }
            }
        });
        return new ShowBarkPayload(entityId, lineId, text, shape, emotion, voice, thinking, typing, hold, range, tint, copyToChat, speakerName, values[0],
                Optional.ofNullable(place[0]), Optional.ofNullable(part[0]), Optional.ofNullable(cue[0]), ownName[0],
                Optional.ofNullable(skin[0]));
    }

    /** The shape for a wire ordinal; one from a later Barks, which this version can't draw, reads as plain speech. */
    static BarkShape shapeOf(int ordinal) {
        BarkShape[] shapes = BarkShape.values();
        return ordinal >= 0 && ordinal < shapes.length ? shapes[ordinal] : BarkShape.SPEECH;
    }

    @Override
    public Type<ShowBarkPayload> type() {
        return TYPE;
    }
}
