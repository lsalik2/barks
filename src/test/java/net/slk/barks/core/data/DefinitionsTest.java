package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.IntFunction;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.BarkTypingReaction;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.DefinitionsPayload;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The definitions a client received: they win over local ones, and a payload built from definitions decodes back. */
class DefinitionsTest {
    private static final Identifier CALM = Identifier.fromNamespaceAndPath("mymod", "calm");
    private static final BarkEmotion LOCAL = BarkEmotions.register(BarkEmotion.builder(CALM).edge(BarkEdge.puffy()).build());

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void clear() {
        Definitions.clearReceived();
        Definitions.set(BarksData.EMPTY);
    }

    /** Collects what the barks logger logs while it is attached. */
    private static final class Log extends AbstractAppender {
        final List<String> lines = new CopyOnWriteArrayList<>();

        Log() {
            super("DefinitionsTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            ((Logger) LogManager.getLogger("barks")).addAppender(this);
        }

        void detach() {
            ((Logger) LogManager.getLogger("barks")).removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            lines.add(event.getLevel() + " " + event.getMessage().getFormattedMessage());
        }
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("mymod", path);
    }

    /** The ids in what is sent, in order, of this test's namespace: other tests may register emotions of their own. */
    private static List<String> ids(List<String> sent) {
        return sent.stream().map(json -> JsonParser.parseString(json).getAsJsonObject().get("id").getAsString())
                .filter(id -> id.startsWith("mymod:")).toList();
    }

    @Test
    void aDefinitionThatCannotEncodeIsLeftOutAndTheRestAreSent() {
        BarkEmotion fine = BarkEmotion.builder(id("fine")).edge(BarkEdge.spiky()).build();
        BarkEmotion throwing = BarkEmotion.builder(id("throwing")).build();
        BarkEmotion failing = BarkEmotion.builder(id("failing")).build();
        BarkVoice hum = BarkVoice.builder(id("hum"), net.minecraft.sounds.SoundEvent.createVariableRangeEvent(id("hum_sound"))).build();
        Definitions.set(new BarksData(Map.of(fine.id(), fine, throwing.id(), throwing, failing.id(), failing), Map.of(hum.id(), hum),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(), List.of(), List.of()));
        // One codec throws as it encodes, as a bug would, and one gives an error: neither may stop the others being sent.
        Codec<BarkEmotion> throws_ = Codec.STRING.xmap(text -> fine, emotion -> {
            throw new IllegalStateException("a deliberately throwing codec");
        });
        Codec<BarkEmotion> errs = Codec.STRING.flatComapMap(text -> fine, emotion -> DataResult.error(() -> "a deliberately failing codec"));
        Function<Identifier, Codec<BarkEmotion>> emotions = id -> id.equals(throwing.id()) ? throws_
                : id.equals(failing.id()) ? errs : EmotionFiles.codec(id);
        Log log = new Log();
        DefinitionsPayload sent;
        try {
            sent = Definitions.toSend(BarksProtocol.CURRENT, emotions, VoiceFiles::codec);
        } finally {
            log.detach();
        }
        assertEquals(List.of("mymod:calm", "mymod:fine"), ids(sent.emotions()), "the Java-registered and the file's emotion that encode");
        assertEquals(List.of("mymod:hum"), ids(sent.voices()));
        assertEquals(2, log.lines.size(), log.lines.toString());
        assertTrue(log.lines.stream().anyMatch(line -> line.startsWith("ERROR ") && line.contains("emotion mymod:failing")
                && line.contains("a deliberately failing codec")), log.lines.toString());
        assertTrue(log.lines.stream().anyMatch(line -> line.startsWith("ERROR ") && line.contains("emotion mymod:throwing")
                && line.contains("a deliberately throwing codec")), log.lines.toString());
    }

    @Test
    void receivedDefinitionsWinOverLocalOnes() {
        assertEquals(LOCAL, BarkEmotions.get(CALM).orElseThrow());
        Definitions.received(new DefinitionsPayload(List.of("{\"id\":\"mymod:calm\",\"edge\":\"spiky\"}"), List.of()));
        assertEquals(BarkEdge.spiky(), BarkEmotions.get(CALM).orElseThrow().edge(), "the received one answers");
        Definitions.clearReceived();
        assertEquals(LOCAL, BarkEmotions.get(CALM).orElseThrow(), "after clearing, the local one answers");
    }

    @Test
    void receivedVoicesAnswerToo() {
        Identifier hum = Identifier.fromNamespaceAndPath("mymod", "hum");
        Definitions.received(new DefinitionsPayload(List.of(),
                List.of("{\"id\":\"mymod:hum\",\"sound\":\"minecraft:entity.villager.ambient\",\"pitch\":0.5}")));
        assertEquals(0.5f, BarkVoices.get(hum).orElseThrow().pitch());
        Definitions.clearReceived();
        assertTrue(BarkVoices.get(hum).isEmpty());
    }

