package net.slk.barks.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTriggers;
import net.slk.barks.api.Barks;
import net.slk.barks.api.EndedConversation;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.test.BarksMemoryTests.Client;
import net.slk.barks.test.BarksMemoryTests.Room;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Game tests of 0.18.0's conversation end event, {@link BarkEvents#registerConversationEnded}. Its behaviours:
 * <ol>
 * <li>it fires once for a conversation that ends, with each of the five outcomes, with an {@link EndedConversation} that gives
 * the very handle and its outcome, on the server thread, and never again for it;</li>
 * <li>it fires however the conversation started: a file's by a trigger, by {@code /bark talk} and by {@code Barks.talk} with
 * its id, one built in Java, and per player, from Java and from a file;</li>
 * <li>it comes after the handle's finish callbacks, a file's {@code on_end} and the memory of the finish among them, and
 * its listeners run in registration order;</li>
 * <li>a listener that throws an exception or a LinkageError is logged, with the conversation and its class, and the next one
 * still hears the end; registering null throws;</li>
 * <li>a listener unregistered before the end hears nothing, unregistering it twice does nothing, and one registered twice and
 * unregistered once hears the end once;</li>
 * <li>a listener that unregisters itself from inside its own event hears no later end, while the others hear both;</li>
 * <li>in its event, a shared conversation is no longer its player's or its NPC's, and a listener starts the player's next
 * conversation with the same NPC, by id or built in Java: it starts, and isn't refused or kept waiting;</li>
 * <li>the same for a player's private copy, with a file for one player and a per-player conversation built in Java;</li>
 * <li>a conversation that ends as it starts fires before the call that started it returns, and a refused start fires
 * nothing;</li>
 * <li>a conversation that ends as the server shuts down, or is started then, fires nothing, as its finish callbacks are
 * dropped.</li>
 * </ol>
 *
 * <p>Everything plays on Barks' own engine, in {@link BarksMemoryTests}' {@link Room}s, for players who join as a client
 * without Barks would (see {@link Client}), but for the last test, which shuts an engine of its own down. Listeners are
 * global, so each one here hears every test's conversations: it keeps only those of its own test's players.
 */
public class BarksConversationEndedTests {
    /** The test pack's farewell, one line its teller says, after which it finishes and tags the player as its on_end says. */
    private static final Identifier FAREWELL = test("farewell");
    /** The event the test pack's trigger {@code conversation_ended} starts the farewell on, which only these tests fire. */
    private static final Identifier ENDED_EVENT = test("conversation_ended");
    /** The test pack's conversation for one player: the merchant offers a word, and either reply ends it. */
    private static final Identifier PRIVATE_OFFER = test("private_offer");
    /** The tag the farewell's on_end gives the player as it finishes. */
    private static final String FAREWELL_TAG = "barks_test_farewell_done";
    /** The ids of the conversations ThrowingEndedListener fails for. */
    private static final Identifier THROW_ME = test("ended_throw_me");
    private static final Identifier LINK_ME = test("ended_link_me");

    /** Each test's watcher of its own players' conversations, by the player's UUID: the listener after the throwing one calls it. */
    private static final Map<UUID, BarkEvents.ConversationEnded> WATCHERS = new ConcurrentHashMap<>();

    // Registered once for the whole run, as listeners are global: the first throws only for its own conversations' ids, and
    // the second hands each end to the watcher of its player, if a test watches that player. So the second is the "next
    // listener" after a throwing one.
    static {
        BarkEvents.registerConversationEnded(new ThrowingEndedListener());
        BarkEvents.registerConversationEnded(event -> {
            BarkEvents.ConversationEnded watcher = WATCHERS.get(event.conversation().player());
            if (watcher != null) {
                watcher.ended(event);
            }
        });
    }

    /** A ConversationEnded listener that fails on purpose for THROW_ME and LINK_ME. A named class, so its name can be found in the log. */
    private static final class ThrowingEndedListener implements BarkEvents.ConversationEnded {
        @Override
        public void ended(EndedConversation event) {
            BarkConversationHandle conversation = event.conversation();
            if (conversation.id().equals(Optional.of(THROW_ME))) {
                throw new IllegalStateException("a deliberately failing ConversationEnded listener (aThrowingListenerIsLoggedAndOthersStillRun)");
            }
            if (conversation.id().equals(Optional.of(LINK_ME))) {
                throw new NoClassDefFoundError("a deliberately missing class (aThrowingListenerIsLoggedAndOthersStillRun)");
            }
        }
    }

