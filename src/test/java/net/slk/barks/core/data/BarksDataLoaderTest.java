package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.loot.predicates.LocationCheck;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.WeatherCheck;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The loader on files made by hand: ids from places, the later pack winning, overrides told, and broken files skipped. */
class BarksDataLoaderTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Identifier id(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    private static DataFile emotion(String pack, String namespace, String path, String json) {
        return new DataFile(DataFile.EMOTION, id(namespace, path), pack,
                "data/" + namespace + "/barks/emotions/" + path + ".json", JsonParser.parseString(json));
    }

    private static DataFile voice(String pack, String namespace, String path, String json) {
        return new DataFile(DataFile.VOICE, id(namespace, path), pack,
                "data/" + namespace + "/barks/voices/" + path + ".json", JsonParser.parseString(json));
    }

    /** How every problem line about a file begins: its path, then its pack, as two packs can hold a file of one path. */
    private static String at(DataFile file) {
        return file.path() + " (pack \"" + file.packId() + "\"): ";
    }

    @Test
    void aFileLoadsUnderItsId() {
        BarksData data = BarksDataLoader.load(
                List.of(emotion("a", "mypack", "stern", "{\"voice_pitch_multiplier\": 0.8}")), JavaRegistrations.NONE);
        assertEquals(Set.of(id("mypack", "stern")), data.emotions().keySet());
        assertEquals(0.8f, data.emotions().get(id("mypack", "stern")).voicePitchMultiplier());
        assertEquals("a", data.provenance(DataFile.EMOTION, id("mypack", "stern")).orElseThrow().packId());
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertTrue(data.overrides().isEmpty());
    }

    @Test
    void theLaterPackWinsAndItIsLogged() {
        BarksData data = BarksDataLoader.load(List.of(
                emotion("a", "mypack", "stern", "{\"voice_pitch_multiplier\": 0.8}"),
                emotion("b", "mypack", "stern", "{\"voice_pitch_multiplier\": 0.5}")), JavaRegistrations.NONE);
        assertEquals(0.5f, data.emotions().get(id("mypack", "stern")).voicePitchMultiplier());
        Provenance provenance = data.provenance(DataFile.EMOTION, id("mypack", "stern")).orElseThrow();
        assertEquals("b", provenance.packId());
        assertEquals(List.of("\"a\""), provenance.replaced());
        assertEquals(List.of("Data pack \"b\" overrides emotion mypack:stern (from \"a\")"), data.overrides());
    }

    @Test
    void aFileOverridesAJavaRegistration() {
        JavaRegistrations java = new JavaRegistrations(Set.of(id("mymod", "calm")), Set.of(), Set.of());
        BarksData data = BarksDataLoader.load(
                List.of(emotion("a", "mymod", "calm", "{\"typing_speed_multiplier\": 2}")), java);
        assertEquals(2f, data.emotions().get(id("mymod", "calm")).typingSpeedMultiplier());
        assertEquals(List.of("Data pack \"a\" overrides emotion mymod:calm (from a Java registration)"), data.overrides());
        assertEquals(List.of(Provenance.JAVA_REGISTRATION),
                data.provenance(DataFile.EMOTION, id("mymod", "calm")).orElseThrow().replaced());
    }

    @Test
    void aBrokenFileIsSkippedAndTheRestLoad() {
        DataFile bad = emotion("a", "mypack", "bad", "{\"arrival\": \"zoom\"}");
        BarksData data = BarksDataLoader.load(
                List.of(bad, emotion("a", "mypack", "good", "{\"arrival\": \"pop\"}")), JavaRegistrations.NONE);
        assertEquals(Set.of(id("mypack", "good")), data.emotions().keySet());
        assertEquals(1, data.problems().size(), data.problems().toString());
        String problem = data.problems().getFirst();
        assertTrue(problem.startsWith("data/mypack/barks/emotions/bad.json (pack \"a\"): "), problem);
        assertTrue(problem.contains("arrival"), problem);
    }

    @Test
    void aBrokenFileDoesNotOverrideTheGoodOneBeforeIt() {
        BarksData data = BarksDataLoader.load(List.of(
                emotion("a", "mypack", "stern", "{\"voice_pitch_multiplier\": 0.8}"),
                emotion("b", "mypack", "stern", "{\"arrival\": \"zoom\"}")), JavaRegistrations.NONE);
        assertEquals(0.8f, data.emotions().get(id("mypack", "stern")).voicePitchMultiplier());
        assertEquals("a", data.provenance(DataFile.EMOTION, id("mypack", "stern")).orElseThrow().packId());
        assertEquals(1, data.problems().size());
        // Both files have one path: only the pack tells the broken override from the file still in use.
        assertTrue(data.problems().getFirst().startsWith("data/mypack/barks/emotions/stern.json (pack \"b\"): "), data.problems().getFirst());
        assertTrue(data.overrides().isEmpty());
    }

    @Test
    void aSoundOnlyAResourcePackHasLoadsWithANote() {
        DataFile ghost = voice("a", "mypack", "ghost", "{\"sound\": \"mypack:no_such_sound\"}");
        BarksData data = BarksDataLoader.load(
                List.of(ghost, voice("a", "mypack", "ok", "{\"sound\": \"minecraft:block.note_block.bass\"}")), JavaRegistrations.NONE);
        assertEquals(Set.of(id("mypack", "ghost"), id("mypack", "ok")), data.voices().keySet(), "a resource pack may define the sound");
        assertEquals(id("mypack", "no_such_sound"), data.voices().get(id("mypack", "ghost")).sound().location());
        assertEquals(List.of(), data.problems());
        assertEquals(List.of(at(ghost) + "sound: the server doesn't know the sound mypack:no_such_sound, so players hear this voice "
                + "only if a resource pack defines it"), data.notes(), "one note for the voice, which the reload logs");
    }

    @Test
    void aSoundNoteIsForTheVoiceInUse() {
        BarksData data = BarksDataLoader.load(List.of(
                voice("a", "mypack", "ghost", "{\"sound\": \"mypack:no_such_sound\"}"),
                voice("b", "mypack", "ghost", "{\"sound\": \"minecraft:block.note_block.bass\"}")), JavaRegistrations.NONE);
        assertEquals(List.of(), data.notes(), "pack b's voice replaced pack a's, whose sound no longer matters");
    }

    @Test
    void aMalformedSoundIdIsStillAProblem() {
        DataFile bad = voice("a", "mypack", "bad", "{\"sound\": \"Not A Sound\"}");
        BarksData data = BarksDataLoader.load(List.of(bad), JavaRegistrations.NONE);
        assertTrue(data.voices().isEmpty(), "the voice is skipped");
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith(at(bad)) && data.problems().getFirst().contains("Not A Sound"),
                data.problems().getFirst());
        assertEquals(List.of(), data.notes());
    }

    /** The effects the custom moves below name, in a namespace of this test's own, as other tests register effects too. */
    private static final BarkEffect EERIE = BarkEffects.register(BarkEffect.textMotion(id("loadertest", "eerie")).setting("height", 1));
    private static final BarkEffect ZAP = BarkEffects.register(BarkEffect.arrival(id("loadertest", "zap")));
    private static final BarkEffect THUMP = BarkEffects.register(BarkEffect.emphasis(id("loadertest", "thump")));

    /** The emotion a file defines, which must have loaded. */
    private static BarkEmotion loaded(BarksData data, DataFile file) {
        BarkEmotion emotion = data.emotions().get(file.id());
        assertNotNull(emotion, "the emotion is defined; problems: " + data.problems());
        return emotion;
    }

    @Test
    void aKnownCustomMoveLoads() {
        DataFile file = emotion("a", "mypack", "uncanny",
                "{\"text_motion\": {\"kind\": \"loadertest:eerie\", \"height\": 2, \"fallback\": \"wave\"}}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        assertEquals(List.of(), data.problems());
        BarkEmotion emotion = loaded(data, file);
        assertEquals(Optional.of(BarkCustomMove.of(EERIE).setting("height", 2)), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(BarkTextMotion.wave(), emotion.textMotion());
    }

    @Test
    void anUnknownCustomMoveFallsBackWithAProblem() {
        DataFile file = emotion("a", "mypack", "uncanny",
                "{\"text_motion\": {\"kind\": \"loadertest:nothing_here\", \"fallback\": \"wave\"}, \"arrival\": \"pop\"}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        BarkEmotion emotion = loaded(data, file);
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(BarkTextMotion.wave(), emotion.textMotion(), "the fallback");
        assertEquals(BarkArrival.pop(), emotion.arrival(), "the other parts as the file has them");
        assertEquals(List.of(at(file) + "text_motion: no mod registered the effect loadertest:nothing_here, so the emotion uses its fallback"),
                data.problems());
    }

    @Test
    void aCustomMoveOfAnotherKindFallsBack() {
        DataFile file = emotion("a", "mypack", "uncanny", "{\"text_motion\": \"loadertest:zap\", \"leaving\": \"loadertest:zap\"}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        BarkEmotion emotion = loaded(data, file);
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.LEAVING));
        assertEquals(BarkEmotion.builder(file.id()).build(), emotion);
        assertEquals(2, data.problems().size(), data.problems().toString());
        for (String part : List.of("text_motion", "leaving")) {
            assertTrue(data.problems().stream().anyMatch(p -> p.startsWith(at(file) + part + ": ") && p.contains("loadertest:zap")
                    && p.contains("arrival") && p.endsWith("so the emotion uses its fallback")), data.problems().toString());
        }
    }

    @Test
    void anUndeclaredSettingFallsBack() {
        DataFile file = emotion("a", "mypack", "uncanny",
                "{\"text_motion\": {\"kind\": \"loadertest:eerie\", \"height\": 2, \"speed\": 3}}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        assertEquals(Optional.empty(), loaded(data, file).custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(1, data.problems().size(), data.problems().toString());
        String problem = data.problems().getFirst();
        assertTrue(problem.startsWith(at(file) + "text_motion: ") && problem.contains("loadertest:eerie") && problem.contains("speed")
                && problem.endsWith("so the emotion uses its fallback"), problem);
    }

    @Test
    void aBuiltInSettingIsNotUndeclared() {
        DataFile file = emotion("a", "mypack", "uncanny", "{\"arrival\": {\"kind\": \"loadertest:zap\", \"ticks\": 12}}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        assertEquals(List.of(), data.problems());
        assertEquals(Optional.of(BarkCustomMove.of(ZAP).setting(BarkEffect.TICKS, 12)), loaded(data, file).custom(BarkEffect.Kind.ARRIVAL));
    }

    @Test
    void typingSpeedOnAnEmphasisIsNotUndeclared() {
        DataFile file = emotion("a", "mypack", "uncanny", "{\"emphasis\": {\"kind\": \"loadertest:thump\", \"typing_speed\": 0.5}}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        assertEquals(List.of(), data.problems());
        assertEquals(Optional.of(BarkCustomMove.of(THUMP).setting(BarkEffect.TYPING_SPEED, 0.5f)),
                loaded(data, file).custom(BarkEffect.Kind.EMPHASIS));
    }

    /** An emotion never disappears for a custom move that falls back: it keeps the moves that don't, and loads. */
    @Test
    void anEmotionKeepsItsKnownCustomMoveWhileAnUnknownOneFallsBack() {
        DataFile file = emotion("a", "mypack", "uncanny",
                "{\"text_motion\": {\"kind\": \"loadertest:eerie\", \"height\": 2}, "
                        + "\"arrival\": {\"kind\": \"loadertest:nothing_there\", \"fallback\": \"pop\"}}");
        BarksData data = BarksDataLoader.load(List.of(file), JavaRegistrations.NONE);
        BarkEmotion emotion = loaded(data, file);
        assertEquals(Optional.of(BarkCustomMove.of(EERIE).setting("height", 2)), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.ARRIVAL));
        assertEquals(BarkArrival.pop(), emotion.arrival(), "the fallback");
        assertEquals(List.of(at(file) + "arrival: no mod registered the effect loadertest:nothing_there, so the emotion uses its"
                + " fallback"), data.problems());
    }

    /**
     * An emotion registered in Java with a custom move no effect on the server can draw, as when a mod registers the effect
     * only in its client initializer, and one it can.
     */
    private static final BarkEmotion JAVA_ONLY = BarkEmotions.register(BarkEmotion.builder(id("loadertest", "java_only"))
            .custom(BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, id("loadertest", "client_only")))
            .custom(BarkCustomMove.of(ZAP))
            .build());

    @Test
    void anEmotionRegisteredInJavaIsCheckedToo() {
        JavaRegistrations java = new JavaRegistrations(Set.of(JAVA_ONLY.id()), Set.of(), Set.of());
        BarksData data = BarksDataLoader.load(List.of(), java);
        assertEquals(List.of("registered in Java: emotion loadertest:java_only: text_motion: no mod registered the effect"
                + " loadertest:client_only, so the emotion uses its fallback"), data.problems());
        BarksData overridden = BarksDataLoader.load(List.of(emotion("a", "loadertest", "java_only", "{}")), java);
        assertEquals(List.of(), overridden.problems(), "a file that overrides it is what is checked");
    }

    @Test
    void builtInEmotionsCanBeOverriddenByAFile() {
        JavaRegistrations java = new JavaRegistrations(Set.of(BarkEmotions.HAPPY.id()), Set.of(), Set.of());
        BarksData data = BarksDataLoader.load(List.of(emotion("a", "barks", "happy", "{}")), java);
        assertEquals(1, data.overrides().size());
        assertTrue(data.overrides().getFirst().endsWith("(from a Java registration)"), data.overrides().getFirst());
    }

    @Test
    void theSummaryShowsFiveAndCountsTheRest() {
        List<String> problems = List.of("a: x", "b: x", "c: x", "d: x", "e: x", "f: x", "g: x");
        List<String> shown = DataProblems.summary(problems).stream().map(c -> c.getString()).toList();
        assertEquals(List.of("Barks: 7 data file problem(s)", "a: x", "b: x", "c: x", "d: x", "e: x", "…and 2 more in the log"), shown);
        assertTrue(DataProblems.summary(List.of()).isEmpty());
    }

    private static DataFile lines(String pack, String path, String json) {
        return new DataFile(DataFile.LINE, id("barks_test", path), pack,
                "data/barks_test/barks/lines/" + path + ".json", JsonParser.parseString(json));
    }

    private static final JavaRegistrations BUILT_INS = new JavaRegistrations(
            Set.of(id("barks", "sad"), id("barks", "happy")), Set.of(id("mymod", "deep")), Set.of());

    @Test
    void linesMergeAcrossFiles() {
        BarksData data = BarksDataLoader.load(List.of(
                lines("a", "one", "{\"k.one\": {\"emotion\": \"barks:sad\"}}"),
                lines("b", "two", "{\"k.two\": {\"shape\": \"shout\"}}")), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(Set.of("k.one", "k.two"), data.lines().keySet());
        assertEquals(id("barks", "sad"), data.lineSettings("k.one").orElseThrow().emotion());
        assertEquals(net.slk.barks.api.BarkShape.SHOUT, data.lineSettings("k.two").orElseThrow().shape());
        assertEquals("", data.lineSettings("k.one").orElseThrow().text().getString());
        assertEquals("a", data.lineProvenance("k.one").orElseThrow().packId());
    }

    @Test
    void aLaterKeyReplacesTheWholeEntry() {
        BarksData data = BarksDataLoader.load(List.of(
                lines("a", "one", "{\"k\": {\"emotion\": \"barks:sad\", \"voice\": \"mymod:deep\"}}"),
                lines("b", "two", "{\"k\": {\"shape\": \"shout\"}}")), BUILT_INS);
        net.slk.barks.api.Bark k = data.lineSettings("k").orElseThrow();
        assertEquals(net.slk.barks.api.BarkShape.SHOUT, k.shape());
        assertEquals(id("barks", "neutral"), k.emotion(), "the earlier emotion is gone");
        assertTrue(k.voice().isEmpty(), "and the earlier voice");
        assertEquals(List.of("Data pack \"b\" overrides line k (from \"a\")"), data.overrides());
        assertEquals(List.of("\"a\""), data.lineProvenance("k").orElseThrow().replaced());
    }

    @Test
    void anUnknownKeyInAnEntryIsAProblemNamingBoth() {
        BarksData data = BarksDataLoader.load(List.of(
                lines("a", "one", "{\"k\": {\"emotoin\": \"barks:sad\"}, \"fine\": {\"shape\": \"whisper\"}}")), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith("data/barks_test/barks/lines/one.json (pack \"a\"): k.emotoin: "),
                data.problems().getFirst());
        assertEquals(Set.of("fine"), data.lines().keySet(), "the good entry of the file still loads");
    }

    @Test
    void anEntryWithAnUnknownEmotionOrVoiceIsSkipped() {
        BarksData data = BarksDataLoader.load(List.of(
                lines("a", "one", "{\"bad.emotion\": {\"emotion\": \"nope:none\"}, \"bad.voice\": {\"voice\": \"nope:none\"},"
                        + " \"good\": {\"emotion\": \"barks:sad\", \"voice\": \"mymod:deep\"}}")), BUILT_INS);
        assertEquals(Set.of("good"), data.lines().keySet());
        assertEquals(2, data.problems().size(), data.problems().toString());
        String at = "data/barks_test/barks/lines/one.json (pack \"a\"): ";
        assertTrue(data.problems().stream().anyMatch(p -> p.startsWith(at + "bad.emotion.emotion: ") && p.contains("nope:none")),
                data.problems().toString());
        assertTrue(data.problems().stream().anyMatch(p -> p.startsWith(at + "bad.voice.voice: ") && p.contains("nope:none")),
                data.problems().toString());
    }

    @Test
    void anEntryMayNameAnEmotionAFileDefines() {
        BarksData data = BarksDataLoader.load(List.of(
                emotion("a", "mypack", "stern", "{}"),
                lines("a", "one", "{\"k\": {\"emotion\": \"mypack:stern\"}}")), JavaRegistrations.NONE);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(id("mypack", "stern"), data.lineSettings("k").orElseThrow().emotion());
    }

    @Test
    void aLinesFileThatIsNotAnObjectIsAProblem() {
        BarksData data = BarksDataLoader.load(List.of(lines("a", "one", "[1]")), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith("data/barks_test/barks/lines/one.json (pack \"a\"): "), data.problems().getFirst());
        assertTrue(data.lines().isEmpty());
    }

    private static DataFile conversation(String pack, String path, String json) {
        return new DataFile(DataFile.CONVERSATION, id("mypack", path), pack,
                "data/mypack/barks/conversations/" + path + ".json", JsonParser.parseString(json));
    }

    private static DataFile scene(String pack, String path, String json) {
        return new DataFile(DataFile.SCENE, id("mypack", path), pack,
                "data/mypack/barks/scenes/" + path + ".json", JsonParser.parseString(json));
    }

    /** A conversation whose greet offers these replies under the sensei, with a test moment to go to. */
    private static String greet(String replies) {
        return """
                {"start": "greet", "roles": {"sensei": {"tag": "dojo_sensei"}},
                 "moments": {"greet": {"lines": [{"role": "sensei", "text": "Ready?"}], "replies": %s},
                             "test": {"lines": [{"role": "sensei", "text": "Begin."}]}}}""".formatted(replies);
    }

    /** A scene with the role a, whose steps are these. */
    private static String steps(String steps) {
        return "{\"roles\": {\"a\": {\"tag\": \"a\"}, \"b\": {\"tag\": \"b\"}}, \"steps\": " + steps + "}";
    }

    /** Loads one file, checks it was skipped with one problem that names it, and gives the problem. */
    private static String theProblem(DataFile file) {
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.conversation(file.id()).isEmpty() && data.scene(file.id()).isEmpty(), "the file is skipped");
        String problem = data.problems().getFirst();
        assertTrue(problem.startsWith(at(file)), problem);
        return problem;
    }

    private static void loads(DataFile file) {
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertTrue(data.conversation(file.id()).isPresent() || data.scene(file.id()).isPresent(), "the file loads");
    }

    @Test
    void theDojoLoads() throws IOException {
        DataFile dojo = conversation("a", "dojo", Files.readString(TemplatesTest.DOJO));
        BarksData data = BarksDataLoader.load(List.of(dojo), JavaRegistrations.NONE);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals("greet", data.conversation(id("mypack", "dojo")).orElseThrow().start().getFirst().moment());
        assertEquals("a", data.provenance(DataFile.CONVERSATION, id("mypack", "dojo")).orElseThrow().packId());
    }

    @Test
    void aMissingMomentIsAProblem() {
        String problem = theProblem(conversation("a", "dojo", greet("[{\"id\": \"ready\", \"text\": \"I'm ready.\", \"go_to\": \"tset\"}]")));
        assertTrue(problem.contains("moments.greet.replies[0].go_to: "), problem);
        assertTrue(problem.contains("tset"), problem);
    }

    @Test
    void aReplyNeedsAWayOn() {
        String problem = theProblem(conversation("a", "dojo", greet("[{\"id\": \"hm\", \"text\": \"Hm.\"}]")));
        assertTrue(problem.contains("moments.greet.replies[0]: "), problem);
        assertTrue(problem.contains("go_to") && problem.contains("end"), problem);
        loads(conversation("a", "dojo", greet("[{\"id\": \"bye\", \"text\": \"Bye.\", \"end\": true}]")));
    }

    @Test
    void aFileReplyWithoutAnIdIsAProblem() {
        // Picks are remembered by a reply's id, so each reply in a file names it, and a pack may reorder its replies.
        DataFile conversation = conversation("a", "dojo", greet(
                "[{\"id\": \"ready\", \"text\": \"I'm ready.\", \"go_to\": \"test\"}, {\"text\": \"Not yet.\", \"end\": true}]"));
        assertEquals(at(conversation) + "moments.greet.replies[1].id: missing", theProblem(conversation));
        DataFile scene = scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"text\": \"Ok\"}]}]"));
        assertEquals(at(scene) + "steps[1].replies[0].id: missing", theProblem(scene));
        loads(conversation("a", "dojo", greet(
                "[{\"id\": \"ready\", \"text\": \"I'm ready.\", \"go_to\": \"test\"}, {\"id\": \"not_yet\", \"text\": \"Not yet.\", \"end\": true}]")));
        loads(scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\"}]}]")));
    }

    @Test
    void theReservedPlayerRole() {
        String problem = theProblem(conversation("a", "dojo", """
                {"start": "a", "roles": {"player": {"tag": "me"}}, "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}]}}}"""));
        assertTrue(problem.contains("roles.player: "), problem);
        loads(conversation("a", "dojo", """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}]}}}"""));
    }

    @Test
    void aPlainWaitNeedsATimeout() {
        String problem = theProblem(scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\"}]")));
        assertTrue(problem.contains("steps[1].timeout: "), problem);
        loads(scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 20}]")));
    }

    @Test
    void aSceneReplyCannotGoTo() {
        String problem = theProblem(scene("a", "banter", steps(
                "[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", \"go_to\": \"x\"}]}]")));
        assertTrue(problem.contains("steps[1].replies[0].go_to: "), problem);
        loads(scene("a", "banter", steps(
                "[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", \"run\": \"say ok\"}]}]")));
    }

    @Test
    void aLoopWithNothingToSayIsAProblem() {
        String problem = theProblem(conversation("a", "loop", """
                {"start": "a", "moments": {"a": {"next": "b"}, "b": {"next": "a"}}}"""));
        assertTrue(problem.contains("moments.a: ") && problem.contains("a, b"), problem);
        loads(conversation("a", "loop", """
                {"start": "a", "moments": {"a": {"next": "b"}, "b": {"lines": [{"role": "player", "text": "Hm"}], "next": "a"}}}"""));
    }

    @Test
    void aPackOverridesAConversation() {
        BarksData data = BarksDataLoader.load(List.of(
                conversation("a", "dojo", greet("[{\"id\": \"go\", \"text\": \"Go.\", \"go_to\": \"test\"}]")),
                conversation("b", "dojo", """
                        {"start": "only", "moments": {"only": {"lines": [{"role": "player", "text": "Mine now."}]}}}""")), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals("only", data.conversation(id("mypack", "dojo")).orElseThrow().start().getFirst().moment());
        assertEquals(List.of("Data pack \"b\" overrides conversation mypack:dojo (from \"a\")"), data.overrides());
        assertEquals(List.of("\"a\""), data.provenance(DataFile.CONVERSATION, id("mypack", "dojo")).orElseThrow().replaced());
    }

    @Test
    void aBrokenConversationDoesNotOverrideTheGoodOneBeforeIt() {
        BarksData data = BarksDataLoader.load(List.of(
                conversation("a", "dojo", greet("[{\"id\": \"go\", \"text\": \"Go.\", \"go_to\": \"test\"}]")),
                conversation("b", "dojo", greet("[{\"id\": \"go\", \"text\": \"Go.\", \"go_to\": \"tset\"}]"))), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertEquals("a", data.provenance(DataFile.CONVERSATION, id("mypack", "dojo")).orElseThrow().packId());
        assertTrue(data.overrides().isEmpty());
    }

    @Test
    void aLineMayNameAFileEmotion() {
        BarksData data = BarksDataLoader.load(List.of(emotion("a", "mypack", "stern", "{}"), conversation("a", "dojo", """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "emotion": "mypack:stern"}]}}}""")),
                JavaRegistrations.NONE);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertTrue(data.conversation(id("mypack", "dojo")).isPresent());
    }

    private static final Identifier WOOD_SIGN = id("mypack", "wood_sign");

    /**
     * A file with a line that asks for the skin mypack:wood_sign, in each place a line can be: where it is, the file, and how to
     * find that line's skin once it has loaded.
     */
    static Stream<Arguments> skinnedLines() {
        String skin = "\"skin\": \"mypack:wood_sign\"";
        Identifier talk = id("mypack", "talk");
        Function<BarksData, ConversationTemplate> conversation = data -> data.conversation(talk).orElseThrow();
        Function<BarksData, MomentSpec> moment = data -> conversation.apply(data).moments().get("a");
        return Stream.of(
                skinned("a lines entry", lines("a", "one", "{\"k\": {" + skin + "}}"),
                        data -> data.lineSettings("k").orElseThrow().skin()),
                skinned("a scene turn", scene("a", "talk", steps("[{\"role\": \"a\", \"text\": \"Hi\", " + skin + "}]")),
                        data -> ((SceneTemplate.Step.Line) data.scene(talk).orElseThrow().steps().getFirst()).turn().options().skin()),
                skinned("a conversation moment line", conversation("a", "talk", """
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", %s}]}}}""".formatted(skin)),
                        data -> moment.apply(data).lines().getFirst().options().skin()),
                skinned("a reply line", conversation("a", "talk", """
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "lines": [{"role": "player", "text": "Off I go.", %s}]}]}}}""".formatted(skin)),
                        data -> moment.apply(data).replies().getFirst().lines().getFirst().options().skin()),
                skinned("a trigger line", trigger("a", "talk", "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\", " + skin + "}]}"),
                        data -> data.trigger(talk).orElseThrow().lines().orElseThrow().getFirst().options().skin()),
                skinned("an interruption say", conversation("a", "talk", """
                        {"start": "a", "moments": {"a": {}}, "interruption": {"say": {"text": "Ow!", %s}}}""".formatted(skin)),
                        data -> conversation.apply(data).interruption().orElseThrow().say().orElseThrow().options().skin()));
    }

    private static Arguments skinned(String where, DataFile file, Function<BarksData, Optional<Identifier>> skinOf) {
        return Arguments.of(where, file, skinOf);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("skinnedLines")
    void aSkinIsAcceptedWhereverALineIs(String where, DataFile file, Function<BarksData, Optional<Identifier>> skinOf) {
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS);
        assertEquals(List.of(), data.problems(), where);
        assertEquals(Optional.of(WOOD_SIGN), skinOf.apply(data), where + " keeps its skin");
    }

    /** A one-of of two lines, by these roles: the first with a skin, the second a shout after a pause. */
    private static String oneOf(String first, String second) {
        return """
                {"one_of": [{"role": "%s", "text": "Hi", "skin": "mypack:wood_sign"},
                            {"role": "%s", "text": "Hey", "pause_before": 5, "shape": "shout"}]}""".formatted(first, second);
    }

    /** A conversation of one moment, a, with these lines, and the roles s and t. */
    private static String momentOf(String lines) {
        return "{\"start\": \"a\", \"roles\": {\"s\": {\"tag\": \"s\"}, \"t\": {\"tag\": \"t\"}}, \"moments\": {\"a\": {\"lines\": " + lines
                + "}}}";
    }

    /** A file with a one-of in each place a turn goes: where it is, the file, and how to find the one-of once it has loaded. */
    static Stream<Arguments> oneOfs() {
        Identifier talk = id("mypack", "talk");
        Function<BarksData, MomentSpec> moment = data -> data.conversation(talk).orElseThrow().moments().get("a");
        return Stream.of(
                Arguments.of("a scene step", scene("a", "talk", steps("[" + oneOf("a", "b") + "]")),
                        (Function<BarksData, TurnSpec>) data -> ((SceneTemplate.Step.Line) data.scene(talk).orElseThrow().steps().getFirst()).turn()),
                Arguments.of("a scene reply's line", scene("a", "talk", steps("[{\"role\": \"a\", \"text\": \"Well?\"}, {\"wait\": \"w\", "
                                + "\"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", \"lines\": [" + oneOf("b", "a") + "]}]}]")),
                        (Function<BarksData, TurnSpec>) data -> ((SceneTemplate.Step.Wait) data.scene(talk).orElseThrow().steps().get(1))
                                .replies().getFirst().lines().getFirst()),
                Arguments.of("a conversation moment line", conversation("a", "talk", momentOf("[" + oneOf("s", "player") + "]")),
                        (Function<BarksData, TurnSpec>) data -> moment.apply(data).lines().getFirst()),
                Arguments.of("a conversation reply's line", conversation("a", "talk", """
                                {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "s", "text": "Well?"}],
                                 "replies": [{"id": "go", "text": "Go", "end": true, "lines": [%s]}]}}}""".formatted(oneOf("player", "s"))),
                        (Function<BarksData, TurnSpec>) data -> moment.apply(data).replies().getFirst().lines().getFirst()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("oneOfs")
    void aOneOfParsesWhereverATurnGoes(String where, DataFile file, Function<BarksData, TurnSpec> oneOfIn) {
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS);
        assertEquals(List.of(), data.problems(), where);
        TurnSpec oneOf = oneOfIn.apply(data);
        assertEquals(List.of("Hi", "Hey"), oneOf.alternatives().stream().map(line -> line.text().getString()).toList(), where);
        TurnSpec hi = oneOf.alternatives().getFirst();
        TurnSpec hey = oneOf.alternatives().get(1);
        assertEquals(Optional.of(WOOD_SIGN), hi.options().skin(), where + ": each line keeps its own options, skin included");
        assertEquals(0, hi.pauseBefore(), where);
        assertEquals(Optional.empty(), hey.options().skin(), where);
        assertEquals(Optional.of(BarkShape.SHOUT), hey.options().shape(), where);
        assertEquals(5, hey.pauseBefore(), where + ": and its own pause");
        assertTrue(hi.alternatives().isEmpty() && hey.alternatives().isEmpty(), where + ": its lines are plain lines");
        JsonElement written = TurnSpec.CODEC.encodeStart(JsonOps.INSTANCE, oneOf).getOrThrow();
        assertEquals(oneOf, TurnSpec.CODEC.parse(JsonOps.INSTANCE, written).getOrThrow(), where + ": it is written as it reads, " + written);
    }

    @Test
    void aOneOfWithAnotherKeyIsAProblem() {
        String hi = "{\"role\": \"player\", \"text\": \"Hi\"}";
        for (String key : List.of("\"pause_before\": 5", "\"role\": \"s\"", "\"checks\": []", "\"emotoin\": \"barks:sad\"")) {
            DataFile file = conversation("a", "talk", momentOf("[{\"one_of\": [" + hi + "], " + key + "}]"));
            String path = key.substring(1, key.indexOf('"', 1));
            String problem = theProblem(file);
            assertTrue(problem.startsWith(at(file) + "moments.a.lines[0]." + path + ": ") && problem.contains("one_of"), problem);
        }
        DataFile scene = scene("a", "talk", steps("[{\"text\": \"Hi\", \"one_of\": [{\"role\": \"a\", \"text\": \"Hi\"}]}]"));
        String problem = theProblem(scene);
        assertTrue(problem.startsWith(at(scene) + "steps[0].text: ") && problem.contains("one_of"), problem);
    }

    @Test
    void aMisspelledOneOfIsAnUnknownKeyThatNamesOneOf() {
        DataFile file = conversation("a", "talk", momentOf("[{\"one_off\": [{\"role\": \"player\", \"text\": \"Hi\"}]}]"));
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.a.lines[0].one_off: unknown key") && problem.contains(" one_of,"), problem);
        DataFile scene = scene("a", "talk", steps("[{\"oneof\": [{\"role\": \"a\", \"text\": \"Hi\"}]}]"));
        problem = theProblem(scene);
        assertTrue(problem.startsWith(at(scene) + "steps[0].oneof: unknown key") && problem.contains(" one_of,"), problem);
    }

    @Test
    void anEmptyOneOfIsAProblem() {
        DataFile file = conversation("a", "talk", momentOf("[{\"one_of\": []}]"));
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.a.lines[0].one_of: ") && problem.contains("at least one"), problem);
        DataFile scene = scene("a", "talk", steps("[{\"one_of\": []}]"));
        problem = theProblem(scene);
        assertTrue(problem.startsWith(at(scene) + "steps[0].one_of: ") && problem.contains("at least one"), problem);
        DataFile notAList = conversation("a", "talk", momentOf("[{\"one_of\": {\"role\": \"player\", \"text\": \"Hi\"}}]"));
        problem = theProblem(notAList);
        assertTrue(problem.startsWith(at(notAList) + "moments.a.lines[0].one_of: ") && problem.contains("list"), problem);
    }

    @Test
    void aNestedOneOfIsAProblem() {
        DataFile file = conversation("a", "talk", momentOf("""
                [{"one_of": [{"role": "player", "text": "Hi"}, {"one_of": [{"role": "player", "text": "Hey"}]}]}]"""));
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.a.lines[0].one_of[1]: ") && problem.contains("one_of"), problem);
        DataFile reply = conversation("a", "talk", """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                 "replies": [{"id": "go", "text": "Go", "end": true, "lines": [{"one_of": [{"one_of": [{"role": "player", "text": "Hey"}]}]}]}]}}}""");
        problem = theProblem(reply);
        assertTrue(problem.startsWith(at(reply) + "moments.a.replies[0].lines[0].one_of[0]: ") && problem.contains("one_of"), problem);
    }

    @Test
    void aReactionInAMomentsFirstOneOfIsAProblem() {
        DataFile file = conversation("a", "talk", momentOf("""
                [{"one_of": [{"role": "s", "text": "Hi"}, {"role": "t", "text": "Heh", "reaction": "aside"}]}]"""));
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.a.lines[0].one_of[1].reaction: ") && problem.contains("line right before"), problem);
        // After a line, the same one-of is fine: each of its lines reacts to the line before it.
        loads(conversation("a", "talk", momentOf("""
                [{"role": "s", "text": "Well?"},
                 {"one_of": [{"role": "s", "text": "Hi"}, {"role": "t", "text": "Heh", "reaction": "aside"}]}]""")));
    }

    @Test
    void repliesAfterAOneOfOfOneRoleHangUnderItOrNameTheirOwn() {
        // Every line of the one-of has the role s and none is an aside, so the replies hang under s.
        DataFile shared = conversation("a", "talk", """
                {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "player", "text": "Well?"},
                 {"one_of": [{"role": "s", "text": "Hi"}, {"role": "s", "text": "Hey", "shape": "shout"}]}],
                 "replies": [{"id": "go", "text": "Go", "end": true}]}}}""");
        loads(shared);
        loads(scene("a", "talk", steps("[{\"one_of\": [{\"role\": \"a\", \"text\": \"Hi\"}, {\"role\": \"a\", \"text\": \"Hey\"}]}, "
                + "{\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\"}]}]")));
        // A one-of of asides alone is passed over, as an aside is, so the line before it hangs them.
        loads(conversation("a", "talk", """
                {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "s", "text": "Well?"},
                 {"one_of": [{"role": "player", "text": "Heh", "reaction": "aside"}]}], "replies": [{"id": "go", "text": "Go", "end": true}]}}}"""));
        // A one-of of two roles, then a plain line: the plain line hangs them.
        loads(conversation("a", "talk", """
                {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"},
                 {"role": "s", "text": "Hi"}]}, {"role": "s", "text": "So?"}], "replies": [{"id": "go", "text": "Go", "end": true}]}}}"""));
        // And with replies_under, any one-of may come before them.
        loads(conversation("a", "talk", """
                {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "player", "text": "Well?"},
                 {"one_of": [{"role": "player", "text": "Hi"}, {"role": "s", "text": "Heh", "reaction": "aside"}]}],
                 "replies_under": "s", "replies": [{"id": "go", "text": "Go", "end": true}]}}}"""));
    }

    @Test
    void aOneOfSaysALineUnlessEachOfItsLinesHasChecks() {
        // A moment that leads to itself says something each time if one of its one-of's lines has no checks.
        loads(conversation("a", "loop", """
                {"start": "a", "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hm", "checks": [{"mark": "x:y"}]},
                 {"role": "player", "text": "Hum"}]}], "next": "a"}}}"""));
        String problem = theProblem(conversation("a", "loop", """
                {"start": "a", "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hm", "checks": [{"mark": "x:y"}]},
                 {"role": "player", "text": "Hum", "checks": [{"not": {"mark": "x:y"}}]}]}], "next": "a"}}}"""));
        assertTrue(problem.contains("moments.a: ") && problem.contains("forever"), problem);
    }

    /** Each broken rule, as a conversation or a scene, and the field path its problem starts with. */
    static Stream<Arguments> brokenRules() {
        return Stream.of(
                // Decoding: unknown and missing keys, and values out of range.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "emotoin": "barks:sad"}]}}}""",
                        "moments.a.lines[0].emotoin", "unknown key"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player"}]}}}""", "moments.a.lines[0].text", "missing"),
                brokenConversation("""
                        {"moments": {"a": {}}}""", "start", "missing"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {}}, "talking": 3}""", "talking", "unknown key"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "pause_before": -1}]}}}""",
                        "moments.a.lines[0].pause_before", "-1"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {}}, "on_end": {"finishd": "say done"}}""", "on_end.finishd", "finished"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {}}, "audience": "all"}""", "audience", "everyone"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}], "replies": []}}}""",
                        "moments.a.replies", "reply"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {}}, "search_distance": 0}""", "search_distance", "positive"),
                // References.
                brokenConversation("""
                        {"start": "b", "moments": {"a": {}}}""", "start", "\"b\""),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"next": "c"}, "b": {}}}""", "moments.a.next", "\"c\""),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "sensie", "text": "Hi"}]}}, "roles": {"sensei": {"tag": "s"}}}""",
                        "moments.a.lines[0].role", "sensie"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "emotion": "nope:none"}]}}}""",
                        "moments.a.lines[0].emotion", "nope:none"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "voice": "nope:none"}]}}}""",
                        "moments.a.lines[0].voice", "nope:none"),
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"type": "minecraft:villagr"}}, "moments": {"a": {}}}""",
                        "roles.s.type", "minecraft:villagr"),
                brokenConversation(greetWith("\"replies_under\": \"sensie\""), "moments.greet.replies_under", "sensie"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "go_to": "a", "lines": [{"role": "nobody", "text": "Hm"}]}]}}}""",
                        "moments.a.replies[0].lines[0].role", "nobody"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {}}, "interruption": {"say": {"role": "nobody", "text": "Ow"}}}""",
                        "interruption.say.role", "nobody"),
                // A moment's ending, and its replies.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"next": "b", "end": true}, "b": {}}}""", "moments.a", "next"),
                brokenConversation(greetWith("\"next\": \"test\""), "moments.greet", "next"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"time_limit": {"ticks": 20, "go_to": "a"}}}}""", "moments.a.time_limit", "replies"),
                brokenConversation(greetWith("\"time_limit\": {\"ticks\": 20, \"go_to\": \"tset\"}"), "moments.greet.time_limit.go_to", "tset"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "go_to": "a", "condition": "mymod:never"}]}}}""", "moments.a.time_limit", "condition"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies", "replies_under"),
                brokenConversation("""
                        {"start": "a", "roles": {"hud": {"screen": [0.5, 0.5]}}, "moments": {"a": {"lines": [{"role": "hud", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies", "screen"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"text": "Go", "end": true, "id": "x"}, {"text": "Stay", "end": true, "id": "x"}]}}}""",
                        "moments.a.replies[1].id", "x"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "go_to": "a"}]}}}""", "moments.a.replies[0]", "go_to"),
                // Loops, through a time limit too.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"replies_under": "player",
                         "replies": [{"id": "go", "text": "Go", "end": true, "predicate": "mymod:p"}],
                         "time_limit": {"ticks": 20, "go_to": "a"}}}}""", "moments.a", "forever"),
                // Reactions.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "reaction": "cut_in"}]}}}""",
                        "moments.a.lines[0].reaction", "line right before"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}, {"role": "player", "text": "Hi", "reaction": "aside"}]}}}""",
                        "moments.a.lines[1].reaction", "player"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "lines": [{"role": "player", "text": "Hm", "reaction": "at_same_time"}]}]}}}""",
                        "moments.a.replies[0].lines[0].reaction", "line right before"),
                // A role a check or a mark names is the file's, or the player.
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi",
                         "checks": [{"met": true, "role": "smiht"}]}]}}}""", "moments.a.lines[0].checks[0].role", "smiht"),
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "checks": [{"not": {"mark": "x:y", "role": "smiht"}}]},
                                     {"id": "stay", "text": "Stay", "end": true}]}}}""",
                        "moments.a.replies[0].checks[0].not.role", "smiht"),
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {"set_marks": [{"mark": "x:y", "role": "smiht"}]}}}""",
                        "moments.a.set_marks[0].role", "smiht"),
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "clear_marks": ["x:z", {"mark": "x:y", "role": "smiht"}]}]}}}""",
                        "moments.a.replies[0].clear_marks[1].role", "smiht"),
                brokenConversation("""
                        {"start": [{"moment": "b", "checks": [{"finished": "x:y", "role": "smiht"}]}, "a"], "roles": {"smith": {"tag": "s"}},
                         "moments": {"a": {}, "b": {}}}""", "start[0].checks[0].role", "smiht"),
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {}},
                         "on_end": {"finished": {"set_marks": [{"mark": "x:y", "role": "smiht"}]}}}""", "on_end.finished.set_marks[0].role", "smiht"),
                // A line's checks may hide every line of a moment, so a loop of such moments may say nothing.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hm", "checks": [{"mark": "x:y"}]}], "next": "a"}}}""",
                        "moments.a", "forever"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "go_to": "a", "checks": [{"mark": "x:y"}]}]}}}""", "moments.a.time_limit", "checks"),
                // A one-of's lines, each checked as if it stood in the one-of's place.
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"}, {"role": "nobody", "text": "Hm"}]}]}}}""",
                        "moments.a.lines[0].one_of[1].role", "nobody"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi", "voice": "nope:none"}]}]}}}""",
                        "moments.a.lines[0].one_of[0].voice", "nope:none"),
                brokenConversation("""
                        {"start": "a", "roles": {"smith": {"tag": "s"}}, "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"},
                         {"role": "smith", "text": "Hm", "checks": [{"met": true, "role": "smiht"}]}]}]}}}""",
                        "moments.a.lines[0].one_of[1].checks[0].role", "smiht"),
                brokenConversation("""
                        {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                         "replies": [{"id": "go", "text": "Go", "end": true, "lines": [{"one_of": [{"role": "player", "text": "Hm"},
                          {"role": "player", "text": "Hum", "checks": [{"met": true}]}]}]}]}}}""",
                        "moments.a.replies[0].lines[0].one_of[1].checks", "moment"),
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "s", "text": "Hi"},
                         {"one_of": [{"role": "player", "text": "Hm", "reaction": "cut_in"}, {"role": "s", "text": "Heh", "reaction": "at_same_time"}]}]}}}""",
                        "moments.a.lines[1].one_of[1].reaction", "s says too"),
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"},
                         {"role": "s", "text": "Yo"}]}, {"role": "s", "text": "Hm", "reaction": "cut_in"}]}}}""",
                        "moments.a.lines[1].reaction", "s says too"),
                brokenConversation("""
                        {"start": "a", "roles": {"hud": {"screen": [0.5, 0.5]}}, "moments": {"a": {"lines": [{"one_of": [{"role": "hud", "text": "Hi"},
                         {"role": "hud", "text": "Hey"}]}], "replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies",
                        "hud, which is a spot on a screen: the lines of the one_of before them"),
                // Replies with no replies_under after a one-of of different roles, or with an aside, can't know their role.
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"},
                         {"role": "s", "text": "Hi"}]}], "replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies", "replies_under"),
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "player", "text": "Well?"},
                         {"one_of": [{"role": "s", "text": "Hi"}, {"role": "s", "text": "Heh", "reaction": "aside"}]}],
                         "replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies", "replies_under"),
                brokenConversation("""
                        {"start": "a", "roles": {"s": {"tag": "s"}}, "moments": {"a": {"lines": [{"role": "player", "text": "Well?"},
                         {"one_of": [{"role": "s", "text": "Heh", "reaction": "aside"}, {"role": "player", "text": "Hm"}]}],
                         "replies": [{"id": "go", "text": "Go", "end": true}]}}}""", "moments.a.replies", "different roles"),
                // Scenes.
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", "
                        + "\"checks\": [{\"met\": true}]}]}]"), "steps[1].replies[0].checks", "conversation"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", "
                        + "\"hand_off\": true}]}]"), "steps[1].replies[0].hand_off", "conversation"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", \"set_marks\": "
                        + "[{\"mark\": \"x:y\", \"role\": \"c\"}]}]}]"), "steps[1].replies[0].set_marks[0].role", "\"c\""),
                brokenScene(steps("[{\"wait\": \"w\", \"timeout\": 20}]"), "steps", "line"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 5}, {\"wait\": \"w\", \"timeout\": 5}]"),
                        "steps[2].wait", "\"w\""),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", "
                        + "\"end\": true}]}]"), "steps[1].replies[0].end", "conversation"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", "
                        + "\"predicate\": \"x:y\"}]}]"), "steps[1].replies[0].predicate", "conversation"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", "
                        + "\"condition\": \"x:y\"}]}]"), "steps[1].replies[0].condition", "conversation"),
                brokenScene(steps("[{\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\"}]}, {\"role\": \"a\", \"text\": \"Hi\"}]"),
                        "steps[0].replies", "replies_under"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 5, \"replies_under\": \"c\"}]"),
                        "steps[1].replies_under", "\"c\""),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 5}, {\"role\": \"b\", \"text\": \"Hi\", \"reaction\": \"shout_over\"}]"),
                        "steps[2].reaction", "line right before"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"role\": \"c\", \"text\": \"Hi\"}]"), "steps[1].role", "\"c\""),
                brokenScene("{\"roles\": {\"player\": {\"tag\": \"x\"}}, \"steps\": [{\"role\": \"player\", \"text\": \"Hi\"}]}", "roles.player", "reserved"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 0}]"), "steps[1].timeout", "0"),
                brokenScene(steps("[{\"one_of\": [{\"role\": \"a\", \"text\": \"Hi\"}, {\"role\": \"c\", \"text\": \"Hi\"}]}]"),
                        "steps[0].one_of[1].role", "\"c\""),
                brokenScene(steps("[{\"one_of\": [{\"role\": \"a\", \"text\": \"Hi\"}, {\"role\": \"b\", \"text\": \"Hi\", \"checks\": [{\"met\": true}]}]}]"),
                        "steps[0].one_of[1].checks", "moment"),
                brokenScene(steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"timeout\": 5}, {\"one_of\": [{\"role\": \"b\", \"text\": \"Hi\"}, "
                        + "{\"role\": \"b\", \"text\": \"Hi\", \"reaction\": \"shout_over\"}]}]"), "steps[2].one_of[1].reaction", "line right before"),
                brokenScene(steps("[{\"one_of\": [{\"role\": \"b\", \"text\": \"Hi\"}, {\"role\": \"b\", \"text\": \"Hey\"}]}, {\"wait\": \"w\", "
                        + "\"replies\": [{\"id\": \"ok\", \"text\": \"Ok\"}]}]").replace("\"b\": {\"tag\": \"b\"}", "\"b\": {\"screen\": [0.5, 0.5]}"),
                        "steps[1].replies", "b, which is a spot on a screen: the lines of the one_of before them"),
                brokenScene(steps("[{\"one_of\": [{\"role\": \"a\", \"text\": \"Hi\"}, {\"role\": \"b\", \"text\": \"Hi\"}]}, {\"wait\": \"w\", "
                        + "\"replies\": [{\"id\": \"ok\", \"text\": \"Ok\"}]}]"), "steps[1].replies", "replies_under"),
                // a one-of of asides alone is passed over, so the one-of of two roles before it is still what hangs them
                brokenScene("""
                        {"roles": {"a": {"tag": "a"}, "b": {"tag": "b"}, "c": {"tag": "c"}},
                         "steps": [{"one_of": [{"role": "a", "text": "Hi"}, {"role": "b", "text": "Hi"}]},
                                   {"one_of": [{"role": "c", "text": "Heh", "reaction": "aside"}]},
                                   {"wait": "w", "replies": [{"id": "ok", "text": "Ok"}]}]}""", "steps[2].replies", "replies_under"));
    }

    /** A conversation whose greet moment also has these keys. */
    private static String greetWith(String keys) {
        return """
                {"start": "greet", "roles": {"sensei": {"tag": "dojo_sensei"}},
                 "moments": {"greet": {"lines": [{"role": "sensei", "text": "Ready?"}], "replies": [{"id": "go", "text": "Go", "go_to": "test"}], %s},
                             "test": {"lines": [{"role": "sensei", "text": "Begin."}]}}}""".formatted(keys);
    }

    private static Arguments brokenConversation(String json, String path, String word) {
        return Arguments.of(DataFile.CONVERSATION, json, path, word);
    }

    private static Arguments brokenScene(String json, String path, String word) {
        return Arguments.of(DataFile.SCENE, json, path, word);
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("brokenRules")
    void eachBrokenRuleIsAProblemNamingItsField(String kind, String json, String path, String word) {
        DataFile file = kind.equals(DataFile.SCENE) ? scene("a", "broken", json) : conversation("a", "broken", json);
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + path + ": "), "the problem starts with the field " + path + ": " + problem);
        assertTrue(problem.contains(word), "the problem says " + word + ": " + problem);
    }
    /**
     * Values and keys holding the control characters that the codecs' error paths are marked with, each as a conversation,
     * the start of its problem after the file's path, and a word the problem says.
     */
    static Stream<Arguments> markerCharacters() {
        String lineBy = "\"lines\": [{\"role\": \"nobody\", \"text\": \"Hi\"}]";
        return Stream.of(
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"a\\u001eb\"}", "audience: ", "audience"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"a\\u001fb\"}", "audience: ", "audience"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"\\u001e\"}", "audience: ", "audience"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"a\\u001eb\\u001fc\"}", "audience: ", "audience"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"a; \\u001eb\\u001fc\"}", "audience: ", "audience"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"x\\u001ey\": 1}", "x\\u001ey: ", "unknown key"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"x\\u001fy\": 1}", "x\\u001fy: ", "unknown key"),
                Arguments.of("{\"start\": \"a\\u001eb\", \"moments\": {\"a\\u001eb\": {\"lines\": [{\"role\": \"player\", \"text\": \"Hi\", \"shape\": \"shoot\"}]}}}",
                        "moments.a\\u001eb.lines[0]: ", "shoot"),
                Arguments.of("{\"start\": \"a\\u001eb\", \"moments\": {\"a\\u001eb\": {" + lineBy + "}}}",
                        "moments.a\\u001eb.lines[0].role: ", "nobody"),
                Arguments.of("{\"start\": \"a\\u001fb\", \"moments\": {\"a\\u001fb\": {" + lineBy + "}}}",
                        "moments.a\\u001fb.lines[0].role: ", "nobody"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"Hi\", \"emotion\": \"my\\u001epack:x\"}]}}}",
                        "moments.a.lines[0]: ", "my\\u001epack"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"Hi\", \"reaction\": \"\\u001ecut_in\"}]}}}",
                        "moments.a.lines[0].reaction: ", "reaction"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"interruption\": {\"then\": \"e\\u001end\"}}", "interruption.then: ", "then"),
                Arguments.of("{\"start\": \"a\", \"moments\": {\"a\": {}}, \"interruption\": {\"line\": \"p\\u001fause\"}}", "interruption.line: ", "line"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("markerCharacters")
    void markerCharactersInAFileAreText(String json, String start, String word) {
        DataFile file = conversation("a", "odd", json);
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + start), "the problem starts with " + start + ": " + problem);
        assertTrue(problem.contains(word), "the problem says " + word + ": " + problem);
        assertTrue(problem.chars().noneMatch(c -> c == 0x1E || c == 0x1F), "no marker is left in the problem: " + problem);
    }

    /** A conversation whose one reply has this inline predicate. */
    private static DataFile withInlinePredicate(String predicate) {
        return conversation("a", "inline", """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                 "replies": [{"id": "go", "text": "Go", "end": true, "predicate": %s},
                             {"id": "stay", "text": "Stay", "end": true}]}}}""".formatted(predicate));
    }

    @Test
    void anInlinePredicateIsDecodedAsItLoadsAgainstTheRegistries() {
        DataFile file = withInlinePredicate("""
                {"type": "minecraft:location_check", "predicate": {"block": {"blocks": "minecraft:gold_block"}}}""");
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS, VanillaRegistries.createWorldLookup());
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        ReplySpec reply = data.conversation(file.id()).orElseThrow().moments().get("a").replies().getFirst();
        ReplySpec.PredicateRef.Inline inline = (ReplySpec.PredicateRef.Inline) reply.predicate().orElseThrow();
        assertTrue(inline.condition() instanceof LocationCheck, "it is Minecraft's location check, got " + inline.condition());

        // Without the registries, a block can't be named.
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.a.replies[0].predicate: "), problem);
    }

    @Test
    void aBrokenInlinePredicateIsAProblemNamingItsField() {
        DataFile file = withInlinePredicate("{\"type\": \"minecraft:no_such_condition\"}");
        BarksData data = BarksDataLoader.load(List.of(file, conversation("a", "fine", "{\"start\": \"a\", \"moments\": {\"a\": {}}}")),
                BUILT_INS, VanillaRegistries.createWorldLookup());
        assertEquals(1, data.problems().size(), data.problems().toString());
        String problem = data.problems().getFirst();
        assertTrue(problem.startsWith(at(file) + "moments.a.replies[0].predicate: ") && problem.contains("no_such_condition"), problem);
        assertTrue(data.conversation(file.id()).isEmpty() && data.conversation(id("mypack", "fine")).isPresent(), "it is skipped, the rest load");
    }

    /** A condition this test registers, as a mod would in Java. */
    private static final Identifier REGISTERED = id("loader_test", "registered");

    static {
        BarkConditions.register(REGISTERED, player -> true);
    }

    /** Vanilla's registries and a predicate registry with one predicate in it, as a reload has a data pack's predicates. */
    private static HolderLookup.Provider withPredicate(Identifier predicate) {
        MappedRegistry<LootItemCondition> predicates = new MappedRegistry<>(Registries.PREDICATE, Lifecycle.stable());
        Registry.register(predicates, ResourceKey.create(Registries.PREDICATE, predicate), WeatherCheck.weather().setRaining(true).build());
        predicates.freeze();
        return HolderLookup.Provider.create(Stream.concat(VanillaRegistries.createWorldLookup().listRegistries(), Stream.of(predicates)));
    }

    /** A conversation whose one moment offers a reply with each of these checks, then one with none. */
    private static DataFile withChecks(String pack, String... checks) {
        StringBuilder replies = new StringBuilder();
        for (int i = 0; i < checks.length; i++) {
            replies.append("{\"id\": \"go").append(i).append("\", \"text\": \"Go\", \"end\": true, ").append(checks[i]).append("}, ");
        }
        return conversation(pack, "checks", """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                 "replies": [%s{"id": "stay", "text": "Stay", "end": true}]}}}""".formatted(replies));
    }

    @Test
    void aPredicateOrConditionNothingHoldsIsAProblemAndTheFileStillLoads() {
        DataFile file = withChecks("a",
                "\"predicate\": \"mypack:shrine/has_blet\"",
                "\"predicate\": \"mypack:shrine/has_belt\"",
                "\"condition\": \"mymod:no_such_condition\"",
                "\"condition\": \"" + REGISTERED + "\"");
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS, withPredicate(id("mypack", "shrine/has_belt")));
        assertEquals(List.of(
                at(file) + "moments.a.replies[0].predicate: there's no predicate mypack:shrine/has_blet, so the reply isn't offered",
                at(file) + "moments.a.replies[2].condition: no mod registered the condition mymod:no_such_condition, so the reply isn't offered"),
                data.problems());
        assertTrue(data.conversation(file.id()).isPresent(), "the file loads, so a predicate or condition added later counts");
    }

    @Test
    void aMissingPredicateInAChecksListIsAProblem() {
        DataFile file = conversation("a", "checks", """
                {"start": [{"moment": "a", "checks": [{"condition": "mymod:no_such_start"}]}, "a"],
                 "moments": {"a": {"lines": [{"role": "player", "text": "Hi", "checks": [{"predicate": "mypack:no_such_line"}]}],
                  "replies": [{"id": "go", "text": "Go", "end": true, "checks": [{"predicate": "mypack:shrine/has_belt"},
                                                                     {"not": {"predicate": "mypack:shrine/has_blet"}}]},
                              {"id": "stay", "text": "Stay", "end": true}]}}}""");
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS, withPredicate(id("mypack", "shrine/has_belt")));
        assertEquals(List.of(
                at(file) + "start[0].checks[0].condition: no mod registered the condition mymod:no_such_start, so the check fails",
                at(file) + "moments.a.lines[0].checks[0].predicate: there's no predicate mypack:no_such_line, so the check fails",
                at(file) + "moments.a.replies[0].checks[1].not.predicate: there's no predicate mypack:shrine/has_blet, so the check fails"),
                data.problems());
        assertTrue(data.conversation(file.id()).isPresent(), "the file loads, as with a reply's own predicate");
    }

    @Test
    void aMissingPredicateInAOneOfsLineIsAProblem() {
        DataFile file = conversation("a", "checks", """
                {"start": "a", "moments": {"a": {"lines": [{"one_of": [{"role": "player", "text": "Hi"},
                 {"role": "player", "text": "Hm", "checks": [{"predicate": "mypack:no_such_line"}]}]}]}}}""");
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS, withPredicate(id("mypack", "shrine/has_belt")));
        assertEquals(List.of(at(file) + "moments.a.lines[0].one_of[1].checks[0].predicate: there's no predicate mypack:no_such_line, so the "
                + "check fails"), data.problems());
        assertTrue(data.conversation(file.id()).isPresent(), "the file loads, as with a line's own checks");
    }

    @Test
    void withoutTheRegistriesOnlyConditionsAreChecked() {
        DataFile file = withChecks("a", "\"predicate\": \"mypack:anything\"", "\"condition\": \"mymod:no_such_condition\"");
        BarksData data = BarksDataLoader.load(List.of(file), BUILT_INS);
        assertEquals(List.of(at(file) + "moments.a.replies[1].condition: no mod registered the condition mymod:no_such_condition, so the "
                + "reply isn't offered"), data.problems(), "there are no predicates to check an id against");
        assertTrue(data.conversation(file.id()).isPresent());
    }

    @Test
    void theReferencesOfTheFileInUseAreChecked() {
        BarksData data = BarksDataLoader.load(List.of(
                withChecks("a", "\"condition\": \"mymod:no_such_condition\""),
                withChecks("b", "\"condition\": \"" + REGISTERED + "\"")), BUILT_INS);
        assertEquals(List.of(), data.problems(), "pack b's conversation replaced pack a's, whose condition no longer matters");
        assertEquals("b", data.provenance(DataFile.CONVERSATION, id("mypack", "checks")).orElseThrow().packId());
    }

    @Test
    void aMarkerCharacterStopsNoOtherFile() {
        BarksData data = BarksDataLoader.load(List.of(
                conversation("a", "odd", "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"audience\": \"a\\u001eb\"}"),
                conversation("a", "fine", "{\"start\": \"a\", \"moments\": {\"a\": {}}}")), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.conversation(id("mypack", "fine")).isPresent(), "the other file loads");
    }

    private static DataFile trigger(String pack, String path, String json) {
        return new DataFile(DataFile.TRIGGER, id("mypack", path), pack,
                "data/mypack/barks/triggers/" + path + ".json", JsonParser.parseString(json));
    }

    /** A conversation with one role that matches entities, {@code smith}. */
    private static DataFile oneRole() {
        return conversation("a", "smith", """
                {"start": "a", "roles": {"smith": {"tag": "smith"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}]}}}""");
    }

    /** A conversation with two roles that match entities, and a block. */
    private static DataFile twoRoles() {
        return conversation("a", "duo", """
                {"start": "a", "roles": {"first": {"tag": "one"}, "second": {"tag": "two"}, "altar": {"block": [1, 2, 3]}},
                 "moments": {"a": {"lines": [{"role": "first", "text": "Hi"}, {"role": "second", "text": "Hi"}]}}}""");
    }

    /** Loads the conversations and a trigger, and gives the trigger's one problem, as the loader tells it. */
    private static String triggerProblem(String json) {
        DataFile trigger = trigger("a", "greet", json);
        BarksData data = BarksDataLoader.load(List.of(oneRole(), twoRoles(), trigger), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.trigger(trigger.id()).isEmpty(), "the file is skipped");
        String problem = data.problems().getFirst();
        assertTrue(problem.startsWith(at(trigger)), problem);
        return problem.substring(at(trigger).length());
    }

    @Test
    void aTriggerLoadsUnderItsId() {
        DataFile trigger = trigger("a", "smith_greet", "{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\"}");
        BarksData data = BarksDataLoader.load(List.of(oneRole(), trigger), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(Set.of(id("mypack", "smith_greet")), data.triggers().keySet());
        assertEquals(TriggerOn.RIGHT_CLICK, data.trigger(id("mypack", "smith_greet")).orElseThrow().on());
        assertEquals("a", data.provenance(DataFile.TRIGGER, id("mypack", "smith_greet")).orElseThrow().packId());
        assertEquals("triggers", DataFile.FOLDERS.get(DataFile.TRIGGER));
    }

    @Test
    void aTriggersConversationAndRoleMustExist() {
        String unknown = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smtih\"}");
        assertTrue(unknown.startsWith("conversation: ") && unknown.contains("mypack:smtih"), unknown);
        String scene = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"scene\": \"mypack:banter\"}");
        assertTrue(scene.startsWith("scene: ") && scene.contains("mypack:banter"), scene);
        String lacks = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\", \"role\": \"baker\"}");
        assertTrue(lacks.startsWith("role: ") && lacks.contains("baker") && lacks.contains("smith"), lacks);
        String unnamed = triggerProblem("{\"who\": {\"tag\": \"one\"}, \"conversation\": \"mypack:duo\"}");
        assertTrue(unnamed.startsWith("role: ") && unnamed.contains("first") && unnamed.contains("second"), unnamed);
        String block = triggerProblem("{\"who\": {\"tag\": \"one\"}, \"conversation\": \"mypack:duo\", \"role\": \"altar\"}");
        assertTrue(block.startsWith("role: ") && block.contains("altar"), block);
        String noEntities = triggerProblem("{\"who\": {\"tag\": \"one\"}, \"conversation\": \"mypack:smith\", \"role\": \"player\"}");
        assertTrue(noEntities.startsWith("role: "), noEntities);
    }

    /** A scene for one player ("audience": "player"), whose one role, {@code crier}, matches entities. */
    private static DataFile forOnePlayer() {
        return scene("a", "for_one", """
                {"roles": {"crier": {"tag": "crier"}}, "audience": "player", "steps": [{"role": "crier", "text": "Psst."}]}""");
    }

    @Test
    void anIdleTriggerNamingAPerPlayerSceneIsAProblem() {
        for (String on : List.of("\"idle\", \"every\": \"5s\"", "\"nightfall\"", "\"daybreak\"", "\"rain_starts\"", "\"rain_stops\"")) {
            DataFile trigger = trigger("a", "chatter", "{\"on\": " + on + ", \"scene\": \"mypack:for_one\", \"role\": \"crier\"}");
            BarksData data = BarksDataLoader.load(List.of(forOnePlayer(), trigger), BUILT_INS);
            assertTrue(data.trigger(trigger.id()).isEmpty(), on + ": the trigger is skipped");
            assertEquals(1, data.problems().size(), data.problems().toString());
            String problem = data.problems().getFirst();
            assertTrue(problem.startsWith(at(trigger) + "scene: ") && problem.contains("mypack:for_one") && problem.contains("one player"),
                    problem);
        }
        // A trigger that has a player, or may have one, can play it.
        for (String on : List.of("\"near\"", "\"right_click\"", "\"hurt\"")) {
            DataFile trigger = trigger("a", "greet", "{\"on\": " + on + ", \"scene\": \"mypack:for_one\", \"role\": \"crier\"}");
            BarksData data = BarksDataLoader.load(List.of(forOnePlayer(), trigger), BUILT_INS);
            assertTrue(data.problems().isEmpty(), on + ": " + data.problems());
            assertTrue(data.trigger(trigger.id()).isPresent(), on + ": the trigger loads");
        }
    }

    @Test
    void aByAnyoneReplyInAPerPlayerConversationIsAProblem() {
        String anyone = "[{\"id\": \"all\", \"text\": \"For all of us.\", \"by_anyone\": true, \"end\": true}]";
        DataFile forOne = conversation("a", "dojo", greet(anyone).replaceFirst("\\{", "{\"audience\": \"player\", "));
        assertTrue(theProblem(forOne).startsWith(at(forOne) + "moments.greet.replies[0].by_anyone: "), theProblem(forOne));
        DataFile scene = scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": "
                + "[{\"id\": \"all\", \"text\": \"For all of us.\", \"by_anyone\": true}]}]").replaceFirst("\\{", "{\"audience\": \"player\", "));
        assertTrue(theProblem(scene).startsWith(at(scene) + "steps[1].replies[0].by_anyone: "), theProblem(scene));
        // For everyone, as by default, it loads.
        loads(conversation("a", "dojo", greet(anyone)));
        loads(scene("a", "banter", steps("[{\"role\": \"a\", \"text\": \"Hi\"}, {\"wait\": \"w\", \"replies\": "
                + "[{\"id\": \"all\", \"text\": \"For all of us.\", \"by_anyone\": true}]}]")));
    }

    @Test
    void aTriggerWithoutAnNpcFillsTheRolesItself() {
        DataFile trigger = trigger("a", "ruins", "{\"on\": \"place\", \"place\": {}, \"conversation\": \"mypack:duo\"}");
        BarksData data = BarksDataLoader.load(List.of(twoRoles(), trigger), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        TriggerTemplate loaded = data.trigger(trigger.id()).orElseThrow();
        assertTrue(loaded.who().isEmpty() && loaded.role().isEmpty());
    }

    @Test
    void whoDefaultsToTheRolesMatch() {
        DataFile trigger = trigger("a", "greet", "{\"conversation\": \"mypack:duo\", \"role\": \"second\"}");
        BarksData data = BarksDataLoader.load(List.of(twoRoles(), trigger), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        TriggerTemplate loaded = data.trigger(trigger.id()).orElseThrow();
        assertEquals(Optional.of("two"), loaded.who().orElseThrow().tag());
        assertEquals(Optional.of("second"), loaded.role());
    }

    @Test
    void theOnlyEntityRoleIsTheNpcsUnlessNamed() {
        DataFile trigger = trigger("a", "greet", "{\"who\": {\"type\": \"minecraft:villager\"}, \"conversation\": \"mypack:smith\"}");
        BarksData data = BarksDataLoader.load(List.of(oneRole(), trigger), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        TriggerTemplate loaded = data.trigger(trigger.id()).orElseThrow();
        assertEquals(Optional.of("smith"), loaded.role());
        assertEquals(Optional.of(id("minecraft", "villager")), loaded.who().orElseThrow().type(), "its own who is kept");
    }

    @Test
    void aTriggersChecksNameTheRolesOfWhatItPlays() {
        String good = "{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\", \"checks\": [{\"met\": true, \"role\": \"smith\"}]}";
        BarksData data = BarksDataLoader.load(List.of(oneRole(), trigger("a", "greet", good)), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        String bad = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\", "
                + "\"checks\": [{\"not\": {\"mark\": \"a:b\", \"role\": \"baker\"}}]}");
        assertTrue(bad.startsWith("checks[0].not.role: ") && bad.contains("baker"), bad);
        String lines = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\", "
                + "\"checks\": [{\"met\": true, \"role\": \"smith\"}]}]}");
        assertTrue(lines.startsWith("lines[0].checks[0].role: "), lines);
        String linesTrigger = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], "
                + "\"checks\": [{\"finished\": \"a:b\", \"role\": \"smith\"}]}");
        assertTrue(linesTrigger.startsWith("checks[0].role: "), linesTrigger);
    }

    @Test
    void aTriggersLinesAndWhoNameWhatExists() {
        String emotion = triggerProblem("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\", \"emotion\": \"nope:none\"}]}");
        assertTrue(emotion.startsWith("lines[0].emotion: ") && emotion.contains("nope:none"), emotion);
        String type = triggerProblem("{\"who\": {\"type\": \"minecraft:villger\"}, \"lines\": [{\"text\": \"Hm.\"}]}");
        assertTrue(type.startsWith("who.type: ") && type.contains("minecraft:villger"), type);
    }

    @Test
    void aTriggersMissingConditionIsAProblemThatStillLoads() {
        DataFile trigger = trigger("a", "greet", "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\", "
                + "\"checks\": [{\"condition\": \"mymod:no_such_condition\"}]}], \"checks\": [{\"not\": {\"condition\": \"mymod:also_not\"}}]}");
        BarksData data = BarksDataLoader.load(List.of(trigger), BUILT_INS);
        assertEquals(2, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith(at(trigger) + "checks[0].not.condition: "), data.problems().getFirst());
        assertTrue(data.problems().getLast().startsWith(at(trigger) + "lines[0].checks[0].condition: "), data.problems().getLast());
        assertTrue(data.trigger(trigger.id()).isPresent());
    }

    @Test
    void aDisabledOverrideIsLogged() {
        BarksData data = BarksDataLoader.load(List.of(oneRole(),
                trigger("a", "greet", "{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\"}"),
                trigger("b", "greet", "{\"enabled\": false}")), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertTrue(!data.trigger(id("mypack", "greet")).orElseThrow().enabled(), "kept, as disabled");
        assertEquals(List.of("Data pack \"b\" overrides trigger mypack:greet (from \"a\")"), data.overrides());
        Provenance from = data.provenance(DataFile.TRIGGER, id("mypack", "greet")).orElseThrow();
        assertEquals("b", from.packId());
        assertEquals(List.of("\"a\""), from.replaced());
    }

    @Test
    void aFileOverridesAJavaTrigger() {
        JavaRegistrations java = new JavaRegistrations(Set.of(), Set.of(), Set.of(id("mymod", "t")));
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.TRIGGER, id("mymod", "t"), "a",
                "data/mymod/barks/triggers/t.json",
                JsonParser.parseString("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}]}"))), java);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(List.of("Data pack \"a\" overrides trigger mymod:t (from a Java registration)"), data.overrides());
    }

    /** A trigger of the live source {@code klatch}, which a smith says a line of this priority on. */
    private static DataFile liveTrigger(String path, int priority) {
        return DataFile.live(DataFile.TRIGGER, id("klatch", path), JsonParser.parseString(
                "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], \"priority\": " + priority + "}"));
    }

    @Test
    void aPackFileOverridesALiveFile() {
        DataFile pack = new DataFile(DataFile.TRIGGER, id("klatch", "a"), "file/p", "data/klatch/barks/triggers/a.json",
                JsonParser.parseString("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], \"priority\": 2}"));
        BarksData data = BarksDataLoader.load(List.of(liveTrigger("a", 1), pack), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(2, data.trigger(id("klatch", "a")).orElseThrow().priority(), "the pack's trigger");
        assertEquals(List.of("Data pack \"file/p\" overrides trigger klatch:a (from the live source \"klatch\")"), data.overrides());
        Provenance from = data.provenance().get(DataFile.TRIGGER).get(id("klatch", "a"));
        assertEquals("file/p", from.packId());
        assertEquals(List.of("the live source \"klatch\""), from.replaced());
    }

    @Test
    void aLiveFileOverridesAJavaTrigger() {
        JavaRegistrations java = new JavaRegistrations(Set.of(), Set.of(), Set.of(id("klatch", "a")));
        BarksData data = BarksDataLoader.load(List.of(liveTrigger("a", 1)), java);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(1, data.trigger(id("klatch", "a")).orElseThrow().priority());
        assertEquals(List.of("The live source \"klatch\" overrides trigger klatch:a (from a Java registration)"), data.overrides());
    }

    @Test
    void aLiveFileProblemNamesItsSource() {
        BarksData data = BarksDataLoader.load(List.of(DataFile.live(DataFile.TRIGGER, id("klatch", "a"), JsonParser.parseString(
                "{\"on\": \"nope\", \"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}]}"))), BUILT_INS);
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith("trigger klatch:a (live source \"klatch\"): "), data.problems().getFirst());
        assertTrue(data.triggers().isEmpty());
    }

    @Test
    void aBrokenTriggerIsSkippedAndTheRestLoad() {
        DataFile bad = trigger("a", "bad", "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], \"prioirty\": 3}");
        BarksData data = BarksDataLoader.load(List.of(bad,
                trigger("a", "good", "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}]}")), BUILT_INS);
        assertEquals(Set.of(id("mypack", "good")), data.triggers().keySet());
        assertEquals(1, data.problems().size(), data.problems().toString());
        assertTrue(data.problems().getFirst().startsWith(at(bad) + "prioirty: "), data.problems().getFirst());
    }

    @Test
    void aTriggerDistanceOver128IsAProblem() {
        String near = "{\"on\": \"near\", \"who\": {\"tag\": \"smith\"}, \"distance\": %s, \"lines\": [{\"text\": \"Hm.\"}]}";
        assertEquals("distance: must be at most 128 blocks, not 129.0", triggerProblem(near.formatted(129)));
        assertEquals("distance: must be at most 128 blocks, not 128.5", triggerProblem(near.formatted(128.5)));
        assertEquals("distance: must be positive, not 0.0", triggerProblem(near.formatted(0)), "a distance that isn't positive says so");
        DataFile most = trigger("a", "most", near.formatted(128));
        BarksData data = BarksDataLoader.load(List.of(most), BUILT_INS);
        assertTrue(data.problems().isEmpty(), data.problems().toString());
        assertEquals(128, data.trigger(most.id()).orElseThrow().distance());
        // A live source's entry is read by the same codec.
        BarksData live = BarksDataLoader.load(List.of(DataFile.live(DataFile.TRIGGER, id("klatch", "far"),
                JsonParser.parseString(near.formatted(129)))), BUILT_INS);
        assertEquals(List.of("trigger klatch:far (live source \"klatch\"): distance: must be at most 128 blocks, not 129.0"), live.problems());
        assertTrue(live.triggers().isEmpty());
    }

    @Test
    void aSearchDistanceOver128IsAProblem() {
        String scene = "{\"roles\": {\"a\": {\"tag\": \"a\"}}, \"steps\": [{\"role\": \"a\", \"text\": \"Hi\"}], \"search_distance\": %s}";
        String conversation = "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"search_distance\": %s}";
        for (DataFile file : List.of(scene("a", "far", scene.formatted(200)), conversation("a", "far", conversation.formatted(200)))) {
            assertEquals(at(file) + "search_distance: must be at most 128 blocks, not 200.0", theProblem(file));
        }
        loads(scene("a", "most", scene.formatted(128)));
        loads(conversation("a", "most", conversation.formatted(128)));
        BarksData live = BarksDataLoader.load(List.of(DataFile.live(DataFile.SCENE, id("klatch", "far"),
                JsonParser.parseString(scene.formatted(200)))), BUILT_INS);
        assertEquals(List.of("scene klatch:far (live source \"klatch\"): search_distance: must be at most 128 blocks, not 200.0"),
                live.problems());
    }

    @Test
    void aTalkingDistanceAndARangeMayBeOver128() {
        // Neither is searched for entities, so neither is capped.
        loads(conversation("a", "wide", "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"talking_distance\": 200, \"range\": 300}"));
        loads(scene("a", "wide", "{\"roles\": {\"a\": {\"tag\": \"a\"}}, \"steps\": [{\"role\": \"a\", \"text\": \"Hi\"}], \"range\": 300}"));
    }

    /** A schema's address, as a file names it for an editor. */
    private static final String SCHEMA = "\"https://example.invalid/x.json\"";

    /** A file's JSON, an object, with a {@code $schema} of this value first at its top. */
    private static String schemaFirst(String value, String json) {
        return "{\"$schema\": " + value + ", " + json.strip().substring(1);
    }

    /** One file of each kind, each with this {@code $schema} at its top: the trigger plays the conversation. */
    private static List<DataFile> everyKindWithSchema(String value) {
        return List.of(
                emotion("a", "mypack", "stern", schemaFirst(value, "{\"voice_pitch_multiplier\": 0.8}")),
                voice("a", "mypack", "low", schemaFirst(value, "{\"sound\": \"minecraft:block.note_block.bass\"}")),
                lines("a", "one", schemaFirst(value, "{\"k\": {\"shape\": \"shout\"}}")),
                scene("a", "banter", schemaFirst(value, steps("[{\"role\": \"a\", \"text\": \"Hi\"}]"))),
                conversation("a", "smith", schemaFirst(value, """
                        {"start": "a", "roles": {"smith": {"tag": "smith"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}]}}}""")),
                trigger("a", "greet", schemaFirst(value, "{\"who\": {\"tag\": \"smith\"}, \"conversation\": \"mypack:smith\"}")));
    }

    @Test
    void everyDataFileKindAcceptsADollarSchema() {
        BarksData data = BarksDataLoader.load(everyKindWithSchema(SCHEMA), BUILT_INS);
        assertEquals(List.of(), data.problems());
        assertEquals(List.of(), data.notes());
        assertEquals(0.8f, data.emotions().get(id("mypack", "stern")).voicePitchMultiplier());
        assertEquals(Set.of(id("mypack", "low")), data.voices().keySet());
        assertEquals(Set.of("k"), data.lines().keySet(), "a lines file's $schema is not a translation key");
        assertTrue(data.scene(id("mypack", "banter")).isPresent());
        assertTrue(data.conversation(id("mypack", "smith")).isPresent());
        assertTrue(data.trigger(id("mypack", "greet")).isPresent());
    }

    @Test
    void aDollarSchemaThatIsNotAStringIsAProblem() {
        for (String value : List.of("1", "true", "null", "{}", "[" + SCHEMA + "]")) {
            List<DataFile> files = everyKindWithSchema(value);
            BarksData data = BarksDataLoader.load(files, BUILT_INS);
            assertEquals(files.stream().map(file -> at(file) + "$schema: is a string").toList(), data.problems(), value);
            assertTrue(data.emotions().isEmpty() && data.voices().isEmpty() && data.lines().isEmpty() && data.scenes().isEmpty()
                    && data.conversations().isEmpty() && data.triggers().isEmpty(), value + ": every file is skipped");
        }
    }

    @Test
    void aNestedDollarSchemaIsStillAnUnknownKey() {
        DataFile file = conversation("a", "dojo", schemaFirst(SCHEMA,
                greet("[{\"$schema\": " + SCHEMA + ", \"id\": \"go\", \"text\": \"Go.\", \"go_to\": \"test\"}]")));
        String problem = theProblem(file);
        assertTrue(problem.startsWith(at(file) + "moments.greet.replies[0].$schema: unknown key; the keys are "), problem);
    }

    /**
     * A check of this many nested {@code not}s around {@code {"met": true}}, built as an element, as a pack's file can't nest
     * that deep: Gson stops reading one at 255 levels.
     */
    static JsonElement nots(int depth) {
        JsonElement check = JsonParser.parseString("{\"met\": true}");
        for (int i = 0; i < depth; i++) {
            JsonObject not = new JsonObject();
            not.add("not", check);
            check = not;
        }
        return check;
    }

    /**
     * Runs a load on a thread of its own, with the stack every thread has by default, as the server thread and the reload's
     * workers do: an error it throws, such as a stack overflow, is thrown here.
     */
    static <T> T onAThreadOfItsOwn(java.util.function.Supplier<T> load) throws InterruptedException {
        Object[] result = new Object[1];
        Throwable[] thrown = new Throwable[1];
        Thread thread = new Thread(() -> {
            try {
                result[0] = load.get();
            } catch (Throwable e) {
                thrown[0] = e;
            }
        }, "deep-not-load");
        thread.start();
        thread.join();
        if (thrown[0] != null) {
            throw new AssertionError("the load threw " + thrown[0].getClass().getName(), thrown[0]);
        }
        @SuppressWarnings("unchecked")
        T loaded = (T) result[0];
        return loaded;
    }

    /**
     * A {@code not} nested past the most a check may hold is a problem named by where the nesting starts, not a stack
     * overflow: here 254, past what any pack's file can hold.
     */
    @Test
    void notsNestedPastTheMostAreAProblem() throws InterruptedException {
        JsonObject json = JsonParser.parseString("{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}]}").getAsJsonObject();
        JsonArray checks = new JsonArray();
        checks.add(nots(254));
        json.add("checks", checks);
        DataFile file = new DataFile(DataFile.TRIGGER, id("mypack", "deep"), "a", "data/mypack/barks/triggers/deep.json", json);
        BarksData data = onAThreadOfItsOwn(() -> BarksDataLoader.load(List.of(file), BUILT_INS));
        assertEquals(List.of(at(file) + "checks[0]: may nest at most 64 nots, one inside another"), data.problems());
        assertTrue(data.trigger(file.id()).isEmpty(), "the file is skipped");
    }
}