    @Test
    void aDefinitionThatDoesNotDecodeIsSkippedAndTheRestKept() {
        Definitions.received(new DefinitionsPayload(
                List.of("not json", "{\"edge\":\"spiky\"}", "{\"id\":\"mymod:calm\",\"arrival\":\"zoom\"}", "{\"id\":\"mymod:calm\",\"edge\":\"spiky\"}"),
                List.of()));
        assertEquals(BarkEdge.spiky(), BarkEmotions.get(CALM).orElseThrow().edge());
    }

    @Test
    void anEmotionWithACustomMoveTheClientDoesNotKnowKeepsItsOtherParts() {
        Definitions.received(new DefinitionsPayload(
                List.of("{\"id\":\"mymod:uncanny\",\"text_motion\":\"nomod:x\",\"arrival\":\"pop\"}"), List.of()));
        BarkEmotion emotion = Definitions.receivedEmotion(id("uncanny")).orElseThrow(() -> new AssertionError("the emotion was skipped"));
        assertEquals(BarkArrival.pop(), emotion.arrival());
        assertEquals(Identifier.fromNamespaceAndPath("nomod", "x"), emotion.custom(BarkEffect.Kind.TEXT_MOTION).orElseThrow().id(),
                "a client keeps a custom move it has no effect for, and draws its fallback");
    }

    @Test
    void whatIsSentRoundTrips() {
        BarkVoice voice = BarkVoice.builder(Identifier.fromNamespaceAndPath("mymod", "roundtrip"),
                net.minecraft.sounds.SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", "entity.villager.ambient")))
                .pitch(0.7f).build();
        DefinitionsPayload payload = Definitions.payloadOf(List.of(LOCAL), List.of(voice));
        Definitions.received(payload);
        assertEquals(LOCAL, BarkEmotions.get(CALM).orElseThrow());
        assertEquals(voice.pitch(), BarkVoices.get(voice.id()).orElseThrow().pitch());
    }

    /** An emotion with mods' moves in two parts, one with settings and a fallback of Barks's own with settings. */
    private static final BarkEmotion UNCANNY = BarkEmotion.builder(id("uncanny_sent"))
            .textMotion(BarkTextMotion.shake().amount(2))
            .custom(BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, nomod("sway")).setting("height", 2))
            .custom(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, nomod("zap")))
            .bubbleMotion(BarkBubbleMotion.bob())
            .build();

    /** An id of a mod this side doesn't have. */
    private static Identifier nomod(String path) {
        return Identifier.fromNamespaceAndPath("nomod", path);
    }

    /** Makes the files' definitions just these. */
    private static void files(List<BarkEmotion> emotions, List<BarkVoice> voices) {
        Map<Identifier, BarkEmotion> byId = new HashMap<>();
        emotions.forEach(e -> byId.put(e.id(), e));
        Map<Identifier, BarkVoice> voicesById = new HashMap<>();
        voices.forEach(v -> voicesById.put(v.id(), v));
        Definitions.set(new BarksData(byId, voicesById, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                List.of(), List.of()));
    }

    /** The JSON of the emotion with this id in what is sent. */
    private static String sentJson(DefinitionsPayload sent, Identifier id) {
        return sent.emotions().stream()
                .filter(json -> JsonParser.parseString(json).getAsJsonObject().get("id").getAsString().equals(id.toString()))
                .findFirst().orElseThrow(() -> new AssertionError(id + " was not sent"));
    }

    /**
     * A client before 0.16 knows no mod's move, so it gets each emotion with Barks's own moves in their place, in the form it
     * reads. A client on protocol 9 gets the mods' moves, and draws their fallbacks itself when it must.
     */
    @Test
    void readersBeforeNineGetFallbacksInPlace() {
        files(List.of(UNCANNY), List.of());
        String older = sentJson(Definitions.toSend(BarksProtocol.EIGHTH), UNCANNY.id());
        assertFalse(older.contains("nomod:"), "no mod's move: " + older);
        Definitions.received(new DefinitionsPayload(List.of(older), List.of()));
        assertEquals(UNCANNY.withFallbacks(), Definitions.receivedEmotion(UNCANNY.id()).orElseThrow());

        String current = sentJson(Definitions.toSend(BarksProtocol.NINTH), UNCANNY.id());
        assertTrue(current.contains("nomod:sway") && current.contains("nomod:zap"), current);
        Definitions.received(new DefinitionsPayload(List.of(current), List.of()));
        assertEquals(UNCANNY, Definitions.receivedEmotion(UNCANNY.id()).orElseThrow());
        assertEquals(sentJson(Definitions.toSend(), UNCANNY.id()), current, "toSend() is what the current protocol gets");
    }