    /**
     * One end a watcher heard: the conversation, how it ended, whether it came on the server thread, and the server's tick
     * then, which a failure's message shows.
     */
    private record Ended(BarkConversationHandle conversation, BarkOutcome outcome, boolean onServerThread, int tick) {}

    private static Identifier test(String path) {
        return Identifier.fromNamespaceAndPath("barks_test", path);
    }

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /** A conversation of one line, which finishes after it. */
    private static BarkConversation.Builder bye(Entity speaker) {
        return BarkConversation.builder("bye").moment(BarkMoment.builder("bye").then(speaker, line("Goodbye.")).end().build());
    }

    /**
     * A conversation of one moment, {@code ask}, where the speaker asks the player to stay, and waits for a pick: either reply
     * ends it. Its texts are these tests' own, so another test's player, who may be shown them, never takes them for theirs.
     */
    private static BarkConversation.Builder ask(Entity speaker) {
        return BarkConversation.builder("ask").moment(BarkMoment.builder("ask").then(speaker, line("Stay a while?"))
                .replies(BarkReplies.of(BarkReply.of("stay", Component.literal("I will stay.")).end(),
                        BarkReply.of("leave", Component.literal("I must leave.")).end())).build());
    }

    /** Keeps the ends of this player's conversations that the event brings, in order, from now on. */
    private static List<Ended> heard(GameTestHelper helper, ServerPlayer player) {
        List<Ended> heard = new CopyOnWriteArrayList<>();
        MinecraftServer server = helper.getLevel().getServer();
        WATCHERS.put(player.getUUID(), event -> heard.add(new Ended(event.conversation(), event.outcome(), server.isSameThread(),
                server.getTickCount())));
        return heard;
    }

    /** Stops watching these players, as their test ends. */
    private static void forget(ServerPlayer... players) {
        for (ServerPlayer player : players) {
            WATCHERS.remove(player.getUUID());
        }
    }

    /** Checks that a player heard one end, of this very conversation, with this outcome, its handle's own, on the server thread. */
    private static void assertHeardOnce(GameTestHelper helper, List<Ended> heard, BarkConversationHandle conversation, BarkOutcome expected,
            String what) {
        helper.assertTrue(heard.size() == 1, what + ": its end is heard once, got " + heard);
        Ended ended = heard.getFirst();
        helper.assertTrue(ended.conversation() == conversation, what + ": with the very handle the start gave, got " + ended.conversation());
        helper.assertTrue(ended.outcome() == expected && conversation.outcome().equals(Optional.of(expected)), what + ": as " + expected
                + ", its handle's outcome, got " + ended.outcome() + " on tick " + ended.tick() + " and " + conversation.outcome());
        helper.assertTrue(ended.onServerThread(), what + ": on the server thread");
    }

    /**
     * The lookups that still find a scene or conversation for this player or this NPC, by name: inside the event of the NPC's
     * conversation with the player, none should.
     */
    private static List<String> stillFound(ServerPlayer player, Entity npc) {
        List<String> found = new ArrayList<>();
        Barks.conversationOf(player).ifPresent(c -> found.add("conversationOf(player)"));
        Barks.conversationOf(npc).ifPresent(c -> found.add("conversationOf(npc)"));
        Barks.conversationOf(npc, player).ifPresent(c -> found.add("conversationOf(npc, player)"));
        Barks.sceneOf(npc).ifPresent(s -> found.add("sceneOf(npc)"));
        Barks.sceneOf(npc, player).ifPresent(s -> found.add("sceneOf(npc, player)"));
        if (!Barks.scenesOf(npc).isEmpty()) {
            found.add("scenesOf(npc)");
        }
        if (Barks.isSpeaking(npc)) {
            found.add("isSpeaking(npc)");
        }
        return found;
    }

