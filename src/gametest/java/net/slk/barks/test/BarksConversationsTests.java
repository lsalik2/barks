package net.slk.barks.test;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.ChatFormatting;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.api.Barks;
import net.slk.barks.api.StartedLine;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.BarksDataLoader;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.ConversationTemplate;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.test.BarksMemoryTests.Client;
import net.slk.barks.test.BarksMemoryTests.Room;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.jspecify.annotations.Nullable;

/**
 * Game tests of 0.11.0's conversations, which need speakers, so a running level. The first only build conversations: what a
 * moment and a conversation refuse as they are built. The rest walk the guide's dojo on a stage of each test's own (see
 * {@link Stage}), as BarksRepliesTests does: the moments in order, picks and where they lead, checks, asked again at the pick,
 * time limits, the player walking away, and stopping. The last play conversation files whose moments and replies hold a one-of, picked with a seeded
 * random source. Another test's mock players may be in range: to this transport they have no Barks, so everything is checked per
 * player.
 */
public class BarksConversationsTests {
    /** The ticks the neutral emotion's arrival opens a bubble for, before typing starts. */
    private static final int OPENING = BarkTiming.openingTicks(BarkEmotions.NEUTRAL.arrival());

    private static final String GREET = "You've returned. Ready for your test?";
    private static final String EXPLAIN = "Three strikes. No blocking.";
    private static final String HEH = "Heh";
    private static final String GOODBYE = "Come back when you are.";
    private static final String BEGIN = "Then begin.";
    private static final String SILENCE = "Well? Cat got your tongue?";
    /** What P says over their own head, echoing a reply. */
    private static final String ECHO = "Ready, sensei.";
    private static final String GREET_REPLIES = "replies I'm ready.|What's the test?|Not yet.";

    /** What S asks for at the shop's ask (see {@link Stage#shop}). */
    private static final String ASK = "That'll be a gold ingot.";
    /** What S says at the shop's paid. */
    private static final String THANKS = "Much obliged.";
    private static final String PAY_REPLIES = "replies Pay a gold ingot.|Leave.";

    /** Each test's watcher of the Started events of its own speaker, by the speaker's UUID: see {@link Stage#watchStarted}. */
    private static final Map<UUID, Consumer<StartedLine>> STARTED_WATCHERS = new ConcurrentHashMap<>();
    /** Each test's watcher of the Picked events of its own player, by the player's UUID: see {@link Stage#watchPicked}. */
    private static final Map<UUID, Consumer<BarkPick>> PICKED_WATCHERS = new ConcurrentHashMap<>();
    /** Each test's BeforeSay listener for its own speaker, by the speaker's UUID: see {@link Stage#watchBeforeSay}. */
    private static final Map<UUID, BarkEvents.BeforeSay> BEFORE_SAY_WATCHERS = new ConcurrentHashMap<>();

    /** What S says to everyone while a private copy runs: long enough to be still in its turn as the copy's next one starts. */
    private static final String CHATTER = "Lovely weather we're having today, isn't it, everyone?";
    /** What S says to P alone. */
    private static final String PSST = "Psst. Over here.";
    /** What S says before a shared scene holds it at a waiting step. */
    private static final String HOLD = "Hold on, everyone.";