    @Test
    void whatIsSentToAnOlderReaderRoundTrips() {
        BarkVoice voice = BarkVoice.builder(id("older_voice"), net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                Identifier.fromNamespaceAndPath("minecraft", "entity.villager.ambient"))).pitch(0.7f).build();
        files(List.of(UNCANNY), List.of(voice));
        Definitions.received(Definitions.toSend(BarksProtocol.SEVENTH));
        assertEquals(UNCANNY.withFallbacks(), BarkEmotions.get(UNCANNY.id()).orElseThrow());
        assertEquals(LOCAL, BarkEmotions.get(CALM).orElseThrow(), "an emotion with no mod's move is sent as it is");
        assertEquals(voice.pitch(), BarkVoices.get(voice.id()).orElseThrow().pitch());
    }

    /** An emotion with a mod's move in every part, each with a fallback of Barks's own that isn't the part's default. */
    private static final BarkEmotion EVERY_PART = BarkEmotion.builder(id("every_part_sent"))
            .arrive(BarkArrival.pop())
            .leave(BarkLeaving.shrink())
            .textMotion(BarkTextMotion.wave())
            .letters(BarkLetters.drop())
            .bubbleMotion(BarkBubbleMotion.bob())
            .onTyping(BarkTypingReaction.hopEachWord())
            .emphasis(BarkEmphasis.stamp())
            .edge(BarkEdge.spiky())
            .custom(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, nomod("a")).setting(BarkEffect.TICKS, 12))
            .custom(BarkCustomMove.of(BarkEffect.Kind.LEAVING, nomod("b")))
            .custom(BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, nomod("c")).setting("height", 2))
            .custom(BarkCustomMove.of(BarkEffect.Kind.LETTERS, nomod("d")))
            .custom(BarkCustomMove.of(BarkEffect.Kind.BUBBLE_MOTION, nomod("e")))
            .custom(BarkCustomMove.of(BarkEffect.Kind.TYPING_REACTION, nomod("f")))
            .custom(BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, nomod("g")).setting(BarkEffect.TYPING_SPEED, 0.5f))
            .custom(BarkCustomMove.of(BarkEffect.Kind.EDGE, nomod("h")))
            .build();

    /** Every string in a JSON value, at any depth. */
    private static List<String> strings(JsonElement json) {
        List<String> found = new ArrayList<>();
        if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
            found.add(json.getAsString());
        } else if (json.isJsonObject()) {
            json.getAsJsonObject().entrySet().forEach(entry -> found.addAll(strings(entry.getValue())));
        } else if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(element -> found.addAll(strings(element)));
        }
        return found;
    }

    /**
     * A reader on protocol 8 gets no mod's move in any of the eight parts: no kind in what it is sent names a namespace, so it
     * reads every part as it reads Barks's own. A reader on protocol 9 gets all eight.
     */
    @Test
    void aReaderOnEightGetsNoModsMoveInAnyPart() {
        files(List.of(EVERY_PART), List.of());
        JsonObject older = JsonParser.parseString(sentJson(Definitions.toSend(BarksProtocol.EIGHTH), EVERY_PART.id()))
                .getAsJsonObject();
        older.remove("id");
        for (String text : strings(older)) {
            assertFalse(text.contains(":"), "a kind with a namespace in " + older);
        }
        Definitions.received(new DefinitionsPayload(List.of(sentJson(Definitions.toSend(BarksProtocol.EIGHTH), EVERY_PART.id())),
                List.of()));
        assertEquals(EVERY_PART.withFallbacks(), Definitions.receivedEmotion(EVERY_PART.id()).orElseThrow());
        String current = sentJson(Definitions.toSend(BarksProtocol.NINTH), EVERY_PART.id());
        for (String path : List.of("a", "b", "c", "d", "e", "f", "g", "h")) {
            assertTrue(current.contains("nomod:" + path), path + " in " + current);
        }
    }

    /**
     * A reload sends each player on protocol 7 or later the definitions for its protocol. The payload with the fallbacks in
     * place is built only when a player on 7 or 8 needs it, and once for all of them.
     */
    @Test
    void aReloadBuildsTheOlderReadersPayloadOnlyWhenOneIsOn() {
        DefinitionsPayload nine = new DefinitionsPayload(List.of("nine"), List.of());
        DefinitionsPayload eight = new DefinitionsPayload(List.of("eight"), List.of());
        List<Integer> built = new ArrayList<>();
        IntFunction<DefinitionsPayload> build = protocol -> {
            built.add(protocol);
            return protocol >= BarksProtocol.NINTH ? nine : eight;
        };
        Map<String, DefinitionsPayload> sent = new HashMap<>();
        Map<String, Integer> protocols = Map.of("a", BarksProtocol.NINTH, "b", BarksProtocol.NINTH);
        Definitions.sendReloaded(List.of("a", "b"), protocols::get, sent::put, build);
        assertEquals(List.of(BarksProtocol.CURRENT), built, "no player is on 7 or 8, so their payload isn't built");
        assertEquals(Map.of("a", nine, "b", nine), sent);

        built.clear();
        sent.clear();
        Map<String, Integer> mixed = Map.of("six", BarksProtocol.SIXTH, "seven", BarksProtocol.SEVENTH,
                "eight", BarksProtocol.EIGHTH, "nine", BarksProtocol.NINTH);
        Definitions.sendReloaded(List.of("six", "seven", "eight", "nine"), mixed::get, sent::put, build);
        assertEquals(List.of(BarksProtocol.CURRENT, BarksProtocol.EIGHTH), built, "built once for 7 and 8 together");
        assertEquals(Map.of("seven", eight, "eight", eight, "nine", nine), sent, "a player on 6 is sent none");
    }
}
