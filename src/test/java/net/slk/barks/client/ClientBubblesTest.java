package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkValue;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.LinePart;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.MessageFormatter;

class ClientBubblesTest {
    @AfterEach
    void unfreeze() {
        ClientBubbles.unfreeze();
    }

    @Test
    void boldTagMakesItsGlyphsBoldOverTheirOwnStyle() {
        Style red = Style.EMPTY.withColor(ChatFormatting.RED);
        ParsedLine<Style> line = ClientBubbles.parse(
                Component.literal("a <b>b").append(Component.literal("c</b>d").setStyle(red)));
        assertEquals("a bcd", line.plainText());
        assertEquals(Style.EMPTY, line.glyphs().get(0).style());
        assertEquals(Style.EMPTY.withBold(true), line.glyphs().get(2).style());
        assertEquals(red.withBold(true), line.glyphs().get(3).style());
        assertEquals(red, line.glyphs().get(4).style());
    }

    @Test
    void aTagTheServerListedIsDroppedAcrossStyleRuns() {
        Style red = Style.EMPTY.withColor(ChatFormatting.RED);
        ParsedLine<Style> line = ClientBubbles.parse(
                Component.literal("a <glow>b").append(Component.literal("c</glow>d").setStyle(red)), Set.of("glow"));
        assertEquals("a bcd", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
        assertEquals(red, line.glyphs().get(3).style());
    }

    /**
     * A part of a line cut by {@code <next>} is the part of the client's own translation: one with more parts than the
     * server's joins the extra ones onto its last, and one with fewer has nothing for a part it lacks. A tag left open at a
     * {@code <next>} doesn't carry over.
     */
    @Test
    void aPartIsPickedFromTheClientsOwnTranslation() {
        Component more = Component.literal("<red>Un<next>deux<next>trois<next>quatre");
        Optional<ParsedLine<Style>> first = ClientBubbles.parsePart(more, new LinePart(0, 3), ReaderValues.EMPTY);
        assertEquals("Un", first.orElseThrow().plainText());
        assertEquals("deux", ClientBubbles.parsePart(more, new LinePart(1, 3), ReaderValues.EMPTY).orElseThrow().plainText());
        assertEquals(Style.EMPTY, ClientBubbles.parsePart(more, new LinePart(1, 3), ReaderValues.EMPTY).orElseThrow().glyphs().getFirst().style(),
                "the <red> of the first part stops at its <next>");
        assertEquals("trois quatre", ClientBubbles.parsePart(more, new LinePart(2, 3), ReaderValues.EMPTY).orElseThrow().plainText(),
                "the extra parts are joined with a space, as in chat");
        Component fewer = Component.literal("Un<next>deux");
        assertEquals(Optional.empty(), ClientBubbles.parsePart(fewer, new LinePart(2, 3), ReaderValues.EMPTY));
        assertEquals(List.of("Un", "deux"), ClientBubbles.parseParts(fewer, ReaderValues.EMPTY).stream().map(ParsedLine::plainText).toList(),
                "the whole line, for the chat copy, is every part of the client's own");
    }

    /** A translation with a {@code <next>} where the server's line has none shows a space there, so no words run together. */
    @Test
    void aStrayNextInTheClientsTranslationIsASpace() {
        assertEquals("why. And then", ClientBubbles.parse(Component.literal("why.<next>And then"), ReaderValues.EMPTY).plainText());
    }

    /** A part of the client's own translation with nothing to show but markup has no bubble, as the server skips such a part. */
    @Test
    void aPartOfMarkupAloneShowsNothing() {
        Component line = Component.literal("<red></red><next>Two");
        assertEquals(Optional.empty(), ClientBubbles.parsePart(line, new LinePart(0, 2), ReaderValues.EMPTY));
        assertEquals("Two", ClientBubbles.parsePart(line, new LinePart(1, 2), ReaderValues.EMPTY).orElseThrow().plainText());
    }

    /**
     * A cut line keeps the glyphs it had typed and ends in a dash after its last letter, in that letter's style; one cut before
     * any has just the dash.
     */
    @Test
    void aCutLineEndsInADashInItsLastGlyphsStyle() {
        Style red = Style.EMPTY.withColor(ChatFormatting.RED);
        ParsedLine<Style> line = ClientBubbles.parse(Component.literal("Wait, I ").append(Component.literal("want").setStyle(red)));
        ParsedLine<Style> cut = ClientBubbles.cutLine(line, 10);
        assertEquals("Wait, I wa\u2014", cut.plainText());
        assertEquals(red, cut.glyphs().getLast().style());
        assertEquals(line.glyphs().get(9).look().paint(), cut.glyphs().getLast().look().paint());
        assertEquals("\u2014", ClientBubbles.cutLine(line, 0).plainText());
        assertEquals("Wait, I want\u2014", ClientBubbles.cutLine(line, 12).plainText());
        assertEquals("Wait, I\u2014", ClientBubbles.cutLine(line, 8).plainText(), "the dash goes after the last letter, not a space");
        assertEquals(Style.EMPTY, ClientBubbles.cutLine(line, 8).glyphs().getLast().style());
    }

    /**
     * An unknown tag's warning says where the tag is. One that only a markup value holds isn't in the line's text, so the warning
     * names the value and quotes its text; one in the line's own text quotes the line, as before.
     */
    @Test
    void anUnknownTagInAMarkupValueIsTracedToTheValue() {
        ReaderValues values = new ReaderValues(Map.of(new ValueRef.Mod("synergy:grade"),
                new Resolved.Of(BarkValue.markup(Component.literal("A</gold><glow>B")))));
        Component line = Component.literal("<gold><value:synergy:grade></gold> <shine>");
        assertEquals(Set.of("gold", "glow", "shine"), ClientBubbles.parse(line, values).unknownTags());
        String inValue = "value synergy:grade, \"A</gold><glow>B\"";
        assertEquals(inValue, ClientBubbles.unknownTagSource("gold", line, values), "a stray closing tag in the value");
        assertEquals(inValue, ClientBubbles.unknownTagSource("glow", line, values), "an unknown tag in the value");
        assertEquals("\"<gold><value:synergy:grade></gold> <shine>\"", ClientBubbles.unknownTagSource("shine", line, values),
                "the line's own unknown tag");
    }

    /**
     * A custom arrival that opens the bubble before typing holds the text back as long on the client as the server timed it,
     * when the server's hello names its effect. Without a hello the client times it by its fallback, which doesn't hold the
     * text back.
     */
    @Test
    void aCustomArrivalTheServerTimesDelaysTypingOnTheClient() {
        Identifier open = Identifier.fromNamespaceAndPath("test", "open");
        BarkEmotion emotion = BarkEmotion.builder(Identifier.fromNamespaceAndPath("test", "opening"))
                .arrive(BarkArrival.fade())
                .custom(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, open))
                .build();
        int thinking = 5;
        ShowBarkPayload payload = new ShowBarkPayload(7, 1, Component.literal("Hello."), BarkShape.SPEECH, emotion.id(),
                Optional.empty(), thinking, 20, 40, 24f, OptionalInt.empty(), false, Component.empty(), ReaderValues.EMPTY,
                Optional.empty(), Optional.empty(), Optional.empty());
        try {
            ClientHandshake.received(new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(),
                    Map.of(open.toString(), new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, true, 1f))));
            assertEquals(thinking + 12, ClientBubbles.typingFrom(payload, emotion), "typing waits for the arrival");
            ClientHandshake.reset();
            assertEquals(thinking, ClientBubbles.typingFrom(payload, emotion), "a fade doesn't hold the text back");
        } finally {
            ClientHandshake.reset();
        }
    }

    /**
     * A bubble leaves over its custom leaving's ticks only on a client that can draw it: the server names its effect, and
     * this client has its code. Without the code it leaves over the fallback's ticks, and under reduced motion over the
     * quick fade.
     */
    @Test
    void aClientWithoutTheCodeLeavesWithTheFallbackTicks() {
        BarkEffect drift = BarkEffects.register(BarkEffect.leaving(Identifier.fromNamespaceAndPath("client_bubbles_test",
                "drift")).ticks(30));
        BarkEffect sink = BarkEffects.register(BarkEffect.leaving(Identifier.fromNamespaceAndPath("client_bubbles_test",
                "sink")).ticks(30));
        BarkClientEffects.registerBubbleEffect(sink.id(), bubble -> { });
        BarkLeaving fallback = BarkLeaving.shrink().ticks(12);
        BarkEmotion withoutCode = BarkEmotion.builder(Identifier.fromNamespaceAndPath("client_bubbles_test", "drifting"))
                .leave(fallback).custom(BarkCustomMove.of(drift)).build();
        BarkEmotion withCode = BarkEmotion.builder(Identifier.fromNamespaceAndPath("client_bubbles_test", "sinking"))
                .leave(fallback).custom(BarkCustomMove.of(sink).setting(BarkEffect.TICKS, 24.4f)).build();
        try {
            ClientHandshake.received(new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(),
                    Map.of(drift.id().toString(), EffectTiming.of(drift), sink.id().toString(), EffectTiming.of(sink))));
            assertEquals(12, ClientBubbles.leaveTicks(withoutCode, CustomMoves.of(withoutCode, ClientHandshake.effectTimings()),
                    false));
            assertEquals(24, ClientBubbles.leaveTicks(withCode, CustomMoves.of(withCode, ClientHandshake.effectTimings()),
                    false), "the move's own ticks, as the server rounds them");
            assertEquals(BubbleTimeline.FADE_OUT_TICKS, ClientBubbles.leaveTicks(withCode,
                    CustomMoves.of(withCode, ClientHandshake.effectTimings()), true));
            ClientHandshake.reset();
            assertEquals(12, ClientBubbles.leaveTicks(withCode, CustomMoves.of(withCode, ClientHandshake.effectTimings()),
                    false), "a server that doesn't name it times the fallback");
        } finally {
            ClientHandshake.reset();
        }
    }

    /**
     * A custom emphasis the server's hello names types its words at its own speed on the client, as the server timed them:
     * at 0.5 an emphasised letter takes twice as long, so the letter before it shows sooner. Without a hello the client times
     * the line by the fallback, which here doesn't slow it.
     */
    @Test
    void aCustomEmphasisTheServerTimesSlowsTypingOnTheClient() {
        BarkEffect slow = BarkEffects.register(BarkEffect.emphasis(Identifier.fromNamespaceAndPath("client_bubbles_test", "slow"))
                .typingSpeed(0.5f));
        BarkEmotion emotion = BarkEmotion.builder(Identifier.fromNamespaceAndPath("client_bubbles_test", "slowing"))
                .emphasis(BarkEmphasis.nothing()).custom(BarkCustomMove.of(slow)).build();
        List<Glyph<Style>> glyphs = ClientBubbles.parse(Component.literal("a<em>b</em>c")).glyphs();
        try {
            ClientHandshake.received(new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(),
                    Map.of(slow.id().toString(), EffectTiming.of(slow))));
            TypingSchedule timed = ClientBubbles.schedule(glyphs, 12, emotion);
            assertEquals(3.0, timed.time(0), 1e-9, "weights 1, 2 and 1 share the 12 ticks");
            assertEquals(9.0, timed.time(1), 1e-9);
            ClientHandshake.reset();
            TypingSchedule fallback = ClientBubbles.schedule(glyphs, 12, emotion);
            assertEquals(4.0, fallback.time(0), 1e-9, "the fallback's emphasis types at the line's speed");
            assertEquals(8.0, fallback.time(1), 1e-9);
        } finally {
            ClientHandshake.reset();
        }
    }

    /** A custom leaving that threw is off, so the bubble leaves over its fallback's ticks. */
    @Test
    void aSwitchedOffLeavingLeavesWithTheFallbackTicks() {
        BarkEffect sag = BarkEffects.register(BarkEffect.leaving(Identifier.fromNamespaceAndPath("client_bubbles_test", "sag"))
                .ticks(30));
        BarkClientEffects.registerBubbleEffect(sag.id(), bubble -> { });
        BarkLeaving fallback = BarkLeaving.sink().ticks(12);
        BarkEmotion emotion = BarkEmotion.builder(Identifier.fromNamespaceAndPath("client_bubbles_test", "sagging"))
                .leave(fallback).custom(BarkCustomMove.of(sag)).build();
        try {
            ClientHandshake.received(new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(),
                    Map.of(sag.id().toString(), EffectTiming.of(sag))));
            CustomMoves moves = CustomMoves.of(emotion, ClientHandshake.effectTimings());
            assertEquals(30, ClientBubbles.leaveTicks(emotion, moves, false), "on, it leaves over its own ticks");
            EffectGuard.failed(sag.id(), new RuntimeException("test"));
            assertEquals(fallback.ticks(), ClientBubbles.leaveTicks(emotion, moves, false));
        } finally {
            EffectGuard.reset();
            ClientHandshake.reset();
        }
    }

    @Test
    void aFrozenClockHoldsItsPartialTick() {
        ClientBubbles.freezeAt(7, 2f / 3);
        assertEquals(7, ClientBubbles.now());
        assertEquals(2f / 3, ClientBubbles.partialTick(0.9f));
    }

    @Test
    void freezingWithoutAPartialDrawsAtZero() {
        ClientBubbles.freezeAt(7);
        assertEquals(0f, ClientBubbles.partialTick(0.9f));
    }

    @Test
    void unfreezingPassesTheFramesPartialThrough() {
        ClientBubbles.freezeAt(7, 0.5f);
        ClientBubbles.unfreeze();
        assertEquals(0.4f, ClientBubbles.partialTick(0.4f));
    }

    @Test
    void aPartialOutsideATickIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> ClientBubbles.freezeAt(7, 1f));
        assertThrows(IllegalArgumentException.class, () -> ClientBubbles.freezeAt(7, -0.1f));
        assertThrows(IllegalArgumentException.class, () -> ClientBubbles.freezeAt(7, Float.NaN));
    }

    /** An unknown tag's warning quotes at most 120 characters of a long line, and an ellipsis where it cuts it. */
    @Test
    void unknownTagSourceQuotesAtMost120Characters() {
        Component line = Component.literal("<shine>" + "x".repeat(100_000));
        String source = ClientBubbles.unknownTagSource("shine", line, ReaderValues.EMPTY);
        assertTrue(source.length() <= 130, source.length() + " characters");
        assertEquals("\"<shine>" + "x".repeat(113) + "\u2026\"", source);
    }

    /**
     * A line's warnings are each logged once, and at most {@link ClientBubbles#MAX_WARNINGS} of them on a server, unknown
     * tags, unknown items and missing values together. After the last, one line says no more are. Leaving the server starts
     * them again.
     */
    @Test
    void warningsStopAtTheCap() {
        List<String> logged = new ArrayList<>();
        ClientBubbles.WarnSink log = ClientBubbles.warnSink;
        ClientBubbles.warnSink = (format, arguments) -> logged.add(MessageFormatter.arrayFormat(format, arguments).getMessage());
        ClientBubbles.resetWarnings();
        try {
            Component twice = Component.literal("<glow>a<glow>b");
            ClientBubbles.warn(ClientBubbles.parse(twice, ReaderValues.EMPTY), twice, ReaderValues.EMPTY);
            ClientBubbles.warn(ClientBubbles.parse(twice, ReaderValues.EMPTY), twice, ReaderValues.EMPTY);
            assertEquals(List.of("Unknown bark tag <glow>: it shows as text (in \"<glow>a<glow>b\")"), logged, "each tag once");
            StringBuilder tags = new StringBuilder();
            for (int i = 0; i < 1000; i++) {
                tags.append("<t").append(i).append('>');
            }
            Component line = Component.literal(tags.toString());
            ClientBubbles.warn(ClientBubbles.parse(line, ReaderValues.EMPTY), line, ReaderValues.EMPTY);
            assertEquals(ClientBubbles.MAX_WARNINGS + 1, logged.size());
            assertEquals("Further unknown bark tags, items and values aren't logged on this server", logged.getLast());
            assertTrue(logged.stream().allMatch(message -> message.length() < 200), "each quotes little of the line");
            Component missing = Component.literal("<value:a:b>");
            ClientBubbles.warn(ClientBubbles.parse(missing, ReaderValues.EMPTY), missing, ReaderValues.EMPTY);
            assertEquals(ClientBubbles.MAX_WARNINGS + 1, logged.size(), "a missing value is past the cap too");
            // Leaving the server, as BarksFabricClient's reset does, starts the warnings again, and the tags seen before too.
            ClientBubbles.resetWarnings();
            ClientBubbles.warn(ClientBubbles.parse(missing, ReaderValues.EMPTY), missing, ReaderValues.EMPTY);
            ClientBubbles.warn(ClientBubbles.parse(twice, ReaderValues.EMPTY), twice, ReaderValues.EMPTY);
            assertEquals(List.of("No value for <value:a:b> in a bark: it shows ? (in \"<value:a:b>\")",
                    "Unknown bark tag <glow>: it shows as text (in \"<glow>a<glow>b\")"),
                    logged.subList(ClientBubbles.MAX_WARNINGS + 1, logged.size()));
        } finally {
            ClientBubbles.warnSink = log;
            ClientBubbles.resetWarnings();
        }
    }

    /** Where a line's unknown tags are is worked out once for the line, however many of them it holds. */
    @Test
    void aLinesWarningSourceIsWorkedOutOnce() {
        List<String> logged = new ArrayList<>();
        ClientBubbles.WarnSink log = ClientBubbles.warnSink;
        ClientBubbles.warnSink = (format, arguments) -> logged.add(format);
        ClientBubbles.resetWarnings();
        try {
            StringBuilder tags = new StringBuilder();
            for (int i = 0; i < 50; i++) {
                tags.append("<w").append(i).append('>');
            }
            Component line = Component.literal(tags.toString());
            long before = ClientBubbles.sourceParses();
            ClientBubbles.warn(ClientBubbles.parse(line, ReaderValues.EMPTY), line, ReaderValues.EMPTY);
            assertEquals(50, logged.size());
            assertEquals(1, ClientBubbles.sourceParses() - before, "the line is parsed again once, for all 50 warnings");
        } finally {
            ClientBubbles.warnSink = log;
            ClientBubbles.resetWarnings();
        }
    }

    /** A bubble of a line, with nothing to draw: only its line id and its timeline count for the speakers kept. */
    private static SpeakerBubbles.Entry<ClientBubble> bubble(int lineId) {
        return new SpeakerBubbles.Entry<>(lineId, null, new BubbleTimeline(ClientBubbles.now(), 0, 0, 20, 60, 10));
    }

    /**
     * A server can't make the client keep bubbles for any number of speakers: past {@link ClientBubbles#MAX_SPEAKERS}, the
     * speaker whose newest bubble is oldest is dropped, so 10,000 speakers shown leave the last 256.
     */
    @Test
    void keepsAtMost256Speakers() {
        try {
            for (int i = 0; i < 10_000; i++) {
                assertTrue(ClientBubbles.keep(new ClientSpeaker.OfEntity(i), bubble(i)));
            }
            assertEquals(256, ClientBubbles.MAX_SPEAKERS);
            assertEquals(ClientBubbles.MAX_SPEAKERS, ClientBubbles.all().size());
            assertEquals(1, ClientBubbles.forEntity(9_999).size(), "the newest is kept");
            assertEquals(1, ClientBubbles.forEntity(10_000 - 256).size(), "and the oldest of the last 256");
            assertEquals(List.of(), ClientBubbles.forEntity(10_000 - 257), "the one before them is dropped");
        } finally {
            ClientBubbles.clear();
            ClientReplies.clear();
        }
    }

    /**
     * The speaker dropped is the one whose newest bubble is oldest, not the one that first showed, and its replies go with
     * it, so nothing of it is left to grow.
     */
    @Test
    void theSpeakerShownALineLeastLatelyIsDroppedWithItsReplies() {
        try {
            for (int i = 0; i < ClientBubbles.MAX_SPEAKERS; i++) {
                ClientBubbles.keep(new ClientSpeaker.OfEntity(i), bubble(i));
            }
            ClientSpeaker first = new ClientSpeaker.OfEntity(0);
            ClientSpeaker second = new ClientSpeaker.OfEntity(1);
            ClientReplies.show(5, second, 1, List.of(new ClientReplies.Reply("yes", null, true)), OptionalInt.empty());
            assertFalse(ClientBubbles.keep(first, bubble(0)), "a line the speaker shows already isn't added again");
            assertTrue(ClientBubbles.keep(first, bubble(1_000)), "the first speaker says another line");
            assertTrue(ClientBubbles.keep(new ClientSpeaker.OfEntity(9_000), bubble(9_000)), "a speaker past the cap");
            assertEquals(ClientBubbles.MAX_SPEAKERS, ClientBubbles.all().size());
            assertEquals(2, ClientBubbles.forSpeaker(first).size(), "the first is kept, its newest line the newest but one");
            assertEquals(List.of(), ClientBubbles.forSpeaker(second), "the second is dropped");
            assertNull(ClientReplies.under(second), "and its replies with it");
            assertEquals(Map.of(), ClientReplies.all());
            assertNotNull(ClientBubbles.entry(new ClientSpeaker.OfEntity(9_000), 9_000));
        } finally {
            ClientBubbles.clear();
            ClientReplies.clear();
        }
    }
}