    /**
     * Five conversations, each ending another way: finished, cancelled, interrupted by a line with interrupt(), its NPC gone,
     * and its player walked off. Each one's end is heard once, with the handle talk gave and its outcome, on the server
     * thread, and twenty ticks later still only once.
     */
    @GameTest(maxTicks = 300)
    public void everyOutcomeFiresOnceWithItsHandle(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager finishes = room.villager(1, 1);
            Villager cancelled = room.villager(5, 1);
            Villager interrupted = room.villager(9, 1);
            Villager gone = room.villager(1, 7);
            Villager walkedFrom = room.villager(5, 7);
            Client p1 = room.player("end-finished", 1.5, 2.5);
            Client p2 = room.player("end-cancelled", 5.5, 2.5);
            Client p3 = room.player("end-interrupted", 9.5, 2.5);
            Client p4 = room.player("end-gone", 1.5, 8.5);
            Client p5 = room.player("end-left", 5.5, 8.5);
            List<Ended> heard1 = heard(helper, p1);
            List<Ended> heard2 = heard(helper, p2);
            List<Ended> heard3 = heard(helper, p3);
            List<Ended> heard4 = heard(helper, p4);
            List<Ended> heard5 = heard(helper, p5);
            BarkConversationHandle talk1 = Barks.talk(bye(finishes).build(), p1);
            BarkConversationHandle talk2 = Barks.talk(ask(cancelled).build(), p2);
            BarkConversationHandle talk3 = Barks.talk(ask(interrupted).build(), p3);
            BarkConversationHandle talk4 = Barks.talk(ask(gone).build(), p4);
            BarkConversationHandle talk5 = Barks.talk(ask(walkedFrom).build(), p5);
            for (BarkConversationHandle talk : List.of(talk1, talk2, talk3, talk4, talk5)) {
                helper.assertTrue(talk.moment().isPresent(), "each conversation plays, got " + talk.outcome());
            }
            helper.assertTrue(heard1.isEmpty() && heard2.isEmpty() && heard3.isEmpty() && heard4.isEmpty() && heard5.isEmpty(),
                    "nothing is heard while they play");
            talk2.cancel();
            Barks.say(interrupted, Bark.of(Component.literal("Out of my way!")).interrupt().build());
            gone.discard();
            p5.snapTo(helper.absoluteVec(new Vec3(5.5, 2, 30.5))); // far past the talking distance of 10
            int[] calm = {0};
            room.succeedWhen(() -> {
                helper.assertTrue(!heard1.isEmpty() && !heard4.isEmpty() && !heard5.isEmpty(), "the finished, gone and walked-off "
                        + "conversations have not all ended yet: " + heard1 + ", " + heard4 + ", " + heard5);
                // Then twenty ticks more, to see that no end is heard twice.
                helper.assertTrue(++calm[0] > 20, "waiting to see that none is heard twice");
                assertHeardOnce(helper, heard1, talk1, BarkOutcome.FINISHED, "the finished conversation");
                assertHeardOnce(helper, heard2, talk2, BarkOutcome.CANCELLED, "the cancelled one");
                assertHeardOnce(helper, heard3, talk3, BarkOutcome.INTERRUPTED, "the interrupted one");
                assertHeardOnce(helper, heard4, talk4, BarkOutcome.SPEAKER_GONE, "the one whose NPC is gone");
                assertHeardOnce(helper, heard5, talk5, BarkOutcome.PLAYER_LEFT, "the one whose player walked off");
                forget(p1, p2, p3, p4, p5);
            });
        });
    }

    /**
     * A conversation is heard however it started: the test pack's farewell by its trigger, by {@code /bark talk} and by
     * {@code Barks.talk} with its id; one built in Java with an id; one built in Java per player; and the test pack's
     * private_offer, a file for one player. Each end is heard once, with the handle the start gave, its id and whether it is
     * per player.
     */
    @GameTest(maxTicks = 400)
    public void itFiresHoweverTheConversationStarted(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager byTrigger = room.villager(1, 1);
            byTrigger.addTag("conversation_ended");
            Villager byCommand = room.villager(5, 1);
            Villager byId = room.villager(9, 1);
            Villager javaShared = room.villager(1, 7);
            Villager javaPrivate = room.villager(5, 7);
            Villager filePrivate = room.villager(9, 7);
            Client p1 = room.player("end-trigger", 1.5, 2.5);
            Client p2 = room.player("end-command", 5.5, 2.5);
            Client p3 = room.player("end-by-id", 9.5, 2.5);
            Client p4 = room.player("end-java", 1.5, 8.5);
            Client p5 = room.player("end-java-private", 5.5, 8.5);
            Client p6 = room.player("end-file-private", 9.5, 8.5);
            List<Ended> heard1 = heard(helper, p1);
            List<Ended> heard2 = heard(helper, p2);
            List<Ended> heard3 = heard(helper, p3);
            List<Ended> heard4 = heard(helper, p4);
            List<Ended> heard5 = heard(helper, p5);
            List<Ended> heard6 = heard(helper, p6);

            BarkTriggers.fire(ENDED_EVENT, p1);
            BarkConversationHandle talk1 = Barks.conversationOf(p1).orElseThrow(() -> new AssertionError("the event starts no farewell with P1"));
            List<String> answer = BarksMemoryTests.run(helper, "bark talk barks_test:farewell end-command {teller: \""
                    + byCommand.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:farewell for end-command")), "/bark talk starts the "
                    + "farewell, got " + answer);
            BarkConversationHandle talk2 = Barks.conversationOf(p2).orElseThrow(() -> new AssertionError("P2 is in no conversation"));
            BarkStart<BarkConversationHandle> start3 = Barks.talk(FAREWELL, p3, Map.of("teller", BarkSpeaker.of(byId)));
            helper.assertTrue(start3.started(), "Barks.talk starts the farewell by id, got " + start3);
            BarkConversationHandle talk3 = start3.handle().orElseThrow();
            Identifier javaId = test("ended_java");
            BarkConversationHandle talk4 = Barks.talk(bye(javaShared).id(javaId).build(), p4);
            BarkConversationHandle talk5 = Barks.talk(bye(javaPrivate).perPlayer().build(), p5);
            BarkStart<BarkConversationHandle> start6 = Barks.talk(PRIVATE_OFFER, p6, Map.of("merchant", BarkSpeaker.of(filePrivate)));
            helper.assertTrue(start6.started(), "Barks.talk starts private_offer by id, got " + start6);
            BarkConversationHandle talk6 = start6.handle().orElseThrow();
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p6.pick("Go on.") == PickResult.ACCEPTED, "P6 has not been shown private_offer's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(!heard1.isEmpty() && !heard2.isEmpty() && !heard3.isEmpty() && !heard4.isEmpty() && !heard5.isEmpty()
                        && !heard6.isEmpty(), "not every conversation has ended yet");
                assertHeardOnce(helper, heard1, talk1, BarkOutcome.FINISHED, "the farewell a trigger started");
                assertHeardOnce(helper, heard2, talk2, BarkOutcome.FINISHED, "the farewell /bark talk started");
                assertHeardOnce(helper, heard3, talk3, BarkOutcome.FINISHED, "the farewell Barks.talk started by id");
                assertHeardOnce(helper, heard4, talk4, BarkOutcome.FINISHED, "the conversation built in Java");
                assertHeardOnce(helper, heard5, talk5, BarkOutcome.FINISHED, "the per-player conversation built in Java");
                assertHeardOnce(helper, heard6, talk6, BarkOutcome.FINISHED, "private_offer, for one player");
                for (BarkConversationHandle talk : List.of(talk1, talk2, talk3)) {
                    helper.assertTrue(talk.id().equals(Optional.of(FAREWELL)) && !talk.perPlayer(), "a farewell's handle has the file's "
                            + "id and is shared, got " + talk.id());
                }
                helper.assertTrue(talk4.id().equals(Optional.of(javaId)) && !talk4.perPlayer(), "the Java one's has its id, got "
                        + talk4.id());
                helper.assertTrue(talk5.id().isEmpty() && talk5.perPlayer(), "the per-player Java one's has none, and is per player");
                helper.assertTrue(talk6.id().equals(Optional.of(PRIVATE_OFFER)) && talk6.perPlayer(), "private_offer's has its id, and "
                        + "is per player, got " + talk6.id());
                helper.assertTrue(talk1.roles().equals(Map.of("teller", BarkSpeaker.of(byTrigger))), "the trigger's NPC played the "
                        + "teller, got " + talk1.roles());
                forget(p1, p2, p3, p4, p5, p6);
            });
        });
    }

    /**
     * The event comes after the handle's finish callbacks: the farewell's on_end tags P, the conversation's memory records the
     * finish, and a mod's own callback, added last, runs. The first listener registered here sees all of that, and the second
     * hears the end after it.
     */
    @GameTest(maxTicks = 300)
    public void theEventComesAfterTheFinishCallbacksInRegistrationOrder(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager teller = room.villager(1, 1);
            Client p = room.player("end-order", 1.5, 2.5);
            UUID mine = p.getUUID();
            List<String> order = new CopyOnWriteArrayList<>();
            BarkEvents.Registration first = BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(mine)) {
                    order.add("first: " + (p.entityTags().contains(FAREWELL_TAG) ? "tagged" : "not tagged") + ", "
                            + (BarkMemory.shared(p).finished(FAREWELL) ? "remembered" : "not remembered") + ", "
                            + event.outcome());
                }
            });
            BarkEvents.Registration second = BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(mine)) {
                    order.add("second");
                }
            });
            BarkStart<BarkConversationHandle> start = Barks.talk(FAREWELL, p, Map.of("teller", BarkSpeaker.of(teller)));
            helper.assertTrue(start.started(), "the farewell starts, got " + start);
            start.handle().orElseThrow().onFinish(outcome -> order.add("callback"));
            room.succeedWhen(() -> {
                List<String> expected = List.of("callback", "first: tagged, remembered, FINISHED", "second");
                helper.assertTrue(order.equals(expected), "the event comes after on_end, the memory and the callback, to each listener "
                        + "in turn: expected " + expected + ", got " + order);
                first.unregister();
                second.unregister();
            });
        });
    }

    /**
     * A listener that throws an exception or a LinkageError is logged at ERROR, with the conversation and the listener's
     * class, and the next listener still hears the end. registerConversationEnded(null) throws NullPointerException.
     */
    @GameTest
    public void aThrowingListenerIsLoggedAndOthersStillRun(GameTestHelper helper) {
        boolean threw = false;
        try {
            BarkEvents.registerConversationEnded(null);
        } catch (NullPointerException e) {
            threw = true;
        }
        helper.assertTrue(threw, "registerConversationEnded(null) throws NullPointerException");

        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager first = room.villager(1, 1);
            Villager second = room.villager(4, 1);
            Client p = room.player("end-throw", 1.5, 2.5);
            Client q = room.player("end-link", 4.5, 2.5);
            List<Ended> heardP = heard(helper, p);
            List<Ended> heardQ = heard(helper, q);
            // ThrowingEndedListener, registered before the watching listener, throws for both.
            BarkConversationHandle throwing = Barks.talk(ask(first).id(THROW_ME).build(), p);
            BarkConversationHandle linking = Barks.talk(ask(second).id(LINK_ME).build(), q);
            List<String> errors = new CopyOnWriteArrayList<>();
            cancelLogging(throwing, errors);
            cancelLogging(linking, errors);
            assertHeardOnce(helper, heardP, throwing, BarkOutcome.CANCELLED, "the first conversation");
            assertHeardOnce(helper, heardQ, linking, BarkOutcome.CANCELLED, "the second");
            helper.assertTrue(errors.size() == 2, "each failure was logged once at ERROR, got " + errors);
            String listener = ThrowingEndedListener.class.getName();
            List<String> thrown = List.of(IllegalStateException.class.getName(), NoClassDefFoundError.class.getName());
            List<Identifier> ids = List.of(THROW_ME, LINK_ME);
            for (int i = 0; i < 2; i++) {
                String logged = errors.get(i);
                helper.assertTrue(logged.contains(listener) && logged.contains(ids.get(i).toString()) && logged.contains("CANCELLED")
                        && logged.endsWith("(" + thrown.get(i) + ")"), "the error names the listener's class, the conversation and its "
                        + "outcome, with the " + thrown.get(i) + ", got " + logged);
            }
            forget(p, q);
            room.succeed();
        });
    }

    /**
     * Cancels a conversation, keeping what the barks logger logs at ERROR meanwhile that names {@link ThrowingEndedListener}:
     * the message, then the class of what was thrown in brackets.
     */
    private static void cancelLogging(BarkConversationHandle conversation, List<String> errors) {
        String listener = ThrowingEndedListener.class.getName();
        AbstractAppender appender = new AbstractAppender("BarksConversationEndedTests " + UUID.randomUUID(), null, null, true,
                Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.ERROR && "barks".equals(event.getLoggerName()) && message.contains(listener)) {
                    Throwable thrown = event.getThrown();
                    errors.add(message + " (" + (thrown == null ? "nothing thrown" : thrown.getClass().getName()) + ")");
                }
            }
        };
        Logger root = (Logger) LogManager.getRootLogger();
        appender.start();
        root.addAppender(appender);
        try {
            conversation.cancel();
        } finally {
            root.removeAppender(appender);
            appender.stop();
        }
    }

    /**
     * A listener unregistered before the end hears nothing, and unregistering it again does nothing. A listener registered
     * twice and unregistered once hears the end once, by its other registration.
     */
    @GameTest
    public void anUnregisteredListenerHearsNothing(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("end-unregistered", 1.5, 2.5);
            UUID mine = p.getUUID();
            List<String> heard = new CopyOnWriteArrayList<>();
            BarkEvents.Registration gone = BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(mine)) {
                    heard.add("gone");
                }
            });
            BarkEvents.ConversationEnded twice = event -> {
                if (event.conversation().player().equals(mine)) {
                    heard.add("twice");
                }
            };
            BarkEvents.Registration once = BarkEvents.registerConversationEnded(twice);
            BarkEvents.Registration again = BarkEvents.registerConversationEnded(twice);
            gone.unregister();
            gone.unregister();
            once.unregister();
            Barks.talk(ask(villager).build(), p).cancel();
            helper.assertTrue(heard.equals(List.of("twice")), "only the listener still registered heard the end, once, got " + heard);
            again.unregister();
            room.succeed();
        });
    }

    /**
     * A listener that unregisters itself from inside its own event hears that end and no later one, while the other listeners
     * hear both.
     */
    @GameTest
    public void aListenerThatUnregistersItselfHearsNoMore(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("end-unhook", 1.5, 2.5);
            UUID mine = p.getUUID();
            List<Ended> heard = heard(helper, p);
            List<BarkConversationHandle> unhooked = new CopyOnWriteArrayList<>();
            AtomicReference<BarkEvents.Registration> registration = new AtomicReference<>();
            registration.set(BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(mine)) {
                    unhooked.add(event.conversation());
                    registration.get().unregister();
                }
            }));
            BarkConversationHandle first = Barks.talk(ask(villager).build(), p);
            first.cancel();
            BarkConversationHandle second = Barks.talk(ask(villager).build(), p);
            second.cancel();
            List<BarkConversationHandle> both = heard.stream().map(Ended::conversation).toList();
            helper.assertTrue(both.size() == 2 && both.get(0) == first && both.get(1) == second, "the other listeners heard both ends, "
                    + "got " + heard);
            helper.assertTrue(unhooked.size() == 1 && unhooked.getFirst() == first, "the listener that unregistered itself heard only "
                    + "the first, got " + unhooked);
            registration.get().unregister();
            forget(p);
            room.succeed();
        });
    }

    /**
     * In the event of a shared conversation, its player is in no conversation, and its NPC in no scene or conversation and not
     * speaking. So a listener starts the player's next conversation with the same NPC: the farewell by id, which starts rather
     * than being refused, and one built in Java, which plays at once rather than waiting. The farewell's end is heard in turn.
     */
    @GameTest(maxTicks = 400)
    public void aSharedConversationsPlayerAndNpcAreFreeInItsEvent(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager npcA = room.villager(1, 1);
            Villager npcB = room.villager(6, 1);
            Client pA = room.player("end-hand-file", 1.5, 2.5);
            Client pB = room.player("end-hand-java", 6.5, 2.5);
            List<Ended> heardA = heard(helper, pA);
            AtomicReference<BarkConversationHandle> firstA = new AtomicReference<>();
            AtomicReference<BarkConversationHandle> firstB = new AtomicReference<>();
            List<String> found = new CopyOnWriteArrayList<>();
            AtomicReference<BarkStart<BarkConversationHandle>> nextA = new AtomicReference<>();
            AtomicReference<BarkConversationHandle> nextB = new AtomicReference<>();
            List<String> playsAtOnce = new CopyOnWriteArrayList<>();
            BarkEvents.Registration handOver = BarkEvents.registerConversationEnded(event -> {
                BarkConversationHandle conversation = event.conversation();
                if (conversation == firstA.get()) {
                    stillFound(pA, npcA).forEach(lookup -> found.add("A's " + lookup));
                    nextA.set(Barks.talk(FAREWELL, pA, Map.of("teller", BarkSpeaker.of(npcA))));
                } else if (conversation == firstB.get()) {
                    stillFound(pB, npcB).forEach(lookup -> found.add("B's " + lookup));
                    BarkConversationHandle next = Barks.talk(ask(npcB).build(), pB);
                    nextB.set(next);
                    playsAtOnce.add(next.moment().orElse("waiting") + ", " + (Barks.conversationOf(npcB).orElse(null) == next ? "the NPC's"
                            : "not the NPC's"));
                }
            });
            firstA.set(Barks.talk(bye(npcA).build(), pA));
            firstB.set(Barks.talk(bye(npcB).build(), pB));
            room.succeedWhen(() -> {
                helper.assertTrue(nextA.get() != null && nextB.get() != null, "the first conversations have not both ended yet");
                helper.assertTrue(found.isEmpty(), "in the event, nothing is found for the player or the NPC, got " + found);
                BarkStart<BarkConversationHandle> farewell = nextA.get();
                helper.assertTrue(farewell.started(), "the farewell by id starts for A with the same NPC, got " + farewell);
                helper.assertTrue(playsAtOnce.equals(List.of("ask, the NPC's")), "B's next conversation plays at once with the NPC, "
                        + "got " + playsAtOnce);
                helper.assertTrue(Barks.conversationOf(pB).orElse(null) == nextB.get(), "and is B's, got " + Barks.conversationOf(pB));
                helper.assertTrue(room.said(npcA).equals(List.of("Goodbye.", "Safe travels.")), "A's NPC said the farewell after the "
                        + "first, got " + room.said(npcA));
                helper.assertTrue(heardA.size() == 2 && heardA.get(0).conversation() == firstA.get()
                        && heardA.get(1).conversation() == farewell.handle().orElseThrow()
                        && heardA.stream().allMatch(ended -> ended.outcome() == BarkOutcome.FINISHED), "A heard the first end, then the "
                        + "farewell's, both FINISHED, got " + heardA);
                handOver.unregister();
                forget(pA);
            });
        });
    }

    /**
     * The same for a player's private copy: in its event, its player is in no conversation, and the NPC in no scene or
     * conversation for them. A listener starts the player's next private copy with the same NPC: private_offer by id, which
     * starts, and a per-player conversation built in Java, which plays at once.
     */
    @GameTest(maxTicks = 400)
    public void aPrivateCopysPlayerAndNpcAreFreeInItsEvent(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager npcC = room.villager(1, 1);
            Villager npcD = room.villager(6, 1);
            Client pC = room.player("end-copy-file", 1.5, 2.5);
            Client pD = room.player("end-copy-java", 6.5, 2.5);
            AtomicReference<BarkConversationHandle> firstC = new AtomicReference<>();
            AtomicReference<BarkConversationHandle> firstD = new AtomicReference<>();
            List<String> found = new CopyOnWriteArrayList<>();
            AtomicReference<BarkStart<BarkConversationHandle>> nextC = new AtomicReference<>();
            AtomicReference<BarkConversationHandle> nextD = new AtomicReference<>();
            List<String> playsAtOnce = new CopyOnWriteArrayList<>();
            BarkEvents.Registration handOver = BarkEvents.registerConversationEnded(event -> {
                BarkConversationHandle conversation = event.conversation();
                if (conversation == firstC.get()) {
                    stillFound(pC, npcC).forEach(lookup -> found.add("C's " + lookup));
                    nextC.set(Barks.talk(PRIVATE_OFFER, pC, Map.of("merchant", BarkSpeaker.of(npcC))));
                } else if (conversation == firstD.get()) {
                    stillFound(pD, npcD).forEach(lookup -> found.add("D's " + lookup));
                    BarkConversationHandle next = Barks.talk(ask(npcD).perPlayer().build(), pD);
                    nextD.set(next);
                    playsAtOnce.add(next.moment().orElse("waiting") + ", " + (Barks.conversationOf(npcD, pD).orElse(null) == next
                            ? "the NPC's for D" : "not the NPC's for D"));
                }
            });
            firstC.set(Barks.talk(bye(npcC).perPlayer().build(), pC));
            firstD.set(Barks.talk(bye(npcD).perPlayer().build(), pD));
            room.succeedWhen(() -> {
                helper.assertTrue(nextC.get() != null && nextD.get() != null, "the first private copies have not both ended yet");
                helper.assertTrue(found.isEmpty(), "in the event, nothing is found for the player or the NPC, got " + found);
                BarkStart<BarkConversationHandle> offer = nextC.get();
                helper.assertTrue(offer.started() && offer.handle().orElseThrow().perPlayer(), "private_offer by id starts C's next private "
                        + "copy with the same NPC, got " + offer);
                helper.assertTrue(Barks.conversationOf(npcC, pC).orElse(null) == offer.handle().orElseThrow(), "and it is the NPC's "
                        + "for C, got " + Barks.conversationOf(npcC, pC));
                helper.assertTrue(playsAtOnce.equals(List.of("ask, the NPC's for D")), "D's next private copy plays at once with the "
                        + "NPC, got " + playsAtOnce);
                helper.assertTrue(Barks.conversationOf(pD).orElse(null) == nextD.get(), "and is D's, got " + Barks.conversationOf(pD));
                handOver.unregister();
            });
        });
    }

    /**
     * A conversation that ends as it starts is heard before talk returns, with the very handle talk then gives: one whose NPC
     * is already gone, and one whose player is already out of talking distance. A start by id that is refused, as its player
     * is in a conversation already, gives no handle and is heard by no one; the conversation they are in is heard once it ends.
     */
    @GameTest
    public void anEndAsItStartsFiresBeforeTalkReturnsAndARefusalFiresNothing(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            Villager gone = room.villager(1, 1);
            Villager far = room.villager(5, 1);
            Villager busy = room.villager(9, 1);
            Villager other = room.villager(9, 6);
            Client p1 = room.player("end-at-once-gone", 1.5, 2.5);
            Client p2 = room.player("end-at-once-far", 5.5, 13.5); // past the talking distance of 10
            Client p3 = room.player("end-refused", 9.5, 2.5);
            List<Ended> heard1 = heard(helper, p1);
            List<Ended> heard2 = heard(helper, p2);
            List<Ended> heard3 = heard(helper, p3);
            gone.discard();
            boolean[] returned = {false};
            List<Boolean> beforeReturn = new CopyOnWriteArrayList<>();
            BarkEvents.Registration whenHeard = BarkEvents.registerConversationEnded(event -> {
                UUID player = event.conversation().player();
                if (player.equals(p1.getUUID()) || player.equals(p2.getUUID())) {
                    beforeReturn.add(!returned[0]);
                }
            });
            BarkConversationHandle talk1 = Barks.talk(bye(gone).build(), p1);
            returned[0] = true;
            returned[0] = false;
            BarkConversationHandle talk2 = Barks.talk(bye(far).build(), p2);
            returned[0] = true;
            whenHeard.unregister();
            assertHeardOnce(helper, heard1, talk1, BarkOutcome.SPEAKER_GONE, "the conversation whose NPC is gone");
            assertHeardOnce(helper, heard2, talk2, BarkOutcome.PLAYER_LEFT, "the one whose player is too far");
            helper.assertTrue(beforeReturn.equals(List.of(true, true)), "each was heard before talk returned, got " + beforeReturn);

            BarkConversationHandle talking = Barks.talk(ask(busy).build(), p3);
            BarkStart<BarkConversationHandle> refused = Barks.talk(FAREWELL, p3, Map.of("teller", BarkSpeaker.of(other)));
            helper.assertTrue(!refused.started() && refused.handle().isEmpty(), "a start by id for P3, already talking, is refused, got "
                    + refused);
            helper.assertTrue(heard3.isEmpty(), "and is heard by no one, got " + heard3);
            talking.cancel();
            assertHeardOnce(helper, heard3, talking, BarkOutcome.CANCELLED, "the conversation P3 was in");
            forget(p1, p2, p3);
            room.succeed();
        });
    }

    /**
     * On an engine of the test's own: a conversation cancelled while it serves the server is heard, as on Barks' own. Then
     * the engine shuts down, as it does when the server stops: the conversation playing ends CANCELLED, its finish callback
     * is dropped and its end is heard by no one; and one started after it is CANCELLED at once and heard by no one either.
     */
    @GameTest
    public void noEndIsHeardAsTheServerShutsDown(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        engine.open(helper.getLevel().getServer());
        Villager npc = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        ServerPlayer p = transport.player(helper, 2, 2, 2, true, true);
        try {
            List<Ended> heard = heard(helper, p);
            BarkConversationHandle before = engine.talk(ask(npc).build(), p);
            before.cancel();
            assertHeardOnce(helper, heard, before, BarkOutcome.CANCELLED, "a conversation cancelled on the open engine");

            BarkConversationHandle playing = engine.talk(ask(npc).build(), p);
            helper.assertTrue(playing.moment().isPresent(), "the next conversation plays, got " + playing.outcome());
            List<BarkOutcome> callbacks = new CopyOnWriteArrayList<>();
            playing.onFinish(callbacks::add);
            engine.clear();
            helper.assertTrue(playing.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "shutting down cancels it, got "
                    + playing.outcome());
            helper.assertTrue(callbacks.isEmpty(), "its finish callback is dropped, got " + callbacks);
            helper.assertTrue(heard.size() == 1, "and its end is heard by no one, got " + heard);

            BarkConversationHandle late = engine.talk(ask(npc).build(), p);
            helper.assertTrue(late.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "one started now is cancelled at once, got "
                    + late.outcome());
            helper.assertTrue(heard.size() == 1, "and heard by no one either, got " + heard);
        } finally {
            forget(p);
            engine.clear();
            transport.removePlayers(helper);
            npc.discard();
        }
        helper.succeed();
    }
}
