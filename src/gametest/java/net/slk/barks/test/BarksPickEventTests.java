package net.slk.barks.test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTriggers;
import net.slk.barks.api.Barks;
import net.slk.barks.core.BarkServices;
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
 * Game tests of 0.15.0's pick event, {@link BarkEvents#registerPicked}. Its eight behaviours:
 * <ol>
 * <li>it hears the picks of a file's conversation a trigger started, with the conversation's id, the moment, the reply, the
 * player and the speaker the replies hung under;</li>
 * <li>a conversation built in Java with an id gives its picks that id, and one built without an id gives none;</li>
 * <li>a scene built in Java gives its picks no source, and a file's scene started by {@code /bark play} gives them its id,
 * each with the speaker its replies hung under;</li>
 * <li>it comes after the handle's pick callbacks, a file's reply's {@code run} and marks among them, and still fires when a
 * callback ended the conversation;</li>
 * <li>a listener that throws an exception or a LinkageError is logged, with the pick and its class, and the next one still
 * hears the pick; registering null throws;</li>
 * <li>a listener unregistered before the pick hears nothing, unregistering it twice does nothing, and one registered twice
 * and unregistered once hears the pick once;</li>
 * <li>a listener that unregisters itself from inside its own event hears no later pick, while the others hear both;</li>
 * <li>only an accepted pick fires it: a refused pick, and a pick that comes after the replies closed, fire nothing.</li>
 * </ol>
 *
 * <p>Everything plays on Barks' own engine, in {@link BarksMemoryTests}' {@link Room}s, for players who join as a client
 * without Barks would (see {@link Client}): replies come to them in chat, where a click picks. Listeners are global, so each
 * one here hears every test's picks: it keeps only those of its own test's players.
 */
public class BarksPickEventTests {
    /** The test pack's conversation, and the event its trigger {@code pick_event} fires on, which only these tests fire. */
    private static final Identifier PICK_EVENT = test("pick_event");
    /** The test pack's banter scene: the farmer asks, and the reply "Carry on." is picked at its step {@code answer}. */
    private static final Identifier BANTER = test("banter");
    /** The id the Java conversations here are given. */
    private static final Identifier TEA_TALK = test("tea_talk");
    /** The mark and the tag pick_event's reply "Left." sets on the player who picks it. */
    private static final Identifier WENT_LEFT = test("went_left");
    private static final String WENT_LEFT_TAG = "barks_test_went_left";

    private static final BarkReply TEA = BarkReply.of("tea", Component.literal("Tea.")).end();
    private static final BarkReply COFFEE = BarkReply.of("coffee", Component.literal("Coffee.")).end();

    /** Each test's watcher of its own players' picks, by the player's UUID: the listener after the throwing one hands them on. */
    private static final Map<UUID, Consumer<BarkPick>> WATCHERS = new ConcurrentHashMap<>();

    // Registered once for the whole run, as listeners are global: the first throws only for its own replies' ids, and the
    // second hands each pick to the watcher of its player, if a test watches that player. So the second is the "next
    // listener" after a throwing one.
    static {
        BarkEvents.registerPicked(new ThrowingPickListener());
        BarkEvents.registerPicked(pick -> {
            Consumer<BarkPick> watcher = WATCHERS.get(pick.player().getUUID());
            if (watcher != null) {
                watcher.accept(pick);
            }
        });
    }

    /** A Picked listener that fails on purpose for the replies "pick-throw-me" and "pick-link-me". A named class, so its name can be found in the log. */
    private static final class ThrowingPickListener implements BarkEvents.Picked {
        @Override
        public void picked(BarkPick pick) {
            String reply = pick.reply().id();
            if (reply.equals("pick-throw-me")) {
                throw new IllegalStateException("a deliberately failing Picked listener (aThrowingListenerIsLoggedAndOthersStillRun)");
            }
            if (reply.equals("pick-link-me")) {
                throw new NoClassDefFoundError("a deliberately missing class (aThrowingListenerIsLoggedAndOthersStillRun)");
            }
        }
    }

    private static Identifier test(String path) {
        return Identifier.fromNamespaceAndPath("barks_test", path);
    }

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /** Barks' own engine, which the rooms' players pick on. */
    private static BarkEngine engine() {
        return (BarkEngine) BarkServices.get();
    }

    /** A conversation of one moment, {@code ask}, where the speaker offers tea or coffee: either ends it. */
    private static BarkConversation.Builder teaOrCoffee(Entity speaker) {
        return BarkConversation.builder("ask").moment(BarkMoment.builder("ask").then(speaker, line("Tea or coffee?"))
                .replies(BarkReplies.of(TEA, COFFEE)).build());
    }

