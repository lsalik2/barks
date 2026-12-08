package net.slk.barks.test;

import static net.slk.barks.api.BarkLiveSource.Kind.CONVERSATION;
import static net.slk.barks.api.BarkLiveSource.Kind.SCENE;
import static net.slk.barks.api.BarkLiveSource.Kind.TRIGGER;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.storage.LevelResource;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkLiveSource;
import net.slk.barks.api.BarkLiveSource.Change;
import net.slk.barks.api.BarkLiveSource.Kind;
import net.slk.barks.api.BarkLiveSource.Result;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.Barks;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.Definitions.PackInput;
import net.slk.barks.core.data.LiveSources;
import net.slk.barks.core.data.Provenance;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.trigger.RightClicks.Answer;
import net.slk.barks.test.BarksMemoryTests.Client;
import net.slk.barks.test.BarksMemoryTests.Room;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Game tests of 1.1's live source, {@link BarkLiveSource}, on a running server: a trigger and conversation put while it runs
 * fire on the next click, with no reload, and a scene put then plays by its id; a refused put leaves the old ones working; a
 * conversation replaced while it plays keeps its version, and the next start uses the new one; live entries are kept through
 * {@code /reload}, where a data pack's file of the same id wins over one, and a pack's trigger can play a live conversation;
 * {@code /bark info} names the live source; a change is applied once, an empty one changes nothing, and none is applied off
 * the server thread. A change once the server has stopped isn't tried here, as game tests run while it runs.
 *
 * <p>A put swaps the current definitions as a reload does, so every test here runs with the tests that reload, apart from
 * the others, and none checks what a neighbour's put or reload could change: each uses the namespace
 * {@code barks_test_live} with ids and tags of its own, and an override list is checked for its line, never as a whole. Live
 * entries outlive a test, so each test's go again as it ends, passed or failed (see {@link Puts}). Clicks are decided as
 * Barks' Fabric glue decides them ({@link BarksTriggersTests#click}), on Barks' own engine, in {@link BarksMemoryTests}'
 * {@link Room}s, for players who join as a client without Barks would (see {@link Client}).
 */
public class BarksLiveSourceTests {
    /** The environment of tests that reload, as BarksDataTests names it: tests of one environment run together, apart. */
    private static final String RELOAD = "barks_test:reload";
    private static final String NAMESPACE = "barks_test_live";
    private static final BarkLiveSource SOURCE = BarkLiveSource.of(NAMESPACE);
    /** The pack id the live source's files have, as a provenance names it. */
    private static final String LIVE_PACK = Provenance.LIVE_PREFIX + NAMESPACE;
    private static final Logger LOGGER = LoggerFactory.getLogger("barks-test");

    private static final Identifier GREET = live("greet");
    private static final Identifier GREET_CLICK = live("greet_click");
    private static final Identifier BAD = live("bad_greet");
    private static final Identifier BAD_CLICK = live("bad_greet_click");
    private static final Identifier REPLACED = live("replaced");
    private static final Identifier REPLACED_CLICK = live("replaced_click");
    private static final Identifier SURVIVES = live("survives");
    private static final Identifier BEATEN = live("beaten");
    private static final Identifier PACK_PLAYED = live("pack_played");
    private static final Identifier PACK_PLAYS = live("pack_plays");
    private static final Identifier INFO = live("info");
    private static final Identifier ONCE = live("once");
    private static final Identifier OFF_THREAD = live("off_thread");
    private static final Identifier OFF_THREAD_LATER = live("off_thread_later");
    private static final Identifier PLAYED_SCENE = live("played_scene");

    /** The line of the scene put and played by its id. */
    private static final String SCENE_LINE = "This scene was put while the server runs.";
    /** The replaced conversation's first line, in the version put first and in the one put while it plays. */
    private static final String FIRST_VERSION = "This is the first version of what I say.";
    private static final String SECOND_VERSION = "This is the second version of what I say.";
    /** The replaced conversation's replies: these tests' own texts, so no other test's player takes them for theirs. */
    private static final String AGAIN = "Say the first line again.";
    private static final String ENOUGH = "That will do.";

    private static Identifier live(String path) {
        return Identifier.fromNamespaceAndPath(NAMESPACE, path);
    }

    /** One entry of a change: its kind, id and JSON. */
    private record Entry(Kind kind, Identifier id, JsonElement json) {}

