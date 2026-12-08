package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkEdgeEffect;
import net.slk.barks.api.client.BarkOutline;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.effect.Settings;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.timing.EffectTimings;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A mod's edge reshaping the bubble's outline ({@link BarkEdgeEffect}): the pixels it adds and cuts within its room, the
 * tail it can't touch, its reach, its fallback when it throws or motion is reduced, and its animation. Each test registers
 * its effects under ids of its own, since the registries live as long as the test run.
 */
class CustomEdgeTest {
    /** The size of the box the tests shape: a skin's 20 by 8 of text, padded by 3. */
    private static final int W = 26;
    private static final int H = 14;
    /** The tail's middle column. */
    private static final int CX = W / 2;

    @AfterEach
    void forget() {
        EffectGuard.reset();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("custom_edge_test", path);
    }

    /** Registers an edge effect on both sides: its common half, then its code on the client. */
    private static BarkEffect register(BarkEffect effect, BarkEdgeEffect code) {
        BarkEffects.register(effect);
        BarkClientEffects.registerEdgeEffect(effect.id(), code);
        return effect;
    }

    /**
     * The custom edge a client draws for an emotion whose edge is {@code effect}, with {@code fallback} as its fallback, as
     * the renderer works it out for a line: from the line's custom moves, which every registered effect is usable for.
     */
    private static @Nullable CustomEdge customEdge(BarkEffect effect, BarkEdge fallback, boolean reducedMotion) {
        return moves(effect, fallback).customEdge(reducedMotion);
    }

    private static CustomMoves moves(BarkEffect effect, BarkEdge fallback) {
        BarkEmotion emotion = BarkEmotion.builder(id("emotion")).edge(fallback).custom(BarkCustomMove.of(effect)).build();
        return CustomMoves.of(emotion, EffectTimings.registered());
    }

    /**
     * A custom edge for the painters' tests, made directly rather than through a line: {@code code} reaching {@code reach},
     * with no settings, still, under full motion.
     */
    static CustomEdge edge(String path, int reach, BarkEdgeEffect code) {
        BarkEffect effect = BarkEffect.edge(Identifier.fromNamespaceAndPath("custom_edge_painters", path));
        return new CustomEdge(effect.id(), code, Settings.of(Map.of(), effect, EffectTiming.of(effect)), reach, false,
                false);
    }

    /** A speech box at rest with a tail, its fallback edge and its custom edge, {@code sinceShown} ticks in. */
    private static BubbleBox box(BarkEdge fallback, @Nullable CustomEdge custom, float sinceShown, boolean reducedMotion) {
        return box(BarkShape.SPEECH, fallback, custom, sinceShown, reducedMotion);
    }

    /** A box at rest with a tail, built as the renderer builds it: its edge's frame worked out from the custom edge. */
    private static BubbleBox box(BarkShape shape, BarkEdge fallback, @Nullable CustomEdge custom, float sinceShown,
                                 boolean reducedMotion) {
        return new BubbleBox(20, 8, shape, true, OptionalInt.empty(), 0.35f, fallback,
                BubbleBox.edgeFrame(fallback, custom, sinceShown, reducedMotion), 1f, 1f, 1f, false, 0)
                .withCustomEdge(custom);
    }

    /** The outline a skin's painter draws the box with: no corners cut, so the box's top-left pixel is body. */
    private static Silhouette.Outline outline(BubbleBox box) {
        return Silhouette.outline(W, H, box, 0, true);
    }

