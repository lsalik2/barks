package net.slk.barks.test;

import io.netty.buffer.Unpooled;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.slk.barks.core.command.BarkCommand;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.network.ValueField;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;

/**
 * Game tests of 0.11.0's replies where a speaker is needed, which only a running level can make. The first only build scenes:
 * what a scene's waiting step refuses of its replies as it is built, and the speaker it hangs them under. The rest play
 * scenes with replies on a stage of each test's own (see {@link Stage}), as BarksScenesTests does: when the replies show and
 * to whom, which picks the server accepts, and how a pick, a continue, a timeout or the scene's end closes them. Another
 * test's mock players may be in range: to this transport they have no Barks, so everything is checked per player.
 */
public class BarksRepliesTests {
    /** The ticks the neutral emotion's arrival opens a bubble for, before typing starts. */
    private static final int OPENING = BarkTiming.openingTicks(BarkEmotions.NEUTRAL.arrival());

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    private static BarkReply reply(String id) {
        return BarkReply.of(id, Component.literal(id));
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

    @GameTest
    public void sceneRepliesCantLeadAnywhere(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        for (BarkReply bad : List.of(reply("x").goTo("x"), reply("x").end(), reply("x").showIf(p -> true))) {
            assertRefused(helper, () -> BarkScene.builder().then(a, line("Well?")).waitHere("ask", BarkReplies.of(reply("ok"), bad)).build(),
                    "a scene's reply " + bad);
        }
        BarkScene fine = BarkScene.builder().then(a, line("Well?")).waitHere("ask", BarkReplies.of(reply("ok").byAnyone())).build();
        helper.assertTrue(fine.steps().size() == 2, "a reply with only turns is fine, got " + fine);
        helper.succeed();
    }

    @GameTest
    public void repliesHangUnderTheTurnBefore(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        Entity b = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 2, 1);
        BarkReplies replies = BarkReplies.of(reply("ok"));
        BarkScene plain = BarkScene.builder().then(a, line("Well?")).waitHere("ask", replies).build();
        helper.assertTrue(plain.steps().get(1).replies().orElseThrow().under().equals(java.util.Optional.of(BarkSpeaker.of(a))),
                "the replies hang under A, got " + plain.steps().get(1));
        BarkScene aside = BarkScene.builder().then(a, line("Well?")).then(BarkTurn.of(b, line("Hm.")).reaction(BarkReaction.aside()))
                .waitHere("ask", replies).build();
        helper.assertTrue(aside.steps().get(2).replies().orElseThrow().under().equals(java.util.Optional.of(BarkSpeaker.of(a))),
                "after B's aside they still hang under A, got " + aside.steps().get(2));
        BarkScene named = BarkScene.builder().then(a, line("Well?")).waitHere("ask", replies.under(b)).build();
        helper.assertTrue(named.steps().get(1).replies().orElseThrow().under().equals(java.util.Optional.of(BarkSpeaker.of(b))),
                "named replies keep their speaker, got " + named.steps().get(1));
        helper.assertTrue(replies.under().isEmpty(), "and building a scene doesn't change the replies it was given");
        helper.succeed();
    }

    @GameTest
    public void aStepWithRepliesNeedsASpeaker(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        ServerPlayer p1 = helper.makeMockServerPlayerInLevel();
        BarkReplies replies = BarkReplies.of(reply("ok"));
        assertRefused(helper, () -> BarkScene.builder().waitHere("ask", replies).then(a, line("x")).build(), "a reply step first");
        assertRefused(helper, () -> BarkScene.builder().then(a, line("x")).waitHere("one").waitHere("ask", replies).build(),
                "a reply step right after another waiting step");
        assertRefused(helper, () -> replies.under(BarkSpeaker.onScreen(p1, .5f, .5f)), "replies under a screen spot");
        assertRefused(helper, () -> BarkScene.builder().then(BarkSpeaker.onScreen(p1, .5f, .5f), line("x")).waitHere("ask", replies).build(),
                "replies hung under the screen spot before them");
        BarkScene named = BarkScene.builder().waitHere("ask", replies.under(a)).then(a, line("x")).build();
        helper.assertTrue(named.steps().size() == 2, "a named speaker lets a reply step come first, got " + named);
        helper.succeed();
    }

    @GameTest
    public void aReplysTurnsAreCheckedAsAContinuesAre(GameTestHelper helper) {
        Entity a = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
        BarkTurn cutIn = BarkTurn.of(a, line("x")).reaction(BarkReaction.cutIn());
        assertRefused(helper, () -> reply("x").then(List.of(cutIn)), "a reply whose first turn cuts in");
        BarkReply fine = reply("x").then(List.of(BarkTurn.of(a, line("y"))));
        helper.assertTrue(fine.turns().size() == 1, "a plain turn is fine, got " + fine);
        helper.succeed();
    }

    // Replies on a scene's waiting step, on a stage of each test's own.

    /**
     * A reply test's own engine, as BarksScenesTests's stage: villagers A and B, and two readers on this build's protocol, p1
     * and p2, who track them and stand within reach of both. Each tick it runs the test's actions first, then the engine's
     * pass, so the two come in a known order: a pick an action makes is seen by that tick's pass.
     */
    private static final class Stage {
        final GameTestHelper helper;
        final MinecraftServer server;
        final RecordingTransport transport = new RecordingTransport();
        final BarkEngine engine;
        final Entity a;
        final Entity b;
        final ServerPlayer p1;
        final ServerPlayer p2;
        private final List<Runnable> actions = new CopyOnWriteArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.engine = new BarkEngine(transport, ServerConfig::new);
            engine.open(server);
            this.a = villager(1, 1);
            this.b = villager(3, 1);
            this.p1 = player(1, 3);
            this.p2 = player(3, 3);
            helper.onEachTick(() -> {
                actions.forEach(Runnable::run);
                engine.tick(server);
            });
        }

