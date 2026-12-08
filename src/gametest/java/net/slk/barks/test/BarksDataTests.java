package net.slk.barks.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.Scoreboard;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.Barks;
import net.slk.barks.api.StartedLine;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.BarksDataLoader;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.ConversationTemplate;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.EmotionFiles;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.Provenance;
import net.slk.barks.core.data.SceneTemplate;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.DefinitionsPayload;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.network.SpeakerPlace;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.server.ServerMarkup;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.fabric.BarksFabric;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Game tests of 0.12.0's data files: the test mod's own data pack (data/barks_test/barks) is loaded like any pack, and the
 * tests that change data write a world data pack and run {@code /reload}. Those run in an environment of their own, so a
 * reload never lands in the middle of another test (see {@link #RELOAD}).
 *
 * <p>Starting a file's scene or conversation by id fills its roles from the entities nearby, so each test that does has a
 * room of its own (see {@link #ROOM}). Those that use a command or {@code Barks} run on Barks' own engine (see {@link Live});
 * the others start files on an engine of their own, which records what each speaker sends (see {@link Stage}).
 */
public class BarksDataTests {
    /** The environment of tests that reload: tests of one environment run together, and apart from the others. */
    private static final String RELOAD = "barks_test:reload";
    private static final Identifier STERN = Identifier.fromNamespaceAndPath("barks_test", "stern");
    private static final Identifier LOW = Identifier.fromNamespaceAndPath("barks_test", "low");

    @GameTest
    public void testPackEmotionsAndVoicesLoad(GameTestHelper helper) {
        Optional<BarkEmotion> stern = BarkEmotions.get(STERN);
        helper.assertTrue(stern.isPresent(), "barks_test:stern is defined by the test data pack");
        helper.assertTrue(stern.get().edge().equals(BarkEdge.spiky()), "its edge is spiky, got " + stern.get().edge());
        helper.assertTrue(stern.get().textMotion().equals(BarkTextMotion.shake()), "its text shakes, got " + stern.get().textMotion());
        helper.assertTrue(stern.get().voicePitchMultiplier() == 0.8f, "its voice pitch is 0.8, got " + stern.get().voicePitchMultiplier());
        Optional<BarkVoice> low = BarkVoices.get(LOW);
        helper.assertTrue(low.isPresent(), "barks_test:low is defined by the test data pack");
        helper.assertTrue(low.get().pitch() == 0.6f, "its pitch is 0.6, got " + low.get().pitch());
        helper.assertTrue(Barks.dataProblems().stream().noneMatch(p -> p.contains("barks_test")),
                "the test pack has no problems, got " + Barks.dataProblems());
        helper.succeed();
    }

    /**
     * Barks.dataProblems() gives the most recent load's problems, as an unmodifiable list; with a load of a broken file made
     * current, that file's problem, which starts with its path. The broken load is made current, and the loaded definitions
     * put back, on one tick of the server thread, which no other test's step or reload can come between, and among the tests
     * that reload.
     */
    @GameTest(environment = RELOAD)
    public void dataProblemsAreTheLoadsProblems(GameTestHelper helper) {
        List<String> problems = Barks.dataProblems();
        helper.assertTrue(problems.equals(Definitions.current().problems()), "they are the current definitions' problems, got " + problems
                + " and " + Definitions.current().problems());
        boolean refused = false;
        try {
            problems.add("data/barks_test/barks/emotions/added.json (pack \"barks_test\"): added");
        } catch (UnsupportedOperationException e) {
            refused = true;
        }
        helper.assertTrue(refused, "the list can't be changed");

        Identifier id = Identifier.fromNamespaceAndPath("barks_test", "data_problem");
        String path = "data/barks_test/barks/emotions/data_problem.json";
        BarksData broken = BarksDataLoader.load(List.of(new DataFile(DataFile.EMOTION, id, "barks_test", path,
                JsonParser.parseString("{\"arrival\": \"zoom\"}"))), JavaRegistrations.NONE, helper.getLevel().getServer().reloadableRegistries().lookup());
        BarksData loaded = Definitions.current();
        List<String> withBroken;
        Definitions.set(broken);
        try {
            withBroken = Barks.dataProblems();
        } finally {
            Definitions.set(loaded);
        }
        helper.assertTrue(withBroken.equals(broken.problems()), "with the broken load current, they are its problems, got " + withBroken);
        helper.assertTrue(withBroken.size() == 1 && withBroken.getFirst().startsWith(path + " (pack \"barks_test\"): ")
                && withBroken.getFirst().contains("zoom"), "one, starting with the broken file's path and pack, got " + withBroken);
        helper.assertTrue(Barks.dataProblems().equals(loaded.problems()), "and once the loaded definitions are back, theirs, got "
                + Barks.dataProblems());
        helper.succeed();
    }

    @GameTest(maxTicks = 120)
    public void aLineWithAFileEmotionIsTimedByIt(GameTestHelper helper) {
        BarkEmotion stern = BarkEmotions.get(STERN).orElseThrow();
        int opening = BarkTiming.openingTicks(stern.arrival());
        helper.assertTrue(opening > 0, "stern's arrival opens before typing, got " + opening);
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        // "Hello" types in 3 ticks and holds 40, and a neutral line takes 43 in all (lineFinishesAfterItsTurn): stern adds its opening.
        BarkHandle handle = Barks.say(villager, Bark.of(Component.literal("Hello")).emotion(STERN));
        helper.runAfterDelay(43 + 3, () -> helper.assertTrue(!handle.isDone(),
                "a neutral line would be over by now, but stern opens for " + opening + " ticks first, got " + handle.outcome()));
        helper.runAfterDelay(43 + opening + 6, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                    "the line finished after its opening, got " + handle.outcome());
            helper.succeed();
        });
    }

    @GameTest
    public void infoSaysWhereItCameFrom(GameTestHelper helper) {
        Provenance from = Definitions.current().provenance(DataFile.EMOTION, STERN).orElseThrow();
        List<String> said = run(helper, "bark info emotion barks_test:stern");
        String all = String.join("\n", said);
        helper.assertTrue(all.contains(from.packId()), "the answer names the pack " + from.packId() + ", got " + all);
        helper.assertTrue(all.contains("data/barks_test/barks/emotions/stern.json"), "the answer names the file, got " + all);

        String java = String.join("\n", run(helper, "bark info emotion barks:happy"));
        helper.assertTrue(java.contains("Java"), "a built-in emotion says it was registered in Java, got " + java);
        helper.succeed();
    }

    private static final String GREET = "barks_test.dojo.greet";

    /** Says a line with the key as a Java line, and gives the bark the BeforeSay listeners saw. */
    private static Bark seenFor(GameTestHelper helper, Bark.Builder line) {
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        List<Bark> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        BarkEvents.Registration registration = BarkEvents.registerBeforeSay((speaker, bark) -> {
            seen.add(bark);
            return bark;
        });
        try {
            Barks.say(villager, line);
        } finally {
            registration.unregister();
        }
        helper.assertTrue(seen.size() == 1, "one line was said, got " + seen);
        return seen.getFirst();
    }

    @GameTest
    public void aJavaLineWithTheKeyPicksUpItsSettings(GameTestHelper helper) {
        Bark seen = seenFor(helper, Bark.of(Component.translatable(GREET)));
        helper.assertTrue(seen.emotion().equals(STERN), "the file's emotion, got " + seen.emotion());
        helper.assertTrue(seen.voice().equals(Optional.of(LOW)), "the file's voice, got " + seen.voice());
        helper.assertTrue(seen.shape() == BarkShape.SHOUT, "the file's shape, got " + seen.shape());
        helper.succeed();
    }

    @GameTest
    public void aLinesOwnEmotionWins(GameTestHelper helper) {
        Bark seen = seenFor(helper, Bark.of(Component.translatable(GREET)).emotion(BarkEmotions.SAD));
        helper.assertTrue(seen.emotion().equals(BarkEmotions.SAD.id()), "its own emotion stays, got " + seen.emotion());
        helper.assertTrue(seen.voice().equals(Optional.of(LOW)), "and it takes the file's voice, got " + seen.voice());
        helper.succeed();
    }

    @GameTest
    public void aLineWithoutTheKeyIsUntouched(GameTestHelper helper) {
        Bark seen = seenFor(helper, Bark.of(Component.translatable("barks_test.dojo.nothing")));
        helper.assertTrue(seen.emotion().equals(BarkEmotions.NEUTRAL.id()) && seen.voice().isEmpty() && seen.shape() == BarkShape.SPEECH,
                "no settings added, got " + seen);
        Bark literal = seenFor(helper, Bark.of(Component.literal(GREET)));
        helper.assertTrue(literal.emotion().equals(BarkEmotions.NEUTRAL.id()), "literal text with the key's letters is not the key, got " + literal);
        helper.succeed();
    }

    @GameTest
    public void aSceneLineWithTheKeyPicksUpItsSettings(GameTestHelper helper) {
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        List<Bark> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        BarkEvents.Registration registration = BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (speaker.equals(BarkSpeaker.of(villager))) {
                seen.add(bark);
            }
            return bark;
        });
        try {
            Barks.play(BarkScene.builder().then(villager, Bark.of(Component.translatable(GREET)).build()).build());
        } finally {
            helper.runAfterDelay(2, registration::unregister);
        }
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(seen.size() == 1, "the scene's line was said, got " + seen);
            Bark bark = seen.getFirst();
            helper.assertTrue(bark.emotion().equals(STERN) && bark.voice().equals(Optional.of(LOW)) && bark.shape() == BarkShape.SHOUT,
                    "it has the file's settings, got " + bark);
            helper.succeed();
        });
    }

    @GameTest
    public void beforeSaySeesTheFilledBark(GameTestHelper helper) {
        // seenFor registers the listener, so what it returns is what the listener saw.
        Bark seen = seenFor(helper, Bark.of(Component.translatable(GREET)));
        helper.assertTrue(seen.emotion().equals(STERN), "the listener sees the file's emotion, got " + seen);
        helper.succeed();
    }

    @GameTest
    public void infoSaysWhereALineCameFrom(GameTestHelper helper) {
        String all = String.join("\n", run(helper, "bark info line " + GREET));
        helper.assertTrue(all.contains("data/barks_test/barks/lines/dojo.json"), "the answer names the file, got " + all);
        helper.assertTrue(run(helper, "bark info line barks_test.nope").stream().noneMatch(m -> m.contains("dojo.json")), "an unknown key has no file");
        helper.succeed();
    }

    @GameTest
    public void infoSaysWhereAConversationCameFrom(GameTestHelper helper) {
        Identifier dojo = Identifier.fromNamespaceAndPath("barks_test", "dojo");
        Optional<String> start = Definitions.current().conversation(dojo).map(conversation -> conversation.start().getFirst().moment());
        helper.assertTrue(start.equals(Optional.of("greet")), "the test pack's dojo loads, starting at greet, got " + start);
        String all = String.join("\n", run(helper, "bark info conversation barks_test:dojo"));
        helper.assertTrue(all.contains("data/barks_test/barks/conversations/dojo.json"), "the answer names the file, got " + all);
        String none = String.join("\n", run(helper, "bark info scene barks_test:nope"));
        helper.assertTrue(none.contains("barks_test:nope") && !none.contains(".json"), "an unknown scene has no file, got " + none);
        helper.succeed();
    }

    /** Runs a command as the server, and gives the lines it answered with. */
    static List<String> run(GameTestHelper helper, String command) {
        MinecraftServer server = helper.getLevel().getServer();
        List<String> said = new ArrayList<>();
        CommandSource capture = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                said.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = server.createCommandSourceStack().withSource(capture).withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(1, 2, 1)));
        server.getCommands().performPrefixedCommand(source, command);
        return said;
    }

    /** A mock player that keeps the system messages it is sent, and the definitions and replies payloads. */
    private static final class Listener extends ServerPlayer {
        final List<String> messages = new ArrayList<>();
        /** The system messages, whole, as chat lines and chat replies are sent. */
        final List<Component> chats = new ArrayList<>();
        final List<DefinitionsPayload> definitions = new ArrayList<>();
        final List<ShowRepliesPayload> replies = new ArrayList<>();
        EmbeddedChannel channel;

        /** Every definitions payload the player was sent so far, in order. */
        List<DefinitionsPayload> definitions() {
            drain();
            return definitions;
        }

        /** Every set of replies the player was sent to show under bubbles so far, in order. */
        List<ShowRepliesPayload> replies() {
            drain();
            return replies;
        }

        private void drain() {
            Object out;
            while ((out = channel.readOutbound()) != null) {
                collect(out);
            }
        }

        private void collect(Object out) {
            if (out instanceof ClientboundCustomPayloadPacket packet && packet.payload() instanceof DefinitionsPayload payload) {
                definitions.add(payload);
            } else if (out instanceof ClientboundCustomPayloadPacket packet && packet.payload() instanceof ShowRepliesPayload payload) {
                replies.add(payload);
            } else if (out instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    collect(sub);
                }
            }
        }

        Listener(MinecraftServer server, GameTestHelper helper, CommonListenerCookie cookie) {
            super(server, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
        }

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message.getString());
            chats.add(message);
        }
    }

    private static Listener join(GameTestHelper helper, String name) {
        return join(helper, name, BarksProtocol.NONE);
    }

    /** Joins a mock player whose client answered the handshake with this protocol, as the real join sees it. */
    private static Listener join(GameTestHelper helper, String name, int protocol) {
        MinecraftServer server = helper.getLevel().getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        Listener player = new Listener(server, helper, cookie);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        player.channel = new EmbeddedChannel(connection);
        BarksFabric.protocols().answered(connection, protocol);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.messages.clear();
        return player;
    }

    private static void leave(GameTestHelper helper, Listener player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static boolean hasId(List<String> definitions, String id) {
        return definitions.stream().anyMatch(json -> json.contains("\"id\":\"" + id + "\""));
    }

    static void writePack(MinecraftServer server, String name, String description, String path, String json) throws IOException {
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(name);
        // A test that fails or times out never reaches its own clean-up, and a leftover pack would change later runs' reloads:
        // the JVM removes it on the way out whatever happened.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> removeQuietly(pack)));
        Path file = pack.resolve(path);
        Files.createDirectories(file.getParent());
        int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA).major();
        Files.writeString(pack.resolve("pack.mcmeta"),
                "{\"pack\": {\"description\": \"" + description + "\", \"min_format\": " + format + ", \"max_format\": " + format + "}}");
        Files.writeString(file, json);
    }

    /**
     * Makes sure a test's pack goes even if the test fails: a failure in the setup removes it at once, and a wait that times
     * out (assertions in {@code succeedWhen} only fail that way) removes it just before. Both reload so no later test sees it.
     */
    static void cleanUpIfFailed(GameTestHelper helper, String name, int maxTicks, Runnable setup) {
        MinecraftServer server = helper.getLevel().getServer();
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(name);
        helper.runAfterDelay(maxTicks - 2, () -> {
            if (Files.exists(pack)) {
                deletePack(server, name);
                run(helper, "reload");
            }
        });
        try {
            setup.run();
        } catch (RuntimeException e) {
            deletePack(server, name);
            run(helper, "reload");
            throw e;
        }
    }

    static void deletePack(MinecraftServer server, String name) {
        removeQuietly(server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(name));
    }

    private static void removeQuietly(Path pack) {
        if (!Files.exists(pack)) {
            return;
        }
        try (Stream<Path> files = Files.walk(pack)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @GameTest
    public void joiningPlayersGetTheDefinitions(GameTestHelper helper) {
        Listener seven = join(helper, "test-seven", BarksProtocol.SEVENTH);
        Listener six = join(helper, "test-six", BarksProtocol.SIXTH);
        List<DefinitionsPayload> got = seven.definitions();
        helper.assertTrue(got.size() == 1, "a protocol 7 player gets one payload, got " + got.size());
        helper.assertTrue(hasId(got.getFirst().emotions(), "barks_test:stern"), "it holds barks_test:stern, got " + got.getFirst().emotions());
        helper.assertTrue(hasId(got.getFirst().voices(), "barks_test:low"), "it holds barks_test:low, got " + got.getFirst().voices());
        helper.assertTrue(six.definitions().isEmpty(), "a protocol 6 player gets none, got " + six.definitions());
        leave(helper, seven);
        leave(helper, six);
        helper.succeed();
    }

    @GameTest
    public void aServerOnlyJavaEmotionIsSent(GameTestHelper helper) {
        DefinitionsPayload sent = Definitions.toSend();
        helper.assertTrue(hasId(sent.emotions(), "barks_test:server_only"), "the Java-only emotion is sent, got " + sent.emotions());
        helper.assertTrue(!hasId(sent.emotions(), "barks:happy"), "a built-in no file overrides is not sent, got " + sent.emotions());
        helper.assertTrue(sent.emotions().stream().noneMatch(json -> json.contains("\"id\":\"barks:")),
                "no built-in is sent without an override, got " + sent.emotions());
        helper.succeed();
    }

    /**
     * Emotions with mods' moves: a protocol 9 player is sent each as it is, and a protocol 8 player, whose Barks knows no
     * mods' moves, each with its fallbacks in their place, so none of the emotions it is sent has a mod's move. That covers
     * {@code barks_test:crackling}, from Java, which reaches it as a plain spiky edge, and {@code barks_test:effects}, from
     * the test pack, which reaches it with its three fallbacks. The hello every Barks player is offered names the effects
     * with their kinds and timing in its effects field, which only a protocol 9 reader reads.
     */
    @GameTest
    public void anOlderPlayerGetsModsMovesAsTheirFallbacks(GameTestHelper helper) {
        Listener nine = join(helper, "test-effects-nine", BarksProtocol.NINTH);
        Listener eight = join(helper, "test-effects-eight", BarksProtocol.EIGHTH);
        for (Identifier id : List.of(BarksTestContent.CRACKLING, BarksTestContent.EFFECTS)) {
            BarkEmotion emotion = BarkEmotions.get(id).orElseThrow();
            helper.assertTrue(!emotion.equals(emotion.withFallbacks()), id + " has mods' moves on the server, got " + emotion);
            BarkEmotion newer = sent(helper, nine, id);
            helper.assertTrue(newer.equals(emotion), "a protocol 9 player gets " + id + " with its mods' moves, got " + newer);
            BarkEmotion older = sent(helper, eight, id);
            helper.assertTrue(older.equals(emotion.withFallbacks()),
                    "a protocol 8 player gets " + id + " with its fallbacks in their place, got " + older);
        }
        BarkEmotion crackling = sent(helper, eight, BarksTestContent.CRACKLING);
        helper.assertTrue(crackling.edge().equals(BarkEdge.spiky()) && crackling.custom(BarkEffect.Kind.EDGE).isEmpty(),
                "a protocol 8 player gets crackling as a plain spiky edge, got " + crackling);
        List<BarkEmotion> withMoves = eight.definitions().getLast().emotions().stream().map(BarksDataTests::read)
                .filter(emotion -> !emotion.equals(emotion.withFallbacks())).toList();
        helper.assertTrue(withMoves.isEmpty(), "no emotion a protocol 8 player gets has a mod's move, got " + withMoves);

        ServerHelloPayload hello = ServerMarkup.hello("test", false);
        Map<String, EffectTiming> named = hello.effects();
        helper.assertTrue(new EffectTiming(BarkEffect.Kind.ARRIVAL, 16, true, 1f).equals(named.get(BarksTestContent.STATIC.toString()))
                        && new EffectTiming(BarkEffect.Kind.EDGE, 0, false, 1f).equals(named.get(BarksTestContent.CRACKLE.toString()))
                        && new EffectTiming(BarkEffect.Kind.TAG, 0, false, 1f).equals(named.get(BarksTestContent.JITTER.toString())),
                "the hello names the effects with their kinds and timing, got " + named);
        helper.assertTrue(hello.tags().contains(BarksTestContent.JITTER.toString()) && hello.tags().contains(BarksTestContent.GLOW.toString())
                        && !hello.modTags().containsKey(BarksTestContent.JITTER.toString()),
                "the tag effects join the hello's tags, which a client before 0.16 drops, and not its mod tags, got " + hello.tags());
        leave(helper, nine);
        leave(helper, eight);
        helper.succeed();
    }

    /** The emotion a player was last sent under an id, read back as its client reads it. */
    private static BarkEmotion sent(GameTestHelper helper, Listener player, Identifier id) {
        List<DefinitionsPayload> got = player.definitions();
        helper.assertTrue(!got.isEmpty(), "the player was sent the definitions");
        return got.getLast().emotions().stream().filter(json -> hasId(List.of(json), id.toString())).findFirst()
                .map(BarksDataTests::read)
                .orElseThrow(() -> new AssertionError("the player was sent no " + id + ", got " + got.getLast().emotions()));
    }

    /** An emotion as a definitions payload holds it, its file's JSON with an id, read as a client reads it. */
    private static BarkEmotion read(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        Identifier id = Identifier.parse(object.remove("id").getAsString());
        return EmotionFiles.codec(id).parse(JsonOps.INSTANCE, object).getOrThrow();
    }

    private static final String MARKER = "barks_test_marker";

    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void aReloadSendsThemAgain(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        // A pack only this test writes, so a payload that holds its emotion can only come from this test's own reload.
        writePack(server, MARKER, "a marker emotion", "data/barks_test/barks/emotions/marker.json", "{\"edge\": \"puffy\"}");
        Listener seven = join(helper, "test-reload-seven", BarksProtocol.SEVENTH);
        Listener six = join(helper, "test-reload-six", BarksProtocol.SIXTH);
        cleanUpIfFailed(helper, MARKER, 1200, () -> {
            helper.assertTrue(seven.definitions().size() == 1, "one payload on joining, got " + seven.definitions().size());
            helper.assertTrue(!hasId(seven.definitions().getLast().emotions(), "barks_test:marker"), "the marker is not defined yet");
            run(helper, "reload");
        });
        AtomicBoolean cleaning = new AtomicBoolean();
        helper.succeedWhen(() -> {
            List<DefinitionsPayload> got = seven.definitions();
            helper.assertTrue(six.definitions().isEmpty(), "a protocol 6 player is still sent none, got " + six.definitions());
            if (cleaning.get()) {
                helper.assertTrue(!hasId(got.getLast().emotions(), "barks_test:marker"), "the clean-up reload has not finished");
                leave(helper, seven);
                leave(helper, six);
                return;
            }
            helper.assertTrue(hasId(got.getLast().emotions(), "barks_test:marker"),
                    "the reload has not sent the marker emotion, got " + got.getLast().emotions());
            deletePack(server, MARKER);
            cleaning.set(true);
            run(helper, "reload");
            helper.assertTrue(false, "the clean-up reload has not finished");
        });
    }

    private static final String HAPPY = "barks_test_happy";

    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void anOverriddenBuiltInIsSent(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(!hasId(Definitions.toSend().emotions(), "barks:happy"), "without a file, no built-in is sent");
        writePack(server, HAPPY, "a happier emotion", "data/barks/barks/emotions/happy.json", "{\"edge\": \"spiky\"}");
        Listener current = join(helper, "test-happy-current", BarksProtocol.CURRENT);
        cleanUpIfFailed(helper, HAPPY, 1200, () -> {
            current.definitions();
            run(helper, "reload");
        });
        AtomicBoolean cleaning = new AtomicBoolean();
        helper.succeedWhen(() -> {
            List<DefinitionsPayload> got = current.definitions();
            if (cleaning.get()) {
                helper.assertTrue(!hasId(got.getLast().emotions(), "barks:happy"), "the clean-up reload has not finished: the built-in goes again with its file");
                helper.assertTrue(!hasId(Definitions.toSend().emotions(), "barks:happy"), "and is not sent again");
                leave(helper, current);
                return;
            }
            helper.assertTrue(got.size() >= 2 && hasId(got.getLast().emotions(), "barks:happy"),
                    "the reload has not finished, or the overridden built-in is not sent, got " + got.getLast().emotions());
            helper.assertTrue(Definitions.current().overrides().stream().anyMatch(line -> line.contains("barks:happy") && line.contains(HAPPY)),
                    "the override is told, naming the pack, got " + Definitions.current().overrides());
            deletePack(server, HAPPY);
            cleaning.set(true);
            run(helper, "reload");
            helper.assertTrue(false, "the clean-up reload has not finished");
        });
    }

    private static final String RESOURCE_SOUND = "barks_test_resource_sound";
    private static final Identifier RESOURCE_ECHO = Identifier.fromNamespaceAndPath("barks_test", "resource_echo");
    private static final Identifier ONLY_IN_A_RESOURCE_PACK = Identifier.fromNamespaceAndPath("barks_test", "only_in_a_resource_pack");

    /**
     * Ruling R16: a voice may name a sound the server doesn't know, as a resource pack's sounds.json can define one for players.
     * It loads, nothing calls it a problem, and the reload logs a note about it, once.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void aVoiceMayNameASoundOnlyAResourcePackHas(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(!BuiltInRegistries.SOUND_EVENT.containsKey(ONLY_IN_A_RESOURCE_PACK),
                "the server doesn't know the sound");
        FileLog log = FileLog.attach(helper, 1200, ONLY_IN_A_RESOURCE_PACK.toString());
        writePack(server, RESOURCE_SOUND, "a voice whose sound only a resource pack has", "data/barks_test/barks/voices/resource_echo.json",
                "{\"sound\": \"" + ONLY_IN_A_RESOURCE_PACK + "\", \"pitch\": 0.9}");
        cleanUpIfFailed(helper, RESOURCE_SOUND, 1200, () -> run(helper, "reload"));
        AtomicBoolean cleaning = new AtomicBoolean();
        helper.succeedWhen(() -> {
            if (cleaning.get()) {
                helper.assertTrue(BarkVoices.get(RESOURCE_ECHO).isEmpty(), "the clean-up reload has not finished");
                return;
            }
            Optional<BarkVoice> echo = BarkVoices.get(RESOURCE_ECHO);
            helper.assertTrue(echo.isPresent(), "the reload has not loaded the voice");
            helper.assertTrue(echo.get().sound().location().equals(ONLY_IN_A_RESOURCE_PACK) && echo.get().pitch() == 0.9f,
                    "it is the file's voice, got " + echo.get());
            helper.assertTrue(Definitions.current().problems().stream().noneMatch(p -> p.contains(ONLY_IN_A_RESOURCE_PACK.toString())),
                    "it is no problem, got " + Definitions.current().problems());
            log.detach();
            String note = "data/barks_test/barks/voices/resource_echo.json (pack \"file/" + RESOURCE_SOUND + "\"): sound: the server doesn't "
                    + "know the sound " + ONLY_IN_A_RESOURCE_PACK + ", so players hear this voice only if a resource pack defines it";
            helper.assertTrue(!log.lines.isEmpty() && log.lines.stream().allMatch(note::equals), "the reload logs the note, got " + log.lines);
            // Other tests here reload too: one line for each reload at most.
            Set<BarksData> under = Collections.newSetFromMap(new IdentityHashMap<>());
            under.addAll(log.under);
            helper.assertTrue(under.size() == log.lines.size(), "it is logged once per reload, got " + log.lines);
            deletePack(server, RESOURCE_SOUND);
            cleaning.set(true);
            run(helper, "reload");
            helper.assertTrue(false, "the clean-up reload has not finished");
        });
    }

    private static final String BROKEN = "barks_test_broken";

    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void operatorsAreToldAboutProblemsAfterReload(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(BROKEN);
        writePack(server, BROKEN, "a broken emotion", "data/barks_test/barks/emotions/broken.json", "{\"arrival\": \"zoom\"}");
        // And a file that isn't JSON, which the reload listener can't read, so both kinds of problem line are seen.
        writePack(server, BROKEN, "a broken emotion", "data/barks_test/barks/voices/unreadable.json", "{\"sound\": ");

        Listener op = join(helper, "test-op");
        Listener plain = join(helper, "test-plain");
        cleanUpIfFailed(helper, BROKEN, 1200, () -> {
            server.getPlayerList().op(op.nameAndId(), Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            helper.assertTrue(op.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER), "the operator is an operator");
            helper.assertTrue(!plain.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER), "the other is not");
            helper.assertTrue(server.getPlayerList().getPlayers().contains(op), "the operator is online");
            run(helper, "reload");
        });
        AtomicBoolean cleaning = new AtomicBoolean();
        helper.succeedWhen(() -> {
            if (cleaning.get()) {
                helper.assertTrue(Definitions.current().problems().isEmpty(), "the clean-up reload has not finished");
                return;
            }
            helper.assertTrue(!Definitions.current().problems().isEmpty(), "the reload has not finished");
            helper.assertTrue(op.messages.size() >= 3, "the operator is told, got " + op.messages);
            helper.assertTrue(op.messages.getFirst().equals("Barks: 2 data file problem(s)"), "the summary comes first, got " + op.messages);
            // Each line names the file and its pack, which is a world data pack's folder under file/.
            helper.assertTrue(op.messages.get(1).startsWith("data/barks_test/barks/voices/unreadable.json (pack \"file/" + BROKEN + "\"): can't read it: "),
                    "then the file that can't be read, got " + op.messages);
            helper.assertTrue(op.messages.get(2).startsWith("data/barks_test/barks/emotions/broken.json (pack \"file/" + BROKEN + "\"): ")
                    && op.messages.get(2).contains("zoom"), "then the broken emotion, got " + op.messages);
            helper.assertTrue(plain.messages.isEmpty(), "a player who isn't an operator is told nothing, got " + plain.messages);
            // Cleaning up is part of the test: the pack goes, and a reload drops it again.
            server.getPlayerList().deop(op.nameAndId());
            server.getPlayerList().remove(op);
            server.getPlayerList().remove(plain);
            try (Stream<Path> files = Files.walk(pack)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            cleaning.set(true);
            run(helper, "reload");
            helper.assertTrue(false, "the clean-up reload has not finished");
        });
    }

    // Starting a file's scene or conversation: its roles filled, by command and from Java.

    private static final Identifier DOJO = Identifier.fromNamespaceAndPath("barks_test", "dojo");
    private static final Identifier NOPE = Identifier.fromNamespaceAndPath("barks_test", "nope");
    private static final String DOJO_GREET = "You've returned. Ready for your test?";
    private static final String DOJO_EXPLAIN = "Three strikes. No blocking.";
    private static final List<String> DOJO_REPLIES = List.of("I'm ready.", "What's the test?", "Not yet.");
    /**
     * The room around each test that fills roles by tag, in blocks. Tests run side by side, so this keeps each such test's
     * tagged entities beyond the search distance (16) of every other's.
     */
    private static final int ROOM = 16;

    /** Each test's watcher of its own entities' lines, on any engine, by the entity's UUID: see {@link Said#watch}. */
    private static final Map<UUID, Consumer<StartedLine>> WATCHERS = new ConcurrentHashMap<>();

    // Registered once for the whole run, as listeners are global: each line goes to the watcher of its speaker, if a test
    // watches it, so no other test sees it.
    static {
        BarkEvents.registerStarted(line -> line.speaker().entity().map(entity -> WATCHERS.get(entity.getUUID()))
                .ifPresent(watcher -> watcher.accept(line)));
    }

    /** The lines the entities a test watches started, as "name: text", in order. */
    private static final class Said {
        final List<String> lines = new CopyOnWriteArrayList<>();
        private final List<UUID> watched = new ArrayList<>();

        void watch(Entity entity, String name) {
            WATCHERS.put(entity.getUUID(), line -> lines.add(name + ": " + line.bark().text().getString()));
            watched.add(entity.getUUID());
        }

        long count(String line) {
            return lines.stream().filter(line::equals).count();
        }

        void stop() {
            watched.forEach(WATCHERS::remove);
        }
    }

    /** Spawns a mob with no will and no gravity, so it stays where it is put in the test's room, with these tags. */
    private static <E extends Mob> E spawnStill(GameTestHelper helper, EntityType<E> type, int x, int z, String... tags) {
        E mob = helper.spawnWithNoFreeWill(type, x, 2, z);
        mob.setNoGravity(true);
        for (String tag : tags) {
            mob.addTag(tag);
        }
        return mob;
    }

    /** Barks' own engine, which the commands and {@code Barks} start files on. */
    private static BarkEngine engine() {
        return (BarkEngine) BarkServices.get();
    }

    private static void assertRefused(GameTestHelper helper, BarkStart<?> start, String problem) {
        helper.assertTrue(!start.started() && start.handle().isEmpty(), "nothing starts, got " + start);
        String got = start.problem().map(Component::getString).orElse("(none)");
        helper.assertTrue(got.equals(problem), "the problem is \"" + problem + "\", got \"" + got + "\"");
    }

    /**
     * Loads a conversation file a test writes, as the loader does, so it is checked as any file is: against the server's
     * registries, as a reload reads files, so an inline predicate can name a block.
     */
    private static ConversationTemplate conversationFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = conversationData(helper, id, json);
        helper.assertTrue(data.problems().isEmpty(), "the test's conversation loads, got " + data.problems());
        return data.conversation(id).orElseThrow();
    }

    /** Loads a conversation file a test writes, as {@link #conversationFile} does, and gives all the load gave, problems too. */
    private static BarksData conversationData(GameTestHelper helper, Identifier id, String json) {
        return BarksDataLoader.load(List.of(new DataFile(DataFile.CONVERSATION, id, "barks_test",
                "data/barks_test/barks/conversations/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
    }

    /** Loads a scene file a test writes, as the loader does. */
    private static SceneTemplate sceneFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.SCENE, id, "barks_test",
                "data/barks_test/barks/scenes/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.problems().isEmpty(), "the test's scene loads, got " + data.problems());
        return data.scene(id).orElseThrow();
    }

    private static Bark plain(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /**
     * A test's own engine, for starting files and seeing what each speaker is sent: P, a reader on this build's protocol who
     * tracks every speaker, stands at (1.5, 2, 1.5). Its mobs stay where they are put, and go as it ends.
     */
    private static final class Stage {
        final GameTestHelper helper;
        final MinecraftServer server;
        final RecordingTransport transport = new RecordingTransport();
        final BarkEngine engine;
        final ServerPlayer p;
        private final List<Entity> mobs = new ArrayList<>();
        private final List<Runnable> actions = new CopyOnWriteArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.engine = new BarkEngine(transport, ServerConfig::new);
            engine.open(server);
            this.p = transport.player(helper, 1.5, 2, 1.5, true, true);
            helper.onEachTick(() -> {
                actions.forEach(Runnable::run);
                engine.tick(server);
            });
        }

        <E extends Mob> E spawn(EntityType<E> type, int x, int z, String... tags) {
            E mob = spawnStill(helper, type, x, z, tags);
            mobs.add(mob);
            return mob;
        }

        Villager sensei(int x, int z) {
            return spawn(EntityTypes.VILLAGER, x, z, "dojo_sensei");
        }

        Villager student(int x, int z) {
            return spawn(EntityTypes.VILLAGER, x, z, "dojo_student");
        }

        BarkStart<BarkConversationHandle> talk(Map<String, BarkSpeaker> named) {
            return FileStarts.talk(engine, DOJO, p, named);
        }

        /** The texts of the bubbles P was sent from this entity, in order. */
        List<String> shownFrom(Entity speaker) {
            return transport.shows(p).stream().filter(show -> show.entityId() == speaker.getId()).map(show -> show.text().getString()).toList();
        }

        /** The first bubble of this text P was sent. */
        ShowBarkPayload show(String text) {
            List<ShowBarkPayload> shows = transport.shows(p).stream().filter(show -> show.text().getString().equals(text)).toList();
            helper.assertTrue(!shows.isEmpty(), "P was sent \"" + text + "\", got " + transport.got(p));
            return shows.getFirst();
        }

        /** Picks a reply of the latest set P was sent, as a hit does. */
        PickResult pick(int index) {
            List<ShowRepliesPayload> sets = transport.replies(p);
            helper.assertTrue(!sets.isEmpty(), "P was sent replies, got " + transport.got(p));
            return engine.pickReply(p, sets.getLast().setId(), index, false);
        }

        /** Runs the action once, before the engine's pass, on the first tick the condition holds. */
        void once(BooleanSupplier when, Runnable action) {
            boolean[] done = {false};
            actions.add(() -> {
                if (!done[0] && when.getAsBoolean()) {
                    done[0] = true;
                    action.run();
                }
            });
        }

        /** Runs the test's setup. If it fails, the stage ends at once. */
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
            helper.runAfterDelay(delay, () -> {
                try {
                    checks.run();
                } finally {
                    end();
                }
                helper.succeed();
            });
        }

        void end() {
            actions.clear();
            engine.clear();
            transport.removePlayers(helper);
            mobs.forEach(Entity::discard);
        }
    }

    /**
     * A test on Barks' own engine, which the commands start files on: P is a mock player on this build's protocol, named for
     * the test, at (1.5, 2, 1.5). The lines of its mobs are watched. As it ends, it stops its mobs, which ends their scenes,
     * takes them away and takes P out of the game.
     */
    private static final class Live {
        final GameTestHelper helper;
        final Listener p;
        final Said said = new Said();
        private final List<Entity> mobs = new ArrayList<>();
        private boolean ended;

        Live(GameTestHelper helper, String name) {
            this.helper = helper;
            this.p = join(helper, name, BarksProtocol.CURRENT);
            p.snapTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        }

        <E extends Mob> E spawn(String name, EntityType<E> type, int x, int z, String... tags) {
            E mob = spawnStill(helper, type, x, z, tags);
            mobs.add(mob);
            said.watch(mob, name);
            return mob;
        }

        List<String> run(String command) {
            return BarksDataTests.run(helper, command);
        }

        /** Whether P was shown these replies, under a bubble or in chat. */
        boolean shown(List<String> replies) {
            boolean bubble = p.replies().stream()
                    .anyMatch(set -> set.replies().stream().map(entry -> entry.text().getString()).toList().equals(replies));
            String chat = replies.stream().map(reply -> "[" + reply + "]").collect(Collectors.joining(" "));
            return bubble || p.messages.contains(chat);
        }

        /**
         * Picks the reply with this text from the sets P was shown, under a bubble or in chat, latest first, as a hit or a click
         * does: only the set still open takes it.
         */
        PickResult pick(String text) {
            PickResult result = PickResult.CLOSED;
            List<ShowRepliesPayload> sets = p.replies();
            for (ShowRepliesPayload set : sets.reversed()) {
                for (int index = 0; index < set.replies().size(); index++) {
                    if (set.replies().get(index).text().getString().equals(text)) {
                        result = engine().pickReply(p, set.setId(), index, false);
                        if (result == PickResult.ACCEPTED) {
                            return result;
                        }
                    }
                }
            }
            for (Component chat : List.copyOf(p.chats).reversed()) {
                for (Component part : chat.getSiblings()) {
                    if (part.getString().equals("[" + text + "]") && part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand click) {
                        String[] words = click.command().split(" "); // "/bark reply <set> <index>"
                        result = engine().pickReply(p, Integer.parseInt(words[2]), Integer.parseInt(words[3]), true);
                        if (result == PickResult.ACCEPTED) {
                            return result;
                        }
                    }
                }
            }
            return result;
        }

        void setup(Runnable setup) {
            try {
                setup.run();
            } catch (RuntimeException | Error e) {
                end();
                throw e;
            }
        }

        void checkLater(int delay, Runnable checks) {
            helper.runAfterDelay(delay, () -> {
                try {
                    checks.run();
                } finally {
                    end();
                }
                helper.succeed();
            });
        }

        void end() {
            if (ended) {
                return;
            }
            ended = true;
            mobs.forEach(Barks::stop);
            said.stop();
            leave(helper, p);
            mobs.forEach(Entity::discard);
        }
    }

    @GameTest(maxTicks = 200, padding = ROOM)
    public void aCommandStartsTheDojo(GameTestHelper helper) {
        Live live = new Live(helper, "test-dojo-p");
        live.setup(() -> {
            live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            List<String> answer = live.run("bark talk barks_test:dojo test-dojo-p");
            helper.assertTrue(answer.equals(List.of("Started barks_test:dojo for test-dojo-p")), "the command says it started, got " + answer);
            helper.assertTrue(live.said.lines.equals(List.of("sensei: " + DOJO_GREET)), "the tagged sensei says greet's line, got "
                    + live.said.lines);
        });
        live.checkLater(100, () -> helper.assertTrue(live.shown(DOJO_REPLIES), "then P is shown greet's replies, got " + live.p.messages
                + " and " + live.p.replies()));
    }

    @GameTest(padding = ROOM)
    public void rolesFillWithTheNearestMatch(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager near = stage.sensei(5, 1);
            Villager far = stage.sensei(10, 1);
            stage.student(1, 3);
            BarkStart<BarkConversationHandle> start = stage.talk(Map.of());
            helper.assertTrue(start.started() && start.problem().isEmpty(), "it starts, got " + start);
            stage.checkLater(5, () -> {
                helper.assertTrue(stage.shownFrom(near).equals(List.of(DOJO_GREET)), "the sensei 4 blocks away says greet, got "
                        + stage.transport.got(stage.p));
                helper.assertTrue(stage.shownFrom(far).isEmpty(), "the one 9 blocks away says nothing, got " + stage.shownFrom(far));
            });
        });
    }

    @GameTest(padding = ROOM)
    public void aTypeAndATagMustBothMatch(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            Pig pig = stage.spawn(EntityTypes.PIG, 1, 3, "dojo_student");
            Villager untagged = stage.spawn(EntityTypes.VILLAGER, 2, 3);
            Villager student = stage.student(1, 7);
            BarkStart<BarkConversationHandle> start = stage.talk(Map.of());
            helper.assertTrue(start.started(), "it starts, got " + start);
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(student)).isPresent(), "the villager tagged dojo_student plays the student");
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(pig)).isEmpty(), "the pig with the tag, nearer, doesn't");
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(untagged)).isEmpty(), "nor does a villager without the tag, nearer still");

            start.handle().orElseThrow().cancel();
            student.discard();
            assertRefused(helper, stage.talk(Map.of()),
                    "No student for barks_test:dojo: nothing with tag dojo_student and type minecraft:villager within 16 blocks.");
            stage.checkLater(1, () -> {});
        });
    }

    @GameTest(padding = ROOM)
    public void outsideTheSearchDistanceNothingMatches(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(21, 1);
            stage.student(1, 3);
            assertRefused(helper, stage.talk(Map.of()), "No sensei for barks_test:dojo: nothing with tag dojo_sensei within 16 blocks.");
            Villager inside = stage.sensei(16, 1);
            BarkStart<BarkConversationHandle> start = stage.talk(Map.of());
            helper.assertTrue(start.started(), "a sensei 15 blocks away fills the role, got " + start);
            helper.assertTrue(stage.shownFrom(inside).equals(List.of(DOJO_GREET)), "and says greet, got " + stage.transport.got(stage.p));
            stage.checkLater(1, () -> {});
        });
    }

    /** Review Focus 1: a misspelled tag answers which role, its tag and the search distance, and starts nothing. */
    @GameTest(padding = ROOM)
    public void anUnfilledRoleSaysWhichAndWhy(GameTestHelper helper) {
        Live live = new Live(helper, "test-no-sensei");
        live.setup(() -> {
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            List<String> answer = live.run("bark talk barks_test:dojo test-no-sensei");
            helper.assertTrue(answer.equals(List.of("No sensei for barks_test:dojo: nothing with tag dojo_sensei within 16 blocks.")),
                    "the command says which role and why, got " + answer);
            helper.assertTrue(engine().scenes().conversationOf(live.p.getUUID()).isEmpty(), "nothing started");
        });
        live.checkLater(3, () -> helper.assertTrue(live.said.lines.isEmpty(), "nothing is said, got " + live.said.lines));
    }

    @GameTest(padding = ROOM)
    public void aBusyMatchIsPassedOver(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager nearest = stage.sensei(3, 1);
            Villager next = stage.sensei(6, 1);
            stage.student(1, 3);
            stage.engine.play(BarkScene.builder().then(nearest, plain("Hold on.")).waitHere("hold", 300).build());
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(nearest)).isPresent(), "the nearest sensei is in another scene");
            BarkStart<BarkConversationHandle> start = stage.talk(Map.of());
            helper.assertTrue(start.started(), "it starts, got " + start);
            helper.assertTrue(stage.shownFrom(next).equals(List.of(DOJO_GREET)), "the next free sensei says greet, got "
                    + stage.transport.got(stage.p));
            helper.assertTrue(stage.shownFrom(nearest).equals(List.of("Hold on.")), "the busy one doesn't, got " + stage.shownFrom(nearest));

            start.handle().orElseThrow().cancel();
            stage.engine.play(BarkScene.builder().then(next, plain("Me too.")).waitHere("hold", 300).build());
            assertRefused(helper, stage.talk(Map.of()), "Every sensei for barks_test:dojo within 16 blocks is already talking.");
            stage.checkLater(1, () -> {});
        });
    }

    @GameTest(padding = ROOM)
    public void aPlayerAlreadyTalkingIsRefused(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            Villager other = stage.sensei(1, 5);
            stage.student(1, 3);
            String already = stage.p.getName().getString() + " is already in a conversation.";
            BarkStart<BarkConversationHandle> first = stage.talk(Map.of());
            helper.assertTrue(first.started(), "the first starts, got " + first);
            assertRefused(helper, stage.talk(Map.of()), already);

            // A conversation built in Java counts too.
            first.handle().orElseThrow().cancel();
            stage.engine.talk(BarkConversation.builder("hi").moment(BarkMoment.builder("hi").then(other, plain("Hi.")).build()).build(), stage.p);
            assertRefused(helper, stage.talk(Map.of()), already);
            stage.checkLater(1, () -> {});
        });
    }

    /** Review Focus 2: a command block running /bark talk every tick starts one conversation, and none waits behind it. */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aCommandRunEveryTickStartsOneConversation(GameTestHelper helper) {
        Live live = new Live(helper, "test-every-tick");
        List<List<String>> answers = new CopyOnWriteArrayList<>();
        Villager[] sensei = new Villager[1];
        live.setup(() -> {
            sensei[0] = live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            helper.onEachTick(() -> {
                if (answers.size() < 40) {
                    answers.add(live.run("bark talk barks_test:dojo test-every-tick"));
                }
            });
        });
        helper.runAfterDelay(45, () -> live.setup(() -> {
            helper.assertTrue(answers.size() == 40, "the command ran 40 times, got " + answers.size());
            helper.assertTrue(answers.getFirst().equals(List.of("Started barks_test:dojo for test-every-tick")), "the first run starts it, got "
                    + answers.getFirst());
            List<String> already = List.of("test-every-tick is already in a conversation.");
            helper.assertTrue(answers.subList(1, 40).stream().allMatch(already::equals), "every later run says P is already talking, got " + answers);
            helper.assertTrue(live.said.count("sensei: " + DOJO_GREET) == 1, "greet was said once, got " + live.said.lines);
            helper.assertTrue(engine().scenes().conversationOf(live.p.getUUID()).isPresent(), "the engine holds P's one conversation");
            Barks.stop(sensei[0]);
            helper.assertTrue(engine().scenes().conversationOf(live.p.getUUID()).isEmpty(), "stopping the sensei ends it");
        }));
        live.checkLater(60, () -> helper.assertTrue(live.said.count("sensei: " + DOJO_GREET) == 1
                && engine().scenes().conversationOf(live.p.getUUID()).isEmpty(), "no conversation was queued behind it, got " + live.said.lines));
    }

    @GameTest(padding = ROOM)
    public void aSelectorNamesARoleExactly(GameTestHelper helper) {
        Live live = new Live(helper, "test-selector");
        live.setup(() -> {
            live.spawn("near", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("far", EntityTypes.VILLAGER, 9, 1, "far_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            List<String> answer = live.run("bark talk barks_test:dojo test-selector {sensei: \"@e[tag=far_sensei,limit=1]\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:dojo for test-selector")), "it starts, got " + answer);
            helper.assertTrue(live.said.lines.equals(List.of("far: " + DOJO_GREET)), "the far one the selector names says greet, got "
                    + live.said.lines);
        });
        live.checkLater(1, () -> {});
    }

    @GameTest(padding = ROOM)
    public void aSelectorMatchingTwoIsRefused(GameTestHelper helper) {
        Live live = new Live(helper, "test-two");
        live.setup(() -> {
            live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("one", EntityTypes.VILLAGER, 5, 1, "two_sensei");
            live.spawn("other", EntityTypes.VILLAGER, 5, 3, "two_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            List<String> answer = live.run("bark talk barks_test:dojo test-two {sensei: \"@e[tag=two_sensei]\"}");
            helper.assertTrue(answer.equals(List.of("The selector for sensei matches 2 entities, but a role needs exactly one")),
                    "the command is refused, got " + answer);
            List<String> notASelector = live.run("bark talk barks_test:dojo test-two {sensei: 3}");
            helper.assertTrue(notASelector.equals(List.of("The role sensei needs an entity selector, like \"@e[tag=guard,limit=1]\"")),
                    "a role that isn't a selector is refused, got " + notASelector);
            helper.assertTrue(engine().scenes().conversationOf(live.p.getUUID()).isEmpty(), "nothing started");
            helper.assertTrue(live.said.lines.isEmpty(), "nothing is said, got " + live.said.lines);
        });
        live.checkLater(1, () -> {});
    }

    private static final Identifier ECHO = Identifier.fromNamespaceAndPath("barks_test", "echo");
    private static final String ECHO_JSON = """
            {
              "start": "ask",
              "roles": { "sensei": { "tag": "dojo_sensei" } },
              "moments": {
                "ask": {
                  "lines": [ { "role": "sensei", "text": "Are you ready?" } ],
                  "replies": [ { "id": "ready", "text": "I am.", "lines": [ { "role": "player", "text": "Ready, sensei." } ], "end": true } ]
                }
              }
            }""";

    @GameTest(maxTicks = 200, padding = ROOM)
    public void thePlayerRoleIsThePlayer(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            BarkStart<BarkConversationHandle> start = FileStarts.talk(stage.engine, ECHO, conversationFile(helper, ECHO, ECHO_JSON), stage.p, Map.of());
            helper.assertTrue(start.started(), "it starts, got " + start);
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> stage.pick(0));
            stage.checkLater(80, () -> helper.assertTrue(stage.show("Ready, sensei.").entityId() == stage.p.getId(),
                    "the player's line comes from P, got " + stage.transport.shows(stage.p)));
        });
    }

    private static final Identifier PLACES = Identifier.fromNamespaceAndPath("barks_test", "places");

    @GameTest(maxTicks = 200, padding = ROOM)
    public void blockPointAndScreenRoles(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            helper.setBlock(3, 2, 1, Blocks.STONE);
            BlockPos block = helper.absolutePos(new BlockPos(3, 2, 1));
            Vec3 point = helper.absoluteVec(new Vec3(1.5, 3.25, 4.5));
            SceneTemplate places = sceneFile(helper, PLACES, """
                    {
                      "roles": {
                        "sign": { "block": [%d, %d, %d] },
                        "voice": { "point": [%s, %s, %s] },
                        "thought": { "screen": [0.5, 0.25] }
                      },
                      "steps": [
                        { "role": "sign", "text": "Keep out." },
                        { "role": "voice", "text": "Who goes there?" },
                        { "role": "thought", "text": "I should leave." }
                      ]
                    }""".formatted(block.getX(), block.getY(), block.getZ(), point.x, point.y, point.z));
            BarkStart<BarkSceneHandle> start = FileStarts.play(stage.engine, PLACES, places, helper.getLevel(), stage.p.position(), stage.p, Map.of());
            helper.assertTrue(start.started(), "it starts, got " + start);
            stage.checkLater(150, () -> {
                helper.assertTrue(stage.show("Keep out.").place().equals(Optional.of(new SpeakerPlace.Block(block))), "the block says its line, got "
                        + stage.show("Keep out.").place());
                helper.assertTrue(stage.show("Who goes there?").place().equals(Optional.of(new SpeakerPlace.Point(point))), "the point says its "
                        + "line, got " + stage.show("Who goes there?").place());
                helper.assertTrue(stage.show("I should leave.").place().equals(Optional.of(new SpeakerPlace.Screen(0.5f, 0.25f))), "the spot on P's "
                        + "screen says its line, got " + stage.show("I should leave.").place());
            });
        });
    }

    @GameTest(padding = ROOM)
    public void aSceneStartsNearAPlace(GameTestHelper helper) {
        Live live = new Live(helper, "test-banter");
        live.setup(() -> {
            // run() runs commands from (1, 2, 1), near this guard: the one by the place plays the guard all the same.
            live.spawn("guard by the command", EntityTypes.VILLAGER, 1, 2, "banter_guard");
            Villager byThePlace = live.spawn("guard by the place", EntityTypes.VILLAGER, 11, 1, "banter_guard");
            live.spawn("farmer", EntityTypes.VILLAGER, 12, 3, "banter_farmer");
            Vec3 place = helper.absoluteVec(new Vec3(12.5, 2, 1.5));
            // Test places are millions of blocks out, which Double.toString writes with an exponent no command reads.
            List<String> answer = live.run(String.format(Locale.ROOT, "bark play barks_test:banter at %.2f %.2f %.2f", place.x, place.y, place.z));
            helper.assertTrue(answer.size() == 1 && answer.getFirst().startsWith("Started barks_test:banter at "), "it starts, got " + answer);
            helper.assertTrue(live.said.lines.equals(List.of("guard by the place: Quiet night.")), "the guard nearest the place starts it, got "
                    + live.said.lines);

            // Near a player, it fills from the player.
            Barks.stop(byThePlace);
            live.said.lines.clear();
            List<String> near = live.run("bark play barks_test:banter near test-banter");
            helper.assertTrue(near.equals(List.of("Started barks_test:banter for test-banter")), "it starts again, got " + near);
            helper.assertTrue(live.said.lines.equals(List.of("guard by the command: Quiet night.")), "the guard nearest P starts it, got "
                    + live.said.lines);
        });
        live.checkLater(1, () -> {});
    }

    @GameTest(padding = ROOM)
    public void javaStartsByIdWithRoles(GameTestHelper helper) throws Exception {
        Live live = new Live(helper, "test-java-start");
        live.setup(() -> {
            Villager v = live.spawn("v", EntityTypes.VILLAGER, 5, 1);
            live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            BarkStart<BarkConversationHandle> start = Barks.talk(DOJO, live.p, Map.of("sensei", BarkSpeaker.of(v)));
            helper.assertTrue(start.started() && start.handle().isPresent() && start.problem().isEmpty(), "it starts, got " + start);
            helper.assertTrue(start.handle().get().player().equals(live.p.getUUID()), "with P, got " + start.handle().get().player());
            helper.assertTrue(live.said.lines.equals(List.of("v: " + DOJO_GREET)), "v, named for the sensei, says greet, got " + live.said.lines);
            assertRefused(helper, Barks.talk(NOPE, live.p), "There's no conversation barks_test:nope.");

            CompletableFuture<BarkStart<BarkConversationHandle>> elsewhere = CompletableFuture.supplyAsync(() -> Barks.talk(DOJO, live.p));
            Throwable thrown = null;
            try {
                elsewhere.get(10, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                thrown = e.getCause();
            } catch (InterruptedException | TimeoutException e) {
                thrown = e;
            }
            helper.assertTrue(thrown instanceof IllegalStateException, "called off the server thread, it throws IllegalStateException, got " + thrown);
        });
        live.checkLater(1, () -> {});
    }

    @GameTest(maxTicks = 200, padding = ROOM)
    public void pickCallbacksWorkOnAFilesConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager sensei = stage.sensei(3, 1);
            stage.student(1, 3);
            BarkStart<BarkConversationHandle> start = stage.talk(Map.of());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            start.handle().orElseThrow().onPick(picks::add);
            PickResult[] result = new PickResult[1];
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> result[0] = stage.pick(1));
            stage.checkLater(120, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "P's pick is accepted, got " + result[0]);
                helper.assertTrue(picks.size() == 1, "the handle's pick callback heard one pick, got " + picks);
                BarkPick pick = picks.getFirst();
                helper.assertTrue(pick.step().equals("greet") && pick.reply().text().getString().equals("What's the test?")
                        && pick.player() == stage.p, "it heard P pick \"What's the test?\" at greet, got " + pick);
                helper.assertTrue(stage.shownFrom(sensei).contains(DOJO_EXPLAIN), "and the conversation went on to explain, got "
                        + stage.shownFrom(sensei));
            });
        });
    }

    @GameTest(padding = ROOM)
    public void twoRolesOfOneSpeakerAreRefused(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            stage.student(1, 3);
            Villager v = stage.spawn(EntityTypes.VILLAGER, 5, 1);
            assertRefused(helper, stage.talk(Map.of("sensei", BarkSpeaker.of(v), "student", BarkSpeaker.of(v))),
                    "sensei and student are the same speaker.");
            Vec3 point = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
            SceneTemplate twice = sceneFile(helper, PLACES, """
                    {
                      "roles": { "here": { "point": [%1$s, %2$s, %3$s] }, "there": { "point": [%1$s, %2$s, %3$s] } },
                      "steps": [ { "role": "here", "text": "Hello?" }, { "role": "there", "text": "Hello!", "reaction": "cut_in" } ]
                    }""".formatted(point.x, point.y, point.z));
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, twice, helper.getLevel(), stage.p.position(), stage.p, Map.of()),
                    "here and there are the same speaker.");
            stage.checkLater(1, () -> {});
        });
    }

    /** Each other reason a start by id gives for not starting. */
    @GameTest(padding = ROOM)
    public void eachRefusalSaysWhy(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager sensei = stage.sensei(3, 1);
            stage.student(1, 3);
            assertRefused(helper, stage.talk(Map.of("teacher", BarkSpeaker.of(sensei))), "barks_test:dojo has no role teacher.");
            assertRefused(helper, FileStarts.play(stage.engine, NOPE, helper.getLevel(), stage.p.position(), null, Map.of()),
                    "There's no scene barks_test:nope.");

            Villager busy = stage.spawn(EntityTypes.VILLAGER, 5, 1);
            stage.engine.play(BarkScene.builder().then(busy, plain("Busy.")).waitHere("hold", 300).build());
            assertRefused(helper, stage.talk(Map.of("sensei", BarkSpeaker.of(busy))), "sensei's speaker is already talking.");

            SceneTemplate thought = sceneFile(helper, PLACES, """
                    { "roles": { "thought": { "screen": [0.5, 0.5] } }, "steps": [ { "role": "thought", "text": "Hm." } ] }""");
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, thought, helper.getLevel(), stage.p.position(), null, Map.of()),
                    "thought is a screen spot, which needs a player.");
            SceneTemplate echo = sceneFile(helper, PLACES, """
                    { "steps": [ { "role": "player", "text": "Hm." } ] }""");
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, echo, helper.getLevel(), stage.p.position(), null, Map.of()),
                    "barks_test:places has lines for the player, so it needs a player.");
            SceneTemplate goat = sceneFile(helper, PLACES, """
                    { "roles": { "goat": { "type": "minecraft:goat" } }, "steps": [ { "role": "goat", "text": "Meh." } ] }""");
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, goat, helper.getLevel(), stage.p.position(), stage.p, Map.of()),
                    "No goat for barks_test:places: nothing with type minecraft:goat within 16 blocks.");
            Vec3 point = helper.absoluteVec(new Vec3(4.5, 3, 4.5));
            SceneTemplate forOne = sceneFile(helper, PLACES, """
                    { "roles": { "voice": { "point": [%s, %s, %s] } }, "audience": "player", "steps": [ { "role": "voice", "text": "Psst." } ] }"""
                    .formatted(point.x, point.y, point.z));
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, forOne, helper.getLevel(), point, null, Map.of()),
                    "barks_test:places is for one player, so it needs one: start it near a player.");
            BarkStart<BarkSceneHandle> nearP = FileStarts.play(stage.engine, PLACES, forOne, helper.getLevel(), stage.p.position(), stage.p, Map.of());
            helper.assertTrue(nearP.started() && nearP.handle().orElseThrow().perPlayer(), "near a player, it plays as their private copy, got "
                    + nearP);
            // A player has one private copy with a speaker at a time; another player's own copy may start beside it.
            assertRefused(helper, FileStarts.play(stage.engine, PLACES, forOne, helper.getLevel(), stage.p.position(), stage.p, Map.of()),
                    "voice's speaker is already talking.");
            ServerPlayer q = stage.transport.player(helper, 3.5, 2, 1.5, true, true);
            BarkStart<BarkSceneHandle> nearQ = FileStarts.play(stage.engine, PLACES, forOne, helper.getLevel(), q.position(), q, Map.of());
            helper.assertTrue(nearQ.started() && nearQ.handle().orElseThrow().perPlayer() && !nearP.handle().orElseThrow().isDone(),
                    "near another player, their own copy plays, beside P's, got " + nearQ);
            nearP.handle().orElseThrow().cancel();
            nearQ.handle().orElseThrow().cancel();

            // A speaker named from Java can break a rule only the builders see: greet's replies can't hang under a screen spot.
            BarkStart<BarkConversationHandle> onScreen = stage.talk(Map.of("sensei", BarkSpeaker.onScreen(stage.p, 0.5f, 0.5f)));
            String why = onScreen.problem().map(Component::getString).orElse("(none)");
            helper.assertTrue(!onScreen.started() && why.startsWith("barks_test:dojo can't play with these speakers: ") && why.contains("screen"),
                    "a builder's refusal is the problem, got " + why);

            // The player speaking in another scene is busy too, as the role player.
            stage.engine.play(BarkScene.builder().then(BarkSpeaker.of(stage.p), plain("Who, me?")).waitHere("hold", 300).build());
            assertRefused(helper, stage.talk(Map.of()), "player's speaker is already talking.");
            stage.checkLater(1, () -> {});
        });
    }

    /**
     * A file for one player ("audience": "player") is a private copy for its player, who picks every reply, so a reply in it
     * with by_anyone is a problem, and the file doesn't load: a conversation's and a scene's alike. For everyone, both load.
     */
    @GameTest
    public void aByAnyoneReplyInAPerPlayerConversationIsAProblem(GameTestHelper helper) {
        Identifier conversation = Identifier.fromNamespaceAndPath("barks_test", "anyone_talk");
        Identifier scene = Identifier.fromNamespaceAndPath("barks_test", "anyone_scene");
        for (String audience : List.of("player", "everyone")) {
            BarksData data = BarksDataLoader.load(List.of(
                    new DataFile(DataFile.CONVERSATION, conversation, "barks_test", "data/barks_test/barks/conversations/anyone_talk.json",
                            JsonParser.parseString("""
                                    {"start": "ask", "audience": "%s", "roles": {"keeper": {"tag": "keeper"}},
                                     "moments": {"ask": {"lines": [{"role": "keeper", "text": "Well?"}],
                                                         "replies": [{"id": "all", "text": "For all of us.", "by_anyone": true, "end": true}]}}}"""
                                    .formatted(audience))),
                    new DataFile(DataFile.SCENE, scene, "barks_test", "data/barks_test/barks/scenes/anyone_scene.json", JsonParser.parseString("""
                            {"audience": "%s", "roles": {"keeper": {"tag": "keeper"}},
                             "steps": [{"role": "keeper", "text": "Well?"},
                                       {"wait": "ask", "replies": [{"id": "all", "text": "For all of us.", "by_anyone": true}]}]}"""
                            .formatted(audience)))), JavaRegistrations.NONE, helper.getLevel().getServer().reloadableRegistries().lookup());
            if (audience.equals("everyone")) {
                helper.assertTrue(data.problems().isEmpty() && data.conversation(conversation).isPresent() && data.scene(scene).isPresent(),
                        "for everyone, both load, got " + data.problems());
                continue;
            }
            helper.assertTrue(data.conversation(conversation).isEmpty() && data.scene(scene).isEmpty(), "for one player, neither loads");
            List<String> problems = data.problems();
            helper.assertTrue(problems.size() == 2
                    && problems.stream().anyMatch(problem -> problem.startsWith("data/barks_test/barks/conversations/anyone_talk.json "
                            + "(pack \"barks_test\"): moments.ask.replies[0].by_anyone: "))
                    && problems.stream().anyMatch(problem -> problem.startsWith("data/barks_test/barks/scenes/anyone_scene.json "
                            + "(pack \"barks_test\"): steps[1].replies[0].by_anyone: ")),
                    "each is a problem at the reply's by_anyone, got " + problems);
        }
        helper.succeed();
    }

    private static final Identifier LOGGED = Identifier.fromNamespaceAndPath("barks_test", "logged_once");
    private static final Identifier LOGGED_NOWHERE = Identifier.fromNamespaceAndPath("barks_test", "logged_nowhere");

    /** Collects the lines the barks logger logs that name one of these files, or hold one of these texts, from every thread. */
    static final class FileLog extends AbstractAppender {
        private final List<String> files;
        final List<String> lines = new CopyOnWriteArrayList<>();
        /** The level each line was logged at, in the order of {@link #lines}. */
        final List<org.apache.logging.log4j.Level> levels = new CopyOnWriteArrayList<>();
        /** The definitions current as each line was logged, in the order of {@link #lines}. */
        final List<BarksData> under = new CopyOnWriteArrayList<>();

        FileLog(Identifier... files) {
            this(Stream.of(files).map(Identifier::toString).toArray(String[]::new));
        }

        FileLog(String... texts) {
            // Log4j keeps one appender of each name on a logger: each test's collector needs a name of its own.
            super("BarksDataTests file log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            this.files = List.of(texts);
        }

        /** Starts collecting until {@link #detach}, or until just before a test that times out runs out of time. */
        static FileLog attach(GameTestHelper helper, int maxTicks, String... texts) {
            FileLog log = new FileLog(texts);
            log.start();
            ((Logger) LogManager.getRootLogger()).addAppender(log);
            helper.runAfterDelay(maxTicks - 1, log::detach);
            return log;
        }

        void detach() {
            ((Logger) LogManager.getRootLogger()).removeAppender(this);
            if (!isStopped()) {
                stop();
            }
        }

        @Override
        public void append(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            if ("barks".equals(event.getLoggerName()) && files.stream().anyMatch(message::contains)) {
                lines.add(message);
                levels.add(event.getLevel());
                under.add(Definitions.current());
            }
        }

        long naming(Identifier file) {
            return lines.stream().filter(line -> line.contains(file + ":")).count();
        }
    }

    /**
     * A command block that runs a broken start every tick logs it once: each distinct refusal is logged once until its file
     * next starts or the data reloads, and the caller is told every time. It reloads, so it runs with the other tests that do.
     */
    @GameTest(environment = RELOAD, padding = ROOM)
    public void aRefusalIsLoggedOnceUntilItsFileStartsOrTheDataReloads(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        FileLog log = new FileLog(LOGGED, LOGGED_NOWHERE);
        Logger root = (Logger) LogManager.getRootLogger();
        log.start();
        root.addAppender(log);
        try {
            stage.run(() -> {
                SceneTemplate guarded = sceneFile(helper, LOGGED, """
                        { "roles": { "guard": { "tag": "logged_guard" } }, "steps": [ { "role": "guard", "text": "Halt." } ] }""");
                String problem = "No guard for barks_test:logged_once: nothing with tag logged_guard within 16 blocks.";
                Supplier<BarkStart<BarkSceneHandle>> start = () -> FileStarts.play(stage.engine, LOGGED, guarded, helper.getLevel(),
                        stage.p.position(), stage.p, Map.of());
                // All on this tick, as no other test's reload can come between: only this test's own reload below.
                for (int i = 0; i < 20; i++) {
                    assertRefused(helper, start.get(), problem);
                }
                helper.assertTrue(log.naming(LOGGED) == 1, "twenty refusals are logged once, got " + log.lines);
                helper.assertTrue(log.lines.getFirst().contains(problem), "the line says why, got " + log.lines);
                for (int i = 0; i < 3; i++) {
                    assertRefused(helper, FileStarts.play(stage.engine, LOGGED_NOWHERE, helper.getLevel(), stage.p.position(), stage.p, Map.of()),
                            "There's no scene barks_test:logged_nowhere.");
                }
                helper.assertTrue(log.naming(LOGGED_NOWHERE) == 1, "an unknown id is logged once too, got " + log.lines);

                Villager guard = stage.spawn(EntityTypes.VILLAGER, 3, 1, "logged_guard");
                BarkStart<BarkSceneHandle> started = start.get();
                helper.assertTrue(started.started(), "with a guard it starts, got " + started);
                started.handle().orElseThrow().cancel();
                guard.discard();
                for (int i = 0; i < 5; i++) {
                    assertRefused(helper, start.get(), problem);
                }
                helper.assertTrue(log.naming(LOGGED) == 2, "once it has started, the refusal is logged once more, got " + log.lines);

                run(helper, "reload");
                for (int i = 0; i < 5; i++) {
                    assertRefused(helper, start.get(), problem);
                }
                helper.assertTrue(log.naming(LOGGED) == 3, "after a reload, once more, got " + log.lines);
                stage.checkLater(1, () -> {});
            });
        } finally {
            root.removeAppender(log);
            log.stop();
        }
    }

    private static final String DOJO_V2 = "barks_test_dojo_v2";
    private static final String NEW_EXPLAIN = "Four strikes. Blocking allowed.";

    /** The test pack's dojo file, as the mod's resources hold it. */
    private static String dojoFile() {
        try (InputStream in = BarksDataTests.class.getResourceAsStream("/data/barks_test/barks/conversations/dojo.json")) {
            return new String(Objects.requireNonNull(in, "the test pack's dojo").readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The first line of explain in the current definitions' dojo. */
    private static String explainNow() {
        return Definitions.current().conversation(DOJO).map(dojo -> dojo.moments().get("explain").lines().getFirst().text().getString()).orElse("");
    }

    /**
     * Review Focus 3: a reload with the file changed, while its conversation plays. The playing one keeps its old lines, and
     * the next start uses the new ones.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200, padding = ROOM)
    public void aPlayingConversationKeepsItsVersionAcrossAReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        String changed = dojoFile().replace(DOJO_EXPLAIN, NEW_EXPLAIN);
        String talk = "bark talk barks_test:dojo test-reload-dojo";
        List<String> started = List.of("Started barks_test:dojo for test-reload-dojo");
        Live live = new Live(helper, "test-reload-dojo");
        Villager[] sensei = new Villager[1];
        // A wait that times out ends the test without its own clean-up.
        helper.runAfterDelay(1200 - 3, live::end);
        cleanUpIfFailed(helper, DOJO_V2, 1200, () -> live.setup(() -> {
            helper.assertTrue(!changed.equals(dojoFile()), "the new dojo changes explain's line");
            sensei[0] = live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            helper.assertTrue(live.run(talk).equals(started), "the first conversation starts");
        }));
        int[] step = {0};
        helper.succeedWhen(() -> {
            switch (step[0]) {
                case 0 -> {
                    // During greet, the file is swapped and /reload runs.
                    helper.assertTrue(live.said.lines.contains("sensei: " + DOJO_GREET), "greet has not begun");
                    try {
                        writePack(server, DOJO_V2, "a new dojo", "data/barks_test/barks/conversations/dojo.json", changed);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    live.run("reload");
                    step[0] = 1;
                }
                case 1 -> {
                    helper.assertTrue(explainNow().equals(NEW_EXPLAIN), "the reload has not loaded the new dojo, got " + explainNow());
                    helper.assertTrue(live.pick("What's the test?") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                    step[0] = 2;
                }
                case 2 -> {
                    helper.assertTrue(!live.said.lines.contains("sensei: " + NEW_EXPLAIN), "the playing conversation keeps its old lines, got "
                            + live.said.lines);
                    helper.assertTrue(live.said.lines.contains("sensei: " + DOJO_EXPLAIN), "explain has not begun, got " + live.said.lines);
                    Barks.stop(sensei[0]);
                    live.said.lines.clear();
                    helper.assertTrue(live.run(talk).equals(started), "a new conversation starts");
                    step[0] = 3;
                }
                case 3 -> {
                    helper.assertTrue(live.pick("What's the test?") == PickResult.ACCEPTED, "P has not been shown the new greet's replies yet");
                    step[0] = 4;
                }
                case 4 -> {
                    helper.assertTrue(live.said.lines.contains("sensei: " + NEW_EXPLAIN), "the new conversation says the new explain line, got "
                            + live.said.lines);
                    live.end();
                    deletePack(server, DOJO_V2);
                    live.run("reload");
                    step[0] = 5;
                }
                default -> {
                    helper.assertTrue(explainNow().equals(DOJO_EXPLAIN), "the clean-up reload has not finished");
                    return;
                }
            }
            helper.assertTrue(false, "step " + step[0] + " is next");
        });
    }

    // Actions and checks: the commands a file runs on picks, moments and endings, and the checks on its replies.

    private static final String READY = BarksTestContent.READY;
    private static final String DOJO_TEST = "Then begin. Show me what you've learned.";
    private static final String DOJO_GOODBYE = "Come back when you're ready.";
    private static final String READY_AGAIN = "I'm ready again.";

    /** The texts of each set of replies P was sent, in order. */
    private static List<List<String>> replySets(RecordingTransport transport, ServerPlayer p) {
        return transport.replies(p).stream().map(set -> set.replies().stream().map(entry -> entry.text().getString()).toList()).toList();
    }

    /** Picks the reply with this text from the latest set this player was sent, as a hit does. */
    private static PickResult pick(Stage stage, ServerPlayer player, String text) {
        List<ShowRepliesPayload> sets = stage.transport.replies(player);
        stage.helper.assertTrue(!sets.isEmpty(), "the player was sent replies, got " + stage.transport.got(player));
        List<String> texts = sets.getLast().replies().stream().map(entry -> entry.text().getString()).toList();
        stage.helper.assertTrue(texts.contains(text), "the latest replies hold \"" + text + "\", got " + texts);
        return stage.engine.pickReply(player, sets.getLast().setId(), texts.indexOf(text), false);
    }

    /** P's score in the objective the dojo's greet adds to. */
    private static int greets(ServerPlayer p) {
        Scoreboard scoreboard = p.level().getServer().getScoreboard();
        Objective objective = Objects.requireNonNull(scoreboard.getObjective(BarksTestContent.GREETS), "the test mod makes the objective");
        ReadOnlyScoreInfo score = scoreboard.getPlayerScoreInfo(p, objective);
        return score == null ? 0 : score.value();
    }

    /** Watches what an entity's lines say, and what the test reads as each starts, until the test takes it out of WATCHERS. */
    private static <T> List<String> watchAsSaid(Entity speaker, Supplier<T> reading, List<T> readings) {
        List<String> lines = new CopyOnWriteArrayList<>();
        WATCHERS.put(speaker.getUUID(), line -> {
            lines.add(line.bark().text().getString());
            readings.add(reading.get());
        });
        return lines;
    }

    /**
     * Picking "I'm ready." runs its command as the player who picked it, in the pick: P is tagged before the moment it leads
     * to begins, and the speakers aren't.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aPickRunsItsCommandAsThePlayer(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager sensei = stage.sensei(3, 1);
            Villager student = stage.student(1, 3);
            List<Boolean> readyAsSaid = new CopyOnWriteArrayList<>();
            List<String> said = watchAsSaid(sensei, () -> stage.p.entityTags().contains(READY), readyAsSaid);
            helper.assertTrue(stage.talk(Map.of()).started(), "the dojo starts");
            boolean[] readyBefore = {true};
            PickResult[] result = {null};
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> {
                readyBefore[0] = stage.p.entityTags().contains(READY);
                result[0] = pick(stage, stage.p, "I'm ready.");
                helper.assertTrue(stage.p.entityTags().contains(READY), "the pick has tagged P by the time it returns");
            });
            stage.checkLater(150, () -> {
                WATCHERS.remove(sensei.getUUID());
                helper.assertTrue(result[0] == PickResult.ACCEPTED && !readyBefore[0], "P picked I'm ready. without the tag, got " + result[0]);
                helper.assertTrue(said.equals(List.of(DOJO_GREET, DOJO_TEST)), "the sensei said greet, then test, got " + said);
                helper.assertTrue(readyAsSaid.equals(List.of(false, true)), "P was tagged before test's line started, got " + readyAsSaid);
                helper.assertTrue(!sensei.entityTags().contains(READY) && !student.entityTags().contains(READY), "the speakers aren't tagged");
            });
        });
    }

    /** Greet's command runs as greet begins, before its line, each time: P's score is 1 after the first greet, 2 after the next. */
    @GameTest(maxTicks = 400, padding = ROOM)
    public void aMomentRunsItsCommandAsItBegins(GameTestHelper helper) {
        Live live = new Live(helper, "test-greets");
        List<Integer> scoresAsSaid = new CopyOnWriteArrayList<>();
        BarkEvents.Registration[] watching = {null};
        Runnable end = () -> {
            if (watching[0] != null) {
                watching[0].unregister();
            }
            live.end();
        };
        helper.runAfterDelay(400 - 3, end);
        live.setup(() -> {
            Villager sensei = live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            watching[0] = BarkEvents.registerStarted(line -> {
                if (line.speaker().entity().filter(sensei::equals).isPresent() && line.bark().text().getString().equals(DOJO_GREET)) {
                    scoresAsSaid.add(greets(live.p));
                }
            });
            helper.assertTrue(greets(live.p) == 0, "P has no greets yet, got " + greets(live.p));
            helper.assertTrue(live.run("bark talk barks_test:dojo test-greets").equals(List.of("Started barks_test:dojo for test-greets")),
                    "the dojo starts");
            helper.assertTrue(greets(live.p) == 1, "greet has begun once: P's score is 1, got " + greets(live.p));
        });
        boolean[] picked = {false};
        helper.succeedWhen(() -> {
            if (!picked[0]) {
                helper.assertTrue(live.pick("What's the test?") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                picked[0] = true;
            }
            helper.assertTrue(greets(live.p) == 2, "explain has not led back to greet yet, got " + greets(live.p));
            helper.assertTrue(scoresAsSaid.equals(List.of(1, 2)), "each greet's line started after its command ran, got " + scoresAsSaid);
            end.run();
        });
    }

    /** Reaching the end runs on_end.finished as the player; walking away runs on_end.player_left; one who left the game, nothing. */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void theEndingRunsByOutcome(GameTestHelper helper) {
        Live live = new Live(helper, "test-ending-done");
        Listener away = join(helper, "test-ending-away", BarksProtocol.CURRENT);
        Listener gone = join(helper, "test-ending-gone", BarksProtocol.CURRENT);
        FileLog log = FileLog.attach(helper, 300, "test-ending-gone");
        List<BarkConversationHandle> talks = new ArrayList<>();
        Runnable end = () -> {
            log.detach();
            live.end();
            for (ServerPlayer player : List.of(away, gone)) {
                if (helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID()) == player) {
                    leave(helper, (Listener) player);
                }
            }
        };
        helper.runAfterDelay(300 - 3, end);
        live.setup(() -> {
            away.snapTo(helper.absoluteVec(new Vec3(1.5, 2, 12.5)));
            gone.snapTo(helper.absoluteVec(new Vec3(12.5, 2, 1.5)));
            live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            live.spawn("student", EntityTypes.VILLAGER, 1, 3, "dojo_student");
            live.spawn("away's sensei", EntityTypes.VILLAGER, 3, 12, "dojo_sensei");
            live.spawn("away's student", EntityTypes.VILLAGER, 1, 14, "dojo_student");
            live.spawn("gone's sensei", EntityTypes.VILLAGER, 12, 3, "dojo_sensei");
            live.spawn("gone's student", EntityTypes.VILLAGER, 14, 1, "dojo_student");
            for (ServerPlayer player : List.of(live.p, away, gone)) {
                BarkStart<BarkConversationHandle> start = Barks.talk(DOJO, player);
                helper.assertTrue(start.started(), "the dojo starts for " + player.getName().getString() + ", got " + start);
                talks.add(start.handle().orElseThrow());
            }
            leave(helper, gone);
        });
        boolean[] picked = {false};
        helper.succeedWhen(() -> {
            if (!picked[0]) {
                helper.assertTrue(live.pick("Not yet.") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                away.snapTo(helper.absoluteVec(new Vec3(14.5, 2, 14.5))); // over 10 blocks from away's speakers
                picked[0] = true;
            }
            helper.assertTrue(talks.stream().allMatch(BarkConversationHandle::isDone), "not every conversation has ended yet, got "
                    + talks.stream().map(BarkConversationHandle::outcome).toList());
            helper.assertTrue(talks.get(0).outcome().equals(Optional.of(BarkOutcome.FINISHED)) && live.said.lines.contains("sensei: " + DOJO_GOODBYE),
                    "P's reached its end, got " + talks.get(0).outcome());
            helper.assertTrue(talks.get(1).outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "away walked off, got " + talks.get(1).outcome());
            helper.assertTrue(talks.get(2).outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "gone left, got " + talks.get(2).outcome());
            helper.assertTrue(live.p.entityTags().contains("barks_test_done") && !live.p.entityTags().contains("barks_test_left"),
                    "the end tags P done, not left, got " + live.p.entityTags());
            helper.assertTrue(away.entityTags().contains("barks_test_left") && !away.entityTags().contains("barks_test_done"),
                    "walking away tags away left, not done, got " + away.entityTags());
            helper.assertTrue(!gone.entityTags().contains("barks_test_left"), "nothing runs for a player who left the game, got " + gone.entityTags());
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("data/barks_test/barks/conversations/dojo.json")
                    && log.lines.getFirst().contains("on_end.player_left") && log.lines.getFirst().contains("left the game"),
                    "skipping it is logged, naming the file and the ending, got " + log.lines);
            end.run();
        });
    }

    private static final Identifier SOURCE = Identifier.fromNamespaceAndPath("barks_test", "source");

    /**
     * Each action, a moment's, a reply's and an ending's, runs as the player, at their position and in their level, with the
     * permission the server gives data pack functions, not the player's own, and with its feedback suppressed.
     */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void anActionRunsAsThePlayerWithAFunctionsPermission(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Live live = new Live(helper, "test-source");
        BarksTestContent.PROBED.clear(); // only this test runs the probe
        BarkConversationHandle[] talk = {null};
        helper.runAfterDelay(300 - 3, live::end);
        live.setup(() -> {
            helper.assertTrue(!live.p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER),
                    "P can't run commands of level 2 themselves");
            live.spawn("sensei", EntityTypes.VILLAGER, 3, 1, "dojo_sensei");
            ConversationTemplate source = conversationFile(helper, SOURCE, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "run": "barks_test_probe",
                          "lines": [ { "role": "sensei", "text": "Ready?" } ],
                          "replies": [ { "id": "yes", "text": "Yes.", "run": [ "barks_test_probe", "tag @s add barks_test_quiet" ], "end": true } ]
                        }
                      },
                      "on_end": { "finished": "barks_test_probe" }
                    }""");
            talk[0] = FileStarts.talk(engine(), SOURCE, source, live.p, Map.of()).handle().orElseThrow();
        });
        boolean[] picked = {false};
        helper.succeedWhen(() -> {
            if (!picked[0]) {
                helper.assertTrue(live.pick("Yes.") == PickResult.ACCEPTED, "P has not been shown the reply yet");
                picked[0] = true;
            }
            helper.assertTrue(talk[0].outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the conversation has not finished yet");
            List<CommandSourceStack> sources = BarksTestContent.PROBED;
            helper.assertTrue(sources.size() == 3, "the moment's, the reply's and the ending's commands ran, got " + sources.size());
            for (CommandSourceStack ran : sources) {
                helper.assertTrue(ran.getEntity() == live.p, "as P, got " + ran.getEntity());
                helper.assertTrue(ran.getPosition().equals(live.p.position()) && ran.getLevel() == live.p.level(), "at P's position, in P's level, got "
                        + ran.getPosition() + " in " + ran.getLevel());
                helper.assertTrue(ran.permissions().equals(server.getFunctionCompilationPermissions()), "with a function's permission, got "
                        + ran.permissions());
                helper.assertTrue(ran.isSilent(), "with its feedback suppressed");
            }
            helper.assertTrue(live.p.entityTags().contains("barks_test_quiet"), "the tag command ran, got " + live.p.entityTags());
            helper.assertTrue(live.p.messages.stream().noneMatch(message -> message.contains("barks_test_quiet")),
                    "and told P nothing, got " + live.p.messages);
            BarksTestContent.PROBED.clear();
            live.end();
        });
    }

    /** The test pack's conversation whose on_end for player_left starts it again for its player, four times at most. */
    private static final Identifier RESTARTS = Identifier.fromNamespaceAndPath("barks_test", "restarts");

    /** How many times the restarts' on_end has run for P: the score it adds to. */
    private static int restarts(ServerPlayer p) {
        Scoreboard scoreboard = p.level().getServer().getScoreboard();
        Objective objective = Objects.requireNonNull(scoreboard.getObjective(BarksTestContent.RESTARTS),
                "the test mod makes the objective");
        ReadOnlyScoreInfo score = scoreboard.getPlayerScoreInfo(p, objective);
        return score == null ? 0 : score.value();
    }

    /**
     * A conversation whose on_end for player_left runs {@code /bark talk} with its own id, started from beyond its talking
     * distance, so it ends as it starts: the start its on_end makes, while its own start is still under way, is refused, so
     * starts never nest, and the log gives that refusal a reason of its own. The file stops after four restarts by a score of
     * its own, as nothing else would before the stack overflowed.
     */
    @GameTest(maxTicks = 100, padding = ROOM)
    public void aConversationRestartedByItsOwnEndDoesNotNest(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager caller = room.villager(1, 1);
            caller.addTag("restarts_caller");
            ServerPlayer p = room.player("test-restarts", 7, 1.5);
            FileLog log = FileLog.attach(helper, 100, "is still starting for test-restarts");
            BarkStart<BarkConversationHandle> start = Barks.talk(RESTARTS, p);
            log.detach();
            helper.assertTrue(start.started(), "the conversation starts, got " + start);
            helper.assertTrue(log.lines.equals(List.of("Barks didn't start barks_test:restarts: barks_test:restarts is still starting "
                    + "for test-restarts, and was started again from inside its own end. (logged once, until it starts or the data "
                    + "reloads)")), "the refused start is logged once, with its own reason, got " + log.lines);
            BarkConversationHandle talk = start.handle().orElseThrow();
            helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "and ends at once, as P is beyond its "
                    + "talking distance, got " + talk.outcome());
            helper.assertTrue(restarts(p) == 1, "its on_end ran once, and the start it made inside the first was refused, got "
                    + restarts(p) + " runs");
            helper.assertTrue(Barks.conversationOf(p).isEmpty(), "P is left in no conversation");
            room.succeed();
        });
    }

    private static final Identifier FAILING = Identifier.fromNamespaceAndPath("barks_test", "failing");

    /** Commands that fail, or throw, are logged with their file and field, and the commands after them and the conversation go on. */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void aFailedCommandIsLoggedAndTheConversationGoesOn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        FileLog log = FileLog.attach(helper, 300, FAILING.toString());
        stage.run(() -> {
            Villager sensei = stage.sensei(3, 1);
            ConversationTemplate failing = conversationFile(helper, FAILING, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "lines": [ { "role": "sensei", "text": "Are you ready?" } ],
                          "replies": [ {
                            "id": "ready",
                            "text": "I am.",
                            "run": [ "barks_test_no_such_command", "scoreboard players add @s barks_test_no_such_objective 1", "/barks_test_throw",
                                     "tag @s add barks_test_ran_on" ],
                            "go_to": "after"
                          } ]
                        },
                        "after": { "run": "barks_test_throw", "lines": [ { "role": "sensei", "text": "Then go on." } ] }
                      }
                    }""");
            BarkConversationHandle talk = FileStarts.talk(stage.engine, FAILING, failing, stage.p, Map.of()).handle().orElseThrow();
            PickResult[] result = {null};
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> result[0] = pick(stage, stage.p, "I am."));
            stage.checkLater(250, () -> {
                log.detach();
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "P's pick is accepted, got " + result[0]);
                helper.assertTrue(stage.shownFrom(sensei).equals(List.of("Are you ready?", "Then go on.")), "the conversation went on, got "
                        + stage.shownFrom(sensei));
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "and finished, got " + talk.outcome());
                helper.assertTrue(stage.p.entityTags().contains("barks_test_ran_on"), "the command after the failures ran, got " + stage.p.entityTags());
                List<String> lines = log.lines;
                helper.assertTrue(lines.size() == 4, "each failure is logged once, got " + lines);
                String reply = FAILING + ": moments.ask.replies[0].run: ";
                helper.assertTrue(lines.get(0).startsWith(reply) && lines.get(0).contains("barks_test_no_such_command")
                        && lines.get(0).contains("Unknown or incomplete command"), "an unknown command says so, got " + lines.get(0));
                helper.assertTrue(lines.get(1).startsWith(reply) && lines.get(1).contains("barks_test_no_such_objective")
                        && lines.get(1).contains("Unknown scoreboard objective"), "a command that fails as it runs says why, got " + lines.get(1));
                helper.assertTrue(lines.get(2).startsWith(reply) && lines.get(2).contains("barks_test_throw") && lines.get(2).contains("threw"),
                        "a command that throws says so, got " + lines.get(2));
                helper.assertTrue(lines.get(3).startsWith(FAILING + ": moments.after.run: ") && lines.get(3).contains("threw"),
                        "a moment's command that throws is logged as its moment's, got " + lines.get(3));
            });
        });
    }

    /** The dojo's "I'm ready again." needs the predicate barks_test:has_ready_tag, checked each time greet begins. */
    @GameTest(maxTicks = 400, padding = ROOM)
    public void aPredicateByIdHidesAReply(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            stage.student(1, 3);
            helper.assertTrue(stage.talk(Map.of()).started(), "the dojo starts");
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> {
                stage.p.addTag(READY);
                pick(stage, stage.p, "What's the test?");
            });
            stage.checkLater(350, () -> {
                List<List<String>> sets = replySets(stage.transport, stage.p);
                helper.assertTrue(sets.size() == 2, "greet offered replies twice, got " + sets);
                helper.assertTrue(sets.get(0).equals(DOJO_REPLIES), "without the tag, I'm ready again. is hidden, got " + sets.get(0));
                List<String> withTheTag = new ArrayList<>(DOJO_REPLIES);
                withTheTag.add(READY_AGAIN);
                helper.assertTrue(sets.get(1).equals(withTheTag), "with it, it shows, got " + sets.get(1));
            });
        });
    }

    private static final Identifier INLINE = Identifier.fromNamespaceAndPath("barks_test", "inline");

    /** An inline predicate, decoded as the file loads, is evaluated at the player's position: here, the block under their feet. */
    @GameTest(maxTicks = 400, padding = ROOM)
    public void anInlinePredicateWorks(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            helper.setBlock(1, 1, 1, Blocks.STONE); // under P, at (1.5, 2, 1.5)
            ConversationTemplate inline = conversationFile(helper, INLINE, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "lines": [ { "role": "sensei", "text": "Where do you stand?" } ],
                          "replies": [
                            { "id": "on_gold", "text": "On gold.", "end": true,
                              "predicate": { "type": "minecraft:location_check", "offsetY": -1,
                                             "predicate": { "block": { "blocks": "minecraft:gold_block" } } } },
                            { "id": "somewhere", "text": "Somewhere.", "go_to": "ask" }
                          ]
                        }
                      }
                    }""");
            helper.assertTrue(FileStarts.talk(stage.engine, INLINE, inline, stage.p, Map.of()).started(), "it starts");
            stage.once(() -> !stage.transport.replies(stage.p).isEmpty(), () -> {
                helper.setBlock(1, 1, 1, Blocks.GOLD_BLOCK);
                pick(stage, stage.p, "Somewhere.");
            });
            stage.checkLater(300, () -> {
                List<List<String>> sets = replySets(stage.transport, stage.p);
                helper.assertTrue(sets.size() == 2, "ask offered replies twice, got " + sets);
                helper.assertTrue(sets.get(0).equals(List.of("Somewhere.")), "on stone, On gold. is hidden, got " + sets.get(0));
                helper.assertTrue(sets.get(1).equals(List.of("On gold.", "Somewhere.")), "on gold, it shows, got " + sets.get(1));
            });
        });
    }

    private static final Identifier CONDITIONS = Identifier.fromNamespaceAndPath("barks_test", "conditions");
    private static final Identifier UNREGISTERED = Identifier.fromNamespaceAndPath("barks_test", "unregistered");

    /**
     * Conditions registered in Java (by the test mod: barks_test:never and barks_test:ready) hide replies naming them, asked
     * for the player; a reply with a predicate and a condition needs both; and one naming no condition is hidden, logged once.
     */
    @GameTest(maxTicks = 600, padding = ROOM)
    public void aJavaConditionHidesAReply(GameTestHelper helper) {
        Identifier never = Identifier.fromNamespaceAndPath("barks_test", "never");
        helper.assertTrue(BarkConditions.get(never).isPresent(), "the test mod registered barks_test:never");
        helper.assertTrue(BarkConditions.get(UNREGISTERED).isEmpty(), "nothing registered barks_test:unregistered");
        IllegalArgumentException thrown = null;
        try {
            BarkConditions.register(never, player -> true);
        } catch (IllegalArgumentException e) {
            thrown = e;
        }
        helper.assertTrue(thrown != null, "registering an id again throws IllegalArgumentException");

        Stage stage = new Stage(helper);
        FileLog log = FileLog.attach(helper, 600, UNREGISTERED.toString());
        stage.run(() -> {
            stage.sensei(3, 1);
            BarksData loaded = conversationData(helper, CONDITIONS, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "lines": [ { "role": "sensei", "text": "Well?" } ],
                          "replies": [
                            { "id": "never", "text": "Never.", "end": true, "condition": "barks_test:never" },
                            { "id": "ready", "text": "Ready.", "end": true, "condition": "barks_test:ready" },
                            { "id": "both", "text": "Both.", "end": true, "predicate": "barks_test:has_ready_tag", "condition": "barks_test:never" },
                            { "id": "unregistered", "text": "Unregistered.", "end": true, "condition": "barks_test:unregistered" },
                            { "id": "again", "text": "Again.", "go_to": "ask" }
                          ]
                        }
                      }
                    }""");
            // A condition no mod registered is a problem as the file loads, but the file still loads.
            helper.assertTrue(loaded.problems().equals(List.of("data/barks_test/barks/conversations/conditions.json (pack \"barks_test\"): "
                    + "moments.ask.replies[3].condition: no mod registered the condition barks_test:unregistered, so the reply isn't offered")),
                    "the unregistered condition is a problem as the file loads, got " + loaded.problems());
            ConversationTemplate conditions = loaded.conversation(CONDITIONS).orElseThrow();
            helper.assertTrue(FileStarts.talk(stage.engine, CONDITIONS, conditions, stage.p, Map.of()).started(), "it starts");
            stage.once(() -> stage.transport.replies(stage.p).size() == 1, () -> {
                stage.p.addTag(READY);
                pick(stage, stage.p, "Again.");
            });
            stage.once(() -> stage.transport.replies(stage.p).size() == 2, () -> pick(stage, stage.p, "Again."));
            stage.checkLater(500, () -> {
                log.detach();
                List<List<String>> sets = replySets(stage.transport, stage.p);
                helper.assertTrue(sets.size() == 3, "ask offered replies three times, got " + sets);
                helper.assertTrue(sets.get(0).equals(List.of("Again.")), "without the tag, only Again. shows, got " + sets.get(0));
                helper.assertTrue(sets.get(1).equals(List.of("Ready.", "Again.")) && sets.get(2).equals(sets.get(1)),
                        "with it, Ready. shows; Both., whose condition fails though its predicate holds, doesn't, got " + sets);
                helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains(CONDITIONS.toString())
                        && log.lines.getFirst().contains("moments.ask.replies[3].condition"),
                        "the missing condition is logged once, naming the file and field, got " + log.lines);
            });
        });
    }

    private static final Identifier MISSPELLED = Identifier.fromNamespaceAndPath("barks_test", "misspelled");

    /**
     * Ruling R17: a predicate id that no pack holds and a condition that no mod registered are problems as the file loads,
     * naming its file, pack and field. The file still loads and plays, with those replies hidden.
     */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void aMisspelledPredicateOrConditionIsAProblemAsItLoads(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.sensei(3, 1);
            stage.p.addTag(READY); // so barks_test:has_ready_tag, spelled right, holds
            BarksData data = conversationData(helper, MISSPELLED, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "lines": [ { "role": "sensei", "text": "Ready?" } ],
                          "replies": [
                            { "id": "misspelled", "text": "Misspelled.", "end": true, "predicate": "barks_test:has_ready_tga" },
                            { "id": "spelled_right", "text": "Spelled right.", "end": true, "predicate": "barks_test:has_ready_tag" },
                            { "id": "unregistered", "text": "Unregistered.", "end": true, "condition": "barks_test:unregistered" },
                            { "id": "done", "text": "Done.", "end": true }
                          ]
                        }
                      }
                    }""");
            String file = "data/barks_test/barks/conversations/misspelled.json (pack \"barks_test\"): moments.ask.replies";
            helper.assertTrue(data.problems().equals(List.of(
                            file + "[0].predicate: there's no predicate barks_test:has_ready_tga, so the reply isn't offered",
                            file + "[2].condition: no mod registered the condition barks_test:unregistered, so the reply isn't offered")),
                    "each missing id is a problem as the file loads, got " + data.problems());
            helper.assertTrue(data.conversation(MISSPELLED).isPresent(), "the file still loads");
            helper.assertTrue(FileStarts.talk(stage.engine, MISSPELLED, data.conversation(MISSPELLED).orElseThrow(), stage.p, Map.of()).started(),
                    "it starts");
            stage.checkLater(100, () -> {
                List<List<String>> sets = replySets(stage.transport, stage.p);
                helper.assertTrue(sets.equals(List.of(List.of("Spelled right.", "Done."))),
                        "the replies whose predicate or condition is missing are hidden, got " + sets);
            });
        });
    }

    private static final String KEPT_PACK = "barks_test_kept";
    private static final Identifier KEPT = Identifier.fromNamespaceAndPath("barks_test", "kept");

    /**
     * Review Focus 4: a predicate a playing conversation's reply names is removed by a reload. The reply is hidden, the
     * conversation plays on, and the problem is logged once for the predicate under each reload's definitions.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200, padding = ROOM)
    public void aMissingPredicateHidesItsReply(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        Stage stage = new Stage(helper);
        FileLog log = FileLog.attach(helper, 1200, KEPT.toString());
        writePack(server, KEPT_PACK, "a predicate a reload removes", "data/barks_test/predicate/kept.json",
                "{\"type\": \"minecraft:entity_properties\", \"entity\": \"this\", \"predicate\": {\"minecraft:entity_type\": \"minecraft:player\"}}");
        BarkConversationHandle[] talk = {null};
        helper.runAfterDelay(1200 - 3, stage::end);
        cleanUpIfFailed(helper, KEPT_PACK, 1200, () -> stage.run(() -> {
            run(helper, "reload");
            helper.assertTrue(predicate(server, KEPT).isPresent(), "the reload has not loaded barks_test:kept");
            stage.sensei(3, 1);
            ConversationTemplate kept = conversationFile(helper, KEPT, """
                    {
                      "start": "ask",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "ask": {
                          "lines": [ { "role": "sensei", "text": "Still here?" } ],
                          "replies": [
                            { "id": "kept", "text": "Kept.", "end": true, "predicate": "barks_test:kept" },
                            { "id": "again", "text": "Again.", "go_to": "ask" },
                            { "id": "done", "text": "Done.", "end": true }
                          ]
                        }
                      }
                    }""");
            talk[0] = FileStarts.talk(stage.engine, KEPT, kept, stage.p, Map.of()).handle().orElseThrow();
        }));
        int[] step = {0};
        helper.succeedWhen(() -> {
            List<List<String>> sets = replySets(stage.transport, stage.p);
            switch (step[0]) {
                case 0 -> {
                    helper.assertTrue(sets.size() == 1, "ask has not offered its replies yet, got " + sets);
                    helper.assertTrue(sets.get(0).equals(List.of("Kept.", "Again.", "Done.")), "with the predicate, Kept. shows, got " + sets);
                    deletePack(server, KEPT_PACK);
                    run(helper, "reload");
                    helper.assertTrue(predicate(server, KEPT).isEmpty(), "the reload removed barks_test:kept");
                    helper.assertTrue(pick(stage, stage.p, "Again.") == PickResult.ACCEPTED, "P picks Again.");
                    step[0] = 1;
                }
                case 1 -> {
                    helper.assertTrue(sets.size() == 2, "ask has not offered its replies again yet, got " + sets);
                    helper.assertTrue(sets.get(1).equals(List.of("Again.", "Done.")), "without the predicate, Kept. is hidden, got " + sets.get(1));
                    helper.assertTrue(pick(stage, stage.p, "Again.") == PickResult.ACCEPTED, "P picks Again. again");
                    step[0] = 2;
                }
                case 2 -> {
                    helper.assertTrue(sets.size() == 3, "ask has not offered its replies a third time yet, got " + sets);
                    helper.assertTrue(sets.get(2).equals(List.of("Again.", "Done.")), "it is still hidden, got " + sets.get(2));
                    helper.assertTrue(pick(stage, stage.p, "Done.") == PickResult.ACCEPTED, "P picks Done.");
                    step[0] = 3;
                }
                default -> {
                    helper.assertTrue(talk[0].outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the conversation played on to its end, got "
                            + talk[0].outcome());
                    log.detach();
                    helper.assertTrue(!log.lines.isEmpty() && log.lines.stream().allMatch(line -> line.contains("moments.ask.replies[0].predicate")),
                            "the missing predicate is logged, naming the field, got " + log.lines);
                    // Other tests here reload too: a line for each reload's definitions at most, not one for each check.
                    Set<BarksData> under = Collections.newSetFromMap(new IdentityHashMap<>());
                    under.addAll(log.under);
                    helper.assertTrue(under.size() == log.lines.size(), "it is logged once per reload, got " + log.lines);
                    stage.end();
                    return;
                }
            }
            helper.assertTrue(false, "step " + step[0] + " is next");
        });
    }

    /** The predicate a data pack holds with this id, as the server has it now. */
    private static Optional<?> predicate(MinecraftServer server, Identifier id) {
        return server.reloadableRegistries().lookup().lookup(Registries.PREDICATE)
                .flatMap(predicates -> predicates.get(ResourceKey.create(Registries.PREDICATE, id)));
    }

    private static final Identifier ALL_CHECKED = Identifier.fromNamespaceAndPath("barks_test", "all_checked");

    /** As in Java: when no reply passes its check, the moment goes on to its time limit's at once, offering nothing. */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void everyCheckFailingGoesToTheTimeLimit(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Villager sensei = stage.sensei(3, 1);
            ConversationTemplate allChecked = conversationFile(helper, ALL_CHECKED, """
                    {
                      "start": "greet",
                      "roles": { "sensei": { "tag": "dojo_sensei" } },
                      "moments": {
                        "greet": {
                          "lines": [ { "role": "sensei", "text": "Speak." } ],
                          "replies": [
                            { "id": "a", "text": "A", "end": true, "predicate": "barks_test:has_ready_tag" },
                            { "id": "b", "text": "B", "end": true,
                              "predicate": { "type": "minecraft:entity_properties", "entity": "this",
                                             "predicate": { "minecraft:entity_type": "minecraft:villager" } } }
                          ],
                          "time_limit": { "ticks": 1000, "go_to": "silence" }
                        },
                        "silence": { "lines": [ { "role": "sensei", "text": "Nothing to say?" } ] }
                      }
                    }""");
            BarkConversationHandle talk = FileStarts.talk(stage.engine, ALL_CHECKED, allChecked, stage.p, Map.of()).handle().orElseThrow();
            stage.checkLater(200, () -> {
                helper.assertTrue(stage.transport.replies(stage.p).isEmpty(), "P is offered no replies, got " + replySets(stage.transport, stage.p));
                helper.assertTrue(stage.shownFrom(sensei).equals(List.of("Speak.", "Nothing to say?")), "greet goes on to silence without "
                        + "waiting out its time limit, got " + stage.shownFrom(sensei));
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "and the conversation finishes, got " + talk.outcome());
            });
        });
    }

    private static final Identifier BANTER = Identifier.fromNamespaceAndPath("barks_test", "banter");

    /**
     * The banter's reply runs its command as whoever picks it, in the pick, before the reply's own line: the scene plays at a
     * place, for no one player, so here a second player picks.
     */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void aSceneReplyRunsItsCommand(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer picker = stage.transport.player(helper, 2.5, 2, 2.5, true, true);
            stage.spawn(EntityTypes.VILLAGER, 3, 1, "banter_guard");
            Villager farmer = stage.spawn(EntityTypes.VILLAGER, 1, 3, "banter_farmer");
            List<Boolean> carriedOnAsSaid = new CopyOnWriteArrayList<>();
            List<String> said = watchAsSaid(farmer, () -> picker.entityTags().contains("barks_test_carried_on"), carriedOnAsSaid);
            BarkStart<BarkSceneHandle> start = FileStarts.play(stage.engine, BANTER, helper.getLevel(), stage.p.position(), null, Map.of());
            helper.assertTrue(start.started(), "the banter starts at a place, got " + start);
            PickResult[] result = {null};
            stage.once(() -> !stage.transport.replies(picker).isEmpty(), () -> result[0] = pick(stage, picker, "Carry on."));
            stage.checkLater(250, () -> {
                WATCHERS.remove(farmer.getUUID());
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "the second player's pick is accepted, got " + result[0]);
                helper.assertTrue(picker.entityTags().contains("barks_test_carried_on"), "the picker is tagged, got " + picker.entityTags());
                helper.assertTrue(!stage.p.entityTags().contains("barks_test_carried_on"), "the other player isn't, got " + stage.p.entityTags());
                helper.assertTrue(said.equals(List.of("Too quiet.", "Will do.")), "the farmer said its line and the reply's, got " + said);
                helper.assertTrue(carriedOnAsSaid.equals(List.of(false, true)), "the picker was tagged before the reply's own line started, got "
                        + carriedOnAsSaid);
            });
        });
    }
}
