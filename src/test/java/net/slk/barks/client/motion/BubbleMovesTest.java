package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkTypingReaction;
import org.junit.jupiter.api.Test;

class BubbleMovesTest {
    private static final float EPS = 1e-4f;

    private static BubbleTransform arrive(BarkArrival a, float t) {
        BubbleTransform tr = new BubbleTransform();
        BubbleMoves.arrive(tr, a, t, 1);
        return tr;
    }

    private static BubbleTransform leave(BarkLeaving l, float q) {
        BubbleTransform tr = new BubbleTransform();
        BubbleMoves.leave(tr, l, q);
        return tr;
    }

    private static BubbleTransform move(BarkBubbleMotion m, float t) {
        BubbleTransform tr = new BubbleTransform();
        BubbleMoves.move(tr, m, t, 1);
        return tr;
    }

    private static BubbleTransform react(BarkTypingReaction r, float t, float[] words, float[] letters) {
        BubbleTransform tr = new BubbleTransform();
        BubbleMoves.react(tr, r, t, words, letters);
        return tr;
    }

    @Test
    void popArrives() {
        float[] t = {0, 1.5f, 3, 4.5f, 6};
        float[] sx = {0.6f, 0.85f, 1.1f, 1.05f, 1};
        float[] al = {0, 0.5f, 1, 1, 1};
        for (int i = 0; i < t.length; i++) {
            BubbleTransform tr = arrive(BarkArrival.pop(), t[i]);
            assertEquals(sx[i], tr.scaleX, EPS, "scaleX at " + t[i]);
            assertEquals(al[i], tr.alpha, EPS, "alpha at " + t[i]);
        }
    }

    @Test
    void simpleArrivals() {
        assertEquals(0.5f, arrive(BarkArrival.fade(), 1.5f).alpha, EPS);
        BubbleTransform rise = arrive(BarkArrival.rise(), 4);
        assertEquals(1f, rise.dy, EPS);
        assertEquals(0.75f, rise.alpha, EPS);
        BubbleTransform drop = arrive(BarkArrival.drop(), 6);
        assertEquals(-2.66875f, drop.dy, EPS);
        assertEquals(1f, drop.alpha, EPS);
        assertEquals(1.07434f, arrive(BarkArrival.unroll(), 3).widthOpen, EPS);
        assertEquals(1.07434f, arrive(BarkArrival.unfold(), 3).heightOpen, EPS);
        BubbleTransform jelly = arrive(BarkArrival.jelly(), 7);
        assertEquals(1.0875f, jelly.scaleX, EPS);
        assertEquals(0.9125f, jelly.scaleY, EPS);
    }

    @Test
    void burstArrives() {
        BubbleTransform a = arrive(BarkArrival.burst(), 1);
        assertEquals(0.9f, a.scaleX, EPS);
        assertEquals(0.7f, a.alpha, EPS);
        BubbleTransform b = arrive(BarkArrival.burst(), 5);
        assertEquals(1f, b.scaleX, EPS);
        assertEquals(-0.11354f, b.dx, EPS);
        assertEquals(-0.3557f, b.dy, EPS);
    }

    @Test
    void puffArrives() {
        BubbleTransform a = arrive(BarkArrival.puff(), 2);
        assertTrue(a.bodyHidden);
        assertEquals(0.35714f, a.tailReveal, EPS);
        BubbleTransform b = arrive(BarkArrival.puff(), 10);
        assertEquals(1.11812f, b.widthOpen, EPS);
        assertEquals(1.10335f, b.heightOpen, EPS);
        assertFalse(b.bodyHidden);
    }

    @Test
    void leavings() {
        assertEquals(0.75f, leave(BarkLeaving.fade(), 0.25f).alpha, EPS);
        BubbleTransform p2 = leave(BarkLeaving.popOut(), 0.2f);
        assertEquals(1.13125f, p2.scaleX, EPS);
        assertEquals(1f, p2.alpha, EPS);
        BubbleTransform p7 = leave(BarkLeaving.popOut(), 0.7f);
        assertEquals(1.00625f, p7.scaleX, EPS);
        assertEquals(1f, p7.alpha, EPS);
        assertEquals(0.5f, leave(BarkLeaving.popOut(), 0.9f).alpha, EPS);
        BubbleTransform shrink = leave(BarkLeaving.shrink(), 0.5f);
        assertEquals(0.875f, shrink.scaleX, EPS);
        assertEquals(0.9375f, shrink.alpha, EPS);
        BubbleTransform fl = leave(BarkLeaving.floatAway(), 0.5f);
        assertEquals(-3.53553f, fl.dy, EPS);
        assertEquals(0.5f, fl.alpha, EPS);
        BubbleTransform sink = leave(BarkLeaving.sink(), 0.5f);
        assertEquals(2f, sink.dy, EPS);
        assertEquals(0.5f, sink.alpha, EPS);
        BubbleTransform roll = leave(BarkLeaving.rollUp(), 0.5f);
        assertEquals(0.88125f, roll.widthOpen, EPS);
        assertEquals(1f, roll.alpha, EPS);
        assertEquals(0.5f, leave(BarkLeaving.rollUp(), 0.85f).alpha, EPS);
        BubbleTransform de = leave(BarkLeaving.deflate(), 0.5f);
        assertEquals(1.075f, de.scaleX, EPS);
        assertEquals(0.89375f, de.scaleY, EPS);
        assertEquals(0.75f, de.alpha, EPS);
    }

    @Test
    void bubbleMotions() {
        assertEquals(0.29389f, move(BarkBubbleMotion.bob(), 4).dy, EPS);
        assertEquals(1f, move(BarkBubbleMotion.bob(), 10).dy, EPS);
        assertEquals(1.01102f, move(BarkBubbleMotion.breathe(), 5).scaleX, EPS);
        BubbleTransform shake = move(BarkBubbleMotion.shake(), 9);
        assertEquals(-0.87823f, shake.dx, EPS);
        assertEquals(-0.8579f, shake.dy, EPS);
        assertEquals(-0.28144f, move(BarkBubbleMotion.shiver(), 9).dx, EPS);
        BubbleTransform sink = move(BarkBubbleMotion.sink(), 30);
        assertEquals(0.35355f, sink.dx, EPS);
        assertEquals(2.625f, sink.dy, EPS);
    }

    @Test
    void typingReactions() {
        float[] words = {0, 5};
        assertEquals(-1f, react(BarkTypingReaction.hopEachWord(), 1.5f, words, words).dy, EPS);
        assertEquals(-0.86603f, react(BarkTypingReaction.hopEachWord(), 6, words, words).dy, EPS);
        assertEquals(0.86603f, react(BarkTypingReaction.joltEachWord(), 1, words, words).dx, EPS);
        assertEquals(-0.86603f, react(BarkTypingReaction.joltEachWord(), 6, words, words).dx, EPS);
        BubbleTransform sq = react(BarkTypingReaction.squashEachWord(), 2, words, words);
        assertEquals(1.08f, sq.scaleX, EPS);
        assertEquals(0.92f, sq.scaleY, EPS);
        float[] letters = {0, 0.5f, 1, 1.5f};
        assertEquals(-0.5f, react(BarkTypingReaction.hopEachLetter(), 2, words, letters).dy, EPS);
    }
}
