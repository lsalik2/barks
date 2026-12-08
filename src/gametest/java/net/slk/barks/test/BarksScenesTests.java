package net.slk.barks.test;

import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.api.BarkValue;
import net.slk.barks.api.Barks;
import net.slk.barks.api.StartedLine;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.BarksDataLoader;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.SceneTemplate;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.Extras;
import net.slk.barks.core.network.LinePart;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.SpeakerPlace;
import net.slk.barks.core.network.ValueField;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.ServerMarkup;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;

/**
 * Game tests of 0.10.0's conversations, on an engine of each test's own with mock players (R15), as in BarksSpeakersTests: a line
 * cut by {@code <next>} plays its parts in turn, as one line with one handle, and each reader gets the form they can show; a
 * scene's speakers take turns, react to each other as their turns say, its handle and waiting steps work, and its speakers' own
 * lines wait for it; a scene's lines carry their cue, and a cut line's end says how it was cut; and a one-of turn, from a file or
 * built in Java, plays one of its turns, picked with a seeded random source, and one picked to cut in cuts the line before at its
 * marker. Another test's mock players may be in range: to this transport they have no Barks, so they get chat lines, and
 * everything is checked per player. The few tests that need Barks' own engine, for {@code Barks.sceneOf} or {@code /bark stop},
 * watch it through its events.
 */
public class BarksScenesTests {
    /** The line the tests of lines in parts say: three parts. */
    private static final String PARTS = "One<next>Two<next>Three";
    /** The ticks the neutral emotion's arrival opens a bubble for, before typing starts. */
    private static final int OPENING = BarkTiming.openingTicks(BarkEmotions.NEUTRAL.arrival());

    /** Each test's watcher of the Started events of its own speaker, by the speaker's UUID: see {@link #watchStarted}. */
    private static final Map<UUID, Consumer<StartedLine>> STARTED_WATCHERS = new ConcurrentHashMap<>();
    /** Each test's BeforeSay listener for its own speaker, by the speaker's UUID: see {@link Stage#watchBeforeSay}. */
    private static final Map<UUID, BarkEvents.BeforeSay> BEFORE_SAY_WATCHERS = new ConcurrentHashMap<>();

