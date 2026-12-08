package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import net.slk.barks.api.BarkTextMotion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Emotion files: every built-in round-trips, a kind alone keeps its defaults, a wrong word names itself, and every part
 * takes a mod's move, by its id alone or with settings and a fallback.
 */
class EmotionFilesTest {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("test", "mood");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static DataResult<BarkEmotion> parse(String json) {
        return EmotionFiles.codec(ID).parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    @Test
    void everyBuiltInRoundTrips() {
        List<BarkEmotion> all = List.of(
                BarkEmotions.NEUTRAL, BarkEmotions.HAPPY, BarkEmotions.ANGRY, BarkEmotions.SAD, BarkEmotions.SCARED,
                BarkEmotions.SURPRISED, BarkEmotions.EXCITED, BarkEmotions.SLEEPY, BarkEmotions.DIZZY);
        for (BarkEmotion emotion : all) {
            Codec<BarkEmotion> codec = EmotionFiles.codec(emotion.id());
            JsonElement json = codec.encodeStart(JsonOps.INSTANCE, emotion).getOrThrow();
            assertEquals(emotion, codec.parse(JsonOps.INSTANCE, json).getOrThrow(), emotion.id() + " as " + json);
        }
    }

    @Test
    void aKindAloneKeepsItsDefaults() {
        assertEquals(BarkArrival.pop(), parse("{\"arrival\": \"pop\"}").getOrThrow().arrival());
    }

    @Test
    void numbersBySnakeCaseNames() {
        BarkEmotion emotion = parse("{\"arrival\": {\"kind\": \"pop\", \"overshoot\": 0.15}}").getOrThrow();
        assertEquals(0.15f, emotion.arrival().overshoot());
        assertEquals(BarkArrival.pop().ticks(), emotion.arrival().ticks(), "the numbers left out keep the kind's defaults");
    }

    @Test
    void anUnknownKindOrKeyIsAnError() {
        String kind = parse("{\"arrival\": \"zoom\"}").error().orElseThrow().message();
        assertTrue(kind.contains("arrival"), kind);
        String key = parse("{\"arival\": \"pop\"}").error().orElseThrow().message();
        assertTrue(key.contains("arival"), key);
    }

    @Test
    void emphasisUntilItGoes() {
        BarkEmotion emotion = parse("{\"emphasis\": {\"kind\": \"swell\", \"until_it_goes\": true}}").getOrThrow();
        assertEquals(BarkEmphasis.swell().untilItGoes(), emotion.emphasis());
    }

    @Test
    void untilItGoesIsAnErrorForAKindWithoutIt() {
        String message = parse("{\"emphasis\": {\"kind\": \"stamp\", \"until_it_goes\": true}}").error().orElseThrow().message();
        assertTrue(message.contains("until_it_goes"), message);
    }

    private static Identifier synergy(String path) {
        return Identifier.fromNamespaceAndPath("synergy", path);
    }

    @Test
    void aCustomMoveByNameAlone() {
        BarkEmotion emotion = parse("{\"text_motion\": \"synergy:static\"}").getOrThrow();
        BarkCustomMove move = emotion.custom(BarkEffect.Kind.TEXT_MOTION).orElseThrow();
        assertEquals(synergy("static"), move.id());
        assertEquals(Map.of(), move.settings());
        assertEquals(BarkTextMotion.still(), emotion.textMotion(), "the fallback is what an unset text motion is");
    }

    @Test
    void aCustomMoveWithSettingsAndAFallback() {
        BarkEmotion emotion = parse("{\"bubble_motion\": {\"kind\": \"synergy:flicker\", \"speed\": 2, \"fallback\": \"bob\"}}")
                .getOrThrow();
        BarkCustomMove move = emotion.custom(BarkEffect.Kind.BUBBLE_MOTION).orElseThrow();
        assertEquals(synergy("flicker"), move.id());
        assertEquals(Map.of("speed", 2f), move.settings());
        assertEquals(BarkBubbleMotion.bob(), emotion.bubbleMotion());
    }

    @Test
    void aFallbackWithSettingsOfItsOwn() {
        BarkEmotion emotion = parse("{\"text_motion\": {\"kind\": \"synergy:static\", \"fallback\": {\"kind\": \"shake\", \"amount\": 2}}}")
                .getOrThrow();
        assertEquals(BarkTextMotion.shake().amount(2), emotion.textMotion());
        assertEquals(synergy("static"), emotion.custom(BarkEffect.Kind.TEXT_MOTION).orElseThrow().id());
    }