    /**
     * What one test puts in the live source, and the world data packs it writes, which go again as it ends, passed or failed:
     * live entries outlive a test, and a leftover one would change later tests. A step that fails ends it at once
     * ({@link #run}), and so does an error in a wait that isn't a check failing ({@link #succeedWhen}); a wait that times out
     * ends it just before, as BarksDataTests' {@code cleanUpIfFailed} does for its packs; and a test that passes ends it as
     * its last step ({@link #finish}). Its {@link Room} ends with it.
     *
     * <p>Ending deletes the packs that are still there and reloads, then removes the entries in one change. A pack's trigger
     * that plays a live conversation would make removing the conversation a problem, and the change refused, so the packs go
     * first: {@code /reload} run on the server thread finishes before the command returns, so their files are gone from the
     * data by then.
     */
    private static final class Puts {
        private final GameTestHelper helper;
        private final Room room;
        private final Map<Kind, Set<Identifier>> owned = new EnumMap<>(Kind.class);
        private final Set<String> packs = new LinkedHashSet<>();
        private boolean ended;

        Puts(GameTestHelper helper, int maxTicks) {
            this.helper = helper;
            this.room = new Room(helper, maxTicks);
            helper.runAfterDelay(maxTicks - 2, this::end);
        }

        /** The test's room, whose villagers and players go as it ends. */
        Room room() {
            return room;
        }

        /** Notes an entry as the test's, to be removed as it ends: for a change the test builds itself. */
        void own(Kind kind, Identifier id) {
            owned.computeIfAbsent(kind, k -> new LinkedHashSet<>()).add(id);
        }

        /** Puts one entry with {@link BarkLiveSource#put}, noting it as the test's. */
        Result put(Kind kind, Identifier id, JsonElement json) {
            own(kind, id);
            return SOURCE.put(kind, id, json);
        }

        /** Puts several entries in one change, noting them as the test's. */
        Result putTogether(Entry... entries) {
            Change change = SOURCE.change();
            for (Entry entry : entries) {
                own(entry.kind(), entry.id());
                change.put(entry.kind(), entry.id(), entry.json());
            }
            return change.apply();
        }