    // Registered once for the whole run, as listeners are global: each hands a line to the watcher of its speaker, if a test
    // watches that speaker, so no other test sees it.
    static {
        BarkEvents.registerStarted(line -> {
            Consumer<StartedLine> watcher = line.speaker().entity().map(entity -> STARTED_WATCHERS.get(entity.getUUID())).orElse(null);
            if (watcher != null) {
                watcher.accept(line);
            }
        });
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            BarkEvents.BeforeSay watcher = speaker.entity().map(entity -> BEFORE_SAY_WATCHERS.get(entity.getUUID())).orElse(null);
            return watcher == null ? bark : watcher.beforeSay(speaker, bark);
        });
    }

    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
    }

    private static byte[] bytes(FriendlyByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    private static ShowBarkPayload show(ReaderValues values, Optional<SpeakerPlace> place, Optional<LinePart> part,
            Optional<SceneCue> cue) {
        return new ShowBarkPayload(place.isPresent() ? -1 : 12, 3, Component.literal(PARTS), BarkShape.SHOUT,
                Identifier.fromNamespaceAndPath("barks", "angry"), Optional.empty(), 10, 20, 60, 64.0f, OptionalInt.empty(), true,
                Component.literal("Guard"), values, place, part, cue);
    }

    private static byte[] encoded(GameTestHelper helper, ShowBarkPayload show) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(buf, show);
        return bytes(buf);
    }

    private static byte[] encoded(EndBarkPayload end) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        EndBarkPayload.STREAM_CODEC.encode(buf, end);
        return bytes(buf);
    }

    /**
     * A show payload as Barks 0.9.0 wrote it: the fixed fields, then the reader's values in extra field 1 and the speaker's
     * place in extra field 2, each only when there is one.
     */
    private static byte[] as090(GameTestHelper helper, ShowBarkPayload p) {
        RegistryFriendlyByteBuf buf = buffer(helper);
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
        return bytes(buf);
    }

    /**
     * A show payload as Barks 0.10.0 writes it: 0.9.0's bytes, then the part in extra field 3 and the cue in field 4, if any.
     * The reply tests use it too, to check that a scene without replies sends what it did.
     */
    static byte[] as0100(GameTestHelper helper, ShowBarkPayload p) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeBytes(as090(helper, p));
        p.part().ifPresent(part -> Extras.write(buf, 3, part::write));
        p.cue().ifPresent(cue -> Extras.write(buf, 4, cue::write));
        return bytes(buf);
    }

    /** An end payload as Barks 0.9.0 wrote it: the fixed fields, then the speaker's place in extra field 1, if there is one. */
    private static byte[] as090(EndBarkPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(p.entityId());
        buf.writeVarInt(p.lineId());
        buf.writeVarInt(p.outcome().ordinal());
        p.place().ifPresent(place -> Extras.write(buf, 1, place::write));
        return bytes(buf);
    }

    /**
     * A show payload's part needs a level's registries, as its text does, so it is a game test: one with a part round-trips,
     * and one without has the very bytes 0.9.0 sent, values and place included.
     */
    @GameTest
    public void aPartRoundTripsAndAPlainLineIsUnchanged(GameTestHelper helper) {
        ReaderValues values = new ReaderValues(Map.of(new ValueRef.Level(), new Resolved.Of(BarkValue.number(7))));
        Optional<SpeakerPlace> place = Optional.of(new SpeakerPlace.Point(new Vec3(10.5, 64, -3.25)));
        RegistryFriendlyByteBuf buf = buffer(helper);
        for (ShowBarkPayload sent : List.of(show(ReaderValues.EMPTY, Optional.empty(), Optional.of(new LinePart(1, 3)), Optional.empty()),
                show(values, place, Optional.of(new LinePart(1, 3)), Optional.empty()))) {
            buf.clear();
            ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
            ShowBarkPayload got = ShowBarkPayload.STREAM_CODEC.decode(buf);
            helper.assertTrue(got.equals(sent), "a show payload with part 1 of 3 round-trips, got " + got);
            helper.assertTrue(got.part().equals(Optional.of(new LinePart(1, 3))), "its part comes back, got " + got.part());
            helper.assertTrue(!buf.isReadable(), "and it is read to its end");
        }
        for (ShowBarkPayload plain : List.of(show(ReaderValues.EMPTY, Optional.empty(), Optional.empty(), Optional.empty()),
                show(values, place, Optional.empty(), Optional.empty()))) {
            buf.clear();
            ShowBarkPayload.STREAM_CODEC.encode(buf, plain);
            helper.assertTrue(Arrays.equals(bytes(buf), as090(helper, plain)),
                    "a show payload with no part has 0.9.0's bytes, with values " + !plain.values().isEmpty() + " and a place "
                            + plain.place().isPresent());
        }
        helper.succeed();
    }

    /** A scene line's cue goes in field 4, after any part, and round-trips. */
    @GameTest
    public void aCueRoundTripsInFieldFour(GameTestHelper helper) {
        Optional<SceneCue> cue = Optional.of(new SceneCue(7, SceneCue.SHOUT_OVER | SceneCue.CUT_AT_MARKER));
        RegistryFriendlyByteBuf buf = buffer(helper);
        for (Optional<LinePart> part : List.of(Optional.<LinePart>empty(), Optional.of(new LinePart(1, 3)))) {
            ShowBarkPayload sent = show(ReaderValues.EMPTY, Optional.empty(), part, cue);
            helper.assertTrue(Arrays.equals(encoded(helper, sent), as0100(helper, sent)), "the cue is in field 4, with a part " + part.isPresent());
            buf.clear();
            ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
            ShowBarkPayload got = ShowBarkPayload.STREAM_CODEC.decode(buf);
            helper.assertTrue(got.equals(sent), "a show payload with a cue round-trips, got " + got);
            helper.assertTrue(!buf.isReadable(), "and it is read to its end");
        }
        helper.succeed();
    }

    // The server playing a line in parts, on engines of the tests' own.

    /** An engine of the test's own, opened for the test server. */
    private static BarkEngine engine(GameTestHelper helper, RecordingTransport transport) {
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        engine.open(helper.getLevel().getServer());
        return engine;
    }

    /** Hands the speaker's Started events to the watcher, until {@link #end} runs. */
    private static void watchStarted(Entity speaker, Consumer<StartedLine> watcher) {
        STARTED_WATCHERS.put(speaker.getUUID(), watcher);
    }

    /** Ends a test's own engine: stops watching its speaker, clears the engine and takes its mock players out of the level. */
    private static void end(GameTestHelper helper, BarkEngine engine, RecordingTransport transport, Entity speaker) {
        STARTED_WATCHERS.remove(speaker.getUUID());
        engine.clear();
        transport.removePlayers(helper);
    }

    /** Runs a test's last checks after a delay, then succeeds. The engine ends whether the checks pass or not. */
    private static void checkLater(GameTestHelper helper, int delay, Runnable checks, Runnable end) {
        helper.runAfterDelay(delay, () -> {
            try {
                checks.run();
            } finally {
                end.run();
            }
            helper.succeed();
        });
    }

    /** The turn a show payload's bubble takes on the server: thinking, the neutral opening, typing and hold. */
    private static int turn(ShowBarkPayload show) {
        return BarkTiming.turnTicks(show.thinkingTicks(), BarkTiming.openingTicks(BarkEmotions.NEUTRAL.arrival()), show.typingTicks(),
                show.holdTicks());
    }

    private static void assertOutcome(GameTestHelper helper, BarkHandle handle, BarkOutcome expected, String what) {
        helper.assertTrue(handle.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + handle.outcome());
    }

    private static void assertOutcome(GameTestHelper helper, BarkSceneHandle scene, BarkOutcome expected, String what) {
        helper.assertTrue(scene.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + scene.outcome());
    }

    /** One part after another, a gap after each turn, each a show payload of the whole line with its part. */
    @GameTest(maxTicks = 200)
    public void aLineWithPartsShowsThemInTurn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            helper.onEachTick(() -> engine.tick(server));
            engine.say(villager, Bark.of(Component.literal(PARTS)).build());
            helper.assertTrue(transport.shows(current).size() == 1, "only the first part shows at once, got " + transport.got(current));
            checkLater(helper, 120, () -> {
                List<ShowBarkPayload> shows = transport.shows(current);
                helper.assertTrue(shows.size() == 3, "the protocol 5 reader was sent three bubbles, got " + transport.got(current));
                int first = shows.getFirst().lineId();
                for (int k = 0; k < 3; k++) {
                    ShowBarkPayload show = shows.get(k);
                    helper.assertTrue(show.lineId() == first + k,
                            "part " + k + " has the next line id, " + (first + k) + ", got " + show.lineId());
                    helper.assertTrue(show.part().equals(Optional.of(new LinePart(k, 3))),
                            "part " + k + " is " + k + " of 3, got " + show.part());
                    helper.assertTrue(show.text().getString().equals(PARTS),
                            "part " + k + " carries the whole line, got " + show.text().getString());
                }
                List<Long> sent = transport.sentTicks(current, "show " + PARTS);
                for (int k = 1; k < 3; k++) {
                    long expected = sent.get(k - 1) + turn(shows.get(k - 1)) + BarkTiming.GAP_TICKS;
                    helper.assertTrue(sent.get(k) == expected, "part " + k + " is sent the gap after part " + (k - 1) + "'s turn, on tick "
                            + expected + ", got " + sent.get(k));
                }
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A reader on Barks 0.9 gets each part as an ordinary line in the server's translation, with no part field. */
    @GameTest(maxTicks = 200)
    public void anOlderReaderGetsEachPartAsItsOwnLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            ServerPlayer older = transport.player(helper, 2, 2, 4, BarksProtocol.FOURTH, true);
            helper.onEachTick(() -> engine.tick(server));
            engine.say(villager, Bark.of(Component.literal(PARTS)).build());
            checkLater(helper, 120, () -> {
                List<ShowBarkPayload> shows = transport.shows(older);
                helper.assertTrue(shows.stream().map(show -> show.text().getString()).toList().equals(List.of("One", "Two", "Three")),
                        "the protocol 4 reader's texts are the parts, got " + transport.got(older));
                helper.assertTrue(shows.stream().allMatch(show -> show.part().isEmpty()), "with no part field");
                helper.assertTrue(shows.stream().map(ShowBarkPayload::lineId).toList()
                                .equals(transport.shows(current).stream().map(ShowBarkPayload::lineId).toList()),
                        "with the protocol 5 reader's line ids");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** The parts are one line: one Started event, with the whole bark, and one handle, which finishes with the last part. */
    @GameTest(maxTicks = 200)
    public void oneHandleAndOneStartedForAllParts(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            List<StartedLine> started = new ArrayList<>();
            watchStarted(villager, started::add);
            helper.onEachTick(() -> engine.tick(server));
            Bark bark = Bark.of(Component.literal(PARTS)).build();
            BarkHandle handle = engine.say(villager, bark);
            long[] doneAt = {-1};
            handle.onFinish(outcome -> doneAt[0] = server.getTickCount());
            checkLater(helper, 160, () -> {
                helper.assertTrue(started.size() == 1, "Started fired once, got " + started.size());
                helper.assertTrue(started.getFirst().bark().equals(bark), "with the whole bark, got " + started.getFirst().bark());
                helper.assertTrue(started.getFirst().handle() == handle, "and the line's handle");
                List<ShowBarkPayload> shows = transport.shows(current);
                helper.assertTrue(shows.size() == 3, "the three parts were sent, got " + transport.got(current));
                long last = transport.sentTicks(current, "show " + PARTS).get(2);
                assertOutcome(helper, handle, BarkOutcome.FINISHED, "the line in parts");
                helper.assertTrue(doneAt[0] == last + turn(shows.get(2)), "the handle is done as part 2's turn ends, on tick "
                        + (last + turn(shows.get(2))) + ", got " + doneAt[0]);
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A line cancelled while its second part shows ends there: its last part is never sent. */
    @GameTest(maxTicks = 200)
    public void cancellingBetweenPartsEndsTheRest(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            helper.onEachTick(() -> engine.tick(server));
            BarkHandle handle = engine.say(villager, Bark.of(Component.literal(PARTS)).build());
            boolean[] cancelled = {false};
            helper.onEachTick(() -> {
                if (!cancelled[0] && transport.shows(current).size() == 2) {
                    cancelled[0] = true;
                    helper.assertTrue(!handle.isDone(), "the handle plays on between parts, got " + handle.outcome());
                    handle.cancel();
                }
            });
            checkLater(helper, 160, () -> {
                helper.assertTrue(cancelled[0], "part 1 showed, and the line was cancelled during it");
                assertOutcome(helper, handle, BarkOutcome.CANCELLED, "the line cancelled during part 1");
                List<ShowBarkPayload> shows = transport.shows(current);
                helper.assertTrue(shows.size() == 2, "part 2 was never sent, got " + transport.got(current));
                List<EndBarkPayload> ends = transport.ends(current);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == shows.get(1).lineId()
                        && ends.getFirst().outcome() == BarkOutcome.CANCELLED, "part 1 was ended CANCELLED, got " + ends);
                helper.assertTrue(!engine.isSpeaking(villager), "the villager is done speaking");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A line's thinking comes before its first part only, and its duration is each part's hold. */
    @GameTest(maxTicks = 200)
    public void thinkingOnlyBeforeTheFirstPartAndDurationForEach(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            helper.onEachTick(() -> engine.tick(server));
            engine.say(villager, Bark.of(Component.literal(PARTS)).thinking(20).duration(30).build());
            checkLater(helper, 130, () -> {
                List<ShowBarkPayload> shows = transport.shows(current);
                helper.assertTrue(shows.size() == 3, "the three parts were sent, got " + transport.got(current));
                helper.assertTrue(shows.stream().map(ShowBarkPayload::thinkingTicks).toList().equals(List.of(20, 0, 0)),
                        "only part 0 thinks, 20 ticks, got " + shows.stream().map(ShowBarkPayload::thinkingTicks).toList());
                helper.assertTrue(shows.stream().allMatch(show -> show.holdTicks() == 30),
                        "every part holds 30 ticks, got " + shows.stream().map(ShowBarkPayload::holdTicks).toList());
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A player without Barks reads the line once, in chat, its parts joined with spaces, as its first part starts. */
    @GameTest(maxTicks = 200)
    public void playersWithoutBarksGetTheWholeLineOnce(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> end(helper, engine, transport, villager);
        boolean scheduled = false;
        try {
            ServerPlayer current = transport.player(helper, 1, 2, 4, BarksProtocol.FIFTH, true);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 4, false, false);
            helper.onEachTick(() -> engine.tick(server));
            engine.say(villager, Bark.of(Component.literal(PARTS)).build());
            checkLater(helper, 120, () -> {
                helper.assertTrue(transport.shows(current).size() == 3, "the three parts were sent, got " + transport.got(current));
                transport.expect(helper, vanilla, List.of("chat Villager: One Two Three"), "the player without Barks gets one chat line");
                long chat = transport.sentTicks(vanilla, "chat Villager: One Two Three").getFirst();
                long first = transport.sentTicks(current, "show " + PARTS).getFirst();
                helper.assertTrue(chat == first, "the chat line is sent as part 0 starts, on tick " + first + ", got " + chat);
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    // Scenes, on a stage of each test's own: see Stage.

    /** A plain line, with every option at its default. */
    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /** Where a bubble starts typing on the server: the tick it was sent on, plus its thinking and opening. */
    private static long typingStart(ShowBarkPayload show, long sentAt) {
        return sentAt + show.thinkingTicks() + OPENING;
    }

    /** Where a bubble finishes typing on the server: the tick it was sent on, plus its thinking, opening and typing. */
    private static long typingEnd(ShowBarkPayload show, long sentAt) {
        return typingStart(show, sentAt) + show.typingTicks();
    }

    /** The ticks the server takes to type a neutral line up to its first {@code <cut>}, at the default speed. */
    private static int ticksToMarker(String text) {
        ParsedLine<Object> parsed = BarkMarkup.parse(List.of(new StyledRun<>(text, null)), ServerMarkup.context());
        return BarkTiming.typingTicksBefore(parsed, parsed.cutAt().orElseThrow(), BarkTiming.DEFAULT_TYPING_CPS,
                BarkEmotions.NEUTRAL.emphasis().typingFactor());
    }

    /** A bubble's cue flags, or empty for a bubble with no cue. */
    private static Optional<Integer> flags(ShowBarkPayload show) {
        return show.cue().map(SceneCue::flags);
    }

    /** Fails the test with a message unless the action throws IllegalArgumentException. */
    private static void assertRefused(GameTestHelper helper, Runnable action, String what) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        helper.assertTrue(false, what + " should have been refused with IllegalArgumentException");
    }

    /** Runs a command as the server, from the test's corner, as BarksServerTests does. */
    private static void runCommand(GameTestHelper helper, String command) {
        MinecraftServer server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack().withLevel(helper.getLevel()).withPosition(helper.absoluteVec(new Vec3(1, 2, 1)));
        server.getCommands().performPrefixedCommand(source, command);
    }

    /**
     * A scene test's own engine, with villagers A and B and a protocol 5 reader beside them. Each tick it runs the test's
     * actions first, then the engine's pass, so the two come in a known order: an action that discards a speaker, say, is
     * seen by that tick's pass.
     */
    private static final class Stage {
        final GameTestHelper helper;
        final MinecraftServer server;
        final RecordingTransport transport = new RecordingTransport();
        final BarkEngine engine;
        final Entity a;
        final Entity b;
        final ServerPlayer reader;
        private final List<Runnable> actions = new CopyOnWriteArrayList<>();
        private final List<Entity> watched = new CopyOnWriteArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.engine = engine(helper, transport);
            this.a = villager(1, 1);
            this.b = villager(3, 1);
            this.reader = transport.player(helper, 2, 2, 3, BarksProtocol.FIFTH, true);
            helper.onEachTick(() -> {
                actions.forEach(Runnable::run);
                engine.tick(server);
            });
        }

        /** Spawns another villager on the stage. */
        Entity villager(int x, int z) {
            return helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, x, 2, z);
        }

        /** Runs the action each tick, before the engine's pass. */
        void everyTick(Runnable action) {
            actions.add(action);
        }

        /** Runs the action once, before the engine's pass, on the first tick the condition holds. */
        void once(BooleanSupplier when, Runnable action) {
            boolean[] done = {false};
            everyTick(() -> {
                if (!done[0] && when.getAsBoolean()) {
                    done[0] = true;
                    action.run();
                }
            });
        }

        /** Whether the reader's first bubble of this text is typing on the server, at least five ticks in. */
        boolean typing(String text) {
            return !sent(text).isEmpty() && now() >= typingStart(text) + 5 && now() < typingEnd(text);
        }

        /** Hands the speaker's Started events to the watcher, until the stage ends. */
        void watchStarted(Entity speaker, Consumer<StartedLine> watcher) {
            watched.add(speaker);
            STARTED_WATCHERS.put(speaker.getUUID(), watcher);
        }

        /** Runs the listener for the speaker's lines before they are said, until the stage ends. */
        void watchBeforeSay(Entity speaker, BarkEvents.BeforeSay listener) {
            watched.add(speaker);
            BEFORE_SAY_WATCHERS.put(speaker.getUUID(), listener);
        }

        long now() {
            return server.getTickCount();
        }

        /** The ticks the reader was sent a bubble of this text on, in order. */
        List<Long> sent(String text) {
            return transport.sentTicks(reader, "show " + text);
        }

        /** The first bubble of this text the reader was sent. */
        ShowBarkPayload show(String text) {
            List<ShowBarkPayload> shows = transport.shows(reader).stream().filter(show -> show.text().getString().equals(text)).toList();
            helper.assertTrue(!shows.isEmpty(), "the reader was sent \"" + text + "\", got " + transport.got(reader));
            return shows.getFirst();
        }

        /** Where the first bubble of this text the reader was sent starts typing on the server. */
        long typingStart(String text) {
            return BarksScenesTests.typingStart(show(text), sent(text).getFirst());
        }

        /** Where the first bubble of this text the reader was sent finishes typing on the server. */
        long typingEnd(String text) {
            return BarksScenesTests.typingEnd(show(text), sent(text).getFirst());
        }

        /** Where the first bubble of this text the reader was sent ends its turn on the server, after its hold. */
        long turnEnd(String text) {
            return sent(text).getFirst() + turn(show(text));
        }

        /** Runs the test's setup. If it fails before its checks run, the stage ends at once. */
        void run(Runnable setup) {
            try {
                setup.run();
            } catch (RuntimeException | Error e) {
                end();
                throw e;
            }
        }

        /** Runs the test's last checks after a delay, then succeeds. The stage ends whether the checks pass or not. */
        void checkLater(int delay, Runnable checks) {
            BarksScenesTests.checkLater(helper, delay, checks, this::end);
        }

        /** Ends the stage: stops watching its speakers, clears its engine and takes its mock players out of the level. */
        void end() {
            for (Entity speaker : watched) {
                STARTED_WATCHERS.remove(speaker.getUUID());
                BEFORE_SAY_WATCHERS.remove(speaker.getUUID());
            }
            actions.clear();
            engine.clear();
            transport.removePlayers(helper);
        }
    }

    // What a scene refuses as it is built, where a speaker is needed (the rest is BarkSceneTest's).

    @GameTest
    public void aTurnRefusesItsOwnAudienceRangeOrInterrupt(GameTestHelper helper) {
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        assertRefused(helper, () -> BarkTurn.of(villager, Bark.of(Component.literal("x")).range(8).build()), "a turn with range(8)");
        assertRefused(helper, () -> BarkTurn.of(villager, Bark.of(Component.literal("x")).audience(Set.of(UUID.randomUUID())).build()),
                "a turn with an audience");
        assertRefused(helper, () -> BarkTurn.of(villager, Bark.of(Component.literal("x")).interrupt().build()), "a turn with interrupt()");
        assertRefused(helper, () -> BarkTurn.of(villager, line("x")).pauseBefore(-1), "a pause of -1");
        BarkTurn turn = BarkTurn.of(villager, line("x")).pauseBefore(5).reaction(BarkReaction.flinch());
        helper.assertTrue(turn.pauseBeforeTicks() == 5 && turn.reaction().equals(Optional.of(BarkReaction.flinch()))
                && turn.speaker().equals(BarkSpeaker.of(villager)) && turn.bark().equals(line("x")), "a turn keeps what it was given, got " + turn);
        helper.assertTrue(BarkTurn.of(villager, line("x")).pauseBeforeTicks() == 0 && BarkTurn.of(villager, line("x")).reaction().isEmpty(),
                "with no pause and no reaction by default");
        helper.assertTrue(turn.equals(BarkTurn.of(BarkSpeaker.of(villager), line("x")).pauseBefore(5).reaction(BarkReaction.flinch())),
                "and two turns alike are equal");
        helper.succeed();
    }

    @GameTest
    public void aReactionNeedsALineBeforeIt(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity b = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        for (BarkReaction reaction : List.of(BarkReaction.cutIn(), BarkReaction.shoutOver(), BarkReaction.aside(), BarkReaction.atSameTime())) {
            assertRefused(helper, () -> BarkScene.builder().then(BarkTurn.of(a, line("x")).reaction(reaction)).then(b, line("y")).build(),
                    "a first turn with " + reaction);
            assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).waitHere("reply").then(BarkTurn.of(b, line("y")).reaction(reaction))
                    .build(), "a turn with " + reaction + " right after a waiting step");
        }
        BarkScene flinching = BarkScene.builder().then(BarkTurn.of(a, line("x")).reaction(BarkReaction.flinch())).build();
        helper.assertTrue(flinching.steps().size() == 1, "a first turn may flinch, got " + flinching);
        helper.succeed();
    }

    @GameTest
    public void aReactionComesFromSomeoneElse(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity b = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).then(BarkTurn.of(a, line("y")).reaction(BarkReaction.atSameTime()))
                .build(), "A, then A at the same time");
        // A cut in reacts to the closest turn before it that isn't an aside: A, not B's aside.
        assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).then(BarkTurn.of(b, line("y")).reaction(BarkReaction.aside()))
                .then(BarkTurn.of(a, line("z")).reaction(BarkReaction.cutIn())).build(), "A, B's aside, then A cutting in");
        BarkScene fine = BarkScene.builder().then(a, line("x")).then(BarkTurn.of(b, line("y")).reaction(BarkReaction.shoutOver()))
                .then(BarkTurn.of(a, line("z")).reaction(BarkReaction.cutIn())).build();
        helper.assertTrue(fine.steps().size() == 3, "A, B shouting over, then A cutting in is fine, got " + fine);
        helper.succeed();
    }

    @GameTest
    public void stepNamesAreUnique(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).waitHere("reply").then(a, line("y")).waitHere("reply").build(),
                "two steps named reply");
        assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).waitHere(" "), "a step named with a space");
        BarkScene two = BarkScene.builder().then(a, line("x")).waitHere("reply").then(a, line("y")).waitHere("again", 40).build();
        helper.assertTrue(two.steps().get(1).waitingStep().equals(Optional.of("reply")) && two.steps().get(1).timeoutTicks().isEmpty()
                && two.steps().get(3).timeoutTicks().equals(OptionalInt.of(40)) && two.steps().get(1).turn().isEmpty(),
                "steps keep their names and timeouts, got " + two.steps());
        helper.succeed();
    }

    /** A scene keeps its audience, range and interruption setting, and has the ruled defaults. */
    @GameTest
    public void aSceneKeepsItsSettings(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        BarkScene plain = BarkScene.builder().then(a, line("x")).build();
        helper.assertTrue(plain.audience().isEmpty() && plain.range().isEmpty() && !plain.interruptsWhenHurt(),
                "no audience, range or hurt trigger by default, got " + plain);
        helper.assertTrue(plain.interruption().equals(BarkInterruption.pause()), "and a pause, got " + plain.interruption());
        UUID one = UUID.randomUUID();
        BarkScene set = BarkScene.builder().then(a, line("x")).audience(Set.of(one)).range(24).interruption(BarkInterruption.cutOff())
                .interruptWhenHurt().build();
        helper.assertTrue(set.audience().equals(Optional.of(Set.of(one))) && set.range().equals(OptionalDouble.of(24))
                && set.interruption().equals(BarkInterruption.cutOff()) && set.interruptsWhenHurt(), "a scene keeps its settings, got " + set);
        helper.assertTrue(set.equals(BarkScene.builder().then(a, line("x")).audience(Set.of(one)).range(24)
                .interruption(BarkInterruption.cutOff()).interruptWhenHurt().build()), "and two scenes alike are equal");
        helper.succeed();
    }

    // Turns.

    @GameTest(maxTicks = 200)
    public void turnsTakeTurnsAcrossSpeakers(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Morning")).then(stage.b, line("Morning to you"))
                    .then(stage.a, line("Fine day")).build());
            stage.checkLater(150, () -> {
                long b = stage.typingEnd("Morning") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Morning to you").equals(List.of(b)), "B is sent a beat after A finishes typing, on tick " + b
                        + ", got " + stage.sent("Morning to you"));
                long again = stage.typingEnd("Morning to you") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Fine day").equals(List.of(again)), "and A again a beat after B, on tick " + again + ", got "
                        + stage.sent("Fine day"));
                helper.assertTrue(stage.transport.shows(stage.reader).stream().map(ShowBarkPayload::entityId).toList()
                        .equals(List.of(stage.a.getId(), stage.b.getId(), stage.a.getId())), "from A, B and A");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aPauseBeforeALineAddsToTheBeat(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Wait for it")).then(BarkTurn.of(stage.b, line("There")).pauseBefore(30))
                    .build());
            stage.checkLater(120, () -> {
                long expected = stage.typingEnd("Wait for it") + 40;
                helper.assertTrue(stage.sent("There").equals(List.of(expected)), "B is sent 40 ticks after A finishes typing, on tick "
                        + expected + ", got " + stage.sent("There"));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aLineAtTheSameTimeStartsWithTheOneBefore(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Now"))
                    .then(BarkTurn.of(stage.b, line("Now, all together, at once")).reaction(BarkReaction.atSameTime()))
                    .then(stage.a, line("Done")).build());
            stage.checkLater(150, () -> {
                long a = stage.sent("Now").getFirst();
                helper.assertTrue(stage.sent("Now, all together, at once").equals(List.of(a)), "B is sent on A's tick, " + a + ", got "
                        + stage.sent("Now, all together, at once"));
                long later = Math.max(stage.typingEnd("Now"), stage.typingEnd("Now, all together, at once"));
                helper.assertTrue(later == stage.typingEnd("Now, all together, at once") && later > stage.typingEnd("Now"),
                        "B finishes typing after A");
                helper.assertTrue(stage.sent("Done").equals(List.of(later + BarkTiming.BEAT_TICKS)),
                        "the third turn waits for the later typing end, plus the beat, tick " + (later + BarkTiming.BEAT_TICKS) + ", got "
                                + stage.sent("Done"));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aSceneFinishesAfterItsLastLine(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("First")).then(stage.b, line("Last one")).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            stage.checkLater(150, () -> {
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
                long last = Math.max(stage.turnEnd("First"), stage.turnEnd("Last one"));
                helper.assertTrue(doneAt[0] == last, "it finishes as its last line's turn ends, on tick " + last + ", got " + doneAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void isSpeakingIsTrueThroughoutTheScene(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Hey")).then(stage.b, line("What"))
                    .then(stage.a, line("Nothing")).build());
            int[] ticks = {0};
            Runnable both = () -> helper.assertTrue(stage.engine.isSpeaking(stage.a) && stage.engine.isSpeaking(stage.b),
                    "A and B speak on tick " + stage.now() + " of the scene, got " + stage.engine.isSpeaking(stage.a) + " and "
                            + stage.engine.isSpeaking(stage.b));
            both.run();
            stage.everyTick(() -> {
                if (!scene.isDone()) {
                    ticks[0]++;
                    both.run();
                }
            });
            stage.checkLater(150, () -> {
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
                helper.assertTrue(ticks[0] > stage.turnEnd("Nothing") - stage.sent("Hey").getFirst() - 2,
                        "they were checked on every tick of the scene, got " + ticks[0]);
                helper.assertTrue(!stage.engine.isSpeaking(stage.a) && !stage.engine.isSpeaking(stage.b), "and stop speaking with it");
            });
        });
    }

    // Reactions, and what a scene's lines tell the client.

    @GameTest(maxTicks = 200)
    public void sceneLinesCarryTheirSceneAndPlainLinesDoNot(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            Entity e = stage.villager(5, 5);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Morning")).then(stage.b, line("Morning to you")).build());
            stage.engine.play(BarkScene.builder().then(c, line("Evening")).then(d, line("Evening to you")).build());
            stage.engine.say(e, line("Just passing"));
            stage.checkLater(120, () -> {
                Optional<SceneCue> first = stage.show("Morning").cue();
                helper.assertTrue(first.isPresent() && first.get().flags() == 0, "a plain turn's line has a cue with no flags, got " + first);
                helper.assertTrue(stage.show("Morning to you").cue().equals(first), "the scene's next line has the same cue, got "
                        + stage.show("Morning to you").cue());
                Optional<SceneCue> second = stage.show("Evening").cue();
                helper.assertTrue(second.isPresent() && stage.show("Evening to you").cue().equals(second),
                        "the other scene's lines share theirs, got " + second + " and " + stage.show("Evening to you").cue());
                helper.assertTrue(second.get().sceneId() != first.get().sceneId(), "and its scene id differs, got " + second + " and " + first);
                ShowBarkPayload plain = stage.show("Just passing");
                helper.assertTrue(plain.cue().isEmpty() && Arrays.equals(encoded(helper, plain), as090(helper, plain)),
                        "an ordinary line has no cue, and 0.9.0's bytes, got " + plain.cue());
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aCutInEndsTheLineBeforeAtItsMarker(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String cut = "Wait, I wa<cut>nted to tell you";
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            stage.engine.play(BarkScene.builder().then(stage.a, line(cut))
                    .then(BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())).build());
            stage.checkLater(120, () -> {
                helper.assertTrue(flags(stage.show(cut)).equals(Optional.of(SceneCue.CUT_AT_MARKER)),
                        "A's bubble is told it is cut at its marker, got " + stage.show(cut).cue());
                long lands = stage.typingStart(cut) + ticksToMarker(cut);
                helper.assertTrue(stage.sent("Not now!").equals(List.of(lands)), "B is sent as A's typing reaches the marker, on tick "
                        + lands + ", got " + stage.sent("Not now!"));
                helper.assertTrue(flags(stage.show("Not now!")).equals(Optional.of(0)), "a cut in has no flag of its own, got "
                        + stage.show("Not now!").cue());
                List<EndBarkPayload> ends = stage.transport.ends(stage.reader);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == stage.show(cut).lineId()
                        && ends.getFirst().outcome() == BarkOutcome.INTERRUPTED && ends.getFirst().how() == EndBarkPayload.HOW_CUT,
                        "A's reader is sent its end, INTERRUPTED and cut, got " + ends);
                helper.assertTrue(stage.transport.sentTicks(stage.reader, "end " + cut + " INTERRUPTED").equals(List.of(lands)),
                        "on that tick, " + lands + ", got " + stage.transport.sentTicks(stage.reader, "end " + cut + " INTERRUPTED"));
                helper.assertTrue(started.size() == 1 && started.getFirst().handle().outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)),
                        "and A's line ends INTERRUPTED, got " + started.stream().map(line -> line.handle().outcome()).toList());
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aCutInWithoutAMarkerLandsHalfwayOrAtTheDelay(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            String halfway = "This line has no marker, so it is cut halfway";
            String delayed = "Nor has this one, but it is cut fifteen ticks in";
            stage.engine.play(BarkScene.builder().then(stage.a, line(halfway))
                    .then(BarkTurn.of(stage.b, line("Hey")).reaction(BarkReaction.cutIn())).build());
            stage.engine.play(BarkScene.builder().then(c, line(delayed))
                    .then(BarkTurn.of(d, line("Oi")).reaction(BarkReaction.cutIn(15))).build());
            stage.checkLater(120, () -> {
                helper.assertTrue(flags(stage.show(halfway)).equals(Optional.of(0)), "a line with no marker isn't told it is cut there, got "
                        + stage.show(halfway).cue());
                long half = stage.typingStart(halfway) + stage.show(halfway).typingTicks() / 2;
                helper.assertTrue(stage.sent("Hey").equals(List.of(half)), "B lands halfway through A's typing, on tick " + half + ", got "
                        + stage.sent("Hey"));
                helper.assertTrue(stage.show(delayed).typingTicks() > 15, "C types for longer than 15 ticks");
                long in15 = stage.typingStart(delayed) + 15;
                helper.assertTrue(stage.sent("Oi").equals(List.of(in15)), "D lands 15 ticks into C's typing, on tick " + in15 + ", got "
                        + stage.sent("Oi"));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aShoutOverKnocksTheLineBefore(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String knocked = "Let me finish what I was saying";
            stage.engine.play(BarkScene.builder().then(stage.a, line(knocked))
                    .then(BarkTurn.of(stage.b, line("ENOUGH!")).reaction(BarkReaction.shoutOver())).build());
            stage.checkLater(120, () -> {
                helper.assertTrue(flags(stage.show("ENOUGH!")).equals(Optional.of(SceneCue.SHOUT_OVER)), "B's bubble shouts over, got "
                        + stage.show("ENOUGH!").cue());
                List<EndBarkPayload> ends = stage.transport.ends(stage.reader);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == stage.show(knocked).lineId()
                        && ends.getFirst().outcome() == BarkOutcome.INTERRUPTED && ends.getFirst().how() == EndBarkPayload.HOW_KNOCKED,
                        "A's reader is sent its end, INTERRUPTED and knocked, got " + ends);
                helper.assertTrue(stage.transport.sentTicks(stage.reader, "end " + knocked + " INTERRUPTED").equals(stage.sent("ENOUGH!")),
                        "as B is sent, on tick " + stage.sent("ENOUGH!"));
                // The client knocks A's bubble away from the shout it already shows, so B's show must come first.
                List<String> got = stage.transport.got(stage.reader);
                int shout = got.indexOf("show ENOUGH!");
                helper.assertTrue(shout >= 0 && got.indexOf("end " + knocked + " INTERRUPTED") > shout,
                        "B's show goes out before A's end, got " + got);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aCutLandsInTheLastPartOfALineWithParts(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String parts = "One<next>Two wa<cut>nted";
            stage.engine.play(BarkScene.builder().then(stage.a, line(parts))
                    .then(BarkTurn.of(stage.b, line("No")).reaction(BarkReaction.cutIn())).build());
            stage.checkLater(120, () -> {
                List<ShowBarkPayload> shown = stage.transport.shows(stage.reader).stream()
                        .filter(show -> show.text().getString().equals(parts)).toList();
                helper.assertTrue(shown.size() == 2, "A's two parts were sent, got " + stage.transport.got(stage.reader));
                helper.assertTrue(flags(shown.get(0)).equals(Optional.of(0)) && flags(shown.get(1)).equals(Optional.of(SceneCue.CUT_AT_MARKER)),
                        "only part 1 is told it is cut at its marker, got " + shown.get(0).cue() + " and " + shown.get(1).cue());
                long lands = typingStart(shown.get(1), stage.sent(parts).get(1)) + ticksToMarker("Two wa<cut>nted");
                helper.assertTrue(stage.sent("No").equals(List.of(lands)), "B lands at part 1's marker, on tick " + lands + ", got "
                        + stage.sent("No"));
                List<EndBarkPayload> ends = stage.transport.ends(stage.reader);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == shown.get(1).lineId()
                        && ends.getFirst().how() == EndBarkPayload.HOW_CUT, "part 1 is cut, and part 0 plays whole, got " + ends);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aFlinchLineIsMarked(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Boo!"))
                    .then(BarkTurn.of(stage.b, line("Eek!")).reaction(BarkReaction.flinch())).build());
            stage.checkLater(120, () -> {
                helper.assertTrue(flags(stage.show("Eek!")).equals(Optional.of(SceneCue.FLINCH)), "B's bubble flinches, got "
                        + stage.show("Eek!").cue());
                long b = stage.typingEnd("Boo!") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Eek!").equals(List.of(b)), "B takes its turn as a plain line does, on tick " + b + ", got "
                        + stage.sent("Eek!"));
                helper.assertTrue(stage.transport.ends(stage.reader).isEmpty(), "and nobody is cut, got " + stage.transport.ends(stage.reader));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void anAsideStartsWhileTheLineBeforeTypesAndHoldsNothingUp(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String talk = "This takes me a little while to say, you see";
            String heh = "Heh heh heh heh";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line(talk))
                    .then(BarkTurn.of(stage.b, Bark.of(Component.literal(heh)).typingSpeed(3).build()).reaction(BarkReaction.aside()))
                    .then(stage.a, line("Anyway")).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.show(talk).typingTicks() > BarkTiming.ASIDE_DELAY_TICKS, "A types for longer than the aside's delay");
                long aside = stage.typingStart(talk) + BarkTiming.ASIDE_DELAY_TICKS;
                helper.assertTrue(stage.sent(heh).equals(List.of(aside)), "B's aside is sent 20 ticks into A's typing, on tick " + aside
                        + ", got " + stage.sent(heh));
                helper.assertTrue(flags(stage.show(heh)).equals(Optional.of(SceneCue.ASIDE)), "as an aside, got " + stage.show(heh).cue());
                helper.assertTrue(stage.show(heh).holdTicks() == BarkTiming.ASIDE_HOLD_TICKS, "holding 20 ticks, got "
                        + stage.show(heh).holdTicks());
                long next = stage.typingEnd(talk) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Anyway").equals(List.of(next)), "the next turn comes a beat after A finishes typing, on tick "
                        + next + ", got " + stage.sent("Anyway"));
                helper.assertTrue(stage.turnEnd(heh) > Math.max(stage.turnEnd(talk), stage.turnEnd("Anyway")), "the aside's turn ends last");
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
                helper.assertTrue(doneAt[0] == stage.turnEnd(heh), "the scene finishes as the aside's turn ends, on tick " + stage.turnEnd(heh)
                        + ", got " + doneAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void anAsideNeverStartsAfterTheLineFinishesTyping(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Hi")).then(BarkTurn.of(stage.b, line("Hm")).reaction(BarkReaction.aside(500)))
                    .build());
            stage.checkLater(120, () -> {
                long end = stage.typingEnd("Hi");
                helper.assertTrue(stage.sent("Hm").equals(List.of(end)), "the aside starts as A finishes typing, on tick " + end + ", got "
                        + stage.sent("Hm"));
            });
        });
    }

    /** Nothing waits for an aside: a line at the same time as the line before it starts with that line, not after the aside. */
    @GameTest(maxTicks = 200)
    public void anAsideHoldsUpNoTurnAfterIt(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            String talk = "This takes me a little while to say, you see";
            stage.engine.play(BarkScene.builder().then(stage.a, line(talk)).then(BarkTurn.of(stage.b, line("Heh")).reaction(BarkReaction.aside()))
                    .then(BarkTurn.of(c, line("Ha ha")).reaction(BarkReaction.atSameTime())).build());
            stage.checkLater(120, () -> {
                long aside = stage.typingStart(talk) + BarkTiming.ASIDE_DELAY_TICKS;
                helper.assertTrue(stage.sent("Heh").equals(List.of(aside)), "B's aside is sent 20 ticks into A's typing, on tick " + aside
                        + ", got " + stage.sent("Heh"));
                helper.assertTrue(stage.sent("Ha ha").equals(stage.sent(talk)), "C starts with A, on tick " + stage.sent(talk) + ", got "
                        + stage.sent("Ha ha"));
            });
        });
    }

    /**
     * A cut in after a turn that was skipped never cuts its own speaker: the turn before the skipped one is its own speaker's,
     * so it has no line to cut, and waits its turn as a plain turn does.
     */
    @GameTest(maxTicks = 300)
    public void aCutInAfterASkippedTurnNeverCutsItsOwnSpeaker(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.watchBeforeSay(stage.b, (speaker, bark) -> bark.text().getString().equals("Skip me") ? null : bark);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK))
                    .then(BarkTurn.of(stage.b, line("Skip me")).reaction(BarkReaction.atSameTime()))
                    .then(BarkTurn.of(stage.a, line("Not now!")).reaction(BarkReaction.cutIn())).build());
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent("Skip me").isEmpty(), "B's turn was skipped");
                helper.assertTrue(stage.transport.ends(stage.reader).isEmpty(), "A's own line isn't cut, got " + stage.transport.ends(stage.reader));
                long next = stage.typingEnd(TALK) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Not now!").equals(List.of(next)), "A's cut in waits its turn, a beat after its own line "
                        + "finishes typing, on tick " + next + ", got " + stage.sent("Not now!"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** A reader on Barks 0.9 sees a scene as ordinary bubbles: no part, no cue, and a cut line's end says nothing of the cut. */
    @GameTest(maxTicks = 200)
    public void anOlderReaderSeesOrdinaryBubbles(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer older = stage.transport.player(helper, 2, 2, 4, BarksProtocol.FOURTH, true);
            String parts = "Hold on<next>Wait, I wa<cut>nted to tell you";
            stage.engine.play(BarkScene.builder().then(stage.a, line(parts))
                    .then(BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())).build());
            stage.checkLater(120, () -> {
                List<ShowBarkPayload> shows = stage.transport.shows(older);
                helper.assertTrue(shows.size() == 3, "the protocol 4 reader was sent A's two parts and B, got " + stage.transport.got(older));
                for (ShowBarkPayload show : shows) {
                    helper.assertTrue(show.part().isEmpty() && show.cue().isEmpty() && Arrays.equals(encoded(helper, show), as090(helper, show)),
                            "\"" + show.text().getString() + "\" has no part or cue, and 0.9.0's bytes, got " + show.part() + " and " + show.cue());
                }
                List<EndBarkPayload> ends = stage.transport.ends(older);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == shows.get(1).lineId()
                        && ends.getFirst().outcome() == BarkOutcome.INTERRUPTED && ends.getFirst().how() == 0
                        && Arrays.equals(encoded(ends.getFirst()), as090(ends.getFirst())),
                        "A's cut part ends INTERRUPTED for them, with 0.9.0's bytes, got " + ends);
                List<EndBarkPayload> current = stage.transport.ends(stage.reader);
                helper.assertTrue(current.size() == 1 && current.getFirst().how() == EndBarkPayload.HOW_CUT,
                        "while the protocol 5 reader is told it was cut, got " + current);
            });
        });
    }

    // Busy speakers.

    @GameTest(maxTicks = 200)
    public void aMidLineSpeakerFinishesFirst(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.say(stage.a, line("Hold on a moment"));
            stage.engine.play(BarkScene.builder().then(stage.a, line("Right, then")).then(stage.b, line("Go on")).build());
            stage.checkLater(150, () -> {
                long free = stage.turnEnd("Hold on a moment");
                helper.assertTrue(stage.sent("Right, then").equals(List.of(free)), "A's first scene line is sent as its own line's turn "
                        + "ends, on tick " + free + ", got " + stage.sent("Right, then"));
            });
        });
    }

    /**
     * A speaker part-way through a line in parts as a scene starts, here in the gap between its first two parts, finishes the
     * whole line first: every part comes before its first scene line, which comes as the last part's turn ends, and the line's
     * handle finishes before the scene does.
     */
    @GameTest(maxTicks = 300)
    public void aSpeakerPartWayThroughALineInPartsFinishesItFirst(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkHandle own = stage.engine.say(stage.a, Bark.of(Component.literal(PARTS)).duration(10).build());
            long[] ownDoneAt = {-1};
            own.onFinish(outcome -> ownDoneAt[0] = stage.now());
            long[] playedAt = {-1};
            long[] doneAt = {-1};
            List<BarkSceneHandle> played = new CopyOnWriteArrayList<>();
            stage.once(() -> stage.sent(PARTS).size() == 1 && stage.now() > stage.turnEnd(PARTS), () -> {
                playedAt[0] = stage.now();
                BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Right, then")).then(stage.b, line("Go on"))
                        .build());
                scene.onFinish(outcome -> doneAt[0] = stage.now());
                played.add(scene);
            });
            stage.checkLater(250, () -> {
                List<Long> parts = stage.sent(PARTS);
                helper.assertTrue(playedAt[0] > 0 && parts.size() == 3 && playedAt[0] < parts.get(1),
                        "the scene started in the gap after A's first part, on tick " + playedAt[0] + ", got parts on " + parts);
                List<String> fromA = stage.transport.shows(stage.reader).stream().filter(show -> show.entityId() == stage.a.getId())
                        .map(show -> show.text().getString()).toList();
                helper.assertTrue(fromA.equals(List.of(PARTS, PARTS, PARTS, "Right, then")),
                        "all three parts come before A's first scene line, got " + fromA);
                ShowBarkPayload last = stage.transport.shows(stage.reader).stream().filter(show -> show.text().getString().equals(PARTS))
                        .toList().get(2);
                long free = parts.get(2) + turn(last);
                helper.assertTrue(stage.sent("Right, then").equals(List.of(free)), "A's first scene line comes as the last part's turn "
                        + "ends, on tick " + free + ", got " + stage.sent("Right, then"));
                assertOutcome(helper, own, BarkOutcome.FINISHED, "A's own line");
                assertOutcome(helper, played.getFirst(), BarkOutcome.FINISHED, "the scene");
                helper.assertTrue(ownDoneAt[0] == free && ownDoneAt[0] < doneAt[0], "A's own line's handle finishes, on tick " + free
                        + ", before the scene does, got " + ownDoneAt[0] + " and " + doneAt[0]);
            });
        });
    }

    /** Review Focus 1: a speaker in the middle of a sayAll finishes its line, says its scene lines, then the rest, in order. */
    @GameTest(maxTicks = 300)
    public void queuedLinesWaitForTheSceneAndKeepTheirOrder(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.sayAll(stage.a, List.of(line("Line one"), line("Line two"), line("Line three")));
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Scene one")).then(stage.b, line("Scene two"))
                    .then(stage.a, line("Scene three")).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            stage.checkLater(260, () -> {
                List<String> fromA = stage.transport.shows(stage.reader).stream().filter(show -> show.entityId() == stage.a.getId())
                        .map(show -> show.text().getString()).toList();
                helper.assertTrue(fromA.equals(List.of("Line one", "Scene one", "Scene three", "Line two", "Line three")),
                        "A's lines come in order, the scene's between line one and line two, got " + fromA);
                helper.assertTrue(stage.sent("Line two").equals(List.of(doneAt[0])), "line two starts as the scene ends, on tick " + doneAt[0]
                        + ", got " + stage.sent("Line two"));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void ordinaryLinesSaidDuringASceneWait(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Your turn")).then(stage.b, line("Mine"))
                    .then(stage.a, line("Yours again")).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            boolean[] said = {false};
            stage.everyTick(() -> {
                if (!said[0] && !stage.sent("Mine").isEmpty()) {
                    said[0] = true;
                    stage.engine.say(stage.b, line("Meanwhile"));
                    helper.assertTrue(stage.sent("Meanwhile").isEmpty(), "B's line isn't sent mid-scene");
                }
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(said[0], "B was said a line mid-scene");
                helper.assertTrue(stage.sent("Meanwhile").equals(List.of(doneAt[0])), "it is sent as the scene ends, on tick " + doneAt[0]
                        + ", got " + stage.sent("Meanwhile"));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aSecondSceneWithTheSameSpeakerWaits(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            BarkSceneHandle first = stage.engine.play(BarkScene.builder().then(stage.a, line("Act one")).then(stage.b, line("Still act one"))
                    .build());
            BarkSceneHandle second = stage.engine.play(BarkScene.builder().then(stage.b, line("Act two")).then(c, line("Still act two"))
                    .build());
            long[] firstDoneAt = {-1};
            first.onFinish(outcome -> firstDoneAt[0] = stage.now());
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(c)).isEmpty() && !second.isDone(),
                    "the second scene waits, its speakers unclaimed");
            stage.checkLater(250, () -> {
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second scene");
                helper.assertTrue(stage.sent("Act two").equals(List.of(firstDoneAt[0])), "the second starts as the first ends, on tick "
                        + firstDoneAt[0] + ", got " + stage.sent("Act two"));
            });
        });
    }

    /**
     * A line with interrupt() said to a speaker in a scene ends the scene and plays at once. That speaker's own scene line
     * still in its turn, here holding, plays out, as the other speaker's does: the scene sends nothing more.
     */
    @GameTest(maxTicks = 200)
    public void anInterruptLineEndsTheScene(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("So I said")).then(stage.b, line("You said?"))
                    .then(stage.a, line("Never mind")).build());
            long[] saidAt = {-1};
            stage.everyTick(() -> {
                if (saidAt[0] < 0 && !stage.sent("You said?").isEmpty()) {
                    saidAt[0] = stage.now();
                    helper.assertTrue(stage.now() < stage.turnEnd("So I said"), "A's scene line still holds as B speaks");
                    stage.engine.say(stage.a, Bark.of(Component.literal("Stop!")).interrupt().build());
                    assertOutcome(helper, scene, BarkOutcome.INTERRUPTED, "the scene, as the interrupt line is said");
                    helper.assertTrue(stage.sent("Stop!").equals(List.of(stage.now())), "the line is sent that tick, " + stage.now() + ", got "
                            + stage.sent("Stop!"));
                }
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(saidAt[0] >= 0, "A was said an interrupt line mid-scene");
                stage.transport.expect(helper, stage.reader, List.of("show So I said", "show You said?", "show Stop!"),
                        "the scene sends nothing more as the interrupt line comes: A's scene line and B's play out");
                assertOutcome(helper, started.getFirst().handle(), BarkOutcome.INTERRUPTED, "A's scene line, which ends with the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void stoppingTheSceneOrASpeakerCancelsIt(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            // By the handle, on the stage's engine.
            BarkSceneHandle byHandle = stage.engine.play(BarkScene.builder().then(stage.a, line("Ready")).then(stage.b, line("Steady"))
                    .then(stage.a, line("Go")).build());
            // By Barks.stop and by /bark stop, on Barks' own engine, which those reach: seen through the Started events.
            Entity c = stage.villager(1, 5);
            Entity d = stage.villager(3, 5);
            Entity e = stage.villager(5, 5);
            Entity f = stage.villager(7, 5);
            List<String> started = new CopyOnWriteArrayList<>();
            for (Entity speaker : List.of(c, d, e, f)) {
                stage.watchStarted(speaker, line -> started.add(line.bark().text().getString()));
            }
            BarkSceneHandle byStop = Barks.play(BarkScene.builder().then(c, line("Ready two")).then(d, line("Steady two"))
                    .then(c, line("Go two")).build());
            BarkSceneHandle byCommand = Barks.play(BarkScene.builder().then(e, line("Ready three")).then(f, line("Steady three"))
                    .then(e, line("Go three")).build());
            boolean[] stopped = {false, false, false};
            stage.everyTick(() -> {
                if (!stopped[0] && !stage.sent("Steady").isEmpty()) {
                    stopped[0] = true;
                    byHandle.cancel();
                    assertOutcome(helper, byHandle, BarkOutcome.CANCELLED, "the scene whose handle was cancelled");
                }
                if (!stopped[1] && started.contains("Steady two")) {
                    stopped[1] = true;
                    Barks.stop(d);
                    assertOutcome(helper, byStop, BarkOutcome.CANCELLED, "the scene whose B was stopped");
                }
                if (!stopped[2] && started.contains("Steady three")) {
                    stopped[2] = true;
                    runCommand(helper, "bark stop " + f.getStringUUID());
                    assertOutcome(helper, byCommand, BarkOutcome.CANCELLED, "the scene whose B /bark stop was aimed at");
                }
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(stopped[0] && stopped[1] && stopped[2], "all three scenes were stopped");
                stage.transport.expect(helper, stage.reader, List.of("show Ready", "show Steady"), "the cancelled scene sends nothing more");
                helper.assertTrue(started.stream().sorted().toList().equals(List.of("Ready three", "Ready two", "Steady three", "Steady two")),
                        "the stopped scenes start nothing more, got " + started);
                for (Entity speaker : List.of(c, d, e, f)) {
                    helper.assertTrue(!Barks.isSpeaking(speaker), "no speaker of theirs speaks");
                }
            });
        });
    }

    /**
     * Barks.stop on a speaker in a scene ends the scene, and its bubbles play out: that speaker's own scene line, here typing,
     * and the other speaker's, said at the same time.
     */
    @GameTest(maxTicks = 300)
    public void stoppingASpeakerLetsEveryBubblePlayOut(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String together = "And I say it at the same time as you";
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK))
                    .then(BarkTurn.of(stage.b, slow(together)).reaction(BarkReaction.atSameTime())).then(stage.a, line("Done")).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK) && stage.typing(together), () -> {
                at[0] = stage.now();
                stage.engine.stop(stage.a);
                assertOutcome(helper, scene, BarkOutcome.CANCELLED, "the scene whose A was stopped");
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(at[0] >= 0, "A was stopped as both typed");
                helper.assertTrue(endsOf(stage, TALK).isEmpty(), "A's scene line plays out, got " + endsOf(stage, TALK));
                assertOutcome(helper, started.getFirst().handle(), BarkOutcome.CANCELLED, "A's scene line, which ends with the scene");
                helper.assertTrue(endsOf(stage, together).isEmpty(), "B's line plays out, got " + endsOf(stage, together));
                helper.assertTrue(stage.sent("Done").isEmpty(), "and the scene's last turn never comes");
                helper.assertTrue(!stage.engine.isSpeaking(stage.a) && !stage.engine.isSpeaking(stage.b), "neither speaks any more");
            });
        });
    }

    /** Review Focus 3: a scene speaker that is gone ends the scene at once, and the others' held lines start. */
    @GameTest(maxTicks = 200)
    public void aGoneSpeakerEndsTheSceneAndReleasesTheOthers(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Are you")).then(stage.b, line("Still here?"))
                    .then(stage.a, line("Hello?")).build());
            stage.engine.say(stage.a, line("Held for later"));
            long[] goneAt = {-1};
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            stage.everyTick(() -> {
                if (goneAt[0] < 0 && !stage.sent("Still here?").isEmpty()) {
                    goneAt[0] = stage.now();
                    stage.b.discard();
                }
            });
            stage.checkLater(150, () -> {
                assertOutcome(helper, scene, BarkOutcome.SPEAKER_GONE, "the scene whose B was discarded");
                helper.assertTrue(goneAt[0] >= 0 && doneAt[0] == goneAt[0], "it ends that tick, " + goneAt[0] + ", got " + doneAt[0]);
                List<Long> held = stage.sent("Held for later");
                helper.assertTrue(held.size() == 1 && held.getFirst() >= goneAt[0] && held.getFirst() - goneAt[0] <= 1,
                        "A's held line is sent on that tick or the next, " + goneAt[0] + ", got " + held);
                helper.assertTrue(stage.sent("Hello?").isEmpty(), "and the scene's last line never");
            });
        });
    }

    /** A field of a scene's run, read through its handle, as a test that it is let go of must: they are private. */
    private static Object runField(BarkSceneHandle scene, String name) throws ReflectiveOperationException {
        Field run = scene.getClass().getDeclaredField("run");
        run.setAccessible(true);
        Object of = run.get(scene);
        Field field = of.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(of);
    }

    /**
     * A scene that has ended, as it finishes or as the server stops, lets go of its lines, and through them its speakers'
     * records: a handle a mod keeps holds none of them.
     */
    @GameTest(maxTicks = 300)
    public void aSceneThatHasEndedLetsGoOfItsLines(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            // The shorter scene finishes; the longer is still playing then, and ends as the server stops.
            BarkSceneHandle finished = stage.engine.play(other(c, d).build());
            BarkSceneHandle stopped = stage.engine.play(talk(stage).build());
            stage.once(() -> stage.typing(OTHER), () -> finished.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(d), line("Hm"))));
            stage.once(() -> stage.typing(TALK), () -> stopped.interrupt(BarkInterruption.keepGoing()));
            boolean[] cleared = {false};
            stage.once(() -> finished.isDone() && !stopped.isDone(), () -> {
                cleared[0] = true;
                stage.engine.clear(); // the second scene ends as the server stops
            });
            stage.checkLater(250, () -> {
                assertOutcome(helper, finished, BarkOutcome.FINISHED, "the first scene");
                helper.assertTrue(cleared[0], "the second scene was still playing as the first finished");
                assertOutcome(helper, stopped, BarkOutcome.CANCELLED, "the second scene, ended as the server stopped");
                for (BarkSceneHandle scene : List.of(finished, stopped)) {
                    String which = scene == finished ? "the finished scene" : "the scene ended as the server stopped";
                    try {
                        helper.assertTrue(((List<?>) runField(scene, "waitFor")).isEmpty(), which + " waits for no turn");
                        for (String field : List.of("reactedTo", "mostRecent", "response")) {
                            helper.assertTrue(runField(scene, field) == null, which + " keeps no " + field + ", got " + runField(scene, field));
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError("the scene's run can't be read", e);
                    }
                }
            });
        });
    }

    // Waiting steps.

    @GameTest(maxTicks = 200)
    public void waitingStepsWaitForTheMod(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("What do you say?")).waitHere("reply")
                    .then(stage.b, line("Fair enough")).build());
            List<String> reached = new CopyOnWriteArrayList<>();
            long[] reachedAt = {-1};
            scene.onWaiting(step -> {
                reached.add(step);
                reachedAt[0] = stage.now();
            });
            long[] continuedAt = {-1};
            stage.everyTick(() -> {
                if (reachedAt[0] < 0 || continuedAt[0] >= 0 || stage.now() < reachedAt[0] + 5) {
                    return;
                }
                helper.assertTrue(scene.waitingAt().equals(Optional.of("reply")), "the scene waits at reply, got " + scene.waitingAt());
                helper.assertTrue(stage.sent("Fair enough").isEmpty(), "and B waits with it");
                assertRefused(helper, () -> scene.continueFrom("reply", List.of(BarkTurn.of(c, line("Hm")).reaction(BarkReaction.aside()))),
                        "an aside right after the waiting step");
                helper.assertTrue(scene.waitingAt().equals(Optional.of("reply")), "a refused continue changes nothing");
                continuedAt[0] = stage.now();
                helper.assertTrue(scene.continueFrom("reply", List.of(BarkTurn.of(c, line("Yes")))), "the continue is taken");
                helper.assertTrue(stage.sent("Yes").equals(List.of(continuedAt[0])), "C is sent at once, on tick " + continuedAt[0] + ", got "
                        + stage.sent("Yes"));
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(reached.equals(List.of("reply")), "onWaiting got reply once, got " + reached);
                long expected = stage.typingEnd("What do you say?") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(reachedAt[0] == expected, "a beat after A finishes typing, on tick " + expected + ", got " + reachedAt[0]);
                long b = stage.typingEnd("Yes") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Fair enough").equals(List.of(b)), "B comes a beat after C finishes typing, on tick " + b
                        + ", got " + stage.sent("Fair enough"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** Review Focus 2: a continue too early, with the wrong name or a second time returns false and changes nothing. */
    @GameTest(maxTicks = 200)
    public void aContinueAtTheWrongMomentDoesNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Ask me")).waitHere("reply")
                    .then(stage.b, line("Later")).build());
            helper.assertTrue(!scene.continueFrom("reply"), "a continue before the step is reached returns false");
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            long[] continuedAt = {-1};
            stage.everyTick(() -> {
                if (reachedAt[0] < 0 || continuedAt[0] >= 0 || stage.now() < reachedAt[0] + 3) {
                    return;
                }
                helper.assertTrue(scene.waitingAt().equals(Optional.of("reply")), "the early continue changed nothing: it waits at reply");
                helper.assertTrue(!scene.continueFrom("other"), "a continue with another name returns false");
                helper.assertTrue(scene.waitingAt().equals(Optional.of("reply")), "and changes nothing");
                continuedAt[0] = stage.now();
                helper.assertTrue(scene.continueFrom("reply"), "the right continue is taken");
                helper.assertTrue(!scene.continueFrom("reply"), "a second one returns false");
                helper.assertTrue(scene.waitingAt().isEmpty(), "the scene waits no more");
            });
            stage.checkLater(150, () -> {
                long expected = stage.typingEnd("Ask me") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(reachedAt[0] == expected, "the step was reached a beat after A finished typing, on tick " + expected
                        + ", got " + reachedAt[0]);
                helper.assertTrue(stage.sent("Later").equals(List.of(continuedAt[0])), "B is sent once, as the scene is continued, on tick "
                        + continuedAt[0] + ", got " + stage.sent("Later"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aWaitingStepTimesOut(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Anyone?")).waitHere("reply", 40)
                    .then(stage.b, line("Guess not")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            stage.checkLater(150, () -> {
                helper.assertTrue(reachedAt[0] >= 0, "the step was reached");
                helper.assertTrue(stage.sent("Guess not").equals(List.of(reachedAt[0] + 40)), "B is sent 40 ticks after it, on tick "
                        + (reachedAt[0] + 40) + ", got " + stage.sent("Guess not"));
                helper.assertTrue(scene.waitingAt().isEmpty(), "and the scene waits no more");
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    // Events.

    /** On Barks' own engine, which Barks.sceneOf asks. */
    @GameTest(maxTicks = 200)
    public void beforeSayLearnsTheSceneAndMaySkipATurn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<String> asked = new CopyOnWriteArrayList<>();
            List<Optional<BarkSceneHandle>> scenes = new CopyOnWriteArrayList<>();
            long[] skippedAt = {-1};
            BarkEvents.BeforeSay listener = (speaker, bark) -> {
                asked.add(bark.text().getString());
                scenes.add(Barks.sceneOf(speaker));
                if (bark.text().getString().equals("Skip me")) {
                    skippedAt[0] = stage.now();
                    return null;
                }
                return bark;
            };
            Map<String, Long> started = new ConcurrentHashMap<>();
            for (Entity speaker : List.of(stage.a, stage.b)) {
                stage.watchBeforeSay(speaker, listener);
                stage.watchStarted(speaker, line -> started.put(line.bark().text().getString(), stage.now()));
            }
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(stage.a, line("Before")).then(stage.b, line("Skip me"))
                    .then(stage.a, line("After")).build());
            stage.checkLater(150, () -> {
                helper.assertTrue(asked.equals(List.of("Before", "Skip me", "After")), "the listener saw each scene line, got " + asked);
                helper.assertTrue(scenes.stream().allMatch(found -> found.isPresent() && found.get() == scene),
                        "and Barks.sceneOf gave the scene's handle for each, got " + scenes);
                helper.assertTrue(!started.containsKey("Skip me"), "B's cancelled line never started");
                helper.assertTrue(started.get("After") != null && started.get("After") == skippedAt[0],
                        "the next turn starts on the tick B's was skipped, " + skippedAt[0] + ", got " + started.get("After"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aListenerCannotChangeASceneLinesRange(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer far = stage.transport.player(helper, 1, 2, 11, BarksProtocol.FIFTH, true);
            stage.watchBeforeSay(stage.a, (speaker, bark) -> bark.toBuilder().range(4).build());
            stage.engine.play(BarkScene.builder().then(stage.a, line("Far and wide")).then(stage.b, line("Indeed")).range(24).build());
            stage.checkLater(100, () -> {
                ShowBarkPayload show = stage.show("Far and wide");
                helper.assertTrue(show.range() == 24f, "the scene's range is kept, got " + show.range());
                helper.assertTrue(stage.transport.got(far).contains("show Far and wide"), "so a reader 10 blocks away gets the line, got "
                        + stage.transport.got(far));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void startedLinesKnowTheirScene(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            stage.watchStarted(stage.b, started::add);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("In the scene")).then(stage.b, line("Me too"))
                    .build());
            stage.engine.say(stage.a, line("Not in it"));
            stage.checkLater(150, () -> {
                List<String> texts = started.stream().map(line -> line.bark().text().getString()).toList();
                helper.assertTrue(texts.equals(List.of("In the scene", "Me too", "Not in it")), "three lines started, got " + texts);
                helper.assertTrue(started.get(0).scene().equals(Optional.of(scene)) && started.get(1).scene().equals(Optional.of(scene)),
                        "a scene line knows its scene");
                helper.assertTrue(started.get(2).scene().isEmpty(), "an ordinary line has none, got " + started.get(2).scene());
                helper.assertTrue(started.get(0).handle().outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                        "a scene line's handle finishes with its turn, got " + started.get(0).handle().outcome());
            });
        });
    }

    /** Cancelling a scene line's own handle ends that line, its viewers sent the end, and the scene carries on from there. */
    @GameTest(maxTicks = 200)
    public void cancellingASceneLineEndsItAndTheSceneCarriesOn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            String slow = "This line takes its time to type out in full, word by word";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, Bark.of(Component.literal(slow)).typingSpeed(10).build())
                    .then(stage.b, line("Get on with it")).build());
            long[] cancelledAt = {-1};
            stage.everyTick(() -> {
                if (cancelledAt[0] < 0 && !started.isEmpty() && stage.now() >= stage.sent(slow).getFirst() + 5) {
                    cancelledAt[0] = stage.now();
                    started.getFirst().handle().cancel();
                    helper.assertTrue(started.getFirst().handle().outcome().equals(Optional.of(BarkOutcome.CANCELLED)),
                            "the line is cancelled at once, got " + started.getFirst().handle().outcome());
                }
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(cancelledAt[0] >= 0 && cancelledAt[0] < stage.typingEnd(slow), "the line was cancelled while it typed");
                List<EndBarkPayload> ends = stage.transport.ends(stage.reader);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == stage.show(slow).lineId()
                        && ends.getFirst().outcome() == BarkOutcome.CANCELLED, "its reader was sent its end, CANCELLED, got " + ends);
                long b = cancelledAt[0] + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Get on with it").equals(List.of(b)), "B comes a beat after the cancel, on tick " + b + ", got "
                        + stage.sent("Get on with it"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** play, sceneOf and a continue may come from another thread: the scene plays, and its callbacks run, on the server thread. */
    @GameTest(maxTicks = 200)
    public void aSceneMayBeDrivenFromAnotherThread(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<BarkSceneHandle> played = new CopyOnWriteArrayList<>();
            onAnotherThread(helper, () -> played.add(stage.engine.play(BarkScene.builder().then(stage.a, line("From afar")).waitHere("reply")
                    .then(stage.b, line("Received")).build())));
            BarkSceneHandle scene = played.getFirst();
            helper.assertTrue(stage.sent("From afar").isEmpty() && !scene.isDone(), "the scene waits for the server thread");
            List<Thread> waitedOn = new CopyOnWriteArrayList<>();
            scene.onWaiting(step -> waitedOn.add(Thread.currentThread()));
            List<Boolean> answers = new CopyOnWriteArrayList<>();
            stage.everyTick(() -> {
                if (!waitedOn.isEmpty() && answers.isEmpty()) {
                    onAnotherThread(helper, () -> {
                        answers.add(stage.engine.sceneOf(BarkSpeaker.of(stage.a)).equals(Optional.of(scene)));
                        answers.add(scene.continueFrom("reply"));
                        answers.add(scene.continueFrom("reply"));
                    });
                }
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(stage.sent("From afar").size() == 1, "the scene played, got " + stage.transport.got(stage.reader));
                helper.assertTrue(waitedOn.equals(List.of(stage.server.getRunningThread())), "its waiting callback ran on the server thread, got "
                        + waitedOn);
                helper.assertTrue(answers.equals(List.of(true, true, false)), "sceneOf found it, and the first continue was taken, got "
                        + answers);
                helper.assertTrue(stage.sent("Received").size() == 1, "and the scene carried on, got " + stage.transport.got(stage.reader));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** A cancel that follows play at once, from another thread, stops the scene before its first line: nothing is sent. */
    @GameTest(maxTicks = 200)
    public void aCancelRightAfterPlayFromAnotherThreadStopsTheSceneBeforeItsFirstLine(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<BarkSceneHandle> played = new CopyOnWriteArrayList<>();
            onAnotherThread(helper, () -> {
                BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Too late")).then(stage.b, line("Never"))
                        .build());
                scene.cancel();
                played.add(scene);
            });
            BarkSceneHandle scene = played.getFirst();
            stage.checkLater(60, () -> {
                assertOutcome(helper, scene, BarkOutcome.CANCELLED, "the scene cancelled right after it was played");
                stage.transport.expect(helper, stage.reader, List.of(), "its first line was never sent");
                helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(stage.a)).isEmpty() && !stage.engine.isSpeaking(stage.a),
                        "A is in no scene");
            });
        });
    }

    /**
     * A waiting callback added from another thread as the scene waits at a step runs on the server thread later: it hears the
     * step only if the scene still waits there by then.
     */
    @GameTest(maxTicks = 200)
    public void aLateWaitingCallbackHearsNoStepTheSceneHasLeft(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("What do you say?")).waitHere("reply")
                    .then(stage.b, line("Fair enough")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            List<String> late = new CopyOnWriteArrayList<>();
            boolean[] continued = {false};
            stage.once(() -> reachedAt[0] >= 0, () -> {
                // Added from another thread while the scene waits at reply, so it is posted to the server thread...
                onAnotherThread(helper, () -> scene.onWaiting(late::add));
                // ...and runs after the scene has left the step.
                continued[0] = scene.continueFrom("reply");
            });
            stage.checkLater(120, () -> {
                helper.assertTrue(continued[0], "the scene was continued from reply");
                helper.assertTrue(late.isEmpty(), "the late callback never hears the step the scene left, got " + late);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** Runs the action on a thread of its own, and waits for it. */
    private static void onAnotherThread(GameTestHelper helper, Runnable action) {
        Thread caller = new Thread(action, "barks-test-caller");
        caller.start();
        try {
            caller.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            helper.assertTrue(false, "interrupted while waiting for the other thread");
        }
    }

    // Lines in parts, audiences and screen spots in a scene.

    @GameTest(maxTicks = 200)
    public void partsInASceneAreOneTurn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("One<next>Two")).then(stage.b, line("Then me")).build());
            stage.checkLater(150, () -> {
                List<ShowBarkPayload> parts = stage.transport.shows(stage.reader).stream()
                        .filter(show -> show.text().getString().equals("One<next>Two")).toList();
                List<Long> sent = stage.sent("One<next>Two");
                helper.assertTrue(parts.size() == 2 && parts.get(0).part().equals(Optional.of(new LinePart(0, 2)))
                        && parts.get(1).part().equals(Optional.of(new LinePart(1, 2))), "A's two parts were sent, got " + stage.transport.got(stage.reader));
                long second = typingEnd(parts.get(0), sent.get(0)) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(sent.get(1) == second, "part 1 is sent a beat after part 0 finishes typing, on tick " + second + ", got "
                        + sent.get(1));
                long b = typingEnd(parts.get(1), sent.get(1)) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Then me").equals(List.of(b)), "and B a beat after part 1, on tick " + b + ", got "
                        + stage.sent("Then me"));
            });
        });
    }

    /** A reader's level, as the values a line with {@code <level>} is sent. */
    private static ReaderValues levelIs(long level) {
        return new ReaderValues(Map.of(new ValueRef.Level(), new Resolved.Of(BarkValue.number(level))));
    }

    /** The ticks the server takes to type a neutral line's text, at the default speed. */
    private static int typingTicks(String text) {
        return BarkTiming.typingTicks(BarkMarkup.parse(List.of(new StyledRun<>(text, null)), ServerMarkup.context()),
                BarkTiming.DEFAULT_TYPING_CPS, BarkEmotions.NEUTRAL.emphasis().typingFactor());
    }

    /**
     * A scene's line in parts with a value reaches each reader in their own form: protocol 5 the whole line, with its part and
     * values; protocol 4 each part's own text, with values; protocol 2 the parts with the values written in; and a player
     * without Barks the whole line once, in chat, with their own. As the line starts, it is timed again for the reader whose
     * text types longest, every bubble is sent that timing, and the scene times its next part, and the next turn, from it.
     */
    @GameTest(maxTicks = 300)
    public void aSceneLineInPartsWithAValueReachesEachReaderAndIsTimedForTheLongest(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String said = "Score <level><next>Next part";
            ServerPlayer fourth = stage.transport.player(helper, 1, 2, 4, BarksProtocol.FOURTH, true);
            ServerPlayer second = stage.transport.player(helper, 2, 2, 4, BarksProtocol.SECOND, true);
            ServerPlayer vanilla = stage.transport.player(helper, 3, 2, 4, false, false);
            stage.reader.experienceLevel = 5;
            fourth.experienceLevel = 42;
            second.experienceLevel = 123456;
            vanilla.experienceLevel = 9;
            stage.engine.play(BarkScene.builder().then(stage.a, line(said)).then(stage.b, line("Done")).build());
            stage.checkLater(200, () -> {
                List<ShowBarkPayload> current = stage.transport.shows(stage.reader).stream().filter(show -> show.entityId() == stage.a.getId())
                        .toList();
                helper.assertTrue(current.size() == 2, "the protocol 5 reader was sent A's two parts, got " + stage.transport.got(stage.reader));
                for (int k = 0; k < 2; k++) {
                    ShowBarkPayload show = current.get(k);
                    helper.assertTrue(show.text().getString().equals(said) && show.part().equals(Optional.of(new LinePart(k, 2)))
                            && show.values().equals(levelIs(5)), "protocol 5's part " + k + " is the whole line, part " + k
                            + " of 2, with its level, got " + show.text().getString() + ", " + show.part() + " and " + show.values());
                }
                List<ShowBarkPayload> fourths = stage.transport.shows(fourth).stream().filter(show -> show.entityId() == stage.a.getId()).toList();
                helper.assertTrue(fourths.stream().map(show -> show.text().getString()).toList().equals(List.of("Score <level>", "Next part"))
                                && fourths.stream().allMatch(show -> show.part().isEmpty()) && fourths.getFirst().values().equals(levelIs(42)),
                        "protocol 4 gets each part's own text, with no part and its level, got " + stage.transport.got(fourth));
                List<ShowBarkPayload> seconds = stage.transport.shows(second).stream().filter(show -> show.entityId() == stage.a.getId()).toList();
                helper.assertTrue(seconds.stream().map(show -> show.text().getString()).toList().equals(List.of("Score 123456", "Next part"))
                                && seconds.stream().allMatch(show -> show.part().isEmpty() && show.values().isEmpty()),
                        "protocol 2 gets the parts with its level written in, and no values, got " + stage.transport.got(second));
                helper.assertTrue(stage.transport.got(vanilla).getFirst().equals("chat Villager: Score 9 Next part"),
                        "the player without Barks gets the whole line once, in chat, with their level, got " + stage.transport.got(vanilla));

                int typing = typingTicks("Score 123456");
                helper.assertTrue(typing > typingTicks("Score <level>"), "the longest text types for longer than the line as it was queued");
                for (ShowBarkPayload first : List.of(current.getFirst(), fourths.getFirst(), seconds.getFirst())) {
                    helper.assertTrue(first.typingTicks() == typing, "every bubble of part 0 types for the longest text, " + typing
                            + " ticks, got " + first.typingTicks());
                }
                List<Long> sent = stage.sent(said);
                long next = typingEnd(current.getFirst(), sent.getFirst()) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(sent.get(1) == next, "part 1 is sent a beat after part 0's typing as timed again, on tick " + next
                        + ", got " + sent.get(1));
                long done = typingEnd(current.get(1), sent.get(1)) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Done").equals(List.of(done)), "and B a beat after part 1, on tick " + done + ", got "
                        + stage.sent("Done"));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aSceneForOnePlayerReachesOnlyThem(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer beside = stage.transport.player(helper, 2, 2, 4, BarksProtocol.FIFTH, true);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Psst")).then(stage.b, line("Quiet")).to(List.of(stage.reader)).build());
            stage.checkLater(120, () -> {
                stage.transport.expect(helper, stage.reader, List.of("show Psst", "show Quiet"), "the scene's player gets its lines");
                stage.transport.expect(helper, beside, List.of(), "the player beside them gets none");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aScreenSpotTakesATurnForItsPlayerOnly(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer beside = stage.transport.player(helper, 2, 2, 4, BarksProtocol.FIFTH, true);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Can you hear me?"))
                    .then(BarkSpeaker.onScreen(stage.reader, .5f, .5f), line("Loud and clear")).build());
            stage.checkLater(120, () -> {
                long expected = stage.typingEnd("Can you hear me?") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Loud and clear").equals(List.of(expected)), "the screen line takes its turn, on tick "
                        + expected + ", got " + stage.sent("Loud and clear"));
                helper.assertTrue(stage.show("Loud and clear").place().equals(Optional.of(new SpeakerPlace.Screen(.5f, .5f))),
                        "on its spot, got " + stage.show("Loud and clear").place());
                stage.transport.expect(helper, beside, List.of("show Can you hear me?"), "the player beside them gets A's line only");
            });
        });
    }

    // Interruptions.

    /** A's line in the interruption tests, typed slowly (see {@link #slow}), so that a test can interrupt it as it types. */
    private static final String TALK = "This line takes its time to type out in full";
    /** Another scene's slow line, for the tests that play two. */
    private static final String OTHER = "And this one takes its time as well";

    /** A line that types slowly, ten letters a second, so that a test can interrupt it as it types. */
    private static Bark slow(String text) {
        return Bark.of(Component.literal(text)).typingSpeed(10).build();
    }

    /** The interruption tests' scene: A says {@link #TALK}, then B speaks, then A again. */
    private static BarkScene.Builder talk(Stage stage) {
        return BarkScene.builder().then(stage.a, slow(TALK)).then(stage.b, line("Go on")).then(stage.a, line("Thanks"));
    }

    /** Another scene of two speakers, C saying {@link #OTHER} and D answering. */
    private static BarkScene.Builder other(Entity c, Entity d) {
        return BarkScene.builder().then(c, slow(OTHER)).then(d, line("Right"));
    }

    /** The ends the reader was sent for the first bubble of this text. */
    private static List<EndBarkPayload> endsOf(Stage stage, String text) {
        int line = stage.show(text).lineId();
        return stage.transport.ends(stage.reader).stream().filter(end -> end.lineId() == line).toList();
    }

    /** The pauses the reader was sent for the first bubble of this text. */
    private static List<PauseBarkPayload> pausesOf(Stage stage, String text) {
        int line = stage.show(text).lineId();
        return stage.transport.pauses(stage.reader).stream().filter(pause -> pause.lineId() == line).toList();
    }

    /** Hurts an entity by a point of generic damage, as anything that hurts it does: Fabric's event tells Barks' own engine. */
    private static void hurt(GameTestHelper helper, Entity entity) {
        ((LivingEntity) entity).hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1);
    }

    @GameTest(maxTicks = 400)
    public void aPauseStopsTheLineAndTheSceneWaits(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(talk(stage).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.pause(40));
            });
            stage.checkLater(300, () -> {
                helper.assertTrue(at[0] >= 0, "the scene was interrupted as A typed");
                List<PauseBarkPayload> pauses = stage.transport.pauses(stage.reader);
                helper.assertTrue(pauses.size() == 1 && pauses.getFirst().lineId() == stage.show(TALK).lineId()
                        && pauses.getFirst().ticks() == 40, "A's reader is sent a pause of 40 for A's line, got " + pauses);
                List<Long> pausedAt = stage.transport.sentTicks(stage.reader, "pause " + TALK + " 40");
                helper.assertTrue(pausedAt.equals(List.of(at[0])), "as the scene is interrupted, on tick " + at[0] + ", got " + pausedAt);
                long b = stage.typingEnd(TALK) + 40 + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "B is sent 40 ticks later than a beat after A's typing, on tick " + b
                        + ", got " + stage.sent("Go on"));
                helper.assertTrue(stage.transport.ends(stage.reader).isEmpty(), "A's line resumes, and nothing is ended, got "
                        + stage.transport.ends(stage.reader));
                helper.assertTrue(stage.sent("Thanks").size() == 1, "the third turn plays, got " + stage.transport.got(stage.reader));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void theDefaultInterruptionPausesThreeSeconds(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(talk(stage).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt();
            });
            stage.checkLater(300, () -> {
                List<PauseBarkPayload> pauses = pausesOf(stage, TALK);
                helper.assertTrue(pauses.size() == 1 && pauses.getFirst().ticks() == BarkTiming.PAUSE_TICKS, "A's line pauses for 60 ticks, got "
                        + pauses);
                long b = stage.typingEnd(TALK) + BarkTiming.PAUSE_TICKS + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "and the scene carries on, B on tick " + b + ", got "
                        + stage.sent("Go on"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aPauseLastsUntilAReactionFinishesTypingIfThatIsLonger(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String what = "Hold on, what was that noise";
            BarkSceneHandle scene = stage.engine.play(talk(stage).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.pause(10).thenSay(BarkSpeaker.of(stage.b), slow(what)));
            });
            stage.checkLater(300, () -> {
                ShowBarkPayload reaction = stage.show(what);
                helper.assertTrue(reaction.entityId() == stage.b.getId() && stage.sent(what).equals(List.of(at[0])),
                        "B says the reaction as the scene is interrupted, on tick " + at[0] + ", got " + stage.sent(what));
                int typed = reaction.thinkingTicks() + OPENING + reaction.typingTicks();
                helper.assertTrue(typed > 10, "the reaction takes longer than 10 ticks to type, " + typed);
                List<PauseBarkPayload> pauses = pausesOf(stage, TALK);
                helper.assertTrue(pauses.size() == 1 && pauses.getFirst().ticks() == typed, "so A's line pauses until it has typed, " + typed
                        + " ticks, got " + pauses);
                long b = stage.typingEnd(TALK) + typed + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "B's turn comes a beat after A's resumed line, on tick " + b + ", got "
                        + stage.sent("Go on"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aCutOffEndsTheLineAndCarriesOn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            BarkSceneHandle scene = stage.engine.play(talk(stage).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff());
            });
            stage.checkLater(300, () -> {
                List<EndBarkPayload> ends = endsOf(stage, TALK);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().outcome() == BarkOutcome.INTERRUPTED
                        && ends.getFirst().how() == EndBarkPayload.HOW_CUT, "A's line ends INTERRUPTED and cut, got " + ends);
                helper.assertTrue(stage.transport.sentTicks(stage.reader, "end " + TALK + " INTERRUPTED").equals(List.of(at[0])),
                        "as the scene is interrupted, on tick " + at[0]);
                helper.assertTrue(started.getFirst().handle().outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)),
                        "and its handle is INTERRUPTED, got " + started.getFirst().handle().outcome());
                long b = at[0] + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "B comes a beat later, on tick " + b + ", got " + stage.sent("Go on"));
                helper.assertTrue(stage.transport.pauses(stage.reader).isEmpty(), "and nothing pauses");
                helper.assertTrue(stage.sent("Thanks").size() == 1, "the third turn plays, got " + stage.transport.got(stage.reader));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aReactionThenTheEnd(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(talk(stage).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff().thenSay(line("!")).thenEnd());
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(stage.sent("!").equals(List.of(at[0])) && stage.show("!").entityId() == stage.a.getId(),
                        "A, the speaker of the line cut, says \"!\" at once, on tick " + at[0] + ", got " + stage.sent("!"));
                List<EndBarkPayload> ends = endsOf(stage, TALK);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().how() == EndBarkPayload.HOW_CUT, "A's line is cut, got " + ends);
                assertOutcome(helper, scene, BarkOutcome.INTERRUPTED, "the scene");
                helper.assertTrue(doneAt[0] == stage.turnEnd("!"), "it ends as \"!\"'s turn ends, on tick " + stage.turnEnd("!") + ", got "
                        + doneAt[0]);
                helper.assertTrue(stage.sent("Go on").isEmpty() && stage.sent("Thanks").isEmpty(), "and B is never sent, got "
                        + stage.transport.got(stage.reader));
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aKeptLineWaitsForItsOwnSpeakersReaction(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            BarkSceneHandle first = stage.engine.play(talk(stage).build());
            BarkSceneHandle second = stage.engine.play(other(c, d).build());
            long[] at = {-1, -1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                first.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(stage.a), line("Anyway")));
            });
            stage.once(() -> stage.typing(OTHER), () -> {
                at[1] = stage.now();
                second.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(d), line("Psst")));
            });
            stage.checkLater(300, () -> {
                long anyway = stage.typingEnd(TALK) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Anyway").equals(List.of(anyway)) && stage.show("Anyway").entityId() == stage.a.getId(),
                        "A's own reaction comes a beat after A finishes typing, on tick " + anyway + ", got " + stage.sent("Anyway"));
                long b = stage.typingEnd("Anyway") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "and the next turn waits for it, B on tick " + b + ", got "
                        + stage.sent("Go on"));
                helper.assertTrue(stage.sent("Psst").equals(List.of(at[1])) && stage.show("Psst").entityId() == d.getId(),
                        "D's reaction to C's line is sent at once, on tick " + at[1] + ", got " + stage.sent("Psst"));
                helper.assertTrue(stage.transport.pauses(stage.reader).isEmpty() && stage.transport.ends(stage.reader).isEmpty(),
                        "the lines kept going, unpaused and uncut");
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second scene");
            });
        });
    }

    /** On Barks' own engine, which the damage reaches through Fabric's event: seen through the Started events. */
    @GameTest(maxTicks = 300)
    public void theHurtSpeakerReacts(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Map<String, StartedLine> started = new ConcurrentHashMap<>();
            Map<String, Long> startedAt = new ConcurrentHashMap<>();
            for (Entity speaker : List.of(stage.a, stage.b)) {
                stage.watchStarted(speaker, line -> {
                    started.put(line.bark().text().getString(), line);
                    startedAt.put(line.bark().text().getString(), stage.now());
                });
            }
            BarkSceneHandle scene = Barks.play(talk(stage).interruption(BarkInterruption.cutOff().thenSay(line("Ow!"))).interruptWhenHurt()
                    .build());
            long[] hurtAt = {-1};
            stage.once(() -> startedAt.containsKey(TALK) && stage.now() >= startedAt.get(TALK) + 10, () -> {
                hurtAt[0] = stage.now();
                hurt(helper, stage.b);
                helper.assertTrue(started.containsKey("Ow!"), "B says \"Ow!\" as it is hurt, got " + started.keySet());
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(hurtAt[0] >= 0, "B was hurt as A talked");
                StartedLine ow = started.get("Ow!");
                helper.assertTrue(ow != null && ow.speaker().equals(BarkSpeaker.of(stage.b)) && startedAt.get("Ow!") == hurtAt[0],
                        "the hurt listener, B, says \"Ow!\" on tick " + hurtAt[0] + ", got " + startedAt.get("Ow!"));
                assertOutcome(helper, started.get(TALK).handle(), BarkOutcome.INTERRUPTED, "A's line, cut off");
                helper.assertTrue(startedAt.containsKey("Go on") && startedAt.get("Go on") > hurtAt[0], "the scene carries on, got "
                        + startedAt);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void hurtingDoesNothingUnlessTheSceneAsks(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Map<String, StartedLine> started = new ConcurrentHashMap<>();
            for (Entity speaker : List.of(stage.a, stage.b)) {
                stage.watchStarted(speaker, line -> started.put(line.bark().text().getString(), line));
            }
            BarkSceneHandle scene = Barks.play(talk(stage).interruption(BarkInterruption.cutOff().thenSay(line("Ow!"))).build());
            boolean[] hurt = {false};
            stage.once(() -> started.containsKey(TALK), () -> {
                hurt[0] = true;
                hurt(helper, stage.b);
                helper.assertTrue(!started.get(TALK).handle().isDone(), "A's line plays on as B is hurt");
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(hurt[0], "B was hurt as A talked");
                helper.assertTrue(!started.containsKey("Ow!"), "nobody says \"Ow!\", got " + started.keySet());
                assertOutcome(helper, started.get(TALK).handle(), BarkOutcome.FINISHED, "A's line");
                helper.assertTrue(started.containsKey("Go on") && started.containsKey("Thanks"), "every turn plays, got " + started.keySet());
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** Review Focus 5: a speaker hurt on tick after tick, as a mob on fire is, is interrupted once per response. */
    @GameTest(maxTicks = 500)
    public void aSpeakerHurtAgainAndAgainIsInterruptedOneAtATime(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String reply = "Fine, I am listening";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK)).then(stage.b, slow(reply))
                    .interruptWhenHurt().build());
            long[] firstAt = {-1};
            stage.everyTick(() -> {
                if (firstAt[0] < 0 && stage.typing(TALK)) {
                    firstAt[0] = stage.now();
                }
                if (firstAt[0] >= 0 && stage.now() < firstAt[0] + 3) {
                    stage.engine.hurt((LivingEntity) stage.a, null);
                    helper.assertTrue(stage.transport.pauses(stage.reader).size() == 1, "A hit on tick " + stage.now()
                            + ", one of three in a row, leaves one pause, got " + stage.transport.pauses(stage.reader));
                }
            });
            // On the last tick A's resumed line types, the response still runs.
            stage.once(() -> firstAt[0] >= 0 && stage.now() == stage.typingEnd(TALK) + BarkTiming.PAUSE_TICKS - 1, () -> {
                stage.engine.hurt((LivingEntity) stage.a, null);
                helper.assertTrue(stage.transport.pauses(stage.reader).size() == 1, "a hit as A's resumed line types is ignored, got "
                        + stage.transport.pauses(stage.reader));
            });
            // Once it is over, the next hit interrupts again: B's line, which is the one playing.
            long[] secondAt = {-1};
            stage.once(() -> stage.typing(reply), () -> {
                secondAt[0] = stage.now();
                stage.engine.hurt((LivingEntity) stage.a, null);
            });
            stage.checkLater(400, () -> {
                List<PauseBarkPayload> pauses = stage.transport.pauses(stage.reader);
                helper.assertTrue(pauses.size() == 2, "two pauses in all, got " + pauses);
                helper.assertTrue(pauses.get(0).lineId() == stage.show(TALK).lineId()
                        && stage.transport.sentTicks(stage.reader, "pause " + TALK + " 60").equals(List.of(firstAt[0])),
                        "the first of A's line, as it was first hit, on tick " + firstAt[0] + ", got " + pauses.get(0));
                helper.assertTrue(pauses.get(1).lineId() == stage.show(reply).lineId()
                        && stage.transport.sentTicks(stage.reader, "pause " + reply + " 60").equals(List.of(secondAt[0])),
                        "the second of B's line, on tick " + secondAt[0] + ", got " + pauses.get(1));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void twoLinesAtOnceAreBothInterrupted(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String together = "And I say it at the same time as you";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK))
                    .then(BarkTurn.of(stage.b, slow(together)).reaction(BarkReaction.atSameTime())).then(stage.a, line("Done")).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK) && stage.typing(together), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff());
            });
            stage.checkLater(200, () -> {
                for (String text : List.of(TALK, together)) {
                    List<EndBarkPayload> ends = endsOf(stage, text);
                    helper.assertTrue(ends.size() == 1 && ends.getFirst().how() == EndBarkPayload.HOW_CUT
                            && stage.transport.sentTicks(stage.reader, "end " + text + " INTERRUPTED").equals(List.of(at[0])),
                            "\"" + text + "\" is cut as the scene is interrupted, on tick " + at[0] + ", got " + ends);
                }
                long next = at[0] + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Done").equals(List.of(next)), "the next turn comes a beat later, on tick " + next + ", got "
                        + stage.sent("Done"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void anInterruptionAtAWaitingStepOnlyReacts(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("What do you say?")).waitHere("reply")
                    .then(stage.b, line("Fair enough")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            long[] at = {-1};
            stage.once(() -> reachedAt[0] >= 0 && stage.now() >= reachedAt[0] + 3, () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.keepGoing().thenSay(line("Hm?")));
                helper.assertTrue(stage.sent("Hm?").equals(List.of(at[0])), "\"Hm?\" is sent at once, on tick " + at[0] + ", got "
                        + stage.sent("Hm?"));
            });
            long[] continuedAt = {-1};
            stage.once(() -> !stage.sent("Hm?").isEmpty() && stage.now() >= stage.turnEnd("Hm?") + 3, () -> {
                helper.assertTrue(scene.waitingAt().equals(Optional.of("reply")), "once \"Hm?\" is over, the scene still waits at reply, got "
                        + scene.waitingAt());
                helper.assertTrue(stage.sent("Fair enough").isEmpty(), "and B waits with it");
                continuedAt[0] = stage.now();
                helper.assertTrue(scene.continueFrom("reply"), "the continue is taken");
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.show("Hm?").entityId() == stage.a.getId(), "A, the most recent speaker, says \"Hm?\"");
                helper.assertTrue(stage.transport.pauses(stage.reader).isEmpty() && stage.transport.ends(stage.reader).isEmpty(),
                        "no line was playing to pause or cut");
                helper.assertTrue(stage.sent("Fair enough").equals(List.of(continuedAt[0])), "B is sent as the scene is continued, on tick "
                        + continuedAt[0] + ", got " + stage.sent("Fair enough"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aPausedLineInASceneThatEndsStaysStill(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            String hush = "I said, keep your voice down";
            BarkSceneHandle first = stage.engine.play(talk(stage).build());
            BarkSceneHandle second = stage.engine.play(other(c, d).build());
            long[] doneAt = {-1, -1};
            first.onFinish(outcome -> doneAt[0] = stage.now());
            second.onFinish(outcome -> doneAt[1] = stage.now());
            long[] at = {-1, -1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                first.interrupt(BarkInterruption.pause(60).thenSay(BarkSpeaker.of(stage.b), line("!")).thenEnd());
            });
            // A reaction whose turn outlasts the pause: the pause lasts until the scene ends, so the line never resumes.
            stage.once(() -> stage.typing(OTHER), () -> {
                at[1] = stage.now();
                second.interrupt(BarkInterruption.pause(10).thenSay(BarkSpeaker.of(d), slow(hush)).thenEnd());
            });
            stage.checkLater(300, () -> {
                int bang = turn(stage.show("!"));
                helper.assertTrue(bang < 60, "\"!\"'s turn is shorter than the pause, " + bang);
                helper.assertTrue(pausesOf(stage, TALK).size() == 1 && pausesOf(stage, TALK).getFirst().ticks() == 60,
                        "A's line pauses for 60 ticks, got " + pausesOf(stage, TALK));
                assertOutcome(helper, first, BarkOutcome.INTERRUPTED, "the first scene");
                helper.assertTrue(doneAt[0] == stage.turnEnd("!"), "it ends as \"!\"'s turn ends, on tick " + stage.turnEnd("!") + ", got "
                        + doneAt[0]);
                List<EndBarkPayload> still = endsOf(stage, TALK);
                helper.assertTrue(still.size() == 1 && still.getFirst().outcome() == BarkOutcome.INTERRUPTED
                        && still.getFirst().how() == EndBarkPayload.HOW_STILL
                        && stage.transport.sentTicks(stage.reader, "end " + TALK + " INTERRUPTED").equals(List.of(doneAt[0])),
                        "A's paused line is told to stay still as the scene ends, got " + still);
                helper.assertTrue(stage.sent("Go on").isEmpty(), "and B's turn never comes");

                int whole = turn(stage.show(hush));
                helper.assertTrue(whole > 10, "D's reaction's turn is longer than the pause, " + whole);
                helper.assertTrue(pausesOf(stage, OTHER).size() == 1 && pausesOf(stage, OTHER).getFirst().ticks() == whole,
                        "C's line pauses for the reaction's whole turn, " + whole + " ticks, got " + pausesOf(stage, OTHER));
                assertOutcome(helper, second, BarkOutcome.INTERRUPTED, "the second scene");
                helper.assertTrue(doneAt[1] == at[1] + whole && doneAt[1] == stage.turnEnd(hush),
                        "it ends as the pause and the reaction's turn do, on tick " + (at[1] + whole) + ", got " + doneAt[1]);
                List<EndBarkPayload> stillToo = endsOf(stage, OTHER);
                helper.assertTrue(stillToo.size() == 1 && stillToo.getFirst().how() == EndBarkPayload.HOW_STILL
                        && stage.transport.sentTicks(stage.reader, "end " + OTHER + " INTERRUPTED").equals(List.of(doneAt[1])),
                        "C's line is told to stay still as that scene ends, got " + stillToo);
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void anOlderReaderGetsNoPause(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer older = stage.transport.player(helper, 2, 2, 4, BarksProtocol.FOURTH, true);
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            BarkSceneHandle first = stage.engine.play(talk(stage).build());
            BarkSceneHandle second = stage.engine.play(other(c, d).build());
            stage.once(() -> stage.typing(TALK), () -> first.interrupt(BarkInterruption.pause(40)));
            stage.once(() -> stage.typing(OTHER), () -> second.interrupt(BarkInterruption.pause(40).thenEnd()));
            stage.checkLater(300, () -> {
                helper.assertTrue(pausesOf(stage, TALK).size() == 1 && pausesOf(stage, OTHER).size() == 1,
                        "the protocol 5 reader is sent both pauses, got " + stage.transport.pauses(stage.reader));
                helper.assertTrue(endsOf(stage, OTHER).size() == 1 && endsOf(stage, OTHER).getFirst().how() == EndBarkPayload.HOW_STILL,
                        "and told the line whose scene ended stays still, got " + endsOf(stage, OTHER));
                helper.assertTrue(stage.transport.pauses(older).isEmpty() && stage.transport.ends(older).isEmpty(),
                        "the protocol 4 reader is sent no pause, and no end for the line, which plays out, got " + stage.transport.got(older));
                helper.assertTrue(stage.transport.got(older).containsAll(List.of("show " + TALK, "show " + OTHER, "show Go on")),
                        "only the bubbles, got " + stage.transport.got(older));
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.INTERRUPTED, "the second scene");
            });
        });
    }

    /** A cut in lands in the typing of the line it cuts: a pause before it moves that typing, and the cut, by the pause. */
    @GameTest(maxTicks = 300)
    public void aCutInAfterAPauseLandsThatMuchLater(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String cut = "Wait, I wanted to tell you about the <cut>thing";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line(cut))
                    .then(BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())).build());
            long[] at = {-1};
            stage.once(() -> !stage.sent(cut).isEmpty() && stage.now() >= stage.typingStart(cut) + 3, () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.pause(30));
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(at[0] >= 0 && at[0] < stage.typingStart(cut) + ticksToMarker(cut),
                        "A paused before its typing reached the marker");
                long lands = stage.typingStart(cut) + ticksToMarker(cut) + 30;
                helper.assertTrue(stage.sent("Not now!").equals(List.of(lands)), "B lands at the marker, 30 ticks later, on tick " + lands
                        + ", got " + stage.sent("Not now!"));
                List<EndBarkPayload> ends = endsOf(stage, cut);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().how() == EndBarkPayload.HOW_CUT
                        && stage.transport.sentTicks(stage.reader, "end " + cut + " INTERRUPTED").equals(List.of(lands)),
                        "and cuts A there, got " + ends);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** Whether the reader's first bubble of this line in parts has finished typing, and its next part hasn't come: in the beat. */
    private static boolean betweenParts(Stage stage, String text) {
        return stage.sent(text).size() == 1 && stage.now() >= stage.typingEnd(text) + 2;
    }

    /** In the beat between two parts, a cut off stops the line: its next part never starts, and the part shown plays out. */
    @GameTest(maxTicks = 300)
    public void aCutOffBetweenPartsStopsTheLine(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String parts = "Hold on<next>" + TALK;
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(parts)).then(stage.b, line("Go on")).build());
            long[] at = {-1};
            stage.once(() -> betweenParts(stage, parts), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff());
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(at[0] >= 0 && at[0] < stage.typingEnd(parts) + BarkTiming.BEAT_TICKS, "A was interrupted between its parts");
                helper.assertTrue(stage.sent(parts).size() == 1, "A's second part never starts, got " + stage.transport.got(stage.reader));
                helper.assertTrue(stage.transport.ends(stage.reader).isEmpty(), "and its first, done typing, plays out uncut, got "
                        + stage.transport.ends(stage.reader));
                assertOutcome(helper, started.getFirst().handle(), BarkOutcome.INTERRUPTED, "A's line");
                long b = stage.typingEnd(parts) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Go on").equals(List.of(b)), "B comes a beat after A's first part finished typing, on tick " + b
                        + ", got " + stage.sent("Go on"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * In the beat between two parts, a pause holds the next part back by the pause, with no pause sent, as no part types; and
     * a reaction from the speaker of a line kept going waits for its last part.
     */
    @GameTest(maxTicks = 400)
    public void aPauseBetweenPartsHoldsTheNextPart(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            String parts = "Hold on<next>" + TALK;
            String others = "Wait<next>" + OTHER;
            BarkSceneHandle first = stage.engine.play(BarkScene.builder().then(stage.a, slow(parts)).then(stage.b, line("Go on")).build());
            BarkSceneHandle second = stage.engine.play(BarkScene.builder().then(c, slow(others)).then(d, line("Right")).build());
            stage.once(() -> betweenParts(stage, parts), () -> first.interrupt(BarkInterruption.pause(40)));
            stage.once(() -> betweenParts(stage, others), () -> second.interrupt(BarkInterruption.keepGoing()
                    .thenSay(BarkSpeaker.of(c), line("Anyway"))));
            stage.checkLater(300, () -> {
                long next = stage.typingEnd(parts) + BarkTiming.BEAT_TICKS + 40;
                helper.assertTrue(stage.sent(parts).size() == 2 && stage.sent(parts).get(1) == next,
                        "A's second part comes 40 ticks later than a beat after its first, on tick " + next + ", got " + stage.sent(parts));
                helper.assertTrue(stage.transport.pauses(stage.reader).isEmpty(), "no pause is sent, as no part typed, got "
                        + stage.transport.pauses(stage.reader));
                List<ShowBarkPayload> shown = stage.transport.shows(stage.reader).stream()
                        .filter(show -> show.text().getString().equals(others)).toList();
                helper.assertTrue(shown.size() == 2, "C's two parts play, got " + stage.transport.got(stage.reader));
                long anyway = typingEnd(shown.get(1), stage.sent(others).get(1)) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Anyway").equals(List.of(anyway)), "C's own reaction waits a beat after its last part, on tick "
                        + anyway + ", got " + stage.sent("Anyway"));
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second scene");
            });
        });
    }

    /**
     * In a scene that ends after its interruption, a line paused between two parts starts no more, even when the reaction
     * comes long after the pause: here its speaker first finishes a line of its own.
     */
    @GameTest(maxTicks = 400)
    public void aPauseBetweenPartsInASceneThatEndsStartsNoMoreParts(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity e = stage.villager(5, 1);
            String own = "I am in the middle of saying something of my own";
            String parts = "Hold on<next>" + TALK;
            List<StartedLine> started = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.a, started::add);
            stage.engine.say(e, slow(own));
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(parts)).then(stage.b, line("Go on")).build());
            long[] doneAt = {-1};
            scene.onFinish(outcome -> doneAt[0] = stage.now());
            stage.once(() -> betweenParts(stage, parts), () -> scene.interrupt(BarkInterruption.pause(20).thenSay(BarkSpeaker.of(e), line("!"))
                    .thenEnd()));
            stage.checkLater(350, () -> {
                helper.assertTrue(stage.turnEnd(own) > stage.typingEnd(parts) + BarkTiming.BEAT_TICKS + 20,
                        "E's own line ends after A's second part would have started, paused");
                helper.assertTrue(stage.sent("!").equals(List.of(stage.turnEnd(own))), "E says \"!\" once its own line is over, on tick "
                        + stage.turnEnd(own) + ", got " + stage.sent("!"));
                helper.assertTrue(stage.sent(parts).size() == 1, "A's second part never starts, got " + stage.transport.got(stage.reader));
                assertOutcome(helper, scene, BarkOutcome.INTERRUPTED, "the scene");
                helper.assertTrue(doneAt[0] == stage.turnEnd("!"), "it ends as \"!\"'s turn ends, on tick " + stage.turnEnd("!") + ", got "
                        + doneAt[0]);
                assertOutcome(helper, started.getFirst().handle(), BarkOutcome.INTERRUPTED, "A's line, ended with the scene");
                helper.assertTrue(stage.sent("Go on").isEmpty(), "and B's turn never comes");
            });
        });
    }

    /**
     * A cut in whose line an interruption cut off waits its turn, as a plain turn does: a beat after the reaction finishes
     * typing. The turn after it waits for it and the reaction both.
     */
    @GameTest(maxTicks = 300)
    public void aCutInAfterAnInterruptionsReactionWaitsForIt(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity x = stage.villager(5, 1);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK))
                    .then(BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())).then(stage.a, line("Anyway")).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff().thenSay(BarkSpeaker.of(x), line("!")));
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent("!").equals(List.of(at[0])) && stage.show("!").entityId() == x.getId(),
                        "X says \"!\" at once, on tick " + at[0] + ", got " + stage.sent("!"));
                List<EndBarkPayload> ends = endsOf(stage, TALK);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().how() == EndBarkPayload.HOW_CUT, "A's line is cut once, got " + ends);
                long cutIn = stage.typingEnd("!") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Not now!").equals(List.of(cutIn)), "B's cut in comes a beat after \"!\" finishes typing, on tick "
                        + cutIn + ", got " + stage.sent("Not now!"));
                long next = Math.max(stage.typingEnd("Not now!"), stage.typingEnd("!")) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Anyway").equals(List.of(next)), "and the turn after waits for both, on tick " + next + ", got "
                        + stage.sent("Anyway"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A line at the same time, with a pause before it, comes later by a pause of the line it reacts to that began first; and
     * it waits while an interruption's reaction types, starting once it has finished.
     */
    @GameTest(maxTicks = 300)
    public void anAtTheSameTimeTurnAfterAPauseWaitsForIt(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            Entity e = stage.villager(5, 5);
            String hold = "Hold that thought, both of you";
            BarkSceneHandle first = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK))
                    .then(BarkTurn.of(stage.b, line("Me too")).reaction(BarkReaction.atSameTime()).pauseBefore(20)).build());
            BarkSceneHandle second = stage.engine.play(BarkScene.builder().then(c, slow(OTHER))
                    .then(BarkTurn.of(d, line("Me as well")).reaction(BarkReaction.atSameTime()).pauseBefore(20)).build());
            long[] at = {-1};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                first.interrupt(BarkInterruption.pause(40));
            });
            stage.once(() -> stage.typing(OTHER), () -> second.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(e), slow(hold))));
            stage.checkLater(250, () -> {
                long start = stage.sent(TALK).getFirst();
                helper.assertTrue(at[0] < start + 20, "A paused before B was due");
                helper.assertTrue(stage.sent("Me too").equals(List.of(start + 20 + 40)), "B comes 40 ticks later than 20 after A, on tick "
                        + (start + 20 + 40) + ", got " + stage.sent("Me too"));
                helper.assertTrue(stage.typingEnd(hold) > stage.sent(OTHER).getFirst() + 20, "E's reaction types past D's moment");
                helper.assertTrue(stage.sent("Me as well").equals(List.of(stage.typingEnd(hold))),
                        "D waits for it, and comes as it finishes typing, on tick " + stage.typingEnd(hold) + ", got " + stage.sent("Me as well"));
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second scene");
            });
        });
    }

    /** A turn a continue starts at once replaces the turns the next waits for, but not a reaction still typing. */
    @GameTest(maxTicks = 300)
    public void aTurnAfterAContinueWaitsForAReactionStillTyping(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String hmm = "Hmm, let me think about that one";
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("What do you say?")).waitHere("reply")
                    .then(stage.b, line("Fine")).then(stage.a, line("Good")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            long[] at = {-1};
            stage.once(() -> reachedAt[0] >= 0 && stage.now() >= reachedAt[0] + 3, () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.keepGoing().thenSay(slow(hmm)));
                helper.assertTrue(scene.continueFrom("reply"), "the continue is taken");
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent(hmm).equals(List.of(at[0])) && stage.sent("Fine").equals(List.of(at[0])),
                        "the reaction and B both start at once, on tick " + at[0] + ", got " + stage.sent(hmm) + " and " + stage.sent("Fine"));
                helper.assertTrue(stage.typingEnd(hmm) > stage.typingEnd("Fine"), "the reaction types for longer than B");
                long good = stage.typingEnd(hmm) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Good").equals(List.of(good)), "the turn after B waits for the reaction, on tick " + good + ", got "
                        + stage.sent("Good"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A part an interruption cut off isn't cut again by the cut in after it, which waits its turn instead, as a plain turn
     * does. The line is in parts, so its turn isn't over as its last part is cut: its first part still holds.
     */
    @GameTest(maxTicks = 300)
    public void aCutInAfterACutOffCutsNothingMore(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String parts = "Hold on<next>" + TALK;
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, slow(parts))
                    .then(BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())).build());
            long[] at = {-1};
            stage.once(() -> stage.sent(parts).size() == 2 && stage.now() >= stage.sent(parts).get(1) + OPENING + 5, () -> {
                at[0] = stage.now();
                scene.interrupt(BarkInterruption.cutOff());
            });
            stage.checkLater(200, () -> {
                List<ShowBarkPayload> shown = stage.transport.shows(stage.reader).stream()
                        .filter(show -> show.text().getString().equals(parts)).toList();
                helper.assertTrue(shown.size() == 2 && at[0] < stage.sent(parts).getFirst() + turn(shown.getFirst())
                        && at[0] < typingEnd(shown.get(1), stage.sent(parts).get(1)), "part 1 was cut as it typed, while part 0 still held");
                List<EndBarkPayload> ends = stage.transport.ends(stage.reader);
                helper.assertTrue(ends.size() == 1 && ends.getFirst().lineId() == shown.get(1).lineId()
                        && ends.getFirst().how() == EndBarkPayload.HOW_CUT, "part 1 is ended once, cut, got " + ends);
                long b = at[0] + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent("Not now!").equals(List.of(b)), "B's line plays a beat after A was cut, on tick " + b + ", got "
                        + stage.sent("Not now!"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A reaction's Started listener runs before the pause is sent: an interruption from it is ignored, as the response runs,
     * and a stop leaves the line it would have paused playing out as it was sent.
     */
    @GameTest(maxTicks = 300)
    public void aReactionsListenerMayInterruptOrStopTheScene(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            BarkSceneHandle first = stage.engine.play(talk(stage).build());
            BarkSceneHandle second = stage.engine.play(other(c, d).build());
            stage.watchStarted(stage.b, line -> {
                if (line.bark().text().getString().equals("Hm?")) {
                    first.interrupt(BarkInterruption.cutOff());
                }
            });
            stage.watchStarted(d, line -> {
                if (line.bark().text().getString().equals("Eh?")) {
                    second.cancel();
                }
            });
            stage.once(() -> stage.typing(TALK), () -> first.interrupt(BarkInterruption.pause(20).thenSay(BarkSpeaker.of(stage.b), line("Hm?"))));
            stage.once(() -> stage.typing(OTHER), () -> second.interrupt(BarkInterruption.pause(20).thenSay(BarkSpeaker.of(d), line("Eh?"))));
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent("Hm?").size() == 1 && pausesOf(stage, TALK).size() == 1 && endsOf(stage, TALK).isEmpty(),
                        "A's line is paused once, and not cut, got " + stage.transport.got(stage.reader));
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                helper.assertTrue(stage.sent("Eh?").size() == 1, "D's reaction was sent");
                assertOutcome(helper, second, BarkOutcome.CANCELLED, "the scene its listener stopped");
                helper.assertTrue(pausesOf(stage, OTHER).isEmpty() && endsOf(stage, OTHER).isEmpty() && stage.sent("Right").isEmpty(),
                        "C's line was neither paused nor ended, and D's turn never came, got " + stage.transport.got(stage.reader));
            });
        });
    }

    /**
     * A reaction's speaker not in the scene joins it as it speaks, and is let go with it; one another scene holds is skipped,
     * with a warning, and the line pauses for the setting's own time.
     */
    @GameTest(maxTicks = 400)
    public void aReactionSpeakerFromOutsideJoinsTheSceneOrIsSkipped(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            Entity d = stage.villager(7, 1);
            Entity e = stage.villager(5, 5);
            BarkSceneHandle first = stage.engine.play(talk(stage).build());
            BarkSceneHandle second = stage.engine.play(other(c, d).build());
            long[] at = {-1};
            boolean[] joined = {false};
            stage.once(() -> stage.typing(TALK), () -> {
                at[0] = stage.now();
                first.interrupt(BarkInterruption.pause(20).thenSay(BarkSpeaker.of(e), line("Who's there?")));
                joined[0] = stage.engine.sceneOf(BarkSpeaker.of(e)).equals(Optional.of(first));
            });
            // A is in the first scene, still playing.
            stage.once(() -> stage.typing(OTHER), () -> second.interrupt(BarkInterruption.pause(20)
                    .thenSay(BarkSpeaker.of(stage.a), line("Not me"))));
            stage.checkLater(300, () -> {
                helper.assertTrue(stage.sent("Who's there?").equals(List.of(at[0])) && stage.show("Who's there?").entityId() == e.getId(),
                        "E, who isn't in the scene, says its reaction at once, on tick " + at[0] + ", got " + stage.sent("Who's there?"));
                helper.assertTrue(joined[0], "E joined the scene as it spoke");
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(e)).isEmpty() && !stage.engine.isSpeaking(e), "and was let go with it");
                helper.assertTrue(stage.sent("Not me").isEmpty(), "A, held by the first scene, never says the second's reaction");
                helper.assertTrue(pausesOf(stage, OTHER).size() == 1 && pausesOf(stage, OTHER).getFirst().ticks() == 20,
                        "C's line pauses for the setting's 20 ticks, got " + pausesOf(stage, OTHER));
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second scene");
            });
        });
    }

    /** A trigger before the scene starts, as it waits for another scene's speaker, or after it ends, changes nothing. */
    @GameTest(maxTicks = 300)
    public void anInterruptionBeforeTheSceneStartsOrAfterItEndsDoesNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle first = stage.engine.play(BarkScene.builder().then(stage.a, line("First")).build());
            BarkSceneHandle second = stage.engine.play(BarkScene.builder().then(stage.a, slow(TALK)).then(stage.b, line("Go on")).build());
            second.interrupt(BarkInterruption.cutOff().thenSay(line("!")).thenEnd());
            first.onFinish(outcome -> first.interrupt(BarkInterruption.pause(40).thenSay(line("?"))));
            stage.checkLater(250, () -> {
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first scene");
                assertOutcome(helper, second, BarkOutcome.FINISHED, "the second, played after it in full");
                helper.assertTrue(stage.sent("!").isEmpty() && stage.sent("?").isEmpty() && stage.transport.pauses(stage.reader).isEmpty()
                        && stage.transport.ends(stage.reader).isEmpty(), "and neither trigger did anything, got "
                        + stage.transport.got(stage.reader));
            });
        });
    }

    // Scenes that can't play.

    /** An engine that serves no server yet has nowhere to play a scene of screen spots: it is cancelled at once. */
    @GameTest
    public void aSceneBeforeTheEngineOpensIsCancelled(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            ServerPlayer player = transport.player(helper, 1, 2, 1, BarksProtocol.FIFTH, true);
            BarkSceneHandle scene = engine.play(BarkScene.builder().then(BarkSpeaker.onScreen(player, .25f, .25f), line("Nobody")).build());
            assertOutcome(helper, scene, BarkOutcome.CANCELLED, "a scene on an engine not open yet");
            transport.expect(helper, player, List.of(), "and nothing was sent");
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /** As the server stops, the engine cancels its scenes, playing or waiting for their speakers, and runs no callback. */
    @GameTest
    public void clearingCancelsScenesSilently(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle playing = stage.engine.play(BarkScene.builder().then(stage.a, line("Going")).then(stage.b, line("Gone")).build());
            BarkSceneHandle queued = stage.engine.play(BarkScene.builder().then(stage.b, line("Next")).build());
            boolean[] ran = {false};
            playing.onFinish(outcome -> ran[0] = true);
            queued.onFinish(outcome -> ran[0] = true);
            stage.engine.clear();
            assertOutcome(helper, playing, BarkOutcome.CANCELLED, "the playing scene");
            assertOutcome(helper, queued, BarkOutcome.CANCELLED, "the queued scene");
            helper.assertTrue(!ran[0], "and no callback ran");
            helper.assertTrue(!stage.engine.isSpeaking(stage.a) && stage.engine.sceneOf(BarkSpeaker.of(stage.a)).isEmpty(),
                    "A is in no scene any more");
            stage.end();
            helper.succeed();
        });
    }

    // One-of turns: a turn that plays one of several, picked at random.

    /** The seed the one-of tests pick with, so they pick the same turns each run. */
    private static final long ONE_OF_SEED = 20261111L;

    /** Fails the test with a message unless the action throws an exception of this type. */
    private static void assertThrown(GameTestHelper helper, Class<? extends RuntimeException> type, Runnable action, String what) {
        try {
            action.run();
        } catch (RuntimeException e) {
            helper.assertTrue(type.isInstance(e), what + " should have thrown " + type.getSimpleName() + ", got " + e);
            return;
        }
        helper.assertTrue(false, what + " should have thrown " + type.getSimpleName());
    }

    /**
     * A one-of answers for its first turn and lists its turns; it refuses a null turn, another one-of, and a pause or reaction
     * of its own. A scene, a moment and a reply hold each of its turns to their rules, as if it stood in the one-of's place.
     */
    @GameTest
    public void aOneOfRefusesNestingNullsAndItsOwnPauseOrReaction(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity b = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        BarkTurn mine = BarkTurn.of(a, line("Mine"));
        BarkTurn yours = BarkTurn.of(b, line("Yours")).pauseBefore(5).reaction(BarkReaction.flinch());
        BarkTurn either = BarkTurn.oneOf(mine, yours);
        helper.assertTrue(either.alternatives().equals(List.of(mine, yours)) && mine.alternatives().isEmpty(),
                "a one-of lists its turns, and a plain turn none, got " + either.alternatives());
        helper.assertTrue(either.speaker().equals(BarkSpeaker.of(a)) && either.bark().equals(line("Mine")) && either.pauseBeforeTicks() == 0
                && either.reaction().isEmpty(), "its speaker, bark, pause and reaction are its first turn's, got " + either);
        helper.assertTrue(either.equals(BarkTurn.oneOf(mine, yours)) && either.hashCode() == BarkTurn.oneOf(mine, yours).hashCode()
                && !either.equals(BarkTurn.oneOf(yours, mine)) && !either.equals(mine) && !BarkTurn.oneOf(mine).equals(mine),
                "one-ofs of equal turns in one order are equal, and a one-of is never its plain first turn");

        assertThrown(helper, NullPointerException.class, () -> BarkTurn.oneOf(null), "a null first turn");
        assertThrown(helper, NullPointerException.class, () -> BarkTurn.oneOf(mine, (BarkTurn) null), "a null turn among the rest");
        assertThrown(helper, NullPointerException.class, () -> BarkTurn.oneOf(mine, (BarkTurn[]) null), "a null array of the rest");
        assertRefused(helper, () -> BarkTurn.oneOf(either), "a one-of first in a one-of");
        assertRefused(helper, () -> BarkTurn.oneOf(mine, either), "a one-of among the rest");
        assertThrown(helper, IllegalStateException.class, () -> either.pauseBefore(5), "a one-of's own pause");
        assertThrown(helper, IllegalStateException.class, () -> either.reaction(BarkReaction.flinch()), "a one-of's own reaction");

        BarkTurn cutting = BarkTurn.oneOf(mine, BarkTurn.of(b, line("Yours")).reaction(BarkReaction.cutIn()));
        assertRefused(helper, () -> BarkScene.builder().then(cutting).build(), "a one-of first in a scene, one of whose turns cuts in");
        assertRefused(helper, () -> BarkMoment.builder("m").then(cutting).build(), "and first in a moment");
        assertRefused(helper, () -> BarkReply.of("r", Component.literal("R")).then(List.of(cutting)), "and first among a reply's turns");
        assertRefused(helper, () -> BarkScene.builder().then(either).then(BarkTurn.of(b, line("Me too")).reaction(BarkReaction.atSameTime()))
                .build(), "B at the same time as a one-of B may say");
        BarkScene fine = BarkScene.builder().then(a, line("Well?")).then(cutting).build();
        helper.assertTrue(fine.steps().size() == 2, "after A's line, B may cut in, got " + fine);
        helper.succeed();
    }

    /**
     * Replies that name no speaker, after a one-of all of whose turns have one speaker and none an aside, hang under that
     * speaker, in a scene and in a moment. After a one-of of two speakers, or one with an aside, which speaker they would hang
     * under depends on the turn picked, so build() refuses them, naming the step or the moment, unless they name their
     * speaker. A one-of of asides alone is passed over, as an aside is.
     */
    @GameTest
    public void repliesAfterAOneOfHangUnderItsOneSpeakerOrNameTheirOwn(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity b = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        Entity c = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 5, 2, 1);
        BarkReplies replies = BarkReplies.of(BarkReply.of("ok", Component.literal("Ok")));
        BarkTurn sharedByB = BarkTurn.oneOf(BarkTurn.of(b, line("Hi")), BarkTurn.of(b, line("Hey")));
        BarkTurn twoSpeakers = BarkTurn.oneOf(BarkTurn.of(a, line("Mine")), BarkTurn.of(b, line("Yours")));
        BarkTurn withAnAside = BarkTurn.oneOf(BarkTurn.of(b, line("Hi")), BarkTurn.of(b, line("Heh")).reaction(BarkReaction.aside()));
        BarkTurn asidesAlone = BarkTurn.oneOf(BarkTurn.of(c, line("Heh")).reaction(BarkReaction.aside()));
        Optional<BarkSpeaker> underB = Optional.of(BarkSpeaker.of(b));

        BarkScene shared = BarkScene.builder().then(a, line("Well?")).then(sharedByB).waitHere("w", replies).build();
        helper.assertTrue(shared.steps().get(2).replies().flatMap(BarkReplies::under).equals(underB),
                "a scene hangs them under the one speaker of the one-of, got " + shared.steps().get(2));
        BarkMoment moment = BarkMoment.builder("m").then(a, line("Well?")).then(sharedByB).replies(replies).build();
        helper.assertTrue(moment.replies().flatMap(BarkReplies::under).equals(underB),
                "and so does a moment, got " + moment.replies());
        BarkScene passedOver = BarkScene.builder().then(b, line("Well?")).then(asidesAlone).waitHere("w", replies).build();
        helper.assertTrue(passedOver.steps().get(2).replies().flatMap(BarkReplies::under).equals(underB),
                "a one-of of asides alone is passed over, got " + passedOver.steps().get(2));

        String scene = refusal(helper, () -> BarkScene.builder().then(twoSpeakers).waitHere("w", replies).build(), "two speakers");
        helper.assertTrue(scene.contains("waiting step \"w\"") && scene.contains("BarkReplies.under"),
                "a scene's refusal names the step and BarkReplies.under, got " + scene);
        refusal(helper, () -> BarkScene.builder().then(a, line("Well?")).then(withAnAside).waitHere("w", replies).build(), "an aside");
        refusal(helper, () -> BarkScene.builder().then(twoSpeakers).then(asidesAlone).waitHere("w", replies).build(),
                "two speakers, then asides alone");
        String inMoment = refusal(helper, () -> BarkMoment.builder("m").then(twoSpeakers).replies(replies).build(), "a moment's");
        helper.assertTrue(inMoment.contains("moment \"m\"") && inMoment.contains("BarkReplies.under"),
                "a moment's refusal names the moment and BarkReplies.under, got " + inMoment);
        refusal(helper, () -> BarkMoment.builder("m").then(a, line("Well?")).then(withAnAside).replies(replies).build(),
                "a moment's, with an aside");

        BarkScene named = BarkScene.builder().then(twoSpeakers).waitHere("w", replies.under(a)).build();
        helper.assertTrue(named.steps().get(1).replies().flatMap(BarkReplies::under).equals(Optional.of(BarkSpeaker.of(a))),
                "replies that name their speaker may follow any one-of, got " + named.steps().get(1));
        BarkMoment namedMoment = BarkMoment.builder("m").then(a, line("Well?")).then(withAnAside).replies(replies.under(b)).build();
        helper.assertTrue(namedMoment.replies().flatMap(BarkReplies::under).equals(underB), "in a moment too");
        BarkScene plainAfter = BarkScene.builder().then(twoSpeakers).then(b, line("So?")).waitHere("w", replies).build();
        helper.assertTrue(plainAfter.steps().get(2).replies().flatMap(BarkReplies::under).equals(underB),
                "a plain turn after the one-of hangs them, got " + plainAfter.steps().get(2));
        helper.succeed();
    }

    /** Runs what should be refused with IllegalArgumentException, and gives the refusal's message. */
    private static String refusal(GameTestHelper helper, Runnable action, String what) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        helper.assertTrue(false, what + " should have been refused with IllegalArgumentException");
        return "";
    }

    /** Loads a scene file a test writes, as the loader does, so it is checked as any file is. */
    private static SceneTemplate sceneFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.SCENE, id, "barks_test",
                "data/barks_test/barks/scenes/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.problems().isEmpty(), "the test's scene loads, got " + data.problems());
        return data.scene(id).orElseThrow();
    }

    /**
     * A scene file whose second step is a one-of, of A whispering or B shouting after a pause, plays exactly one of them, by
     * its own speaker with its own shape and pause, then the step after it.
     */
    @GameTest(maxTicks = 300)
    public void aSceneOneOfPlaysOneTurn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.pickWith(RandomSource.create(ONE_OF_SEED));
            Identifier id = Identifier.fromNamespaceAndPath("barks_test", "one_of_scene");
            SceneTemplate template = sceneFile(helper, id, """
                    {"roles": {"a": {"tag": "one_of_a"}, "b": {"tag": "one_of_b"}},
                     "steps": [{"role": "a", "text": "Who's there?"},
                               {"one_of": [{"role": "a", "text": "Me.", "shape": "whisper"},
                                           {"role": "b", "text": "Us.", "shape": "shout", "pause_before": 20}]},
                               {"role": "b", "text": "Done."}]}""");
            BarkStart<BarkSceneHandle> start = FileStarts.play(stage.engine, id, template, helper.getLevel(), stage.reader.position(), null,
                    Map.of("a", BarkSpeaker.of(stage.a), "b", BarkSpeaker.of(stage.b)));
            helper.assertTrue(start.started(), "the scene starts, got " + start);
            BarkSceneHandle scene = start.handle().orElseThrow();
            stage.checkLater(250, () -> {
                List<String> said = stage.transport.shows(stage.reader).stream().map(show -> show.text().getString()).toList();
                helper.assertTrue(said.size() == 3 && said.get(0).equals("Who's there?") && Set.of("Me.", "Us.").contains(said.get(1))
                        && said.get(2).equals("Done."), "the scene says one of Me. and Us., between its other steps, got " + said);
                boolean me = said.get(1).equals("Me.");
                ShowBarkPayload picked = stage.show(said.get(1));
                helper.assertTrue(picked.entityId() == (me ? stage.a : stage.b).getId() && picked.shape() == (me ? BarkShape.WHISPER : BarkShape.SHOUT),
                        said.get(1) + " is said by its own speaker, with its own shape, got " + picked);
                long due = stage.typingEnd("Who's there?") + BarkTiming.BEAT_TICKS + (me ? 0 : 20);
                helper.assertTrue(stage.sent(said.get(1)).equals(List.of(due)), "and after its own pause, on " + due + ", got " + stage.sent(said.get(1)));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A one-of built in Java plays exactly one of its turns, A's or B's cut in, then the turn after it. The scene holds B from
     * its start, as B may say the one-of's turn, though A's is its first.
     */
    @GameTest(maxTicks = 300)
    public void javaOneOfPlaysOneTurn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.pickWith(RandomSource.create(ONE_OF_SEED));
            Entity c = stage.villager(5, 1);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(c, line("Hello there?"))
                    .then(BarkTurn.oneOf(BarkTurn.of(stage.a, line("Mine")), BarkTurn.of(stage.b, line("Yours")).reaction(BarkReaction.cutIn())))
                    .then(c, line("Thanks")).build());
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(stage.b)).isPresent(), "the scene holds B from its start");
            stage.checkLater(250, () -> {
                List<String> said = stage.transport.shows(stage.reader).stream().map(show -> show.text().getString()).toList();
                helper.assertTrue(said.size() == 3 && said.get(0).equals("Hello there?") && Set.of("Mine", "Yours").contains(said.get(1))
                        && said.get(2).equals("Thanks"), "the scene says one of Mine and Yours, between its other turns, got " + said);
                boolean mine = said.get(1).equals("Mine");
                helper.assertTrue(stage.show(said.get(1)).entityId() == (mine ? stage.a : stage.b).getId(), said.get(1) + " is said by its own speaker");
                long sent = stage.sent(said.get(1)).getFirst();
                long typed = stage.typingEnd("Hello there?");
                helper.assertTrue(mine ? sent == typed + BarkTiming.BEAT_TICKS : sent < typed, said.get(1) + (mine ? " waits its turn" : " cuts in")
                        + ", sent on " + sent + " with Hello there? typed on " + typed);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A one-of after a line with a cut marker is picked as that line shows, so the line is told whether the turn after it
     * cuts in. The seed picks B's cut in over A's plain line, the one-of's first turn: so A's bubble is told it is cut at its
     * marker, and B lands there. Picked only as its own turn came, the one-of would have answered for its first turn, which
     * doesn't cut in.
     */
    @GameTest(maxTicks = 200)
    public void aOneOfPickedToCutInCutsAtTheMarker(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.pickWith(RandomSource.create(ONE_OF_SEED));
            String cut = "Wait, I wa<cut>nted to tell you";
            stage.engine.play(BarkScene.builder().then(stage.a, line(cut))
                    .then(BarkTurn.oneOf(BarkTurn.of(stage.a, line("And another thing")),
                            BarkTurn.of(stage.b, line("Not now!")).reaction(BarkReaction.cutIn())))
                    .build());
            stage.checkLater(120, () -> {
                helper.assertTrue(stage.sent("And another thing").isEmpty() && stage.sent("Not now!").size() == 1,
                        "the seed picks B's cut in, got " + stage.transport.got(stage.reader));
                helper.assertTrue(flags(stage.show(cut)).equals(Optional.of(SceneCue.CUT_AT_MARKER)),
                        "A's bubble is told it is cut at its marker, got " + stage.show(cut).cue());
                long lands = stage.typingStart(cut) + ticksToMarker(cut);
                helper.assertTrue(stage.sent("Not now!").equals(List.of(lands)), "B is sent as A's typing reaches the marker, on tick "
                        + lands + ", got " + stage.sent("Not now!"));
            });
        });
    }
}