        /** Spawns another villager on the stage. */
        Entity villager(int x, int z) {
            return helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, x, 2, z);
        }

        /** Places another reader on this build's protocol, who tracks every speaker. */
        ServerPlayer player(double x, double z) {
            return transport.player(helper, x, 2, z, true, true);
        }

        /** Moves a player to another spot of the stage. */
        void moveTo(ServerPlayer player, double x, double z) {
            player.snapTo(helper.absoluteVec(new Vec3(x, 2, z)));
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

        /** The first set of replies the player was sent. */
        ShowRepliesPayload replies(ServerPlayer player) {
            List<ShowRepliesPayload> replies = transport.replies(player);
            helper.assertTrue(!replies.isEmpty(), "the player was sent replies, got " + transport.got(player));
            return replies.getFirst();
        }

        /** The set of replies under this speaker the player was sent. */
        ShowRepliesPayload repliesUnder(ServerPlayer player, Entity speaker) {
            List<ShowRepliesPayload> replies = transport.replies(player).stream().filter(set -> set.entityId() == speaker.getId()).toList();
            helper.assertTrue(replies.size() == 1, "the player was sent one set under " + speaker + ", got " + transport.got(player));
            return replies.getFirst();
        }

        /** The tick p1 was first sent replies on, or -1 if never. */
        long shownAt() {
            return transport.got(p1).stream().filter(what -> what.startsWith("replies ")).findFirst()
                    .map(what -> sent(p1, what).getFirst()).orElse(-1L);
        }

        /** Whether p1 was shown a set of replies at least this many ticks ago. */
        boolean shownFor(int ticks) {
            long at = shownAt();
            return at >= 0 && now() >= at + ticks;
        }

        /** A pick from a hit, of p1's first set, as the fabric receiver makes it. */
        PickResult pick(ServerPlayer player, int index) {
            return engine.pickReply(player, replies(p1).setId(), index, false);
        }

        /** Where the first bubble of this text p1 was sent finishes typing on the server. */
        long typingEnd(String text) {
            ShowBarkPayload show = show(p1, text);
            return sent(p1, "show " + text).getFirst() + show.thinkingTicks() + OPENING + show.typingTicks();
        }

        /** Where the first bubble of this text p1 was sent ends its turn on the server, after its hold. */
        long turnEnd(String text) {
            return typingEnd(text) + show(p1, text).holdTicks();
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

        /** Ends the stage: clears its engine and takes its mock players out of the level. */
        void end() {
            actions.clear();
            engine.clear();
            transport.removePlayers(helper);
        }
    }

    private static void assertOutcome(GameTestHelper helper, BarkSceneHandle scene, BarkOutcome expected, String what) {
        helper.assertTrue(scene.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + scene.outcome());
    }

    /**
     * A bubble reader of the replies under a block who changes dimension and comes back is shown them again, the asking line
     * first, as a late reader: their client forgot a block's replies as it left the level, as it forgets its bubbles. Another
     * reader who stayed is shown them once.
     */
    @GameTest(maxTicks = 200)
    public void aBlocksRepliesShowAgainToAReaderBackFromAnotherDimension(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 1));
            helper.getLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
            BarkSpeaker board = BarkSpeaker.atBlock(helper.getLevel(), pos);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(board, line("Notice!"))
                    .waitHere("ask", BarkReplies.of(reply("read"), reply("leave"))).build());
            Vec3 here = stage.p1.position();
            long[] backAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> stage.p1.teleportTo(stage.server.getLevel(Level.NETHER), here.x, here.y, here.z,
                    Set.of(), 0, 0, false));
            stage.once(() -> stage.p1.level() != helper.getLevel() && stage.shownFor(8), () -> {
                backAt[0] = stage.now();
                stage.p1.teleportTo(helper.getLevel(), here.x, here.y, here.z, Set.of(), 0, 0, false);
            });
            stage.checkLater(60, () -> {
                helper.assertTrue(backAt[0] >= 0 && stage.p1.level() == helper.getLevel(), "P1 went to the Nether and came back");
                helper.assertTrue(!scene.isDone(), "the scene still waits, got " + scene.outcome());
                List<Long> shown = stage.sent(stage.p1, "replies read|leave");
                helper.assertTrue(shown.size() == 2 && shown.get(1) >= backAt[0], "P1 is shown the replies again once back, on tick "
                        + backAt[0] + " or later, got " + shown);
                helper.assertTrue(stage.sent(stage.p1, "show Notice!").size() == 2, "the asking line first, got "
                        + stage.transport.got(stage.p1));
                helper.assertTrue(stage.sent(stage.p2, "replies read|leave").size() == 1, "P2, who stayed, is shown them once, got "
                        + stage.transport.got(stage.p2));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void repliesShowWhenTheStepIsReached(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), reply("no"))).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            stage.checkLater(100, () -> {
                long expected = stage.typingEnd("Well?") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(reachedAt[0] == expected, "the step is reached a beat after A finishes typing, on tick " + expected
                        + ", got " + reachedAt[0]);
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    helper.assertTrue(stage.sent(reader, "replies yes|no").equals(List.of(reachedAt[0])),
                            "the replies are sent once, on the tick onWaiting fires, " + reachedAt[0] + ", got " + stage.transport.got(reader));
                    ShowRepliesPayload shown = stage.replies(reader);
                    helper.assertTrue(shown.entityId() == stage.a.getId(), "they hang under A, got entity " + shown.entityId());
                    helper.assertTrue(shown.askingLineId() == stage.show(reader, "Well?").lineId(), "A's line asks, got " + shown.askingLineId());
                    helper.assertTrue(shown.replies().stream().allMatch(ShowRepliesPayload.ReplyEntry::mine),
                            "every reply is the reader's, as a scene's are open by default, got " + shown.replies());
                    helper.assertTrue(shown.replies().stream().map(ShowRepliesPayload.ReplyEntry::id).toList().equals(List.of("yes", "no")),
                            "each reply carries its id, got " + shown.replies());
                    helper.assertTrue(shown.place().isEmpty(), "an entity's replies carry no place, got " + shown.place());
                    helper.assertTrue(stage.transport.closes(reader).isEmpty(), "and they stay open, got " + stage.transport.closes(reader));
                }
                helper.assertTrue(stage.replies(stage.p1).setId() == stage.replies(stage.p2).setId(), "both readers are shown one set");
                helper.assertTrue(scene.waitingAt().equals(Optional.of("ask")), "the scene waits at ask, got " + scene.waitingAt());
            });
        });
    }

    /**
     * A reply, and the scene's line that asks it, each a translation with an argument vanilla can't send (a Duration), show as
     * their plain words, and a pick of it still names the mod's own reply. Sent as they are, the payloads would fail to encode
     * on the netty thread and disconnect their readers; a mock player has no connection, so the test encodes them itself.
     */
    @GameTest(maxTicks = 200)
    public void aReplyWithAnUnsendableArgumentShowsAsPlainText(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Component asks = Component.translatableWithFallback("barks_test.unsendable_ask", "Wait %s?", Duration.ofMinutes(5));
            BarkReply wait = BarkReply.of("wait",
                    Component.translatableWithFallback("barks_test.unsendable_reply", "For %s", Duration.ofSeconds(30)));
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, Bark.of(asks).build())
                    .waitHere("ask", BarkReplies.of(wait, reply("no"))).build());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            scene.onPick(picks::add);
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(3), () -> result[0] = stage.pick(stage.p1, 0));
            stage.checkLater(150, () -> {
                ShowBarkPayload show = stage.show(stage.p1, "Wait PT5M?");
                helper.assertTrue(show.text().equals(Component.literal("Wait PT5M?")), "the asking line is its plain words, got " + show.text());
                ShowRepliesPayload set = stage.replies(stage.p1);
                List<Component> texts = set.replies().stream().map(ShowRepliesPayload.ReplyEntry::text).toList();
                helper.assertTrue(texts.equals(List.of(Component.literal("For PT30S"), Component.literal("no"))),
                        "the reply is its plain words, and the other as it was, got " + texts);
                helper.assertTrue(set.replies().stream().map(ShowRepliesPayload.ReplyEntry::id).toList().equals(List.of("wait", "no")),
                        "each reply keeps its id, got " + set.replies());
                RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), stage.server.registryAccess());
                try {
                    ShowBarkPayload.STREAM_CODEC.encode(buf, show);
                    ShowRepliesPayload.STREAM_CODEC.encode(buf, set);
                } finally {
                    buf.release();
                }
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "p1's pick of it is accepted, got " + result[0]);
                helper.assertTrue(picks.size() == 1 && picks.getFirst().reply() == wait, "the pick names the mod's own reply, got " + picks);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aPickCarriesOnWithTheReplysTurns(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkReply no = reply("no").then(List.of(BarkTurn.of(stage.b, line("Pity"))));
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), no)).then(stage.a, line("Anyway")).build());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            scene.onPick(picks::add);
            long[] pickedAt = {-1};
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                result[0] = stage.pick(stage.p1, 1);
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "p1's pick of \"no\" is accepted, got " + result[0]);
                ShowRepliesPayload set = stage.replies(stage.p1);
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(set, 1))),
                            "the set closes with reply 1 picked, got " + stage.transport.closes(reader));
                    helper.assertTrue(stage.sent(reader, "close 1").equals(List.of(pickedAt[0])), "on the tick of the pick, " + pickedAt[0]
                            + ", got " + stage.sent(reader, "close 1"));
                }
                helper.assertTrue(stage.sent(stage.p1, "show Pity").equals(List.of(pickedAt[0])), "B's line from the reply is sent that tick, "
                        + pickedAt[0] + ", got " + stage.sent(stage.p1, "show Pity"));
                List<String> got = stage.transport.got(stage.p1);
                helper.assertTrue(got.indexOf("close 1") < got.indexOf("show Pity"), "after the close, got " + got);
                long anyway = stage.typingEnd("Pity") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p1, "show Anyway").equals(List.of(anyway)), "A's turn after the step comes a beat after B "
                        + "finishes typing, on tick " + anyway + ", got " + stage.sent(stage.p1, "show Anyway"));
                helper.assertTrue(picks.equals(List.of(BarkPick.of("ask", no, stage.p1, null, BarkSpeaker.of(stage.a)))),
                        "onPick got the step, the reply and p1, no source, as a scene built in Java has no id, and A, whom the replies "
                        + "hung under, got " + picks);
                helper.assertTrue(picks.getFirst().player() == stage.p1, "the very player who picked");
                helper.assertTrue(scene.waitingAt().isEmpty(), "and the scene waits no more, got " + scene.waitingAt());
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void turnsAddedInAPickCallbackPlayFirst(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkReply no = reply("no").then(List.of(BarkTurn.of(stage.b, line("Pity"))));
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), no)).build());
            boolean[] continued = {false};
            scene.onPick(pick -> continued[0] = scene.continueFrom("ask", List.of(BarkTurn.of(stage.a, line("Heh")))));
            long[] pickedAt = {-1};
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                result[0] = stage.pick(stage.p1, 1);
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "the pick is accepted, got " + result[0]);
                helper.assertTrue(continued[0], "the continue in the pick callback returns true");
                helper.assertTrue(stage.sent(stage.p1, "show Heh").equals(List.of(pickedAt[0])), "A's \"Heh\" from the callback is sent at once, "
                        + "on tick " + pickedAt[0] + ", got " + stage.sent(stage.p1, "show Heh"));
                long pity = stage.typingEnd("Heh") + BarkTiming.BEAT_TICKS;
                helper.assertTrue(stage.sent(stage.p1, "show Pity").equals(List.of(pity)), "the reply's own turn comes after it, on tick " + pity
                        + ", got " + stage.sent(stage.p1, "show Pity"));
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 1))),
                        "and the pick stands: the close says reply 1, got " + stage.transport.closes(stage.p1));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aReplyForOnePlayerIsTheirsAlone(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("mine").by(stage.p1), reply("open"))).then(stage.b, line("Right")).build());
            PickResult[] results = new PickResult[2];
            stage.once(() -> stage.shownFor(3), () -> {
                results[0] = stage.pick(stage.p2, 0);
                results[1] = stage.pick(stage.p1, 0);
            });
            stage.checkLater(100, () -> {
                List<Boolean> p1Mine = stage.replies(stage.p1).replies().stream().map(ShowRepliesPayload.ReplyEntry::mine).toList();
                List<Boolean> p2Mine = stage.replies(stage.p2).replies().stream().map(ShowRepliesPayload.ReplyEntry::mine).toList();
                helper.assertTrue(p1Mine.equals(List.of(true, true)), "both replies are p1's to pick, got " + p1Mine);
                helper.assertTrue(p2Mine.equals(List.of(false, true)), "only the open one is p2's, got " + p2Mine);
                helper.assertTrue(results[0] == PickResult.REFUSED, "p2's pick of p1's reply is refused, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.ACCEPTED, "p1's is accepted, got " + results[1]);
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                            "the set closes once, with p1's reply picked, got " + stage.transport.closes(reader));
                }
            });
        });
    }

    /** Review Focus 1: two picks of one set on one tick. The first counts, the scene carries on once, and both see it. */
    @GameTest(maxTicks = 300)
    public void aSecondPickOfTheSameSetIsRefusedEvenOnTheSameTick(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), reply("no"))).then(stage.b, line("Right")).build());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            scene.onPick(picks::add);
            PickResult[] results = new PickResult[2];
            long[] pickedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                pickedAt[0] = stage.now();
                results[0] = stage.pick(stage.p1, 0);
                results[1] = stage.pick(stage.p2, 1);
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(results[0] == PickResult.ACCEPTED, "the first pick is accepted, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.CLOSED, "the second, on the same tick, finds the set closed, got " + results[1]);
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                            "each reader sees reply 0 picked, once, got " + stage.transport.closes(reader));
                    helper.assertTrue(stage.sent(reader, "show Right").equals(List.of(pickedAt[0])), "the turn after the step plays once, "
                            + "on tick " + pickedAt[0] + ", got " + stage.sent(reader, "show Right"));
                }
                helper.assertTrue(picks.size() == 1 && picks.getFirst().player() == stage.p1, "onPick heard p1's pick alone, got " + picks);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aPickFromOutOfReachIsRefused(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.b, line("Right")).build());
            PickResult[] results = new PickResult[2];
            stage.once(() -> stage.shownFor(3), () -> {
                // A mock player is in creative, whose reach of 5 blocks with the slack of 3 ends 8 blocks from A's box: 10 blocks
                // from A is past it, and well within the line's range.
                stage.moveTo(stage.p1, 11, 1);
                results[0] = stage.pick(stage.p1, 0);
            });
            stage.once(() -> stage.shownFor(6), () -> {
                helper.assertTrue(stage.transport.closes(stage.p2).isEmpty() && scene.waitingAt().equals(Optional.of("ask")),
                        "the refused pick leaves the set open, got " + stage.transport.closes(stage.p2) + " at " + scene.waitingAt());
                results[1] = stage.pick(stage.p2, 0);
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(results[0] == PickResult.REFUSED, "p1's pick from 10 blocks away is refused, got " + results[0]);
                helper.assertTrue(results[1] == PickResult.ACCEPTED, "p2's, within reach, is accepted, got " + results[1]);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                        "p1 sees the set close with p2's pick, got " + stage.transport.closes(stage.p1));
            });
        });
    }

    /**
     * A modified client may send any set and index: a set no open one has finds it closed, an index no reply has is refused,
     * and so is a pick by someone the set wasn't shown. None of them throws or closes the set.
     */
    @GameTest(maxTicks = 200)
    public void aForgedPickPicksNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer outsider = stage.player(2, 2);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), reply("no"))).to(List.of(stage.p1, stage.p2)).build());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            scene.onPick(picks::add);
            List<PickResult> noSet = new ArrayList<>();
            List<PickResult> noReply = new ArrayList<>();
            PickResult[] notShown = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                int set = stage.replies(stage.p1).setId();
                for (int other : List.of(set + 1, set - 1, -1, Integer.MIN_VALUE, Integer.MAX_VALUE)) {
                    noSet.add(stage.engine.pickReply(stage.p1, other, 0, false));
                }
                for (int index : List.of(-1, 2, Integer.MIN_VALUE, Integer.MAX_VALUE)) {
                    noReply.add(stage.engine.pickReply(stage.p1, set, index, false));
                }
                notShown[0] = stage.engine.pickReply(outsider, set, 0, false);
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(noSet.equals(List.of(PickResult.CLOSED, PickResult.CLOSED, PickResult.CLOSED, PickResult.CLOSED,
                        PickResult.CLOSED)), "a pick naming no open set finds it closed, got " + noSet);
                helper.assertTrue(noReply.equals(List.of(PickResult.REFUSED, PickResult.REFUSED, PickResult.REFUSED, PickResult.REFUSED)),
                        "one naming no reply of the set is refused, got " + noReply);
                helper.assertTrue(stage.transport.replies(outsider).isEmpty(), "the player outside the audience isn't shown the set, got "
                        + stage.transport.got(outsider));
                helper.assertTrue(notShown[0] == PickResult.REFUSED, "and their pick is refused, though within reach, got " + notShown[0]);
                helper.assertTrue(picks.isEmpty() && stage.transport.closes(stage.p1).isEmpty(), "nothing was picked, got " + picks + " and "
                        + stage.transport.closes(stage.p1));
                helper.assertTrue(scene.waitingAt().equals(Optional.of("ask")), "the scene still waits at ask, got " + scene.waitingAt());
            });
        });
    }

    /**
     * Ruling R17 and a dead player: a spectator, whose hit spectates, and a dead player, whose chat stays open on the death
     * screen, pick nothing, by a hit or a chat click, though each was shown the set and is within reach.
     */
    @GameTest(maxTicks = 200)
    public void spectatorsAndTheDeadNeverPick(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer watching = stage.transport.spectator(helper, 2, 2, 2, BarksProtocol.CURRENT, true);
            ServerPlayer watchingInChat = stage.transport.spectator(helper, 2, 2, 3, BarksProtocol.NONE, false);
            ServerPlayer dying = stage.player(0, 2);
            ServerPlayer dyingInChat = stage.transport.player(helper, 0, 2, 3, BarksProtocol.NONE, false);
            helper.assertTrue(watching.isSpectator() && watchingInChat.isSpectator(), "the two watching spectate");
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.b, line("Right")).build());
            List<PickResult> refused = new ArrayList<>();
            stage.once(() -> stage.shownFor(3), () -> {
                dying.setHealth(0);
                dyingInChat.setHealth(0);
                int set = stage.replies(stage.p1).setId();
                refused.add(stage.engine.pickReply(watching, set, 0, false));
                refused.add(stage.engine.pickReply(watchingInChat, set, 0, true));
                refused.add(stage.engine.pickReply(dying, set, 0, false));
                refused.add(stage.engine.pickReply(dyingInChat, set, 0, true));
            });
            PickResult[] alive = {null};
            stage.once(() -> stage.shownFor(6), () -> {
                helper.assertTrue(stage.transport.closes(stage.p1).isEmpty() && scene.waitingAt().equals(Optional.of("ask")),
                        "the refused picks leave the set open, got " + stage.transport.closes(stage.p1) + " at " + scene.waitingAt());
                alive[0] = stage.pick(stage.p2, 0);
            });
            stage.checkLater(100, () -> {
                for (ServerPlayer reader : List.of(watching, dying)) {
                    helper.assertTrue(stage.transport.replies(reader).size() == 1, "each was shown the set under the bubble, got "
                            + stage.transport.got(reader));
                }
                for (ServerPlayer reader : List.of(watchingInChat, dyingInChat)) {
                    helper.assertTrue(stage.transport.chats(reader).stream().anyMatch(chat -> chat.getString().equals("[yes]")),
                            "each was shown the set in chat, got " + stage.transport.chats(reader));
                }
                helper.assertTrue(refused.equals(List.of(PickResult.REFUSED, PickResult.REFUSED, PickResult.REFUSED, PickResult.REFUSED)),
                        "a spectator's hit and click and a dead player's are refused, got " + refused);
                helper.assertTrue(alive[0] == PickResult.ACCEPTED, "a living player's pick is accepted afterwards, got " + alive[0]);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                        "the set closes once, with p2's pick, got " + stage.transport.closes(stage.p1));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aTimeoutClosesTheRepliesUnpicked(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes")), 40).then(stage.b, line("Guess not")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            List<String> timedOut = new CopyOnWriteArrayList<>();
            long[] timedOutAt = {-1};
            scene.onTimeout(step -> {
                timedOut.add(step);
                timedOutAt[0] = stage.now();
            });
            stage.checkLater(200, () -> {
                long at = reachedAt[0] + 40;
                helper.assertTrue(reachedAt[0] >= 0, "the step was reached");
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), -1))),
                        "the set closes unpicked, got " + stage.transport.closes(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "close -1").equals(List.of(at)), "40 ticks after the step is reached, on tick " + at
                        + ", got " + stage.sent(stage.p1, "close -1"));
                helper.assertTrue(timedOut.equals(List.of("ask")) && timedOutAt[0] == at, "onTimeout got ask on tick " + at + ", got "
                        + timedOut + " on " + timedOutAt[0]);
                helper.assertTrue(stage.sent(stage.p1, "show Guess not").equals(List.of(at)), "and the next turn starts then, got "
                        + stage.sent(stage.p1, "show Guess not"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** Review Focus 2: a pick that arrives the tick after the time limit ran out picks nothing, and the scene is untouched. */
    @GameTest(maxTicks = 300)
    public void aPickAfterTheTimeLimitPicksNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes")), 40).then(stage.b, line("Guess not")).build());
            long[] reachedAt = {-1};
            scene.onWaiting(step -> reachedAt[0] = stage.now());
            List<BarkPick> picks = new CopyOnWriteArrayList<>();
            scene.onPick(picks::add);
            PickResult[] result = {null};
            List<List<String>> around = new ArrayList<>();
            stage.once(() -> reachedAt[0] >= 0 && stage.now() == reachedAt[0] + 41, () -> {
                around.add(List.copyOf(stage.transport.got(stage.p1)));
                result[0] = stage.pick(stage.p1, 0);
                around.add(List.copyOf(stage.transport.got(stage.p1)));
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(result[0] == PickResult.CLOSED, "the late pick finds the set closed, got " + result[0]);
                helper.assertTrue(around.size() == 2 && around.get(0).equals(around.get(1)), "and nothing is sent for it, got " + around);
                helper.assertTrue(picks.isEmpty(), "onPick heard nothing, got " + picks);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), -1))),
                        "the set closed once, unpicked, got " + stage.transport.closes(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "show Guess not").equals(List.of(reachedAt[0] + 40)),
                        "the scene carried on as the time limit ran out, once, got " + stage.sent(stage.p1, "show Guess not"));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aContinueClosesTheRepliesUnpicked(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.b, line("Right")).build());
            boolean[] continued = {false};
            long[] continuedAt = {-1};
            PickResult[] after = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                continuedAt[0] = stage.now();
                continued[0] = scene.continueFrom("ask");
            });
            stage.once(() -> stage.shownFor(5), () -> after[0] = stage.pick(stage.p1, 0));
            stage.checkLater(100, () -> {
                helper.assertTrue(continued[0], "the continue is taken");
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), -1))),
                        "the set closes unpicked, got " + stage.transport.closes(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "close -1").equals(List.of(continuedAt[0])), "as the scene is continued, on tick "
                        + continuedAt[0] + ", got " + stage.sent(stage.p1, "close -1"));
                helper.assertTrue(stage.sent(stage.p1, "show Right").equals(List.of(continuedAt[0])), "and carries on then, got "
                        + stage.sent(stage.p1, "show Right"));
                helper.assertTrue(after[0] == PickResult.CLOSED, "a pick afterwards finds it closed, got " + after[0]);
            });
        });
    }

    /**
     * The scene's handle and Barks.stop on a speaker each close the replies as the scene ends, and an interruption that ends
     * the scene closes them as it triggers, before the scene ends after its reaction.
     */
    @GameTest(maxTicks = 300)
    public void stoppingTheSceneClosesTheReplies(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            Entity c = stage.villager(5, 1);
            BarkReplies replies = BarkReplies.of(reply("yes"));
            BarkSceneHandle cancelled = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?")).waitHere("ask", replies)
                    .then(stage.a, line("Never mind")).build());
            BarkSceneHandle stopped = stage.engine.play(BarkScene.builder().then(stage.b, line("Hm?")).waitHere("ask", replies)
                    .then(stage.b, line("Never mind")).build());
            BarkSceneHandle interrupted = stage.engine.play(BarkScene.builder().then(c, line("Eh?")).waitHere("ask", replies)
                    .then(c, line("Never mind")).build());
            Map<Integer, Long> endedAt = new ConcurrentHashMap<>();
            cancelled.onFinish(outcome -> endedAt.put(stage.a.getId(), stage.now()));
            stopped.onFinish(outcome -> endedAt.put(stage.b.getId(), stage.now()));
            interrupted.onFinish(outcome -> endedAt.put(c.getId(), stage.now()));
            long[] stoppedAt = {-1};
            stage.once(() -> stage.transport.replies(stage.p1).size() == 3 && stage.shownFor(3), () -> {
                stoppedAt[0] = stage.now();
                cancelled.cancel();
                stage.engine.stop(stage.b);
                interrupted.interrupt(BarkInterruption.keepGoing().thenSay(line("Bye")).thenEnd());
            });
            stage.checkLater(200, () -> {
                helper.assertTrue(stoppedAt[0] >= 0, "the three sets of replies showed, got " + stage.transport.got(stage.p1));
                assertOutcome(helper, cancelled, BarkOutcome.CANCELLED, "the cancelled scene");
                assertOutcome(helper, stopped, BarkOutcome.CANCELLED, "the scene whose speaker was stopped");
                assertOutcome(helper, interrupted, BarkOutcome.INTERRUPTED, "the scene interrupted to an end");
                List<CloseRepliesPayload> closes = stage.transport.closes(stage.p1);
                List<Long> closedAt = stage.sent(stage.p1, "close -1");
                helper.assertTrue(closes.size() == 3 && closedAt.size() == 3, "each set closes once, unpicked, got " + closes);
                for (Entity speaker : List.of(stage.a, stage.b, c)) {
                    ShowRepliesPayload set = stage.repliesUnder(stage.p1, speaker);
                    int at = closes.indexOf(stage.closed(set, -1));
                    helper.assertTrue(at >= 0, "the set under " + speaker + " closes unpicked, got " + closes);
                    helper.assertTrue(closedAt.get(at) == stoppedAt[0], "on the tick of the stop, " + stoppedAt[0] + ", got " + closedAt.get(at));
                }
                for (Entity speaker : List.of(stage.a, stage.b)) {
                    helper.assertTrue(endedAt.get(speaker.getId()) == stoppedAt[0], "as the scene of " + speaker + " ends, got "
                            + endedAt.get(speaker.getId()));
                }
                helper.assertTrue(endedAt.get(c.getId()) > stoppedAt[0], "the interrupted scene ends after its reaction, not at once");
                helper.assertTrue(stage.sent(stage.p1, "show Never mind").isEmpty(), "and nothing after the steps plays");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void latePlayersGetTheQuestionAndTheReplies(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?")).waitHere("ask", BarkReplies.of(reply("yes")))
                    .then(stage.b, line("Right")).build());
            ServerPlayer[] p3 = {null};
            long[] joinedAt = {-1};
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(5), () -> {
                joinedAt[0] = stage.now();
                p3[0] = stage.player(2, 2);
            });
            stage.once(() -> p3[0] != null && stage.now() >= joinedAt[0] + 3, () -> result[0] = stage.pick(p3[0], 0));
            stage.checkLater(100, () -> {
                helper.assertTrue(p3[0] != null, "p3 joined");
                List<String> got = stage.transport.got(p3[0]);
                helper.assertTrue(got.size() >= 2 && got.subList(0, 2).equals(List.of("show Well?", "replies yes")),
                        "p3 is sent A's line, then the replies, got " + got);
                for (String what : List.of("show Well?", "replies yes")) {
                    long at = stage.sent(p3[0], what).getFirst();
                    helper.assertTrue(at >= joinedAt[0] && at <= joinedAt[0] + 1, what + " within a tick of joining on " + joinedAt[0]
                            + ", got " + at);
                }
                ShowBarkPayload late = stage.show(p3[0], "Well?");
                helper.assertTrue(late.thinkingTicks() == 0 && late.typingTicks() == 0, "the line shows at once, with thinking and typing 0, got "
                        + late.thinkingTicks() + " and " + late.typingTicks());
                helper.assertTrue(late.lineId() == stage.show(stage.p1, "Well?").lineId(), "as the very line the others saw");
                ShowRepliesPayload set = stage.replies(p3[0]);
                helper.assertTrue(set.setId() == stage.replies(stage.p1).setId() && set.askingLineId() == late.lineId(),
                        "and the set the others were shown, asked by that line, got " + set);
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "p3 may pick it, got " + result[0]);
                helper.assertTrue(stage.transport.closes(p3[0]).equals(List.of(stage.closed(set, 0))), "and is sent its close, got "
                        + stage.transport.closes(p3[0]));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void repliesHangUnderTheirSpeaker(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes")).under(stage.b)).then(stage.a, line("Right")).build());
            long[] endedAt = {-1};
            scene.onFinish(outcome -> endedAt[0] = stage.now());
            PickResult[] result = {null};
            boolean[] held = {false};
            stage.once(() -> stage.shownFor(3), () -> stage.engine.say(stage.b, line("Hi")));
            stage.once(() -> stage.shownFor(10), () -> {
                held[0] = stage.sent(stage.p1, "show Hi").isEmpty() && stage.engine.sceneOf(BarkSpeaker.of(stage.b)).isPresent();
                result[0] = stage.pick(stage.p1, 0);
            });
            stage.checkLater(250, () -> {
                ShowRepliesPayload set = stage.replies(stage.p1);
                helper.assertTrue(set.entityId() == stage.b.getId(), "the replies hang under B, got entity " + set.entityId());
                helper.assertTrue(set.askingLineId() == -1, "with no asking line, as B has none, got " + set.askingLineId());
                helper.assertTrue(held[0], "B is held by the scene while its replies show: its own line waits");
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "a pick within reach of B is accepted, got " + result[0]);
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
                List<Long> hi = stage.sent(stage.p1, "show Hi");
                helper.assertTrue(hi.size() == 1 && hi.getFirst() >= endedAt[0], "B's own line plays once the scene ends, on " + endedAt[0]
                        + ", got " + hi);
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void anInterruptionAtARepliesStepLeavesThemShowing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.a, line("Right")).build());
            long[] interruptedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                interruptedAt[0] = stage.now();
                scene.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(stage.b), line("!")));
            });
            int[] closesBefore = {-1};
            long[] pickedAt = {-1};
            PickResult[] result = {null};
            stage.once(() -> !stage.sent(stage.p1, "show !").isEmpty() && stage.now() >= stage.turnEnd("!") + 3, () -> {
                closesBefore[0] = stage.transport.closes(stage.p1).size();
                pickedAt[0] = stage.now();
                result[0] = stage.pick(stage.p1, 0);
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent(stage.p1, "show !").equals(List.of(interruptedAt[0])), "B's \"!\" is sent as the scene is "
                        + "interrupted, on tick " + interruptedAt[0] + ", got " + stage.sent(stage.p1, "show !"));
                helper.assertTrue(closesBefore[0] == 0, "no close was sent while it played, got " + closesBefore[0]);
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "a pick afterwards is still accepted, got " + result[0]);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                        "and closes the set, got " + stage.transport.closes(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "show Right").equals(List.of(pickedAt[0])), "the scene carries on then, got "
                        + stage.sent(stage.p1, "show Right"));
            });
        });
    }

    /**
     * An interruption that ends the scene closes its replies unpicked as it triggers, not as its reaction ends: the replies
     * don't stay drawn and lit while the scene can no longer take a pick.
     */
    @GameTest(maxTicks = 300)
    public void anInterruptionThatEndsTheSceneClosesTheRepliesAsItTriggers(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.a, line("Right")).build());
            long[] endedAt = {-1};
            scene.onFinish(outcome -> endedAt[0] = stage.now());
            long[] interruptedAt = {-1};
            stage.once(() -> stage.shownFor(3), () -> {
                interruptedAt[0] = stage.now();
                scene.interrupt(BarkInterruption.keepGoing().thenSay(BarkSpeaker.of(stage.b), line("!")).thenEnd());
            });
            PickResult[] during = {null};
            stage.once(() -> interruptedAt[0] >= 0 && stage.now() == interruptedAt[0] + 2, () -> during[0] = stage.pick(stage.p1, 0));
            stage.checkLater(250, () -> {
                helper.assertTrue(stage.sent(stage.p1, "show !").equals(List.of(interruptedAt[0])), "B's \"!\" is sent as the scene is "
                        + "interrupted, on tick " + interruptedAt[0] + ", got " + stage.sent(stage.p1, "show !"));
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    helper.assertTrue(stage.transport.closes(reader).equals(List.of(stage.closed(stage.replies(stage.p1), -1))),
                            "the replies close once, unpicked, got " + stage.transport.closes(reader));
                    helper.assertTrue(stage.sent(reader, "close -1").equals(List.of(interruptedAt[0])), "on the tick of the interruption, "
                            + interruptedAt[0] + ", got " + stage.sent(reader, "close -1"));
                }
                assertOutcome(helper, scene, BarkOutcome.INTERRUPTED, "the scene");
                helper.assertTrue(endedAt[0] == stage.turnEnd("!") && endedAt[0] > interruptedAt[0], "it ends later, as B's reaction "
                        + "ends on tick " + stage.turnEnd("!") + ", got " + endedAt[0]);
                helper.assertTrue(during[0] == PickResult.CLOSED, "a pick while the reaction plays finds the replies closed, got " + during[0]);
                helper.assertTrue(stage.sent(stage.p1, "show Right").isEmpty(), "and nothing after the step plays");
            });
        });
    }

    /** A reply's values are looked up for each reader as a line's are, mod values included, and travel as a line's do. */
    @GameTest(maxTicks = 200)
    public void repliesShowEachReaderTheirOwnValues(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String tags = "<player> is level <value:barks_test:reader_level>";
            stage.p1.experienceLevel = 3;
            stage.p2.experienceLevel = 7;
            stage.engine.play(BarkScene.builder().then(stage.a, line(tags))
                    .waitHere("ask", BarkReplies.of(BarkReply.of("me", Component.literal(tags)), reply("plain"))).build());
            stage.checkLater(100, () -> {
                for (ServerPlayer reader : List.of(stage.p1, stage.p2)) {
                    List<ShowRepliesPayload.ReplyEntry> entries = stage.replies(reader).replies();
                    ReaderValues values = entries.getFirst().values();
                    helper.assertTrue(values.values().get(new ValueRef.Player())
                                    .equals(new Resolved.Of(BarkValue.text(Component.literal(reader.getGameProfile().name())))),
                            "the reply carries the reader's own name, got " + values);
                    helper.assertTrue(values.values().get(new ValueRef.Mod("barks_test:reader_level"))
                                    .equals(new Resolved.Of(BarkValue.number(reader.experienceLevel))),
                            "and the mod's value for them, level " + reader.experienceLevel + ", got " + values);
                    ReaderValues line = stage.show(reader, tags).values();
                    helper.assertTrue(values.equals(line), "the very values the asking line gave them, got " + values + " and " + line);
                    helper.assertTrue(Arrays.equals(encoded(helper, values), encoded(helper, line)), "written as the line's are");
                    helper.assertTrue(entries.get(1).values().isEmpty(), "a reply without tags has no values, got " + entries.get(1));
                }
                helper.assertTrue(!stage.replies(stage.p1).replies().getFirst().values().equals(stage.replies(stage.p2).replies().getFirst().values()),
                        "no reader is sent another's values");
            });
        });
    }

    /**
     * A reply's markup value reaches each reader in their own form, as a line's does: protocol 8 is sent the markup value,
     * protocol 7 a text value of its words, and a player without Barks the chat reply its tags make.
     */
    @GameTest(maxTicks = 200)
    public void aReplysMarkupValueReachesEachReaderInItsOwnForm(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer seven = stage.transport.player(helper, 2, 2, 3, BarksProtocol.SEVENTH, true);
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(BarkReply.of("grade", Component.literal("<value:barks_test:grade>")))).build());
            stage.checkLater(100, () -> {
                ValueRef grade = new ValueRef.Mod("barks_test:grade");
                Resolved markup = stage.replies(stage.p1).replies().getFirst().values().values().get(grade);
                helper.assertTrue(markup.equals(new Resolved.Of(BarkValue.markup(Component.literal(BarksTestContent.GRADE)))),
                        "protocol 8 is sent the markup value, got " + markup);
                Resolved words = stage.replies(seven).replies().getFirst().values().values().get(grade);
                helper.assertTrue(words instanceof Resolved.Of(BarkValue.Text(Component text)) && text.getString().equals("S+"),
                        "protocol 7 is sent a text value of its words, got " + words);
                Component reply = replyParts(chatReplies(helper, stage, p0)).getFirst().getSiblings().getFirst();
                Component tags = ChatFallback.line(Component.empty(), Component.literal(BarksTestContent.GRADE));
                helper.assertTrue(reply.equals(tags), "the chat reply is the one the tags make, " + tags + ", got " + reply);
            });
        });
    }

    /**
     * A reader on protocol 7 who comes late to replies is shown the asking line whole at once, and a markup value in it reaches
     * them as a text value of its words, written as kind 0, never as kind 8, which their Barks would show as {@code ?}.
     */
    @GameTest(maxTicks = 200)
    public void aLateProtocol7ReaderGetsTheAskingLinesMarkupAsText(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            String ask = "Your grade: <value:barks_test:grade>";
            stage.engine.play(BarkScene.builder().then(stage.a, line(ask)).waitHere("ask", BarkReplies.of(reply("yes"))).build());
            ServerPlayer[] seven = {null};
            stage.once(() -> stage.shownFor(5), () -> seven[0] = stage.transport.player(helper, 2, 2, 2, BarksProtocol.SEVENTH, true));
            stage.checkLater(100, () -> {
                helper.assertTrue(seven[0] != null, "the protocol 7 reader came");
                ShowBarkPayload late = stage.show(seven[0], ask);
                helper.assertTrue(late.thinkingTicks() == 0 && late.typingTicks() == 0, "the line is shown late, whole at once, got "
                        + late.thinkingTicks() + " and " + late.typingTicks());
                ValueRef grade = new ValueRef.Mod("barks_test:grade");
                Resolved words = late.values().values().get(grade);
                helper.assertTrue(words instanceof Resolved.Of(BarkValue.Text(Component text)) && text.getString().equals("S+"),
                        "a text value of the words, got " + words);
                RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
                ValueField.write(buf, late.values());
                helper.assertTrue(buf.readVarInt() == 1, "one value");
                buf.readUtf();
                helper.assertTrue(buf.readVarInt() == 0, "written as kind 0, text, never 8");
            });
        });
    }

    /** A reader's values, as the payloads write them. */
    private static byte[] encoded(GameTestHelper helper, ReaderValues values) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ValueField.write(buf, values);
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    @GameTest(maxTicks = 300)
    public void aPickNeverHurtsAnything(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.a, line("Right"))
                    .interruption(BarkInterruption.cutOff().thenSay(line("Ow!"))).interruptWhenHurt().build());
            float[] health = {-1, -1};
            PickResult[] result = {null};
            stage.once(() -> stage.shownFor(3), () -> {
                health[0] = ((LivingEntity) stage.a).getHealth();
                result[0] = stage.pick(stage.p1, 0);
                health[1] = ((LivingEntity) stage.a).getHealth();
            });
            stage.checkLater(250, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "the pick is accepted, got " + result[0]);
                helper.assertTrue(health[0] > 0 && health[0] == health[1] && ((LivingEntity) stage.a).getHealth() == health[0],
                        "A's health is unchanged, got " + health[0] + ", " + health[1] + " and " + ((LivingEntity) stage.a).getHealth());
                helper.assertTrue(stage.sent(stage.p1, "show Ow!").isEmpty() && stage.transport.pauses(stage.p1).isEmpty(),
                        "the scene, interrupted when hurt, isn't interrupted, got " + stage.transport.got(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "show Right").size() == 1, "it carries on with the pick, got " + stage.transport.got(stage.p1));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /** A 0.10-style scene, with a plain waiting step, sends a reader on protocol 6 just what it sent in 0.10.0. */
    @GameTest(maxTicks = 300)
    public void scenesWithoutRepliesSendWhatTheyDid(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer older = stage.transport.player(helper, 2, 2, 2, BarksProtocol.FIFTH, true);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Hello")).waitHere("reply", 20)
                    .then(stage.b, line("Bye")).build());
            stage.checkLater(250, () -> {
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
                stage.transport.expect(helper, stage.p1, List.of("show Hello", "show Bye"), "the protocol 6 reader gets the two lines alone");
                stage.transport.expect(helper, older, List.of("show Hello", "show Bye"), "as the protocol 5 reader does");
                helper.assertTrue(stage.transport.shows(stage.p1).equals(stage.transport.shows(older)),
                        "with the protocol 5 reader's very payloads, got " + stage.transport.shows(stage.p1));
                for (ShowBarkPayload show : stage.transport.shows(stage.p1)) {
                    RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
                    ShowBarkPayload.STREAM_CODEC.encode(buf, show);
                    byte[] bytes = new byte[buf.readableBytes()];
                    buf.getBytes(buf.readerIndex(), bytes);
                    helper.assertTrue(Arrays.equals(bytes, BarksScenesTests.as0100(helper, show)),
                            "\"" + show.text().getString() + "\" has the bytes 0.10.0 sent");
                }
            });
        });
    }

    // ---- Replies in chat (Task 4) ----

    /** The message of replies a player was sent in chat: the one with "[" parts. */
    private static Component chatReplies(GameTestHelper helper, Stage stage, ServerPlayer player) {
        List<Component> found = stage.transport.chats(player).stream().filter(chat -> chat.getString().contains("[")).toList();
        helper.assertTrue(found.size() == 1, "the player was sent one message of replies, got " + stage.transport.chats(player));
        return found.getFirst();
    }

    /** The "[text]" parts of a message of chat replies, in order. */
    private static List<Component> replyParts(Component message) {
        return message.getSiblings().stream().filter(part -> part.getString().startsWith("[")).toList();
    }

    private static String clickOf(Component part) {
        return part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand run ? run.command() : null;
    }

    /** The set id a chat reply's click names. */
    private static int setIdOf(Component part) {
        return Integer.parseInt(clickOf(part).split(" ")[2]);
    }

    @GameTest(maxTicks = 200)
    public void playersWithoutRepliesGetThemInChat(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p5 = stage.transport.player(helper, 2, 2, 2, BarksProtocol.FIFTH, true);
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), reply("no"), reply("maybe"))).build());
            stage.checkLater(100, () -> {
                int set = stage.replies(stage.p1).setId();
                for (ServerPlayer reader : List.of(p5, p0)) {
                    Component message = chatReplies(helper, stage, reader);
                    helper.assertTrue(message.getString().equals("[yes] [no] [maybe]"), "the replies in order, got " + message.getString());
                    List<Component> parts = replyParts(message);
                    helper.assertTrue(parts.size() == 3, "three parts, got " + parts.size());
                    for (int i = 0; i < 3; i++) {
                        helper.assertTrue(("/bark reply " + set + " " + i).equals(clickOf(parts.get(i))),
                                "part " + i + " runs /bark reply " + set + " " + i + ", got " + clickOf(parts.get(i)));
                        helper.assertTrue(parts.get(i).getStyle().getHoverEvent() instanceof HoverEvent.ShowText hover
                                && hover.value().getString().equals("Click to answer"), "and says Click to answer, got "
                                + parts.get(i).getStyle().getHoverEvent());
                        helper.assertTrue(TextColor.fromLegacyFormat(ChatFormatting.AQUA).equals(parts.get(i).getStyle().getColor()),
                                "in aqua, got " + parts.get(i).getStyle().getColor());
                    }
                }
                helper.assertTrue(stage.transport.chats(stage.p1).isEmpty(), "p1 gets no chat, got " + stage.transport.chats(stage.p1));
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void someoneElsesReplyIsntClickable(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("open"), reply("his").by(stage.p1))).build());
            stage.checkLater(100, () -> {
                List<Component> parts = replyParts(chatReplies(helper, stage, p0));
                helper.assertTrue(parts.size() == 2, "two parts, got " + parts.size());
                helper.assertTrue(clickOf(parts.get(0)) != null, "the open reply is clickable");
                helper.assertTrue(clickOf(parts.get(1)) == null, "p1's reply is not, got " + clickOf(parts.get(1)));
                helper.assertTrue(parts.get(1).getStyle().getHoverEvent() == null, "and has no hover text");
                helper.assertTrue(TextColor.fromLegacyFormat(ChatFormatting.GRAY).equals(parts.get(1).getStyle().getColor()),
                        "and is gray, got " + parts.get(1).getStyle().getColor());
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void aChatClickPicks(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"), reply("no"))).then(stage.b, line("Right")).build());
            PickResult[] result = {null};
            int[] set = {0};
            stage.once(() -> stage.transport.chats(p0).stream().anyMatch(chat -> chat.getString().contains("[")), () -> {
                set[0] = setIdOf(replyParts(chatReplies(helper, stage, p0)).getFirst());
                result[0] = stage.engine.pickReply(p0, set[0], 0, true);
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(result[0] == PickResult.ACCEPTED, "p0's click is accepted, got " + result[0]);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                        "p1 is sent the close with 0, got " + stage.transport.closes(stage.p1));
                helper.assertTrue(stage.sent(stage.p1, "show Right").size() == 1, "and the scene carries on, got " + stage.transport.got(stage.p1));
                assertOutcome(helper, scene, BarkOutcome.FINISHED, "the scene");
            });
        });
    }

    /**
     * A reader picks in the form they were shown the set: a reader under a bubble can't skip reach with a chat click, as a
     * modified 0.11 client could run {@code /bark reply} from across the range, and a chat reader can't send a hit.
     */
    @GameTest(maxTicks = 300)
    public void aReaderPicksOnlyAsTheyWereShown(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            BarkSceneHandle scene = stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(reply("yes"))).then(stage.b, line("Right")).build());
            PickResult[] results = new PickResult[3];
            stage.once(() -> stage.shownFor(3), () -> {
                int set = stage.replies(stage.p1).setId();
                // 10 blocks from A: past a creative player's reach with the slack, and well within the line's range.
                stage.moveTo(stage.p1, 11, 1);
                results[0] = stage.engine.pickReply(stage.p1, set, 0, true);
                results[1] = stage.engine.pickReply(p0, set, 0, false); // within reach of A
            });
            stage.once(() -> stage.shownFor(6), () -> {
                helper.assertTrue(stage.transport.closes(stage.p2).isEmpty() && scene.waitingAt().equals(Optional.of("ask")),
                        "the refused picks leave the set open, got " + stage.transport.closes(stage.p2) + " at " + scene.waitingAt());
                results[2] = stage.engine.pickReply(p0, stage.replies(stage.p1).setId(), 0, true);
            });
            stage.checkLater(100, () -> {
                helper.assertTrue(results[0] == PickResult.REFUSED, "p1's chat click on the set shown under the bubble is refused, got "
                        + results[0]);
                helper.assertTrue(results[1] == PickResult.REFUSED, "p0's hit on the set shown in chat is refused, got " + results[1]);
                helper.assertTrue(results[2] == PickResult.ACCEPTED, "p0's chat click is accepted, got " + results[2]);
                helper.assertTrue(stage.transport.closes(stage.p1).equals(List.of(stage.closed(stage.replies(stage.p1), 0))),
                        "p1 sees the set close with p0's pick, got " + stage.transport.closes(stage.p1));
            });
        });
    }

    /**
     * A reply with no value tags reaches a chat reader as the mod gave it, so a translatable one stays translatable and shows
     * in the reader's own language; a reply with value tags gets the reader's values written in.
     */
    @GameTest(maxTicks = 200)
    public void chatRepliesKeepTheReadersLanguage(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?"))
                    .waitHere("ask", BarkReplies.of(BarkReply.of("yes", Component.translatable("gui.yes")),
                            BarkReply.of("me", Component.literal("<player>")))).build());
            stage.checkLater(100, () -> {
                List<Component> parts = replyParts(chatReplies(helper, stage, p0));
                helper.assertTrue(parts.size() == 2, "two parts, got " + parts.size());
                helper.assertTrue(translates(parts.get(0), "gui.yes"), "the reply without tags is still the translatable gui.yes, got "
                        + parts.get(0));
                String name = p0.getGameProfile().name();
                helper.assertTrue(parts.get(1).getString().equals("[" + name + "]"), "the one with a tag shows p0's name, " + name + ", got "
                        + parts.get(1).getString());
            });
        });
    }

    /** Whether a component, or one inside it, translates this key. */
    private static boolean translates(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents translatable && translatable.getKey().equals(key)) {
            return true;
        }
        return component.getSiblings().stream().anyMatch(sibling -> translates(sibling, key));
    }

    @GameTest(maxTicks = 300)
    public void aClickAfterTheRepliesClosedSaysSo(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            ServerPlayer p0 = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false);
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?")).waitHere("ask", BarkReplies.of(reply("yes")), 40)
                    .then(stage.b, line("Guess not")).build());
            int[] set = {0};
            PickResult[] result = {null};
            List<Integer> before = new ArrayList<>();
            stage.once(() -> stage.transport.chats(p0).stream().anyMatch(chat -> chat.getString().contains("[")),
                    () -> set[0] = setIdOf(replyParts(chatReplies(helper, stage, p0)).getFirst()));
            stage.once(() -> stage.sent(stage.p1, "close -1").size() == 1, () -> {
                before.add(stage.transport.chats(p0).size());
                result[0] = stage.engine.pickReply(p0, set[0], 0, true);
            });
            stage.checkLater(150, () -> {
                helper.assertTrue(result[0] == PickResult.CLOSED, "the click after the timeout finds the set closed, got " + result[0]);
                helper.assertTrue(stage.transport.chats(p0).size() == before.getFirst(), "and the engine sends p0 nothing itself (the command says so)");
                helper.assertTrue(stage.sent(stage.p1, "close -1").size() == 1, "and nothing else changes, got " + stage.transport.got(stage.p1));
            });
        });
    }

    /** Review Focus 5: a chat click left over from an earlier engine names no live set. */
    @GameTest(maxTicks = 300)
    public void aStaleChatClickPicksNothing(GameTestHelper helper) {
        Stage first = new Stage(helper);
        first.run(() -> {
            Stage second = new Stage(helper);
            second.run(() -> {
                first.engine.play(BarkScene.builder().then(first.a, line("Well?")).waitHere("ask", BarkReplies.of(reply("yes"))).build());
                BarkSceneHandle live = second.engine.play(BarkScene.builder().then(second.b, line("Well?"))
                        .waitHere("ask", BarkReplies.of(reply("yes"))).build());
                PickResult[] result = {null};
                int[] ids = {0, 0};
                second.once(() -> second.shownFor(3) && first.shownFor(3), () -> {
                    ids[0] = first.replies(first.p1).setId();
                    ids[1] = second.replies(second.p1).setId();
                    result[0] = second.engine.pickReply(second.p1, ids[0], 0, true);
                });
                second.checkLater(100, () -> {
                    first.end();
                    helper.assertTrue(ids[0] != ids[1], "the engines' set ids differ, got " + ids[0] + " and " + ids[1]);
                    helper.assertTrue(result[0] == PickResult.CLOSED, "the stale click answers CLOSED, got " + result[0]);
                    helper.assertTrue(live.waitingAt().equals(Optional.of("ask")), "and the live set is still open, got " + live.waitingAt());
                    helper.assertTrue(second.transport.closes(second.p1).isEmpty(), "unclosed, got " + second.transport.closes(second.p1));
                });
            });
        });
    }

    @GameTest
    public void anyoneMayRunBarkReplyButNotTheRest(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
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
        try {
            CommandSourceStack source = player.createCommandSourceStack().withSource(capture);
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            try {
                dispatcher.execute("bark reply -7 0", source);
            } catch (CommandSyntaxException e) {
                throw new AssertionError("a non-op runs /bark reply: " + e.getMessage(), e);
            }
            helper.assertTrue(said.size() == 1 && said.getFirst().getString().equals("Those replies have closed.")
                            && TextColor.fromLegacyFormat(ChatFormatting.GRAY).equals(said.getFirst().getStyle().getColor()),
                    "a set that names nothing answers Those replies have closed., in gray, got " + said);
            for (String refused : List.of("bark say @s hi", "bark stop @s", "bark sayblock 0 0 0 hi", "bark stoppoint 0 0 0")) {
                try {
                    dispatcher.execute(refused, source);
                    helper.fail("a non-op ran /" + refused);
                } catch (CommandSyntaxException expected) {
                    // refused, as it should be
                }
            }
            helper.assertTrue(BarkCommand.answer(PickResult.ACCEPTED).isEmpty(), "an accepted pick says nothing");
            helper.assertTrue(BarkCommand.answer(PickResult.CLOSED).orElseThrow().getString().equals("Those replies have closed."), "CLOSED says so");
            Component refusedAnswer = BarkCommand.answer(PickResult.REFUSED).orElseThrow();
            helper.assertTrue(refusedAnswer.getString().equals("That reply isn't yours to pick.")
                    && TextColor.fromLegacyFormat(ChatFormatting.GRAY).equals(refusedAnswer.getStyle().getColor()), "REFUSED says so, in gray, got " + refusedAnswer);
        } finally {
            server.getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void latePlayersWithoutBarksGetTheQuestionInChat(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        stage.run(() -> {
            stage.engine.play(BarkScene.builder().then(stage.a, line("Well?")).waitHere("ask", BarkReplies.of(reply("yes"))).build());
            ServerPlayer[] p0 = {null};
            stage.once(() -> stage.shownFor(5), () -> p0[0] = stage.transport.player(helper, 2, 2, 3, BarksProtocol.NONE, false));
            stage.checkLater(100, () -> {
                List<String> chats = stage.transport.chats(p0[0]).stream().map(Component::getString).toList();
                helper.assertTrue(chats.size() == 2, "p0 is sent two chat messages, got " + chats);
                helper.assertTrue(chats.get(0).endsWith("Well?"), "A's line first, got " + chats);
                helper.assertTrue(chats.get(1).equals("[yes]"), "then the replies, got " + chats);
                helper.assertTrue(stage.transport.got(stage.p1).stream().noneMatch(what -> what.startsWith("chat ")), "p1 got no chat");
            });
        });
    }
}