    @Test
    void aFallbackCannotBeCustom() {
        for (String fallback : List.of("\"synergy:x\"", "{\"kind\": \"synergy:x\"}")) {
            String json = "{\"text_motion\": {\"kind\": \"synergy:static\", \"fallback\": " + fallback + "}}";
            String message = parse(json).error().orElseThrow(() -> new AssertionError(json + " decoded")).message();
            assertTrue(message.contains("fallback") && message.contains("synergy:x"), message);
        }
    }

    @Test
    void aSettingMustBeANumber() {
        for (String value : List.of("\"fast\"", "true")) {
            String json = "{\"bubble_motion\": {\"kind\": \"synergy:flicker\", \"speed\": " + value + "}}";
            String message = parse(json).error().orElseThrow(() -> new AssertionError(json + " decoded")).message();
            assertTrue(message.contains("speed") && message.contains("number"), message);
        }
    }

    @Test
    void aModsMoveThatIsNoIdIsAnErrorNamingIt() {
        String message = parse("{\"text_motion\": \"My:Sway\"}").error()
                .orElseThrow(() -> new AssertionError("My:Sway decoded")).message();
        assertTrue(message.contains("My:Sway") && message.contains("text_motion"), message);
    }

    @Test
    void everyPartTakesACustomMove() {
        Map<String, BarkEffect.Kind> parts = Map.of(
                "arrival", BarkEffect.Kind.ARRIVAL, "leaving", BarkEffect.Kind.LEAVING, "text_motion", BarkEffect.Kind.TEXT_MOTION,
                "letters", BarkEffect.Kind.LETTERS, "bubble_motion", BarkEffect.Kind.BUBBLE_MOTION,
                "on_typing", BarkEffect.Kind.TYPING_REACTION, "emphasis", BarkEffect.Kind.EMPHASIS, "edge", BarkEffect.Kind.EDGE);
        BarkEmotion unset = BarkEmotion.builder(ID).build();
        parts.forEach((key, kind) -> {
            BarkEmotion emotion = parse("{\"" + key + "\": \"synergy:" + key + "\"}").getOrThrow();
            assertEquals(Optional.of(BarkCustomMove.of(kind, synergy(key))), emotion.custom(kind), key);
            assertEquals(unset, emotion.withFallbacks(), key + " falls back on what an unset part is");
            BarkEmotion object = parse("{\"" + key + "\": {\"kind\": \"synergy:" + key + "\", \"size\": 3}}").getOrThrow();
            assertEquals(Optional.of(BarkCustomMove.of(kind, synergy(key)).setting("size", 3)), object.custom(kind), key);
        });
    }

    @Test
    void customMovesRoundTrip() {
        Codec<BarkEmotion> codec = EmotionFiles.codec(ID);
        BarkEmotion emotion = BarkEmotion.builder(ID)
                // the id alone
                .custom(BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, synergy("static")))
                // settings and a fallback
                .bubbleMotion(BarkBubbleMotion.bob())
                .custom(BarkCustomMove.of(BarkEffect.Kind.BUBBLE_MOTION, synergy("flicker")).setting("speed", 2).setting("glow", 0.5f))
                // settings and the unset fallback
                .custom(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, synergy("zap")).setting(BarkEffect.TICKS, 12))
                // no settings, a fallback with numbers of its own
                .emphasis(BarkEmphasis.stamp().jolt(3))
                .custom(BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, synergy("boom")))
                // Barks's own move alone
                .edge(BarkEdge.spiky())
                .build();
        JsonElement json = codec.encodeStart(JsonOps.INSTANCE, emotion).getOrThrow();
        assertEquals(emotion, codec.parse(JsonOps.INSTANCE, json).getOrThrow(), json.toString());
        JsonObject object = json.getAsJsonObject();
        assertEquals(new JsonPrimitive("synergy:static"), object.get("text_motion"), "the id alone is a string: " + json);
        JsonObject arrival = object.getAsJsonObject("arrival");
        assertEquals(new JsonPrimitive("synergy:zap"), arrival.get("kind"), json.toString());
        assertEquals(12f, arrival.get("ticks").getAsFloat(), json.toString());
        assertFalse(arrival.has("fallback"), "the unset fallback is left out: " + json);
        assertEquals(new JsonPrimitive("bob"), object.getAsJsonObject("bubble_motion").get("fallback"), json.toString());
        assertEquals(new JsonPrimitive("synergy:boom"), object.getAsJsonObject("emphasis").get("kind"), json.toString());
        assertTrue(object.getAsJsonObject("emphasis").get("fallback").isJsonObject(), json.toString());
        assertEquals(new JsonPrimitive("spiky"), object.get("edge"), json.toString());
    }
}