    /**
     * What each pixel is, over a window wider than any room: '#' the body, 'v' the tail, '.' nothing. Two outlines with the
     * same cells are drawn alike.
     */
    private static String cells(Silhouette.Outline o) {
        StringBuilder sb = new StringBuilder();
        for (int y = -20; y < H + 30; y++) {
            for (int x = -20; x < W + 20; x++) {
                sb.append(o.body(x, y) ? '#' : o.tail(x, y) ? 'v' : '.');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    @Test
    void aCustomEdgeAddsAndCutsPixelsWithinItsRoom() {
        List<String> seen = new ArrayList<>();
        BarkOutline[] kept = {null};
        BarkEffect nick = register(BarkEffect.edge(id("nick")).setting("depth", 2f), outline -> {
            kept[0] = outline;
            seen.add(outline.width() + "x" + outline.height() + " reach " + outline.reach() + " at " + outline.ticks()
                    + (outline.reducedMotion() ? " reduced" : "") + " depth " + outline.settings().get("depth"));
            seen.add("filled " + outline.filled(5, 5) + " " + outline.filled(CX, H) + " " + outline.filled(-1, -1) + " "
                    + outline.filled(-200, 3));
            outline.fill(-2, 3);
            outline.clear(0, 0);
            outline.fill(-30, 0);
            seen.add("then " + outline.filled(-2, 3) + " " + outline.filled(0, 0));
        });
        Silhouette.Outline plain = outline(box(BarkEdge.plain(), null, 0, false));
        Silhouette.Outline nicked = outline(box(BarkEdge.plain(), customEdge(nick, BarkEdge.plain(), false), 0, false));
        // it sees the box, its room and its settings; the body and the tail are filled, and nothing past them
        assertEquals(List.of("26x14 reach 4 at 0 depth 2.0", "filled true true false false", "then true false"), seen);
        assertTrue(nicked.body(-2, 3), "a pixel added left of the box");
        assertFalse(plain.body(-2, 3));
        assertFalse(nicked.body(0, 0), "the corner cut");
        assertTrue(plain.body(0, 0));
        // kept past the call, the view refuses to touch pixels, rather than paint into an outline already drawn
        assertThrows(IllegalStateException.class, () -> kept[0].fill(-2, 4));
        assertThrows(IllegalStateException.class, () -> kept[0].clear(5, 5));
        assertThrows(IllegalStateException.class, () -> kept[0].filled(5, 5));
        assertFalse(nicked.body(-2, 4));
        // and nothing else changes: a pixel past the room is left alone
        for (int y = -20; y < H + 30; y++) {
            for (int x = -20; x < W + 20; x++) {
                if (!(x == -2 && y == 3) && !(x == 0 && y == 0)) {
                    assertEquals(plain.body(x, y), nicked.body(x, y), "body at " + x + ", " + y);
                    assertEquals(plain.tail(x, y), nicked.tail(x, y), "tail at " + x + ", " + y);
                }
            }
        }
        BarkEffect far = register(BarkEffect.edge(id("far")), outline -> {
            outline.fill(-30, 0);
            outline.fill(-5, 3);
            outline.fill(3, H + 4);
            outline.fill(W + 4, 3);
            outline.clear(-5, 3);
        });
        assertEquals(cells(plain), cells(outline(box(BarkEdge.plain(), customEdge(far, BarkEdge.plain(), false), 0, false))),
                "a reach of 4 fills nothing 5 past the box");
    }

    @Test
    void theTailStaysWhole() {
        BarkEffect flood = register(BarkEffect.edge(id("flood")), outline -> {
            for (int y = -outline.reach(); y < outline.height() + outline.reach(); y++) {
                for (int x = -outline.reach(); x < outline.width() + outline.reach(); x++) {
                    outline.fill(x, y);
                }
            }
        });
        BarkEffect carve = register(BarkEffect.edge(id("carve")), outline -> {
            for (int y = -outline.reach(); y < outline.height() + outline.reach(); y++) {
                for (int x = -outline.reach(); x < outline.width() + outline.reach(); x++) {
                    outline.clear(x, y);
                }
            }
        });
        for (BarkShape shape : BarkShape.values()) {
            Silhouette.Outline plain = outline(box(shape, BarkEdge.plain(), null, 0, false));
            for (BarkEffect effect : List.of(flood, carve)) {
                Silhouette.Outline o = outline(box(shape, BarkEdge.plain(), customEdge(effect, BarkEdge.plain(), false), 0,
                        false));
                for (int y = -20; y < H + 30; y++) {
                    for (int x = -20; x < W + 20; x++) {
                        assertEquals(plain.tail(x, y), o.tail(x, y), shape + " " + effect.id() + " tail at " + x + ", " + y);
                    }
                }
            }
            // a flood fills its whole room but the tail's mouth: under the box, 4 either side of the tail's middle
            Silhouette.Outline flooded = outline(box(shape, BarkEdge.plain(), customEdge(flood, BarkEdge.plain(), false), 0,
                    false));
            for (int y = H; y < H + 4; y++) {
                for (int x = -4; x < W + 4; x++) {
                    boolean mouth = Math.abs(x - CX) <= 4;
                    assertEquals(!mouth, flooded.body(x, y), shape + " under the box at " + x + ", " + y);
                }
            }
            assertTrue(flooded.body(-4, -4) && flooded.body(W + 3, -4), "the room's top corners");
            // a carving cuts the whole body
            Silhouette.Outline carved = outline(box(shape, BarkEdge.plain(), customEdge(carve, BarkEdge.plain(), false), 0,
                    false));
            assertEquals(-1, cells(carved).indexOf('#'), shape + " carved");
        }
    }

    @Test
    void theRoomFollowsTheReachClamped() {
        BarkEffect wide = register(BarkEffect.edge(id("wide")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                for (int k = 15; k <= 17; k++) {
                    outline.fill(-k, 3);
                    outline.fill(3, -k);
                    outline.fill(W - 1 + k, 3);
                    outline.fill(3, H - 1 + k);
                }
            }

            @Override
            public int reach() {
                return 20;
            }
        });
        CustomEdge custom = customEdge(wide, BarkEdge.plain(), false);
        assertEquals(StackReach.MAX_EDGE, custom.reach());
        Silhouette.Outline o = outline(box(BarkEdge.plain(), custom, 0, false));
        assertEquals(List.of(true, true, false), List.of(o.body(-15, 3), o.body(-16, 3), o.body(-17, 3)), "left");
        assertEquals(List.of(true, true, false), List.of(o.body(3, -15), o.body(3, -16), o.body(3, -17)), "above");
        assertEquals(List.of(true, true, false), List.of(o.body(W + 14, 3), o.body(W + 15, 3), o.body(W + 16, 3)), "right");
        assertEquals(List.of(true, true, false), List.of(o.body(3, H + 14), o.body(3, H + 15), o.body(3, H + 16)), "below");
        assertEquals(List.of(-16, -16), List.of(o.left, o.top));
        // a reach below 0 is a room of 0: nothing past the box
        BarkEffect tight = register(BarkEffect.edge(id("tight")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 3);
                outline.fill(W, 3);
            }

            @Override
            public int reach() {
                return -3;
            }
        });
        CustomEdge none = customEdge(tight, BarkEdge.plain(), false);
        assertEquals(0, none.reach());
        assertEquals(cells(outline(box(BarkEdge.plain(), null, 0, false))),
                cells(outline(box(BarkEdge.plain(), none, 0, false))));
    }

