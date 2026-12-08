package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.aimAt;
import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.name;
import static net.slk.barks.test.ClientChecks.rules;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.Barks;
import net.slk.barks.api.client.BarkClientReplies;
import net.slk.barks.api.client.BarkShownReply;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.client.render.Placement;
import net.slk.barks.client.render.ReplyAim;
import net.slk.barks.client.render.ReplyLayout;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * 0.11.0's replies, for review by eye: a screenshot (in build/run/clientGameTest/screenshots) per check, of a villager, the
 * sensei, 3 blocks in front of a creative player, so its replies are within the player's reach. Every set of replies comes
 * from the server, through the real payloads: the dojo's conversation, then scenes that wait at a step with replies.
 *
 * <p>The dojo asks "Ready for your test?" and its three replies pop in, in a row under its bubble, at half strength
 * ({@code row}). The player turns to look at the middle one, which lights up, whole and ringed in gold ({@code lit}); at
 * half the bubble size it is still the one aimed at, and the aim no longer reaches as high ({@code half-size},
 * {@link #aimAtHalfSize}); and a click picks it: the server's close shades it, the asking bubble leaves and the next line
 * arrives ({@code picked}), while the villager, under the crosshair behind the reply, takes no damage. A pick whose answer
 * asks again leaves the sensei's bubbles standing where they were until the next set shows
 * ({@link #pickThenNextSetKeepsHeight}). Then, with no screenshot, the attack key held on a reply picks once and reaches
 * nothing behind it ({@link #holdingAttackOnAReplyPicksOnce}); one on a reply out of reach does nothing, and mines nothing
 * behind it ({@link #aReplyOutOfReachTakesTheHit}); a reply within reach takes it from a block it is drawn inside, whose
 * outline is hidden ({@link #replyInsideABlockIsPicked}), and, if the click picks it, from a mob in front of it
 * ({@link #replyBeatsAMobInFront}), while a mob in front of someone else's reply is hit
 * ({@link #aMobInFrontOfSomeoneElsesReplyIsHit}) and the reply's own speaker never is
 * ({@link #theSpeakerInFrontOfSomeoneElsesReplyIsNotHit}); on a server that forbids see-through, a wall
 * ({@link #hiddenReplyOnAForbiddingServer}), a fence post ({@link #aThinBlockHidesAReplyOnAForbiddingServer}) or the
 * speaker's own block ({@link #aBlockSpeakersOwnBlockHidesItsReplyOnAForbiddingServer}) in front of a reply hides it, so
 * the click goes to what is under the crosshair, as a mob in front of a wall that hides it
 * ({@link #aMobInFrontOfAWallThatHidesAReplyIsHit}), while a glass pane and a wall of barriers
 * ({@link #aBarrierHidesNoReplyOnAForbiddingServer}) hide none; standing under a speaker's bubbles, close enough that
 * its line and its reply fade out, the player aims at no reply and a click breaks the block above as usual, with Fade
 * Up Close off a reply that close is drawn whole and aimed at, and stepping back finds the stack as it was
 * ({@link #nearFade}); no reply is aimed at in the front view or by a spectator
 * ({@link #noAimInTheFrontViewOrForSpectators}). Someone else's replies never light up and can't be picked
 * ({@code others}); a picture in a reply not aimed at shows ({@link #aDimmedRepliesPictureShows}); in every style a
 * reply lights up and shades, pictured in the pixel style ({@code picked-pixel}); five replies wrap onto two rows
 * ({@code wrapped}), and they follow their speaker when it walks ({@link #aReplyFollowsAWalkingSpeaker}). With no
 * screenshot, {@link BarkClientReplies}, the client tests' helper, lists the test data pack's dojo's replies and picks
 * one by its id, with no aim ({@link #helper}). Last, the chat replies a player without Barks is sent ({@code chat}).
 * Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksRepliesCheck implements FabricClientGameTest {
    private static final String ASK = "Ready for your test?";
    private static final String EXPLAIN = "Three strikes. No blocking.";
    private static final List<String> DOJO = List.of("I'm ready.", "What's the test?", "Not yet.");
    /** The ids of the dojo's replies, as the file names them. */
    private static final List<String> IDS = List.of("ready", "explain", "not_yet");
    /** The z of the wall of dirt behind the villager, which some checks put up. */
    private static final int WALL_Z = 4;
    /** The z of a wall of dirt between the player, where the checks start, and the villager. */
    private static final int FRONT_Z = 2;
    /**
     * How far up a reply's box the player aims from the hole in front of the villager ({@link #intoTheHole}): near its
     * bottom edge, so the line of sight goes through the villager's head. Looking up from the hole, the box leans toward the
     * camera as it faces it, so the higher a point of it is, the nearer it comes to the front of the villager's head: a line
     * to the middle of a box as tall as the framed styles' passes just above the head.
     */
    private static final double LOW = 0.2;
    /** The z of the row of blocks a thin block stands in, in front of the replies ({@link #aThinBlockHidesAReplyOnAForbiddingServer}). */
    private static final int POST_Z = 1;
    /** The lit colour of a lit reply's gold band 1, (255, 214, 90) whole, in every style. */
    private static final int AIMED_GOLD = 0xFFFFD65A;
    /** A reply wide enough to hang over the player standing beside the villager ({@link #nearFade}). */
    private static final String WIDE = "I'm ready for my test.";
    /**
     * How far across from the villager's anchor the player stands under its bubbles in {@link #nearFade}, in blocks: past
     * the villager's box, 0.3 either side, so looking straight up the crosshair passes it by.
     */
    private static final double BESIDE = 0.4;
    /**
     * How far from the camera the middle of the reply's box is in {@link #nearFade}'s second stand, in blocks: its near fade
     * is about a tenth there, so it is drawn, faintly, but under the aim's floor ({@link Placement#aimable}).
     */
    private static final double FAINT = 0.85;
    /**
     * The frames {@link #pickThenNextSetKeepsHeight} reads a tick, one at each of the partial ticks 0, 1/4, 1/2 and 3/4, as
     * a game drawing at 80 frames a second draws them.
     */
    private static final int FRAMES_A_TICK = 4;
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger("barks-test");

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksRepliesCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            server.runCommand("gamemode creative @p");
            // Facing south, at a villager 3 blocks off that faces back, so the crosshair is on it and on no reply; first person
            // with the HUD hidden, so nothing is between.
            look(server);
            server.runCommand("execute at @p run summon villager 0.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f]}");
            int sensei = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            configure(context, c -> {});
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            ClientReplies.ReplySet dojo = row(context, server, sensei);
            lit(context, sensei, dojo);
            aimAtHalfSize(context, sensei, dojo);
            picked(context, server, sensei, dojo);
            look(server);
            pickThenNextSetKeepsHeight(context, singleplayer, sensei);
            look(server);
            holdingAttackOnAReplyPicksOnce(context, server, sensei);
            aReplyOutOfReachTakesTheHit(context, server, sensei);
            look(server);
            replyInsideABlockIsPicked(context, server, sensei);
            look(server);
            replyBeatsAMobInFront(context, server, sensei);
            look(server);
            aMobInFrontOfSomeoneElsesReplyIsHit(context, server, sensei);
            look(server);
            hiddenReplyOnAForbiddingServer(context, server, sensei);
            look(server);
            aMobInFrontOfAWallThatHidesAReplyIsHit(context, server, sensei);
            look(server);
            aThinBlockHidesAReplyOnAForbiddingServer(context, server, sensei);
            look(server);
            aBlockSpeakersOwnBlockHidesItsReplyOnAForbiddingServer(context, server, sensei);
            look(server);
            aBarrierHidesNoReplyOnAForbiddingServer(context, server, sensei);
            look(server);
            theSpeakerInFrontOfSomeoneElsesReplyIsNotHit(context, server, sensei);
            look(server);
            nearFade(context, server, sensei);
            look(server);
            noAimInTheFrontViewOrForSpectators(context, server, sensei);
            look(server);
            others(context, server, sensei);
            look(server);
            aDimmedRepliesPictureShows(context, server, sensei);
            shadedInEveryStyle(context, server, sensei);
            look(server);
            hud(context, false);
            BarkSceneHandle five = wrapped(context, server, sensei);
            aReplyFollowsAWalkingSpeaker(context, server, sensei);
            five.continueFrom("ask");
            done(context, server, five);
            look(server);
            helper(context, server, sensei);
            chat(context);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
                ClientReplies.clear();
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /**
     * barks-replies-row: the dojo's sensei asks "Ready for your test?", and its three replies pop in, left to right. Once they
     * have arrived, the clock is held: the three are drawn in one row, in order, under the asking bubble, whose bottom is above
     * their top, each at half strength, as none is aimed at. The asking bubble carries the sensei's name on its tab, and no
     * reply has one.
     */
    private static ClientReplies.ReplySet row(ClientGameTestContext context, TestServerContext server, int sensei) {
        AtomicReference<BarkPick> pick = new AtomicReference<>();
        BarkConversationHandle talk = server.computeOnServer(s -> Barks.talk(dojo(s, sensei), player(s)).onPick(pick::set));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        freeze(context, set.shownAt() + 2L * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1);
        List<BubbleRenderState> replies = replies(context, sensei);
        check(replies.size() == 3, "the three replies are drawn: " + replies.size());
        check(replies.stream().allMatch(r -> r.lift() == replies.getFirst().lift() && atHalfStrength(r)),
                "in one row, fully shown at half strength: " + replies.stream().map(r -> r.lift() + " at " + r.alpha()).toList());
        check(replies.stream().allMatch(BarksRepliesCheck::drawnDimmed), "none lit, as the crosshair is on the villager");
        List<Double> across = context.computeOnClient(mc -> replies.stream().map(r -> across(mc.gameRenderer.mainCamera(), r)).toList());
        check(across.get(0) < across.get(1) && across.get(1) < across.get(2), "left to right, in order: " + across);
        List<String> texts = context.computeOnClient(mc -> set.replies().stream().map(r -> r.bubble().line().plainText()).toList());
        check(texts.equals(DOJO), "the dojo's replies: " + texts);
        BubbleRenderState asking = asking(context, sensei, set);
        int top = replies.stream().mapToInt(BarksRepliesCheck::top).max().orElseThrow();
        check(asking.lift() > top, "the asking bubble's bottom, at " + asking.lift() + ", is above the replies' top, at " + top);
        check(asking.painted().tabText() != null, "the asking bubble carries the sensei's name on its tab");
        check(replies.stream().allMatch(r -> r.painted().tabText() == null && r.painted().top() == 0),
                "and no reply has a tab, though each is the sensei's too");
        screenshot(context, "barks-replies-row");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        check(pick.get() == null && !talk.isDone(), "the conversation waits for a pick");
        return set;
    }

    /**
     * barks-replies-lit: the player turns to look at the middle reply, "What's the test?". The aim names it, the player's own
     * and within reach, and it alone is drawn lit: whole, its band 1 in gold. The others stay at half strength. The HUD
     * shows, for the crosshair, with the chat cleared of the game mode's message.
     */
    private static void lit(ClientGameTestContext context, int sensei, ClientReplies.ReplySet set) {
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        hud(context, true);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach(),
                "the aim names reply 1, mine and within reach: " + aimed);
        List<BubbleRenderState> replies = replies(context, sensei);
        check(drawnLit(replies.get(1)), "reply 1 is drawn lit, whole, its band 1 in gold: " + replies.get(1).alpha() + " at "
                + replies.get(1).strength());
        check(drawnDimmed(replies.get(0)) && drawnDimmed(replies.get(2)), "and the others aren't, at half strength: "
                + replies.stream().map(BubbleRenderState::strength).toList());
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        screenshot(context, "barks-replies-lit");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
    }

    /**
     * barks-replies-half-size: at half the bubble size, the replies are drawn, laid out and aimed at half as big. The player
     * aims at the middle of reply 1 as {@link #lit} does, and the aim names it, the player's own and within reach. Above its
     * box by half the box's height, where its box would still be at the full size, the aim names no reply. Then the size goes
     * back to the default.
     */
    private static void aimAtHalfSize(ClientGameTestContext context, int sensei, ClientReplies.ReplySet set) {
        configure(context, c -> c.bubbleSize = 0.5);
        context.waitTicks(2);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach(),
                "at half size, the aim names reply 1, mine and within reach: " + aimed);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        screenshot(context, "barks-replies-half-size");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        aimAt(context, sensei, 1, 1.5);
        ReplyAim.Aimed above = context.computeOnClient(mc -> ReplyAim.last());
        check(above == null, "at half size, half a box above reply 1 is on no reply: " + above);
        configure(context, c -> {});
        context.waitTicks(2);
    }

    /**
     * barks-replies-picked: a click picks the lit reply, from the hole in front of the villager, with the villager under the
     * crosshair behind it (see {@link #intoTheHole}). The server accepts it and closes the set with it, which shades it for
     * everyone, black at 0.3 over its box; the asking bubble starts leaving, and the next line, "Three strikes. No blocking.",
     * arrives. The villager takes no damage. The clock is held 3 ticks after the close, and the player goes back to where the
     * other screenshots are taken from, looking at the picked reply, for the screenshot.
     */
    private static void picked(ClientGameTestContext context, TestServerContext server, int sensei, ClientReplies.ReplySet set) {
        int ground = ground(server, sensei);
        intoTheHole(context, server, ground);
        aimAt(context, sensei, 1, LOW);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach(),
                "from the hole, the aim names reply 1, mine and within reach: " + aimed);
        checkTheSpeakerIsInFront(context, sensei, aimed);
        float health = health(server, sensei);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
        long closed = context.computeOnClient(mc -> set.closedAt());
        context.runOnClient(mc -> ClientBubbles.freezeAt(closed));
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent + 1, "the click sent one pick");
        check(set.picked() == 1, "the server picked reply 1: " + set.picked());
        context.waitFor(mc -> bubble(sensei, EXPLAIN) != null, 60);
        freeze(context, closed + 3);
        List<BubbleRenderState> replies = replies(context, sensei);
        checkShade(replies, 1, "the default style");
        BubbleRenderState shaded = replies.stream().filter(r -> r.reply() == 1).findFirst().orElseThrow();
        check(shaded.painted().box().darkness() == (float) BarksConfig.client().darkness,
                "the shade leaves the player's darkness as it is: " + shaded.painted().box().darkness());
        check(replies.stream().filter(r -> r.reply() != 1).allMatch(r -> r.alpha() < 0.9f && r.transform().scaleX < 1f),
                "the others are leaving: " + replies.stream().map(r -> r.reply() + " at " + r.alpha()).toList());
        boolean leaving = context.computeOnClient(mc -> {
            SpeakerBubbles.Entry<ClientBubble> entry = entry(sensei, set.askingLineId());
            return entry != null && entry.timeline().endedEarly() && entry.timeline().quickLeave();
        });
        check(leaving, "the asking bubble is leaving, quickly");
        check(states(context, sensei).stream().anyMatch(s -> s.reply() < 0 && s.lineId() != set.askingLineId()),
                "the next line's bubble is drawn");
        check(health(server, sensei) == health, "the villager under the crosshair, behind the reply, takes no damage: "
                + health(server, sensei) + " of " + health);
        outOfTheHole(context, server, ground);
        aimAt(context, sensei, 1);
        screenshot(context, "barks-replies-picked");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> ClientReplies.under(new ClientSpeaker.OfEntity(sensei)) == null, 60);
        context.waitFor(mc -> ClientBubbles.forEntity(sensei).isEmpty(), 600);
    }

    /**
     * The room under the sensei's bubbles holds from a pick to the next set ({@code ReplyRoom}). The sensei asks "Ready for
     * your test?" in a conversation whose answer to "What's the test?" asks again, with a second set of replies under the
     * answer. Once the first set's replies have popped in, both clocks are held, as a recording of
     * the docs' pictures holds them: the server's lines move on a tick at a time, and the bubbles are drawn at
     * {@link #FRAMES_A_TICK} partial ticks of each, so a lapse in the room shorter than a tick shows. The player picks
     * "What's the test?" by its id, and from then on the lift of the sensei's lowest bubble, the one the replies hang under,
     * is read at each of the {@link #FRAMES_A_TICK} partial ticks of every tick, in a frame drawn at it: the asking bubble,
     * then the answer, "Three strikes. No blocking.", which arrives under it as it leaves and asks the second set, a beat
     * after it has typed. The frames drawn while the client waits for the server's packets, at the tick's first partial
     * tick, aren't read. Up to the frame the second set's replies have all
     * popped in, it never drops more than 1 font pixel below where it stood at the pick: the first set goes 14 ticks after
     * its close, while the answer still types, and the frames read take in some with no set under the sensei, where until
     * 1.0 its bubbles dropped onto its head, to rise again as the second set came. The lifts read are logged, passing or
     * not. A lift is in the stack's own unit, a font pixel at a scale of 1, which is {@code BubbleRenderer.pixel()} blocks in
     * the level. Then the clocks are let go, and the second set is answered, which ends the conversation.
     */
    private static void pickThenNextSetKeepsHeight(ClientGameTestContext context, TestSingleplayerContext singleplayer,
                                                   int sensei) {
        TestServerContext server = singleplayer.getServer();
        TestServerConnection connection = singleplayer.getConnection();
        ClientSpeaker key = new ClientSpeaker.OfEntity(sensei);
        BarkConversationHandle talk = server.computeOnServer(s -> Barks.talk(askTwice(s, sensei), player(s)));
        ClientReplies.ReplySet first = waitForReplies(context, sensei);
        long arrived = first.shownAt() + (long) ReplyMotion.STAGGER_TICKS * (first.replies().size() - 1)
                + ReplyMotion.ARRIVE_TICKS + 1;
        context.waitFor(mc -> ClientBubbles.now() >= arrived, 60);
        server.runOnServer(s -> engine().holdClock());
        long tick = context.computeOnClient(mc -> {
            ClientBubbles.freezeAt(ClientBubbles.now());
            return ClientBubbles.now();
        });
        List<Float> lifts = new ArrayList<>();
        List<String> read = new ArrayList<>(); // each frame's partial tick and lift, for the log
        int withNoSet = 0; // the frames read with no set under the sensei, its lowest bubble drawn
        ClientReplies.ReplySet second = null;
        float atPick;
        try {
            context.waitTick();
            connection.waitForClientboundPackets();
            atPick = context.computeOnClient(mc -> lowestLift(sensei));
            check(atPick > 0, "the sensei's bubbles stand on the first set's replies at the pick: " + atPick);
            BarkClientReplies.Result picked = context.computeOnClient(mc -> BarkClientReplies.pick("what"));
            check(picked == BarkClientReplies.Result.PICKED, "\"What's the test?\" is picked: " + picked);
            for (int ticks = 0; ticks < 200 && !arrived(second, tick); ticks++) {
                // The tick's frames, the first as the client ticks with what the engine sent at the step to it.
                for (int frame = 0; frame < FRAMES_A_TICK; frame++) {
                    long at = tick;
                    float partial = (float) frame / FRAMES_A_TICK;
                    context.runOnClient(mc -> ClientBubbles.freezeAt(at, partial));
                    context.waitTick();
                    if (frame == 0) {
                        connection.waitForClientboundPackets();
                    }
                    Object[] seen = context.computeOnClient(mc -> new Object[] {lowestLift(sensei), ClientReplies.under(key)});
                    float lift = (float) seen[0];
                    ClientReplies.ReplySet set = (ClientReplies.ReplySet) seen[1];
                    read.add(at + "+" + frame + "/" + FRAMES_A_TICK + (set == null ? " no set" : set == first ? "" : " second")
                            + ": " + lift);
                    if (!Float.isNaN(lift)) {
                        lifts.add(lift);
                        if (set == null) {
                            withNoSet++;
                        }
                    }
                    if (set != null && set != first) {
                        second = set;
                    }
                }
                // The engine does the next tick's work, and the bubble clock moves on with it.
                server.runOnServer(s -> engine().stepClock());
                tick++;
            }
        } finally {
            context.runOnClient(mc -> ClientBubbles.unfreeze());
            server.runOnServer(s -> engine().releaseClock());
        }
        LOGGER.info("pick-then-next-set: the sensei's lowest bubble's lift in each frame read from the pick, at {} at the pick: "
                + "{}", atPick, read);
        check(first.state() == ClientReplies.State.PICKED && first.picked() == 0,
                "the server picked \"What's the test?\": " + first.state() + " " + first.picked());
        check(second != null, "the second set shows, under the answer");
        check(withNoSet > 0, "the frames read take in some with no set under the sensei, the first gone and the second not "
                + "come: " + withNoSet + " of " + lifts.size());
        float lowest = lifts.stream().min(Float::compare).orElseThrow();
        check(lowest >= atPick - 1, "from the pick to the second set, the sensei's lowest bubble never drops more than 1 font "
                + "pixel below " + atPick + ": lowest " + lowest + ", read " + read);
        BarkClientReplies.Result answered = context.computeOnClient(mc -> BarkClientReplies.pick("got"));
        check(answered == BarkClientReplies.Result.PICKED, "\"Got it.\" is picked: " + answered);
        context.waitFor(mc -> talk.isDone() && ClientReplies.under(key) == null, 100);
        context.waitFor(mc -> ClientBubbles.forEntity(sensei).isEmpty(), 600);
    }

    /** Whether a set's replies have all popped in by a tick; false for no set. */
    private static boolean arrived(ClientReplies.@Nullable ReplySet set, long tick) {
        return set != null && tick >= set.shownAt() + (long) ReplyMotion.STAGGER_TICKS * (set.replies().size() - 1)
                + ReplyMotion.ARRIVE_TICKS + 1;
    }

    private static BarkEngine engine() {
        return (BarkEngine) BarkServices.get();
    }

    /**
     * The lift of the entity's lowest bubble in the last frame, the one its replies hang under, in font pixels; NaN while it
     * shows none. Called on the client thread.
     */
    private static float lowestLift(int speaker) {
        return (float) ClientChecks.states(speaker).stream().filter(s -> s.reply() < 0).mapToDouble(BubbleRenderState::lift)
                .min().orElse(Double.NaN);
    }

    /**
     * Review Focus 3: the attack key held for 20 ticks on a reply, from the hole in front of the villager, with the villager
     * under the crosshair behind it, sends one pick, which the server accepts once, and the villager takes no damage. With the
     * key still down, the player turns to a wall of dirt within reach: nothing is mined while the key stays down, the reply's
     * fade included.
     */
    private static void holdingAttackOnAReplyPicksOnce(ClientGameTestContext context, TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        int wall = wall(server, ground, "minecraft:dirt");
        AtomicInteger accepted = new AtomicInteger();
        // One reply, which hangs in the middle, over the villager's head, as one of a row's ends wouldn't.
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Ready?", BarkReplies.of(reply("ready", "Ready."))))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        intoTheHole(context, server, ground);
        aimAt(context, sensei, 0, LOW);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 0 && aimed.mine() && aimed.withinReach(),
                "the aim names reply 0, mine and within reach: " + aimed);
        checkTheSpeakerIsInFront(context, sensei, aimed);
        float health = health(server, sensei);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().holdKey(options -> options.keyAttack);
        boolean onTheWall = false;
        for (int tick = 0; tick < 20; tick++) {
            if (tick == 3) {
                // Off the villager and its replies, to the wall's block two to the left: within reach, in plain view.
                lookAt(context, new Vec3(-1.5, ground + 1.5, 4.5));
            }
            context.waitTick();
            if (tick == 5) {
                onTheWall = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                        && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().getZ() == WALL_Z);
            }
        }
        context.getInput().releaseKey(options -> options.keyAttack);
        context.waitTicks(5);
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent + 1, "holding attack sends one pick: "
                + (context.computeOnClient(mc -> ClientReplies.picksSent()) - sent));
        check(accepted.get() == 1, "which the server accepts once: " + accepted.get());
        check(health(server, sensei) == health, "the villager under the crosshair, behind the reply, takes no damage: "
                + health(server, sensei) + " of " + health);
        check(onTheWall, "the player turned to the wall, within reach, with the key down");
        // In creative, a block the key reaches breaks at once, so the wall left whole is what shows the key reached none.
        check(wall(server, ground) == wall, "nothing is mined while the key stays down: " + wall(server, ground) + " of " + wall
                + " blocks left");
        done(context, server, scene);
        outOfTheHole(context, server, ground);
        noWall(server, ground);
    }

    /**
     * Ruling R18: in survival, a reply under the crosshair out of the player's reach, with a wall of dirt behind it within
     * their reach of blocks, takes the attack key all the same. Survival's entity reach of 3 is shorter than its block reach
     * of 4.5, so 3.2 blocks from the villager's box its reply is out of reach and the wall 4 blocks off is within it. Held
     * down for 30 ticks, enough to break dirt by hand, the key mines nothing, sends no pick, and the scene still waits. The
     * reply isn't lit.
     */
    private static void aReplyOutOfReachTakesTheHit(ClientGameTestContext context, TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        int wall = wall(server, ground, "minecraft:dirt");
        server.runCommand("gamemode survival @p");
        server.runCommand("tp @p 0.5 " + ground + " 0.0 0 0");
        context.waitFor(mc -> mc.player != null && !mc.player.isCreative(), 40);
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which hand?",
                BarkReplies.of(reply("left", "Left"), reply("right", "Right")))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        aimAt(context, sensei, 0);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 0 && aimed.mine() && !aimed.withinReach(),
                "the aim names reply 0, mine and out of reach: " + aimed);
        check(replies(context, sensei).stream().allMatch(BarksRepliesCheck::drawnDimmed), "no reply is lit, out of reach");
        boolean wallBehind = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().getZ() == WALL_Z);
        check(wallBehind, "the wall is behind the reply, within reach of blocks");
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().holdKey(options -> options.keyAttack);
        boolean destroying = false;
        for (int tick = 0; tick < 30; tick++) {
            context.waitTick();
            destroying |= context.computeOnClient(mc -> mc.gameMode != null && mc.gameMode.isDestroying());
        }
        context.getInput().releaseKey(options -> options.keyAttack);
        context.waitTicks(5);
        check(!destroying && wall(server, ground) == wall, "nothing is mined behind the reply out of reach: " + wall(server, ground)
                + " of " + wall + " blocks left");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "no pick is sent");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        scene.continueFrom("ask");
        done(context, server, scene);
        server.runCommand("gamemode creative @p");
        context.waitFor(mc -> mc.player != null && mc.player.isCreative(), 40);
        noWall(server, ground);
    }

    /**
     * A reply within reach takes the attack from the block it is drawn inside, though the block's face, under the crosshair,
     * is nearer than the reply: a block of stone is put where the middle of reply 1 hangs, over the villager's head, and the
     * replies show faint through it. Vanilla's outline of the stone is hidden, as a click wouldn't mine it. A click picks
     * reply 1, which the server accepts once, and the key held down 20 ticks more, the crosshair left on the reply and the
     * stone around it, mines nothing, and the outline stays hidden: the stone stays. Let go, the player turns off the
     * replies to the wall of dirt behind the villager, whose outline shows, and the next click breaks a block of it, as
     * usual.
     */
    private static void replyInsideABlockIsPicked(ClientGameTestContext context, TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        int wall = wall(server, ground, "minecraft:dirt");
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays()))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        aimAt(context, sensei, 1);
        BlockPos stone = context.computeOnClient(mc -> BlockPos.containing(point(mc.gameRenderer.mainCamera(), sensei, 1, 0.5)));
        check(stone.equals(new BlockPos(0, ground + 2, 3)), "the middle of reply 1 is in the block over the villager's head: "
                + stone);
        server.runCommand("setblock 0 " + (ground + 2) + " 3 minecraft:stone");
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(stone).is(Blocks.STONE), 20);
        context.waitTicks(3);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && seen(context, aimed), "the aim names reply 1, mine, within reach and seen: " + aimed);
        check(context.computeOnClient(mc -> BubbleRenderer.blocked(new ClientSpeaker.OfEntity(sensei))),
                "the stone hides part of the replies, which show faint through it");
        boolean onTheStone = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(stone));
        check(onTheStone, "vanilla's target is the stone: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        double face = target(context);
        double depth = depth(context, aimed);
        check(face < depth, "its face nearer than the reply: " + face + " against " + depth);
        check(!outlineShows(context), "vanilla's outline of the stone is hidden, as a click goes to the reply");
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().holdKey(options -> options.keyAttack);
        context.waitTicks(20);
        check(!outlineShows(context), "and stays hidden while the key stays down");
        context.getInput().releaseKey(options -> options.keyAttack);
        context.waitTicks(5);
        int picks = context.computeOnClient(mc -> ClientReplies.picksSent()) - sent;
        check(picks == 1, "the click sent one pick: " + picks);
        check(accepted.get() == 1 && set.picked() == 1, "which the server accepts once, of reply 1: " + accepted.get()
                + ", " + set.picked());
        // In creative, a block the key reaches breaks at once, so the stone left standing is what shows the key reached none.
        boolean stays = server.computeOnServer(s -> s.overworld().getBlockState(stone).is(Blocks.STONE));
        check(stays, "nothing is mined while the key stays down: the stone " + (stays ? "stays" : "is gone"));
        lookAt(context, new Vec3(-1.5, ground + 1.5, WALL_Z + 0.5));
        context.waitTicks(2);
        boolean onTheWall = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().getZ() == WALL_Z);
        check(onTheWall, "off the replies, the player looks at the wall: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        check(outlineShows(context), "the wall's outline shows, as a click mines it");
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(3);
        check(wall(server, ground) == wall - 1, "the next click breaks a block of it, as usual: " + wall(server, ground) + " of "
                + wall + " blocks left");
        server.runCommand("setblock 0 " + (ground + 2) + " 3 minecraft:air");
        done(context, server, scene);
        noWall(server, ground);
    }

    /**
     * A reply within reach that the click picks takes the attack from a mob in front of it: an armour stand in front of
     * reply 1, the player's own in an open set, under the crosshair and nearer than the reply ({@link #standInFront}). A click
     * picks reply 1, which the server accepts, and the stand takes no hit: it is still there, at its full health.
     */
    private static void replyBeatsAMobInFront(ClientGameTestContext context, TestServerContext server, int sensei) {
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays()))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        int stand = standInFront(context, server, sensei, 1, 0.5);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && seen(context, aimed), "the aim names reply 1, mine, within reach and seen: " + aimed);
        boolean onTheStand = context.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity().getId() == stand);
        check(onTheStand, "vanilla's target is the armour stand: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        float health = health(server, stand);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        int picks = context.computeOnClient(mc -> ClientReplies.picksSent()) - sent;
        check(picks == 1, "the click sent one pick: " + picks);
        check(accepted.get() == 1 && set.picked() == 1, "which the server accepts, of reply 1: " + accepted.get() + ", "
                + set.picked());
        boolean standing = server.computeOnServer(s -> s.overworld().getEntity(stand) instanceof ArmorStand a && a.isAlive());
        check(standing, "the armour stand in front of the reply is still there");
        check(health(server, stand) == health, "and takes no damage: " + health(server, stand) + " of " + health);
        server.runOnServer(s -> entity(s, stand).discard());
        done(context, server, scene);
    }

    /**
     * Review Focus 2: on a server that forbids see-through, a reply a block hides takes no attack, as the player can't see
     * it. With the rule off, a wall of dirt goes up between the player and the villager, hiding its replies. The aim still
     * names reply 1, within reach but not seen, and the wall's face under the crosshair is nearer than the reply: its outline
     * shows, and a click breaks that block of the wall, as usual, and sends no pick, and the scene still waits.
     */
    private static void hiddenReplyOnAForbiddingServer(ClientGameTestContext context, TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        rules(context, server, false);
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays())));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        int wall = wall(server, ground, FRONT_Z, "minecraft:dirt");
        BlockPos inFront = new BlockPos(0, ground + 2, FRONT_Z);
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(inFront).is(Blocks.DIRT), 20);
        context.waitTicks(3);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && !seen(context, aimed), "the aim names reply 1, mine and within reach, but not seen behind the wall: " + aimed);
        boolean onTheWall = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().getZ() == FRONT_Z);
        check(onTheWall, "vanilla's target is the wall: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        check(outlineShows(context), "the wall's outline shows, as the click mines it");
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(3);
        check(wall(server, ground, FRONT_Z) == wall - 1, "the click breaks the wall's block under the crosshair: "
                + wall(server, ground, FRONT_Z) + " of " + wall + " blocks left");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "and sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        rules(context, server, true);
        noWall(server, ground, FRONT_Z);
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * Over a mob, only a reply the click would pick takes the attack: someone else's reply 1, within reach and seen, with an
     * armour stand in front of it under the crosshair ({@link #standInFront}). The click picks nothing, so it goes on to the
     * stand, which a creative player's hit breaks, and no pick is sent.
     */
    private static void aMobInFrontOfSomeoneElsesReplyIsHit(ClientGameTestContext context, TestServerContext server, int sensei) {
        UUID stranger = UUID.randomUUID();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", BarkReplies.of(
                reply("left", "Left.").by(stranger), reply("up", "Up.").by(stranger), reply("right", "Right.").by(stranger)))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        int stand = standInFront(context, server, sensei, 1, 0.5);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && !aimed.mine() && aimed.withinReach()
                && seen(context, aimed), "the aim names reply 1, someone else's, within reach and seen: " + aimed);
        boolean onTheStand = context.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity().getId() == stand);
        check(onTheStand, "vanilla's target is the armour stand: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        boolean standing = server.computeOnServer(s -> s.overworld().getEntity(stand) instanceof ArmorStand a && a.isAlive());
        check(!standing, "the click goes on to the armour stand in front of the reply, which breaks");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "and sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        server.runOnServer(s -> {
            Entity left = s.overworld().getEntity(stand);
            if (left != null) {
                left.discard();
            }
        });
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * On a server that forbids see-through, a thin block in front of a reply hides it where the line of sight meets it: an
     * oak fence post on its own, a quarter of a block across, where the line of sight to the middle of reply 1 crosses the
     * middle of the row of blocks at z = 1. First a glass pane stands there, which has no visual shape, as glass is
     * see-through: vanilla's target is the pane, but it hides nothing, and the reply is seen. With the fence post in its
     * place, the aim names reply 1, within reach but not seen, vanilla's target is the post, and a click breaks it and sends
     * no pick.
     */
    private static void aThinBlockHidesAReplyOnAForbiddingServer(ClientGameTestContext context, TestServerContext server,
                                                                int sensei) {
        rules(context, server, false);
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays())));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        aimAt(context, sensei, 1);
        BlockPos post = context.computeOnClient(mc -> BlockPos.containing(crossing(mc.gameRenderer.mainCamera(), sensei, 1, 0.5,
                POST_Z + 0.5)));
        String at = post.getX() + " " + post.getY() + " " + post.getZ();
        server.runCommand("setblock " + at + " minecraft:glass_pane");
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(post).is(Blocks.GLASS_PANE), 20);
        context.waitTicks(3);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed glass = context.computeOnClient(mc -> ReplyAim.last());
        boolean onThePane = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(post));
        check(onThePane, "vanilla's target is the glass pane: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        check(glass != null && glass.setId() == set.id() && glass.index() == 1 && seen(context, glass),
                "behind the glass pane, which has no visual shape, the aim names reply 1, seen: " + glass);
        server.runCommand("setblock " + at + " minecraft:oak_fence");
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(post).is(Blocks.OAK_FENCE), 20);
        context.waitTicks(3);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && !seen(context, aimed), "the aim names reply 1, mine and within reach, but not seen behind the post: " + aimed);
        boolean onThePost = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(post));
        check(onThePost, "vanilla's target is the post: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(3);
        check(server.computeOnServer(s -> s.overworld().getBlockState(post).isAir()), "the click breaks the post");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "and sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        server.runCommand("setblock " + at + " minecraft:air");
        rules(context, server, true);
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * On a server that forbids see-through, only a block hides a reply, never an entity: a wall of dirt between the player
     * and the villager hides its replies, and an armour stand stands in front of the wall, a quarter of the way from the
     * player's eyes to reply 1, the player's own in an open set. Vanilla's target is the stand, nearer than the wall, but
     * the reply is not seen, so the click goes to the stand, which breaks, and no pick is sent.
     */
    private static void aMobInFrontOfAWallThatHidesAReplyIsHit(ClientGameTestContext context, TestServerContext server,
                                                              int sensei) {
        int ground = ground(server, sensei);
        rules(context, server, false);
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays()))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        wall(server, ground, FRONT_Z, "minecraft:dirt");
        BlockPos inFront = new BlockPos(0, ground + 2, FRONT_Z);
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(inFront).is(Blocks.DIRT), 20);
        context.waitTicks(3);
        int stand = standInFront(context, server, sensei, 1, 0.25);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && !seen(context, aimed), "the aim names reply 1, mine and within reach, but not seen behind the wall: " + aimed);
        boolean onTheStand = context.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity().getId() == stand);
        check(onTheStand, "vanilla's target is the armour stand: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        boolean standing = server.computeOnServer(s -> s.overworld().getEntity(stand) instanceof ArmorStand a && a.isAlive());
        check(!standing, "the click goes on to the armour stand in front of the wall, which breaks");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent && accepted.get() == 0, "and sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        server.runOnServer(s -> {
            Entity left = s.overworld().getEntity(stand);
            if (left != null) {
                left.discard();
            }
        });
        noWall(server, ground, FRONT_Z);
        rules(context, server, true);
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * On a server that forbids see-through, a block that draws nothing hides no reply, as it hides no bubble: a wall of
     * barriers between the player and the villager, in front of its replies. The aim names reply 1, the player's own, within
     * reach and seen, and vanilla's target is the barrier in front of it, but the reply takes the click: it picks reply 1,
     * which the server accepts, and the barrier stays.
     */
    private static void aBarrierHidesNoReplyOnAForbiddingServer(ClientGameTestContext context, TestServerContext server,
                                                               int sensei) {
        int ground = ground(server, sensei);
        rules(context, server, false);
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?", threeWays()))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        wall(server, ground, FRONT_Z, "minecraft:barrier");
        BlockPos inFront = new BlockPos(0, ground + 2, FRONT_Z);
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(inFront).is(Blocks.BARRIER), 20);
        context.waitTicks(3);
        aimAt(context, sensei, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && seen(context, aimed), "behind the barriers, the aim names reply 1, mine, within reach and seen: " + aimed);
        BlockPos barrier = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().getZ() == FRONT_Z ? hit.getBlockPos() : null);
        check(barrier != null, "vanilla's target is a barrier: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        int picks = context.computeOnClient(mc -> ClientReplies.picksSent()) - sent;
        check(picks == 1 && accepted.get() == 1, "the click picks reply 1, and the server accepts it: " + picks + " sent, "
                + accepted.get() + " accepted");
        check(server.computeOnServer(s -> s.overworld().getBlockState(barrier).is(Blocks.BARRIER)), "and the barrier stays");
        noWall(server, ground, FRONT_Z);
        rules(context, server, true);
        done(context, server, scene);
    }

    /**
     * On a server that forbids see-through, a reply hidden behind a block takes no attack, even behind its own speaker's
     * block. A block of stone speaks, 3 blocks to the villager's left, its replies over it, and the player stands in a hole in
     * front of it, their eyes under its top, looking up at reply 1 through it. The aim names reply 1, mine and within reach,
     * but not seen, and vanilla's target is the speaker's block, nearer than the reply: a click breaks it, and sends no pick.
     */
    private static void aBlockSpeakersOwnBlockHidesItsReplyOnAForbiddingServer(ClientGameTestContext context,
                                                                               TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        BlockPos block = new BlockPos(3, ground, 3);
        ClientSpeaker speaker = new ClientSpeaker.AtBlock(block);
        server.runCommand("setblock 3 " + ground + " 3 minecraft:stone");
        rules(context, server, false);
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> {
            BarkSpeaker stone = BarkSpeaker.atBlock(s.overworld(), block);
            return Barks.play(BarkScene.builder().then(stone, line("Which way?")).waitHere("ask", threeWays())
                    .then(stone, line("Very well.")).build()).onPick(pick -> accepted.incrementAndGet());
        });
        ClientReplies.ReplySet set = waitForReplies(context, speaker);
        context.waitTicks(2 * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        server.runCommand("setblock 3 " + (ground - 1) + " 2 minecraft:air");
        server.runCommand("tp @p 3.5 " + (ground - 1) + " 2.5 0 -30");
        context.waitTicks(5);
        aimAt(context, speaker, 1, 0.5);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach()
                && !seen(context, aimed), "the aim names reply 1, mine and within reach, but not seen behind its speaker's block: "
                + aimed);
        boolean onTheSpeaker = context.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(block));
        check(onTheSpeaker, "vanilla's target is the speaker's block: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        double face = target(context);
        double depth = depth(context, aimed);
        check(face < depth, "its face nearer than the reply: " + face + " against " + depth);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(3);
        check(server.computeOnServer(s -> s.overworld().getBlockState(block).isAir()), "the click breaks the speaker's block");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent && accepted.get() == 0, "and sends no pick");
        rules(context, server, true);
        server.runCommand("setblock 3 " + ground + " 3 minecraft:air");
        server.runCommand("tp @p 0.5 " + ground + " 0.5 0 0");
        server.runCommand("setblock 3 " + (ground - 1) + " 2 minecraft:grass_block");
        // The broken block ends the line that asks; the scene goes on, or ends, as it does with its speaker gone.
        if (scene.waitingAt().equals(Optional.of("ask"))) {
            scene.continueFrom("ask");
        }
        done(context, server, scene);
    }

    /**
     * The reply's own speaker never takes the attack through its replies: on a server that forbids see-through, someone
     * else's reply, from the hole in front of the villager, with the villager under the crosshair in front of it
     * ({@link #checkTheSpeakerIsInFront}). Only a block hides a reply on such a server, so the reply is seen, and within
     * reach, but the click wouldn't pick it, so a mob in front of it would get the hit: the villager is its speaker, so the
     * reply takes the click and does nothing with it. The villager takes no damage, and no pick is sent.
     */
    private static void theSpeakerInFrontOfSomeoneElsesReplyIsNotHit(ClientGameTestContext context, TestServerContext server,
                                                                     int sensei) {
        int ground = ground(server, sensei);
        rules(context, server, false);
        UUID stranger = UUID.randomUUID();
        // One reply, which hangs in the middle, over the villager's head, as one of a row's ends wouldn't.
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Ready?",
                BarkReplies.of(reply("ready", "Ready.").by(stranger)))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        intoTheHole(context, server, ground);
        aimAt(context, sensei, 0, LOW);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 0 && !aimed.mine(),
                "the aim names reply 0, someone else's: " + aimed);
        checkTheSpeakerIsInFront(context, sensei, aimed);
        float health = health(server, sensei);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        check(health(server, sensei) == health, "the villager in front of the reply, its speaker, takes no damage: "
                + health(server, sensei) + " of " + health);
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "and no pick is sent");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        rules(context, server, true);
        outOfTheHole(context, server, ground);
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * Bubbles fade out close to the camera, a reply as its line does, so a player standing under them aims at no reply, and
     * the attack key goes on as usual. The villager asks "Ready?", with one wide reply, and a frame is taken from 3 blocks off.
     * Then the player stands under its bubbles, {@link #BESIDE} across from its anchor and level with the middle of the
     * reply's box, looking straight up, with a block of dirt over their head that the reply and the line hang in. A team that
     * never collides lets the two stand that close, as neither then pushes the other. Were the reply drawn, its box would hold
     * the crosshair, and its middle would be within {@link Placement#REPLY_NEAR_GONE} of the camera, and the line's within
     * {@link Placement#LINE_NEAR_GONE}: the line isn't drawn, nor is the reply, the aim names no reply, and a click breaks the
     * dirt, vanilla's target, and sends no pick. Then the player steps across, still looking up, to where the reply's middle
     * is {@link #FAINT} from the camera and its box still holds the crosshair: the reply is drawn there, faintly, at about a
     * tenth of its near fade, but that is under the aim's floor, so the aim names no reply. There, with the player's Fade Up
     * Close off, the reply is drawn whole and aimed at, lit, while the line above it still fades. Back 3 blocks off, with
     * the setting on again, the line and the reply stand where they stood in the frame taken before: the near fade never
     * moves the stack.
     */
    private static void nearFade(ClientGameTestContext context, TestServerContext server, int sensei) {
        int ground = ground(server, sensei);
        AtomicInteger accepted = new AtomicInteger();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Ready?", BarkReplies.of(reply("ready", WIDE))))
                .onPick(pick -> accepted.incrementAndGet()));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(ReplyMotion.ARRIVE_TICKS + 2);
        List<Float> before = lifts(context, sensei, set);
        check(before.size() == 2, "from 3 blocks off, the line and its reply are drawn: " + before);
        // Where to stand, from the frame taken before: looking straight up while facing south, the view's up is north and its
        // left east, so the reply's box lies flat at the anchor's height, reaching north from it.
        Under under = context.computeOnClient(mc -> under(mc, sensei, set));
        BlockPos dirt = BlockPos.containing(under.feet().x, ground + 2, under.feet().z);
        server.runCommand("team add barks_near");
        server.runCommand("team modify barks_near collisionRule never");
        server.runCommand("team join barks_near @p");
        server.runCommand("team join barks_near @e[type=villager]");
        server.runCommand("setblock " + dirt.getX() + " " + dirt.getY() + " " + dirt.getZ() + " minecraft:dirt");
        server.runCommand("tp @p " + under.feet().x + " " + ground + " " + under.feet().z + " 0 -90");
        context.waitFor(mc -> mc.level != null && mc.level.getBlockState(dirt).is(Blocks.DIRT), 20);
        context.waitTicks(5);
        Near near = context.computeOnClient(mc -> near(mc, under, dirt));
        check(near.holds(), "under the bubbles, the reply's box, were it drawn, would hold the crosshair: " + near);
        check(near.reply() <= Placement.REPLY_NEAR_GONE && near.line() <= Placement.LINE_NEAR_GONE,
                "the reply's middle is within " + Placement.REPLY_NEAR_GONE + " of the camera, and the line's within "
                        + Placement.LINE_NEAR_GONE + ": " + near);
        check(near.onTheDirt(), "vanilla's target is the dirt over the player's head: "
                + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        List<BubbleRenderState> drawn = states(context, sensei);
        check(drawn.stream().noneMatch(s -> s.reply() < 0), "the line isn't drawn, faded out close to the camera: "
                + drawn.stream().map(s -> s.reply() + " at " + s.alpha()).toList());
        check(drawn.stream().noneMatch(s -> s.reply() >= 0), "nor is the reply: "
                + drawn.stream().map(s -> s.reply() + " at " + s.alpha()).toList());
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed == null, "the aim names no reply: " + aimed);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(3);
        check(server.computeOnServer(s -> s.overworld().getBlockState(dirt).isAir()), "a click breaks the dirt, as usual");
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent && accepted.get() == 0, "and sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        // Looking straight up, the reply's box lies flat at its anchor's height, so its middle is as far across from the eyes
        // as they stand from its anchor, and as far below it as the eyes are.
        double eyes = context.computeOnClient(mc -> (double) Objects.requireNonNull(mc.player).getEyeHeight());
        double below = under.replyAnchor().y - (ground + eyes);
        double across = Math.sqrt(FAINT * FAINT - below * below);
        check(below > 0 && across + 0.05 < under.replyWidth() / 2, "standing " + across + " across from the reply's anchor, its "
                + "box, " + under.replyWidth() + " wide and " + below + " above the eyes, holds the crosshair");
        server.runCommand("tp @p " + (under.replyAnchor().x + across) + " " + ground + " " + under.feet().z + " 0 -90");
        context.waitTicks(5);
        Near faint = context.computeOnClient(mc -> near(mc, under, dirt));
        check(faint.holds() && Math.abs(faint.reply() - FAINT) < 0.03, "the reply's box, " + FAINT + " off, holds the "
                + "crosshair: " + faint);
        List<BubbleRenderState> faded = states(context, sensei);
        check(faded.stream().anyMatch(s -> s.reply() >= 0 && s.alpha() > 0f), "the reply is drawn, faintly: "
                + faded.stream().map(s -> s.reply() + " at " + s.alpha()).toList());
        ReplyAim.Aimed under20 = context.computeOnClient(mc -> ReplyAim.last());
        check(under20 == null, "but under the aim's floor, it isn't aimed at: " + under20);
        // The same stand with Fade Up Close off: the reply is drawn whole and aimed at, lit, while the line above it, its
        // middle within the 2 blocks a line's near fade starts at, still fades.
        configure(context, c -> c.fadeUpClose = false);
        context.waitTicks(3);
        List<BubbleRenderState> whole = states(context, sensei);
        BubbleRenderState kept = whole.stream().filter(s -> s.reply() == 0).findFirst().orElse(null);
        check(kept != null && drawnLit(kept), "with Fade Up Close off, the reply " + FAINT + " off is drawn whole and lit: "
                + whole.stream().map(s -> s.reply() + " at " + s.alpha() + (s.painted().lit() ? ", lit" : "")).toList());
        ReplyAim.Aimed close = context.computeOnClient(mc -> ReplyAim.last());
        check(close != null && close.setId() == set.id() && close.index() == 0 && close.mine() && close.withinReach(),
                "and aimed at: " + close);
        Near off = context.computeOnClient(mc -> near(mc, under, dirt));
        check(off.line() < Placement.LINE_NEAR_FULL && whole.stream().noneMatch(s -> s.reply() < 0 && s.alpha() > 0.99f),
                "while the line, its middle " + off.line() + " off, still fades: "
                        + whole.stream().map(s -> s.reply() + " at " + s.alpha()).toList());
        configure(context, c -> {});
        look(server);
        context.waitTicks(5);
        List<Float> after = lifts(context, sensei, set);
        check(after.equals(before), "back 3 blocks off, the line and the reply stand where they stood: " + before + " then "
                + after);
        server.runCommand("setblock " + dirt.getX() + " " + dirt.getY() + " " + dirt.getZ() + " minecraft:air");
        server.runCommand("team remove barks_near");
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * Where the player stands under a speaker's bubbles ({@link #nearFade}), and what the frame taken before tells of them:
     * the speaker's anchor, the reply's, the reply's lift and size and the line's lift and height, in blocks.
     */
    private record Under(Vec3 feet, Vec3 anchor, Vec3 replyAnchor, double replyLift, double replyWidth, double replyHeight,
                         double lineLift, double lineHeight) {}

    /**
     * What the player sees under the bubbles ({@link #nearFade}): whether the reply's box, were it drawn, holds the crosshair,
     * how far from the camera the reply's middle and the line's are, in blocks, and whether vanilla's target is the dirt.
     */
    private record Near(boolean holds, double reply, double line, boolean onTheDirt) {}

    /**
     * Works out, from the last frame, where the player stands under the bubbles of a speaker that asks with one reply: their
     * eyes {@link #BESIDE} east of the reply's anchor, as far north of it as the middle of the reply's box will reach once the
     * player looks straight up, facing south. Called on the client thread.
     */
    private static Under under(Minecraft mc, int speaker, ClientReplies.ReplySet set) {
        Vec3 camera = mc.gameRenderer.mainCamera().position();
        BubbleRenderState line = ClientChecks.states(speaker).stream().filter(s -> s.lineId() == set.askingLineId() && s.reply() < 0)
                .findFirst().orElseThrow();
        BubbleRenderState reply = ClientChecks.replies(speaker).getFirst();
        double pixel = ClientChecks.fontPixel();
        double replyLift = reply.lift() * pixel;
        double replyHeight = (reply.painted().bottom() - reply.painted().top()) * reply.scale() * pixel;
        Vec3 replyAnchor = camera.add(reply.anchor());
        Vec3 feet = new Vec3(replyAnchor.x + BESIDE, 0, replyAnchor.z - replyLift - replyHeight / 2);
        return new Under(feet, camera.add(line.anchor()), replyAnchor, replyLift,
                reply.painted().width() * reply.scale() * pixel, replyHeight, line.lift() * pixel,
                (line.painted().bottom() - line.painted().top()) * line.scale() * pixel);
    }

    /**
     * What the player sees under the bubbles from where they stand now ({@link Near}), measured as the renderer measures the
     * reply's box for the aim and each middle for the near fade, by this frame's camera. Called on the client thread.
     */
    private static Near near(Minecraft mc, Under under, BlockPos dirt) {
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        Vector3fc left = camera.leftVector();
        Vector3fc up = camera.upVector();
        Vector3fc forward = camera.forwardVector();
        Vec3 reply = under.replyAnchor().subtract(eye);
        double across = -dot(reply, left);
        double rise = dot(reply, up) + under.replyLift();
        boolean holds = dot(reply, forward) > 0 && across - under.replyWidth() / 2 <= 0 && across + under.replyWidth() / 2 >= 0
                && rise <= 0 && rise + under.replyHeight() >= 0;
        double replyMiddle = along(reply, up, under.replyLift() + under.replyHeight() / 2).length();
        double lineMiddle = along(under.anchor().subtract(eye), up, under.lineLift() + under.lineHeight() / 2).length();
        boolean onTheDirt = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(dirt);
        return new Near(holds, replyMiddle, lineMiddle, onTheDirt);
    }

    /** A point moved this far, in blocks, along an axis. */
    private static Vec3 along(Vec3 point, Vector3fc axis, double by) {
        return point.add(axis.x() * by, axis.y() * by, axis.z() * by);
    }

    private static double dot(Vec3 a, Vector3fc b) {
        return a.x * b.x() + a.y * b.y() + a.z * b.z();
    }

    /** The lifts of the asking line of a set and of its replies, in that order, in the last frame. */
    private static List<Float> lifts(ClientGameTestContext context, int speaker, ClientReplies.ReplySet set) {
        return context.computeOnClient(mc -> Stream.concat(
                ClientChecks.states(speaker).stream().filter(s -> s.reply() < 0 && s.lineId() == set.askingLineId()),
                ClientChecks.replies(speaker).stream()).map(BubbleRenderState::lift).toList());
    }

    /**
     * Ruling R17 and the front view: the player looks at a reply of theirs within reach, which lights up. In the third-person
     * front view, whose screen middle isn't their line of sight, no reply is aimed at or lit. Then the player holds the attack
     * key on the other reply, someone else's, which takes it, and becomes a spectator with the key still down: the held key
     * goes on as usual for a spectator, whose attack spectates what is under the crosshair. Nor does a spectator aim at a
     * reply, see one lit, or pick by a click.
     */
    private static void noAimInTheFrontViewOrForSpectators(ClientGameTestContext context, TestServerContext server, int sensei) {
        UUID stranger = UUID.randomUUID();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which way?",
                BarkReplies.of(reply("in", "In."), reply("out", "Out.").by(stranger)))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        aimAt(context, sensei, 0);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 0 && aimed.mine() && aimed.withinReach(),
                "in first person, the aim names reply 0, mine and within reach: " + aimed);
        check(drawnLit(replies(context, sensei).getFirst()), "and it is lit");
        context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        context.waitTicks(3);
        ReplyAim.Aimed front = context.computeOnClient(mc -> ReplyAim.last());
        check(front == null, "in the front view, no reply is aimed at: " + front);
        check(replies(context, sensei).stream().allMatch(BarksRepliesCheck::drawnDimmed), "and none is lit");
        context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
        aimAt(context, sensei, 1);
        ReplyAim.Aimed others = context.computeOnClient(mc -> ReplyAim.last());
        check(others != null && others.index() == 1 && !others.mine(), "the aim names reply 1, someone else's: " + others);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().holdKey(options -> options.keyAttack); // someone else's reply takes it, and keeps it while held
        context.waitTicks(2);
        server.runCommand("gamemode spectator @p");
        context.waitFor(mc -> mc.player != null && mc.player.isSpectator(), 40);
        context.waitTicks(2);
        ClientReplies.Attack.Kind held = context.computeOnClient(mc -> ClientReplies.attack(mc, Objects.requireNonNull(mc.player), 0).kind());
        context.getInput().releaseKey(options -> options.keyAttack);
        check(held == ClientReplies.Attack.Kind.PASS, "as a spectator, the key held down since goes on as usual: " + held);
        aimAt(context, sensei, 0);
        ReplyAim.Aimed spectating = context.computeOnClient(mc -> ReplyAim.last());
        check(spectating == null, "a spectator aims at no reply: " + spectating);
        check(replies(context, sensei).stream().allMatch(BarksRepliesCheck::drawnDimmed), "and none is lit for them");
        ClientReplies.Attack.Kind click = context.computeOnClient(mc -> ClientReplies.attack(mc, Objects.requireNonNull(mc.player), 1).kind());
        check(click == ClientReplies.Attack.Kind.PASS, "a spectator's click goes on as usual: " + click);
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent && set.state() == ClientReplies.State.OPEN
                && scene.waitingAt().equals(Optional.of("ask")), "and nothing is picked");
        server.runCommand("gamemode creative @p");
        context.waitFor(mc -> mc.player != null && mc.player.isCreative(), 40);
        context.runOnClient(mc -> {
            LocalPlayer player = Objects.requireNonNull(mc.player);
            player.getAbilities().flying = false; // a spectator flies, and creative keeps it
            player.onUpdateAbilities();
            mc.gui.hud.getChat().clearMessages(false); // the game mode messages, kept out of the screenshots that follow
        });
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * The lit reply and the picked shade in every style, with a screenshot in the pixel style, barks-replies-picked-pixel. In
     * each, a scene asks "Left or right?", the player looks at "Left.", which is lit, whole with its band 1 in gold, and a
     * click picks it, which the server's close shades black at 0.3 over its box.
     */
    private static void shadedInEveryStyle(ClientGameTestContext context, TestServerContext server, int sensei) {
        for (BubbleStyleKind style : BubbleStyleKind.values()) {
            configure(context, c -> c.style = style);
            look(server);
            BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Left or right?",
                    BarkReplies.of(reply("left", "Left."), reply("right", "Right.")))));
            ClientReplies.ReplySet set = waitForReplies(context, sensei);
            context.waitTicks(ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
            aimAt(context, sensei, 0);
            BubbleRenderState aimed = replies(context, sensei).getFirst();
            check(drawnLit(aimed), name(style) + ": the reply aimed at is lit, whole, its band 1 in gold: " + aimed.alpha() + " at "
                    + aimed.strength());
            context.getInput().pressKey(options -> options.keyAttack);
            context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
            long closed = context.computeOnClient(mc -> set.closedAt());
            freeze(context, closed + 2);
            checkShade(replies(context, sensei), 0, name(style));
            if (style == BubbleStyleKind.PIXEL) {
                screenshot(context, "barks-replies-picked-pixel");
            }
            context.runOnClient(mc -> ClientBubbles.unfreeze());
            done(context, server, scene);
        }
        configure(context, c -> {});
    }

    /**
     * Checks a set's replies a frame after a pick: the picked one shows, with the shade, black at 0.3, painted over its box,
     * and no other reply has it.
     */
    private static void checkShade(List<BubbleRenderState> replies, int picked, String style) {
        BubbleRenderState shaded = replies.stream().filter(r -> r.reply() == picked).findFirst().orElseThrow();
        long shades = shaded.painted().marks().stream().filter(r -> r.argb() == ReplyLayout.PICKED_SHADE).count();
        check(shaded.painted().shade() == ReplyLayout.PICKED_SHADE && shades > 0 && shaded.alpha() > 0.99f,
                style + ": the picked reply is shaded, with " + shades + " rectangles of black at 0.3 over its box, and shows: "
                        + Integer.toHexString(shaded.painted().shade()) + " at " + shaded.alpha());
        check(replies.stream().filter(r -> r.reply() != picked).allMatch(r -> r.painted().shade() == 0),
                style + ": and no other reply is shaded");
    }

    /**
     * barks-replies-others: replies that are all another player's, as an eavesdropper sees them. Aimed at, one isn't the
     * player's and never lights, staying at half strength, and a click sends no pick: the scene still waits.
     */
    private static void others(ClientGameTestContext context, TestServerContext server, int sensei) {
        UUID stranger = UUID.randomUUID();
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Who's next?",
                BarkReplies.of(reply("me", "Me first.").by(stranger), reply("no", "No, me!").by(stranger)))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        context.waitTicks(ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 2);
        check(set.replies().stream().noneMatch(ClientReplies.Reply::mine), "none of the replies is the player's");
        aimAt(context, sensei, 0);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 0 && !aimed.mine(),
                "the aim names reply 0, someone else's: " + aimed);
        check(replies(context, sensei).stream().allMatch(BarksRepliesCheck::drawnDimmed), "no reply is lit: each stays at half strength");
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(5);
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent, "a click sends no pick");
        check(set.state() == ClientReplies.State.OPEN && scene.waitingAt().equals(Optional.of("ask")), "and the scene still waits");
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        screenshot(context, "barks-replies-others");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * A picture in a reply not aimed at still shows (spec J). A scene asks "Which gem?", with "A" and a diamond's picture, and
     * "None.". With the crosshair on the villager, neither reply is aimed at: once they have arrived, the clock is held, and
     * both are drawn at half strength, their boxes and text at half opacity, while the diamond's picture in the first, which
     * can't fade, still shows.
     */
    private static void aDimmedRepliesPictureShows(ClientGameTestContext context, TestServerContext server, int sensei) {
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Which gem?",
                BarkReplies.of(reply("diamond", "A <item:minecraft:diamond/>."), reply("none", "None.")))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        freeze(context, set.shownAt() + ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1);
        List<BubbleRenderState> replies = replies(context, sensei);
        check(replies.size() == 2 && replies.stream().allMatch(r -> drawnDimmed(r) && atHalfStrength(r)),
                "both replies are drawn at half strength, as neither is aimed at: "
                        + replies.stream().map(r -> r.alpha() + " at " + r.strength()).toList());
        long pictures = Arrays.stream(replies.getFirst().pictures()).filter(Objects::nonNull).count();
        check(pictures == 1, "the first holds the diamond's picture: " + pictures);
        long before = context.computeOnClient(mc -> ItemPictures.submittedSoFar());
        context.waitTick();
        long after = context.computeOnClient(mc -> ItemPictures.submittedSoFar());
        check(after > before, "and the picture still shows, though its reply is dimmed: " + (after - before) + " submitted in a tick");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        scene.continueFrom("ask");
        done(context, server, scene);
    }

    /**
     * barks-replies-wrapped: five replies, two of them long, wrap onto two rows: "Yes.", "No." and "Tell me about the old war."
     * on the first, "Why are you really here?" and "Maybe." on the second. The scene waits on.
     */
    private static BarkSceneHandle wrapped(ClientGameTestContext context, TestServerContext server, int sensei) {
        BarkSceneHandle scene = server.computeOnServer(s -> Barks.play(ask(s, sensei, "Anything else?",
                BarkReplies.of(reply("yes", "Yes."), reply("no", "No."), reply("war", "Tell me about the old war."),
                        reply("why", "Why are you really here?"), reply("maybe", "Maybe.")))));
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        freeze(context, set.shownAt() + 4L * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1);
        List<BubbleRenderState> replies = replies(context, sensei);
        check(replies.size() == 5, "the five replies are drawn: " + replies.size());
        List<Float> lifts = replies.stream().map(BubbleRenderState::lift).toList();
        check(lifts.get(0).equals(lifts.get(1)) && lifts.get(1).equals(lifts.get(2)) && lifts.get(3).equals(lifts.get(4))
                && lifts.get(2) > lifts.get(4), "they wrap onto two rows, the first three above the last two: " + lifts);
        check(replies.stream().allMatch(BarksRepliesCheck::drawnDimmed), "none lit, as the crosshair is on the villager");
        BubbleRenderState asking = asking(context, sensei, set);
        int top = replies.stream().mapToInt(BarksRepliesCheck::top).max().orElseThrow();
        check(asking.lift() > top, "the asking bubble rises above both rows: " + asking.lift() + " over " + top);
        screenshot(context, "barks-replies-wrapped");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        return scene;
    }

    /** A villager that walks 2 blocks, to the left, takes its replies with it: they move as its anchor does. */
    private static void aReplyFollowsAWalkingSpeaker(ClientGameTestContext context, TestServerContext server, int sensei) {
        Vec3 before = context.computeOnClient(mc -> world(mc.gameRenderer.mainCamera(), ClientChecks.replies(sensei).getFirst()));
        server.runCommand("tp @e[type=villager,limit=1] 2.5 ~ 3.5");
        context.waitTicks(10);
        Vec3 after = context.computeOnClient(mc -> world(mc.gameRenderer.mainCamera(), ClientChecks.replies(sensei).getFirst()));
        Vec3 moved = after.subtract(before);
        check(Math.abs(moved.x - 2) < 0.05 && Math.abs(moved.y) < 0.05 && Math.abs(moved.z) < 0.05,
                "reply 0 moves 2 blocks with the villager: " + moved);
        server.runCommand("tp @e[type=villager,limit=1] 0.5 ~ 3.5");
        context.waitTicks(10);
    }

    /**
     * {@link BarkClientReplies}, on the test data pack's dojo, started by {@code /bark talk barks_test:dojo @p} with the sensei
     * tagged for its role and a student beside it, as {@code BarksDataCheck} starts it. On the client thread, {@code shown()}
     * gives greet's three replies under the sensei, all the player's to pick, with the ids the file names, "ready", "explain"
     * and "not_yet". {@code pick("no_such_reply")} finds no reply, and {@code pick("")} is refused
     * ({@link #pickRefusesAnEmptyId}). {@code pick("explain")} sends the pick, with no aim, and straight after it
     * {@code pick("explain")} finds the set waiting for the server's answer. The server accepts the pick: the set closes with
     * reply 1 picked, and the sensei says explain's first line. When greet's replies show again, the player becomes a
     * spectator, who may pick none of them, as their attack key picks none: {@code pick("ready")} sends nothing. Off the
     * client thread, {@code shown()} throws.
     * The villagers are discarded after, which ends the dojo, and the client forgets what is left.
     */
    private static void helper(ClientGameTestContext context, TestServerContext server, int sensei) {
        server.runOnServer(s -> entity(s, sensei).addTag("dojo_sensei"));
        server.runCommand("execute at @p run summon villager 2.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"dojo_student\"]}");
        server.runCommand("bark talk barks_test:dojo @p");
        ClientReplies.ReplySet set = waitForReplies(context, sensei);
        List<BarkShownReply> shown = context.computeOnClient(mc -> BarkClientReplies.shown());
        check(shown.stream().map(BarkShownReply::id).toList().equals(IDS), "shown() gives the dojo's three replies, with their ids: " + shown);
        check(shown.stream().map(BarkShownReply::text).toList().equals(DOJO), "with their texts: " + shown);
        check(shown.stream().allMatch(BarkShownReply::pickable), "all the player's to pick: " + shown);
        check(shown.stream().allMatch(r -> r.entity().equals(OptionalInt.of(sensei)) && r.block().isEmpty() && r.point().isEmpty()),
                "all under the sensei, " + sensei + ": " + shown);

        check(context.computeOnClient(mc -> BarkClientReplies.pick("no_such_reply")) == BarkClientReplies.Result.NOT_SHOWN,
                "pick(\"no_such_reply\") finds no reply");
        pickRefusesAnEmptyId(context);
        int sent = context.computeOnClient(mc -> ClientReplies.picksSent());
        List<Object> picks = context.computeOnClient(mc -> List.of(BarkClientReplies.pick("explain"), set.state(),
                BarkClientReplies.pick("explain")));
        check(picks.get(0) == BarkClientReplies.Result.PICKED, "pick(\"explain\") sends the pick: " + picks.get(0));
        check(picks.get(1) == ClientReplies.State.PENDING, "and the set waits for the server's answer: " + picks.get(1));
        check(picks.get(2) == BarkClientReplies.Result.NOT_PICKABLE, "so pick(\"explain\") straight after finds it not pickable: "
                + picks.get(2));
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == sent + 1, "one pick is sent");
        context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
        check(set.picked() == 1, "the server picked reply 1: " + set.picked());
        context.waitFor(mc -> bubble(sensei, EXPLAIN) != null, 60);

        ClientSpeaker key = new ClientSpeaker.OfEntity(sensei);
        context.waitFor(mc -> {
            ClientReplies.ReplySet again = ClientReplies.under(key);
            return again != null && again != set && again.state() == ClientReplies.State.OPEN;
        }, 400);
        server.runCommand("gamemode spectator @p");
        context.waitFor(mc -> mc.player != null && mc.player.isSpectator(), 40);
        List<BarkShownReply> spectating = context.computeOnClient(mc -> BarkClientReplies.shown());
        check(spectating.stream().map(BarkShownReply::id).toList().equals(IDS)
                && spectating.stream().noneMatch(BarkShownReply::pickable),
                "greet's replies show again, and a spectator may pick none: " + spectating);
        int before = context.computeOnClient(mc -> ClientReplies.picksSent());
        BarkClientReplies.Result spectatorPick = context.computeOnClient(mc -> BarkClientReplies.pick("ready"));
        check(spectatorPick == BarkClientReplies.Result.NOT_PICKABLE, "a spectator's pick(\"ready\") is refused: " + spectatorPick);
        check(context.computeOnClient(mc -> ClientReplies.picksSent()) == before, "and sends nothing");
        server.runCommand("gamemode creative @p");
        context.waitFor(mc -> mc.player != null && mc.player.isCreative(), 40);
        context.runOnClient(mc -> {
            LocalPlayer player = Objects.requireNonNull(mc.player);
            player.getAbilities().flying = false; // a spectator flies, and creative keeps it
            player.onUpdateAbilities();
            mc.gui.hud.getChat().clearMessages(false); // the game mode messages, kept out of the chat screenshot that follows
        });

        AtomicReference<Throwable> offThread = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                BarkClientReplies.shown();
            } catch (Throwable e) {
                offThread.set(e);
            }
        }, "BarksRepliesCheck off the client thread");
        thread.start();
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while shown() was called off the client thread", e);
        }
        check(offThread.get() instanceof IllegalStateException, "shown() off the client thread throws IllegalStateException: "
                + offThread.get());

        // The dojo waits at greet again; the villagers going (discarded, so no death smoke) ends it, and the client forgets
        // what is left.
        server.runOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).forEach(Entity::discard));
        context.runOnClient(mc -> {
            ClientBubbles.clear();
            ClientReplies.clear();
        });
        context.waitTicks(5);
    }

    /** Review Focus 4: an empty id names no reply, and {@code pick("")} refuses it with an IllegalArgumentException. */
    private static void pickRefusesAnEmptyId(ClientGameTestContext context) {
        Throwable thrown = context.computeOnClient(mc -> {
            try {
                BarkClientReplies.pick("");
                return null;
            } catch (RuntimeException e) {
                return e;
            }
        });
        check(thrown instanceof IllegalArgumentException, "pick(\"\") throws IllegalArgumentException: " + thrown);
    }

    /**
     * barks-replies-chat: what a player without Barks is sent for the dojo's question, handed to the client's chat as the
     * server sends it: the asking line as a chat line, then the replies, each in brackets, clickable and aqua.
     */
    private static void chat(ClientGameTestContext context) {
        hud(context, true);
        Component replies = ChatFallback.replies(DOJO.stream()
                .map(text -> new ChatFallback.Reply(Component.literal(text), ReaderValues.EMPTY, true)).toList(), 1);
        check(replies.getString().equals("[I'm ready.] [What's the test?] [Not yet.]"), "the chat replies read: " + replies.getString());
        context.runOnClient(mc -> {
            mc.gui.hud.getChat().addServerSystemMessage(ChatFallback.line(Component.literal("Villager"), Component.literal(ASK)));
            mc.gui.hud.getChat().addServerSystemMessage(replies);
        });
        context.waitTicks(2);
        screenshot(context, "barks-replies-chat");
    }

    /** The dojo: greet asks, and its replies lead to test, explain or goodbye, each a line of the sensei's, then the end. */
    private static BarkConversation dojo(MinecraftServer server, int sensei) {
        Entity s = entity(server, sensei);
        return BarkConversation.builder("greet")
                .moment(BarkMoment.builder("greet").then(s, line(ASK)).replies(BarkReplies.of(
                        reply("ready", DOJO.get(0)).goTo("test"), reply("what", DOJO.get(1)).goTo("explain"),
                        reply("not", DOJO.get(2)).goTo("goodbye"))).build())
                .moment(BarkMoment.builder("explain").then(s, line(EXPLAIN)).end().build())
                .moment(BarkMoment.builder("goodbye").then(s, line("Come back when you are.")).end().build())
                .moment(BarkMoment.builder("test").then(s, line("Then begin.")).end().build())
                .build();
    }

    /**
     * The dojo asking twice: greet asks, and "What's the test?" leads to explain, whose line, the answer, asks again with a
     * second set of replies, either of which ends it. "Not yet." ends it at once.
     */
    private static BarkConversation askTwice(MinecraftServer server, int sensei) {
        Entity s = entity(server, sensei);
        return BarkConversation.builder("greet")
                .moment(BarkMoment.builder("greet").then(s, line(ASK)).replies(BarkReplies.of(
                        reply("what", DOJO.get(1)).goTo("explain"), reply("not", DOJO.get(2)).end())).build())
                .moment(BarkMoment.builder("explain").then(s, line(EXPLAIN)).replies(BarkReplies.of(
                        reply("got", "Got it.").end(), reply("hard", "Sounds hard.").end())).build())
                .build();
    }

    /** A scene in which the sensei asks, waits at "ask" with the replies, then says one more line. */
    private static BarkScene ask(MinecraftServer server, int sensei, String question, BarkReplies replies) {
        Entity s = entity(server, sensei);
        return BarkScene.builder().then(s, line(question)).waitHere("ask", replies).then(s, line("Very well.")).build();
    }

    private static BarkReply reply(String id, String text) {
        return BarkReply.of(id, Component.literal(text));
    }

    /** Three replies in a row, the middle one, reply 1, over the speaker's head. */
    private static BarkReplies threeWays() {
        return BarkReplies.of(reply("left", "Left."), reply("up", "Up."), reply("right", "Right."));
    }

    /**
     * Aims at the middle of a speaker's reply, and puts an armour stand in front of it there, held in the air with no gravity,
     * the middle of its box this share of the way from the player's eyes to the middle of the reply, so it is under the
     * crosshair, nearer than the reply. Once the client has it, aims again, and returns its id. It isn't invisible, as an
     * invisible stand takes no hit.
     */
    private static int standInFront(ClientGameTestContext context, TestServerContext server, int speaker, int index,
                                    double share) {
        aimAt(context, speaker, index);
        Vec3 between = context.computeOnClient(mc -> Objects.requireNonNull(mc.player).getEyePosition()
                .lerp(point(mc.gameRenderer.mainCamera(), speaker, index, 0.5), share));
        int stand = server.computeOnServer(s -> {
            ArmorStand armorStand = new ArmorStand(s.overworld(), between.x, between.y, between.z);
            armorStand.setPos(between.x, between.y - armorStand.getBbHeight() / 2, between.z); // its box's middle there
            armorStand.setNoGravity(true);
            s.overworld().addFreshEntity(armorStand);
            return armorStand.getId();
        });
        context.waitFor(mc -> mc.level != null && mc.level.getEntity(stand) != null, 20);
        context.waitTicks(3);
        aimAt(context, speaker, index);
        return stand;
    }

    /** A line of the sensei's, named so, with a short hold, so the replies come soon. */
    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).speakerName(Component.literal("Sensei")).duration(20).build();
    }

    /** Turns the player on the server, at the spot the checks start from, to face the villager. */
    private static void look(TestServerContext server) {
        server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
    }

    /** Waits until the client shows a set of replies under the entity, and returns it. */
    private static ClientReplies.ReplySet waitForReplies(ClientGameTestContext context, int speaker) {
        return waitForReplies(context, new ClientSpeaker.OfEntity(speaker));
    }

    /** Waits until the client shows a set of replies under the speaker, and returns it. */
    private static ClientReplies.ReplySet waitForReplies(ClientGameTestContext context, ClientSpeaker speaker) {
        context.waitFor(mc -> ClientReplies.under(speaker) != null, 400);
        return Objects.requireNonNull(context.computeOnClient(mc -> ClientReplies.under(speaker)));
    }

    /** Turns the player to look at a point of the level. */
    private static void lookAt(ClientGameTestContext context, Vec3 target) {
        context.runOnClient(mc -> {
            LocalPlayer player = Objects.requireNonNull(mc.player);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
            player.yRotO = player.getYRot();
            player.xRotO = player.getXRot();
        });
    }

    /** Where a reply's anchor, the middle of its box's bottom edge, is in the level, by the camera of the frame it was drawn in. */
    private static Vec3 world(Camera camera, BubbleRenderState reply) {
        return ClientChecks.world(camera, reply, 0);
    }

    /**
     * Where a point of a speaker's reply's box is in the level, by the last frame: on its middle line, this share of the way
     * up from its bottom edge, where {@link ClientChecks#aimAt} aims; 0.5 for its middle. Called on the client thread.
     */
    private static Vec3 point(Camera camera, int speaker, int index, double up) {
        BubbleRenderState reply = ClientChecks.replies(speaker).stream().filter(r -> r.reply() == index).findFirst().orElseThrow();
        return ClientChecks.world(camera, reply, reply.painted().bottom() * reply.scale() * up);
    }

    /**
     * Where the line of sight from the camera to a point of a speaker's reply ({@link #point}) crosses a plane of the level
     * at this z, by the last frame. Called on the client thread.
     */
    private static Vec3 crossing(Camera camera, int speaker, int index, double up, double z) {
        Vec3 eye = camera.position();
        Vec3 target = point(camera, speaker, index, up);
        return eye.lerp(target, (z - eye.z) / (target.z - eye.z));
    }

    /** How far to the right of the view a reply's anchor is, in blocks. */
    private static double across(Camera camera, BubbleRenderState reply) {
        Vector3fc left = camera.leftVector();
        Vec3 at = reply.anchor();
        return -(at.x * left.x() + at.y * left.y() + at.z * left.z());
    }

    /** The top of a reply's box above the speaker's anchor, in font pixels. */
    private static int top(BubbleRenderState reply) {
        return Math.round(reply.lift() + reply.painted().bottom() * reply.scale());
    }

    /** The speaker's replies in the last frame, in order. */
    private static List<BubbleRenderState> replies(ClientGameTestContext context, int speaker) {
        return context.computeOnClient(mc -> ClientChecks.replies(speaker));
    }

    /** The asking bubble of a set, in the last frame. */
    private static BubbleRenderState asking(ClientGameTestContext context, int speaker, ClientReplies.ReplySet set) {
        List<BubbleRenderState> asking = states(context, speaker).stream()
                .filter(s -> s.reply() < 0 && s.lineId() == set.askingLineId()).toList();
        check(asking.size() == 1, "the asking bubble is drawn: " + asking.size());
        return asking.getFirst();
    }

    /** The entity's bubble of a line, or null. Called on the client thread. */
    private static SpeakerBubbles.@Nullable Entry<ClientBubble> entry(int speaker, int lineId) {
        return ClientBubbles.forEntity(speaker).stream().filter(e -> e.lineId() == lineId).findFirst().orElse(null);
    }

    /** The entity's bubble that reads a text, or null. Called on the client thread. */
    private static SpeakerBubbles.@Nullable Entry<ClientBubble> bubble(int speaker, String text) {
        return ClientBubbles.forEntity(speaker).stream().filter(e -> e.bubble().line().plainText().equals(text)).findFirst()
                .orElse(null);
    }

    /** Whether a reply is drawn lit: whole, its band 1 in gold. */
    private static boolean drawnLit(BubbleRenderState reply) {
        return reply.painted().lit() && reply.strength() == 1f && reply.alpha() > 0.99f
                && reply.painted().rects().stream().anyMatch(rect -> rect.argb() == AIMED_GOLD);
    }

    /** Whether a reply is drawn unlit, at half strength ({@link ReplyLayout#DIMMED}), with no gold. */
    private static boolean drawnDimmed(BubbleRenderState reply) {
        return !reply.painted().lit() && reply.strength() == ReplyLayout.DIMMED
                && reply.painted().rects().stream().noneMatch(rect -> rect.argb() == AIMED_GOLD);
    }

    /** Whether a reply that has arrived, near its speaker, is drawn at half its opacity. */
    private static boolean atHalfStrength(BubbleRenderState reply) {
        return Math.abs(reply.alpha() - ReplyLayout.DIMMED) < 0.01f;
    }

    /** Stops the clock at a tick and draws a frame there. */
    private static void freeze(ClientGameTestContext context, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
    }

    /** Waits until the scene is over on the server, then forgets the bubbles it left lingering on the client. */
    private static void done(ClientGameTestContext context, TestServerContext server, BarkSceneHandle scene) {
        context.waitFor(mc -> scene.isDone(), 400);
        context.waitTicks(2);
        context.runOnClient(mc -> {
            ClientBubbles.unfreeze();
            ClientBubbles.clear();
            ClientReplies.clear();
        });
    }

    private static float health(TestServerContext server, int entity) {
        return server.computeOnServer(s -> ((LivingEntity) entity(s, entity)).getHealth());
    }

    /** The y of the ground the villager and the player stand on: the block above the grass. */
    private static int ground(TestServerContext server, int sensei) {
        return server.computeOnServer(s -> entity(s, sensei).blockPosition().getY());
    }

    /**
     * Puts the player in a hole a block deep, just in front of the villager: their eyes 0.62 above the ground, their middle
     * a block from the villager's. Looking up at a reply in the lowest row, near its bottom edge ({@link #LOW}), the line of
     * sight goes through the villager's head before it reaches the reply's plane, so the villager is vanilla's target,
     * nearer than the reply.
     */
    private static void intoTheHole(ClientGameTestContext context, TestServerContext server, int ground) {
        server.runCommand("setblock 0 " + (ground - 1) + " 2 minecraft:air");
        server.runCommand("tp @p 0.5 " + (ground - 1) + " 2.5 0 -50");
        context.waitTicks(5);
    }

    /** Takes the player out of the hole, back to where the checks start, facing the villager, and fills the hole. */
    private static void outOfTheHole(ClientGameTestContext context, TestServerContext server, int ground) {
        server.runCommand("tp @p 0.5 " + ground + " 0.5 0 0");
        server.runCommand("setblock 0 " + (ground - 1) + " 2 minecraft:grass_block");
        context.waitTicks(5);
    }

    /**
     * Checks that vanilla's target is the villager, under the crosshair in front of the reply aimed at: nearer than the
     * reply's plane along the line of sight. The reply is within reach and seen, so it takes the attack all the same: as it
     * would from any mob in front of it if the click picks it, and else as the villager is its speaker.
     */
    private static void checkTheSpeakerIsInFront(ClientGameTestContext context, int sensei, ReplyAim.Aimed aimed) {
        boolean onTheVillager = context.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity().getId() == sensei);
        check(onTheVillager, "vanilla's target is the villager: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        double distance = target(context);
        double depth = depth(context, aimed);
        check(distance < depth, "nearer than the reply: " + distance + " against " + depth);
        check(aimed.withinReach() && seen(context, aimed), "the reply is within reach and seen: " + aimed);
    }

    /**
     * Whether the player sees the reply aimed at, where the line of sight meets it at this tick, as the attack key finds it
     * ({@link ReplyAim#seen}).
     */
    private static boolean seen(ClientGameTestContext context, ReplyAim.Aimed aimed) {
        return context.computeOnClient(mc -> ReplyAim.seen(mc, aimed));
    }

    /** How far along the line of sight at this tick the plane of the reply aimed at is ({@link ReplyAim#depth}). */
    private static double depth(ClientGameTestContext context, ReplyAim.Aimed aimed) {
        return context.computeOnClient(mc -> ReplyAim.depth(mc, aimed));
    }

    /**
     * Whether vanilla draws its outline of the block under the crosshair this frame, as the outline event's listeners decide:
     * Barks's hides it while the attack would go to a reply ({@link ClientReplies#takesTheAttack}). The event is asked with
     * no context and no outline, which Barks's listener doesn't read; no other mod here listens to it.
     */
    private static boolean outlineShows(ClientGameTestContext context) {
        return context.computeOnClient(mc -> LevelRenderEvents.BEFORE_BLOCK_OUTLINE.invoker().beforeBlockOutline(null, null));
    }

    /** How far along the line of sight at this tick vanilla's target is, under the crosshair ({@link ReplyAim#distance}). */
    private static double target(ClientGameTestContext context) {
        return context.computeOnClient(mc -> ReplyAim.distance(mc, Objects.requireNonNull(mc.hitResult).getLocation()));
    }

    /** Puts up a wall of this block behind the villager, 8 wide and 5 high, and returns how many of its blocks are dirt. */
    private static int wall(TestServerContext server, int ground, String block) {
        return wall(server, ground, WALL_Z, block);
    }

    /** Puts up a wall of this block at this z, 8 wide and 5 high, and returns how many of its blocks are dirt. */
    private static int wall(TestServerContext server, int ground, int z, String block) {
        server.runCommand("fill -3 " + ground + " " + z + " 4 " + (ground + 4) + " " + z + " " + block);
        return wall(server, ground, z);
    }

    /** How many blocks of the wall behind the villager are dirt. */
    private static int wall(TestServerContext server, int ground) {
        return wall(server, ground, WALL_Z);
    }

    /** How many blocks of the wall at this z are dirt. */
    private static int wall(TestServerContext server, int ground, int z) {
        return server.computeOnServer(s -> {
            int count = 0;
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(-3, ground, z), new BlockPos(4, ground + 4, z))) {
                if (s.overworld().getBlockState(pos).is(Blocks.DIRT)) {
                    count++;
                }
            }
            return count;
        });
    }

    /** Takes the wall behind the villager down, and the grass it covered, which may have turned to dirt, grows back. */
    private static void noWall(TestServerContext server, int ground) {
        noWall(server, ground, WALL_Z);
    }

    /** Takes the wall at this z down, and the grass it covered, which may have turned to dirt, grows back. */
    private static void noWall(TestServerContext server, int ground, int z) {
        wall(server, ground, z, "minecraft:air");
        server.runCommand("fill -3 " + (ground - 1) + " " + z + " 4 " + (ground - 1) + " " + z + " minecraft:grass_block");
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static Entity entity(MinecraftServer server, int id) {
        return Objects.requireNonNull(server.overworld().getEntity(id));
    }
}
