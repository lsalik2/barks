package net.slk.barks.test;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.Barks;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.BarksDataLoader;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.CheckContext;
import net.slk.barks.core.data.CheckSpec;
import net.slk.barks.core.data.Checks;
import net.slk.barks.core.data.ConversationTemplate;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.MarkRef;
import net.slk.barks.core.data.Marks;
import net.slk.barks.core.data.SceneTemplate;
import net.slk.barks.core.data.StartContext;
import net.slk.barks.core.memory.Memory;
import net.slk.barks.core.memory.MemoryScope;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.trigger.RightClicks.Answer;
import net.slk.barks.fabric.BarksFabric;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.jspecify.annotations.Nullable;

/**
 * Game tests of 0.13.0's memory: what a conversation records as it plays (a meeting as it starts, each pick and its finish,
 * for its player and for its entity speakers) and a file scene's picks; how it lasts, through an NPC saved and loaded, the
 * player's death and a reload; the Java API's thread rule and marks; what a conversation file does with memory: its start
 * choices, its lines' checks, the marks its replies, moments and endings set, and its hand-offs; and the commands that set
 * marks, which a trigger's checks read at the next visit, and that show and clear a memory.
 *
 * <p>Each test's conversations play on Barks' own engine, started with {@code Barks}, or with {@link FileStarts} for a file
 * started as a trigger would, with a {@link StartContext}, for players who join as a client
 * without Barks would (see {@link Client}): lines and replies come to them in chat, where a click picks. A test that starts
 * a file names each role's speaker, so no search for a role reaches another test's entities. Everything a test puts in the
 * world goes again as it ends (see {@link Room}).
 */
public class BarksMemoryTests {
    /** The environment of tests that reload, as BarksDataTests names it: tests of one environment run together, apart. */
    private static final String RELOAD = "barks_test:reload";
    /** The id the Java conversations here are given, so their picks and their finish are remembered. */
    private static final Identifier LESSON = test("lesson");
    private static final Identifier DOJO = test("dojo");
    private static final Identifier BANTER = test("banter");
    private static final Identifier HELPED = test("helped");

    private static Identifier test(String path) {
        return Identifier.fromNamespaceAndPath("barks_test", path);
    }

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /** A conversation of one line, which ends after it. */
    private static BarkConversation.Builder farewell(Entity speaker) {
        return BarkConversation.builder("bye").moment(BarkMoment.builder("bye").then(speaker, line("Farewell.")).end().build());
    }

    /**
     * The guide's dojo, with one speaker: greet offers ready, which leads to test, what, which leads to explain and back to
     * greet, and not, which leads to goodbye. Test and goodbye end it.
     */
    private static BarkConversation.Builder dojo(Entity sensei) {
        BarkReplies replies = BarkReplies.of(BarkReply.of("ready", Component.literal("I'm ready.")).goTo("test"),
                BarkReply.of("what", Component.literal("What's the test?")).goTo("explain"),
                BarkReply.of("not", Component.literal("Not yet.")).goTo("goodbye"));
        return BarkConversation.builder("greet")
                .moment(BarkMoment.builder("greet").then(sensei, line("Ready for your test?")).replies(replies).build())
                .moment(BarkMoment.builder("explain").then(sensei, line("Three strikes.")).next("greet").build())
                .moment(BarkMoment.builder("goodbye").then(sensei, line("Come back when you are.")).end().build())
                .moment(BarkMoment.builder("test").then(sensei, line("Then begin.")).end().build());
    }

    /**
     * A player who joins as a client without Barks would, through a channel of its own: Barks' lines and replies come to it in
     * chat, and {@link #pick} clicks a reply there.
     */
    static final class Client extends ServerPlayer {
        private final List<Component> chats = new CopyOnWriteArrayList<>();

        Client(MinecraftServer server, ServerLevel level, CommonListenerCookie cookie) {
            super(server, level, cookie.gameProfile(), cookie.clientInformation());
        }

        @Override
        public void sendSystemMessage(Component message) {
            chats.add(message);
        }

        /** The messages sent to the player's chat, in order. */
        List<Component> chats() {
            return List.copyOf(chats);
        }

        /**
         * Clicks the reply with this text in chat, latest set first, as the click's {@code /bark reply} asks Barks' engine:
         * only the set still open takes it.
         */
        PickResult pick(String text) {
            PickResult result = PickResult.CLOSED;
            for (Component chat : List.copyOf(chats).reversed()) {
                for (Component part : chat.getSiblings()) {
                    if (part.getString().equals("[" + text + "]") && part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand click) {
                        String[] words = click.command().split(" "); // "/bark reply <set> <index>"
                        result = ((BarkEngine) BarkServices.get()).pickReply(this, Integer.parseInt(words[2]), Integer.parseInt(words[3]), true);
                        if (result == PickResult.ACCEPTED) {
                            return result;
                        }
                    }
                }
            }
            return result;
        }
    }

    /**
     * What one test puts in the world: villagers and players. As it ends, its villagers stop, which ends their conversations
     * and scenes, its players leave the game and its villagers go. A test that times out ends it too, just before.
     * BarksTriggersTests' rooms are these too.
     */
    static final class Room {
        private final GameTestHelper helper;
        private final List<Villager> villagers = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();
        /** The lines each villager of the room started, by its UUID, kept after the room ends for the checks still running. */
        private final Map<UUID, List<String>> said = new HashMap<>();
        private boolean ended;

        Room(GameTestHelper helper, int maxTicks) {
            this.helper = helper;
            helper.runAfterDelay(maxTicks - 3, this::end);
        }

        /** Spawns a villager, whose lines are kept as they start (see {@link #said}). */
        Villager villager(int x, int z) {
            Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, x, 2, z);
            villagers.add(villager);
            List<String> lines = new CopyOnWriteArrayList<>();
            said.put(villager.getUUID(), lines);
            SAID.put(villager.getUUID(), lines);
            return villager;
        }

        /** Spawns a villager tagged {@code smith}, as the test pack's smith is played by. */
        Villager smith(int x, int z) {
            Villager smith = villager(x, z);
            smith.addTag("smith");
            return smith;
        }

        /** The texts of the lines a villager of the room started, in order. */
        List<String> said(Villager villager) {
            return List.copyOf(said.get(villager.getUUID()));
        }

        /** Joins a client without Barks, standing at this spot of the test. */
        Client player(String name, double x, double z) {
            return join(name, x, z, null);
        }

        /**
         * Joins a client whose answer to the handshake was this protocol, as the real join records it, standing at this spot
         * of the test.
         */
        Client player(String name, double x, double z, int protocol) {
            return join(name, x, z, protocol);
        }

        private Client join(String name, double x, double z, @Nullable Integer protocol) {
            Client player = joinClient(helper.getLevel(), name, helper.absoluteVec(new Vec3(x, 2, z)), protocol);
            players.add(player);
            return player;
        }

        /** Takes a player who respawned as another: the new one leaves as the room ends. */
        void respawned(ServerPlayer before, ServerPlayer after) {
            players.remove(before);
            players.add(after);
        }

