package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The payloads: they round-trip, skip extra fields, and an ordinal from a later Barks falls back. Minecraft is bootstrapped
 * first, as a reply's text and values are written with its codecs; no registries are needed beyond the empty ones.
 */
class PayloadsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void endRoundTripsAndSkipsAnUnknownExtra() {
        EndBarkPayload sent = new EndBarkPayload(12, 3, BarkOutcome.CANCELLED, Optional.empty(), 0);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        EndBarkPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, EndBarkPayload.STREAM_CODEC.decode(buf), "a payload with no extras, as 0.5 sends");
        EndBarkPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeUtf("from a later Barks"));
        assertEquals(sent, EndBarkPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    private static byte[] bytes(FriendlyByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    private static byte[] encoded(EndBarkPayload end) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        EndBarkPayload.STREAM_CODEC.encode(buf, end);
        return bytes(buf);
    }

    /** An end payload as Barks 0.9.0 wrote it: the fixed fields, then the speaker's place in extra field 1, if there is one. */
    private static FriendlyByteBuf as090(EndBarkPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(p.entityId());
        buf.writeVarInt(p.lineId());
        buf.writeVarInt(p.outcome().ordinal());
        p.place().ifPresent(place -> Extras.write(buf, 1, place::write));
        return buf;
    }

    /** An end with a how round-trips with it in field 2, after any place; one without has the very bytes 0.9.0 sent. */
    @Test
    void anEndWithAHowRoundTripsAndAPlainEndIsUnchanged() {
        Optional<SpeakerPlace> point = Optional.of(new SpeakerPlace.Point(new Vec3(10.5, 64, -3.25)));
        for (Optional<SpeakerPlace> place : List.of(Optional.<SpeakerPlace>empty(), point)) {
            for (int how : new int[] {EndBarkPayload.HOW_CUT, EndBarkPayload.HOW_KNOCKED, EndBarkPayload.HOW_STILL}) {
                EndBarkPayload sent = new EndBarkPayload(12, 3, BarkOutcome.INTERRUPTED, place, how);
                FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
                EndBarkPayload.STREAM_CODEC.encode(buf, sent);
                FriendlyByteBuf expected = as090(sent);
                Extras.write(expected, 2, body -> body.writeVarInt(how));
                assertArrayEquals(bytes(expected), bytes(buf), "how " + how + " goes in field 2, with a place " + place.isPresent());
                assertEquals(sent, EndBarkPayload.STREAM_CODEC.decode(buf), "an end with how " + how + " round-trips");
                assertFalse(buf.isReadable(), "and is read to its end");
            }
            EndBarkPayload plain = new EndBarkPayload(12, 3, BarkOutcome.INTERRUPTED, place, 0);
            assertArrayEquals(bytes(as090(plain)), encoded(plain),
                    "an end with no how has 0.9.0's bytes, with a place " + place.isPresent());
        }
    }

    /** A pause round-trips: its fixed fields, then any place in field 1, as an end's; a field from a later Barks is skipped. */
    @Test
    void aPauseRoundTrips() {
        Optional<SpeakerPlace> point = Optional.of(new SpeakerPlace.Point(new Vec3(10.5, 64, -3.25)));
        for (Optional<SpeakerPlace> place : List.of(Optional.<SpeakerPlace>empty(), point)) {
            PauseBarkPayload sent = new PauseBarkPayload(12, 3, 60, place);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PauseBarkPayload.STREAM_CODEC.encode(buf, sent);
            FriendlyByteBuf expected = new FriendlyByteBuf(Unpooled.buffer());
            expected.writeVarInt(12);
            expected.writeVarInt(3);
            expected.writeVarInt(60);
            place.ifPresent(p -> Extras.write(expected, 1, p::write));
            assertArrayEquals(bytes(expected), bytes(buf), "the fixed fields, then the place in field 1, with a place " + place.isPresent());
            assertEquals(sent, PauseBarkPayload.STREAM_CODEC.decode(buf), "a pause round-trips, with a place " + place.isPresent());
            assertFalse(buf.isReadable(), "and is read to its end");
            PauseBarkPayload.STREAM_CODEC.encode(buf, sent);
            Extras.write(buf, 99, b -> b.writeUtf("from a later Barks"));
            assertEquals(sent, PauseBarkPayload.STREAM_CODEC.decode(buf), "an unknown field is skipped");
            assertFalse(buf.isReadable());
        }
    }

    @Test
    void definitionsRoundTrip() {
        DefinitionsPayload sent = new DefinitionsPayload(
                List.of("{\"id\":\"mymod:calm\",\"edge\":\"puffy\"}", "{\"id\":\"mymod:grim\",\"text_motion\":\"shake\"}"),
                List.of("{\"id\":\"mymod:low\",\"sound\":\"minecraft:entity.villager.ambient\"}"));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        DefinitionsPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, DefinitionsPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
        DefinitionsPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeUtf("from a later Barks"));
        assertEquals(sent, DefinitionsPayload.STREAM_CODEC.decode(buf), "an extra field from a later Barks is skipped");
        assertFalse(buf.isReadable());
    }

    @Test
    void rulesRoundTripAndSkipAnUnknownExtra() {
        ServerRulesPayload sent = new ServerRulesPayload(false);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerRulesPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, ServerRulesPayload.STREAM_CODEC.decode(buf), "a payload with no extras, as 0.5 sends");
        ServerRulesPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeUtf("from a later Barks"));
        assertEquals(sent, ServerRulesPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void aShapeThisVersionDoesNotKnowIsSpeech() {
        assertEquals(BarkShape.SHOUT, ShowBarkPayload.shapeOf(2));
        assertEquals(BarkShape.SPEECH, ShowBarkPayload.shapeOf(4));
        assertEquals(BarkShape.SPEECH, ShowBarkPayload.shapeOf(-1));
    }

    @Test
    void anOutcomeThisVersionDoesNotKnowIsInterrupted() {
        assertEquals(BarkOutcome.SPEAKER_GONE, EndBarkPayload.outcomeOf(3));
        assertEquals(BarkOutcome.PLAYER_LEFT, EndBarkPayload.outcomeOf(4));
        assertEquals(BarkOutcome.INTERRUPTED, EndBarkPayload.outcomeOf(5));
        assertEquals(BarkOutcome.INTERRUPTED, EndBarkPayload.outcomeOf(-1));
    }

    private static RegistryFriendlyByteBuf registryBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    /** The ids {@link #replies(Optional)} gives its three replies. */
    private static final List<String> IDS = List.of("yes", "0", "no");

    /** No place, and a point's place. */
    private static final List<Optional<SpeakerPlace>> PLACES = List.of(Optional.empty(),
            Optional.of(new SpeakerPlace.Point(new Vec3(1.5, 64, -3.25))));

    private static ShowRepliesPayload replies(Optional<SpeakerPlace> place) {
        return replies(IDS, place);
    }

    /** Three replies, the second with a value, with these ids, of a set that continues none. */
    private static ShowRepliesPayload replies(List<String> ids, Optional<SpeakerPlace> place) {
        return replies(ids, place, OptionalInt.empty());
    }

    /** Three replies, the second with a value, with these ids, of a set that continues this one. */
    private static ShowRepliesPayload replies(List<String> ids, Optional<SpeakerPlace> place, OptionalInt continues) {
        ReaderValues values = new ReaderValues(Map.of(new ValueRef.Player(), new Resolved.Of(BarkValue.text(Component.literal("12")))));
        return new ShowRepliesPayload(7, 12, 40, List.of(
                new ShowRepliesPayload.ReplyEntry(ids.get(0), Component.literal("Yes"), ReaderValues.EMPTY, true),
                new ShowRepliesPayload.ReplyEntry(ids.get(1), Component.literal("Pay <gold>"), values, false),
                new ShowRepliesPayload.ReplyEntry(ids.get(2), Component.literal("No"), ReaderValues.EMPTY, true)), place, continues);
    }

    /** Writes a show-replies payload as 0.16 does: its fixed fields, then its place as extra field 1 if it has one, and no ids. */
    private static RegistryFriendlyByteBuf asOlderServer(ShowRepliesPayload p) {
        RegistryFriendlyByteBuf buf = registryBuf();
        buf.writeVarInt(p.setId());
        buf.writeVarInt(p.entityId());
        buf.writeVarInt(p.askingLineId());
        buf.writeVarInt(p.replies().size());
        for (ShowRepliesPayload.ReplyEntry entry : p.replies()) {
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, entry.text());
            ValueField.write(buf, entry.values());
            buf.writeBoolean(entry.mine());
        }
        p.place().ifPresent(place -> Extras.write(buf, 1, place::write));
        return buf;
    }

    /** Writes extra field 2 as 0.17 does: a count, then each id. */
    private static void writeIds(FriendlyByteBuf buf, List<String> ids) {
        Extras.write(buf, 2, body -> {
            body.writeVarInt(ids.size());
            ids.forEach(body::writeUtf);
        });
    }

    /** A markup value travels as kind 8, its body a component as a text value's is, and reads back as markup. */
    @Test
    void markupRoundTripsAsKind8() {
        ValueRef grade = new ValueRef.Mod("synergy:grade");
        Component markup = Component.translatableWithFallback("synergy.grade.s_plus", "<rainbow>S+</rainbow>");
        ReaderValues sent = new ReaderValues(Map.of(grade, new Resolved.Of(BarkValue.markup(markup))));
        RegistryFriendlyByteBuf buf = registryBuf();
        ValueField.write(buf, sent);
        RegistryFriendlyByteBuf wire = registryBuf();
        wire.writeBytes(bytes(buf));
        assertEquals(1, wire.readVarInt(), "one value");
        assertEquals("value:synergy:grade", wire.readUtf(), "its key");
        assertEquals(8, wire.readVarInt(), "kind 8, markup");
        RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(wire.readSlice(wire.readVarInt()), RegistryAccess.EMPTY);
        assertEquals(markup, ComponentSerialization.TRUSTED_STREAM_CODEC.decode(body), "a component, as a text value's body is");
        assertFalse(body.isReadable());
        assertEquals(sent, ValueField.read(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void showRepliesRoundTrips() {
        ShowRepliesPayload sent = replies(Optional.empty());
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, ShowRepliesPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void showRepliesCarriesAPlace() {
        Optional<SpeakerPlace> block = Optional.of(new SpeakerPlace.Block(new BlockPos(3, 64, -9)));
        ShowRepliesPayload sent = replies(block);
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
        RegistryFriendlyByteBuf expected = asOlderServer(replies(Optional.empty()));
        Extras.write(expected, 1, block.get()::write);
        writeIds(expected, IDS);
        assertArrayEquals(bytes(expected), bytes(buf), "the place is extra field 1, before the ids");
        assertEquals(sent, ShowRepliesPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void showRepliesCarriesTheReplyIds() {
        for (Optional<SpeakerPlace> place : PLACES) {
            ShowRepliesPayload sent = replies(place);
            RegistryFriendlyByteBuf buf = registryBuf();
            ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
            RegistryFriendlyByteBuf expected = asOlderServer(sent);
            writeIds(expected, IDS);
            assertArrayEquals(bytes(expected), bytes(buf), "the ids are extra field 2, after any place: " + place);
            ShowRepliesPayload read = ShowRepliesPayload.STREAM_CODEC.decode(buf);
            assertEquals(IDS, read.replies().stream().map(ShowRepliesPayload.ReplyEntry::id).toList(), "with place " + place);
            assertEquals(sent, read);
            assertFalse(buf.isReadable());
        }
    }

    /**
     * A set that continues another, as a withdrawn reply's set does, names it in extra field 3, after the ids: a varint. A
     * payload without it, as 0.17 sends, continues none, and so does one whose field 3 this version can't read.
     */
    @Test
    void showRepliesCarriesTheSetItContinues() {
        for (Optional<SpeakerPlace> place : PLACES) {
            ShowRepliesPayload sent = replies(IDS, place, OptionalInt.of(5));
            RegistryFriendlyByteBuf buf = registryBuf();
            ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
            RegistryFriendlyByteBuf expected = asOlderServer(sent);
            writeIds(expected, IDS);
            Extras.write(expected, 3, body -> body.writeVarInt(5));
            assertArrayEquals(bytes(expected), bytes(buf), "the set it continues is extra field 3, after the ids: " + place);
            ShowRepliesPayload read = ShowRepliesPayload.STREAM_CODEC.decode(buf);
            assertEquals(OptionalInt.of(5), read.continues(), "with place " + place);
            assertEquals(sent, read);
            assertFalse(buf.isReadable());
        }
        RegistryFriendlyByteBuf asOlder = asOlderServer(replies(Optional.empty()));
        writeIds(asOlder, IDS);
        assertEquals(replies(Optional.empty()), ShowRepliesPayload.STREAM_CODEC.decode(asOlder), "a payload without it continues no set");
        assertFalse(asOlder.isReadable());
        RegistryFriendlyByteBuf unreadable = asOlderServer(replies(Optional.empty()));
        writeIds(unreadable, IDS);
        Extras.write(unreadable, 3, body -> {});
        assertEquals(replies(Optional.empty()), ShowRepliesPayload.STREAM_CODEC.decode(unreadable), "an empty field 3 continues no set");
        assertFalse(unreadable.isReadable());
    }

    @Test
    void showRepliesFromAnOlderServerHasNoIds() {
        for (Optional<SpeakerPlace> place : PLACES) {
            RegistryFriendlyByteBuf buf = asOlderServer(replies(place));
            assertEquals(replies(List.of("", "", ""), place), ShowRepliesPayload.STREAM_CODEC.decode(buf), "with place " + place);
            assertFalse(buf.isReadable());
        }
    }

    @Test
    void showRepliesIgnoresAMismatchedIdsField() {
        Optional<SpeakerPlace> block = Optional.of(new SpeakerPlace.Block(new BlockPos(3, 64, -9)));
        ShowRepliesPayload noIds = replies(List.of("", "", ""), block);
        RegistryFriendlyByteBuf twoForThree = asOlderServer(replies(block));
        writeIds(twoForThree, List.of("yes", "no"));
        assertEquals(noIds, ShowRepliesPayload.STREAM_CODEC.decode(twoForThree), "two ids for three replies: none, and the place");
        assertFalse(twoForThree.isReadable());
        RegistryFriendlyByteBuf cutShort = asOlderServer(replies(block));
        Extras.write(cutShort, 2, body -> {
            body.writeVarInt(3);
            body.writeUtf("yes");
        });
        assertEquals(noIds, ShowRepliesPayload.STREAM_CODEC.decode(cutShort), "a count of three with one id: none, and the place");
        assertFalse(cutShort.isReadable());
    }

    /**
     * A reply's id longer than the 32,767 characters a string may have on the wire, which nothing stops a reply built in Java
     * having, is sent as none, as from an older server: the payload is written all the same, and the other ids with it.
     */
    @Test
    void showRepliesSendsAnOverlongIdAsNone() {
        String longest = "a".repeat(FriendlyByteBuf.MAX_STRING_LENGTH);
        String tooLong = longest + "a";
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowRepliesPayload.STREAM_CODEC.encode(buf, replies(List.of("yes", tooLong, longest), Optional.empty()));
        assertEquals(replies(List.of("yes", "", longest), Optional.empty()), ShowRepliesPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void closeRepliesRoundTrips() {
        Optional<SpeakerPlace> point = Optional.of(new SpeakerPlace.Point(new Vec3(1.5, 64, -3.25)));
        for (CloseRepliesPayload sent : List.of(new CloseRepliesPayload(7, 2, Optional.empty()),
                new CloseRepliesPayload(7, -1, Optional.empty()), new CloseRepliesPayload(7, 2, point))) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            CloseRepliesPayload.STREAM_CODEC.encode(buf, sent);
            assertEquals(sent, CloseRepliesPayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        }
    }

    @Test
    void pickReplyRoundTrips() {
        PickReplyPayload sent = new PickReplyPayload(7, 1);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PickReplyPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(sent, PickReplyPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void anUnknownExtraFieldIsSkipped() {
        ShowRepliesPayload sent = replies(Optional.empty());
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 9, b -> b.writeUtf("from a later Barks"));
        assertEquals(sent, ShowRepliesPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    /**
     * A show payload, plain, with nothing for any extra field, or full, with something for each of fields 1 to 4; and with a
     * name that is the speaker's own or not.
     */
    private static ShowBarkPayload show(boolean full, boolean ownName) {
        ReaderValues values = full
                ? new ReaderValues(Map.of(new ValueRef.Player(), new Resolved.Of(BarkValue.text(Component.literal("Ann")))))
                : ReaderValues.EMPTY;
        return new ShowBarkPayload(full ? -1 : 12, 3, Component.literal("Breathe, <player>."), BarkShape.SHOUT,
                Identifier.fromNamespaceAndPath("barks", "angry"), Optional.of(Identifier.fromNamespaceAndPath("barks", "gruff")),
                10, 20, 60, 64.0f, OptionalInt.of(0xFF8800), true, Component.literal("Sensei"), values,
                full ? Optional.of(new SpeakerPlace.Block(new BlockPos(3, 64, -9))) : Optional.empty(),
                full ? Optional.of(new LinePart(1, 2)) : Optional.empty(),
                full ? Optional.of(new SceneCue(7, SceneCue.ASIDE)) : Optional.empty(), ownName);
    }

    private static final Identifier WOOD_SIGN = Identifier.fromNamespaceAndPath("mypack", "wood_sign");

    /** The payload with every component as it is, made with all nineteen, asking for this skin. */
    private static ShowBarkPayload skinned(ShowBarkPayload p, Optional<Identifier> skin) {
        return new ShowBarkPayload(p.entityId(), p.lineId(), p.text(), p.shape(), p.emotion(), p.voice(), p.thinkingTicks(),
                p.typingTicks(), p.holdTicks(), p.range(), p.tint(), p.copyToChat(), p.speakerName(), p.values(), p.place(), p.part(),
                p.cue(), p.ownName(), skin);
    }

    private static byte[] encoded(ShowBarkPayload show) {
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowBarkPayload.STREAM_CODEC.encode(buf, show);
        return bytes(buf);
    }

    /** A show payload as Barks 0.13.0 wrote it: the fixed fields, then whichever of extra fields 1 to 4 it has something for. */
    private static RegistryFriendlyByteBuf as013(ShowBarkPayload p) {
        RegistryFriendlyByteBuf buf = registryBuf();
        buf.writeVarInt(p.entityId());
        buf.writeVarInt(p.lineId());
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.text());
        buf.writeVarInt(p.shape().ordinal());
        Identifier.STREAM_CODEC.encode(buf, p.emotion());
        buf.writeBoolean(p.voice().isPresent());
        p.voice().ifPresent(voice -> Identifier.STREAM_CODEC.encode(buf, voice));
        buf.writeVarInt(p.thinkingTicks());
        buf.writeVarInt(p.typingTicks());
        buf.writeVarInt(p.holdTicks());
        buf.writeFloat(p.range());
        buf.writeBoolean(p.tint().isPresent());
        p.tint().ifPresent(buf::writeInt);
        buf.writeBoolean(p.copyToChat());
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.speakerName());
        if (!p.values().isEmpty()) {
            Extras.write(buf, 1, body -> ValueField.write(new RegistryFriendlyByteBuf(body, buf.registries(), buf.ids()), p.values()));
        }
        p.place().ifPresent(place -> Extras.write(buf, 2, place::write));
        p.part().ifPresent(part -> Extras.write(buf, 3, part::write));
        p.cue().ifPresent(cue -> Extras.write(buf, 4, cue::write));
        return buf;
    }

    /** A show payload as Barks 0.14.0 wrote it: as 0.13.0 did, then field 5, empty, if the name is the speaker's own. */
    private static RegistryFriendlyByteBuf as014(ShowBarkPayload p) {
        RegistryFriendlyByteBuf buf = as013(p);
        if (p.ownName()) {
            Extras.write(buf, 5, body -> {});
        }
        return buf;
    }

    /**
     * A show payload as an older Barks read it: the fixed fields, then extra fields 1 to {@code newest}, skipping any other, as
     * the extras format lets a reader do. Barks 0.13.0 knew fields 1 to 4, and 0.14.0 fields 1 to 5.
     *
     * @param newest the newest field the reader knows
     * @param skipped gets the number of each field skipped, in order
     */
    private static ShowBarkPayload readAsOlder(RegistryFriendlyByteBuf buf, int newest, List<Integer> skipped) {
        int entityId = buf.readVarInt();
        int lineId = buf.readVarInt();
        Component text = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        BarkShape shape = ShowBarkPayload.shapeOf(buf.readVarInt());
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
        Extras.read(buf, (field, body) -> {
            if (field > newest) {
                skipped.add(field);
                return;
            }
            switch (field) {
                case 1 -> values[0] = ValueField.read(new RegistryFriendlyByteBuf(body, buf.registries(), buf.ids()));
                case 2 -> place[0] = SpeakerPlace.read(body).orElse(null);
                case 3 -> part[0] = LinePart.read(body);
                case 4 -> cue[0] = SceneCue.read(body);
                case 5 -> ownName[0] = true;
                default -> skipped.add(field);
            }
        });
        return new ShowBarkPayload(entityId, lineId, text, shape, emotion, voice, thinking, typing, hold, range, tint, copyToChat,
                speakerName, values[0], Optional.ofNullable(place[0]), Optional.ofNullable(part[0]), Optional.ofNullable(cue[0]),
                ownName[0]);
    }

    /** Whether the name is the speaker's own round-trips, both ways, on a plain line and on one with every other extra field. */
    @Test
    void anOwnNameRoundTrips() {
        for (boolean full : new boolean[] {false, true}) {
            for (boolean own : new boolean[] {false, true}) {
                ShowBarkPayload sent = show(full, own);
                RegistryFriendlyByteBuf buf = registryBuf();
                ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
                ShowBarkPayload read = ShowBarkPayload.STREAM_CODEC.decode(buf);
                assertEquals(sent, read, "a line with its own name " + own + " round-trips, full " + full);
                assertEquals(own, read.ownName(), "and reads back its own name as " + own + ", full " + full);
                assertFalse(buf.isReadable(), "and is read to its end");
            }
        }
    }

    /**
     * A line whose name isn't the speaker's own writes no field 5, so it has the very bytes 0.13.0 sent; one whose name is
     * adds field 5, with an empty body, after the others. A payload made with the seventeen components 0.13.0 had is a line
     * whose name isn't its own.
     */
    @Test
    void aLineWithoutAnOwnNameWritesNoFieldFive() {
        for (boolean full : new boolean[] {false, true}) {
            assertArrayEquals(bytes(as013(show(full, false))), encoded(show(full, false)),
                    "a name that isn't the speaker's own has 0.13.0's bytes, full " + full);
            RegistryFriendlyByteBuf expected = as013(show(full, true));
            Extras.write(expected, 5, body -> {});
            assertArrayEquals(bytes(expected), encoded(show(full, true)), "an own name is field 5, empty, last, full " + full);
        }
        ShowBarkPayload old = show(true, true);
        ShowBarkPayload made = new ShowBarkPayload(old.entityId(), old.lineId(), old.text(), old.shape(), old.emotion(), old.voice(),
                old.thinkingTicks(), old.typingTicks(), old.holdTicks(), old.range(), old.tint(), old.copyToChat(), old.speakerName(),
                old.values(), old.place(), old.part(), old.cue());
        assertEquals(show(true, false), made, "the seventeen components make a line whose name isn't its own");
    }

    /** A reader on 0.13.0, which doesn't know field 5, skips it and reads every other field as sent. */
    @Test
    void aReaderThatDoesNotKnowFieldFiveSkipsIt() {
        for (boolean full : new boolean[] {false, true}) {
            RegistryFriendlyByteBuf buf = registryBuf();
            ShowBarkPayload.STREAM_CODEC.encode(buf, show(full, true));
            List<Integer> skipped = new ArrayList<>();
            assertEquals(show(full, false), readAsOlder(buf, 4, skipped), "0.13.0 reads every other field as sent, full " + full);
            assertEquals(List.of(5), skipped, "having skipped field 5 alone, full " + full);
            assertFalse(buf.isReadable(), "and reads to the end, full " + full);
        }
        assertTrue(show(false, true).ownName(), "the line sent had a name of its own");
    }

    /** The skin a line asks for round-trips, on a plain line and on one with every other extra field. */
    @Test
    void theSkinRoundTrips() {
        for (boolean full : new boolean[] {false, true}) {
            ShowBarkPayload sent = skinned(show(full, full), Optional.of(WOOD_SIGN));
            RegistryFriendlyByteBuf buf = registryBuf();
            ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
            ShowBarkPayload read = ShowBarkPayload.STREAM_CODEC.decode(buf);
            assertEquals(sent, read, "a line asking for a skin round-trips, full " + full);
            assertEquals(Optional.of(WOOD_SIGN), read.skin(), "and reads back its skin, full " + full);
            assertFalse(buf.isReadable(), "and is read to its end, full " + full);
        }
    }

    /**
     * A line that asks for no skin, as one made with the eighteen components 0.14.0 had does, writes no field 6, so it has the
     * very bytes 0.14.0 sent; one that asks for a skin adds field 6, its id as a string, after the others.
     */
    @Test
    void noSkinWritesNoField6() {
        for (boolean full : new boolean[] {false, true}) {
            for (boolean own : new boolean[] {false, true}) {
                ShowBarkPayload made = show(full, own);
                assertEquals(Optional.empty(), made.skin(), "the eighteen components make a line that asks for no skin");
                assertArrayEquals(bytes(as014(made)), encoded(made), "no skin has 0.14.0's bytes, full " + full + ", own " + own);
                RegistryFriendlyByteBuf expected = as014(made);
                Extras.write(expected, 6, body -> body.writeUtf("mypack:wood_sign"));
                assertArrayEquals(bytes(expected), encoded(skinned(made, Optional.of(WOOD_SIGN))),
                        "a skin is field 6, its id as a string, last, full " + full + ", own " + own);
            }
        }
    }

    /** A reader on 0.14.0, which doesn't know field 6, skips it and reads every other field as sent. */
    @Test
    void anOlderReaderSkipsTheSkin() {
        for (boolean full : new boolean[] {false, true}) {
            for (boolean own : new boolean[] {false, true}) {
                RegistryFriendlyByteBuf buf = registryBuf();
                ShowBarkPayload.STREAM_CODEC.encode(buf, skinned(show(full, own), Optional.of(WOOD_SIGN)));
                List<Integer> skipped = new ArrayList<>();
                assertEquals(show(full, own), readAsOlder(buf, 5, skipped),
                        "0.14.0 reads every other field as sent, full " + full + ", own " + own);
                assertEquals(List.of(6), skipped, "having skipped field 6 alone, full " + full + ", own " + own);
                assertFalse(buf.isReadable(), "and reads to the end, full " + full + ", own " + own);
            }
        }
    }

    /** A skin field this version can't read, an id it refuses or a body cut short, costs the skin and never the line. */
    @Test
    void aSkinThisVersionCannotReadIsNone() {
        List<Consumer<FriendlyByteBuf>> bodies = List.of(b -> b.writeUtf("Wood Sign"), b -> b.writeVarInt(40));
        for (Consumer<FriendlyByteBuf> body : bodies) {
            RegistryFriendlyByteBuf buf = as014(show(true, true));
            Extras.write(buf, 6, body);
            assertEquals(show(true, true), ShowBarkPayload.STREAM_CODEC.decode(buf), "the line reads without a skin");
            assertFalse(buf.isReadable(), "and is read to its end");
        }
    }
}
