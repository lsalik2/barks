package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hex;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.near;
import static net.slk.barks.test.ClientChecks.over;
import static net.slk.barks.test.ClientChecks.pixel;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.rgb;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.screenshotImage;
import static net.slk.barks.test.ClientChecks.states;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.joml.Vector2i;

/**
 * The test mod's effects ({@link BarksTestClient}), for review by eye: screenshots (in build/run/clientGameTest/screenshots)
 * of two villagers side by side, 4 blocks away, each taken with the bubble clock stopped at a chosen tick. The two say their
 * lines on the same tick. The left one's line has the effect; the right one says the same line the way a client without the
 * effects shows it: the same words without the tag, or the emotion's {@code _plain} twin, with its fallbacks in place.
 * <ul>
 *   <li>{@code effects-jitter}: a word in {@code <barks_test:jitter>}, its letters shifted a pixel this way and that and one
 *       swapped for a symbol, against the same words standing still;
 *   <li>{@code effects-glow}: a word in {@code <barks_test:glow>}, gold with a faint halo, against the same words in white;
 *   <li>{@code effects-glow-halo}: a full block and a word in the glow, the halo showing round the block, against the same
 *       words in white;
 *   <li>{@code effects-glow-see-through}: the same, with see-through on, shown through a stone wall;
 *   <li>{@code effects-flicker}: {@code barks_test:flickering} after its arrival, on a tick its flicker dims the bubble,
 *       against its twin, bobbing at full strength;
 *   <li>{@code effects-static}: {@code barks_test:static_arrival} 6 ticks into its arrival, its box a quarter open and
 *       shaken sideways, against its twin popping in;
 *   <li>{@code effects-crackle}: {@code barks_test:crackling} after its arrival, a zigzag along its top and sides, against
 *       its twin's spiky edge;
 *   <li>{@code barks-effect-runaway}: the left villager alone, after a word in {@code <barks_test:runaway>} ran out of
 *       stack drawing its extras, the word in the tag's fallback.
 * </ul>
 * Each picture checks that its effect was called and drew what it shows; the two with the block also read their pixels,
 * to check that the extras sit behind the letters. First, a line in the test pack's emotion {@code barks_test:effects}
 * checks that the client resolved its three custom moves, with the file's settings and fallbacks, and can draw each.
 * Nothing may log an exception but the runaway's, as the guard switches it off.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksEffectsCheck implements FabricClientGameTest {
    private static final String LEFT = "@e[tag=effects_left]";
    private static final String RIGHT = "@e[tag=effects_right]";
    /** Where the two villagers stand, 4 blocks ahead: the player faces south, so east, the higher x, is on the left. */
    private static final double LEFT_X = 3.0;
    private static final double RIGHT_X = -2.0;
    /** How long after a line has arrived and typed its last letter its picture is taken, so every letter has settled. */
    private static final int SETTLE = 8;
    private static final String JITTER_WORD = "wrong";
    private static final String JITTER_PLAIN = "Something is wrong here";
    private static final String JITTER_LINE = "Something is <barks_test:jitter>wrong</barks_test:jitter> here";
    private static final String GLOW_WORD = "energy";
    private static final String GLOW_PLAIN = "Full of energy!";
    private static final String GLOW_LINE = "Full of <barks_test:glow>energy</barks_test:glow>!";
    private static final int GLOW_RGB = 0xFFE066;
    /**
     * A full block, {@code █}, which the game's font draws as a square of 8 pixels: the whole of its glyph's cell, but for
     * the column of space after it.
     */
    private static final String BLOCK = "\u2588";
    private static final String BLOCK_PLAIN = "Full of " + BLOCK + " energy!";
    private static final String BLOCK_LINE = "Full of <barks_test:glow>" + BLOCK + " energy</barks_test:glow>!";
    /** How far a colour read from a screenshot may be from the one expected, in each of red, green and blue, of 255. */
    private static final int TOLERANCE = 8;
    /**
     * The command that fills the wall {@code extrasBehindLetters} puts up, with the block named after it: 3 blocks high and
     * 9 wide, 2.5 blocks ahead, so it hides both villagers' bubbles.
     */
    private static final String WALL = "execute at @p run fill ~-4 ~ ~2.5 ~4 ~2 ~2.5 ";
    private static final String RUNAWAY_LINE = "<barks_test:runaway>Run</barks_test:runaway> away";
    /**
     * What the game's check of the level's pose stack says when a push was never popped, and so the test mod's, which makes
     * it after Barks's submits ({@link BarksTestClient}).
     */
    private static final String POSE_STACK_NOT_EMPTY = "Pose stack not empty";

    /** The two villagers, by entity id. */
    private record Cast(int left, int right) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksEffectsCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            // Facing south, at two villagers 4 blocks off that face back; first person with the HUD hidden.
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run summon villager " + LEFT_X + " ~ 4.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"effects_left\"]}");
            server.runCommand("execute at @p run summon villager " + RIGHT_X + " ~ 4.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"effects_right\"]}");
            Cast cast = server.computeOnServer(s -> new Cast(tagged(s, "effects_left"), tagged(s, "effects_right")));
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            configure(context, c -> {});
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            dataEmotion(context, server, cast);
            jitter(context, server, cast);
            glow(context, server, cast);
            extrasBehindLetters(context, singleplayer, cast);
            flicker(context, server, cast);
            staticArrival(context, server, cast);
            crackle(context, server, cast);
            runawayEffect(context, server, cast, thrown);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        List<String> seen = thrown.seen().stream().filter(e -> !runawayOff(e)).toList();
        check(seen.isEmpty(), "no exception is logged but the runaway's: " + seen);
    }

    /**
     * What the client made of a line in {@code barks_test:effects}: the emotion it resolved, and the moves it can draw.
     *
     * @param emotion the bubble's emotion
     * @param moves   the custom moves the client can draw for the line
     */
    private record Resolved(BarkEmotion emotion, CustomMoves moves) {}

    /**
     * A line in the test pack's {@code barks_test:effects}: the client resolved the emotion the server sent with the file's
     * three custom moves, their settings and their fallbacks, and can draw each move, the arrival timed by the file's ticks
     * and the flicker at the file's speed.
     */
    private static void dataEmotion(ClientGameTestContext context, TestServerContext server, Cast cast) {
        server.runCommand("bark say " + LEFT + " " + quoted("Testing, one, two.") + " {emotion:\"barks_test:effects\",duration:200}");
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).size() == 1, 100);
        Resolved resolved = context.computeOnClient(mc -> {
            ClientBubble bubble = ClientBubbles.forEntity(cast.left()).getLast().bubble();
            return new Resolved(bubble.emotion(), bubble.motion().moves());
        });
        BarkEmotion emotion = resolved.emotion();
        check(emotion.id().equals(BarksTestContent.EFFECTS), "the line is in barks_test:effects: " + emotion.id());
        check(emotion.custom(BarkEffect.Kind.ARRIVAL).equals(Optional.of(
                        BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, BarksTestContent.STATIC).setting(BarkEffect.TICKS, 12)))
                        && emotion.custom(BarkEffect.Kind.BUBBLE_MOTION).equals(Optional.of(
                        BarkCustomMove.of(BarkEffect.Kind.BUBBLE_MOTION, BarksTestContent.FLICKER).setting("speed", 3)))
                        && emotion.custom(BarkEffect.Kind.EDGE).equals(Optional.of(
                        BarkCustomMove.of(BarkEffect.Kind.EDGE, BarksTestContent.CRACKLE))),
                "the client resolved the file's three custom moves with their settings: " + emotion);
        check(emotion.arrival().equals(BarkArrival.pop().ticks(6)) && emotion.bubbleMotion().equals(BarkBubbleMotion.bob().amount(2))
                && emotion.edge().equals(BarkEdge.spiky()), "with the file's fallbacks: " + emotion);
        CustomMoves moves = resolved.moves();
        check(moves.arrival() != null && moves.arrival().ticks() == 12, "the client draws the static arrival, for the file's 12 ticks");
        check(moves.bubbleMotion() != null && moves.bubbleMotion().settings().get("speed") == 3f,
                "the client draws the flicker, at the file's speed 3");
        check(moves.edge() != null, "the client draws the crackle");
        server.runCommand("bark stop " + LEFT);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty(), 100);
    }

    /**
     * {@code effects-jitter}: on the first tick after the lines have settled where the jitter swaps a letter, the word in the
     * tag is jittered and has a letter swapped, and nothing else on either side is.
     */
    private static void jitter(ClientGameTestContext context, TestServerContext server, Cast cast) {
        int before = BarksTestClient.JITTER_CALLS.get();
        int first = JITTER_PLAIN.indexOf(JITTER_WORD);
        int last = first + JITTER_WORD.length() - 1;
        long start = sayBoth(context, server, cast, quoted(JITTER_LINE) + " {duration:200}", quoted(JITTER_PLAIN) + " {duration:200}");
        long tick = start + settled(context, cast) + SETTLE;
        freeze(context, cast, tick);
        for (int tries = 1; !context.computeOnClient(mc -> swapped(states(cast.left()).getFirst(), first, last)); tries++) {
            check(tries < 6, "the jitter swaps a letter of its word on one tick in 6");
            freeze(context, cast, ++tick);
        }
        boolean moved = context.computeOnClient(mc -> moved(states(cast.left()).getFirst(), first, last));
        check(moved, "the jitter shifts or swaps the letters of its word, and no other");
        boolean still = context.computeOnClient(mc -> moved(states(cast.right()).getFirst(), 0, -1));
        check(still, "the line without the tag has no letter shifted or swapped");
        rose(BarksTestClient.JITTER_CALLS, before, "the jitter");
        screenshot(context, "effects-jitter");
        stopBoth(context, server, cast);
    }

    /** {@code effects-glow}: once the lines have settled, the word in the tag is gold, and nothing else on either side is. */
    private static void glow(ClientGameTestContext context, TestServerContext server, Cast cast) {
        int before = BarksTestClient.GLOW_CALLS.get();
        int extrasBefore = BarksTestClient.EXTRAS_CALLS.get();
        int first = GLOW_PLAIN.indexOf(GLOW_WORD);
        int last = first + GLOW_WORD.length() - 1;
        long start = sayBoth(context, server, cast, quoted(GLOW_LINE) + " {duration:200}", quoted(GLOW_PLAIN) + " {duration:200}");
        freeze(context, cast, start + settled(context, cast) + SETTLE);
        boolean gold = context.computeOnClient(mc -> gold(states(cast.left()).getFirst(), first, last));
        check(gold, "the glow colours the letters of its word, and no other");
        boolean white = context.computeOnClient(mc -> gold(states(cast.right()).getFirst(), 0, -1));
        check(white, "the line without the tag has no letter in the glow's colour");
        rose(BarksTestClient.GLOW_CALLS, before, "the glow");
        screenshot(context, "effects-glow");
        rose(BarksTestClient.EXTRAS_CALLS, extrasBefore, "the glow's extras");
        stopBoth(context, server, cast);
    }

    /**
     * {@code effects-glow-halo} and {@code effects-glow-see-through}: the glow's extras sit behind its letters, as far as
     * Barks promises it, read from the screenshots' pixels. The left villager's glow starts at a full block, {@code █}, a
     * square of 8 font pixels: its middle is covered by the block and by each of the four copies of it the glow draws a
     * pixel off it, and the column of pixels just left of it by one copy alone. Each point is placed from the frame's
     * layout and found in the screenshot through the frame's camera. With see-through off, the halo rings the block without
     * tinting it: just left of it, the pixel is the halo's colour laid over the box's fill, as read two font pixels further
     * left, and the block's middle keeps the glow's colour. Then, behind a stone wall with see-through on, where extras
     * aren't promised to land behind the letters but a copy of a letter's own character is, the block's middle keeps the
     * glow's colour, with no halo laid over it.
     */
    private static void extrasBehindLetters(ClientGameTestContext context, TestSingleplayerContext singleplayer, Cast cast) {
        TestServerContext server = singleplayer.getServer();
        int block = BLOCK_PLAIN.indexOf(BLOCK);
        long start = sayBoth(context, server, cast, quoted(BLOCK_LINE) + " {duration:200}", quoted(BLOCK_PLAIN) + " {duration:200}");
        freeze(context, cast, start + settled(context, cast) + SETTLE);
        boolean whole = context.computeOnClient(mc -> {
            BubbleRenderState state = states(cast.left()).getFirst();
            return state.alpha() > 0.99f && state.occlusion() == 1f && (state.colors()[block] & 0xFFFFFF) == GLOW_RGB;
        });
        check(whole, "the glowing bubble is drawn whole and unfaded, its block in the glow's colour");

        Spots halo = spots(context, cast, block, "effects-glow-halo");
        float haloAlpha = (BarksTestClient.HALO >>> 24) / 255f;
        int expected = over(BarksTestClient.HALO, haloAlpha, halo.fill());
        check(near(halo.outside(), expected, TOLERANCE), String.format(Locale.ROOT, "with see-through off, the halo shows just "
                + "left of the block: %s, the halo's %s at %.2f over the fill's %s, within %d, got %s", hex(expected),
                hex(BarksTestClient.HALO), haloAlpha, hex(halo.fill()), TOLERANCE, halo));
        check(near(halo.middle(), GLOW_RGB, TOLERANCE), "with see-through off, the halo rings the block without tinting it: "
                + "the block's middle, which its four copies cover too, keeps the glow's " + hex(GLOW_RGB) + ", within "
                + TOLERANCE + ", got " + halo);

        wall(context, singleplayer, true);
        configure(context, c -> c.seeThroughWalls = true);
        Spots through = spots(context, cast, block, "effects-glow-see-through");
        check(near(through.middle(), GLOW_RGB, TOLERANCE), "with see-through on, behind a wall, the block's middle, which its own "
                + "copies cover too, keeps the glow's " + hex(GLOW_RGB) + ", within " + TOLERANCE + ", not the halo's over it, got "
                + through);
        configure(context, c -> {});
        wall(context, singleplayer, false);
        stopBoth(context, server, cast);
    }

    /** Puts {@link #WALL} up, or takes it down, and waits until the client has the change and has drawn it. */
    private static void wall(ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean up) {
        Block block = up ? Blocks.STONE : Blocks.AIR;
        singleplayer.getServer().runCommand(WALL + (up ? "minecraft:stone" : "minecraft:air"));
        BlockPos middle = context.computeOnClient(mc -> Objects.requireNonNull(mc.player).blockPosition().offset(0, 1, 3));
        context.waitFor(mc -> Objects.requireNonNull(mc.level).getBlockState(middle).is(block), 100);
        singleplayer.getConnection().waitForChunksRender();
    }

    /**
     * Three pixels of the left villager's glowing block in a screenshot, each as 0xRRGGBB: its middle; the one half a font
     * pixel left of its left edge, which one copy covers and the block doesn't; and the box's fill two font pixels further
     * left, in the space before the block, which nothing draws on.
     *
     * @param middleAt where the middle is in the screenshot, in its pixels from the top-left
     */
    private record Spots(Vector2i middleAt, int middle, int outside, int fill) {
        @Override
        public String toString() {
            return "middle " + hex(middle) + " at " + middleAt.x + ", " + middleAt.y + ", outside " + hex(outside) + ", fill "
                    + hex(fill);
        }
    }

    /** Takes a screenshot and reads the left villager's block's three pixels in it, as {@link Spots}. */
    private static Spots spots(ClientGameTestContext context, Cast cast, int block, String name) {
        try (NativeImage image = screenshotImage(context, name)) {
            int width = image.getWidth();
            int height = image.getHeight();
            Vector2i[] at = context.computeOnClient(mc -> {
                BubbleRenderState state = states(cast.left()).getFirst();
                float left = state.glyphX()[block];
                float side = state.text().layout().advance(block) - 1; // the advance has a pixel of space after the glyph
                float middle = state.glyphY()[block] + (state.text().lineHeight() - 1) / 2f;
                return new Vector2i[] {pixel(mc, state, left + side / 2, middle, width, height),
                        pixel(mc, state, left - 0.5f, middle, width, height), pixel(mc, state, left - 2.5f, middle, width, height)};
            });
            return new Spots(at[0], rgb(image, at[0]), rgb(image, at[1]), rgb(image, at[2]));
        }
    }

    /**
     * {@code effects-flicker}: on the first tick after the lines have settled where the flicker dims, the flickering bubble
     * is drawn at {@link BarksTestClient#DIM} of its twin's opacity.
     */
    private static void flicker(ClientGameTestContext context, TestServerContext server, Cast cast) {
        int before = BarksTestClient.FLICKER_CALLS.get();
        long start = sayTwins(context, server, cast, BarksTestContent.FLICKERING, "Is the lamp flickering?");
        long tick = start + settled(context, cast) + SETTLE;
        freeze(context, cast, tick);
        for (int tries = 1; !context.computeOnClient(mc -> alphaRatio(cast) < 0.9f); tries++) {
            check(tries < 3, "the flicker dims on one tick in 3");
            freeze(context, cast, ++tick);
        }
        float ratio = context.computeOnClient(mc -> alphaRatio(cast));
        check(Math.abs(ratio - BarksTestClient.DIM) < 0.01f, String.format(Locale.ROOT,
                "the flickering bubble is drawn at %.2f of its twin's opacity: %.3f", BarksTestClient.DIM, ratio));
        usesCustom(context, cast, BarkEffect.Kind.BUBBLE_MOTION, moves -> moves.bubbleMotion() != null);
        rose(BarksTestClient.FLICKER_CALLS, before, "the flicker");
        screenshot(context, "effects-flicker");
        stopBoth(context, server, cast);
    }

    /**
     * {@code effects-static}: 6 ticks into the 16 of the static arrival, its box shows a quarter open, while its twin's box is
     * whole.
     */
    private static void staticArrival(ClientGameTestContext context, TestServerContext server, Cast cast) {
        int before = BarksTestClient.STATIC_CALLS.get();
        long start = sayTwins(context, server, cast, BarksTestContent.STATIC_ARRIVAL, "Can you hear me now?");
        freeze(context, cast, start + 6);
        float[] open = context.computeOnClient(mc -> new float[] {
                states(cast.left()).getFirst().painted().box().heightOpen(), states(cast.right()).getFirst().painted().box().heightOpen()});
        check(open[0] == 0.25f && open[1] == 1f, "6 ticks in, the static box is a quarter open and its twin's whole: "
                + open[0] + " and " + open[1]);
        usesCustom(context, cast, BarkEffect.Kind.ARRIVAL, moves -> moves.arrival() != null);
        rose(BarksTestClient.STATIC_CALLS, before, "the static arrival");
        screenshot(context, "effects-static");
        stopBoth(context, server, cast);
    }

    /** {@code effects-crackle}: once the lines have settled, the crackling box has the crackle, and its twin a spiky edge. */
    private static void crackle(ClientGameTestContext context, TestServerContext server, Cast cast) {
        int before = BarksTestClient.CRACKLE_CALLS.get();
        long start = sayTwins(context, server, cast, BarksTestContent.CRACKLING, "Careful, it's charged!");
        freeze(context, cast, start + settled(context, cast) + SETTLE);
        boolean[] edges = context.computeOnClient(mc -> new boolean[] {
                states(cast.left()).getFirst().painted().box().customEdge() != null,
                states(cast.right()).getFirst().painted().box().customEdge() == null
                        && states(cast.right()).getFirst().painted().box().edge().move() == BarkEdge.Move.SPIKY});
        check(edges[0] && edges[1], "the crackling box has the crackle, and its twin's the spiky edge");
        usesCustom(context, cast, BarkEffect.Kind.EDGE, moves -> moves.edge() != null);
        rose(BarksTestClient.CRACKLE_CALLS, before, "the crackle");
        screenshot(context, "effects-crackle");
        stopBoth(context, server, cast);
    }

    /**
     * {@code barks-effect-runaway}: a second after the left villager's line shows, the word in {@code <barks_test:runaway>}
     * draws copies of its first letter without end, each from the one before, until the stack runs out inside Barks's
     * drawing of a copy. The guard switches the effect off, and the level's pose stack is left as Barks found it, so the
     * test mod's check after Barks's submits logs no "Pose stack not empty", the client runs on, and the bubble is still
     * drawn.
     */
    private static void runawayEffect(ClientGameTestContext context, TestServerContext server, Cast cast, ThrownCollector thrown) {
        int before = BarksTestClient.RUNAWAY_CALLS.get();
        server.runCommand("bark say " + LEFT + " " + quoted(RUNAWAY_LINE) + " {duration:60}");
        context.waitTicks(40);
        // First that the overflow happened, so the pose stack is read after it, not before.
        rose(BarksTestClient.RUNAWAY_CALLS, before, "the runaway");
        boolean off = context.computeOnClient(mc -> !EffectGuard.on(BarksTestContent.RUNAWAY));
        check(off && thrown.seen().stream().anyMatch(BarksEffectsCheck::runawayOff),
                "the runaway ran out of stack, and the guard switched it off: " + thrown.seen());
        boolean running = context.computeOnClient(Minecraft::isRunning);
        List<String> unbalanced = thrown.seen().stream().filter(e -> e.contains(POSE_STACK_NOT_EMPTY)).toList();
        check(running && unbalanced.isEmpty(), "the client runs on, and no frame ended with its pose stack not empty: " + unbalanced);
        int drawn = context.computeOnClient(mc -> states(cast.left()).size());
        check(drawn == 1, "the last frame still holds the runaway's bubble: " + drawn + " drawn");
        screenshot(context, "barks-effect-runaway");
        server.runCommand("bark stop " + LEFT);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty(), 100);
    }

    /** Whether a collected exception is the guard switching the runaway off for running out of stack. */
    private static boolean runawayOff(String seen) {
        return seen.startsWith("barks: Barks switched off the effect " + BarksTestContent.RUNAWAY + ":")
                && seen.endsWith("(" + StackOverflowError.class.getName() + ")");
    }

    /**
     * Has the left villager say one line and the right one another, with the clock stopped before they show, so both show
     * on the same tick, and returns that tick.
     */
    private static long sayBoth(ClientGameTestContext context, TestServerContext server, Cast cast, String left, String right) {
        long start = context.computeOnClient(mc -> {
            ClientBubbles.freezeAt(ClientBubbles.now());
            return ClientBubbles.now();
        });
        server.runCommand("bark say " + LEFT + " " + left);
        server.runCommand("bark say " + RIGHT + " " + right);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).size() == 1 && ClientBubbles.forEntity(cast.right()).size() == 1, 100);
        long[] starts = context.computeOnClient(mc -> new long[] {
                ClientBubbles.forEntity(cast.left()).getLast().timeline().start(),
                ClientBubbles.forEntity(cast.right()).getLast().timeline().start()});
        check(starts[0] == start && starts[1] == start, "both lines show on the stopped tick " + start + ": "
                + starts[0] + " and " + starts[1]);
        return start;
    }

    /** Has the left villager say a line in an emotion, and the right one the same line in its twin, as {@link #sayBoth}. */
    private static long sayTwins(ClientGameTestContext context, TestServerContext server, Cast cast, Identifier emotion, String line) {
        return sayBoth(context, server, cast, quoted(line) + " {emotion:\"" + emotion + "\",duration:200}",
                quoted(line) + " {emotion:\"" + BarksTestContent.plain(emotion) + "\",duration:200}");
    }

    /** The ticks after showing by which both villagers' lines have arrived and typed their last letter, rounded up. */
    private static long settled(ClientGameTestContext context, Cast cast) {
        return context.computeOnClient(mc -> Math.max(settled(cast.left()), settled(cast.right())));
    }

    /** The ticks after showing by which the speaker's newest line has arrived and typed its last letter, rounded up. */
    private static long settled(int speaker) {
        SpeakerBubbles.Entry<ClientBubble> entry = ClientBubbles.forEntity(speaker).getLast();
        BubbleTimeline timeline = entry.timeline();
        ClientBubble bubble = entry.bubble();
        double typed = timeline.typingStart() - timeline.start() + bubble.schedule().time(bubble.line().glyphs().size() - 1);
        return (long) Math.ceil(Math.max(typed, bubble.motion().arrivalTicks(false)));
    }

    /** Stops the clock at a tick, draws a frame, and checks that each villager's one bubble is drawn. */
    private static void freeze(ClientGameTestContext context, Cast cast, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
        int[] drawn = context.computeOnClient(mc -> new int[] {states(cast.left()).size(), states(cast.right()).size()});
        check(drawn[0] == 1 && drawn[1] == 1, "each villager's bubble is drawn: " + drawn[0] + " and " + drawn[1]);
    }

    /** Lets the clock run again, stops both villagers and waits until their bubbles are gone. */
    private static void stopBoth(ClientGameTestContext context, TestServerContext server, Cast cast) {
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        server.runCommand("bark stop " + LEFT);
        server.runCommand("bark stop " + RIGHT);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty() && ClientBubbles.forEntity(cast.right()).isEmpty(), 100);
    }

    /** Checks that an effect was called since a count was taken. */
    private static void rose(AtomicInteger calls, int before, String effect) {
        int now = calls.get();
        check(now > before, effect + " was called: " + before + " calls before the picture, " + now + " after");
    }

    /**
     * Checks that the left villager's line draws its emotion's custom move for a part, and that the right one's twin has
     * none, only the fallback.
     */
    private static void usesCustom(ClientGameTestContext context, Cast cast, BarkEffect.Kind part,
            Predicate<CustomMoves> drawn) {
        boolean[] uses = context.computeOnClient(mc -> {
            ClientBubble left = ClientBubbles.forEntity(cast.left()).getLast().bubble();
            ClientBubble right = ClientBubbles.forEntity(cast.right()).getLast().bubble();
            return new boolean[] {left.emotion().custom(part).isPresent() && drawn.test(left.motion().moves()),
                    right.emotion().custom(part).isEmpty()};
        });
        check(uses[0] && uses[1], "the left line draws its custom " + part + ", and its twin has only the fallback");
    }

    /**
     * Whether a letter between {@code first} and {@code last} is drawn in another letter's place this frame. Called on the
     * client thread.
     */
    private static boolean swapped(BubbleRenderState state, int first, int last) {
        GlyphPose[] poses = state.poses();
        for (int i = first; i <= last; i++) {
            if (poses[i].glyph >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether, this frame, some letter between {@code first} and {@code last} is shifted or swapped and no letter outside
     * them is: with {@code last} below {@code first}, whether no letter is. Called on the client thread.
     */
    private static boolean moved(BubbleRenderState state, int first, int last) {
        GlyphPose[] poses = state.poses();
        int glyphs = state.text().glyphs().length;
        boolean inside = last < first;
        for (int i = 0; i < glyphs; i++) {
            boolean moves = poses[i].dx != 0 || poses[i].dy != 0 || poses[i].glyph >= 0;
            if (i >= first && i <= last) {
                inside |= moves;
            } else if (moves) {
                return false;
            }
        }
        return inside;
    }

    /**
     * Whether every letter between {@code first} and {@code last} is in the glow's colour this frame and no other letter is:
     * with {@code last} below {@code first}, whether no letter is. Called on the client thread.
     */
    private static boolean gold(BubbleRenderState state, int first, int last) {
        int[] colors = state.colors();
        int glyphs = state.text().glyphs().length;
        for (int i = 0; i < glyphs; i++) {
            if (((colors[i] & 0xFFFFFF) == GLOW_RGB) != (i >= first && i <= last)) {
                return false;
            }
        }
        return true;
    }

    /** The left villager's bubble's opacity as a share of the right one's, in the last frame. Called on the client thread. */
    private static float alphaRatio(Cast cast) {
        return states(cast.left()).getFirst().alpha() / states(cast.right()).getFirst().alpha();
    }

    /** The id of the one villager with a tag. */
    private static int tagged(MinecraftServer server, String tag) {
        return server.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains(tag)).getFirst().getId();
    }
}
