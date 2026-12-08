package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BarkMovesTest {
    @Test
    void defaultsMatchThePlayground() {
        check(BarkArrival.fade(), 3, 0, 0, 0, 0, 0, 0, 0);
        check(BarkArrival.pop(), 6, 0.6f, 0.1f, 0, 0, 0, 0, 0);
        check(BarkArrival.rise(), 8, 0, 0, 8, 0, 0, 0, 0);
        check(BarkArrival.drop(), 12, 0, 0, 14, 0.6f, 0, 0, 0);
        check(BarkArrival.unroll(), 7, 0, 0.1f, 0, 0, 0, 0, 0);
        check(BarkArrival.unfold(), 7, 0, 0.1f, 0, 0, 0, 0, 0);
        check(BarkArrival.jelly(), 14, 0, 0, 0, 0, 0.35f, 2, 0);
        check(BarkArrival.burst(), 8, 0, 0.3f, 0, 0, 0, 0, 1.5f);
        check(BarkArrival.puff(), 14, 0, 0.15f, 0, 0, 0, 0, 0);

        check(BarkLeaving.fade(), 10, 0, 0);
        check(BarkLeaving.popOut(), 5, 0.15f, 0);
        check(BarkLeaving.shrink(), 6, 0, 0);
        check(BarkLeaving.floatAway(), 12, 0, 10);
        check(BarkLeaving.sink(), 16, 0, 8);
        check(BarkLeaving.rollUp(), 8, 0, 0);
        check(BarkLeaving.deflate(), 10, 0, 0);

        // height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size
        check(BarkTextMotion.still(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        check(BarkTextMotion.wave(), 1.5f, 0.95f, 0.6f, 0, 0, 0, 0, 0, 0, 0);
        check(BarkTextMotion.hop(), 2.5f, 0.7f, 0, 4, 0, 0, 0, 0, 0, 0);
        check(BarkTextMotion.shake(), 0, 0, 0, 0, 1, 1, 0, 0, 0, 0);
        check(BarkTextMotion.shiver(), 0, 0, 0, 0, 0.5f, 0, 0.3f, 0, 0, 0);
        check(BarkTextMotion.droop(), 0, 0, 0, 0, 0, 0, 0, 2, 0.5f, 0);
        check(BarkTextMotion.wobble(), 0, 0.5f, 0, 0, 0, 0, 0, 0, 0, 1);
        check(BarkTextMotion.pulse(), 0, 0.8f, 0, 0, 0, 0, 0, 0, 0, 0.25f);

        check(BarkLetters.instant(), 0, 0, 0, 0);
        check(BarkLetters.fade(), 4, 0, 0, 0);
        check(BarkLetters.drop(), 5, 6, 0, 0);
        check(BarkLetters.rise(), 5, 4, 0, 0);
        check(BarkLetters.pop(), 4, 0, 0.4f, 0);
        check(BarkLetters.slam(), 4, 0, 0, 2.5f);
        check(BarkLetters.slide(), 5, 6, 0, 0);

        // amount, speed, everyTicks, sway
        check(BarkBubbleMotion.still(), 0, 0, 0, 0);
        check(BarkBubbleMotion.bob(), 1, 0.5f, 0, 0);
        check(BarkBubbleMotion.breathe(), 0.03f, 0.4f, 0, 0);
        check(BarkBubbleMotion.shake(), 1, 0, 1, 0);
        check(BarkBubbleMotion.shiver(), 0.5f, 0, 0, 0);
        check(BarkBubbleMotion.sink(), 3, 0, 0, 0.5f);

        assertEquals(0f, BarkTypingReaction.nothing().amount());
        assertEquals(1f, BarkTypingReaction.hopEachWord().amount());
        assertEquals(0.5f, BarkTypingReaction.hopEachLetter().amount());
        assertEquals(0.08f, BarkTypingReaction.squashEachWord().amount());
        assertEquals(1f, BarkTypingReaction.joltEachWord().amount());

        // width, size, typingSpeed, holdTicks, snapBack, bounceBack, ticks, jolt
        check(BarkEmphasis.nothing(), 0, 0, 0, 0, 0, 0, 0, 0);
        check(BarkEmphasis.stretch(), 1.7f, 0, 0.4f, 20, 0.3f, 0, 0, 0);
        check(BarkEmphasis.swell(), 0, 1.8f, 0.4f, 20, 0, 0.3f, 0, 0);
        check(BarkEmphasis.stamp(), 0, 3, 0.3f, 0, 0, 0, 4, 2);
        assertFalse(BarkEmphasis.stretch().heldUntilItGoes());

        // size, gap, flicker, amount, speed, sag, drip
        check(BarkEdge.plain(), 0, 0, false, 0, 0, 0, false);
        check(BarkEdge.spiky(), 2, 6, true, 0, 0, 0, false);
        check(BarkEdge.puffy(), 3, 0, false, 0, 0, 0, false);
        check(BarkEdge.wobbly(), 0, 0, false, 1, 1, 0, false);
        check(BarkEdge.droopy(), 0, 0, false, 0, 0, 3, true);
    }

    private static void check(BarkArrival a, int ticks, float startSize, float overshoot, float distance,
            float bounciness, float squash, int wobbles, float shudder) {
        assertEquals(ticks, a.ticks(), a.toString());
        assertEquals(startSize, a.startSize(), a.toString());
        assertEquals(overshoot, a.overshoot(), a.toString());
        assertEquals(distance, a.distance(), a.toString());
        assertEquals(bounciness, a.bounciness(), a.toString());
        assertEquals(squash, a.squash(), a.toString());
        assertEquals(wobbles, a.wobbles(), a.toString());
        assertEquals(shudder, a.shudder(), a.toString());
    }

    private static void check(BarkLeaving l, int ticks, float swell, float distance) {
        assertEquals(ticks, l.ticks(), l.toString());
        assertEquals(swell, l.swell(), l.toString());
        assertEquals(distance, l.distance(), l.toString());
    }

    private static void check(BarkTextMotion t, float height, float speed, float spread, int gap, float amount,
            int everyTicks, float flinches, float sag, float sway, float size) {
        assertEquals(height, t.height(), t.toString());
        assertEquals(speed, t.speed(), t.toString());
        assertEquals(spread, t.spread(), t.toString());
        assertEquals(gap, t.gap(), t.toString());
        assertEquals(amount, t.amount(), t.toString());
        assertEquals(everyTicks, t.everyTicks(), t.toString());
        assertEquals(flinches, t.flinches(), t.toString());
        assertEquals(sag, t.sag(), t.toString());
        assertEquals(sway, t.sway(), t.toString());
        assertEquals(size, t.size(), t.toString());
    }

    private static void check(BarkLetters l, int ticks, float distance, float overshoot, float startSize) {
        assertEquals(ticks, l.ticks(), l.toString());
        assertEquals(distance, l.distance(), l.toString());
        assertEquals(overshoot, l.overshoot(), l.toString());
        assertEquals(startSize, l.startSize(), l.toString());
    }

    private static void check(BarkBubbleMotion b, float amount, float speed, int everyTicks, float sway) {
        assertEquals(amount, b.amount(), b.toString());
        assertEquals(speed, b.speed(), b.toString());
        assertEquals(everyTicks, b.everyTicks(), b.toString());
        assertEquals(sway, b.sway(), b.toString());
    }

    private static void check(BarkEmphasis e, float width, float size, float typingSpeed, int holdTicks,
            float snapBack, float bounceBack, int ticks, float jolt) {
        assertEquals(width, e.width(), e.toString());
        assertEquals(size, e.size(), e.toString());
        assertEquals(typingSpeed, e.typingSpeed(), e.toString());
        assertEquals(holdTicks, e.holdTicks(), e.toString());
        assertEquals(snapBack, e.snapBack(), e.toString());
        assertEquals(bounceBack, e.bounceBack(), e.toString());
        assertEquals(ticks, e.ticks(), e.toString());
        assertEquals(jolt, e.jolt(), e.toString());
    }

    private static void check(BarkEdge e, int size, int gap, boolean flicker, int amount, float speed, int sag,
            boolean drip) {
        assertEquals(size, e.size(), e.toString());
        assertEquals(gap, e.gap(), e.toString());
        assertEquals(flicker, e.flicker(), e.toString());
        assertEquals(amount, e.amount(), e.toString());
        assertEquals(speed, e.speed(), e.toString());
        assertEquals(sag, e.sag(), e.toString());
        assertEquals(drip, e.drip(), e.toString());
    }

    @Test
    void settersReturnChangedCopies() {
        BarkArrival a = BarkArrival.pop();
        BarkArrival b = a.ticks(9);
        assertEquals(6, a.ticks());
        assertEquals(9, b.ticks());
        assertEquals(0.6f, b.startSize());
        assertNotEquals(a, b);
    }

    @Test
    void settingsAMoveLacksAreRefused() {
        assertThrows(IllegalStateException.class, () -> BarkArrival.pop().bounciness(0.5f));
        assertThrows(IllegalStateException.class, () -> BarkLeaving.fade().swell(0.1f));
        assertThrows(IllegalStateException.class, () -> BarkTextMotion.still().height(1f));
        assertThrows(IllegalStateException.class, () -> BarkEdge.plain().size(2));
        assertThrows(IllegalStateException.class, () -> BarkEmphasis.nothing().width(2f));
        assertThrows(IllegalStateException.class, () -> BarkEmphasis.stamp().untilItGoes());
    }

    @Test
    void badValuesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> BarkArrival.fade().ticks(0));
        assertThrows(IllegalArgumentException.class, () -> BarkTextMotion.wave().speed(0f));
        assertThrows(IllegalArgumentException.class, () -> BarkTextMotion.wave().height(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> BarkLeaving.sink().distance(-1f));
        assertThrows(IllegalArgumentException.class, () -> BarkEmphasis.stretch().typingSpeed(0f));
        assertThrows(IllegalArgumentException.class, () -> BarkEdge.spiky().gap(0));
        assertThrows(IllegalArgumentException.class, () -> BarkLetters.slam().startSize(0f));
        assertThrows(IllegalArgumentException.class, () -> BarkLeaving.sink().distance(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> BarkArrival.jelly().wobbles(0));
    }

    @Test
    void untilItGoesAndHoldTicksReplaceEachOther() {
        assertTrue(BarkEmphasis.stretch().untilItGoes().heldUntilItGoes());
        BarkEmphasis held = BarkEmphasis.stretch().untilItGoes().holdTicks(5);
        assertFalse(held.heldUntilItGoes());
        assertEquals(5, held.holdTicks());
    }

    @Test
    void emphasesHeldUntilTheyGoAreEqualWhateverTheirHold() {
        BarkEmphasis held = BarkEmphasis.stretch().holdTicks(5).untilItGoes();
        assertEquals(BarkEmphasis.stretch().untilItGoes(), held);
        assertEquals(BarkEmphasis.stretch().untilItGoes().hashCode(), held.hashCode());
        assertEquals(BarkEmphasis.stretch().untilItGoes().toString(), held.toString());
        assertEquals(20, held.holdTicks());
        assertEquals(BarkEmphasis.swell().untilItGoes(), BarkEmphasis.swell().holdTicks(40).untilItGoes());
        assertNotEquals(BarkEmphasis.stretch(), BarkEmphasis.stretch().untilItGoes());
    }

    @Test
    void opensBeforeTyping() {
        assertTrue(BarkArrival.unroll().opensBeforeTyping());
        assertTrue(BarkArrival.unfold().opensBeforeTyping());
        assertTrue(BarkArrival.puff().opensBeforeTyping());
        for (BarkArrival a : new BarkArrival[] {BarkArrival.fade(), BarkArrival.pop(), BarkArrival.rise(),
                BarkArrival.drop(), BarkArrival.jelly(), BarkArrival.burst()}) {
            assertFalse(a.opensBeforeTyping(), a.toString());
        }
    }

    @Test
    void typingFactor() {
        assertEquals(1f, BarkEmphasis.nothing().typingFactor());
        assertEquals(0.4f, BarkEmphasis.stretch().typingFactor());
        assertEquals(0.3f, BarkEmphasis.stamp().typingFactor());
        assertEquals(0.25f, BarkEmphasis.swell().typingSpeed(0.25f).typingFactor());
    }

    @Test
    void equalValuesAreEqual() {
        BarkEdge a = BarkEdge.spiky().size(3);
        BarkEdge b = BarkEdge.spiky().size(3);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(BarkEdge.spiky(), BarkEdge.puffy());
    }

    @Test
    void toStringNamesTheMoveAndItsSettings() {
        assertEquals("BarkLeaving[popOut, ticks=5, swell=0.15]", BarkLeaving.popOut().toString());
        assertEquals("BarkEdge[plain]", BarkEdge.plain().toString());
        assertEquals("BarkEmphasis[stretch, width=1.7, typingSpeed=0.4, holdTicks=untilItGoes, snapBack=0.3]",
                BarkEmphasis.stretch().untilItGoes().toString());
    }
}