    /** Hands the picks of this player that the event brings to the watcher, from now on. */
    private static void watch(ServerPlayer player, Consumer<BarkPick> watcher) {
        WATCHERS.put(player.getUUID(), watcher);
    }

    /** Keeps the picks of this player that the event brings, in order, from now on. */
    private static List<BarkPick> heard(ServerPlayer player) {
        List<BarkPick> picks = new CopyOnWriteArrayList<>();
        watch(player, picks::add);
        return picks;
    }

    /** Stops watching these players, as their test ends. */
    private static void forget(ServerPlayer... players) {
        for (ServerPlayer player : players) {
            WATCHERS.remove(player.getUUID());
        }
    }

    /**
     * The test pack's trigger {@code pick_event}, on an event only this test fires, starts its conversation with the villager
     * tagged {@code pick_event}, the nearest to P. P's pick is heard with the conversation's id, the moment, the reply, P and
     * the villager, whom the replies hung under.
     */
    @GameTest(maxTicks = 300)
    public void aPickInATriggerStartedFileConversationFiresWithItsIdAndReply(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager teller = room.villager(1, 1);
            teller.addTag("pick_event");
            Client p = room.player("test-pick-trigger", 2, 2);
            List<BarkPick> heard = heard(p);
            BarkTriggers.fire(PICK_EVENT, p);
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isPresent(), "the event starts pick_event with P");
            helper.assertTrue(engine().triggers().runningOn(teller), "the trigger's conversation holds the villager");
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Right.") == PickResult.ACCEPTED, "P has not been shown pick_event's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(heard.size() == 1, "the pick is heard once, got " + heard);
                BarkPick pick = heard.getFirst();
                helper.assertTrue(pick.source().equals(Optional.of(PICK_EVENT)), "its source is the conversation's id, got " + pick);
                helper.assertTrue(pick.step().equals("ask") && pick.reply().id().equals("right"), "at the moment ask, the reply right, got "
                        + pick);
                helper.assertTrue(pick.player() == p, "by the very player who picked, got " + pick);
                helper.assertTrue(pick.speaker().equals(BarkSpeaker.of(teller)), "under the villager the trigger fired on, got " + pick);
                forget(p);
            });
        });
    }

    /** A conversation built in Java with an id gives its picks that id; one built without an id gives none. */
    @GameTest(maxTicks = 300)
    public void aPickInAJavaConversationBuiltWithAnIdFires(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager named = room.villager(1, 1);
            Villager nameless = room.villager(6, 1);
            Client p = room.player("test-pick-java", 1.5, 2.5);
            Client q = room.player("test-pick-java-noid", 6.5, 2.5);
            List<BarkPick> heardP = heard(p);
            List<BarkPick> heardQ = heard(q);
            Barks.talk(teaOrCoffee(named).id(TEA_TALK).build(), p);
            Barks.talk(teaOrCoffee(nameless).build(), q);
            boolean[] picked = {false, false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Tea.") == PickResult.ACCEPTED, "P has not been shown the replies yet");
                    picked[0] = true;
                }
                if (!picked[1]) {
                    helper.assertTrue(q.pick("Coffee.") == PickResult.ACCEPTED, "Q has not been shown the replies yet");
                    picked[1] = true;
                }
                helper.assertTrue(heardP.equals(List.of(BarkPick.of("ask", TEA, p, TEA_TALK, BarkSpeaker.of(named)))),
                        "P's pick is heard with the conversation's id and the villager, got " + heardP);
                helper.assertTrue(heardQ.equals(List.of(BarkPick.of("ask", COFFEE, q, null, BarkSpeaker.of(nameless)))),
                        "Q's, in a conversation with no id, with no source, got " + heardQ);
                forget(p, q);
            });
        });
    }

    /**
     * A scene built in Java gives its picks no source, and the test pack's banter, started by {@code /bark play}, gives its
     * picks the scene's id. Each pick names the speaker its replies hung under: the asker, and banter's farmer. Its padding
     * keeps other tests' players, such as BarksMemoryTests' banter player, out of range of this banter's "Carry on.", which
     * their own clicks would otherwise take.
     */
    @GameTest(maxTicks = 300, padding = 16)
    public void aPickInASceneFiresWithAnEmptySourceUnlessStartedById(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager asker = room.villager(1, 1);
            Villager guard = room.villager(10, 1);
            Villager farmer = room.villager(10, 3);
            Client p = room.player("test-pick-scene", 1.5, 2.5);
            Client q = room.player("test-pick-banter", 10.5, 2.5);
            List<BarkPick> heardP = heard(p);
            List<BarkPick> heardQ = heard(q);
            BarkReply ready = BarkReply.of("ready", Component.literal("Ready."));
            Barks.play(BarkScene.builder().then(asker, line("Ready?")).waitHere("ask", BarkReplies.of(ready)).build());
            List<String> answer = BarksMemoryTests.run(helper, "bark play barks_test:banter near test-pick-banter {guard: \""
                    + guard.getStringUUID() + "\", farmer: \"" + farmer.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:banter for test-pick-banter")), "/bark play starts the banter, got "
                    + answer);
            boolean[] picked = {false, false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Ready.") == PickResult.ACCEPTED, "P has not been shown the Java scene's replies yet");
                    picked[0] = true;
                }
                if (!picked[1]) {
                    helper.assertTrue(q.pick("Carry on.") == PickResult.ACCEPTED, "Q has not been shown the banter's replies yet");
                    picked[1] = true;
                }
                helper.assertTrue(heardP.equals(List.of(BarkPick.of("ask", ready, p, null, BarkSpeaker.of(asker)))),
                        "the Java scene's pick has no source, and the asker as its speaker, got " + heardP);
                helper.assertTrue(heardQ.size() == 1, "the banter's pick is heard once, got " + heardQ);
                BarkPick banter = heardQ.getFirst();
                // A file's reply is known by the id it names.
                helper.assertTrue(banter.source().equals(Optional.of(BANTER)) && banter.step().equals("answer")
                        && banter.reply().id().equals("carry_on") && banter.player() == q, "the banter's pick has the scene's id, its step and "
                        + "its reply, by Q, got " + banter);
                helper.assertTrue(banter.speaker().equals(BarkSpeaker.of(farmer)), "and the farmer, who asked, as its speaker, got " + banter);
                forget(p, q);
            });
        });
    }

    /**
     * The event comes after every pick callback: pick_event's reply "Left." sets its mark and runs its command, which tags P,
     * the conversation's memory records the pick, and a mod's own callback, added last, ends the conversation. The listener
     * sees all of that, and still hears the pick, though the conversation has ended.
     */
    @GameTest(maxTicks = 300)
    public void theEventComesAfterTheFilesRunAndMarks(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager teller = room.villager(1, 1);
            Client p = room.player("test-pick-after", 2, 2);
            List<String> answer = BarksMemoryTests.run(helper, "bark talk barks_test:pick_event test-pick-after {teller: \""
                    + teller.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:pick_event for test-pick-after")), "/bark talk starts pick_event, "
                    + "got " + answer);
            BarkSceneHandle talk = engine().scenes().conversationOf(p.getUUID()).orElseThrow(
                    () -> new AssertionError("P is in no conversation"));
            List<String> order = new CopyOnWriteArrayList<>();
            talk.onPick(pick -> {
                order.add("callback");
                talk.cancel();
            });
            watch(p, pick -> {
                BarkMemory memory = BarkMemory.shared(pick.player());
                order.add("event: " + (pick.player().entityTags().contains(WENT_LEFT_TAG) ? "tagged" : "not tagged") + ", "
                        + (memory.hasMark(WENT_LEFT) ? "marked" : "not marked") + ", "
                        + (memory.picked(PICK_EVENT, "ask", "left") ? "remembered" : "not remembered") + ", "
                        + talk.outcome().map(BarkOutcome::name).orElse("playing"));
            });
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Left.") == PickResult.ACCEPTED, "P has not been shown pick_event's replies yet");
                    picked[0] = true;
                }
                List<String> expected = List.of("callback", "event: tagged, marked, remembered, CANCELLED");
                helper.assertTrue(order.equals(expected), "the event comes after the run, the mark, the memory and the callback that "
                        + "ended it: expected " + expected + ", got " + order);
                forget(p);
            });
        });
    }

    /**
     * A listener that throws an exception or a LinkageError is logged at ERROR, with the pick and the listener's class, and
     * the next listener still hears the pick, which carries the conversation on to its end. registerPicked(null) throws
     * NullPointerException.
     */
    @GameTest(maxTicks = 400)
    public void aThrowingListenerIsLoggedAndOthersStillRun(GameTestHelper helper) {
        boolean threw = false;
        try {
            BarkEvents.registerPicked(null);
        } catch (NullPointerException e) {
            threw = true;
        }
        helper.assertTrue(threw, "registerPicked(null) throws NullPointerException");

        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-pick-throw", 1.5, 2.5);
            List<BarkPick> heard = heard(p);
            // ThrowingPickListener, registered before the watching listener, throws for both replies.
            BarkConversationHandle talk = Barks.talk(BarkConversation.builder("first")
                    .moment(BarkMoment.builder("first").then(villager, line("First?"))
                            .replies(BarkReplies.of(BarkReply.of("pick-throw-me", Component.literal("Throw.")).goTo("second"))).build())
                    .moment(BarkMoment.builder("second").then(villager, line("Second?"))
                            .replies(BarkReplies.of(BarkReply.of("pick-link-me", Component.literal("Link.")).end())).build())
                    .build(), p);
            List<String> errors = new CopyOnWriteArrayList<>();
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(pickLogging(p, "Throw.", errors) == PickResult.ACCEPTED, "P has not been shown first's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(pickLogging(p, "Link.", errors) == PickResult.ACCEPTED, "P has not been shown second's replies yet");
                    step[0] = 2;
                }
                List<String> ids = heard.stream().map(pick -> pick.reply().id()).toList();
                helper.assertTrue(ids.equals(List.of("pick-throw-me", "pick-link-me")), "the next listener still heard both picks, got "
                        + ids);
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "and the conversation went on to its end, "
                        + "got " + talk.outcome());
                helper.assertTrue(errors.size() == 2, "each failure was logged once at ERROR, got " + errors);
                String listener = ThrowingPickListener.class.getName();
                List<String> thrown = List.of(IllegalStateException.class.getName(), NoClassDefFoundError.class.getName());
                List<String> replies = List.of("pick-throw-me", "pick-link-me");
                for (int i = 0; i < 2; i++) {
                    String logged = errors.get(i);
                    helper.assertTrue(logged.contains(listener) && logged.contains("reply=BarkReply[id=" + replies.get(i))
                            && logged.contains("player=test-pick-throw") && logged.endsWith("(" + thrown.get(i) + ")"), "the error names the "
                            + "listener's class and the pick, with the " + thrown.get(i) + ", got " + logged);
                }
                forget(p);
            });
        });
    }

    /**
     * Picks the reply with this text, as {@link Client#pick} does, keeping what the barks logger logs at ERROR meanwhile that
     * names {@link ThrowingPickListener}: the message, then the class of what was thrown in brackets.
     */
    private static PickResult pickLogging(Client player, String text, List<String> errors) {
        String listener = ThrowingPickListener.class.getName();
        AbstractAppender appender = new AbstractAppender("BarksPickEventTests " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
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
            return player.pick(text);
        } finally {
            root.removeAppender(appender);
            appender.stop();
        }
    }

    /**
     * A listener unregistered before the pick hears nothing, and unregistering it again does nothing. A listener registered
     * twice and unregistered once hears the pick once, by its other registration.
     */
    @GameTest(maxTicks = 300)
    public void anUnregisteredListenerHearsNothing(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-pick-unregistered", 1.5, 2.5);
            UUID mine = p.getUUID();
            List<String> heard = new CopyOnWriteArrayList<>();
            BarkEvents.Registration gone = BarkEvents.registerPicked(pick -> {
                if (pick.player().getUUID().equals(mine)) {
                    heard.add("gone");
                }
            });
            BarkEvents.Picked twice = pick -> {
                if (pick.player().getUUID().equals(mine)) {
                    heard.add("twice");
                }
            };
            BarkEvents.Registration first = BarkEvents.registerPicked(twice);
            BarkEvents.Registration second = BarkEvents.registerPicked(twice);
            gone.unregister();
            gone.unregister();
            first.unregister();
            Barks.talk(teaOrCoffee(villager).build(), p);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Tea.") == PickResult.ACCEPTED, "P has not been shown the replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(heard.equals(List.of("twice")), "only the listener still registered heard the pick, once, got " + heard);
                second.unregister();
            });
        });
    }

    /**
     * A listener that unregisters itself from inside its own event hears that pick and no later one, while the other
     * listeners hear both.
     */
    @GameTest(maxTicks = 400)
    public void aListenerThatUnregistersItselfHearsNoMore(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-pick-unhook", 1.5, 2.5);
            UUID mine = p.getUUID();
            List<BarkPick> heard = heard(p);
            List<String> unhooked = new CopyOnWriteArrayList<>();
            AtomicReference<BarkEvents.Registration> registration = new AtomicReference<>();
            registration.set(BarkEvents.registerPicked(pick -> {
                if (pick.player().getUUID().equals(mine)) {
                    unhooked.add(pick.reply().id());
                    registration.get().unregister();
                }
            }));
            Barks.talk(BarkConversation.builder("first")
                    .moment(BarkMoment.builder("first").then(villager, line("First?"))
                            .replies(BarkReplies.of(BarkReply.of("one", Component.literal("One.")).goTo("second"))).build())
                    .moment(BarkMoment.builder("second").then(villager, line("Second?"))
                            .replies(BarkReplies.of(BarkReply.of("two", Component.literal("Two.")).end())).build())
                    .build(), p);
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("One.") == PickResult.ACCEPTED, "P has not been shown first's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(p.pick("Two.") == PickResult.ACCEPTED, "P has not been shown second's replies yet");
                    step[0] = 2;
                }
                List<String> ids = heard.stream().map(pick -> pick.reply().id()).toList();
                helper.assertTrue(ids.equals(List.of("one", "two")), "the other listeners heard both picks, got " + ids);
                helper.assertTrue(unhooked.equals(List.of("one")), "the listener that unregistered itself heard only the first, got "
                        + unhooked);
                registration.get().unregister();
                forget(p);
            });
        });
    }

    /**
     * Only an accepted pick fires the event: Q's click on a reply that is P's is refused, and P's clicks after P's first was
     * accepted, on another reply or the same one, come too late, as the replies have closed. Q is shown P's replies in chat
     * with no click, so Q's click is made through the engine with the set and index of P's.
     */
    @GameTest(maxTicks = 300)
    public void aRefusedOrLatePickFiresNoEvent(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager villager = room.villager(1, 1);
            Client p = room.player("test-pick-late", 1.5, 2.5);
            Client q = room.player("test-pick-refused", 2.5, 2.5);
            List<BarkPick> heardP = heard(p);
            List<BarkPick> heardQ = heard(q);
            Barks.talk(teaOrCoffee(villager).build(), p);
            int[] step = {0};
            PickResult[] late = new PickResult[2];
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    // Q is shown P's replies gray, with no click: Q clicks as P's click would, through the engine.
                    Optional<Click> click = clickOf(p, "Tea.");
                    helper.assertTrue(click.isPresent() && shownInChat(q, "Tea."), "P and Q have not been shown P's replies yet");
                    PickResult refused = engine().pickReply(q, click.get().set(), click.get().index(), true);
                    helper.assertTrue(refused == PickResult.REFUSED, "Q's click on P's reply is refused, got " + refused);
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(p.pick("Tea.") == PickResult.ACCEPTED, "P's pick is accepted");
                    late[0] = p.pick("Coffee.");
                    late[1] = p.pick("Tea.");
                    step[0] = 2;
                }
                helper.assertTrue(late[0] == PickResult.CLOSED && late[1] == PickResult.CLOSED, "P's later clicks find the replies "
                        + "closed, got " + late[0] + " and " + late[1]);
                helper.assertTrue(heardP.equals(List.of(BarkPick.of("ask", TEA, p, null, BarkSpeaker.of(villager)))), "only P's "
                        + "accepted pick is heard, once, got " + heardP);
                helper.assertTrue(heardQ.isEmpty(), "Q's refused click is never heard, got " + heardQ);
                forget(p, q);
            });
        });
    }

    /** The set and the index a click on a reply in chat names, as its {@code /bark reply <set> <index>} does. */
    private record Click(int set, int index) {}

    /** The click on the reply with this text in the player's chat, latest set first, or empty if none is theirs to click. */
    private static Optional<Click> clickOf(Client player, String text) {
        for (Component chat : player.chats().reversed()) {
            for (Component part : chat.getSiblings()) {
                if (part.getString().equals("[" + text + "]") && part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand click) {
                    String[] words = click.command().split(" "); // "/bark reply <set> <index>"
                    return Optional.of(new Click(Integer.parseInt(words[2]), Integer.parseInt(words[3])));
                }
            }
        }
        return Optional.empty();
    }

    /** Whether the player was shown a reply with this text in chat, theirs to pick or not. */
    private static boolean shownInChat(Client player, String text) {
        return player.chats().stream().flatMap(chat -> chat.getSiblings().stream())
                .anyMatch(part -> part.getString().equals("[" + text + "]"));
    }
}