        /** Writes a file into a world data pack of the test's, as {@link BarksDataTests#writePack} does. */
        void writePack(String name, String description, String path, JsonElement json) {
            packs.add(name);
            try {
                BarksDataTests.writePack(helper.getLevel().getServer(), name, description, path, json.toString());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** Runs a step of the test. If it fails, the test's entries, packs and room go at once. */
        void run(Runnable step) {
            try {
                step.run();
            } catch (RuntimeException | Error e) {
                endAfter(e);
                throw e;
            }
        }

        /**
         * Succeeds on the first tick the checks pass. A check that fails is tried again next tick, until the test times out
         * and its clean-up runs; anything else that is thrown ends the test's entries, packs and room at once.
         */
        void succeedWhen(Runnable checks) {
            helper.succeedWhen(() -> {
                try {
                    checks.run();
                } catch (GameTestAssertException e) {
                    throw e;
                } catch (RuntimeException | Error e) {
                    endAfter(e);
                    throw e;
                }
            });
        }

        /** Ends what the test put, as its last step, and checks the source holds none of it any more. */
        void finish() {
            end();
            owned.forEach((kind, ids) -> helper.assertTrue(Collections.disjoint(SOURCE.ids(kind), ids),
                    "the test's " + kind + " entries are removed as it ends, got " + SOURCE.ids(kind)));
        }

        /**
         * Ends the room, deletes the packs still there and reloads, and removes the entries, once. A removal the source refuses
         * is logged, as a failed test's clean-up must not hide why it failed; {@link #finish} fails a passing test for it.
         */
        void end() {
            if (ended) {
                return;
            }
            ended = true;
            room.end();
            MinecraftServer server = helper.getLevel().getServer();
            boolean deleted = false;
            for (String pack : packs) {
                if (Files.exists(server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(pack))) {
                    BarksDataTests.deletePack(server, pack);
                    deleted = true;
                }
            }
            if (deleted) {
                BarksDataTests.run(helper, "reload");
            }
            if (owned.isEmpty()) {
                return;
            }
            Change change = SOURCE.change();
            owned.forEach((kind, ids) -> ids.forEach(id -> change.remove(kind, id)));
            Result removed = change.apply();
            if (!removed.applied()) {
                LOGGER.warn("The live source \"{}\" refused to remove a test's entries {}: {}", NAMESPACE, owned, removed.problems());
            }
        }

        /** Ends after a failure, keeping the failure as the one thrown if the clean-up throws too. */
        private void endAfter(Throwable failure) {
            try {
                end();
            } catch (RuntimeException | Error cleanUp) {
                failure.addSuppressed(cleanUp);
            }
        }
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    /** A conversation of one line, which the villager tagged {@code tag} says as {@code npc}; then it ends. */
    private static JsonElement oneLine(String tag, String text) {
        return json("""
                {"start": "greet", "roles": {"npc": {"type": "minecraft:villager", "tag": "%s"}},
                 "moments": {"greet": {"lines": [{"role": "npc", "text": "%s"}], "end": true}}}""".formatted(tag, text));
    }

    /**
     * A conversation of one moment, whose line the villager tagged {@code tag} says as {@code npc}, with two replies: one
     * goes back to the moment, so the line is said again, and the other ends it.
     */
    private static JsonElement repeating(String tag, String text) {
        return json("""
                {"start": "greet", "roles": {"npc": {"type": "minecraft:villager", "tag": "%s"}},
                 "moments": {"greet": {"lines": [{"role": "npc", "text": "%s"}],
                  "replies": [{"id": "again", "text": "%s", "go_to": "greet"}, {"id": "enough", "text": "%s", "end": true}]}}}"""
                .formatted(tag, text, AGAIN, ENOUGH));
    }

    /** A right-click trigger on a villager tagged {@code tag}, playing a conversation in which the villager is {@code npc}. */
    private static JsonElement talkTrigger(String tag, Identifier conversation) {
        return json("""
                {"on": "right_click", "who": {"type": "minecraft:villager", "tag": "%s"}, "conversation": "%s", "role": "npc"}"""
                .formatted(tag, conversation));
    }

    /** A right-click trigger on a villager tagged {@code tag}, which says one line. */
    private static JsonElement lineTrigger(String tag, String text) {
        return json("""
                {"on": "right_click", "who": {"type": "minecraft:villager", "tag": "%s"}, "lines": [{"text": "%s"}]}"""
                .formatted(tag, text));
    }

    /** Spawns a villager of the room, with a tag. */
    private static Villager tagged(Room room, int x, int z, String tag) {
        Villager villager = room.villager(x, z);
        villager.addTag(tag);
        return villager;
    }

    /** The id of the conversation a villager plays in for a player, if any. */
    private static Optional<Identifier> playing(Villager villager, Client player) {
        return Barks.conversationOf(villager, player).flatMap(BarkConversationHandle::id);
    }

    /** The pack the current definitions' trigger of this id came from, as its provenance names it. */
    private static Optional<String> triggerFrom(Identifier id) {
        return Definitions.current().provenance(DataFile.TRIGGER, id).map(Provenance::packId);
    }

    /** The override line of a world data pack's trigger winning over the live source's trigger of the same id. */
    private static String packWins(String pack, Identifier trigger) {
        return "Data pack \"file/" + pack + "\" overrides trigger " + trigger + " (from the live source \"" + NAMESPACE + "\")";
    }

    /** What an action threw, or null if it threw nothing. */
    private static @Nullable Throwable thrownBy(Runnable action) {
        try {
            action.run();
            return null;
        } catch (RuntimeException | Error e) {
            return e;
        }
    }

    /**
     * A conversation and a right-click trigger that plays it, each put on its own while the server runs, fire on the next
     * click, with no reload: before them the click on the villager is as usual, and after them it is taken, and starts the
     * live conversation.
     */
    @GameTest(environment = RELOAD, maxTicks = 100)
    public void aPutTriggerTalksOnTheNextClick(GameTestHelper helper) {
        Puts puts = new Puts(helper, 100);
        puts.run(() -> {
            Villager villager = tagged(puts.room(), 1, 1, "live_greet");
            Client p = puts.room().player("test-live-greet", 2, 2);
            helper.assertTrue(BarksTriggersTests.click(p, villager) == Answer.USUAL, "before the puts, a click on the villager is as usual");
            Result conversation = puts.put(CONVERSATION, GREET, oneLine("live_greet", "Hello from the live source."));
            helper.assertTrue(conversation.applied() && conversation.problems().isEmpty(), "the conversation is kept, got " + conversation);
            Result trigger = puts.put(TRIGGER, GREET_CLICK, talkTrigger("live_greet", GREET));
            helper.assertTrue(trigger.applied() && trigger.problems().isEmpty(), "the trigger playing it is kept, got " + trigger);
            helper.assertTrue(BarksTriggersTests.click(p, villager) == Answer.BLOCK, "the next click on the villager is taken");
            helper.assertTrue(playing(villager, p).equals(Optional.of(GREET)), "and starts the live conversation with P, got "
                    + playing(villager, p));
            puts.finish();
            helper.succeed();
        });
    }

    /**
     * A scene put while the server runs plays by its id at once, with no reload: it is loaded from the live source, it starts
     * near P with the villager as its speaker, and its line is said.
     */
    @GameTest(environment = RELOAD, maxTicks = 100)
    public void aPutScenePlaysByItsId(GameTestHelper helper) {
        Puts puts = new Puts(helper, 100);
        Villager villager = tagged(puts.room(), 1, 1, "live_scene");
        Client p = puts.room().player("test-live-scene", 2, 2);
        puts.run(() -> {
            Result put = puts.put(SCENE, PLAYED_SCENE, json("""
                    {"roles": {"speaker": {"type": "minecraft:villager", "tag": "live_scene"}},
                     "steps": [{"role": "speaker", "text": "%s"}]}""".formatted(SCENE_LINE)));
            helper.assertTrue(put.applied() && put.problems().isEmpty(), "the scene is kept, got " + put);
            Optional<String> from = Definitions.current().provenance(DataFile.SCENE, PLAYED_SCENE).map(Provenance::packId);
            helper.assertTrue(from.equals(Optional.of(LIVE_PACK)), "and loaded from the live source, got " + from);
            BarkStart<BarkSceneHandle> start = Barks.play(PLAYED_SCENE, p, Map.of("speaker", BarkSpeaker.of(villager)));
            helper.assertTrue(start.started(), "it starts by its id, got " + start);
        });
        puts.succeedWhen(() -> {
            helper.assertTrue(puts.room().said(villager).equals(List.of(SCENE_LINE)), "the scene's line has not been said yet, got "
                    + puts.room().said(villager));
            puts.finish();
        });
    }

    /**
     * A put of a trigger with an event that doesn't exist is refused: its result isn't applied, has one problem, in the live
     * form and naming the event, and no override lines; the definitions and the source's entry are as they were, and a click
     * still starts the conversation the old trigger plays.
     */
    @GameTest(environment = RELOAD, maxTicks = 100)
    public void aBadPutKeepsTheOldTalkWorking(GameTestHelper helper) {
        Puts puts = new Puts(helper, 100);
        puts.run(() -> {
            Villager villager = tagged(puts.room(), 1, 1, "live_bad");
            Client p = puts.room().player("test-live-bad", 2, 2);
            JsonElement good = talkTrigger("live_bad", BAD);
            Result kept = puts.putTogether(new Entry(CONVERSATION, BAD, oneLine("live_bad", "Still here, whatever was put.")),
                    new Entry(TRIGGER, BAD_CLICK, good));
            helper.assertTrue(kept.applied() && kept.problems().isEmpty(), "the conversation and its trigger are kept, got " + kept);

            BarksData before = Definitions.current();
            JsonObject bad = good.deepCopy().getAsJsonObject();
            bad.addProperty("on", "nope");
            Result refused = puts.put(TRIGGER, BAD_CLICK, bad);
            helper.assertTrue(!refused.applied(), "a trigger on the event \"nope\" is refused, got " + refused);
            helper.assertTrue(refused.problems().size() == 1, "with one problem, got " + refused.problems());
            String problem = refused.problems().getFirst();
            helper.assertTrue(problem.startsWith("trigger " + BAD_CLICK + " (live source \"" + NAMESPACE + "\"): ") && problem.contains("nope"),
                    "in the live form, naming the event, got " + problem);
            helper.assertTrue(refused.overrides().isEmpty(), "and no override lines, got " + refused.overrides());
            helper.assertTrue(Definitions.current() == before, "the definitions are the very same as before it");
            helper.assertTrue(SOURCE.json(TRIGGER, BAD_CLICK).equals(Optional.of(good)), "the source still holds the old trigger, got "
                    + SOURCE.json(TRIGGER, BAD_CLICK));

            helper.assertTrue(BarksTriggersTests.click(p, villager) == Answer.BLOCK, "a click on the villager is still taken");
            helper.assertTrue(playing(villager, p).equals(Optional.of(BAD)), "and still starts the conversation, got " + playing(villager, p));
            puts.finish();
            helper.succeed();
        });
    }

    /**
     * A conversation replaced while it plays keeps the version it started with: P asks for its first line again, and hears
     * the first version's. Once it has ended, the next click starts the new version, with the new first line.
     */
    @GameTest(environment = RELOAD, maxTicks = 600)
    public void aReplacedConversationPlaysOnTheNextStart(GameTestHelper helper) {
        Puts puts = new Puts(helper, 600);
        Room room = puts.room();
        Villager villager = tagged(room, 1, 1, "live_replaced");
        Client p = room.player("test-live-replaced", 2, 2);
        BarkConversationHandle[] first = {null};
        puts.run(() -> {
            Result put = puts.putTogether(new Entry(CONVERSATION, REPLACED, repeating("live_replaced", FIRST_VERSION)),
                    new Entry(TRIGGER, REPLACED_CLICK, talkTrigger("live_replaced", REPLACED)));
            helper.assertTrue(put.applied() && put.problems().isEmpty(), "the first version and its trigger are kept, got " + put);
            helper.assertTrue(BarksTriggersTests.click(p, villager) == Answer.BLOCK, "a click on the villager is taken");
            first[0] = Barks.conversationOf(villager, p).orElseThrow(() -> new AssertionError("the click starts a conversation with P"));
            helper.assertTrue(first[0].id().equals(Optional.of(REPLACED)), "the live one, got " + first[0].id());
            Result replaced = puts.put(CONVERSATION, REPLACED, repeating("live_replaced", SECOND_VERSION));
            helper.assertTrue(replaced.applied() && replaced.problems().isEmpty(), "the second version is kept while the first plays, got "
                    + replaced);
        });
        int[] step = {0};
        puts.succeedWhen(() -> {
            switch (step[0]) {
                case 0 -> {
                    helper.assertTrue(p.pick(AGAIN) == PickResult.ACCEPTED, "P has not been offered \"" + AGAIN + "\" yet");
                    step[0] = 1;
                }
                case 1 -> {
                    helper.assertTrue(room.said(villager).size() == 2, "the first line has not been said again yet, got " + room.said(villager));
                    helper.assertTrue(room.said(villager).equals(List.of(FIRST_VERSION, FIRST_VERSION)), "the playing conversation keeps "
                            + "its version: asked again, it says the first version's line, got " + room.said(villager));
                    step[0] = 2;
                }
                case 2 -> {
                    helper.assertTrue(p.pick(ENOUGH) == PickResult.ACCEPTED, "P has not been offered \"" + ENOUGH + "\" again yet");
                    step[0] = 3;
                }
                case 3 -> {
                    helper.assertTrue(first[0].isDone(), "the first conversation has not ended yet, got " + first[0].outcome());
                    helper.assertTrue(BarksTriggersTests.click(p, villager) == Answer.BLOCK, "once it has ended, the next click is taken");
                    step[0] = 4;
                }
                default -> {
                    helper.assertTrue(room.said(villager).size() == 3, "the next conversation's line has not started yet, got "
                            + room.said(villager));
                    helper.assertTrue(room.said(villager).getLast().equals(SECOND_VERSION), "the next conversation says the new first "
                            + "line, got " + room.said(villager));
                    puts.finish();
                    return;
                }
            }
            helper.assertTrue(false, "step " + step[0] + " is next");
        });
    }

    private static final String WINS_PACK = "barks_test_live_wins";

    /**
     * A live trigger is still loaded, from the live source, once a reload has finished after it was put. A world data pack's
     * trigger of the same id then wins over it at the next reload: the pack's version is loaded and the override is told. A
     * put of another id the pack has is kept, the pack's file still wins, and its result names the override. With the pack
     * gone, the next reload brings the live versions back. Each step waits for its reload, as the other tests that reload do:
     * the first for a new pack input, which only a reload keeps, and the later ones for the pack's own files to come or go.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void liveEntriesSurviveAReloadAndAPackFileWins(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Puts puts = new Puts(helper, 1200);
        PackInput[] before = {null};
        Result[] beaten = {null};
        puts.run(() -> {
            Result put = puts.put(TRIGGER, SURVIVES, lineTrigger("live_survives", "The live version."));
            helper.assertTrue(put.applied() && put.problems().isEmpty(), "the live trigger is kept, got " + put);
            helper.assertTrue(triggerFrom(SURVIVES).equals(Optional.of(LIVE_PACK)), "and loaded from the live source, got " + triggerFrom(SURVIVES));
            // Each reload keeps a new pack input, and a put keeps the one it found.
            before[0] = Definitions.packInput();
            BarksDataTests.run(helper, "reload");
        });
        int[] step = {0};
        puts.succeedWhen(() -> {
            switch (step[0]) {
                case 0 -> {
                    helper.assertTrue(Definitions.packInput() != before[0], "the reload has not finished");
                    helper.assertTrue(triggerFrom(SURVIVES).equals(Optional.of(LIVE_PACK)), "after it, the live trigger is still loaded, "
                            + "from the live source, got " + triggerFrom(SURVIVES));
                    puts.writePack(WINS_PACK, "triggers that win over live ones", "data/barks_test_live/barks/triggers/survives.json",
                            lineTrigger("live_survives", "The pack's version."));
                    puts.writePack(WINS_PACK, "triggers that win over live ones", "data/barks_test_live/barks/triggers/beaten.json",
                            lineTrigger("live_beaten", "The pack's beaten version."));
                    BarksDataTests.run(helper, "reload");
                    step[0] = 1;
                }
                case 1 -> {
                    helper.assertTrue(triggerFrom(SURVIVES).equals(Optional.of("file/" + WINS_PACK)), "the reload has not loaded the pack's "
                            + "trigger, got " + triggerFrom(SURVIVES));
                    helper.assertTrue(Definitions.current().overrides().contains(packWins(WINS_PACK, SURVIVES)), "the override is told, "
                            + "naming the pack and the live source, got " + Definitions.current().overrides());
                    beaten[0] = puts.put(TRIGGER, BEATEN, lineTrigger("live_beaten", "The live beaten version."));
                    step[0] = 2;
                }
                case 2 -> {
                    helper.assertTrue(beaten[0].applied() && beaten[0].problems().isEmpty(), "a put the pack's file wins over is kept, got "
                            + beaten[0]);
                    helper.assertTrue(beaten[0].overrides().contains(packWins(WINS_PACK, BEATEN)), "and its result names the override, got "
                            + beaten[0].overrides());
                    helper.assertTrue(triggerFrom(BEATEN).equals(Optional.of("file/" + WINS_PACK)), "the pack's file of it is still the "
                            + "one loaded, got " + triggerFrom(BEATEN));
                    BarksDataTests.deletePack(server, WINS_PACK);
                    BarksDataTests.run(helper, "reload");
                    step[0] = 3;
                }
                default -> {
                    helper.assertTrue(triggerFrom(SURVIVES).equals(Optional.of(LIVE_PACK)), "the reload without the pack has not finished: "
                            + "the live version is not back, got " + triggerFrom(SURVIVES));
                    helper.assertTrue(triggerFrom(BEATEN).equals(Optional.of(LIVE_PACK)), "and the other live trigger is loaded, got "
                            + triggerFrom(BEATEN));
                    helper.assertTrue(!Definitions.current().overrides().contains(packWins(WINS_PACK, SURVIVES)), "no override is told any "
                            + "more, got " + Definitions.current().overrides());
                    puts.finish();
                    return;
                }
            }
            helper.assertTrue(false, "step " + step[0] + " is next");
        });
    }

    private static final String PLAYS_PACK = "barks_test_live_plays";

    /**
     * A world data pack's trigger can play a live conversation: with the conversation put first, the reload loads the pack's
     * trigger with no problem about it, and a click on its villager starts the live conversation.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void aPackTriggerCanPlayALiveConversation(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Puts puts = new Puts(helper, 1200);
        Villager villager = tagged(puts.room(), 1, 1, "live_pack_played");
        Client p = puts.room().player("test-live-pack-plays", 2, 2);
        Answer[] answer = {null};
        List<Optional<Identifier>> started = new CopyOnWriteArrayList<>();
        puts.run(() -> {
            Result put = puts.put(CONVERSATION, PACK_PLAYED, oneLine("live_pack_played", "A pack's trigger plays me."));
            helper.assertTrue(put.applied() && put.problems().isEmpty(), "the live conversation is kept, got " + put);
            puts.writePack(PLAYS_PACK, "a trigger playing a live conversation", "data/barks_test_live/barks/triggers/pack_plays.json",
                    talkTrigger("live_pack_played", PACK_PLAYED));
            BarksDataTests.run(helper, "reload");
        });
        int[] step = {0};
        puts.succeedWhen(() -> {
            switch (step[0]) {
                case 0 -> {
                    helper.assertTrue(triggerFrom(PACK_PLAYS).equals(Optional.of("file/" + PLAYS_PACK)), "the reload has not loaded the "
                            + "pack's trigger, got " + triggerFrom(PACK_PLAYS));
                    List<String> problems = Definitions.current().problems();
                    helper.assertTrue(problems.stream().noneMatch(line -> line.contains(PACK_PLAYS.toString()) || line.contains(PACK_PLAYED.toString())),
                            "no problem names the pack's trigger or the live conversation, got " + problems);
                    answer[0] = BarksTriggersTests.click(p, villager);
                    started.add(playing(villager, p));
                    step[0] = 1;
                }
                case 1 -> {
                    helper.assertTrue(answer[0] == Answer.BLOCK, "a click on the villager is taken, got " + answer[0]);
                    helper.assertTrue(started.equals(List.of(Optional.of(PACK_PLAYED))), "and starts the live conversation, got " + started);
                    BarksDataTests.deletePack(server, PLAYS_PACK);
                    BarksDataTests.run(helper, "reload");
                    step[0] = 2;
                }
                default -> {
                    // The live conversation can go only once the pack's trigger has: until then, removing it adds a problem.
                    helper.assertTrue(Definitions.current().trigger(PACK_PLAYS).isEmpty(), "the reload without the pack has not finished");
                    puts.finish();
                    return;
                }
            }
            helper.assertTrue(false, "step " + step[0] + " is next");
        });
    }

    /** {@code /bark info} on a live trigger's id says it comes from the live source, by its namespace. */
    @GameTest(environment = RELOAD)
    public void barkInfoNamesTheLiveSource(GameTestHelper helper) {
        Puts puts = new Puts(helper, 20);
        puts.run(() -> {
            Result put = puts.put(TRIGGER, INFO, lineTrigger("live_info", "Ask about me."));
            helper.assertTrue(put.applied() && put.problems().isEmpty(), "the live trigger is kept, got " + put);
            List<String> said = BarksDataTests.run(helper, "bark info trigger " + INFO);
            String expected = "The trigger " + INFO + " comes from the live source \"" + NAMESPACE + "\"";
            helper.assertTrue(said.equals(List.of(expected)), "/bark info answers \"" + expected + "\", got " + said);
            puts.finish();
            helper.succeed();
        });
    }

    /**
     * A change applied on the server thread is applied once: its result says it was kept and its trigger is loaded, a second
     * apply throws {@link IllegalStateException} and changes nothing, and so do more edits to it.
     */
    @GameTest(environment = RELOAD)
    public void aChangeIsAppliedOnce(GameTestHelper helper) {
        Puts puts = new Puts(helper, 20);
        puts.own(TRIGGER, ONCE);
        puts.run(() -> {
            JsonElement trigger = lineTrigger("live_once", "Once is enough.");
            Change change = SOURCE.change().put(TRIGGER, ONCE, trigger);
            Result result = change.apply();
            helper.assertTrue(result.applied() && result.problems().isEmpty(), "the change is kept, got " + result);
            helper.assertTrue(Definitions.current().trigger(ONCE).isPresent(), "and its trigger is loaded");
            helper.assertTrue(change.toString().endsWith(", spent]"), "the change says it is spent, got " + change);
            BarksData after = Definitions.current();
            Throwable again = thrownBy(change::apply);
            helper.assertTrue(again instanceof IllegalStateException, "applying it again throws IllegalStateException, got " + again);
            Throwable put = thrownBy(() -> change.put(TRIGGER, ONCE, trigger));
            helper.assertTrue(put instanceof IllegalStateException, "and so does putting more into it, got " + put);
            Throwable remove = thrownBy(() -> change.remove(TRIGGER, ONCE));
            helper.assertTrue(remove instanceof IllegalStateException, "and removing from it, got " + remove);
            helper.assertTrue(Definitions.current() == after, "none of which changes the definitions");
            helper.assertTrue(SOURCE.json(TRIGGER, ONCE).equals(Optional.of(trigger)), "or the source's entry, got " + SOURCE.json(TRIGGER, ONCE));
            puts.finish();
            helper.succeed();
        });
    }

    /**
     * A change with no edits, applied on the server thread, is applied with no problems and no override lines, and loads
     * nothing: the definitions are the very same, and the live entries' version hasn't moved.
     */
    @GameTest(environment = RELOAD)
    public void anEmptyChangeApplies(GameTestHelper helper) {
        BarksData before = Definitions.current();
        long version = LiveSources.version();
        Result result = SOURCE.change().apply();
        helper.assertTrue(result.applied(), "an empty change is applied, got " + result);
        helper.assertTrue(result.problems().isEmpty() && result.overrides().isEmpty(), "with no problems and no override lines, got " + result);
        helper.assertTrue(Definitions.current() == before, "the definitions are the very same as before it");
        helper.assertTrue(LiveSources.version() == version, "and the live entries' version hasn't moved, got " + LiveSources.version()
                + " from " + version);
        helper.succeed();
    }

    /** What the other thread of {@link #aChangeOffTheServerThreadThrows} got: what its put threw, its change, and what applying that threw. */
    private record OffThread(@Nullable Throwable put, Change change, @Nullable Throwable apply) {}

    /**
     * A put from another thread throws {@link IllegalStateException}, saying it isn't the server thread, and so does applying
     * a change built there; neither changes anything. The change wasn't spent: applied later on the server thread, it is kept.
     */
    @GameTest(environment = RELOAD, maxTicks = 100)
    public void aChangeOffTheServerThreadThrows(GameTestHelper helper) {
        Puts puts = new Puts(helper, 100);
        puts.own(TRIGGER, OFF_THREAD);
        puts.own(TRIGGER, OFF_THREAD_LATER);
        JsonElement trigger = lineTrigger("live_off_thread", "Put on the right thread.");
        CompletableFuture<OffThread> off = new CompletableFuture<>();
        Thread.ofPlatform().name("barks-test-live-off-thread").start(() -> {
            try {
                Throwable put = thrownBy(() -> SOURCE.put(TRIGGER, OFF_THREAD, trigger));
                Change change = SOURCE.change().put(TRIGGER, OFF_THREAD_LATER, trigger);
                off.complete(new OffThread(put, change, thrownBy(change::apply)));
            } catch (RuntimeException | Error e) {
                off.completeExceptionally(e);
            }
        });
        Result[] later = {null};
        puts.succeedWhen(() -> {
            if (later[0] == null) {
                helper.assertTrue(off.isDone(), "the other thread has not finished");
                OffThread got = off.join();
                helper.assertTrue(got.put() instanceof IllegalStateException && got.put().getMessage().contains("not on the server thread"),
                        "a put off the server thread throws IllegalStateException, saying so, got " + got.put());
                helper.assertTrue(got.apply() instanceof IllegalStateException && got.apply().getMessage().contains("not on the server thread"),
                        "and so does applying a change there, got " + got.apply());
                helper.assertTrue(!SOURCE.ids(TRIGGER).contains(OFF_THREAD) && !SOURCE.ids(TRIGGER).contains(OFF_THREAD_LATER),
                        "neither changed the source, got " + SOURCE.ids(TRIGGER));
                helper.assertTrue(Definitions.current().trigger(OFF_THREAD).isEmpty() && Definitions.current().trigger(OFF_THREAD_LATER).isEmpty(),
                        "or the definitions");
                later[0] = got.change().apply();
            }
            helper.assertTrue(later[0].applied() && later[0].problems().isEmpty(), "the change wasn't spent: applied on the server thread, "
                    + "it is kept, got " + later[0]);
            helper.assertTrue(SOURCE.ids(TRIGGER).contains(OFF_THREAD_LATER), "and the source holds its trigger, got " + SOURCE.ids(TRIGGER));
            puts.finish();
        });
    }
}