        /** Runs the test's setup. If it fails, the room ends at once. */
        void run(Runnable setup) {
            try {
                setup.run();
            } catch (RuntimeException | Error e) {
                end();
                throw e;
            }
        }

        /** Succeeds on the first tick the checks pass, ending the room first. */
        void succeedWhen(Runnable checks) {
            helper.succeedWhen(() -> {
                checks.run();
                end();
            });
        }

        /** Ends the room and succeeds now. */
        void succeed() {
            end();
            helper.succeed();
        }

        void end() {
            if (ended) {
                return;
            }
            ended = true;
            villagers.forEach(Barks::stop);
            players.forEach(player -> helper.getLevel().getServer().getPlayerList().remove(player));
            villagers.forEach(Entity::discard);
            villagers.forEach(villager -> SAID.remove(villager.getUUID()));
        }
    }

    /**
     * Joins a client to the server through a channel of its own, standing at a spot of a level: a client without Barks, which
     * gets Barks' lines and replies in chat, or, with a protocol, one whose answer to the handshake was that protocol, as the
     * real join records it. Rooms join their players with it, and a client check its second player. Called on the server
     * thread; the caller has the player leave.
     *
     * @param protocol the protocol the client answered, or null for a client without Barks
     */
    static Client joinClient(ServerLevel level, String name, Vec3 at, @Nullable Integer protocol) {
        MinecraftServer server = level.getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        Client player = new Client(server, level, cookie);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        if (protocol != null) {
            BarksFabric.protocols().answered(connection, protocol);
        }
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.snapTo(at);
        return player;
    }

    /** The lines each villager of a room in play started, by its UUID, so no test sees another's lines, whatever their range. */
    private static final Map<UUID, List<String>> SAID = new ConcurrentHashMap<>();

    // Registered once for the whole run, as listeners are global.
    static {
        BarkEvents.registerStarted(line -> line.speaker().entity().map(entity -> SAID.get(entity.getUUID()))
                .ifPresent(said -> said.add(line.bark().text().getString())));
    }

    @GameTest
    public void aMeetingIsRecordedAsAConversationStarts(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Villager stranger = room.villager(5, 1);
            Client p = room.player("test-memory-meets", 2, 2);
            helper.assertTrue(!BarkMemory.hasMet(villager, p), "before they talk, the villager hasn't met P");
            BarkConversationHandle talk = Barks.talk(dojo(villager).build(), p);
            helper.assertTrue(talk.moment().equals(Optional.of("greet")), "the conversation plays, at greet, got " + talk.moment() + ", "
                    + talk.outcome());
            helper.assertTrue(BarkMemory.hasMet(villager, p), "once it plays, the villager has met P");
            helper.assertTrue(!BarkMemory.hasMet(stranger, p), "a villager not in it hasn't");
            room.succeed();
        });
    }

    @GameTest(maxTicks = 300)
    public void aFinishIsRecordedOnlyAtAnEnd(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Villager other = room.villager(6, 1);
            Client p = room.player("test-memory-ends", 1.5, 2.5);
            Client q = room.player("test-memory-cut", 6.5, 2.5);
            BarkConversationHandle ends = Barks.talk(farewell(villager).id(LESSON).build(), p);
            BarkConversationHandle cut = Barks.talk(farewell(other).id(LESSON).build(), q);
            helper.runAfterDelay(5, cut::cancel); // partway: its line is showing
            room.succeedWhen(() -> {
                helper.assertTrue(ends.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "P's conversation has not reached its end, got "
                        + ends.outcome());
                helper.assertTrue(cut.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "Q's is cancelled, got " + cut.outcome());
                helper.assertTrue(BarkMemory.shared(p).finished(LESSON), "P's shared memory has it finished");
                helper.assertTrue(BarkMemory.of(villager, p).finished(LESSON), "and so has the villager's memory of P");
                helper.assertTrue(!BarkMemory.shared(q).finished(LESSON), "a cancelled one isn't finished in Q's shared memory");
                helper.assertTrue(!BarkMemory.of(other, q).finished(LESSON), "nor in its villager's");
                helper.assertTrue(BarkMemory.hasMet(other, q), "though that villager has met Q");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void picksAreRecordedForThePicker(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager sensei = room.villager(1, 1);
            Villager nameless = room.villager(6, 1);
            Client p = room.player("test-memory-picks", 1.5, 2.5);
            Client q = room.player("test-memory-noid", 6.5, 2.5);
            Barks.talk(dojo(sensei).id(LESSON).build(), p);
            Barks.talk(dojo(nameless).build(), q);
            boolean[] picked = {false, false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("I'm ready.") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                    picked[0] = true;
                }
                if (!picked[1]) {
                    helper.assertTrue(q.pick("I'm ready.") == PickResult.ACCEPTED, "Q has not been shown greet's replies yet");
                    picked[1] = true;
                }
                helper.assertTrue(BarkMemory.shared(p).picked(LESSON, "greet", "ready"), "P's shared memory has the pick");
                helper.assertTrue(BarkMemory.of(sensei, p).picked(LESSON, "greet", "ready"), "and so has the sensei's memory of P");
                helper.assertTrue(!BarkMemory.shared(p).picked(LESSON, "greet", "what"), "only the reply picked is");
                Memory shared = MemoryScope.shared(q).read();
                helper.assertTrue(shared.equals(Memory.EMPTY), "a conversation with no id leaves Q's shared memory empty, got " + shared);
                Memory npc = MemoryScope.of(BarkSpeaker.of(nameless), q).read();
                helper.assertTrue(npc.equals(Memory.EMPTY.withMet()), "and its villager's memory of Q only the meeting, got " + npc);
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void pickedStaysTrueThroughALoop(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager sensei = room.villager(1, 1);
            Client p = room.player("test-memory-loop", 1.5, 2.5);
            Barks.talk(dojo(sensei).id(LESSON).build(), p);
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("What's the test?") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(p.pick("I'm ready.") == PickResult.ACCEPTED, "explain has not led back to greet's replies yet");
                    step[0] = 2;
                }
                for (String reply : List.of("what", "ready")) {
                    helper.assertTrue(BarkMemory.shared(p).picked(LESSON, "greet", reply), "P's shared memory has " + reply + " picked");
                    helper.assertTrue(BarkMemory.of(sensei, p).picked(LESSON, "greet", reply), "the sensei's memory of P has " + reply + " picked");
                }
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aFileConversationIsRememberedByItsId(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager sensei = room.villager(3, 1);
            Villager student = room.villager(1, 3);
            Client p = room.player("test-memory-dojo", 1.5, 1.5);
            BarkStart<BarkConversationHandle> start = Barks.talk(DOJO, p, Map.of("sensei", BarkSpeaker.of(sensei), "student",
                    BarkSpeaker.of(student)));
            helper.assertTrue(start.started(), "the dojo starts, got " + start);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("I'm ready.") == PickResult.ACCEPTED, "P has not been shown greet's replies yet");
                    picked[0] = true;
                }
                // A file's reply is known by the id it names.
                helper.assertTrue(BarkMemory.shared(p).picked(DOJO, "greet", "ready"), "P's shared memory has the pick under the file's id");
                helper.assertTrue(BarkMemory.of(sensei, p).picked(DOJO, "greet", "ready"), "and so has the sensei's memory of P");
                helper.assertTrue(BarkMemory.of(student, p).picked(DOJO, "greet", "ready"), "and the student's");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aFileScenesPicksAreRemembered(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager guard = room.villager(3, 1);
            Villager farmer = room.villager(1, 3);
            Client p = room.player("test-memory-banter", 1.5, 1.5);
            BarkStart<BarkSceneHandle> start = Barks.play(BANTER, p, Map.of("guard", BarkSpeaker.of(guard), "farmer", BarkSpeaker.of(farmer)));
            helper.assertTrue(start.started(), "the banter starts, got " + start);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Carry on.") == PickResult.ACCEPTED, "P has not been shown the banter's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(BarkMemory.shared(p).picked(BANTER, "answer", "carry_on"), "P's shared memory has the pick under the scene's "
                        + "id and its step's name");
                helper.assertTrue(BarkMemory.of(farmer, p).picked(BANTER, "answer", "carry_on"), "and so has the farmer's memory of P");
                helper.assertTrue(BarkMemory.of(guard, p).picked(BANTER, "answer", "carry_on"), "and the guard's");
            });
        });
    }

    /** Review Focus 5: an NPC's chunk unloads and loads again, or the server restarts. Its memory is saved and loaded with it. */
    @GameTest
    public void npcMemorySurvivesSavingAndLoading(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-saved", 2, 2);
            Barks.talk(dojo(villager).build(), p).cancel();
            BarkMemory.of(villager, p).mark(HELPED);
            helper.assertTrue(BarkMemory.hasMet(villager, p), "the villager has met P");

            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
            villager.saveWithoutId(out);
            CompoundTag saved = out.buildResult();
            CompoundTag attachments = saved.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
            helper.assertTrue(attachments.contains("barks:npc_memory"), "the villager's memory is saved with it, got " + attachments);
            Villager loaded = EntityTypes.VILLAGER.create(helper.getLevel(), EntitySpawnReason.LOAD);
            helper.assertTrue(loaded != null, "a villager is made to load into");
            loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), saved));
            helper.assertTrue(BarkMemory.hasMet(loaded, p), "the villager loaded from it has met P");
            helper.assertTrue(BarkMemory.of(loaded, p).hasMark(HELPED), "and has the mark");
            room.succeed();
        });
    }

    /**
     * An NPC's memory of one player changes in place, without a copy of its memory of the others, and its memories read before
     * the change stay as they were read. The change is still saved with the NPC, beside the others, and a villager loaded from
     * the save has a memory of its own to change.
     */
    @GameTest
    public void npcMemorySurvivesSavingTheNpc(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-saved-p", 2, 2);
            Client q = room.player("test-memory-saved-q", 3, 2);
            BarkMemory.of(villager, p).mark(MARK);
            BarkMemory.of(villager, q).mark(MARK);
            Map<UUID, Memory> before = MemoryScope.store().npcAll(villager);
            BarkMemory.of(villager, p).mark(OTHER_MARK);
            helper.assertTrue(!before.get(p.getUUID()).marks().contains(OTHER_MARK),
                    "the NPC's memories read before the change stay as they were read, got " + before);

            Villager loaded = savedAndLoaded(helper, villager);
            helper.assertTrue(BarkMemory.of(loaded, p).hasMark(MARK) && BarkMemory.of(loaded, p).hasMark(OTHER_MARK),
                    "the villager loaded from the save remembers P, the change included");
            helper.assertTrue(BarkMemory.of(loaded, q).hasMark(MARK) && !BarkMemory.of(loaded, q).hasMark(OTHER_MARK),
                    "and remembers Q as Q was left");

            BarkMemory.of(loaded, q).mark(OTHER_MARK);
            helper.assertTrue(!BarkMemory.of(villager, q).hasMark(OTHER_MARK),
                    "a change to the loaded villager's memory leaves the first villager's alone");
            helper.assertTrue(BarkMemory.of(savedAndLoaded(helper, loaded), q).hasMark(OTHER_MARK),
                    "and the loaded villager saves its change too");
            room.succeed();
        });
    }

    /**
     * Clearing an NPC's last entry, for each player it remembered, takes its memory off it: its save holds no
     * {@code barks:npc_memory}, and a villager loaded from the save remembers no one.
     */
    @GameTest
    public void npcMemoryClearedForEveryPlayerIsNotSaved(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-cleared-p", 2, 2);
            Client q = room.player("test-memory-cleared-q", 3, 2);
            BarkMemory.of(villager, p).mark(MARK);
            BarkMemory.of(villager, q).mark(MARK);
            BarkMemory.of(villager, p).clearMark(MARK);
            helper.assertTrue(savedAttachments(helper, villager).contains("barks:npc_memory"),
                    "with P's entry cleared, the villager still saves its memory of Q");
            // As /bark memory <player> clear npc <npc> clears it.
            MemoryScope.store().clearNpc(villager, q.getUUID());
            CompoundTag attachments = savedAttachments(helper, villager);
            helper.assertTrue(!attachments.contains("barks:npc_memory"), "with no entry left, the villager saves no memory, got "
                    + attachments);
            helper.assertTrue(MemoryScope.store().npcAll(savedAndLoaded(helper, villager)).isEmpty(),
                    "and a villager loaded from the save remembers no one");
            room.succeed();
        });
    }

    /** Saves a villager with its save method, as its chunk saves it, and loads the save into a new villager, outside the level. */
    private static Villager savedAndLoaded(GameTestHelper helper, Villager villager) {
        CompoundTag saved = saved(helper, villager);
        Villager loaded = EntityTypes.VILLAGER.create(helper.getLevel(), EntitySpawnReason.LOAD);
        helper.assertTrue(loaded != null, "a villager is made to load into");
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), saved));
        return loaded;
    }

    /** Saves a villager with its save method, as its chunk saves it. */
    private static CompoundTag saved(GameTestHelper helper, Villager villager) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        helper.assertTrue(villager.save(out), "the villager is saved");
        return out.buildResult();
    }

    /** The attachments a villager's save holds, by id. */
    private static CompoundTag savedAttachments(GameTestHelper helper, Villager villager) {
        return saved(helper, villager).getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
    }

    @GameTest
    public void sharedMemoryStaysThroughDeath(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Client p = room.player("test-memory-death", 2, 2);
            BarkMemory.shared(p).mark(HELPED);
            // A player can't be hurt until their client says it has loaded the world, as a real one does after joining.
            p.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
            p.kill(helper.getLevel());
            helper.assertTrue(p.isDeadOrDying(), "P is killed");
            ServerPlayer respawned = helper.getLevel().getServer().getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);
            room.respawned(p, respawned);
            helper.assertTrue(respawned != p && respawned.getUUID().equals(p.getUUID()), "P respawns as a new player, with P's UUID");
            helper.assertTrue(BarkMemory.shared(respawned).hasMark(HELPED), "the respawned player still has the mark");
            room.succeed();
        });
    }

    /** Runs an action on another thread, and gives what it threw, or null if it threw nothing. */
    private static Throwable thrownOffThread(Runnable action) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                action.run();
                return null;
            } catch (Throwable e) {
                return e;
            }
        }).join();
    }

    @GameTest
    public void memoryNeedsTheServerThread(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Client p = room.player("test-memory-thread", 2, 2);
            BarkMemory memory = BarkMemory.shared(p);
            Throwable shared = thrownOffThread(() -> BarkMemory.shared(p));
            helper.assertTrue(shared instanceof IllegalStateException, "BarkMemory.shared off the server thread is refused, got " + shared);
            Throwable read = thrownOffThread(() -> memory.hasMark(HELPED));
            helper.assertTrue(read instanceof IllegalStateException, "and so is reading one made on it, got " + read);
            room.succeed();
        });
    }

    @GameTest
    public void javaSetsAndClearsMarks(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-marks", 2, 2);
            BarkMemory npc = BarkMemory.of(villager, p);
            npc.mark(HELPED);
            helper.assertTrue(BarkMemory.of(villager, p).hasMark(HELPED), "the villager's memory of P has the mark");
            helper.assertTrue(!BarkMemory.shared(p).hasMark(HELPED), "P's shared memory hasn't");
            npc.clearMark(HELPED);
            helper.assertTrue(!npc.hasMark(HELPED), "clearMark takes it away");
            BarkMemory shared = BarkMemory.shared(p);
            shared.mark(HELPED);
            helper.assertTrue(shared.hasMark(HELPED) && !npc.hasMark(HELPED), "a shared mark is P's alone, not the villager's");
            shared.clearMark(HELPED);
            helper.assertTrue(!shared.hasMark(HELPED), "and clearMark takes it away too");
            room.succeed();
        });
    }

    /** Memory survives a reload. It reloads, so it runs with the other tests that do. */
    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void memorySurvivesAReload(GameTestHelper helper) {
        Room room = new Room(helper, 1200);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-reload", 2, 2);
            BarkMemory.shared(p).mark(HELPED);
            Barks.talk(dojo(villager).build(), p).cancel();
            BarksData before = Definitions.current();
            MinecraftServer server = helper.getLevel().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "reload");
            room.succeedWhen(() -> {
                helper.assertTrue(Definitions.current() != before, "the reload has not finished");
                helper.assertTrue(BarkMemory.shared(p).hasMark(HELPED), "P's shared memory still has the mark");
                helper.assertTrue(BarkMemory.hasMet(villager, p), "and the villager still has met P");
            });
        });
    }

    private static final Identifier MARK = test("m");
    private static final Identifier OTHER_MARK = test("n");

    private static List<CheckSpec> checks(String... json) {
        return Arrays.stream(json)
                .map(text -> CheckSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).getOrThrow())
                .toList();
    }

    private static CheckContext context(ServerPlayer player, Entity npc, Map<String, BarkSpeaker> roles) {
        return new CheckContext(player, npc, roles, "memory test");
    }

    @GameTest
    public void memoryChecksReadTheRightScope(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-scope", 2, 2);
            BarkMemory.shared(p).mark(MARK);
            CheckContext withNpc = context(p, villager, Map.of());
            CheckContext noNpc = context(p, null, Map.of());
            String shared = "{\"mark\": \"barks_test:m\", \"shared\": true}";
            String own = "{\"mark\": \"barks_test:m\"}";
            helper.assertTrue(Checks.all(checks(shared), withNpc), "the shared mark holds as a shared check");
            helper.assertTrue(!Checks.all(checks(own), withNpc), "and doesn't hold in the NPC's memory");
            helper.assertTrue(Checks.all(checks(own), noNpc), "with no NPC, an unshared check reads the shared memory");
            helper.assertTrue(!Checks.all(checks("{\"met\": true}"), noNpc), "but met with no NPC is false");
            helper.assertTrue(Checks.all(checks("{\"met\": false}"), noNpc), "so met: false holds");
            helper.assertTrue(Checks.all(checks("{\"met\": false}", own.replace("m\"", "m\", \"shared\": true")), withNpc),
                    "a list holds when every check does");
            room.succeed();
        });
    }

    @GameTest
    public void aRoleNamesWhoseMemory(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager smith = room.villager(1, 1);
            Villager other = room.villager(4, 1);
            Client p = room.player("test-memory-role", 2, 2);
            BarkMemory.of(smith, p).mark(MARK);
            Barks.talk(farewell(smith).build(), p).cancel();
            CheckContext ctx = context(p, other, Map.of("smith", BarkSpeaker.of(smith)));
            helper.assertTrue(Checks.all(checks("{\"met\": true, \"role\": \"smith\"}"), ctx), "the smith has met P");
            helper.assertTrue(!Checks.all(checks("{\"met\": true}"), ctx), "this NPC, the other villager, hasn't");
            helper.assertTrue(Checks.all(checks("{\"mark\": \"barks_test:m\", \"role\": \"smith\"}"), ctx), "the smith's mark holds");
            helper.assertTrue(!Checks.all(checks("{\"mark\": \"barks_test:m\"}"), ctx), "this NPC has none");
            room.succeed();
        });
    }

    @GameTest
    public void notAndHolding(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Client p = room.player("test-memory-holding", 2, 2);
            CheckContext ctx = context(p, null, Map.of());
            List<CheckSpec> notDiamond = checks("{\"not\": {\"holding\": \"minecraft:diamond\"}}");
            List<CheckSpec> sword = checks("{\"holding\": \"#minecraft:swords\"}");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND));
            helper.assertTrue(!Checks.all(notDiamond, ctx), "not-holding a diamond fails while one is in the main hand");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.DIAMOND));
            helper.assertTrue(Checks.all(notDiamond, ctx), "and holds when it is in the off hand");
            helper.assertTrue(!Checks.all(sword, ctx), "an empty hand holds no sword");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            helper.assertTrue(Checks.all(sword, ctx), "an iron sword is in the swords tag");
            room.succeed();
        });
    }

    @GameTest
    public void marksSetAndClear(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-memory-apply", 2, 2);
            BarkMemory npc = BarkMemory.of(villager, p);
            npc.mark(OTHER_MARK);
            CheckContext ctx = context(p, villager, Map.of());
            Marks.apply(List.of(new MarkRef(MARK, false, Optional.empty())), List.of(new MarkRef(OTHER_MARK, false, Optional.empty())), ctx);
            helper.assertTrue(npc.hasMark(MARK) && !npc.hasMark(OTHER_MARK), "the NPC's memory has a and not b");
            helper.assertTrue(!BarkMemory.shared(p).hasMark(MARK), "the shared memory is untouched");
            Marks.apply(List.of(new MarkRef(OTHER_MARK, true, Optional.empty())), List.of(), ctx);
            helper.assertTrue(BarkMemory.shared(p).hasMark(OTHER_MARK), "a shared mark goes to the shared memory");
            room.succeed();
        });
    }

    /** Collects what the log says at warning level and above. */
    private static final class LogCollector extends AbstractAppender {
        final List<String> messages = new CopyOnWriteArrayList<>();

        LogCollector() {
            super("BarksMemoryTests", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    @GameTest
    public void aThrowingConditionFails(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Client p = room.player("test-memory-throws", 2, 2);
            BarkConditions.register(test("explodes"), player -> {
                throw new IllegalStateException("on purpose");
            });
            Logger root = (Logger) LogManager.getRootLogger();
            LogCollector log = new LogCollector();
            log.start();
            root.addAppender(log);
            boolean holds;
            try {
                holds = Checks.all(checks("{\"condition\": \"barks_test:explodes\"}"), context(p, null, Map.of()));
            } finally {
                root.removeAppender(log);
                log.stop();
            }
            helper.assertTrue(!holds, "a condition that throws counts as failing");
            helper.assertTrue(log.messages.stream().anyMatch(message -> message.contains("memory test")),
                    "the log names where the check was written, got " + log.messages);
            room.succeed();
        });
    }

    private static final Identifier SMITH = test("smith");
    private static final Identifier HELPED_SMITH = test("helped_smith");

    /** Barks' own engine, which {@code Barks} and the commands start files on. */
    private static BarkEngine engine() {
        return (BarkEngine) BarkServices.get();
    }

    /** Loads a conversation file a test writes, as the loader does, so it is checked as any file is. */
    private static ConversationTemplate conversationFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.CONVERSATION, id, "barks_test",
                "data/barks_test/barks/conversations/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.problems().isEmpty(), "the test's conversation loads, got " + data.problems());
        return data.conversation(id).orElseThrow();
    }

    /** Starts the test pack's smith with a player, the villager playing the smith. */
    private static BarkConversationHandle talkToSmith(GameTestHelper helper, Client player, Villager smith, StartContext start) {
        BarkStart<BarkConversationHandle> talk = FileStarts.talk(engine(), SMITH, player, Map.of("smith", BarkSpeaker.of(smith)), start);
        helper.assertTrue(talk.started(), "the smith talks with " + player.getName().getString() + ", got " + talk);
        return talk.handle().orElseThrow();
    }

    /** Starts a conversation file a test wrote with a player, the villager playing its teller. */
    private static BarkConversationHandle talk(GameTestHelper helper, Identifier id, ConversationTemplate template, Client player,
            Villager teller, StartContext start) {
        BarkStart<BarkConversationHandle> talk = FileStarts.talk(engine(), id, template, player, Map.of("teller", BarkSpeaker.of(teller)),
                start);
        helper.assertTrue(talk.started(), id + " starts with " + player.getName().getString() + ", got " + talk);
        return talk.handle().orElseThrow();
    }

    /** Runs a command as the server, at the test's corner, and gives the lines it answered with. */
    static List<String> run(GameTestHelper helper, String command) {
        return answers(helper, LevelBasedPermissionSet.OWNER, command).stream().map(Component::getString).toList();
    }

    /**
     * Runs a command as the server, at the test's corner, with these permissions, and gives the messages it answered with:
     * {@link #run} runs it with the server's own, and BarksTriggersTests with an operator's or a player's.
     */
    static List<Component> answers(GameTestHelper helper, PermissionSet permissions, String command) {
        MinecraftServer server = helper.getLevel().getServer();
        List<Component> said = new ArrayList<>();
        CommandSource capture = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                said.add(message);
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
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(capture).withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(1, 2, 1))).withPermission(permissions), command);
        return said;
    }

    /** What {@code /barks_test_saw_mark} saw as it ran as this player, in order. */
    private static List<Boolean> sawMark(ServerPlayer player, Identifier mark) {
        return BarksTestContent.SAW_MARK.stream().filter(saw -> saw.player().equals(player.getUUID()) && saw.mark().equals(mark))
                .map(BarksTestContent.SawMark::had).toList();
    }

    /** The smith greets a stranger, and, met, says "Back again?": its start's choices read the smith's memory of the player. */
    @GameTest(maxTicks = 400)
    public void theFirstMomentIsChosenByMemory(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager smith = room.smith(1, 1);
            Client p = room.player("test-memory-smith", 2, 2);
            StartContext atTheSmith = new StartContext(smith, () -> {});
            BarkConversationHandle first = talkToSmith(helper, p, smith, atTheSmith);
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the first talk has not ended yet, got "
                            + first.outcome());
                    helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "the first talk greets a stranger, got "
                            + room.said(smith));
                    talkToSmith(helper, p, smith, atTheSmith);
                    step[0] = 2;
                }
                helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.", "Back again?")),
                        "the second talk has not begun with \"Back again?\" yet, got " + room.said(smith));
            });
        });
    }

    private static final Identifier TELLER = test("teller");

    @GameTest(maxTicks = 300)
    public void aLineIsSkippedWhenItsChecksFail(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate teller = conversationFile(helper, TELLER, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}},
                     "moments": {"a": {"lines": [{"role": "teller", "text": "You bear the mark.", "checks": [{"mark": "barks_test:m", "shared": true}]},
                                                 {"role": "teller", "text": "Good day."}], "end": true}}}""");
            Villager tellsP = room.villager(1, 1);
            Villager tellsQ = room.villager(6, 1);
            Client p = room.player("test-memory-unmarked", 1.5, 2.5);
            Client q = room.player("test-memory-marked", 6.5, 2.5);
            BarkMemory.shared(q).mark(MARK);
            BarkConversationHandle withP = talk(helper, TELLER, teller, p, tellsP, StartContext.NONE);
            BarkConversationHandle withQ = talk(helper, TELLER, teller, q, tellsQ, StartContext.NONE);
            room.succeedWhen(() -> {
                helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.FINISHED)) && withQ.outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                        "the conversations have not reached their end yet, got " + withP.outcome() + " and " + withQ.outcome());
                helper.assertTrue(room.said(tellsP).equals(List.of("Good day.")), "without the mark, only the second line is said, got "
                        + room.said(tellsP));
                helper.assertTrue(room.said(tellsQ).equals(List.of("You bear the mark.", "Good day.")), "with it, both are, in order, got "
                        + room.said(tellsQ));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aPickSetsAMarkBeforeItsRun(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager smith = room.smith(1, 1);
            Client p = room.player("test-memory-helps", 2, 2);
            talkToSmith(helper, p, smith, new StartContext(smith, () -> {}));
            helper.assertTrue(!BarkMemory.shared(p).hasMark(HELPED_SMITH), "before the pick, P hasn't the mark");
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Need a hand at the forge?") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(BarkMemory.shared(p).hasMark(HELPED_SMITH), "the pick sets the shared mark");
                helper.assertTrue(!BarkMemory.of(smith, p).hasMark(HELPED_SMITH), "not the smith's own");
                helper.assertTrue(sawMark(p, HELPED_SMITH).equals(List.of(true)), "the reply's run, as P, saw the mark set already, got "
                        + sawMark(p, HELPED_SMITH));
            });
        });
    }

    private static final Identifier MARKER = test("marker");

    @GameTest(maxTicks = 300)
    public void aMomentsMarksApplyBeforeItsLines(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate marker = conversationFile(helper, MARKER, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}},
                     "moments": {"a": {"set_marks": ["barks_test:m"],
                                       "lines": [{"role": "teller", "text": "Now you bear the mark.", "checks": [{"mark": "barks_test:m"}]}],
                                       "end": true}}}""");
            Villager teller = room.villager(1, 1);
            Client p = room.player("test-memory-marking", 2, 2);
            BarkConversationHandle talk = talk(helper, MARKER, marker, p, teller, new StartContext(teller, () -> {}));
            room.succeedWhen(() -> {
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the conversation has not reached its end yet, got "
                        + talk.outcome());
                helper.assertTrue(room.said(teller).equals(List.of("Now you bear the mark.")), "the line checking the moment's own mark is "
                        + "said, got " + room.said(teller));
                helper.assertTrue(BarkMemory.of(teller, p).hasMark(MARK), "the mark is in the memory of the NPC the start names");
                helper.assertTrue(!BarkMemory.shared(p).hasMark(MARK), "not in P's shared memory");
            });
        });
    }

    private static final Identifier ENDINGS = test("endings");
    private static final Identifier FINISHED_MARK = test("f");
    private static final Identifier LEFT_MARK = test("l");

    @GameTest(maxTicks = 300)
    public void onEndMarksByOutcome(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate endings = conversationFile(helper, ENDINGS, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}},
                     "moments": {"a": {"lines": [{"role": "teller", "text": "Well?"}], "replies": [{"id": "done", "text": "That's all.", "end": true}]}},
                     "on_end": {"finished": {"set_marks": [{"mark": "barks_test:f", "shared": true}]},
                                "player_left": {"set_marks": [{"mark": "barks_test:l", "shared": true}],
                                                "run": "barks_test_saw_mark barks_test:l"}}}""");
            Villager tellsP = room.villager(1, 1);
            Villager tellsQ = room.villager(6, 1);
            Client p = room.player("test-memory-walks", 1.5, 2.5);
            Client q = room.player("test-memory-stays", 6.5, 2.5);
            BarkConversationHandle walks = talk(helper, ENDINGS, endings, p, tellsP, StartContext.NONE);
            BarkConversationHandle stays = talk(helper, ENDINGS, endings, q, tellsQ, StartContext.NONE);
            boolean[] moved = {false};
            room.succeedWhen(() -> {
                if (!moved[0]) {
                    helper.assertTrue(q.pick("That's all.") == PickResult.ACCEPTED, "Q has not been shown the replies yet");
                    p.snapTo(helper.absoluteVec(new Vec3(1.5, 2, 16.5))); // over 10 blocks from its teller
                    moved[0] = true;
                }
                helper.assertTrue(walks.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P walked off, got " + walks.outcome());
                helper.assertTrue(stays.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "Q's reached its end, got " + stays.outcome());
                helper.assertTrue(BarkMemory.shared(p).hasMark(LEFT_MARK) && !BarkMemory.shared(p).hasMark(FINISHED_MARK),
                        "walking away sets only l");
                helper.assertTrue(sawMark(p, LEFT_MARK).equals(List.of(true)), "the ending's run saw its mark set already, got "
                        + sawMark(p, LEFT_MARK));
                helper.assertTrue(BarkMemory.shared(q).hasMark(FINISHED_MARK) && !BarkMemory.shared(q).hasMark(LEFT_MARK),
                        "reaching the end sets only f");
            });
        });
    }

    /**
     * Started by {@code /bark talk}, with no NPC named, "this NPC" is the conversation's one NPC: the smith greets a stranger,
     * and, met, says "Back again?", as when a click on it starts the talk.
     */
    @GameTest(maxTicks = 400)
    public void aCommandsTalkWithOneNpcReadsItsMemory(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager smith = room.smith(1, 1);
            Client p = room.player("test-cmd-smith", 2, 2);
            String talk = "bark talk barks_test:smith test-cmd-smith {smith: \"" + smith.getStringUUID() + "\"}";
            List<String> answer = run(helper, talk);
            helper.assertTrue(answer.equals(List.of("Started barks_test:smith for test-cmd-smith")), "/bark talk starts the smith with "
                    + "P, got " + answer);
            BarkSceneHandle first = engine().scenes().conversationOf(p.getUUID()).orElseThrow();
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the first talk has not ended yet, got "
                            + first.outcome());
                    helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "the first talk greets a stranger, got "
                            + room.said(smith));
                    List<String> again = run(helper, talk);
                    helper.assertTrue(again.equals(answer), "/bark talk starts the smith again, got " + again);
                    step[0] = 2;
                }
                helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.", "Back again?")),
                        "the second talk has not begun with \"Back again?\" yet, got " + room.said(smith));
            });
        });
    }

    private static final Identifier PAIR = test("pair");

    /**
     * Started with no NPC named and two NPCs in it, a conversation has no "this NPC": a check with no role reads the player's
     * shared memory, not either NPC's.
     */
    @GameTest(maxTicks = 300)
    public void aTalkWithTwoNpcsReadsTheSharedMemory(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate pair = conversationFile(helper, PAIR, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}, "listener": {"type": "minecraft:villager"}},
                     "moments": {"a": {"lines": [{"role": "teller", "text": "You bear the mark.", "checks": [{"mark": "barks_test:m"}]},
                                                 {"role": "listener", "text": "Good day."}], "end": true}}}""");
            Villager tellsP = room.villager(1, 1);
            Villager listensP = room.villager(2, 1);
            Villager tellsQ = room.villager(6, 1);
            Villager listensQ = room.villager(7, 1);
            Client p = room.player("test-pair-shared", 1.5, 2.5);
            Client q = room.player("test-pair-own", 6.5, 2.5);
            BarkMemory.shared(p).mark(MARK);
            BarkMemory.of(tellsQ, q).mark(MARK);
            BarkMemory.of(listensQ, q).mark(MARK);
            List<BarkConversationHandle> talks = new ArrayList<>();
            for (Client player : List.of(p, q)) {
                Villager teller = player == p ? tellsP : tellsQ;
                Villager listener = player == p ? listensP : listensQ;
                BarkStart<BarkConversationHandle> talk = FileStarts.talk(engine(), PAIR, pair, player, Map.of("teller",
                        BarkSpeaker.of(teller), "listener", BarkSpeaker.of(listener)));
                helper.assertTrue(talk.started(), "the pair talks with " + player.getName().getString() + ", got " + talk);
                talks.add(talk.handle().orElseThrow());
            }
            room.succeedWhen(() -> {
                helper.assertTrue(talks.stream().allMatch(talk -> talk.outcome().equals(Optional.of(BarkOutcome.FINISHED))),
                        "the conversations have not reached their end yet");
                helper.assertTrue(room.said(tellsP).equals(List.of("You bear the mark.")), "the shared mark holds, got "
                        + room.said(tellsP));
                helper.assertTrue(room.said(tellsQ).isEmpty(), "the marks in both NPCs' memories don't, got " + room.said(tellsQ));
                helper.assertTrue(room.said(listensQ).equals(List.of("Good day.")), "and the line after is said, got "
                        + room.said(listensQ));
            });
        });
    }

    private static final Identifier ALONE = test("alone");
    private static final Identifier ALONE_SCENE = test("alone_scene");

    /** Loads a scene file a test writes, as the loader does, so it is checked as any file is. */
    private static SceneTemplate sceneFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.SCENE, id, "barks_test",
                "data/barks_test/barks/scenes/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.problems().isEmpty(), "the test's scene loads, got " + data.problems());
        return data.scene(id).orElseThrow();
    }

    /**
     * Started with no NPC named, a conversation or scene with one NPC marks that NPC's memory of the player with a reply's mark
     * that names no role and isn't shared.
     */
    @GameTest(maxTicks = 300)
    public void aReplysMarkGoesToTheOneNpc(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate alone = conversationFile(helper, ALONE, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}},
                     "moments": {"a": {"lines": [{"role": "teller", "text": "Well?"}],
                                       "replies": [{"id": "mark_me", "text": "Mark me.", "set_marks": ["barks_test:m"], "end": true}]}}}""");
            SceneTemplate aloneScene = sceneFile(helper, ALONE_SCENE, """
                    {"roles": {"teller": {"type": "minecraft:villager"}},
                     "steps": [{"role": "teller", "text": "Well, then?"},
                               {"wait": "answer", "timeout": 200,
                                "replies": [{"id": "mark_me_too", "text": "Mark me too.", "set_marks": ["barks_test:n"]}]}]}""");
            Villager tellsP = room.villager(1, 1);
            Villager tellsQ = room.villager(6, 1);
            Client p = room.player("test-alone-talk", 1.5, 2.5);
            Client q = room.player("test-alone-scene", 6.5, 2.5);
            BarkConversationHandle talk = talk(helper, ALONE, alone, p, tellsP, StartContext.NONE);
            BarkStart<BarkSceneHandle> scene = FileStarts.play(engine(), ALONE_SCENE, aloneScene, helper.getLevel(), q.position(), q,
                    Map.of("teller", BarkSpeaker.of(tellsQ)));
            helper.assertTrue(scene.started(), "the scene plays near Q, got " + scene);
            boolean[] picked = {false, false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Mark me.") == PickResult.ACCEPTED, "P has not been shown the replies yet");
                    picked[0] = true;
                }
                if (!picked[1]) {
                    helper.assertTrue(q.pick("Mark me too.") == PickResult.ACCEPTED, "Q has not been shown the scene's replies yet");
                    picked[1] = true;
                }
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the conversation has not ended yet, got "
                        + talk.outcome());
                helper.assertTrue(BarkMemory.of(tellsP, p).hasMark(MARK), "the conversation's mark is in its one NPC's memory of P");
                helper.assertTrue(!BarkMemory.shared(p).hasMark(MARK), "not in P's shared memory");
                helper.assertTrue(BarkMemory.of(tellsQ, q).hasMark(OTHER_MARK), "the scene's is in its one NPC's memory of Q");
                helper.assertTrue(!BarkMemory.shared(q).hasMark(OTHER_MARK), "not in Q's shared memory");
            });
        });
    }

    private static final Identifier HANDS_OFF = test("hands_off");

    /** A reply or a moment with hand_off tells the start's onHandOff; a start with nothing to tell, as by command, ignores it. */
    @GameTest(maxTicks = 300)
    public void handOffIsReported(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            ConversationTemplate handsOff = conversationFile(helper, HANDS_OFF, """
                    {"start": "a", "roles": {"teller": {"type": "minecraft:villager"}},
                     "moments": {"a": {"hand_off": true, "lines": [{"role": "teller", "text": "Have a look."}], "end": true}}}""");
            Villager smith = room.smith(1, 1);
            Villager teller = room.villager(6, 1);
            Villager plainSmith = room.smith(1, 6);
            Villager plainTeller = room.villager(6, 6);
            Client p = room.player("test-memory-wares", 1.5, 2.5);
            Client q = room.player("test-memory-look", 6.5, 2.5);
            Client r = room.player("test-memory-cmd", 1.5, 7.5);
            Client s = room.player("test-memory-plain-look", 6.5, 7.5);
            AtomicInteger fromTheReply = new AtomicInteger();
            AtomicInteger fromTheMoment = new AtomicInteger();
            BarkConversationHandle wares = talkToSmith(helper, p, smith, new StartContext(smith, fromTheReply::incrementAndGet));
            BarkConversationHandle look = talk(helper, HANDS_OFF, handsOff, q, teller, new StartContext(teller, fromTheMoment::incrementAndGet));
            List<String> answer = run(helper, "bark talk barks_test:smith " + r.getName().getString() + " {smith: \""
                    + plainSmith.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:smith for test-memory-cmd")), "/bark talk starts the smith with R, "
                    + "got " + answer);
            BarkSceneHandle plainWares = engine().scenes().conversationOf(r.getUUID()).orElseThrow();
            BarkStart<BarkConversationHandle> plainLook = FileStarts.talk(engine(), HANDS_OFF, handsOff, s, Map.of("teller",
                    BarkSpeaker.of(plainTeller)));
            helper.assertTrue(plainLook.started(), "the hand-off moment starts with S, as with no start context, got " + plainLook);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Show me your wares") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    helper.assertTrue(r.pick("Show me your wares") == PickResult.ACCEPTED, "R has not been shown the smith's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(wares.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "P's talk has not ended yet, got " + wares.outcome());
                helper.assertTrue(fromTheReply.get() == 1, "picking the reply hands off once, got " + fromTheReply.get());
                helper.assertTrue(look.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "Q's has not ended yet, got " + look.outcome());
                helper.assertTrue(fromTheMoment.get() == 1, "reaching the moment hands off once, got " + fromTheMoment.get());
                helper.assertTrue(plainWares.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "R's, by command, ends as usual, got "
                        + plainWares.outcome());
                helper.assertTrue(plainLook.handle().orElseThrow().outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                        "and so does S's, got " + plainLook.handle().orElseThrow().outcome());
            });
        });
    }

    private static final Identifier QUEST = test("quest");

    /** The text of the test pack's {@code quest_thanks}, which the smith says to a player with the quest's mark. */
    private static final String THANKS = "You found my hammer! I'm in your debt.";

    /**
     * A quest's mark, set by command as the quest ends, is read at the next visit: the test pack's {@code quest_thanks}, a
     * right-click trigger on the smith that checks the shared mark {@code barks_test:quest}, plays its thanks where the smith's
     * talk started before. With no third argument a mark is the shared one, and with an NPC it is that NPC's.
     */
    @GameTest(maxTicks = 200)
    public void aQuestMarkTheNextVisitReads(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Villager smith = room.smith(1, 1);
            Client p = room.player("test-mem-quest", 2, 2);
            helper.assertTrue(BarksTriggersTests.click(p, smith) == Answer.BLOCK, "a click is taken");
            engine().scenes().conversationOf(p.getUUID()).orElseThrow(() -> new AssertionError("without the mark, the click starts "
                    + "the smith's talk")).cancel();
            List<String> answer = run(helper, "bark mark set test-mem-quest barks_test:quest shared");
            helper.assertTrue(answer.equals(List.of("Set the mark barks_test:quest in test-mem-quest's shared memory")),
                    "/bark mark set says what it set, got " + answer);
            helper.assertTrue(BarkMemory.shared(p).hasMark(QUEST) && !BarkMemory.of(smith, p).hasMark(QUEST), "the mark is in P's "
                    + "shared memory, not the smith's");
            helper.assertTrue(BarksTriggersTests.click(p, smith) == Answer.BLOCK, "the next visit's click is taken");
            helper.assertTrue(room.said(smith).contains(THANKS), "and the smith gives its thanks, got " + room.said(smith));
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "instead of talking");

            List<String> cleared = run(helper, "bark mark clear test-mem-quest barks_test:quest");
            helper.assertTrue(cleared.equals(List.of("Cleared the mark barks_test:quest from test-mem-quest's shared memory"))
                    && !BarkMemory.shared(p).hasMark(QUEST), "with no third argument, a mark cleared is the shared one, got " + cleared);
            String smithName = smith.getName().getString();
            List<String> own = run(helper, "bark mark set test-mem-quest barks_test:quest " + smith.getStringUUID());
            helper.assertTrue(own.equals(List.of("Set the mark barks_test:quest in " + smithName + "'s memory of test-mem-quest")),
                    "with an NPC named, it says whose memory, got " + own);
            helper.assertTrue(BarkMemory.of(smith, p).hasMark(QUEST) && !BarkMemory.shared(p).hasMark(QUEST), "and the mark is the "
                    + "smith's");
            run(helper, "bark mark clear test-mem-quest barks_test:quest " + smith.getStringUUID());
            helper.assertTrue(!BarkMemory.of(smith, p).hasMark(QUEST), "clearing it with the NPC named clears the smith's");
            room.succeed();
        });
    }

    /**
     * {@code /bark memory} shows a memory after a talk a right-click started: the smith's of the player, with an NPC named,
     * met included, but no firing, as the smith's trigger has neither once nor wait; and the player's shared one without,
     * which has no met; and clears either. A villager whose trigger has once shows its firing.
     */
    @GameTest(maxTicks = 300)
    public void memoryShowsAndClears(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager smith = room.smith(1, 1);
            Villager keeper = room.villager(4, 1);
            keeper.addTag("trig_java_once"); // BarksTestContent's barks_test:java_once, a line with once
            Client p = room.player("test-memory-show", 2, 2);
            helper.assertTrue(BarksTriggersTests.click(p, smith) == Answer.BLOCK, "a click on the smith is taken");
            helper.assertTrue(BarksTriggersTests.click(p, keeper) == Answer.BLOCK, "and one on the villager with a once trigger");
            long clickedAt = helper.getLevel().getServer().overworld().getGameTime();
            BarkSceneHandle talk = engine().scenes().conversationOf(p.getUUID()).orElseThrow(() -> new AssertionError("the click "
                    + "starts the smith's talk, by its trigger smith_talk"));
            String smithName = smith.getName().getString();
            String smithMemory = "bark memory test-memory-show " + smith.getStringUUID();
            boolean[] picked = {false};
            List<List<String>> answers = new ArrayList<>();
            List<Memory> left = new ArrayList<>();
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Need a hand at the forge?") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the talk has not ended yet, got " + talk.outcome());
                if (answers.isEmpty()) {
                    answers.add(run(helper, smithMemory));
                    answers.add(run(helper, "bark memory test-memory-show"));
                    answers.add(run(helper, "bark memory test-memory-show clear npc " + smith.getStringUUID()));
                    left.add(MemoryScope.of(BarkSpeaker.of(smith), p).read());
                    left.add(MemoryScope.shared(p).read());
                    answers.add(run(helper, "bark memory test-memory-show clear shared"));
                    left.add(MemoryScope.shared(p).read());
                    answers.add(run(helper, smithMemory));
                    answers.add(run(helper, "bark memory test-memory-show " + keeper.getStringUUID()));
                }
                helper.assertTrue(answers.get(0).equals(List.of(smithName + "'s memory of test-memory-show:", "Met: yes",
                        "Finished: barks_test:smith", "Picks: barks_test:smith offer: help", "Marks: none", "Fired: none")),
                        "the smith's memory of P has met, finished and picked, and no firing: smith_talk has neither once nor wait, got "
                        + answers.get(0));
                helper.assertTrue(answers.get(1).equals(List.of("test-memory-show's shared memory:", "Finished: barks_test:smith",
                        "Picks: barks_test:smith offer: help", "Marks: barks_test:helped_smith", "Fired: none")),
                        "with no NPC named, P's shared memory is shown, with no met, got " + answers.get(1));
                helper.assertTrue(answers.get(2).equals(List.of("Cleared " + smithName + "'s memory of test-memory-show")),
                        "clear npc says what it cleared, got " + answers.get(2));
                helper.assertTrue(left.get(0).equals(Memory.EMPTY), "and empties the smith's memory of P, got "
                        + left.get(0));
                helper.assertTrue(left.get(1).marks().contains(HELPED_SMITH), "but not P's shared memory, got " + left.get(1));
                helper.assertTrue(answers.get(3).equals(List.of("Cleared test-memory-show's shared memory")), "clear shared says "
                        + "what it cleared, got " + answers.get(3));
                helper.assertTrue(left.get(2).equals(Memory.EMPTY), "and empties P's shared memory, got " + left.get(2));
                helper.assertTrue(answers.get(4).equals(List.of(smithName + "'s memory of test-memory-show:", "Met: no",
                        "Finished: none", "Picks: none", "Marks: none", "Fired: none")), "the cleared memory shows as empty, got "
                        + answers.get(4));
                helper.assertTrue(answers.get(5).equals(List.of(keeper.getName().getString() + "'s memory of test-memory-show:",
                        "Met: no", "Finished: none", "Picks: none", "Marks: none", "Fired: barks_test:java_once at tick " + clickedAt)),
                        "the villager whose trigger has once shows its firing, at the tick of the click, got " + answers.get(5));
            });
        });
    }

    /**
     * A player has no memory of their own, so clearing a memory or setting or clearing a mark with a player as the NPC is
     * refused, and changes nothing: the shared memory is named with {@code shared}.
     */
    @GameTest
    public void aPlayerIsNoNpcToTheMemoryCommands(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Client p = room.player("test-mem-no-npc", 2, 2);
            room.player("test-mem-no-npc2", 3, 3);
            BarkMemory.shared(p).mark(HELPED);
            Memory before = MemoryScope.shared(p).read();
            for (String command : List.of("bark memory test-mem-no-npc clear npc test-mem-no-npc2",
                    "bark memory test-mem-no-npc clear npc test-mem-no-npc",
                    "bark mark clear test-mem-no-npc barks_test:helped test-mem-no-npc2",
                    "bark mark set test-mem-no-npc barks_test:m test-mem-no-npc2")) {
                List<String> answer = run(helper, command);
                helper.assertTrue(answer.size() == 1 && answer.getFirst().endsWith(" is a player; use shared"), "/" + command
                        + " is refused, got " + answer);
            }
            Memory after = MemoryScope.shared(p).read();
            helper.assertTrue(after.equals(before), "and P's shared memory is unchanged, got " + after);
            room.succeed();
        });
    }
}
