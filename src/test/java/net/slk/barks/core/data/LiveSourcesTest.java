package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.Definitions.PackInput;
import net.slk.barks.core.data.LiveSources.Edit;
import net.slk.barks.core.data.LiveSources.Outcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Live changes checked as files are: one that adds a problem changes nothing, and one that adds none is in the data at once,
 * and stays there when a reload that ran meanwhile finishes.
 */
class LiveSourcesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Empties the store and the definitions before each test, and after the last, so no other test class sees them. */
    @BeforeEach
    @AfterEach
    void reset() {
        LiveSources.clear();
        Definitions.set(BarksData.EMPTY);
        Definitions.setPackInput(PackInput.EMPTY);
    }

    /** Loads files as a reload does, without the server's registries. */
    private static final LiveSources.Loader LOADER = files -> BarksDataLoader.load(files, JavaRegistrations.NONE);

    private static Identifier id(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    private static final Identifier C = id("klatch", "c");
    private static final Identifier T = id("klatch", "t");
    private static final Identifier S = id("klatch", "s");

    /** The conversation {@code klatch:c}, whose one role is {@code smith}. */
    private static final String SMITH = """
            {"start": "a", "roles": {"smith": {"tag": "smith"}}, "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}]}}}""";

    /** The conversation {@code klatch:c} with its role renamed {@code blacksmith}. */
    private static final String BLACKSMITH = """
            {"start": "a", "roles": {"blacksmith": {"tag": "smith"}}, "moments": {"a": {"lines": [{"role": "blacksmith", "text": "Hi"}]}}}""";

    /** The conversation {@code klatch:c} with two roles, {@code smith} and {@code guard}. */
    private static final String SMITH_AND_GUARD = """
            {"start": "a", "roles": {"smith": {"tag": "smith"}, "guard": {"tag": "guard"}},
             "moments": {"a": {"lines": [{"role": "smith", "text": "Hi"}, {"role": "guard", "text": "Halt."}]}}}""";

    /** The scene {@code klatch:s}: a smith says one line. */
    private static final String SCENE = """
            {"roles": {"speaker": {"tag": "smith"}}, "steps": [{"role": "speaker", "text": "Hi"}]}""";

    /** A trigger that plays {@code klatch:c} when a player right-clicks a smith, who takes this role. */
    private static String playing(String role) {
        return "{\"on\": \"right_click\", \"who\": {\"tag\": \"smith\"}, \"conversation\": \"klatch:c\", \"role\": \"" + role + "\"}";
    }

    /** A trigger on which a smith says a line, of this priority, and plays nothing. */
    private static String saying(int priority) {
        return "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], \"priority\": " + priority + "}";
    }

    private static Edit put(String kind, Identifier id, String json) {
        return new Edit(kind, id, JsonParser.parseString(json));
    }

    private static Edit remove(String kind, Identifier id) {
        return new Edit(kind, id, null);
    }

    private static Outcome apply(Edit... edits) {
        return LiveSources.apply("klatch", List.of(edits), LOADER);
    }

    /** A pack's file of this kind and id, in the pack {@code file/p}, at the path a pack holds it under. */
    private static DataFile packFile(String kind, Identifier id, String json) {
        return new DataFile(kind, id, "file/p", "data/" + id.getNamespace() + "/barks/" + DataFile.FOLDERS.get(kind) + "/"
                + id.getPath() + ".json", JsonParser.parseString(json));
    }

    /** Reads new pack files as a reload does: they become the pack input, and are merged with the live files. */
    private static void reloaded(DataFile... files) {
        PackInput input = new PackInput(List.of(files), List.of(), null);
        Definitions.setPackInput(input);
        Definitions.set(LiveSources.merge(LiveSources.files(), input, LOADER));
    }

    /** Applies the conversation and the trigger that plays it, and checks it applied. */
    private static void theGoodChange() {
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, SMITH), put(DataFile.TRIGGER, T, playing("smith")));
        assertTrue(outcome.applied(), outcome.problems().toString());
    }

    @Test
    void aGoodChangeAppliesAndIsInTheData() {
        long before = LiveSources.version();
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, SMITH), put(DataFile.TRIGGER, T, playing("smith")));
        assertTrue(outcome.applied(), outcome.problems().toString());
        assertTrue(outcome.problems().isEmpty());
        assertTrue(Definitions.current().triggers().containsKey(T));
        assertTrue(Definitions.current().conversations().containsKey(C));
        assertTrue(LiveSources.ids("klatch", DataFile.TRIGGER).contains(T));
        assertTrue(LiveSources.version() > before);
        LiveSources.Snapshot snapshot = LiveSources.snapshot();
        assertEquals(LiveSources.version(), snapshot.version());
        assertEquals(LiveSources.files(), snapshot.files());
    }

    @Test
    void aBadPutChangesNothing() {
        theGoodChange();
        BarksData before = Definitions.current();
        Optional<JsonElement> entry = LiveSources.entry("klatch", DataFile.TRIGGER, T);
        long version = LiveSources.version();
        Outcome outcome = apply(put(DataFile.TRIGGER, T,
                "{\"on\": \"nope\", \"who\": {\"tag\": \"smith\"}, \"conversation\": \"klatch:c\", \"role\": \"smith\"}"));
        assertFalse(outcome.applied());
        assertEquals(1, outcome.problems().size(), outcome.problems().toString());
        assertTrue(outcome.problems().getFirst().startsWith("trigger klatch:t (live source \"klatch\"): "),
                outcome.problems().getFirst());
        assertSame(before, Definitions.current());
        assertEquals(Set.of(T), LiveSources.ids("klatch", DataFile.TRIGGER));
        assertEquals(entry, LiveSources.entry("klatch", DataFile.TRIGGER, T));
        assertEquals(version, LiveSources.version());
    }

    @Test
    void aPutThatBreaksAnotherEntryIsRefused() {
        theGoodChange();
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, BLACKSMITH));
        assertFalse(outcome.applied());
        assertTrue(outcome.problems().stream().anyMatch(problem -> problem.startsWith("trigger klatch:t (live source \"klatch\")")),
                outcome.problems().toString());
        assertEquals(Optional.of(JsonParser.parseString(SMITH)), LiveSources.entry("klatch", DataFile.CONVERSATION, C));
    }

    @Test
    void oneChangeCanUpdateBoth() {
        theGoodChange();
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, BLACKSMITH), put(DataFile.TRIGGER, T, playing("blacksmith")));
        assertTrue(outcome.applied(), outcome.problems().toString());
        assertEquals(List.of("blacksmith"),
                Definitions.current().conversation(C).orElseThrow().roles().stream().map(RoleSpec.Named::name).toList());
        assertTrue(Definitions.current().triggers().containsKey(T));
    }

    @Test
    void removingWhatATriggerPlaysIsRefused() {
        theGoodChange();
        Outcome alone = apply(remove(DataFile.CONVERSATION, C));
        assertFalse(alone.applied());
        assertTrue(Definitions.current().conversations().containsKey(C));
        Outcome both = apply(remove(DataFile.CONVERSATION, C), remove(DataFile.TRIGGER, T));
        assertTrue(both.applied(), both.problems().toString());
        assertFalse(Definitions.current().conversations().containsKey(C));
        assertFalse(Definitions.current().triggers().containsKey(T));
        assertTrue(LiveSources.files().isEmpty(), LiveSources.files().toString());
    }

    @Test
    void aPackFileWinsAndTheOutcomeSaysSo() {
        reloaded(packFile(DataFile.TRIGGER, T, saying(2)));
        Outcome outcome = apply(put(DataFile.TRIGGER, T, saying(1)));
        assertTrue(outcome.applied(), outcome.problems().toString());
        assertEquals(List.of("Data pack \"file/p\" overrides trigger klatch:t (from the live source \"klatch\")"), outcome.overrides());
        assertEquals(2, Definitions.current().trigger(T).orElseThrow().priority(), "the pack's trigger");
    }

    @Test
    void oldProblemsDontRefuseAChange() {
        reloaded(packFile(DataFile.TRIGGER, id("mypack", "bad"), "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], "
                + "\"prioirty\": 3}"));
        assertEquals(1, Definitions.current().problems().size(), Definitions.current().problems().toString());
        Outcome outcome = apply(put(DataFile.TRIGGER, T, saying(1)));
        assertTrue(outcome.applied(), outcome.problems().toString());
        assertTrue(Definitions.current().triggers().containsKey(T));
        assertEquals(1, Definitions.current().problems().size(), "the old problem is still told");
    }

    @Test
    void repeatingAPutAddsNoOverrideLines() {
        reloaded(packFile(DataFile.TRIGGER, T, saying(2)));
        Outcome first = apply(put(DataFile.TRIGGER, T, saying(1)));
        assertEquals(1, first.overrides().size(), first.overrides().toString());
        Outcome second = apply(put(DataFile.TRIGGER, T, saying(1)));
        assertTrue(second.applied(), second.problems().toString());
        assertTrue(second.overrides().isEmpty(), second.overrides().toString());
    }

    @Test
    void theJsonIsCopied() {
        JsonObject json = JsonParser.parseString(saying(1)).getAsJsonObject();
        Outcome outcome = apply(new Edit(DataFile.TRIGGER, T, json));
        assertTrue(outcome.applied(), outcome.problems().toString());
        json.addProperty("priority", 9);
        assertEquals(Optional.of(JsonParser.parseString(saying(1))), LiveSources.entry("klatch", DataFile.TRIGGER, T));
        assertEquals(JsonParser.parseString(saying(1)), LiveSources.files().getFirst().json());
        assertEquals(1, Definitions.current().trigger(T).orElseThrow().priority());
        // What entry gives is a copy too.
        LiveSources.entry("klatch", DataFile.TRIGGER, T).orElseThrow().getAsJsonObject().addProperty("priority", 9);
        assertEquals(Optional.of(JsonParser.parseString(saying(1))), LiveSources.entry("klatch", DataFile.TRIGGER, T));
    }

    @Test
    void idsAndEntryReadOneKindOrOneEntry() {
        theGoodChange();
        assertEquals(Set.of(T), LiveSources.ids("klatch", DataFile.TRIGGER));
        assertEquals(Set.of(C), LiveSources.ids("klatch", DataFile.CONVERSATION));
        assertTrue(LiveSources.ids("klatch", DataFile.SCENE).isEmpty(), "a kind the source holds none of");
        assertTrue(LiveSources.ids("other", DataFile.TRIGGER).isEmpty(), "a namespace with no entries");
        assertThrows(UnsupportedOperationException.class, () -> LiveSources.ids("klatch", DataFile.TRIGGER).add(id("klatch", "x")));
        assertThrows(UnsupportedOperationException.class, () -> LiveSources.ids("klatch", DataFile.TRIGGER).remove(T));
        assertEquals(Optional.of(JsonParser.parseString(SMITH)), LiveSources.entry("klatch", DataFile.CONVERSATION, C));
        assertTrue(LiveSources.entry("klatch", DataFile.TRIGGER, C).isEmpty(), "an id held as another kind");
        assertTrue(LiveSources.entry("klatch", DataFile.CONVERSATION, id("klatch", "nope")).isEmpty(), "an id not held");
        assertTrue(LiveSources.entry("other", DataFile.CONVERSATION, C).isEmpty(), "a namespace with no entries");
    }

    @Test
    void anEntryBrokenByNewPackDataCanBeFixed() {
        brokenByNewPackData();
        assertTrue(Definitions.current().conversation(C).isEmpty(), "the conversation is left out");
        assertEquals(1, Definitions.current().problems().size(), Definitions.current().problems().toString());
        String problem = Definitions.current().problems().getFirst();
        assertTrue(problem.startsWith("conversation klatch:c (live source \"klatch\"): "), problem);
        Outcome fixed = apply(put(DataFile.CONVERSATION, C, SMITH));
        assertTrue(fixed.applied(), fixed.problems().toString());
        assertTrue(Definitions.current().conversation(C).isPresent());
        assertFalse(Definitions.current().problems().contains(problem), Definitions.current().problems().toString());
    }

    /** The conversation {@code klatch:c}, whose smith says this line with the emotion {@code klatch:stern}. */
    private static String sternly(String text) {
        return """
                {"start": "a", "roles": {"smith": {"tag": "smith"}},
                 "moments": {"a": {"lines": [{"role": "smith", "text": "%s", "emotion": "klatch:stern"}]}}}""".formatted(text);
    }

    /**
     * Puts a conversation naming the emotion {@code klatch:stern} while a pack defines it, then reloads with the pack gone, so
     * the conversation is left out with a problem.
     */
    private static void brokenByNewPackData() {
        reloaded(packFile(DataFile.EMOTION, id("klatch", "stern"), "{}"));
        Outcome named = apply(put(DataFile.CONVERSATION, C, sternly("Hi")));
        assertTrue(named.applied(), named.problems().toString());
        reloaded();
    }

    @Test
    void aPutThatLeavesItsEntryBrokenIsRefused() {
        brokenByNewPackData();
        BarksData before = Definitions.current();
        assertEquals(1, before.problems().size(), before.problems().toString());
        String problem = before.problems().getFirst();
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, sternly("Well?")));
        assertFalse(outcome.applied());
        assertEquals(List.of(problem), outcome.problems(), "the conversation's line, though it isn't new");
        assertSame(before, Definitions.current());
        assertEquals(Optional.of(JsonParser.parseString(sternly("Hi"))), LiveSources.entry("klatch", DataFile.CONVERSATION, C));
    }

    @Test
    void aScenePutIsKeptAndInTheData() {
        Outcome outcome = apply(put(DataFile.SCENE, S, SCENE));
        assertTrue(outcome.applied(), outcome.problems().toString());
        assertTrue(Definitions.current().scenes().containsKey(S), Definitions.current().scenes().toString());
        assertEquals(Optional.of(Provenance.LIVE_PREFIX + "klatch"), Definitions.current().provenance(DataFile.SCENE, S).map(Provenance::packId));
        assertEquals(Set.of(S), LiveSources.ids("klatch", DataFile.SCENE));
    }

    @Test
    void aBadScenePutIsRefused() {
        Outcome outcome = apply(put(DataFile.SCENE, S, """
                {"roles": {"speaker": {"tag": "smith"}},
                 "steps": [{"role": "speaker", "text": "Hi"}, {"role": "nobody", "text": "Hm."}]}"""));
        assertFalse(outcome.applied());
        assertEquals(1, outcome.problems().size(), outcome.problems().toString());
        assertTrue(outcome.problems().getFirst().startsWith("scene klatch:s (live source \"klatch\"): steps[1].role: "),
                outcome.problems().getFirst());
        assertFalse(Definitions.current().scenes().containsKey(S));
        assertTrue(LiveSources.ids("klatch", DataFile.SCENE).isEmpty());
    }

    /**
     * Problems are compared as text: a pack's trigger that names a role the live conversation lacks has a problem listing the
     * conversation's roles, so a put that adds a role rewords that line, and is refused as if it added a problem.
     */
    @Test
    void aPutThatRewordsAnotherFilesProblemIsRefused() {
        assertTrue(apply(put(DataFile.CONVERSATION, C, SMITH)).applied());
        reloaded(packFile(DataFile.TRIGGER, id("mypack", "x"), playing("x")));
        BarksData before = Definitions.current();
        assertEquals(1, before.problems().size(), before.problems().toString());
        String problem = before.problems().getFirst();
        assertTrue(problem.startsWith("data/mypack/barks/triggers/x.json (pack \"file/p\"): role: ") && problem.endsWith("the roles are smith"),
                problem);
        Outcome outcome = apply(put(DataFile.CONVERSATION, C, SMITH_AND_GUARD));
        assertFalse(outcome.applied(), "the put fixes nothing, but rewords the trigger's problem");
        assertEquals(List.of(problem.replace("the roles are smith", "the roles are smith, guard")), outcome.problems());
        assertSame(before, Definitions.current());
        assertEquals(Optional.of(JsonParser.parseString(SMITH)), LiveSources.entry("klatch", DataFile.CONVERSATION, C));
    }

    /** Live files with problems: a trigger on an event that doesn't exist, and a conversation line by a role it hasn't. */
    private static List<DataFile> brokenLive() {
        return List.of(
                DataFile.live(DataFile.CONVERSATION, C, JsonParser.parseString("""
                        {"start": "a", "roles": {"smith": {"tag": "smith"}}, "moments": {"a": {"lines": [{"role": "nobody", "text": "Hi"}]}}}""")),
                DataFile.live(DataFile.TRIGGER, T, JsonParser.parseString("{\"on\": \"nope\", \"who\": {\"tag\": \"smith\"}, "
                        + "\"lines\": [{\"text\": \"Hm.\"}]}")));
    }

    /** Pack files with problems: a trigger with a misspelt key, and a conversation naming an emotion no file has. */
    private static List<DataFile> brokenPack() {
        return List.of(
                packFile(DataFile.CONVERSATION, id("mypack", "stern"), sternly("Hi").replace("klatch:stern", "mypack:nope")),
                packFile(DataFile.TRIGGER, id("mypack", "bad"), "{\"who\": {\"tag\": \"smith\"}, \"lines\": [{\"text\": \"Hm.\"}], "
                        + "\"prioirty\": 3}"));
    }

    @Test
    void theSameFilesGiveTheSameProblems() {
        HolderLookup.Provider registries = registries();
        // Each load reads its files afresh, as two reloads do.
        List<String> first = LiveSources.load(brokenLive(), new PackInput(brokenPack(), List.of(), registries)).problems();
        List<String> second = LiveSources.load(brokenLive(), new PackInput(brokenPack(), List.of(), registries)).problems();
        assertTrue(first.stream().anyMatch(line -> line.startsWith("trigger klatch:t (live source \"klatch\"): ")), first.toString());
        assertTrue(first.stream().anyMatch(line -> line.startsWith("conversation klatch:c (live source \"klatch\"): ")), first.toString());
        assertTrue(first.stream().anyMatch(line -> line.startsWith("data/mypack/barks/triggers/bad.json (pack \"file/p\"): ")),
                first.toString());
        assertTrue(first.stream().anyMatch(line -> line.startsWith("data/mypack/barks/conversations/stern.json (pack \"file/p\"): ")),
                first.toString());
        assertEquals(first, second);
    }

    /** Loads the live entries of a snapshot with the kept pack input, as a reload's prepare does off the server thread. */
    private static BarksData prepared(LiveSources.Snapshot live) {
        return LiveSources.merge(live.files(), Definitions.packInput(), LOADER);
    }

    @Test
    void aChangeDuringAReloadIsKept() {
        LiveSources.Snapshot live = LiveSources.snapshot();
        BarksData prepared = prepared(live);
        assertTrue(apply(put(DataFile.TRIGGER, T, saying(1))).applied());
        BarksData settled = LiveSources.settle(prepared, live.version(), () -> prepared(LiveSources.snapshot()));
        assertFalse(prepared.triggers().containsKey(T), "the reload loaded without the put");
        assertTrue(settled.triggers().containsKey(T), "loaded again, with the put");
    }

    @Test
    void withNoChangeTheReloadsDataIsUsed() {
        theGoodChange();
        LiveSources.Snapshot live = LiveSources.snapshot();
        BarksData prepared = prepared(live);
        boolean[] again = {false};
        BarksData settled = LiveSources.settle(prepared, live.version(), () -> {
            again[0] = true;
            return prepared(LiveSources.snapshot());
        });
        assertSame(prepared, settled);
        assertFalse(again[0], "nothing changed, so nothing loads again");
    }

    @Test
    void clearEmptiesEveryNamespace() {
        assertTrue(apply(put(DataFile.TRIGGER, T, saying(1))).applied());
        assertTrue(LiveSources.apply("other", List.of(put(DataFile.TRIGGER, id("other", "t"), saying(1))), LOADER).applied());
        assertEquals(List.of(T, id("other", "t")), LiveSources.files().stream().map(DataFile::id).toList(), "by namespace");
        long before = LiveSources.version();
        LiveSources.clear();
        assertTrue(LiveSources.files().isEmpty(), LiveSources.files().toString());
        assertTrue(LiveSources.ids("klatch", DataFile.TRIGGER).isEmpty());
        assertTrue(LiveSources.entry("klatch", DataFile.TRIGGER, T).isEmpty());
        assertTrue(LiveSources.version() > before);
    }

    @Test
    void anIdOutsideTheNamespaceIsRejected() {
        long before = LiveSources.version();
        assertThrows(IllegalArgumentException.class, () -> apply(put(DataFile.TRIGGER, id("other", "t"), saying(1))));
        assertEquals(before, LiveSources.version());
        assertTrue(LiveSources.files().isEmpty());
    }

    @Test
    void aKindThatIsntLiveIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> apply(put(DataFile.EMOTION, id("klatch", "stern"), "{}")));
        assertTrue(LiveSources.files().isEmpty());
    }

    /** Vanilla's registries, and a predicate registry holding these predicates, as a reload has a data pack's. */
    private static HolderLookup.Provider registries(Identifier... predicates) {
        MappedRegistry<LootItemCondition> registry = new MappedRegistry<>(Registries.PREDICATE, Lifecycle.stable());
        for (Identifier predicate : predicates) {
            Registry.register(registry, ResourceKey.create(Registries.PREDICATE, predicate), WeatherCheck.weather().setRaining(true).build());
        }
        registry.freeze();
        return HolderLookup.Provider.create(Stream.concat(VanillaRegistries.createWorldLookup().listRegistries(), Stream.of(registry)));
    }

    /** The conversation {@code klatch:c}, whose first reply is offered when this predicate, by id or inline, holds. */
    private static String withPredicate(String predicate) {
        return """
                {"start": "a", "moments": {"a": {"lines": [{"role": "player", "text": "Hi"}],
                 "replies": [{"id": "go", "text": "Go", "end": true, "predicate": %s},
                             {"id": "stay", "text": "Stay", "end": true}]}}}""".formatted(predicate);
    }

    /**
     * Keeps a reload's pack input and loads with it, as the reloader does, so the current definitions hold the problems the
     * Java registrations there are now give, such as those other test classes registered.
     */
    private static void reloadedWith(PackInput input) {
        Definitions.setPackInput(input);
        Definitions.set(LiveSources.load(LiveSources.files(), input));
    }

    @Test
    void aChangeLoadsAgainstTheRegistriesTheLastReloadKept() {
        reloadedWith(new PackInput(List.of(), List.of(), registries(id("p", "has_belt"))));

        Outcome inline = LiveSources.apply("klatch", List.of(put(DataFile.CONVERSATION, C, withPredicate("""
                {"type": "minecraft:location_check", "predicate": {"block": {"blocks": "minecraft:gold_block"}}}"""))));
        assertTrue(inline.applied(), inline.problems().toString());
        ReplySpec.PredicateRef predicate = Definitions.current().conversation(C).orElseThrow()
                .moments().get("a").replies().getFirst().predicate().orElseThrow();
        assertTrue(predicate instanceof ReplySpec.PredicateRef.Inline held && held.condition() instanceof LocationCheck,
                "decoded with the registries, naming a block: " + predicate);

        Outcome kept = LiveSources.apply("klatch", List.of(put(DataFile.CONVERSATION, C, withPredicate("\"p:has_belt\""))));
        assertTrue(kept.applied(), "the registries hold the predicate: " + kept.problems());

        Outcome missing = LiveSources.apply("klatch", List.of(put(DataFile.CONVERSATION, C, withPredicate("\"p:has_blet\""))));
        assertFalse(missing.applied());
        String unknown = missing.problems().stream().filter(line -> line.contains("there's no predicate p:has_blet")).findFirst()
                .orElseThrow(() -> new AssertionError("no problem names the predicate: " + missing.problems()));
        // Found after the conversation loaded, and still named as the live entry.
        assertTrue(unknown.startsWith("conversation klatch:c (live source \"klatch\"): "), unknown);
    }

    @Test
    void aChangeBeforeTheDataHasLoadedThrows() {
        long before = LiveSources.version();
        assertThrows(IllegalStateException.class, () -> LiveSources.apply("klatch", List.of(put(DataFile.TRIGGER, T, saying(1)))));
        assertEquals(before, LiveSources.version());
        assertTrue(LiveSources.files().isEmpty());
        assertSame(BarksData.EMPTY, Definitions.current());
    }

    @Test
    void loadGivesTheProblemsOfTheFilesTheReloadCouldntRead() {
        String unreadable = "data/p/barks/triggers/x.json (pack \"file/p\"): can't read it: bad";
        HolderLookup.Provider registries = registries();
        List<String> without = LiveSources.load(List.of(), new PackInput(List.of(), List.of(), registries)).problems();
        List<String> with = LiveSources.load(List.of(), new PackInput(List.of(), List.of(unreadable), registries)).problems();
        assertFalse(without.contains(unreadable), without.toString());
        assertTrue(with.contains(unreadable), with.toString());
        assertEquals(without.size() + 1, with.size(), with.toString());
        assertThrows(IllegalStateException.class, () -> LiveSources.load(List.of(), PackInput.EMPTY));
    }

    /** A put trigger whose check holds this many nested {@code not}s, as an edit. */
    private static Edit deepNots(int depth) {
        JsonObject trigger = JsonParser.parseString(saying(1)).getAsJsonObject();
        com.google.gson.JsonArray checks = new com.google.gson.JsonArray();
        checks.add(BarksDataLoaderTest.nots(depth));
        trigger.add("checks", checks);
        return new Edit(DataFile.TRIGGER, T, trigger);
    }

    /**
     * A put whose check nests a thousand {@code not}s, which no pack's file can, is refused with a problem named by where the
     * nesting starts: it is read no deeper than the most a check may nest, so it can't overflow the stack.
     */
    @Test
    void aPutNestingTooManyNotsIsRefused() throws InterruptedException {
        reloaded();
        Outcome outcome = BarksDataLoaderTest.onAThreadOfItsOwn(() -> LiveSources.apply("klatch", List.of(deepNots(1000)), LOADER));
        assertFalse(outcome.applied());
        assertEquals(List.of("trigger klatch:t (live source \"klatch\"): checks[0]: may nest at most 64 nots, one inside another"),
                outcome.problems());
        assertTrue(LiveSources.ids("klatch", DataFile.TRIGGER).isEmpty());
    }
}