    // Registered once for the whole run, as listeners are global: each hands a line or a pick to the watcher of its speaker or
    // its player, if a test watches them, so no other test sees it.
    static {
        BarkEvents.registerStarted(line -> {
            Consumer<StartedLine> watcher = line.speaker().entity().map(entity -> STARTED_WATCHERS.get(entity.getUUID())).orElse(null);
            if (watcher != null) {
                watcher.accept(line);
            }
        });
        BarkEvents.registerPicked(pick -> {
            Consumer<BarkPick> watcher = PICKED_WATCHERS.get(pick.player().getUUID());
            if (watcher != null) {
                watcher.accept(pick);
            }
        });
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            BarkEvents.BeforeSay watcher = speaker.entity().map(entity -> BEFORE_SAY_WATCHERS.get(entity.getUUID())).orElse(null);
            return watcher == null ? bark : watcher.beforeSay(speaker, bark);
        });
    }

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    private static BarkReply reply(String text) {
        return BarkReply.of(text, Component.literal(text));
    }

    /** Whether the player has a gold ingot, as the shop's pay asks. */
    private static boolean hasGold(ServerPlayer player) {
        return player.getInventory().contains(stack -> stack.is(Items.GOLD_INGOT));
    }

    /** Gives the player a gold ingot. */
    private static void giveGold(ServerPlayer player) {
        player.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT));
    }

    /** Takes the player's gold ingot, as spending it would. */
    private static void spendGold(ServerPlayer player) {
        player.getInventory().clearContent();
    }

    /** The shop's pay, which leads to paid, offered only while the conversation's player has a gold ingot. */
    private static BarkReply pay() {
        return BarkReply.of("pay", Component.literal("Pay a gold ingot.")).showIf(BarksConversationsTests::hasGold).goTo("paid");
    }

    /** The shop's leave, which ends the conversation. */
    private static BarkReply leave() {
        return BarkReply.of("leave", Component.literal("Leave.")).end();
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

    private static void assertOutcome(GameTestHelper helper, BarkConversationHandle talk, BarkOutcome expected, String what) {
        helper.assertTrue(talk.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + talk.outcome());
    }

    @GameTest
    public void aConversationIsRefusedWhenItCantPlay(GameTestHelper helper) {
        Entity s = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity t = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        try {
            BarkMoment end = BarkMoment.builder("end").then(s, line("Bye")).build();
            BarkMoment toNowhere = BarkMoment.builder("greet").then(s, line("Hi"))
                    .replies(BarkReplies.of(reply("Hi").goTo("nowhere"))).build();
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(toNowhere).build(), "an undefined goTo");
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(BarkMoment.builder("greet").then(s, line("Hi")).next("nowhere")
                    .build()).build(), "an undefined next");
            BarkMoment greet = BarkMoment.builder("greet").then(s, line("Hi")).replies(BarkReplies.of(reply("Bye").goTo("end"))).build();
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(greet).moment(end)
                    .moment(BarkMoment.builder("greet").then(t, line("Yo")).build()).build(), "two moments named greet");
            assertRefused(helper, () -> BarkConversation.builder("start").moment(greet).moment(end).build(), "an undefined start");
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(BarkMoment.builder("greet").then(s, line("Hi"))
                    .replies(BarkReplies.of(reply("Bye").goTo("end"), reply("Hm"))).build()).moment(end).build(),
                    "a reply with no goTo or ends");
            BarkReplies checked = BarkReplies.of(reply("A").showIf(x -> true).goTo("end"), reply("B").showIf(x -> true).end());
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(BarkMoment.builder("greet").then(s, line("Hi"))
                    .replies(checked).build()).moment(end).build(), "a moment whose replies all have checks and no time limit");
            assertRefused(helper, () -> BarkConversation.builder("greet").moment(BarkMoment.builder("greet").then(s, line("Hi"))
                    .replies(checked).timeLimit(40, "nowhere").build()).moment(end).build(), "an undefined time-limit moment");
            assertRefused(helper, () -> BarkConversation.builder("a").moment(BarkMoment.builder("a").next("b").build())
                    .moment(BarkMoment.builder("b").next("a").build()).build(), "a.next(b) with b.next(a), neither with turns or replies");
            assertRefused(helper, () -> BarkConversation.builder("a").moment(BarkMoment.builder("a").replies(checked.under(s))
                    .timeLimit(40, "b").build()).moment(BarkMoment.builder("b").next("a").build()).moment(end).build(),
                    "a loop through a moment of checked replies alone, which may show none, and back");

            // What a moment refuses as it is built.
            assertRefused(helper, () -> BarkMoment.builder("m").replies(BarkReplies.of(reply("A").end())).build(),
                    "replies with no under in a moment with no turns");
            assertRefused(helper, () -> BarkMoment.builder("m").then(BarkTurn.of(s, line("Hi")).reaction(BarkReaction.cutIn())).build(),
                    "a cut in as a moment's first turn");
            assertRefused(helper, () -> BarkMoment.builder("m").then(BarkTurn.of(s, line("Hi")).reaction(BarkReaction.aside())).build(),
                    "an aside as a moment's first turn");
            assertRefused(helper, () -> BarkMoment.builder("m").then(BarkSpeaker.onScreen(p, .5f, .5f), line("Hi"))
                    .replies(BarkReplies.of(reply("A").end())).build(), "replies hung under the screen spot before them");

            // What is allowed: a loop with a turn in it, a moment nothing reaches, and replies hung under the last turn.
            BarkConversation loop = BarkConversation.builder("a").moment(BarkMoment.builder("a").then(s, line("Again")).next("b").build())
                    .moment(BarkMoment.builder("b").next("a").build()).moment(BarkMoment.builder("lost").then(t, line("?")).build()).build();
            helper.assertTrue(loop.moments().size() == 3, "a loop through a turn is fine, and so is an unreachable moment, got " + loop);
            BarkMoment hung = BarkMoment.builder("m").then(s, line("Hi")).then(BarkTurn.of(t, line("Heh")).reaction(BarkReaction.aside()))
                    .replies(BarkReplies.of(reply("A").end())).build();
            helper.assertTrue(hung.replies().orElseThrow().under().equals(Optional.of(BarkSpeaker.of(s))),
                    "a moment's replies hang under its last turn that isn't an aside, got " + hung.replies());
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(p);
        }
        helper.succeed();
    }

    // Conversations on a stage of each test's own.

    /**
     * A conversation test's own engine, as BarksRepliesTests's stage: the dojo, with villagers S (the sensei) and T (the
     * student), and P, a reader on this build's protocol who tracks them, stands within reach of both, and is the
     * conversation's player. Each tick it runs the test's actions first, then the engine's pass, so a move or a pick an action
     * makes is seen by that tick's pass.
     */
    private static final class Stage {
        final GameTestHelper helper;
        final MinecraftServer server;
        final RecordingTransport transport = new RecordingTransport();
        final BarkEngine engine;
        final Entity s;
        final Entity t;
        final ServerPlayer p;
        private final List<Runnable> actions = new CopyOnWriteArrayList<>();
        private final List<UUID> watched = new ArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.engine = new BarkEngine(transport, ServerConfig::new);
            engine.open(server);
            this.s = villager(1, 1);
            this.t = villager(3, 1);
            this.p = player(2, 3);
            helper.onEachTick(() -> {
                actions.forEach(Runnable::run);
                engine.tick(server);
            });
        }

        Entity villager(int x, int z) {
            return helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, x, 2, z);
        }

        /** Places another reader on this build's protocol, who tracks every speaker. */
        ServerPlayer player(double x, double z) {
            return transport.player(helper, x, 2, z, true, true);
        }

        void moveTo(ServerPlayer player, double x, double z) {
            player.snapTo(helper.absoluteVec(new Vec3(x, 2, z)));
        }

        /** Hands the Started events of this speaker's lines to the watcher, until the stage ends. */
        void watchStarted(Entity speaker, Consumer<StartedLine> watcher) {
            STARTED_WATCHERS.put(speaker.getUUID(), watcher);
            watched.add(speaker.getUUID());
        }

        /** Runs the listener for this speaker's lines before they are said, until the stage ends. */
        void watchBeforeSay(Entity speaker, BarkEvents.BeforeSay listener) {
            BEFORE_SAY_WATCHERS.put(speaker.getUUID(), listener);
            watched.add(speaker.getUUID());
        }

        /** The picks of this player the Picked listeners hear from now, until the stage ends, in order. */
        List<BarkPick> watchPicked(ServerPlayer player) {
            List<BarkPick> heard = new CopyOnWriteArrayList<>();
            PICKED_WATCHERS.put(player.getUUID(), heard::add);
            watched.add(player.getUUID());
            return heard;
        }

        /**
         * A shop: at ask, S asks for a gold ingot, with these replies, which wait 1000 ticks before silence; paid, where S
         * thanks the player, leads back to ask; and silence ends.
         */
        BarkConversation shop(BarkReply... replies) {
            return BarkConversation.builder("ask")
                    .moment(BarkMoment.builder("ask").then(s, line(ASK)).replies(BarkReplies.of(replies)).timeLimit(1000, "silence").build())
                    .moment(BarkMoment.builder("paid").then(s, line(THANKS)).next("ask").build())
                    .moment(silence()).build();
        }

        /** The guide's replies to greet: ready leads to test, what to explain, and not to goodbye. */
        BarkReplies greetReplies() {
            return BarkReplies.of(BarkReply.of("ready", Component.literal("I'm ready.")).goTo("test"),
                    BarkReply.of("what", Component.literal("What's the test?")).goTo("explain"),
                    BarkReply.of("not", Component.literal("Not yet.")).goTo("goodbye"));
        }

        /** Greet's turn, for a test to give its ending. */
        BarkMoment.Builder greet() {
            return BarkMoment.builder("greet").then(s, line(GREET));
        }

        /**
         * The dojo with this greet: explain, where S explains and T whispers an aside, then greet again; goodbye, which ends;
         * and test, which ends.
         */
        BarkConversation.Builder dojo(BarkMoment greet) {
            return BarkConversation.builder("greet").moment(greet)
                    .moment(BarkMoment.builder("explain").then(s, line(EXPLAIN))
                            .then(BarkTurn.of(t, Bark.of(Component.literal(HEH)).shape(BarkShape.WHISPER).build()).reaction(BarkReaction.aside()))
                            .next("greet").build())
                    .moment(BarkMoment.builder("goodbye").then(s, line(GOODBYE)).end().build())
                    .moment(BarkMoment.builder("test").then(s, line(BEGIN)).build());
        }

        /**
         * A per-player conversation with S, to start with the player named: S greets them by name, and the replies under S lead
         * to bye, where S says goodbye, or end it.
         */
        BarkConversation.Builder privateTalk(String name) {
            return BarkConversation.builder("hello")
                    .moment(BarkMoment.builder("hello").then(s, line("Hello, " + name + "."))
                            .replies(BarkReplies.of(BarkReply.of("bye", Component.literal("Bye, " + name + ".")).goTo("bye"),
                                    BarkReply.of("stay", Component.literal("Stay, " + name + ".")).end())).build())
                    .moment(BarkMoment.builder("bye").then(s, line("Goodbye, " + name + ".")).build())
                    .perPlayer();
        }

        /** A shared scene in which S says {@link #HOLD}, then waits at hold until it is continued or stopped. */
        BarkScene holdingS() {
            return BarkScene.builder().then(s, line(HOLD)).waitHere("hold").build();
        }

        /** The tick the first bubble of this text the player was sent ends its turn on the server, after its hold. */
        long turnEnd(ServerPlayer player, String text) {
            ShowBarkPayload show = show(player, text);
            return sent(player, "show " + text).getFirst() + show.thinkingTicks() + OPENING + show.typingTicks() + show.holdTicks();
        }

        /** Silence, which a time limit leads to: S asks again, and the conversation ends. */
        BarkMoment silence() {
            return BarkMoment.builder("silence").then(s, line(SILENCE)).build();
        }

        /** The guide's dojo. */
        BarkConversation dojo() {
            return dojo(greet().replies(greetReplies()).build()).build();
        }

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

        long now() {
            return server.getTickCount();
        }

        /** The ticks this player was sent this ("show <text>", "replies <text>|<text>" or "close <picked>") on, in order. */
        List<Long> sent(ServerPlayer player, String what) {
            return transport.sentTicks(player, what);
        }

        /** The first bubble of this text the player was sent. */
        ShowBarkPayload show(ServerPlayer player, String text) {
            List<ShowBarkPayload> shows = transport.shows(player).stream().filter(show -> show.text().getString().equals(text)).toList();
            helper.assertTrue(!shows.isEmpty(), "the player was sent \"" + text + "\", got " + transport.got(player));
            return shows.getFirst();
        }

        /** The bubbles of this text P was sent, in order. */
        List<ShowBarkPayload> shows(String text) {
            return transport.shows(p).stream().filter(show -> show.text().getString().equals(text)).toList();
        }

        /** Where the nth bubble of this text P was sent, from 0, finishes typing on the server. */
        long typingEnd(String text, int nth) {
            List<ShowBarkPayload> shows = shows(text);
            helper.assertTrue(shows.size() > nth, "P was sent \"" + text + "\" " + (nth + 1) + " times, got " + transport.got(p));
            ShowBarkPayload show = shows.get(nth);
            return sent(p, "show " + text).get(nth) + show.thinkingTicks() + OPENING + show.typingTicks();
        }

        long typingEnd(String text) {
            return typingEnd(text, 0);
        }

        /** Where the first bubble of this text P was sent ends its turn on the server, after its hold. */
        long turnEnd(String text) {
            return typingEnd(text) + shows(text).getFirst().holdTicks();
        }

        /** The latest set of replies the player was sent. */
        ShowRepliesPayload replies(ServerPlayer player) {
            List<ShowRepliesPayload> replies = transport.replies(player);
            helper.assertTrue(!replies.isEmpty(), "the player was sent replies, got " + transport.got(player));
            return replies.getLast();
        }

        /** The tick P was first sent replies on, or -1 if never. */
        long shownAt() {
            return transport.got(p).stream().filter(what -> what.startsWith("replies ")).findFirst()
                    .map(what -> sent(p, what).getFirst()).orElse(-1L);
        }

        /** Whether P was shown a set of replies at least this many ticks ago. */
        boolean shownFor(int ticks) {
            long at = shownAt();
            return at >= 0 && now() >= at + ticks;
        }

        /** A pick from a hit, of the latest set P was sent, as the fabric receiver makes it. */
        PickResult pick(ServerPlayer player, int index) {
            return engine.pickReply(player, replies(p).setId(), index, false);
        }

        /** The close a set of replies gets when it closes with this reply picked, or -1 for none: an entity's, with no place. */
        CloseRepliesPayload closed(ShowRepliesPayload set, int picked) {
            return new CloseRepliesPayload(set.setId(), picked, Optional.empty());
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
            helper.runAfterDelay(delay, () -> {
                try {
                    checks.run();
                } finally {
                    end();
                }
                helper.succeed();
            });
        }

        /** Ends the stage: clears its engine, stops watching its speakers and players and takes its mock players out of the level. */
        void end() {
            actions.clear();
            watched.forEach(STARTED_WATCHERS::remove);
            watched.forEach(PICKED_WATCHERS::remove);
            watched.forEach(BEFORE_SAY_WATCHERS::remove);
            engine.clear();
            transport.removePlayers(helper);
        }
    }

    @GameTest(maxTicks = 400)
    public void momentsPlayInOrder(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4); // an eavesdropper on protocol 6
            long startedAt = stage.now();
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] pickedAt = {-1};
            PickResult[] results = new PickResult[2];
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                results[0] = stage.pick(q, 1);
                results[1] = stage.pick(stage.p, 1);
            });
            stage.checkLater(300, () -> {
                List<String> expected = List.of("show " + GREET, GREET_REPLIES, "close 1", "show " + EXPLAIN, "show " + HEH, "show " + GREET,
                        GREET_REPLIES);
                stage.transport.expect(helper, stage.p, expected, "P is sent greet, its replies, explain, then greet again");
                helper.assertTrue(stage.sent(stage.p, "show " + GREET).getFirst() == startedAt, "greet starts as talk is called, on tick "
                        + startedAt + ", got " + stage.sent(stage.p, "show " + GREET));
                long first = stage.typingEnd(GREET) + BarkTiming.BEAT_TICKS;
                long second = stage.typingEnd(GREET, 1) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p, GREET_REPLIES).equals(List.of(first, second)), "the replies show a beat after each "
                        + "greet finishes typing, on " + first + " and " + second + ", got " + stage.sent(stage.p, GREET_REPLIES));
                helper.assertTrue(results[0] == PickResult.REFUSED, "Q may not pick P's reply, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.ACCEPTED, "P's pick is accepted, got " + results[1]);
                helper.assertTrue(stage.sent(stage.p, "show " + EXPLAIN).equals(List.of(pickedAt[0])), "explain starts on the pick, "
                        + pickedAt[0] + ", got " + stage.sent(stage.p, "show " + EXPLAIN));
                long again = stage.typingEnd(EXPLAIN) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p, "show " + GREET).get(1) == again, "greet comes again a beat after explain finishes "
                        + "typing, on " + again + ", got " + stage.sent(stage.p, "show " + GREET));
                for (ShowRepliesPayload set : stage.transport.replies(stage.p)) {
                    helper.assertTrue(set.entityId() == stage.s.getId(), "greet's replies hang under S, got entity " + set.entityId());
                    helper.assertTrue(set.replies().stream().allMatch(ShowRepliesPayload.ReplyEntry::mine), "each is P's, got " + set.replies());
                }
                helper.assertTrue(stage.transport.replies(q).size() == 2, "Q sees both sets too, got " + stage.transport.got(q));
                for (ShowRepliesPayload set : stage.transport.replies(q)) {
                    helper.assertTrue(set.replies().stream().noneMatch(ShowRepliesPayload.ReplyEntry::mine), "none is Q's, got " + set.replies());
                }
                helper.assertTrue(stage.transport.replies(stage.p).getFirst().setId() != stage.replies(stage.p).setId(), "greet's second "
                        + "showing is a set of its own");
                helper.assertTrue(!talk.isDone() && talk.moment().equals(Optional.of("greet")), "the conversation waits at greet, got "
                        + talk.outcome() + " at " + talk.moment());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aReplyThatEndsFinishesTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] pickedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                stage.pick(stage.p, 2);
            });
            stage.checkLater(200, () -> {
                stage.transport.expect(helper, stage.p, List.of("show " + GREET, GREET_REPLIES, "close 2", "show " + GOODBYE),
                        "P is sent greet, its replies, and goodbye");
                helper.assertTrue(stage.sent(stage.p, "show " + GOODBYE).equals(List.of(pickedAt[0])), "goodbye starts on the pick, got "
                        + stage.sent(stage.p, "show " + GOODBYE));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation");
                helper.assertTrue(finishedAt[0] == stage.turnEnd(GOODBYE), "it finishes as goodbye's turn ends, on tick "
                        + stage.turnEnd(GOODBYE) + ", got " + finishedAt[0]);
                helper.assertTrue(talk.moment().isEmpty(), "and is in no moment once done, got " + talk.moment());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aReplyThatEndsPlaysItsOwnTurnsFirst(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkReply coward = BarkReply.of("not", Component.literal("Not yet.")).then(List.of(BarkTurn.of(stage.t, line("Coward.")))).end();
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("greet").moment(stage.greet().replies(BarkReplies.of(coward))
                    .build()).build(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] pickedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                stage.pick(stage.p, 0);
            });
            stage.checkLater(200, () -> {
                stage.transport.expect(helper, stage.p, List.of("show " + GREET, "replies Not yet.", "close 0", "show Coward."),
                        "P is sent greet, its reply, and T's turn from the reply");
                helper.assertTrue(stage.sent(stage.p, "show Coward.").equals(List.of(pickedAt[0])), "T's turn starts on the pick, got "
                        + stage.sent(stage.p, "show Coward."));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation");
                // Greet's asking line, which held while the replies showed, may still be in its turn as T's ends.
                long over = Math.max(stage.turnEnd("Coward."), stage.turnEnd(GREET));
                helper.assertTrue(finishedAt[0] == over, "it finishes once T's turn and greet's have ended, on tick " + over + ", got "
                        + finishedAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void pickCallbacksNameTheMoment(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversation dojo = stage.dojo();
            // Started from another thread, as a mod may: talk returns before the conversation starts on the server thread, so
            // the watcher has the handle as the first line starts.
            BarkConversationHandle talk = CompletableFuture.supplyAsync(() -> stage.engine.talk(dojo, stage.p)).join();
            Optional<String> atFirst = talk.moment();
            List<String> started = new CopyOnWriteArrayList<>();
            Consumer<StartedLine> watcher = line -> started.add(line.bark().text().getString() + " in " + talk.moment().orElse("none"));
            stage.watchStarted(stage.s, watcher);
            stage.watchStarted(stage.t, watcher);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            List<Optional<String>> momentInCallback = new CopyOnWriteArrayList<>();
            talk.onPick(pick -> {
                picks.add(pick);
                momentInCallback.add(talk.moment());
            });
            List<Optional<String>> afterPick = new ArrayList<>();
            stage.once(() -> stage.shownFor(3), () -> {
                stage.pick(stage.p, 1);
                afterPick.add(talk.moment());
            });
            stage.once(() -> stage.sent(stage.p, GREET_REPLIES).size() == 2, talk::cancel);
            stage.checkLater(300, () -> {
                helper.assertTrue(atFirst.isEmpty(), "the conversation is in no moment before it starts, got " + atFirst);
                BarkReply what = dojo.moments().getFirst().replies().orElseThrow().replies().get(1);
                helper.assertTrue(picks.equals(List.of(BarkPick.of("greet", what, stage.p, null, BarkSpeaker.of(stage.s)))),
                        "onPick gets greet, the reply and P, no source, as the dojo has no id, and S, whom the replies hung under, got "
                        + picks);
                helper.assertTrue(picks.getFirst().player() == stage.p, "the very player who picked");
                helper.assertTrue(momentInCallback.equals(List.of(Optional.of("greet"))), "the callback runs while greet's replies are open, "
                        + "got " + momentInCallback);
                helper.assertTrue(afterPick.equals(List.of(Optional.of("explain"))), "after the pick it is in explain, got " + afterPick);
                List<String> expected = List.of(GREET + " in greet", EXPLAIN + " in explain", HEH + " in explain", GREET + " in greet");
                helper.assertTrue(started.equals(expected), "each line starts in its own moment: expected " + expected + ", got " + started);
                assertOutcome(helper, talk, BarkOutcome.CANCELLED, "the conversation, cancelled at the end");
                helper.assertTrue(talk.moment().isEmpty(), "and in no moment then, got " + talk.moment());
                helper.assertTrue(talk.player().equals(stage.p.getUUID()), "its player is P, got " + talk.player());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aMomentWithOnlyRepliesShowsThemAtOnce(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkMoment ask = BarkMoment.builder("ask").replies(BarkReplies.of(reply("Hello.").goTo("greet"), reply("Bye.").end())
                    .under(stage.s)).build();
            BarkConversation conversation = BarkConversation.builder("ask").moment(ask)
                    .moment(BarkMoment.builder("greet").then(stage.s, line(GREET)).build()).build();
            long startedAt = stage.now();
            BarkConversationHandle talk = stage.engine.talk(conversation, stage.p);
            long[] pickedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                stage.pick(stage.p, 0);
            });
            stage.checkLater(200, () -> {
                ShowRepliesPayload set = stage.transport.replies(stage.p).getFirst();
                helper.assertTrue(stage.sent(stage.p, "replies Hello.|Bye.").equals(List.of(startedAt)), "the replies show as talk is "
                        + "called, on tick " + startedAt + ", got " + stage.transport.got(stage.p));
                helper.assertTrue(set.askingLineId() == -1, "with no asking line, got " + set.askingLineId());
                helper.assertTrue(set.entityId() == stage.s.getId(), "under S, got entity " + set.entityId());
                stage.transport.expect(helper, stage.p, List.of("replies Hello.|Bye.", "close 0", "show " + GREET),
                        "and the pick leads to greet");
                helper.assertTrue(stage.sent(stage.p, "show " + GREET).equals(List.of(pickedAt[0])), "on the pick, got "
                        + stage.sent(stage.p, "show " + GREET));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation");
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aFailedCheckHidesItsReply(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<ServerPlayer> asked = new CopyOnWriteArrayList<>();
            BarkReplies replies = BarkReplies.of(BarkReply.of("ready", Component.literal("I'm ready.")).goTo("test").showIf(player -> {
                asked.add(player);
                return false;
            }), BarkReply.of("what", Component.literal("What's the test?")).goTo("explain"),
                    BarkReply.of("not", Component.literal("Not yet.")).goTo("goodbye").showIf(player -> true));
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(stage.greet().replies(replies).timeLimit(1000, "silence").build())
                    .moment(stage.silence()).build(), stage.p);
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(3), () -> result[0] = stage.pick(stage.p, 0));
            stage.checkLater(300, () -> {
                helper.assertTrue(stage.sent(stage.p, "replies What's the test?|Not yet.").size() == 2, "the failed reply is left out each "
                        + "time greet comes, got " + stage.transport.got(stage.p));
                helper.assertTrue(asked.size() == 2 && asked.stream().allMatch(player -> player == stage.p), "the check is asked for P as "
                        + "greet begins, each time, got " + asked);
                helper.assertTrue(result[0] == PickResult.ACCEPTED && stage.sent(stage.p, "show " + EXPLAIN).size() == 1,
                        "the first reply shown is What's the test?, which leads to explain, got " + result[0] + " and " + stage.transport.got(stage.p));
                helper.assertTrue(!talk.isDone(), "the conversation waits at greet again, got " + talk.outcome());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void whenEveryCheckFailsTheTimeLimitsMomentPlays(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkReplies replies = BarkReplies.of(reply("A").showIf(player -> false).end(), reply("B").showIf(player -> false).end());
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("greet")
                    .moment(stage.greet().replies(replies).timeLimit(1000, "silence").build()).moment(stage.silence()).build(), stage.p);
            stage.checkLater(200, () -> {
                stage.transport.expect(helper, stage.p, List.of("show " + GREET, "show " + SILENCE), "P is sent greet, then silence, and no "
                        + "replies");
                long at = stage.typingEnd(GREET) + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p, "show " + SILENCE).equals(List.of(at)), "silence comes a beat after greet finishes "
                        + "typing, on tick " + at + ", without waiting, got " + stage.sent(stage.p, "show " + SILENCE));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation, once silence has played");
            });
        });
    }

    /**
     * Pay shows while P has a gold ingot; P spends it, then picks pay. The pick is refused, and nothing runs: no pick
     * callback, no Picked listener, no line. Pay is withdrawn at once: its set closes with no close sent, and the set that
     * continues it shows leave alone, under a new id and the same asking line, to P and Q under the bubbles and to p0 in chat.
     * A pick naming the old set finds it closed, and leave, in the new set, is picked as any reply.
     */
    @GameTest(maxTicks = 300)
    public void aPickWhoseCheckNoLongerHoldsIsRefusedAndWithdrawn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4); // an eavesdropper on protocol 6
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 2, BarksProtocol.NONE, false); // one without Barks, in chat
            giveGold(stage.p);
            BarkConversationHandle talk = stage.engine.talk(stage.shop(pay(), leave()), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            List<BarkPick> heard = stage.watchPicked(stage.p);
            PickResult[] results = new PickResult[3];
            long[] pickedAt = {-1};
            ShowRepliesPayload[] old = {null};
            List<Optional<String>> moments = new ArrayList<>();
            List<Integer> callbacks = new ArrayList<>();
            stage.once(() -> stage.shownFor(3), () -> {
                old[0] = stage.replies(stage.p);
                spendGold(stage.p);
                pickedAt[0] = stage.now();
                results[0] = stage.pick(stage.p, 0);
                moments.add(talk.moment());
                callbacks.add(picks.size() + heard.size());
                results[1] = stage.engine.pickReply(stage.p, old[0].setId(), 1, false);
            });
            stage.once(() -> pickedAt[0] >= 0 && stage.now() >= pickedAt[0] + 3, () -> results[2] = stage.pick(stage.p, 0));
            stage.checkLater(150, () -> {
                helper.assertTrue(results[0] == PickResult.WITHDRAWN, "P's pick of pay, once the gold is spent, is withdrawn, got " + results[0]);
                helper.assertTrue(moments.equals(List.of(Optional.of("ask"))) && callbacks.equals(List.of(0)), "the conversation is still "
                        + "at ask, and no pick callback or Picked listener ran, got " + moments + " and " + callbacks);
                helper.assertTrue(results[1] == PickResult.CLOSED, "a pick naming the old set finds it closed, got " + results[1]);
                helper.assertTrue(results[2] == PickResult.ACCEPTED, "leave, in the new set, is picked, got " + results[2]);
                helper.assertTrue(picks.stream().map(pick -> pick.reply().id()).toList().equals(List.of("leave"))
                        && heard.stream().map(pick -> pick.reply().id()).toList().equals(List.of("leave")), "only leave's pick ran the "
                        + "callbacks and the listeners, got " + picks + " and " + heard);
                for (ServerPlayer reader : List.of(stage.p, q)) {
                    stage.transport.expect(helper, reader, List.of("show " + ASK, PAY_REPLIES, "replies Leave.", "close 0"), "the reader is "
                            + "sent the ask, its replies, the set that continues them, and its close");
                    ShowRepliesPayload continued = stage.transport.replies(reader).get(1);
                    helper.assertTrue(stage.sent(reader, "replies Leave.").equals(List.of(pickedAt[0])), "the set that continues them "
                            + "is sent on the pick, " + pickedAt[0] + ", got " + stage.sent(reader, "replies Leave."));
                    helper.assertTrue(continued.setId() != old[0].setId() && continued.continues().equals(OptionalInt.of(old[0].setId())),
                            "under a new id, continuing set " + old[0].setId() + ", got " + continued.setId() + " continuing " + continued.continues());
                    helper.assertTrue(continued.askingLineId() == old[0].askingLineId() && continued.askingLineId() != -1, "with the same "
                            + "asking line, " + old[0].askingLineId() + ", got " + continued.askingLineId());
                    helper.assertTrue(continued.replies().stream().map(ShowRepliesPayload.ReplyEntry::id).toList().equals(List.of("leave")),
                            "with leave alone, got " + continued.replies());
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(continued, 0))), "only the new set "
                            + "closes, with leave picked, got " + stage.transport.closes(reader));
                }
                List<String> chats = stage.transport.chats(p0).stream().map(Component::getString).toList();
                helper.assertTrue(chats.size() == 3 && chats.get(1).equals("[Pay a gold ingot.] [Leave.]") && chats.get(2).equals("[Leave.]"),
                        "p0 is sent the ask, its replies, then leave alone in chat, got " + chats);
                helper.assertTrue(stage.sent(p0, "chat [Leave.]").equals(List.of(pickedAt[0])), "on the pick, " + pickedAt[0] + ", got "
                        + stage.sent(p0, "chat [Leave.]"));
            });
        });
    }

    /** The control: P keeps the gold ingot, so pay's check, asked again for P at the pick, holds, and the pick is accepted. */
    @GameTest(maxTicks = 300)
    public void aPickWhoseCheckStillHoldsIsAccepted(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            giveGold(stage.p);
            List<ServerPlayer> asked = new CopyOnWriteArrayList<>();
            BarkReply pay = BarkReply.of("pay", Component.literal("Pay a gold ingot.")).showIf(player -> {
                asked.add(player);
                return hasGold(player);
            }).goTo("paid");
            BarkConversationHandle talk = stage.engine.talk(stage.shop(pay, leave()), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            PickResult[] result = {null};
            List<ServerPlayer> askedByThePick = new ArrayList<>();
            stage.once(() -> stage.shownFor(3), () -> {
                result[0] = stage.pick(stage.p, 0);
                askedByThePick.addAll(asked);
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "P's pick of pay is accepted, got " + result[0]);
                helper.assertTrue(askedByThePick.equals(List.of(stage.p, stage.p)), "the check was asked for P as ask began and again "
                        + "at the pick, got " + askedByThePick);
                helper.assertTrue(picks.size() == 1 && picks.getFirst().reply() == pay, "the pick callback ran with pay, got " + picks);
                List<String> got = stage.transport.got(stage.p);
                List<String> expected = List.of("show " + ASK, PAY_REPLIES, "close 0", "show " + THANKS);
                helper.assertTrue(got.size() >= 4 && got.subList(0, 4).equals(expected), "P is sent the ask, its replies, their close "
                        + "with pay picked, and paid's thanks: expected " + expected + " first, got " + got);
            });
        });
    }

    /**
     * Pay, open to anyone, is judged on the conversation's player, P, whoever picks it: Q, who has no gold, picks it while P
     * has a gold ingot, and the pick is accepted; once P has spent it, Q's pick is withdrawn.
     */
    @GameTest(maxTicks = 400)
    public void aByAnyonePickIsJudgedOnTheConversationsPlayer(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            giveGold(stage.p);
            List<ServerPlayer> asked = new CopyOnWriteArrayList<>();
            BarkReply pay = BarkReply.of("pay", Component.literal("Pay a gold ingot.")).byAnyone().showIf(player -> {
                asked.add(player);
                return hasGold(player);
            }).goTo("paid");
            BarkConversationHandle talk = stage.engine.talk(stage.shop(pay, leave()), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            PickResult[] results = new PickResult[2];
            stage.once(() -> stage.shownFor(3), () -> results[0] = stage.pick(q, 0));
            // Paid leads back to ask, whose replies show again: P spends the gold, then Q picks pay again.
            stage.once(() -> stage.sent(stage.p, PAY_REPLIES).size() == 2 && stage.now() >= stage.sent(stage.p, PAY_REPLIES).get(1) + 3,
                    () -> {
                        spendGold(stage.p);
                        results[1] = stage.pick(q, 0);
                    });
            stage.checkLater(300, () -> {
                helper.assertTrue(results[0] == PickResult.ACCEPTED, "Q's pick, while P has the gold, is accepted, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.WITHDRAWN, "Q's pick, once P has spent it, is withdrawn, got " + results[1]);
                helper.assertTrue(!asked.isEmpty() && asked.stream().allMatch(player -> player == stage.p), "the check is only ever "
                        + "asked for P, got " + asked);
                helper.assertTrue(picks.size() == 1 && picks.getFirst().player() == q, "only Q's first pick ran the callback, got " + picks);
                helper.assertTrue(stage.replies(q).replies().stream().map(ShowRepliesPayload.ReplyEntry::id).toList().equals(List.of("leave")),
                        "Q is shown leave alone after, got " + stage.replies(q).replies());
                helper.assertTrue(!talk.isDone() && talk.moment().equals(Optional.of("ask")), "the conversation waits at ask, got "
                        + talk.outcome() + " at " + talk.moment());
            });
        });
    }

    /**
     * Review Focus 4: pay's check holds as the replies show, and throws at the pick. That counts as failing, as a check that
     * throws as the replies show leaves its reply out: the pick is refused and pay withdrawn. The error is logged once.
     */
    @GameTest(maxTicks = 300)
    public void aCheckThatThrowsAtThePickRefusesIt(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String id = "pay-throws-at-the-pick";
            int[] asked = {0};
            BarkReply pay = BarkReply.of(id, Component.literal("Pay a gold ingot.")).showIf(player -> {
                if (asked[0]++ > 0) {
                    throw new IllegalStateException("a deliberately failing check (aCheckThatThrowsAtThePickRefusesIt)");
                }
                return true;
            }).goTo("paid");
            BarkConversationHandle talk = stage.engine.talk(stage.shop(pay, leave()), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            PickResult[] result = {null};
            LogCollector log = new LogCollector();
            stage.once(() -> stage.shownFor(3), () -> {
                Logger root = (Logger) LogManager.getRootLogger();
                log.start();
                root.addAppender(log);
                try {
                    result[0] = stage.pick(stage.p, 0);
                } finally {
                    root.removeAppender(log);
                    log.stop();
                }
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(result[0] == PickResult.WITHDRAWN, "the pick is withdrawn, got " + result[0]);
                List<String> logged = log.messages.stream().filter(message -> message.contains(id)).toList();
                helper.assertTrue(logged.size() == 1, "the failure is logged once, got " + logged);
                stage.transport.expect(helper, stage.p, List.of("show " + ASK, PAY_REPLIES, "replies Leave."), "P is sent the ask, its "
                        + "replies, then leave alone");
                helper.assertTrue(picks.isEmpty() && talk.moment().equals(Optional.of("ask")), "nothing ran, and the conversation waits "
                        + "at ask, got " + picks + " at " + talk.moment());
            });
        });
    }

    /**
     * Through {@code /bark reply}, as a click in chat runs it, on Barks' own engine: P, on a client without Barks, spends the
     * gold ingot and clicks pay. P is sent a fresh replies message, with leave alone, whose click names the set that continues
     * the old one, then the gray note that the answer isn't open any more. Nothing ran, and leave, clicked in the fresh
     * message, is picked.
     */
    @GameTest(maxTicks = 300)
    public void aChatPickOfAWithdrawnReplyGetsANote(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            Villager s = room.villager(1, 1);
            Client p = room.player("test-withdrawn-note", 2, 3);
            giveGold(p);
            BarkConversationHandle talk = Barks.talk(BarkConversation.builder("ask")
                    .moment(BarkMoment.builder("ask").then(s, line(ASK)).replies(BarkReplies.of(pay(), leave())).build())
                    .moment(BarkMoment.builder("paid").then(s, line(THANKS)).build()).build(), p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            int[] step = {0};
            String[] payClick = {null};
            List<Component> answered = new ArrayList<>();
            List<Optional<String>> moments = new ArrayList<>();
            List<BarkPick> picksThen = new ArrayList<>();
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    payClick[0] = clickIn(helper, p.chats(), "Pay a gold ingot."); // fails until the replies show
                    spendGold(p);
                    int seen = p.chats().size();
                    run(helper, p, payClick[0]);
                    answered.addAll(p.chats().subList(seen, p.chats().size()));
                    moments.add(talk.moment());
                    picksThen.addAll(picks);
                    step[0] = 1;
                }
                helper.assertTrue(answered.size() == 2, "the click is answered with two messages, got " + answered);
                helper.assertTrue(answered.get(0).getString().equals("[Leave.]"), "first a fresh replies message, with leave alone, got "
                        + answered.get(0).getString());
                String leaveClick = clickIn(helper, answered.subList(0, 1), "Leave.");
                helper.assertTrue(!set(leaveClick).equals(set(payClick[0])), "whose click names a new set, got " + leaveClick + " after "
                        + payClick[0]);
                Component note = answered.get(1);
                helper.assertTrue(note.getString().equals("That answer isn't open any more.")
                        && TextColor.fromLegacyFormat(ChatFormatting.GRAY).equals(note.getStyle().getColor()), "then the note, in gray, got "
                        + note);
                helper.assertTrue(picksThen.isEmpty() && moments.equals(List.of(Optional.of("ask"))), "nothing ran, and the conversation "
                        + "is still at ask, got " + picksThen + " at " + moments);
                if (step[0] == 1) {
                    run(helper, p, leaveClick);
                    step[0] = 2;
                }
                helper.assertTrue(picks.stream().map(pick -> pick.reply().id()).toList().equals(List.of("leave")), "leave, clicked in "
                        + "the fresh message, is picked, got " + picks);
            });
        });
    }

    /** The command a click on the reply with this text runs, in the latest of these chat messages that has one. */
    private static String clickIn(GameTestHelper helper, List<Component> chats, String text) {
        for (Component chat : chats.reversed()) {
            for (Component part : chat.getSiblings()) {
                if (part.getString().equals("[" + text + "]") && part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand click) {
                    return click.command();
                }
            }
        }
        helper.fail("no click on [" + text + "] in " + chats.stream().map(Component::getString).toList());
        throw new AssertionError(); // fail throws
    }

    /** The set a click's {@code /bark reply <set> <index>} names. */
    private static String set(String command) {
        return command.split(" ")[2];
    }

    /** Runs a command as the player, as a click in their chat does. */
    private static void run(GameTestHelper helper, ServerPlayer player, String command) {
        helper.getLevel().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
    }

    /**
     * Both replies have checks: never fails as the replies show, so pay shows alone, and pay fails at the pick. With no reply
     * left, the replies close unpicked and the conversation goes at once to the time limit's moment, silence, as when no reply
     * passes as the moment begins.
     */
    @GameTest(maxTicks = 300)
    public void withdrawingTheLastReplyGoesToTheTimeLimitMoment(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            giveGold(stage.p);
            BarkReply never = BarkReply.of("never", Component.literal("Never.")).showIf(player -> false).end();
            BarkConversationHandle talk = stage.engine.talk(stage.shop(never, pay()), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            PickResult[] result = {null};
            long[] pickedAt = {-1};
            List<Optional<String>> moments = new ArrayList<>();
            stage.once(() -> stage.shownFor(3), () -> {
                spendGold(stage.p);
                pickedAt[0] = stage.now();
                result[0] = stage.pick(stage.p, 0);
                moments.add(talk.moment());
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(result[0] == PickResult.WITHDRAWN, "the pick is withdrawn, got " + result[0]);
                helper.assertTrue(moments.equals(List.of(Optional.of("silence"))), "the conversation is at silence at once, got " + moments);
                stage.transport.expect(helper, stage.p, List.of("show " + ASK, "replies Pay a gold ingot.", "close -1", "show " + SILENCE),
                        "P is sent the ask, pay alone, its close unpicked, and silence");
                helper.assertTrue(stage.sent(stage.p, "close -1").equals(List.of(pickedAt[0]))
                        && stage.sent(stage.p, "show " + SILENCE).equals(List.of(pickedAt[0])), "both on the pick, " + pickedAt[0] + ", got "
                        + stage.sent(stage.p, "close -1") + " and " + stage.sent(stage.p, "show " + SILENCE));
                helper.assertTrue(picks.isEmpty(), "nothing ran, got " + picks);
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation, once silence has played");
            });
        });
    }

    /** Collects what the log says at error level. */
    private static final class LogCollector extends AbstractAppender {
        final List<String> messages = new CopyOnWriteArrayList<>();

        LogCollector() {
            super("BarksConversationsTests", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(org.apache.logging.log4j.Level.ERROR)) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    @GameTest(maxTicks = 300)
    public void aTimeLimitGoesToItsMoment(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(stage.greet().replies(stage.greetReplies()).timeLimit(60, "silence")
                    .build()).moment(stage.silence()).build(), stage.p);
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            talk.onPick(picks::add);
            PickResult[] late = {null};
            stage.once(() -> stage.shownFor(61), () -> late[0] = stage.pick(stage.p, 0));
            stage.checkLater(250, () -> {
                long at = stage.shownAt() + 60;
                stage.transport.expect(helper, stage.p, List.of("show " + GREET, GREET_REPLIES, "close -1", "show " + SILENCE),
                        "P is sent greet, its replies, their close, and silence");
                helper.assertTrue(stage.sent(stage.p, "close -1").equals(List.of(at)), "the replies close unpicked 60 ticks after they show, "
                        + "on tick " + at + ", got " + stage.sent(stage.p, "close -1"));
                helper.assertTrue(stage.sent(stage.p, "show " + SILENCE).equals(List.of(at)), "and silence's line is sent then, got "
                        + stage.sent(stage.p, "show " + SILENCE));
                helper.assertTrue(late[0] == PickResult.CLOSED && picks.isEmpty(), "a pick afterwards finds them closed, got " + late[0]);
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation, once silence has played");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void walkingAwayEndsTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            boolean[] stillTalking = {false, false};
            long[] movedAt = {-1};
            // S is at (1, 1) and T at (3, 1). 9 blocks from both is within the default talking distance of 10; 11 from S and 9
            // from T is too, as T is the nearest; 15 from both is past it.
            stage.once(() -> stage.shownFor(3), () -> stage.moveTo(stage.p, 2, 10));
            stage.once(() -> stage.shownFor(5), () -> {
                stillTalking[0] = !talk.isDone();
                stage.moveTo(stage.p, 12, 1);
            });
            stage.once(() -> stage.shownFor(7), () -> {
                stillTalking[1] = !talk.isDone();
                movedAt[0] = stage.now();
                stage.moveTo(stage.p, 2, 16);
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(stillTalking[0], "9 blocks away, the conversation goes on");
                helper.assertTrue(stillTalking[1], "and 11 blocks from S, as T, 9 blocks away, is the nearest speaker");
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == movedAt[0], "it ends on the tick P walked away, " + movedAt[0] + ", got " + finishedAt[0]);
                ShowRepliesPayload set = stage.replies(stage.p);
                for (ServerPlayer reader : List.of(stage.p, q)) {
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(set, -1))), "the replies close unpicked, got "
                            + stage.transport.closes(reader));
                    helper.assertTrue(stage.sent(reader, "close -1").equals(List.of(movedAt[0])), "then, got " + stage.sent(reader, "close -1"));
                    helper.assertTrue(stage.transport.ends(reader).isEmpty(), "S's showing bubble gets no end payload, got "
                            + stage.transport.ends(reader));
                }
            });
        });
    }

    /** Review Focus 4: a player teleported far away mid-line ends the conversation that tick, and the bubbles play out. */
    @GameTest(maxTicks = 200)
    public void aPlayerWhoTeleportsAwayEndsTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            List<BarkOutcome> lineEnds = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.s, line -> line.handle().onFinish(lineEnds::add)); // before talk, whose first line starts at once
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] teleportedAt = {-1};
            stage.once(() -> !stage.sent(stage.p, "show " + GREET).isEmpty() && stage.now() >= stage.sent(stage.p, "show " + GREET).getFirst() + 5,
                    () -> {
                        teleportedAt[0] = stage.now();
                        Vec3 far = helper.absoluteVec(new Vec3(202, 2, 3));
                        stage.p.teleportTo(far.x, far.y, far.z);
                    });
            stage.checkLater(150, () -> {
                helper.assertTrue(teleportedAt[0] >= 0 && teleportedAt[0] < stage.typingEnd(GREET), "P was teleported while S typed, on "
                        + teleportedAt[0] + ", before " + stage.typingEnd(GREET));
                helper.assertTrue(stage.p.position().distanceTo(stage.s.position()) > 150, "P is far away, got "
                        + stage.p.position().distanceTo(stage.s.position()));
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == teleportedAt[0], "it ends on the tick of the teleport, " + teleportedAt[0] + ", got "
                        + finishedAt[0]);
                helper.assertTrue(lineEnds.equals(List.of(BarkOutcome.PLAYER_LEFT)), "S's line ends with it, got " + lineEnds);
                for (ServerPlayer reader : List.of(stage.p, q)) {
                    helper.assertTrue(stage.transport.ends(reader).isEmpty(), "S's bubble plays out: no end payload, got " + stage.transport.ends(reader));
                    helper.assertTrue(stage.transport.replies(reader).isEmpty(), "and no replies ever show, got " + stage.transport.got(reader));
                }
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void leavingTheGameEndsTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] leftAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                leftAt[0] = stage.now();
                stage.transport.removePlayer(helper, stage.p);
            });
            stage.checkLater(100, () -> {
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == leftAt[0], "it ends on the tick P left, " + leftAt[0] + ", got " + finishedAt[0]);
                helper.assertTrue(stage.sent(q, "close -1").equals(List.of(leftAt[0])), "Q sees the replies close unpicked then, got "
                        + stage.sent(q, "close -1"));
            });
        });
    }

    /**
     * A conversation waiting for its speakers ends as PLAYER_LEFT once its player leaves the game, so the player isn't kept
     * in a conversation that can never be theirs: S is held by a scene at a waiting step, which goes on.
     */
    @GameTest(maxTicks = 100)
    public void aWaitingConversationEndsAsItsPlayerLeaves(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle holding = stage.engine.play(BarkScene.builder().then(stage.s, line("Hold on.")).waitHere("hold").build());
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            UUID p = stage.p.getUUID();
            helper.assertTrue(!talk.isDone() && talk.moment().isEmpty(), "the conversation waits for S, got " + talk.outcome());
            helper.assertTrue(stage.engine.scenes().conversationOf(p).isPresent(), "P is in it while it waits");
            stage.transport.removePlayer(helper, stage.p);
            stage.checkLater(5, () -> {
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the waiting conversation");
                helper.assertTrue(stage.engine.scenes().conversationOf(p).isEmpty(), "P is in no conversation once gone, got "
                        + stage.engine.scenes().conversationOf(p));
                helper.assertTrue(!holding.isDone(), "the scene that holds S goes on, got " + holding.outcome());
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void changingDimensionEndsTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] leftAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                leftAt[0] = stage.now();
                // The same spot in the Nether: as near as can be, but in another level than every speaker.
                Vec3 here = stage.p.position();
                stage.p.teleportTo(stage.server.getLevel(Level.NETHER), here.x, here.y, here.z, Set.of(), 0, 0, false);
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(stage.p.level().dimension() == Level.NETHER, "P is in the Nether, got " + stage.p.level().dimension());
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == leftAt[0], "it ends on the tick P changed dimension, " + leftAt[0] + ", got " + finishedAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void dyingEndsTheConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] diedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                diedAt[0] = stage.now();
                stage.p.setHealth(0);
            });
            stage.checkLater(100, () -> {
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == diedAt[0], "it ends on the tick P died, " + diedAt[0] + ", got " + finishedAt[0]);
                helper.assertTrue(stage.sent(stage.p, "close -1").equals(List.of(diedAt[0])), "the replies close unpicked then, got "
                        + stage.sent(stage.p, "close -1"));
            });
        });
    }

    /**
     * Ruling R12: a conversation built for P whose reply echoes over P's head, so P is one of its speakers once the echo has
     * played. Greet's one reply has P say "I'm ready." and goes to again, a moment of replies alone under S.
     */
    private static BarkConversation echoing(Stage stage) {
        BarkReply ready = BarkReply.of("ready", Component.literal("I'm ready.")).then(List.of(BarkTurn.of(stage.p, line(ECHO)))).goTo("again");
        return BarkConversation.builder("greet").moment(stage.greet().replies(BarkReplies.of(ready)).build())
                .moment(BarkMoment.builder("again").replies(BarkReplies.of(reply("Yes").end()).under(stage.s)).build()).build();
    }

    /**
     * Plays {@link #echoing} until P has echoed the reply and again's replies have shown for a few ticks, then P leaves the
     * conversation by this action: it ends as PLAYER_LEFT on that tick, though P is one of its speakers.
     */
    private static void anEchoingPlayerLeaves(GameTestHelper helper, String how, Consumer<Stage> leave) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = stage.engine.talk(echoing(stage), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            stage.once(() -> stage.shownFor(3), () -> stage.pick(stage.p, 0));
            long[] leftAt = {-1};
            stage.once(() -> !stage.sent(stage.p, "replies Yes").isEmpty() && stage.now() >= stage.sent(stage.p, "replies Yes").getFirst() + 3,
                    () -> {
                        leftAt[0] = stage.now();
                        leave.accept(stage);
                    });
            stage.checkLater(150, () -> {
                long echoed = stage.transport.sentAt("show " + ECHO);
                helper.assertTrue(echoed >= 0 && leftAt[0] > echoed, "P echoed the reply, on tick " + echoed + ", before leaving, on "
                        + leftAt[0]);
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation P " + how);
                helper.assertTrue(finishedAt[0] == leftAt[0], "it ends on the tick P " + how + ", " + leftAt[0] + ", got " + finishedAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void walkingAwayEndsAConversationThePlayerSpeaksIn(GameTestHelper helper) {
        // 15 blocks from S, past the talking distance of 10, though no distance from P's own echo.
        anEchoingPlayerLeaves(helper, "walked away from", stage -> stage.moveTo(stage.p, 2, 16));
    }

    @GameTest(maxTicks = 300)
    public void dyingEndsAConversationThePlayerSpeaksIn(GameTestHelper helper) {
        anEchoingPlayerLeaves(helper, "died in", stage -> stage.p.setHealth(0));
    }

    @GameTest(maxTicks = 300)
    public void leavingTheGameEndsAConversationThePlayerSpeaksIn(GameTestHelper helper) {
        anEchoingPlayerLeaves(helper, "left the game in", stage -> stage.transport.removePlayer(helper, stage.p));
    }

    /** A spot on P's screen is gone once P leaves the game, but the conversation ends as PLAYER_LEFT, not SPEAKER_GONE. */
    @GameTest(maxTicks = 200)
    public void leavingTheGameEndsAConversationOnThePlayersScreen(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkMoment greet = BarkMoment.builder("greet").then(BarkSpeaker.onScreen(stage.p, .5f, .3f), line("Footsteps."))
                    .then(stage.s, line(GREET)).replies(BarkReplies.of(reply("Yes").end())).build();
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("greet").moment(greet).build(), stage.p);
            long[] finishedAt = {-1};
            talk.onFinish(outcome -> finishedAt[0] = stage.now());
            long[] leftAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                leftAt[0] = stage.now();
                stage.transport.removePlayer(helper, stage.p);
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(leftAt[0] >= 0, "the replies showed, got " + stage.transport.got(stage.p));
                assertOutcome(helper, talk, BarkOutcome.PLAYER_LEFT, "the conversation");
                helper.assertTrue(finishedAt[0] == leftAt[0], "it ends on the tick P left, " + leftAt[0] + ", got " + finishedAt[0]);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void thePlayerSeesAWhisperBeyondItsRange(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            // S is at (1, 1): P and Q are both 9 blocks from S, past a whisper's 8 and within the talking distance of 10.
            stage.moveTo(stage.p, 1, 10);
            ServerPlayer q = stage.player(10, 1);
            BarkMoment psst = BarkMoment.builder("psst").then(stage.s, Bark.of(Component.literal("Psst.")).shape(BarkShape.WHISPER).build())
                    .replies(BarkReplies.of(reply("What?").end())).build();
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("psst").moment(psst).build(), stage.p);
            stage.checkLater(100, () -> {
                helper.assertTrue(stage.show(stage.p, "Psst.").range() == 8f, "the whisper's range is 8, got " + stage.show(stage.p, "Psst.").range());
                stage.transport.expect(helper, stage.p, List.of("show Psst.", "replies What?"), "P is sent the whisper and its replies");
                helper.assertTrue(stage.transport.got(q).isEmpty(), "Q, as far, is sent nothing, got " + stage.transport.got(q));
                helper.assertTrue(!talk.isDone(), "and the conversation waits, got " + talk.outcome());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void stoppingAConversation(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity u = stage.villager(5, 1);
            BarkConversationHandle cancelled = stage.engine.talk(ask(stage.s), stage.p);
            BarkConversationHandle stopped = stage.engine.talk(ask(stage.t), stage.p);
            BarkConversationHandle interrupted = stage.engine.talk(ask(u), stage.p);
            Map<Integer, Long> endedAt = new ConcurrentHashMap<>();
            cancelled.onFinish(outcome -> endedAt.put(stage.s.getId(), stage.now()));
            stopped.onFinish(outcome -> endedAt.put(stage.t.getId(), stage.now()));
            interrupted.onFinish(outcome -> endedAt.put(u.getId(), stage.now()));
            long[] stoppedAt = {-1};
            stage.once(() -> stage.transport.replies(stage.p).size() == 3 && stage.shownFor(3), () -> {
                stoppedAt[0] = stage.now();
                cancelled.cancel();
                stage.engine.stop(stage.t);
                stage.engine.say(u, Bark.of(Component.literal("Hey!")).interrupt().build());
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(stoppedAt[0] >= 0, "the three sets of replies showed, got " + stage.transport.got(stage.p));
                assertOutcome(helper, cancelled, BarkOutcome.CANCELLED, "the cancelled conversation");
                assertOutcome(helper, stopped, BarkOutcome.CANCELLED, "the conversation whose speaker was stopped");
                assertOutcome(helper, interrupted, BarkOutcome.INTERRUPTED, "the conversation whose speaker was said an interrupt() line");
                List<CloseRepliesPayload> closes = stage.transport.closes(stage.p);
                helper.assertTrue(closes.size() == 3 && stage.sent(stage.p, "close -1").equals(List.of(stoppedAt[0], stoppedAt[0], stoppedAt[0])),
                        "each set closes once, unpicked, on tick " + stoppedAt[0] + ", got " + closes + " on " + stage.sent(stage.p, "close -1"));
                for (Entity speaker : List.of(stage.s, stage.t, u)) {
                    ShowRepliesPayload set = stage.transport.replies(stage.p).stream().filter(shown -> shown.entityId() == speaker.getId())
                            .findFirst().orElseThrow();
                    helper.assertTrue(closes.contains(stage.closed(set, -1)), "the set under " + speaker + " closes unpicked, got " + closes);
                    helper.assertTrue(endedAt.get(speaker.getId()) == stoppedAt[0], "its conversation ends then, got " + endedAt.get(speaker.getId()));
                }
            });
        });
    }

    /**
     * Moments that lead to each other with a turn each pass the build, but if every line shows nothing, as an empty one or one
     * a listener cancels, they would come round forever on one tick. A moment comes round at most once a tick instead, so the
     * server goes on.
     */
    @GameTest(maxTicks = 100)
    public void aRunOfMomentsThatShowsNothingWaitsATick(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversation empty = BarkConversation.builder("a").moment(BarkMoment.builder("a").then(stage.s, line("")).next("b").build())
                    .moment(BarkMoment.builder("b").then(stage.t, line("")).next("a").build()).build();
            BarkConversationHandle talk = stage.engine.talk(empty, stage.p);
            List<Optional<String>> moments = new CopyOnWriteArrayList<>();
            stage.everyTick(() -> moments.add(talk.moment()));
            stage.checkLater(10, () -> {
                helper.assertTrue(!talk.isDone(), "the conversation goes on, got " + talk.outcome());
                helper.assertTrue(moments.size() >= 9 && moments.stream().allMatch(Optional.of("b")::equals), "at b after each tick's "
                        + "pass, which began a and b once each, got " + moments);
                helper.assertTrue(stage.transport.got(stage.p).isEmpty(), "and nothing is sent, got " + stage.transport.got(stage.p));
            });
        });
    }

    /** A one-moment conversation: the speaker asks, and the reply ends it. */
    private static BarkConversation ask(Entity speaker) {
        return BarkConversation.builder("ask").moment(BarkMoment.builder("ask").then(speaker, line("Well?"))
                .replies(BarkReplies.of(reply("Yes").end())).build()).build();
    }

    @GameTest(maxTicks = 300)
    public void listenersSeeTheConversationsScene(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            List<Optional<BarkSceneHandle>> scenes = new CopyOnWriteArrayList<>();
            stage.watchStarted(stage.s, line -> scenes.add(line.scene()));
            BarkConversationHandle talk = stage.engine.talk(stage.dojo(), stage.p);
            boolean[] continued = {true};
            boolean[] waited = {false};
            boolean[] same = {false};
            Optional<?>[] waitingAt = {null};
            List<BarkOutcome> sceneEnds = new CopyOnWriteArrayList<>();
            long[] cancelledAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                BarkSceneHandle scene = scenes.getFirst().orElseThrow();
                continued[0] = scene.continueFrom("greet") || scene.continueFrom("greet", List.of(BarkTurn.of(stage.s, line("Hm"))));
                waitingAt[0] = scene.waitingAt();
                scene.onWaiting(step -> waited[0] = true);
                scene.onFinish(sceneEnds::add);
                same[0] = stage.engine.sceneOf(BarkSpeaker.of(stage.s)).orElse(null) == scene;
                cancelledAt[0] = stage.now();
                scene.cancel();
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(!scenes.isEmpty() && scenes.stream().allMatch(Optional::isPresent), "S's lines have a scene, got " + scenes);
                helper.assertTrue(same[0], "the very handle sceneOf gives for S");
                helper.assertTrue(!continued[0], "continueFrom(\"greet\") returns false, as moments aren't waiting steps");
                helper.assertTrue(waitingAt[0].isEmpty(), "and the scene waits at no step, got " + waitingAt[0]);
                helper.assertTrue(!waited[0], "onWaiting never fires");
                assertOutcome(helper, talk, BarkOutcome.CANCELLED, "the scene's cancel() ends the conversation");
                helper.assertTrue(sceneEnds.equals(List.of(BarkOutcome.CANCELLED)), "and its onFinish hears it, got " + sceneEnds);
                helper.assertTrue(stage.sent(stage.p, "close -1").equals(List.of(cancelledAt[0])), "the replies close unpicked then, got "
                        + stage.sent(stage.p, "close -1"));
                helper.assertTrue(stage.sent(stage.p, "show Hm").isEmpty(), "and no turn of the refused continue plays");
            });
        });
    }

    // One-of lines in a conversation file, played on the stage's engine with a seeded random source.

    /** The seed the one-of tests pick with, so they pick the same lines each run. */
    private static final long ONE_OF_SEED = 20261111L;
    /** What the one-of tests' teller says each time their moment comes round, before its one-of. */
    private static final String WELL = "Well.";

    /** Loads a conversation file a test writes, as the loader does, so it is checked as any file is. */
    private static ConversationTemplate conversationFile(GameTestHelper helper, Identifier id, String json) {
        BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.CONVERSATION, id, "barks_test",
                "data/barks_test/barks/conversations/" + id.getPath() + ".json", JsonParser.parseString(json))), JavaRegistrations.NONE,
                helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.problems().isEmpty(), "the test's conversation loads, got " + data.problems());
        return data.conversation(id).orElseThrow();
    }

    /**
     * Starts a conversation file a test writes on the stage, with P, S as its teller and T as its student, its one-ofs picked
     * with the seeded random source.
     */
    private static BarkConversationHandle talkFile(Stage stage, String name, String json) {
        Identifier id = Identifier.fromNamespaceAndPath("barks_test", name);
        stage.engine.pickWith(RandomSource.create(ONE_OF_SEED));
        BarkStart<BarkConversationHandle> talk = FileStarts.talk(stage.engine, id, conversationFile(stage.helper, id, json), stage.p,
                Map.of("teller", BarkSpeaker.of(stage.s), "student", BarkSpeaker.of(stage.t)));
        stage.helper.assertTrue(talk.started(), id + " starts, got " + talk);
        return talk.handle().orElseThrow();
    }

    /**
     * A conversation file whose moment says {@link #WELL}, then a one-of of these lines, then comes round again: the roles
     * teller and student, and a one-of of lines written in JSON.
     */
    private static String comingRound(String oneOf) {
        return """
                {"start": "again", "roles": {"teller": {"tag": "one_of_teller"}, "student": {"tag": "one_of_student"}},
                 "moments": {"again": {"lines": [{"role": "teller", "text": "%s"}, {"one_of": %s}], "next": "again"}}}""".formatted(WELL, oneOf);
    }

    /** The texts of the bubbles P was sent of these, in order. */
    private static List<String> said(Stage stage, Set<String> texts) {
        return stage.transport.shows(stage.p).stream().map(show -> show.text().getString()).filter(texts::contains).toList();
    }

    /**
     * Once P has been sent {@link #WELL} one more time than plays, so every play's one-of has had its turn, cancels the
     * conversation, checks that each play said {@link #WELL} then exactly one of the lines, and gives what each play picked;
     * then runs the test's checks of the picks, ends the stage and succeeds.
     */
    private static void afterPlays(Stage stage, BarkConversationHandle talk, int plays, Set<String> lines, Consumer<List<String>> checks) {
        Set<String> texts = new HashSet<>(lines);
        texts.add(WELL);
        stage.once(() -> Collections.frequency(said(stage, texts), WELL) > plays, () -> {
            try {
                talk.cancel();
                List<String> said = said(stage, texts);
                List<String> picked = new ArrayList<>();
                for (int play = 0; play < plays; play++) {
                    stage.helper.assertTrue(said.get(2 * play).equals(WELL) && lines.contains(said.get(2 * play + 1)),
                            "play " + play + " says " + WELL + " then exactly one of " + lines + ", got " + said);
                    picked.add(said.get(2 * play + 1));
                }
                checks.accept(picked);
            } finally {
                stage.end();
            }
            stage.helper.succeed();
        });
    }

    @GameTest(maxTicks = 1600)
    public void aMomentsOneOfSaysExactlyOneLine(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = talkFile(stage, "one_of_each", comingRound("""
                    [{"role": "teller", "text": "Ay"}, {"role": "student", "text": "Bee"},
                     {"role": "teller", "text": "Cee", "shape": "whisper"}]"""));
            helper.assertTrue(stage.engine.sceneOf(BarkSpeaker.of(stage.t)).isPresent(),
                    "the conversation holds the student from its start, as it may say Bee");
            afterPlays(stage, talk, 20, Set.of("Ay", "Bee", "Cee"), picked -> {
                helper.assertTrue(new HashSet<>(picked).equals(Set.of("Ay", "Bee", "Cee")), "each line is said at least once in 20 plays, got "
                        + picked);
                for (ShowBarkPayload show : stage.transport.shows(stage.p)) {
                    String text = show.text().getString();
                    if (picked.contains(text)) {
                        Entity by = text.equals("Bee") ? stage.t : stage.s;
                        BarkShape shape = text.equals("Cee") ? BarkShape.WHISPER : BarkShape.SPEECH;
                        helper.assertTrue(show.entityId() == by.getId() && show.shape() == shape, text + " is said by its own role, with its own "
                                + "shape, got " + show);
                    }
                }
            });
        });
    }

    @GameTest(maxTicks = 1200)
    public void onlyAlternativesWhoseChecksHoldArePicked(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = talkFile(stage, "one_of_checked", comingRound("""
                    [{"role": "teller", "text": "Never", "checks": [{"mark": "barks_test:one_of_unset"}]},
                     {"role": "teller", "text": "Held", "checks": [{"not": {"mark": "barks_test:one_of_unset"}}]},
                     {"role": "student", "text": "Free"}]"""));
            afterPlays(stage, talk, 12, Set.of("Never", "Held", "Free"), picked -> {
                helper.assertTrue(!picked.contains("Never"), "a line whose checks fail is never picked, got " + picked);
                helper.assertTrue(new HashSet<>(picked).equals(Set.of("Held", "Free")), "and each whose checks hold, or that has none, is, "
                        + "got " + picked);
            });
        });
    }

    @GameTest(maxTicks = 400)
    public void aOneOfWithNoneHoldingIsSkipped(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = talkFile(stage, "one_of_none", """
                    {"start": "a", "roles": {"teller": {"tag": "one_of_teller"}, "student": {"tag": "one_of_student"}},
                     "moments": {"a": {"lines": [{"role": "teller", "text": "Before."},
                       {"one_of": [{"role": "teller", "text": "Never", "checks": [{"mark": "barks_test:one_of_unset"}]},
                                   {"role": "student", "text": "Nor", "checks": [{"mark": "barks_test:one_of_unset"}]}]},
                       {"role": "student", "text": "After."}]}}}""");
            stage.checkLater(250, () -> {
                List<String> said = said(stage, Set.of("Before.", "Never", "Nor", "After."));
                helper.assertTrue(said.equals(List.of("Before.", "After.")), "the one-of is skipped, got " + said);
                long due = stage.typingEnd("Before.") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p, "show After.").equals(List.of(due)), "and the line after it waits for the line before "
                        + "it alone, on " + due + ", got " + stage.sent(stage.p, "show After."));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation");
            });
        });
    }

    /**
     * A reply whose line is a one-of says exactly one of its lines after the pick, by its own role, then ends as the reply
     * does; and the pick event hears that pick once, as the one-of's pick is of a line, not of a reply. The question before
     * the replies is a one-of too, both of whose lines the teller says, so the replies hang under the teller.
     */
    @GameTest(maxTicks = 400)
    public void aRepliesOneOfSaysOneLineAndItsPickIsHeardOnce(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkConversationHandle talk = talkFile(stage, "one_of_reply", """
                    {"start": "ask", "roles": {"teller": {"tag": "one_of_teller"}, "student": {"tag": "one_of_student"}},
                     "moments": {"ask": {"lines": [{"one_of": [{"role": "teller", "text": "Tea or coffee?"},
                                                     {"role": "teller", "text": "Coffee or tea?", "shape": "whisper"}]}],
                       "replies": [{"id": "tea", "text": "Tea.", "end": true,
                         "lines": [{"one_of": [{"role": "teller", "text": "Tea it is."},
                                               {"role": "student", "text": "Lovely.", "shape": "whisper"}]}]}]}}}""");
            // Listeners are global: this one keeps only P's picks, and is gone as the test ends.
            List<BarkPick> heard = new CopyOnWriteArrayList<>();
            BarkEvents.Registration listening = BarkEvents.registerPicked(pick -> {
                if (pick.player() == stage.p) {
                    heard.add(pick);
                }
            });
            stage.once(() -> stage.shownFor(3), () -> stage.pick(stage.p, 0));
            stage.once(talk::isDone, () -> {
                try {
                    List<String> said = said(stage, Set.of("Tea it is.", "Lovely."));
                    helper.assertTrue(said.size() == 1, "the reply says exactly one of its one-of's lines, got " + said);
                    boolean tea = said.getFirst().equals("Tea it is.");
                    ShowBarkPayload show = stage.show(stage.p, said.getFirst());
                    helper.assertTrue(show.entityId() == (tea ? stage.s : stage.t).getId()
                            && show.shape() == (tea ? BarkShape.SPEECH : BarkShape.WHISPER), said.getFirst() + " is said by its own role, "
                            + "with its own shape, got " + show);
                    helper.assertTrue(heard.size() == 1 && heard.getFirst().reply().id().equals("tea"), "the pick event hears the pick of "
                            + "tea once, got " + heard);
                    helper.assertTrue(heard.getFirst().speaker().equals(BarkSpeaker.of(stage.s)), "the replies hung under the teller, "
                            + "who says either line of the question's one-of, got " + heard.getFirst().speaker());
                    assertOutcome(helper, talk, BarkOutcome.FINISHED, "the conversation");
                } finally {
                    listening.unregister();
                    stage.end();
                }
                helper.succeed();
            });
        });
    }

    // Which conversation a player or a speaker is in, and what its handle answers: through Barks, so on Barks' own engine,
    // in a room of BarksMemoryTests' that stops its villagers and takes its players out of the game as it ends.

    private static final Identifier LOOKUP = Identifier.fromNamespaceAndPath("barks_test", "lookup");
    private static final Identifier SMITH = Identifier.fromNamespaceAndPath("barks_test", "smith");

    /** A conversation with an id: the sensei greets, the student says "Heh", and the replies hang under the sensei. */
    private static BarkConversation lookup(Entity sensei, Entity student) {
        return BarkConversation.builder("greet").id(LOOKUP)
                .moment(BarkMoment.builder("greet").then(sensei, line(GREET)).then(student, line(HEH))
                        .replies(BarkReplies.of(reply("Ready.").end()).under(sensei)).build())
                .build();
    }

    /** A conversation without an id, in which the speaker greets and waits for P's reply. */
    private static BarkConversation waiting(Entity speaker) {
        return BarkConversation.builder("greet").moment(BarkMoment.builder("greet").then(speaker, line(GREET))
                .replies(BarkReplies.of(reply("Ready.").end())).build()).build();
    }

    /** A scene in which the speaker holds a line for 20 seconds. */
    private static BarkScene holding(Entity speaker) {
        return BarkScene.builder().then(speaker, Bark.of(Component.literal("One moment.")).duration(400).build()).build();
    }

    /** Fails the test with a message unless the change throws UnsupportedOperationException. */
    private static void assertUnmodifiable(GameTestHelper helper, Runnable change, String what) {
        try {
            change.run();
        } catch (UnsupportedOperationException e) {
            return;
        }
        helper.assertTrue(false, what + " can be changed");
    }

    /** Checks what the {@link #lookup} conversation's handle answers: P, its id, the sensei then the student, and no roles. */
    private static void assertLookupAnswers(GameTestHelper helper, BarkConversationHandle talk, ServerPlayer p, Entity sensei,
            Entity student, String when) {
        helper.assertTrue(talk.player().equals(p.getUUID()), when + ", player() is P, got " + talk.player());
        helper.assertTrue(talk.id().equals(Optional.of(LOOKUP)), when + ", id() is " + LOOKUP + ", got " + talk.id());
        helper.assertTrue(List.copyOf(talk.speakers()).equals(List.of(BarkSpeaker.of(sensei), BarkSpeaker.of(student))),
                when + ", speakers() are the sensei then the student, got " + talk.speakers());
        helper.assertTrue(talk.roles().isEmpty(), when + ", roles() is empty, as a conversation built in Java has none, got "
                + talk.roles());
    }

    @GameTest
    public void conversationOfFindsAConversationFromBothSides(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager sensei = room.villager(1, 1);
            Villager student = room.villager(3, 1);
            ServerPlayer p = room.player("test-lookup-sides", 2, 2.5);
            BarkConversationHandle talk = Barks.talk(lookup(sensei, student), p);
            helper.assertTrue(talk.moment().equals(Optional.of("greet")), "the conversation plays, got " + talk.outcome());
            helper.assertTrue(Barks.conversationOf(p).orElse(null) == talk, "P's conversation is the handle talk returned, got "
                    + Barks.conversationOf(p));
            helper.assertTrue(Barks.conversationOf(sensei).orElse(null) == talk, "so is the sensei's, got " + Barks.conversationOf(sensei));
            helper.assertTrue(Barks.conversationOf(BarkSpeaker.of(sensei)).orElse(null) == talk, "as a speaker too, got "
                    + Barks.conversationOf(BarkSpeaker.of(sensei)));
            helper.assertTrue(Barks.conversationOf(BarkSpeaker.of(student)).orElse(null) == talk, "and the student's, got "
                    + Barks.conversationOf(BarkSpeaker.of(student)));
            helper.assertTrue(Barks.conversationOf((Entity) p).equals(Barks.conversationOf(p)), "P as an entity is looked up as the "
                    + "player, got " + Barks.conversationOf((Entity) p));
            assertLookupAnswers(helper, talk, p, sensei, student, "while it plays");
            assertUnmodifiable(helper, () -> talk.speakers().add(BarkSpeaker.of(p)), "speakers()");
            assertUnmodifiable(helper, () -> talk.speakers().addFirst(BarkSpeaker.of(p)), "speakers() at its start");
            assertUnmodifiable(helper, () -> talk.speakers().reversed().add(BarkSpeaker.of(p)), "speakers() reversed");
            assertUnmodifiable(helper, () -> talk.roles().put("player", BarkSpeaker.of(p)), "roles()");
            assertUnmodifiable(helper, () -> talk.roles().putFirst("player", BarkSpeaker.of(p)), "roles() at its start");

            talk.cancel();
            assertOutcome(helper, talk, BarkOutcome.CANCELLED, "cancel() ends it");
            helper.assertTrue(Barks.conversationOf(p).isEmpty(), "then P is in no conversation, got " + Barks.conversationOf(p));
            helper.assertTrue(Barks.conversationOf(sensei).isEmpty() && Barks.conversationOf(BarkSpeaker.of(student)).isEmpty(),
                    "nor are its speakers, got " + Barks.conversationOf(sensei) + " and " + Barks.conversationOf(BarkSpeaker.of(student)));
            assertLookupAnswers(helper, talk, p, sensei, student, "once it has ended");
            room.succeed();
        });
    }

    @GameTest
    public void aFileConversationsHandleNamesItsRoles(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            // Untagged, so the test pack's right-click trigger for the smith never takes it: the call names it for the role.
            Villager smith = room.villager(1, 1);
            ServerPlayer p = room.player("test-lookup-roles", 2, 2.5);
            BarkStart<BarkConversationHandle> start = Barks.talk(SMITH, p, Map.of("smith", BarkSpeaker.of(smith)));
            helper.assertTrue(start.started(), SMITH + " starts, got " + start);
            BarkConversationHandle talk = start.handle().orElseThrow();
            // The roles were filled with P as the role player too, which the handle leaves out.
            helper.assertTrue(talk.roles().equals(Map.of("smith", BarkSpeaker.of(smith))), "roles() is the smith's alone, got "
                    + talk.roles());
            helper.assertTrue(talk.id().equals(Optional.of(SMITH)), "id() is the file's, got " + talk.id());
            helper.assertTrue(talk.speakers().equals(Set.of(BarkSpeaker.of(smith))), "speakers() is the smith, got " + talk.speakers());
            helper.assertTrue(talk.player().equals(p.getUUID()), "player() is P, got " + talk.player());
            helper.assertTrue(Barks.conversationOf(p).orElse(null) == talk, "P's conversation is that handle, got " + Barks.conversationOf(p));
            helper.assertTrue(Barks.conversationOf(smith).orElse(null) == talk, "and so is the smith's, got " + Barks.conversationOf(smith));
            room.succeed();
        });
    }

    @GameTest
    public void aScenesSpeakerIsInNoConversation(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager npc = room.villager(1, 1);
            BarkSceneHandle scene = Barks.play(holding(npc));
            helper.assertTrue(Barks.sceneOf(npc).orElse(null) == scene, "the NPC is in the scene, got " + Barks.sceneOf(npc));
            helper.assertTrue(Barks.conversationOf(npc).isEmpty(), "but in no conversation, got " + Barks.conversationOf(npc));
            helper.assertTrue(Barks.conversationOf(BarkSpeaker.of(npc)).isEmpty(), "as a speaker either, got "
                    + Barks.conversationOf(BarkSpeaker.of(npc)));
            room.succeed();
        });
    }

    /** Review Focus 1: the player speaking a turn of their own conversation is still not one of its speakers. */
    @GameTest
    public void aConversationsHandleLeavesThePlayerOut(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager sensei = room.villager(1, 1);
            ServerPlayer p = room.player("test-lookup-echo", 2, 2.5);
            BarkConversationHandle talk = Barks.talk(BarkConversation.builder("greet").moment(BarkMoment.builder("greet")
                    .then(sensei, line(GREET)).then(BarkSpeaker.of(p), line(ECHO)).build()).build(), p);
            helper.assertTrue(Barks.conversationOf(p).orElse(null) == talk, "P is in the conversation, got " + Barks.conversationOf(p));
            helper.assertTrue(!talk.speakers().contains(BarkSpeaker.of(p)), "speakers() leaves P out, though P speaks a turn, got "
                    + talk.speakers());
            helper.assertTrue(talk.speakers().equals(Set.of(BarkSpeaker.of(sensei))), "it is the sensei alone, got " + talk.speakers());
            room.succeed();
        });
    }

    /**
     * Review Focus 2: a conversation that waits for its NPC to leave a scene is its player's already, but not yet its NPC's,
     * whose scene it isn't. Once that scene ends and the conversation plays, it is the NPC's too.
     */
    @GameTest
    public void aQueuedConversationIsThePlayersButNotYetTheNpcs(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager npc = room.villager(1, 1);
            ServerPlayer p = room.player("test-lookup-queued", 2, 2.5);
            BarkSceneHandle scene = Barks.play(holding(npc));
            BarkConversationHandle talk = Barks.talk(waiting(npc), p);
            helper.assertTrue(Barks.sceneOf(npc).orElse(null) == scene, "the scene holds the NPC, got " + Barks.sceneOf(npc));
            helper.assertTrue(!talk.isDone() && talk.moment().isEmpty(), "the conversation waits, got " + talk.outcome() + " at "
                    + talk.moment());
            helper.assertTrue(Barks.conversationOf(p).orElse(null) == talk, "P is in the waiting conversation, got " + Barks.conversationOf(p));
            helper.assertTrue(Barks.conversationOf(npc).isEmpty(), "the NPC isn't in it yet, got " + Barks.conversationOf(npc));
            helper.assertTrue(talk.speakers().equals(Set.of(BarkSpeaker.of(npc))), "the waiting conversation's handle names its speaker "
                    + "already, got " + talk.speakers());
            scene.cancel();
            room.succeedWhen(() -> {
                helper.assertTrue(Barks.conversationOf(npc).orElse(null) == talk, "once the scene ended and the conversation plays, it "
                        + "is the NPC's, got " + Barks.conversationOf(npc) + ", with the conversation at " + talk.moment());
                helper.assertTrue(Barks.conversationOf(p).orElse(null) == talk, "and still P's, got " + Barks.conversationOf(p));
            });
        });
    }

    /**
     * Review Focus 3: a player's conversation is asked on the server thread, as a start by id is, whatever the overload; a
     * speaker's may be asked from any thread.
     */
    @GameTest
    public void conversationOfAPlayerIsAskedOnTheServerThread(GameTestHelper helper) {
        BarksMemoryTests.Room room = new BarksMemoryTests.Room(helper, 100);
        room.run(() -> {
            Villager npc = room.villager(1, 1);
            ServerPlayer p = room.player("test-lookup-thread", 2, 2.5);
            BarkConversationHandle talk = Barks.talk(waiting(npc), p);
            Throwable[] thrown = new Throwable[2];
            List<Optional<BarkConversationHandle>> bySpeaker = new CopyOnWriteArrayList<>();
            Thread elsewhere = new Thread(() -> {
                thrown[0] = thrownBy(() -> Barks.conversationOf(p));
                thrown[1] = thrownBy(() -> Barks.conversationOf((Entity) p));
                bySpeaker.add(Barks.conversationOf(npc));
            }, "barks-test-lookup");
            elsewhere.start();
            try {
                elsewhere.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for the other thread", e);
            }
            helper.assertTrue(thrown[0] instanceof IllegalStateException, "conversationOf(ServerPlayer) off the server thread throws "
                    + "IllegalStateException, got " + thrown[0]);
            helper.assertTrue(thrown[1] instanceof IllegalStateException, "and so does conversationOf(Entity) with a player, got " + thrown[1]);
            helper.assertTrue(bySpeaker.equals(List.of(Optional.of(talk))), "an NPC's conversation is found from any thread, got " + bySpeaker);
            room.succeed();
        });
    }

    // Per-player conversations and scenes: one speaker in private copies with several players at once, each seen by its player
    // alone, beside a shared scene that everyone else sees. Q and R are further readers on this build's protocol.

    private static void assertSceneOutcome(GameTestHelper helper, BarkSceneHandle scene, BarkOutcome expected, String what) {
        helper.assertTrue(scene.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + scene.outcome());
    }

    /** Fails the test with a message unless the action throws IllegalStateException. */
    private static void assertRefusedAsState(GameTestHelper helper, Runnable action, String what) {
        try {
            action.run();
        } catch (IllegalStateException e) {
            return;
        }
        helper.assertTrue(false, what + " should have been refused with IllegalStateException");
    }

    @GameTest(maxTicks = 300)
    public void twoPlayersHaveTheirOwnPrivateCopiesAtOnce(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            long startedAt = stage.now();
            BarkConversationHandle mine = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            BarkConversationHandle theirs = stage.engine.talk(stage.privateTalk("Q").build(), q);
            PickResult[] results = new PickResult[2];
            stage.once(() -> stage.shownFor(3) && !stage.transport.replies(q).isEmpty(), () -> {
                results[0] = stage.engine.pickReply(q, stage.replies(stage.p).setId(), 0, false);
                results[1] = stage.pick(stage.p, 0);
            });
            stage.checkLater(200, () -> {
                stage.transport.expect(helper, stage.p, List.of("show Hello, P.", "replies Bye, P.|Stay, P.", "close 0", "show Goodbye, P."),
                        "P is sent their own copy, and nothing of Q's");
                stage.transport.expect(helper, q, List.of("show Hello, Q.", "replies Bye, Q.|Stay, Q."), "Q is sent theirs, and nothing of P's");
                stage.transport.expect(helper, r, List.of(), "R, in neither, is sent nothing");
                helper.assertTrue(stage.sent(stage.p, "show Hello, P.").equals(List.of(startedAt))
                        && stage.sent(q, "show Hello, Q.").equals(List.of(startedAt)), "both copies start at once, on tick " + startedAt
                        + ", got " + stage.sent(stage.p, "show Hello, P.") + " and " + stage.sent(q, "show Hello, Q."));
                helper.assertTrue(results[0] == PickResult.REFUSED, "Q may not pick from P's copy, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.ACCEPTED, "P's pick is accepted, got " + results[1]);
                assertOutcome(helper, mine, BarkOutcome.FINISHED, "P's copy");
                helper.assertTrue(!theirs.isDone() && theirs.moment().equals(Optional.of("hello")), "Q's copy waits at hello, got "
                        + theirs.outcome() + " at " + theirs.moment());
                helper.assertTrue(mine.perPlayer() && theirs.perPlayer(), "both handles are per player");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aPrivateCopyIgnoresQueueLinesItsPlayerCantSee(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("m").moment(BarkMoment.builder("m")
                    .then(stage.s, line("First.")).then(stage.s, line("Second.")).build()).perPlayer().build(), stage.p);
            long[] saidAt = {-1};
            stage.once(() -> !stage.sent(stage.p, "show First.").isEmpty(), () -> {
                saidAt[0] = stage.now();
                stage.engine.say(stage.s, line(CHATTER));
            });
            stage.checkLater(250, () -> {
                for (ServerPlayer other : List.of(q, r)) {
                    helper.assertTrue(stage.sent(other, "show " + CHATTER).equals(List.of(saidAt[0])), "S's chatter reaches each other "
                            + "reader at once, on tick " + saidAt[0] + ", got " + stage.transport.got(other));
                }
                helper.assertTrue(stage.sent(stage.p, "show " + CHATTER).isEmpty() && stage.transport.chats(stage.p).isEmpty(),
                        "but not P, in their copy, got " + stage.transport.got(stage.p));
                long due = stage.typingEnd("First.") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p, "show Second.").equals(List.of(due)), "P's next turn starts a beat after the "
                        + "first finishes typing, on tick " + due + ", got " + stage.sent(stage.p, "show Second."));
                helper.assertTrue(stage.turnEnd(q, CHATTER) > due, "though the chatter was still in its turn then, to "
                        + stage.turnEnd(q, CHATTER));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "P's copy");
            });
        });
    }

    @GameTest(maxTicks = 450)
    public void aLineMeantOnlyForAPrivatePlayerWaitsForTheirCopy(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkConversationHandle talk = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            long[] endedAt = {-1};
            talk.onFinish(outcome -> endedAt[0] = stage.now());
            long[] saidAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                saidAt[0] = stage.now();
                stage.engine.say(stage.s, Bark.of(Component.literal(PSST)).to(List.of(stage.p)).build());
                stage.engine.say(stage.s, line(CHATTER));
            });
            // P's copy ends once the line for them alone has waited a while, unsent.
            stage.once(() -> saidAt[0] >= 0 && stage.now() >= saidAt[0] + 20, () -> {
                helper.assertTrue(stage.sent(stage.p, "show " + PSST).isEmpty(), "the line for P alone isn't sent during their copy, got "
                        + stage.transport.got(stage.p));
                talk.cancel();
            });
            stage.checkLater(350, () -> {
                for (ServerPlayer other : List.of(q, r)) {
                    helper.assertTrue(stage.sent(other, "show " + CHATTER).equals(List.of(saidAt[0])), "the chatter said after it reaches "
                            + "each other reader at once, on tick " + saidAt[0] + ", got " + stage.transport.got(other));
                    helper.assertTrue(stage.sent(other, "show " + PSST).isEmpty(), "and the line for P never does, got "
                            + stage.transport.got(other));
                }
                helper.assertTrue(stage.sent(stage.p, "show " + CHATTER).isEmpty(), "P never gets the chatter, got "
                        + stage.transport.got(stage.p));
                List<Long> psst = stage.sent(stage.p, "show " + PSST);
                helper.assertTrue(endedAt[0] >= 0 && psst.size() == 1 && psst.getFirst() >= endedAt[0], "the line for P is sent to them "
                        + "once their copy has ended, on tick " + endedAt[0] + ", got " + psst);
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aSharedSceneGoesAheadAndThePrivatePlayerSeesTheirOwnCopy(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkConversationHandle talk = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            long[] playedAt = {-1};
            BarkSceneHandle[] shared = new BarkSceneHandle[1];
            stage.once(() -> stage.shownFor(3), () -> {
                playedAt[0] = stage.now();
                shared[0] = stage.engine.play(BarkScene.builder().then(stage.s, line("Shared, from S.")).then(stage.t, line("Shared, from T."))
                        .then(stage.s, line("Shared again, from S.")).build());
            });
            stage.checkLater(250, () -> {
                for (ServerPlayer other : List.of(q, r)) {
                    helper.assertTrue(stage.sent(other, "show Shared, from S.").equals(List.of(playedAt[0])), "the shared scene starts at "
                            + "once, on tick " + playedAt[0] + ", got " + stage.transport.got(other));
                    stage.transport.expect(helper, other, List.of("show Shared, from S.", "show Shared, from T.",
                            "show Shared again, from S."), "each other reader gets S's and T's shared lines, and nothing of P's copy");
                }
                stage.transport.expect(helper, stage.p, List.of("show Hello, P.", "replies Bye, P.|Stay, P.", "show Shared, from T."),
                        "P gets their copy's S line and T's shared line, and none of S's shared lines");
                assertSceneOutcome(helper, shared[0], BarkOutcome.FINISHED, "the shared scene");
                helper.assertTrue(!talk.isDone() && talk.moment().equals(Optional.of("hello")), "P's copy waits at its replies, got "
                        + talk.outcome() + " at " + talk.moment());
            });
        });
    }

    /** Review Focus 2: a player whose copy ends joins the shared scene where it is, with nothing replayed. */
    @GameTest(maxTicks = 400)
    public void aPrivatePlayerJoinsTheSharedSceneWhereItIs(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkConversationHandle talk = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            BarkSceneHandle shared = stage.engine.play(BarkScene.builder().then(stage.s, line("Long ago, there was a knight."))
                    .then(stage.s, line("Shall we go on?")).waitHere("ask", BarkReplies.of(reply("Yes."), reply("No."))).build());
            long[] endedAt = {-1};
            stage.once(() -> !stage.sent(q, "replies Yes.|No.").isEmpty()
                    && stage.now() >= stage.sent(q, "replies Yes.|No.").getFirst() + 3, () -> {
                        endedAt[0] = stage.now();
                        talk.cancel();
                    });
            stage.checkLater(300, () -> {
                helper.assertTrue(endedAt[0] >= 0, "Q is shown the shared scene's replies, got " + stage.transport.got(q));
                stage.transport.expect(helper, q, List.of("show Long ago, there was a knight.", "show Shall we go on?", "replies Yes.|No."),
                        "Q sees the shared scene");
                stage.transport.expect(helper, stage.p, List.of("show Hello, P.", "replies Bye, P.|Stay, P.", "close -1",
                        "show Shall we go on?", "replies Yes.|No."), "P gets their copy, then the shared scene's asking line and replies, "
                        + "and no earlier line of it");
                helper.assertTrue(stage.sent(stage.p, "show Shall we go on?").equals(List.of(endedAt[0]))
                        && stage.sent(stage.p, "replies Yes.|No.").equals(List.of(endedAt[0])), "as their copy ends, on tick " + endedAt[0]
                        + ", got " + stage.sent(stage.p, "show Shall we go on?") + " and " + stage.sent(stage.p, "replies Yes.|No."));
                ShowBarkPayload asking = stage.show(stage.p, "Shall we go on?");
                helper.assertTrue(asking.thinkingTicks() == 0 && asking.typingTicks() == 0, "the asking line comes whole, got thinking "
                        + asking.thinkingTicks() + " and typing " + asking.typingTicks());
                helper.assertTrue(!shared.isDone() && shared.waitingAt().equals(Optional.of("ask")), "the shared scene still waits at "
                        + "ask, got " + shared.outcome() + " at " + shared.waitingAt());
            });
        });
    }

    /** Review Focus 1: a copy whose player leaves ends alone, leaving the other copies, the shared scene and its hold be. */
    @GameTest(maxTicks = 300)
    public void aPrivateCopyEndsAloneWhenItsPlayerLeaves(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            long startedAt = stage.now();
            BarkConversationHandle mine = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            BarkConversationHandle theirs = stage.engine.talk(stage.privateTalk("Q").build(), q);
            BarkSceneHandle shared = stage.engine.play(stage.holdingS());
            long[] endedAt = {-1};
            mine.onFinish(outcome -> endedAt[0] = stage.now());
            long[] leftAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                leftAt[0] = stage.now();
                stage.transport.removePlayer(helper, stage.p);
            });
            stage.once(() -> leftAt[0] >= 0 && stage.now() >= leftAt[0] + 5, () -> stage.engine.say(stage.s, line("After P left.")));
            stage.checkLater(150, () -> {
                assertOutcome(helper, mine, BarkOutcome.PLAYER_LEFT, "P's copy");
                helper.assertTrue(endedAt[0] == leftAt[0], "it ends as P leaves, on tick " + leftAt[0] + ", got " + endedAt[0]);
                helper.assertTrue(stage.sent(q, "show Hello, Q.").equals(List.of(startedAt)), "Q's copy started at once, on tick " + startedAt
                        + ", got " + stage.sent(q, "show Hello, Q."));
                helper.assertTrue(!theirs.isDone() && theirs.moment().equals(Optional.of("hello")), "and carries on, got " + theirs.outcome()
                        + " at " + theirs.moment());
                helper.assertTrue(!shared.isDone() && shared.waitingAt().equals(Optional.of("hold")), "so does the shared scene, got "
                        + shared.outcome() + " at " + shared.waitingAt());
                stage.transport.expect(helper, r, List.of("show " + HOLD), "R sees the shared scene alone, and the line said to S after "
                        + "P left still waits for it: P's copy left its hold on S's queue be");
            });
        });
    }

    /**
     * The ruling on concern 2: a private scene whose player leaves the server ends as PLAYER_LEFT, alone, as they leave, and
     * the player, back, gets a new copy with its speaker at once. A player who walks away keeps theirs, as a shared scene's
     * reader does.
     */
    @GameTest(maxTicks = 300)
    public void aPrivateSceneEndsWhenItsPlayerLeavesTheServer(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkScene hello = BarkScene.builder().then(stage.s, line("Hello there.")).waitHere("hold").perPlayer().build();
            BarkSceneHandle mine = stage.engine.play(hello, stage.p);
            BarkSceneHandle theirs = stage.engine.play(hello, q);
            long[] endedAt = {-1};
            mine.onFinish(outcome -> endedAt[0] = stage.now());
            long[] leftAt = {-1};
            ServerPlayer[] back = {null};
            BarkSceneHandle[] again = {null};
            long[] againAt = {-1};
            stage.once(() -> stage.now() >= stage.transport.sentAt("show Hello there.") + 5, () -> {
                stage.moveTo(q, 60, 4); // Q walks far away
                leftAt[0] = stage.now();
                stage.transport.removePlayer(helper, stage.p);
            });
            stage.once(() -> leftAt[0] >= 0 && stage.now() >= leftAt[0] + 5, () -> {
                back[0] = stage.transport.rejoin(helper, stage.p);
                againAt[0] = stage.now();
                again[0] = stage.engine.play(hello, back[0]);
            });
            stage.checkLater(150, () -> {
                assertSceneOutcome(helper, mine, BarkOutcome.PLAYER_LEFT, "P's copy");
                helper.assertTrue(endedAt[0] == leftAt[0], "it ends as P leaves, on tick " + leftAt[0] + ", got " + endedAt[0]);
                helper.assertTrue(!theirs.isDone() && theirs.waitingAt().equals(Optional.of("hold")), "Q's copy carries on, though Q "
                        + "walked away, got " + theirs.outcome() + " at " + theirs.waitingAt());
                helper.assertTrue(again[0] != null && again[0].perPlayer() && !again[0].isDone()
                        && again[0].waitingAt().equals(Optional.of("hold")), "P, back, has a new copy, which plays, got "
                        + (again[0] == null ? "none" : again[0].outcome() + " at " + again[0].waitingAt()));
                helper.assertTrue(stage.sent(back[0], "show Hello there.").equals(List.of(againAt[0])), "and started at once, on tick "
                        + againAt[0] + ", got " + stage.sent(back[0], "show Hello there."));
                BarkSpeaker s = BarkSpeaker.of(stage.s);
                helper.assertTrue(stage.engine.sceneOf(s, back[0]).orElse(null) == again[0], "S's scene for P is the new copy, got "
                        + stage.engine.sceneOf(s, back[0]));
            });
        });
    }

    /**
     * The ruling on concern 3: P, shown the first part of a shared scene's line, sees it to its end, every part, though their
     * private copy with its speaker began meanwhile, and the copy's first turn waits until then.
     */
    @GameTest(maxTicks = 400)
    public void aPrivateCopyWaitsForEveryPartOfASharedLineItsPlayerSees(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            String parts = "First half of it.<next>And the second half.";
            stage.engine.play(BarkScene.builder().then(stage.s, line(parts)).waitHere("hold").build());
            long[] startedAt = {-1};
            stage.once(() -> stage.sent(stage.p, "show " + parts).size() == 1
                    && stage.now() >= stage.sent(stage.p, "show " + parts).getFirst() + 3, () -> {
                        startedAt[0] = stage.now();
                        stage.engine.play(BarkScene.builder().then(stage.s, line("Mine alone.")).perPlayer().build(), stage.p);
                    });
            stage.checkLater(350, () -> {
                helper.assertTrue(startedAt[0] >= 0, "P's copy was started, got " + stage.transport.got(stage.p));
                stage.transport.expect(helper, stage.p, List.of("show " + parts, "show " + parts, "show Mine alone."), "P is sent both "
                        + "parts of the shared line, then their copy's");
                stage.transport.expect(helper, q, List.of("show " + parts, "show " + parts), "Q is sent both parts, and nothing of P's copy");
                long secondEnd = partTurnEnd(stage, stage.p, parts, 1);
                helper.assertTrue(stage.sent(stage.p, "show Mine alone.").equals(List.of(secondEnd)), "P's copy waits for the second part "
                        + "to end for P, on tick " + secondEnd + ", got " + stage.sent(stage.p, "show Mine alone."));
            });
        });
    }

    /**
     * As with a shared scene's line: P, shown the first part of a line said to S, sees every part of it, though their copy
     * began between two parts, and the copy's first turn waits until the last part ends.
     */
    @GameTest(maxTicks = 400)
    public void aPrivateCopyWaitsForEveryPartOfAQueuedLineItsPlayerSees(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            String parts = "Ahem.<next>Listen to me, all of you.";
            stage.engine.say(stage.s, line(parts));
            long[] startedAt = {-1};
            // A tick after the first part ends, in the gap before the second: the queue is between the line's parts.
            stage.once(() -> stage.sent(stage.p, "show " + parts).size() == 1 && stage.now() >= partTurnEnd(stage, stage.p, parts, 0) + 1,
                    () -> {
                        startedAt[0] = stage.now();
                        stage.engine.play(BarkScene.builder().then(stage.s, line("Mine alone.")).perPlayer().build(), stage.p);
                    });
            stage.checkLater(350, () -> {
                helper.assertTrue(startedAt[0] >= 0, "P's copy was started, got " + stage.transport.got(stage.p));
                helper.assertTrue(stage.sent(stage.p, "show " + parts).size() == 2
                        && startedAt[0] < stage.sent(stage.p, "show " + parts).get(1), "the copy began between the two parts, on tick "
                        + startedAt[0] + ", got " + stage.sent(stage.p, "show " + parts));
                stage.transport.expect(helper, stage.p, List.of("show " + parts, "show " + parts, "show Mine alone."), "P is sent both "
                        + "parts of the line, then their copy's");
                stage.transport.expect(helper, q, List.of("show " + parts, "show " + parts), "Q is sent both parts, and nothing of P's copy");
                long secondEnd = partTurnEnd(stage, stage.p, parts, 1);
                helper.assertTrue(stage.sent(stage.p, "show Mine alone.").equals(List.of(secondEnd)), "P's copy waits for the second part "
                        + "to end for P, on tick " + secondEnd + ", got " + stage.sent(stage.p, "show Mine alone."));
            });
        });
    }

    /** Where the nth bubble of this text the player was sent, from 0, ends its turn on the server, after its hold. */
    private static long partTurnEnd(Stage stage, ServerPlayer player, String text, int nth) {
        List<ShowBarkPayload> shows = stage.transport.shows(player).stream().filter(show -> show.text().getString().equals(text)).toList();
        if (shows.size() <= nth) {
            return Long.MAX_VALUE;
        }
        ShowBarkPayload show = shows.get(nth);
        return stage.sent(player, "show " + text).get(nth) + show.thinkingTicks() + OPENING + show.typingTicks() + show.holdTicks();
    }

    /**
     * Task 4's withdraw, in P's private copy of the shop: the set that continues the withdrawn one goes to P alone, under the
     * bubbles, and the eavesdropper Q and p0, in chat, are sent nothing at all.
     */
    @GameTest(maxTicks = 300)
    public void aWithdrawInAPrivateCopyGoesToItsPlayerAlone(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 2, BarksProtocol.NONE, false);
            giveGold(stage.p);
            BarkConversationHandle talk = stage.engine.talk(BarkConversation.builder("ask")
                    .moment(BarkMoment.builder("ask").then(stage.s, line(ASK)).replies(BarkReplies.of(pay(), leave())).timeLimit(1000, "silence")
                            .build())
                    .moment(BarkMoment.builder("paid").then(stage.s, line(THANKS)).next("ask").build())
                    .moment(stage.silence()).perPlayer().build(), stage.p);
            PickResult[] results = new PickResult[2];
            long[] pickedAt = {-1};
            ShowRepliesPayload[] old = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                old[0] = stage.replies(stage.p);
                spendGold(stage.p);
                pickedAt[0] = stage.now();
                results[0] = stage.pick(stage.p, 0);
            });
            stage.once(() -> pickedAt[0] >= 0 && stage.now() >= pickedAt[0] + 3, () -> results[1] = stage.pick(stage.p, 0));
            stage.checkLater(150, () -> {
                helper.assertTrue(results[0] == PickResult.WITHDRAWN, "P's pick of pay, once the gold is spent, is withdrawn, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.ACCEPTED, "leave, in the set that continues it, is picked, got " + results[1]);
                stage.transport.expect(helper, stage.p, List.of("show " + ASK, PAY_REPLIES, "replies Leave.", "close 0"), "P is sent the "
                        + "ask, its replies, the set that continues them, and its close");
                ShowRepliesPayload continued = stage.transport.replies(stage.p).get(1);
                helper.assertTrue(stage.sent(stage.p, "replies Leave.").equals(List.of(pickedAt[0]))
                        && continued.continues().equals(OptionalInt.of(old[0].setId())), "on the pick, continuing the old set, got "
                        + stage.sent(stage.p, "replies Leave.") + " continuing " + continued.continues());
                helper.assertTrue(stage.transport.got(q).isEmpty() && stage.transport.got(p0).isEmpty(), "Q and p0 are sent nothing, got "
                        + stage.transport.got(q) + " and " + stage.transport.got(p0));
                assertOutcome(helper, talk, BarkOutcome.FINISHED, "P's copy, once leave is picked");
            });
        });
    }

    /**
     * P is shown a shared scene's replies under S, then their private copy with S starts: the shared set closes for P,
     * unpicked, and P's pick of it is refused, even on the tick the copy starts, before the set lets them go. Once the copy
     * ends, P is shown the shared set again as a late reader, the asking line first, and may pick it.
     */
    @GameTest(maxTicks = 500)
    public void aSharedSetLetsGoOfAPlayerWhoseCopyStarts(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkSceneHandle shared = stage.engine.play(BarkScene.builder().then(stage.s, line("Shall we go on?"))
                    .waitHere("ask", BarkReplies.of(reply("Yes."), reply("No."))).build());
            BarkConversationHandle[] talk = {null};
            PickResult[] results = new PickResult[3];
            ShowRepliesPayload[] sharedSet = {null};
            long[] startedAt = {-1};
            long[] endedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                sharedSet[0] = stage.replies(stage.p);
                startedAt[0] = stage.now();
                talk[0] = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
                results[0] = stage.engine.pickReply(stage.p, sharedSet[0].setId(), 0, false);
            });
            stage.once(() -> startedAt[0] >= 0 && stage.now() >= startedAt[0] + 2,
                    () -> results[1] = stage.engine.pickReply(stage.p, sharedSet[0].setId(), 0, false));
            stage.once(() -> !stage.sent(stage.p, "replies Bye, P.|Stay, P.").isEmpty()
                    && stage.now() >= stage.sent(stage.p, "replies Bye, P.|Stay, P.").getFirst() + 3, () -> {
                        endedAt[0] = stage.now();
                        talk[0].cancel();
                    });
            stage.once(() -> endedAt[0] >= 0 && stage.now() >= endedAt[0] + 3,
                    () -> results[2] = stage.engine.pickReply(stage.p, sharedSet[0].setId(), 0, false));
            stage.checkLater(450, () -> {
                helper.assertTrue(results[0] == PickResult.REFUSED, "P's pick of the shared set, as their copy starts, is refused, got "
                        + results[0]);
                helper.assertTrue(results[1] == PickResult.REFUSED, "and so is one after the set let them go, got " + results[1]);
                stage.transport.expect(helper, stage.p, List.of("show Shall we go on?", "replies Yes.|No.", "close -1", "show Hello, P.",
                        "replies Bye, P.|Stay, P.", "close -1", "show Shall we go on?", "replies Yes.|No.", "close 0"), "P is shown the "
                        + "shared set, which closes for them, then their copy, then the shared set again, which they pick");
                helper.assertTrue(stage.sent(stage.p, "close -1").getFirst() == startedAt[0], "the shared set closes for P as their copy "
                        + "starts, on tick " + startedAt[0] + ", got " + stage.sent(stage.p, "close -1"));
                helper.assertTrue(stage.sent(stage.p, "replies Yes.|No.").get(1) == endedAt[0], "P is shown it again as their copy ends, "
                        + "on tick " + endedAt[0] + ", got " + stage.sent(stage.p, "replies Yes.|No."));
                helper.assertTrue(stage.transport.replies(stage.p).get(2).setId() == sharedSet[0].setId(), "the very set they were shown");
                helper.assertTrue(results[2] == PickResult.ACCEPTED, "P's pick of it, back, counts, got " + results[2]);
                stage.transport.expect(helper, q, List.of("show Shall we go on?", "replies Yes.|No.", "close 0"), "Q sees the shared set, "
                        + "and P's pick of it, and nothing of P's copy");
                assertSceneOutcome(helper, shared, BarkOutcome.FINISHED, "the shared scene, once P picked");
            });
        });
    }

    /** Review Focus 3: stopping an NPC ends the shared scene and every private copy it is in, and frees it for everyone. */
    @GameTest(maxTicks = 300)
    public void stoppingAnNpcEndsEveryRunItIsIn(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkSceneHandle shared = stage.engine.play(stage.holdingS());
            List<BarkConversationHandle> copies = List.of(stage.engine.talk(stage.privateTalk("P").build(), stage.p),
                    stage.engine.talk(stage.privateTalk("Q").build(), q), stage.engine.talk(stage.privateTalk("R").build(), r));
            long[] stoppedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                stoppedAt[0] = stage.now();
                stage.engine.stop(stage.s);
                stage.engine.say(stage.s, line("Where was I?"));
            });
            stage.checkLater(100, () -> {
                assertSceneOutcome(helper, shared, BarkOutcome.CANCELLED, "the shared scene");
                for (BarkConversationHandle copy : copies) {
                    assertOutcome(helper, copy, BarkOutcome.CANCELLED, "the copy of " + copy.player());
                }
                for (ServerPlayer player : List.of(stage.p, q, r)) {
                    helper.assertTrue(stage.sent(player, "show Where was I?").equals(List.of(stoppedAt[0])), "the line said next reaches "
                            + "each player at once, on tick " + stoppedAt[0] + ", got " + stage.transport.got(player));
                }
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void anInterruptingLineEndsOnlyTheSharedRun(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkConversationHandle mine = stage.engine.talk(stage.privateTalk("P").build(), stage.p);
            BarkSceneHandle shared = stage.engine.play(stage.holdingS());
            long[] saidAt = {-1};
            stage.once(() -> stage.shownFor(3) && shared.waitingAt().isPresent(), () -> {
                saidAt[0] = stage.now();
                stage.engine.say(stage.s, Bark.of(Component.literal("Hey!")).interrupt().build());
            });
            stage.checkLater(100, () -> {
                assertSceneOutcome(helper, shared, BarkOutcome.INTERRUPTED, "the shared scene");
                helper.assertTrue(!mine.isDone() && mine.moment().equals(Optional.of("hello")), "P's copy carries on, got " + mine.outcome()
                        + " at " + mine.moment());
                helper.assertTrue(stage.sent(q, "show Hey!").equals(List.of(saidAt[0])), "the line shows at once to Q, got "
                        + stage.transport.got(q));
                stage.transport.expect(helper, stage.p, List.of("show Hello, P.", "replies Bye, P.|Stay, P."), "and not to P, in their copy");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void hurtingTheNpcInterruptsEveryRun(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkSceneHandle shared = stage.engine.play(BarkScene.builder().then(stage.s, line(HOLD)).waitHere("hold").interruptWhenHurt()
                    .interruption(BarkInterruption.cutOff().thenEnd()).build());
            BarkConversationHandle ending = stage.engine.talk(stage.privateTalk("P").interruptWhenHurt()
                    .interruption(BarkInterruption.cutOff().thenEnd()).build(), stage.p);
            BarkConversationHandle unhurt = stage.engine.talk(stage.privateTalk("Q").build(), q);
            BarkConversationHandle reacting = stage.engine.talk(stage.privateTalk("R").interruptWhenHurt()
                    .interruption(BarkInterruption.pause().thenSay(line("Ow!"))).build(), r);
            long[] hurtAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                hurtAt[0] = stage.now();
                stage.engine.hurt((LivingEntity) stage.s, null);
            });
            stage.checkLater(100, () -> {
                assertSceneOutcome(helper, shared, BarkOutcome.INTERRUPTED, "the shared scene, which ends when interrupted");
                assertOutcome(helper, ending, BarkOutcome.INTERRUPTED, "P's copy, which ends when interrupted");
                helper.assertTrue(!unhurt.isDone() && !reacting.isDone(), "Q's copy, which isn't interrupted by getting hurt, and R's, which "
                        + "carries on, go on, got " + unhurt.outcome() + " and " + reacting.outcome());
                helper.assertTrue(stage.sent(r, "show Ow!").equals(List.of(hurtAt[0])), "R's copy says its reaction, on tick " + hurtAt[0]
                        + ", got " + stage.transport.got(r));
                helper.assertTrue(stage.sent(stage.p, "show Ow!").isEmpty() && stage.sent(q, "show Ow!").isEmpty(), "to R alone, got "
                        + stage.transport.got(stage.p) + " and " + stage.transport.got(q));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void oneSpeakerTwoCopiesForOnePlayerWait(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkScene first = BarkScene.builder().then(stage.s, line("One.")).perPlayer().build();
            BarkScene second = BarkScene.builder().then(stage.s, line("Two.")).perPlayer().build();
            long playedAt = stage.now();
            BarkSceneHandle mine = stage.engine.play(first, stage.p);
            BarkSceneHandle next = stage.engine.play(second, stage.p);
            BarkSceneHandle theirs = stage.engine.play(second, q);
            long[] firstEndedAt = {-1};
            mine.onFinish(outcome -> firstEndedAt[0] = stage.now());
            stage.checkLater(200, () -> {
                stage.transport.expect(helper, stage.p, List.of("show One.", "show Two."), "P is sent both copies, one after the other");
                helper.assertTrue(stage.sent(stage.p, "show One.").equals(List.of(playedAt)), "P's first starts at once, got "
                        + stage.sent(stage.p, "show One."));
                helper.assertTrue(firstEndedAt[0] > playedAt && stage.sent(stage.p, "show Two.").equals(List.of(firstEndedAt[0])),
                        "P's second waits for it to end, on tick " + firstEndedAt[0] + ", got " + stage.sent(stage.p, "show Two."));
                stage.transport.expect(helper, q, List.of("show Two."), "Q is sent their own copy alone");
                helper.assertTrue(stage.sent(q, "show Two.").equals(List.of(playedAt)), "which waits for no copy of P's, got "
                        + stage.sent(q, "show Two."));
                for (BarkSceneHandle scene : List.of(mine, next, theirs)) {
                    assertSceneOutcome(helper, scene, BarkOutcome.FINISHED, "each copy");
                }
            });
        });
    }

    @GameTest(maxTicks = 100)
    public void lookupsFindEachPlayersRun(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            ServerPlayer r = stage.player(1, 4);
            BarkSpeaker s = BarkSpeaker.of(stage.s);
            BarkSceneHandle shared = stage.engine.play(stage.holdingS());
            BarkSceneHandle mine = stage.engine.play(BarkScene.builder().then(stage.s, line("Hello, P.")).waitHere("hold").perPlayer()
                    .build(), stage.p);
            BarkConversationHandle theirs = stage.engine.talk(stage.privateTalk("Q").build(), q);
            stage.checkLater(5, () -> {
                helper.assertTrue(stage.engine.sceneOf(s, stage.p).orElse(null) == mine, "S's scene for P is P's copy, got "
                        + stage.engine.sceneOf(s, stage.p));
                helper.assertTrue(stage.engine.conversationOf(s, stage.p).isEmpty(), "which is a plain scene, got "
                        + stage.engine.conversationOf(s, stage.p));
                helper.assertTrue(stage.engine.conversationOf(s, q).orElse(null) == theirs, "S's conversation for Q is Q's copy, got "
                        + stage.engine.conversationOf(s, q));
                BarkSceneHandle theirScene = stage.engine.sceneOf(s, q).orElseThrow();
                helper.assertTrue(theirScene != shared && theirScene != mine && theirScene.perPlayer(), "and S's scene for Q is the scene "
                        + "Q's copy plays as, got " + theirScene);
                helper.assertTrue(stage.engine.sceneOf(s, r).orElse(null) == shared, "S's scene for R is the shared one, got "
                        + stage.engine.sceneOf(s, r));
                helper.assertTrue(stage.engine.sceneOf(s).orElse(null) == shared, "sceneOf(S) is the shared scene alone, got "
                        + stage.engine.sceneOf(s));
                helper.assertTrue(stage.engine.conversationOf(s).isEmpty(), "and conversationOf(S) the shared conversation, of which there "
                        + "is none, got " + stage.engine.conversationOf(s));
                helper.assertTrue(stage.engine.scenesOf(s).equals(List.of(shared, mine, theirScene)), "scenesOf(S) is the shared scene, "
                        + "then the copies in start order, got " + stage.engine.scenesOf(s));
                assertUnmodifiable(helper, () -> stage.engine.scenesOf(s).add(shared), "scenesOf(S)");
                helper.assertTrue(stage.engine.conversationOf(q).orElse(null) == theirs, "Q's conversation is their private copy, got "
                        + stage.engine.conversationOf(q));
                helper.assertTrue(stage.engine.conversationOf(stage.p).isEmpty(), "and P, in a private copy of a scene, is in no "
                        + "conversation, got " + stage.engine.conversationOf(stage.p));
                helper.assertTrue(!shared.perPlayer() && mine.perPlayer() && theirs.perPlayer(), "perPlayer() tells the copies from the "
                        + "shared scene, got " + shared.perPlayer() + ", " + mine.perPlayer() + " and " + theirs.perPlayer());

                // From another thread, the speaker forms answer the same.
                List<Object> elsewhere = new CopyOnWriteArrayList<>();
                Thread other = new Thread(() -> {
                    elsewhere.add(stage.engine.sceneOf(s, stage.p));
                    elsewhere.add(stage.engine.scenesOf(s));
                    elsewhere.add(stage.engine.conversationOf(s, q));
                }, "barks-test-private-lookup");
                other.start();
                try {
                    other.join(10_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("interrupted while waiting for the other thread", e);
                }
                helper.assertTrue(elsewhere.equals(List.of(Optional.of(mine), List.of(shared, mine, theirScene), Optional.of(theirs))),
                        "from another thread they answer the same, got " + elsewhere);

                shared.cancel();
                helper.assertTrue(stage.engine.sceneOf(s).isEmpty() && stage.engine.sceneOf(s, r).isEmpty(), "with the shared scene over, "
                        + "S is in no scene for R, got " + stage.engine.sceneOf(s, r));
                helper.assertTrue(stage.engine.scenesOf(s).equals(List.of(mine, theirScene)), "and scenesOf(S) is the copies, got "
                        + stage.engine.scenesOf(s));
            });
        });
    }

    @GameTest(maxTicks = 100)
    public void beforeSayKnowsItsRun(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Map<String, Optional<BarkSceneHandle>> seen = new ConcurrentHashMap<>();
            stage.watchBeforeSay(stage.s, (speaker, bark) -> {
                seen.put(bark.text().getString(), BarkEvents.BeforeSay.scene());
                return bark;
            });
            // P's copy first: started after the shared scene, its line would wait for the shared line P sees to end.
            BarkSceneHandle mine = stage.engine.play(BarkScene.builder().then(stage.s, line("Hello, P.")).perPlayer().build(), stage.p);
            BarkSceneHandle shared = stage.engine.play(stage.holdingS());
            stage.engine.say(stage.s, line("Said plainly."));
            stage.checkLater(5, () -> {
                helper.assertTrue(Optional.of(shared).equals(seen.get(HOLD)), "the shared scene's line is in the shared scene, got "
                        + seen.get(HOLD));
                helper.assertTrue(Optional.of(mine).equals(seen.get("Hello, P.")), "P's copy's line is in P's copy, got "
                        + seen.get("Hello, P."));
                helper.assertTrue(Optional.empty().equals(seen.get("Said plainly.")), "a line said to S is in none, got "
                        + seen.get("Said plainly."));
                helper.assertTrue(BarkEvents.BeforeSay.scene().isEmpty(), "and outside a listener's call, there is none, got "
                        + BarkEvents.BeforeSay.scene());
            });
        });
    }

    /**
     * A conversation with this speaker, to start with the player named: the speaker greets them, then waits for its one reply,
     * whose own turn has the speaker answer before the conversation ends. Shared, it is for that player's eyes alone.
     */
    private static BarkConversation answered(Entity speaker, ServerPlayer player, String name, boolean perPlayer) {
        BarkReply fine = BarkReply.of("fine", Component.literal("Fine, " + name + "."))
                .then(List.of(BarkTurn.of(speaker, line("Good, " + name + ".")))).end();
        BarkConversation.Builder talk = BarkConversation.builder("hello")
                .moment(BarkMoment.builder("hello").then(speaker, line("Hello, " + name + ".")).replies(BarkReplies.of(fine)).build());
        return (perPlayer ? talk.perPlayer() : talk.to(List.of(player))).build();
    }

    /** Records the scene {@link BarkEvents.BeforeSay#scene()} gives for each of S's and T's lines, by its text. */
    private static Map<String, Optional<BarkSceneHandle>> watchScenes(Stage stage) {
        Map<String, Optional<BarkSceneHandle>> seen = new ConcurrentHashMap<>();
        BarkEvents.BeforeSay watcher = (speaker, bark) -> {
            seen.put(bark.text().getString(), BarkEvents.BeforeSay.scene());
            return bark;
        };
        stage.watchBeforeSay(stage.s, watcher);
        stage.watchBeforeSay(stage.t, watcher);
        return seen;
    }

    /** Fails unless BeforeSay gave this line this run's scene. */
    private static void assertSeenIn(GameTestHelper helper, Map<String, Optional<BarkSceneHandle>> seen, String text, BarkSceneHandle run,
            String what) {
        helper.assertTrue(Optional.of(run).equals(seen.get(text)), "\"" + text + "\" is in " + what + ", " + run + ", got " + seen.get(text));
    }

    /**
     * Final review: an interruption's reaction line is in the run whose turn it is, as {@link BarkEvents.BeforeSay#scene()}
     * promises: in P's private copy, the copy's scene, and in Q's shared conversation, its scene.
     */
    @GameTest(maxTicks = 200)
    public void beforeSayKnowsTheRunOfAnInterruptionsReaction(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            Map<String, Optional<BarkSceneHandle>> seen = watchScenes(stage);
            BarkConversationHandle mine = stage.engine.talk(answered(stage.s, stage.p, "P", true), stage.p);
            BarkConversationHandle theirs = stage.engine.talk(answered(stage.t, q, "Q", false), q);
            BarkSceneHandle[] runs = new BarkSceneHandle[2];
            stage.once(() -> stage.shownFor(3) && !stage.transport.replies(q).isEmpty(), () -> {
                runs[0] = stage.engine.sceneOf(BarkSpeaker.of(stage.s), stage.p).orElseThrow();
                runs[1] = stage.engine.sceneOf(BarkSpeaker.of(stage.t)).orElseThrow();
                mine.interrupt(BarkInterruption.pause().thenSay(BarkSpeaker.of(stage.s), line("Hm, P?")));
                theirs.interrupt(BarkInterruption.pause().thenSay(BarkSpeaker.of(stage.t), line("Hm, Q?")));
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(runs[0] != null && runs[0].perPlayer() && !runs[1].perPlayer(), "P's copy and Q's shared conversation "
                        + "were found, got " + Arrays.toString(runs));
                assertSeenIn(helper, seen, "Hello, P.", runs[0], "P's copy");
                assertSeenIn(helper, seen, "Hm, P?", runs[0], "P's copy, as its reaction");
                assertSeenIn(helper, seen, "Hello, Q.", runs[1], "Q's shared conversation");
                assertSeenIn(helper, seen, "Hm, Q?", runs[1], "Q's shared conversation, as its reaction");
                helper.assertTrue(!stage.sent(stage.p, "show Hm, P?").isEmpty() && !stage.sent(q, "show Hm, Q?").isEmpty(), "each reaction "
                        + "was shown, got " + stage.transport.got(stage.p) + " and " + stage.transport.got(q));
            });
        });
    }

    /**
     * Final review: a reply's own turn is in the run whose turn it is, as {@link BarkEvents.BeforeSay#scene()} promises: in
     * P's private copy, the copy's scene, and in Q's shared conversation, its scene.
     */
    @GameTest(maxTicks = 300)
    public void beforeSayKnowsTheRunOfAReplysTurns(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            Map<String, Optional<BarkSceneHandle>> seen = watchScenes(stage);
            BarkConversationHandle mine = stage.engine.talk(answered(stage.s, stage.p, "P", true), stage.p);
            BarkConversationHandle theirs = stage.engine.talk(answered(stage.t, q, "Q", false), q);
            BarkSceneHandle[] runs = new BarkSceneHandle[2];
            PickResult[] picks = new PickResult[2];
            stage.once(() -> stage.shownFor(3) && !stage.transport.replies(q).isEmpty(), () -> {
                runs[0] = stage.engine.sceneOf(BarkSpeaker.of(stage.s), stage.p).orElseThrow();
                runs[1] = stage.engine.sceneOf(BarkSpeaker.of(stage.t)).orElseThrow();
                picks[0] = stage.pick(stage.p, 0);
                picks[1] = stage.engine.pickReply(q, stage.replies(q).setId(), 0, false);
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(runs[0] != null && runs[0].perPlayer() && !runs[1].perPlayer(), "P's copy and Q's shared conversation "
                        + "were found, got " + Arrays.toString(runs));
                helper.assertTrue(picks[0] == PickResult.ACCEPTED && picks[1] == PickResult.ACCEPTED, "both picks are accepted, got "
                        + Arrays.toString(picks));
                assertSeenIn(helper, seen, "Good, P.", runs[0], "P's copy, as its reply's turn");
                assertSeenIn(helper, seen, "Good, Q.", runs[1], "Q's shared conversation, as its reply's turn");
                helper.assertTrue(!stage.sent(stage.p, "show Good, P.").isEmpty() && !stage.sent(q, "show Good, Q.").isEmpty(), "each "
                        + "reply's turn was shown, got " + stage.transport.got(stage.p) + " and " + stage.transport.got(q));
                assertOutcome(helper, mine, BarkOutcome.FINISHED, "P's copy");
                assertOutcome(helper, theirs, BarkOutcome.FINISHED, "Q's shared conversation");
            });
        });
    }

    /** Ruling 2: a game test, as the builders need speakers, which need a level. */
    @GameTest
    public void perPlayerRunsRefuseAnAudience(GameTestHelper helper) {
        Entity s = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        try {
            Set<UUID> one = Set.of(p.getUUID());
            assertRefusedAsState(helper, () -> BarkScene.builder().then(s, line("Hi")).perPlayer().to(List.of(p)).build(),
                    "a per-player scene with to(...)");
            assertRefusedAsState(helper, () -> BarkScene.builder().then(s, line("Hi")).audience(one).perPlayer().build(),
                    "a per-player scene with audience(...), given first");
            BarkMoment ask = BarkMoment.builder("ask").then(s, line("Hi")).replies(BarkReplies.of(reply("Bye").end())).build();
            assertRefusedAsState(helper, () -> BarkConversation.builder("ask").moment(ask).perPlayer().to(List.of(p)).build(),
                    "a per-player conversation with to(...)");
            assertRefusedAsState(helper, () -> BarkConversation.builder("ask").moment(ask).audience(one).perPlayer().build(),
                    "a per-player conversation with audience(...), given first");
            BarkMoment byP = BarkMoment.builder("ask").then(s, line("Hi")).replies(BarkReplies.of(reply("Bye").end().by(p))).build();
            assertRefusedAsState(helper, () -> BarkConversation.builder("ask").moment(byP).perPlayer().build(),
                    "a per-player conversation with a by(...) reply");
            BarkMoment byAnyone = BarkMoment.builder("ask").then(s, line("Hi")).replies(BarkReplies.of(reply("Bye").end().byAnyone()))
                    .build();
            assertRefusedAsState(helper, () -> BarkConversation.builder("ask").moment(byAnyone).perPlayer().build(),
                    "a per-player conversation with a byAnyone() reply");
            assertRefusedAsState(helper, () -> BarkScene.builder().then(s, line("Hi")).waitHere("ask", BarkReplies.of(reply("Bye").by(p)))
                    .perPlayer().build(), "a per-player scene with a by(...) reply");
            assertRefusedAsState(helper, () -> BarkScene.builder().then(s, line("Hi")).waitHere("ask", BarkReplies.of(reply("Bye"),
                    reply("Stay").byAnyone())).perPlayer().build(), "a per-player scene with a byAnyone() reply");
            assertRefusedAsState(helper, () -> BarkScene.builder().then(s, line("Hi")).perPlayer(true).to(List.of(p)).build(),
                    "a scene made per player with perPlayer(true), with to(...)");

            // What is allowed: an audience or such replies in a shared run, and a per-player run without them.
            helper.assertTrue(!BarkScene.builder().then(s, line("Hi")).to(List.of(p)).build().perPlayer(),
                    "a shared scene with an audience");
            helper.assertTrue(!BarkConversation.builder("ask").moment(byP).audience(one).build().perPlayer(), "a shared conversation with "
                    + "an audience and a by(...) reply");
            helper.assertTrue(!BarkScene.builder().then(s, line("Hi")).waitHere("ask", BarkReplies.of(reply("Bye").by(p),
                    reply("Stay").byAnyone())).audience(one).build().perPlayer(), "a shared scene with an audience, a by(...) reply and a "
                    + "byAnyone() one");
            helper.assertTrue(!BarkConversation.builder("ask").moment(byP).perPlayer().perPlayer(false).audience(one).build().perPlayer(),
                    "a conversation made shared again with perPlayer(false), with an audience and a by(...) reply");
            BarkScene shared = BarkScene.builder().then(s, line("Hi")).build();
            BarkScene perPlayer = BarkScene.builder().then(s, line("Hi")).perPlayer().build();
            helper.assertTrue(perPlayer.perPlayer() && !perPlayer.equals(shared) && perPlayer.equals(BarkScene.builder().then(s, line("Hi"))
                    .perPlayer().build()) && perPlayer.hashCode() == BarkScene.builder().then(s, line("Hi")).perPlayer().build().hashCode(),
                    "a scene's flag is part of its value, got " + perPlayer);
            helper.assertTrue(perPlayer.toString().endsWith(", perPlayer]") && !shared.toString().contains("perPlayer"), "and of its "
                    + "description, got " + perPlayer + " and " + shared);
            helper.assertTrue(BarkScene.builder().then(s, line("Hi")).perPlayer(true).build().equals(perPlayer)
                    && BarkScene.builder().then(s, line("Hi")).perPlayer().perPlayer(false).build().equals(shared),
                    "perPlayer(boolean) sets a scene's flag either way");
            BarkConversation talk = BarkConversation.builder("ask").moment(ask).perPlayer().build();
            helper.assertTrue(talk.perPlayer() && !talk.equals(BarkConversation.builder("ask").moment(ask).build())
                    && talk.equals(BarkConversation.builder("ask").moment(ask).perPlayer().build())
                    && talk.hashCode() == BarkConversation.builder("ask").moment(ask).perPlayer().build().hashCode()
                    && talk.toString().endsWith(", perPlayer]"), "so is a conversation's, got " + talk);
            helper.assertTrue(BarkConversation.builder("ask").moment(ask).perPlayer(true).build().equals(talk)
                    && BarkConversation.builder("ask").moment(ask).perPlayer().perPlayer(false).build()
                            .equals(BarkConversation.builder("ask").moment(ask).build()), "perPlayer(boolean) sets a conversation's flag either way");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(p);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void playingAPerPlayerSceneNeedsAPlayer(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer q = stage.player(2, 4);
            BarkScene forOne = BarkScene.builder().then(stage.s, line("Just for you.")).perPlayer().build();
            assertRefused(helper, () -> Barks.play(forOne), "Barks.play of a per-player scene, with no player");
            assertRefused(helper, () -> stage.engine.play(forOne), "the engine's play of a per-player scene, with no player");
            long playedAt = stage.now();
            BarkSceneHandle mine = stage.engine.play(forOne, stage.p);
            BarkSceneHandle everyones = stage.engine.play(BarkScene.builder().then(stage.t, line("For everyone.")).build(), stage.p);
            stage.checkLater(120, () -> {
                helper.assertTrue(stage.sent(stage.p, "show Just for you.").equals(List.of(playedAt)), "the per-player scene plays for "
                        + "P, got " + stage.transport.got(stage.p));
                helper.assertTrue(stage.sent(q, "show Just for you.").isEmpty(), "and P alone, got " + stage.transport.got(q));
                helper.assertTrue(stage.sent(q, "show For everyone.").equals(List.of(playedAt)), "a shared scene played with a player is "
                        + "shared, got " + stage.transport.got(q));
                helper.assertTrue(mine.perPlayer() && !everyones.perPlayer(), "only the first is a copy, got " + mine.perPlayer() + " and "
                        + everyones.perPlayer());
                assertSceneOutcome(helper, mine, BarkOutcome.FINISHED, "P's copy");
                assertSceneOutcome(helper, everyones, BarkOutcome.FINISHED, "the shared scene");
            });
        });
    }

    /** What the action threw, or null if it threw nothing. */
    private static @Nullable Throwable thrownBy(Runnable action) {
        try {
            action.run();
            return null;
        } catch (RuntimeException e) {
            return e;
        }
    }
}