    @Test
    void aThrowingEdgePaintsItsFallback() {
        BarkEffect broken = register(BarkEffect.edge(id("broken")), outline -> {
            outline.fill(-2, 3);
            outline.clear(0, 0);
            throw new IllegalStateException("a broken edge");
        });
        CustomEdge custom = customEdge(broken, BarkEdge.spiky(), false);
        assertNotNull(custom);
        Silhouette.Outline o = outline(box(BarkEdge.spiky(), custom, 0, false));
        assertFalse(EffectGuard.on(broken.id()), "switched off");
        Silhouette.Outline fallback = outline(box(BarkEdge.spiky(), null, 0, false));
        assertEquals(cells(fallback), cells(o));
        assertEquals(List.of(fallback.left, fallback.top, fallback.width, fallback.height, fallback.tipY),
                List.of(o.left, o.top, o.width, o.height, o.tipY));
        // and from then on the box carries none, so it is painted once more and then kept
        assertNull(customEdge(broken, BarkEdge.spiky(), false));
        assertNull(moves(broken, BarkEdge.spiky()).customEdge(true));
    }

    @Test
    void anEdgeWhoseReachAnimationOrReducedMotionAnswerThrowsFallsBack() {
        int[] asked = {0, 0, 0};
        BarkEffect badReach = register(BarkEffect.edge(id("bad_reach")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 3);
            }

            @Override
            public int reach() {
                asked[0]++;
                throw new ArithmeticException("no reach");
            }
        });
        CustomMoves reachMoves = moves(badReach, BarkEdge.puffy());
        assertNull(reachMoves.customEdge(false));
        assertNull(reachMoves.customEdge(false));
        assertNull(reachMoves.customEdge(true));
        assertEquals(1, asked[0], "asked once, then off");
        assertFalse(EffectGuard.on(badReach.id()));
        BarkEffect badAnimation = register(BarkEffect.edge(id("bad_animation")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 3);
            }

            @Override
            public boolean animated() {
                asked[1]++;
                throw new IllegalStateException("no answer");
            }
        });
        // asked with its reach, as the line first draws the edge: the box draws its fallback from the start
        CustomMoves animationMoves = moves(badAnimation, BarkEdge.puffy());
        assertNull(animationMoves.customEdge(false));
        assertNull(animationMoves.customEdge(false));
        assertNull(animationMoves.customEdge(true));
        assertEquals(1, asked[1], "asked once, then off");
        assertFalse(EffectGuard.on(badAnimation.id()));
        BarkEffect badAnswer = register(BarkEffect.edge(id("bad_answer")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 3);
            }

            @Override
            public boolean handlesReducedMotion() {
                asked[2]++;
                throw new IllegalStateException("no answer");
            }
        });
        CustomMoves answerMoves = moves(badAnswer, BarkEdge.puffy());
        assertNull(answerMoves.customEdge(true));
        assertNull(answerMoves.customEdge(true));
        assertNull(answerMoves.customEdge(false));
        assertEquals(1, asked[2], "asked once, then off");
    }

    @Test
    void anAnimatedEdgeIsShapedAgainEachTick() {
        List<Integer> ticks = new ArrayList<>();
        BarkEdgeEffect crackling = new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                ticks.add(outline.ticks());
                outline.fill(-1, 2 + outline.ticks() % 5);
            }

            @Override
            public boolean animated() {
                return true;
            }
        };
        BarkEffect crackle = register(BarkEffect.edge(id("crackle")), crackling);
        BarkEffect still = register(BarkEffect.edge(id("still")), outline -> {
            ticks.add(outline.ticks());
            outline.fill(-1, 2 + outline.ticks() % 5);
        });
        CustomEdge animated = customEdge(crackle, BarkEdge.plain(), false);
        BubbleBox three = box(BarkEdge.plain(), animated, 3.4f, false);
        BubbleBox four = box(BarkEdge.plain(), animated, 4.6f, false);
        assertNotEquals(three, four, "repainted each tick");
        assertEquals(box(BarkEdge.plain(), animated, 3.9f, false), three, "and only each tick");
        assertNotEquals(cells(outline(three)), cells(outline(four)));
        assertEquals(List.of(3, 4), ticks);
        ticks.clear();
        CustomEdge holding = customEdge(still, BarkEdge.plain(), false);
        BubbleBox before = box(BarkEdge.plain(), holding, 3.4f, false);
        BubbleBox after = box(BarkEdge.plain(), holding, 4.6f, false);
        assertEquals(before, after, "painted once");
        assertEquals(cells(outline(before)), cells(outline(after)));
        assertEquals(List.of(0, 0), ticks);
        // the same edge on another line, worked out again, gives an equal box, so it isn't painted again; equal code that
        // isn't the same code doesn't, since asking a mod's code whether it is equal would call it
        assertEquals(three, box(BarkEdge.plain(), customEdge(crackle, BarkEdge.plain(), false), 3.4f, false));
        CustomEdge copy = new CustomEdge(animated.id(), outline -> { }, animated.settings(), animated.reach(), true, false);
        assertNotEquals(animated, copy);
        assertNotEquals(three, three.withCustomEdge(copy));
    }

    @Test
    void anEdgeIsAskedWhetherItMovesOnceForEachLine() {
        int[] asked = {0};
        BarkEffect crackle = register(BarkEffect.edge(id("asked_once")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 2 + outline.ticks() % 5);
            }

            @Override
            public boolean animated() {
                asked[0]++;
                return true;
            }
        });
        CustomMoves line = moves(crackle, BarkEdge.plain());
        for (int k = 0; k < 100; k++) {
            CustomEdge custom = line.customEdge(false);
            assertEquals(k / 2, BubbleBox.edgeFrame(BarkEdge.plain(), custom, k * 0.5f, false), "it moves each tick");
        }
        assertEquals(1, asked[0], "asked once for the line, as its bubble first draws the edge, not each frame");
        // another line is asked again
        CustomEdge next = moves(crackle, BarkEdge.plain()).customEdge(false);
        assertEquals(3, BubbleBox.edgeFrame(BarkEdge.plain(), next, 3.5f, false));
        assertEquals(2, asked[0]);
    }

    @Test
    void reducedMotionUsesTheFallbackEdgeUnlessTheEdgeHandlesIt() {
        BarkEffect unhandled = register(BarkEffect.edge(id("unhandled")), outline -> outline.fill(-2, 3));
        List<String> seen = new ArrayList<>();
        BarkEffect handled = register(BarkEffect.edge(id("handled")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                seen.add(outline.ticks() + (outline.reducedMotion() ? " reduced" : " moving"));
                outline.fill(-2, 3);
            }

            @Override
            public boolean animated() {
                return true;
            }

            @Override
            public boolean handlesReducedMotion() {
                return true;
            }
        });
        BarkEdge droopy = BarkEdge.droopy();
        assertNull(customEdge(unhandled, droopy, true), "the fallback under reduced motion");
        assertNotNull(customEdge(unhandled, droopy, false), "the custom edge with motion");
        CustomEdge reduced = customEdge(handled, droopy, true);
        assertTrue(reduced.reducedMotion());
        CustomEdge moving = customEdge(handled, droopy, false);
        assertFalse(moving.reducedMotion());
        assertNotEquals(reduced, moving);
        // under reduced motion it is still: shaped at 0, and once
        BubbleBox early = box(droopy, reduced, 7.5f, true);
        assertEquals(early, box(droopy, reduced, 30, true));
        Silhouette.Outline o = outline(early);
        assertTrue(o.body(-2, 3));
        outline(box(droopy, moving, 7.5f, false));
        assertEquals(List.of("0 reduced", "7 moving"), seen);
        // an edge that doesn't handle it leaves the box to its fallback droop, still
        BubbleBox fallback = box(droopy, customEdge(unhandled, droopy, true), 7.5f, true);
        assertEquals(box(droopy, null, 0, false), fallback);
        assertFalse(outline(fallback).body(-2, 3));
    }

    @Test
    void customEdgesAllocateNothingPerFrame() {
        int[] asked = {0, 0};
        BarkEffect crackle = register(BarkEffect.edge(id("alloc_crackle")), new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                outline.fill(-1, 3);
            }

            @Override
            public boolean animated() {
                asked[0]++;
                return true;
            }

            @Override
            public boolean handlesReducedMotion() {
                asked[1]++;
                return false;
            }
        });
        BarkEmotion emotion = BarkEmotion.builder(id("alloc_emotion")).edge(BarkEdge.spiky())
                .custom(BarkCustomMove.of(crackle)).build();
        CustomMoves moves = CustomMoves.of(emotion, EffectTimings.registered());
        BubbleStyle style = Styles.of(BubbleStyleKind.DEFAULT);
        BubbleBox one = box(BarkEdge.spiky(), moves.customEdge(false), 3, false);
        BubbleBox other = box(BarkEdge.spiky(), customEdge(crackle, BarkEdge.spiky(), false), 3, false);
        int[] frames = {0};
        float[] sum = {0};
        boolean[] same = {true};
        Runnable frame = () -> {
            int k = frames[0]++;
            // what the renderer works out each frame for a bubble with a custom edge: the edge, its frame and its reach
            CustomEdge custom = moves.customEdge(false);
            sum[0] += BubbleBox.edgeFrame(emotion.edge(), custom, k * 0.4f, false);
            sum[0] += StackReach.of(emotion, style, false, 20, custom);
            CustomEdge still = moves.customEdge(true);
            sum[0] += BubbleBox.edgeFrame(emotion.edge(), still, k * 0.4f, true);
            sum[0] += StackReach.of(emotion, style, true, 20, still);
            same[0] &= one.equals(other);
        };
        for (int k = 0; k < 200; k++) {
            frame.run();
        }
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        for (int k = 0; k < 1000; k++) {
            frame.run();
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;
        assertEquals(2, asked[0], "asked whether it moves once for each of the two lines, never each frame");
        assertEquals(1, asked[1], "asked about reduced motion once for the line");
        assertTrue(same[0] && sum[0] > 0);
        assertTrue(allocated < 16_384, "1000 frames allocated " + allocated + " bytes");
    }
}
