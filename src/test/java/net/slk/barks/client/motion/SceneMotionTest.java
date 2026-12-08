package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SceneMotionTest {
    private static final float EPS = 1e-4f;

    private static BubbleTransform flinch(float t, float away, boolean reducedMotion) {
        BubbleTransform tr = new BubbleTransform();
        SceneMotion.flinch(tr, t, away, reducedMotion);
        return tr;
    }

    private static BubbleTransform grow(float t, boolean reducedMotion) {
        BubbleTransform tr = new BubbleTransform();
        SceneMotion.grow(tr, t, reducedMotion);
        return tr;
    }

    private static BubbleTransform knock(float t, float away, boolean reducedMotion) {
        BubbleTransform tr = new BubbleTransform();
        SceneMotion.knock(tr, t, away, reducedMotion);
        return tr;
    }

    private static void still(BubbleTransform tr, String what) {
        assertEquals(0f, tr.dx, EPS, what + ": dx");
        assertEquals(0f, tr.dy, EPS, what + ": dy");
        assertEquals(1f, tr.scaleX, EPS, what + ": scaleX");
        assertEquals(1f, tr.scaleY, EPS, what + ": scaleY");
    }

    @Test
    void aFlinchKicksAwayAndSettles() {
        still(flinch(0, 1, false), "at 0 ticks");
        // The shouter on the left: away is to the right.
        BubbleTransform peak = flinch(4, 1, false);
        assertTrue(peak.dx >= 7 && peak.dx <= 8, "between 7 and 8 px away at 4 ticks: " + peak.dx);
        assertEquals(0.88f, peak.scaleX, EPS);
        assertEquals(0.88f, peak.scaleY, EPS);
        assertTrue(peak.dy < 0, "it jumps back up a little: " + peak.dy);
        BubbleTransform left = flinch(4, -1, false);
        assertTrue(left.dx <= -7 && left.dx >= -8, "the shouter on the right: away is to the left: " + left.dx);
        // Then it wobbles, a pixel either way at most, and settles.
        boolean wobbles = false;
        for (float t = 8; t < 18; t += 0.25f) {
            BubbleTransform tr = flinch(t, 1, false);
            assertTrue(Math.abs(tr.dx) <= 1 + EPS, "the wobble at " + t + ": " + tr.dx);
            assertEquals(1f, tr.scaleX, EPS);
            wobbles |= Math.abs(tr.dx) > 0.3f;
        }
        assertTrue(wobbles, "it wobbles");
        for (float t = 18; t <= 40; t += 0.5f) {
            still(flinch(t, 1, false), "from 18 ticks on, at " + t);
        }
    }

    @Test
    void aShoutOverGrowsPastItsSizeAndSettles() {
        assertEquals(1.25f, grow(0.6f * SceneMotion.GROW_TICKS, false).scaleX, EPS);
        assertTrue(grow(1, false).scaleX < 1.25f);
        assertEquals(1f, grow(SceneMotion.GROW_TICKS, false).scaleX, EPS);
        still(grow(20, false), "after it");
    }

    @Test
    void aKnockShrinksAndFades() {
        BubbleTransform knocked = knock(5, -1, false);
        assertEquals(0.78f, knocked.scaleX, EPS);
        assertEquals(0.78f, knocked.scaleY, EPS);
        assertEquals(-10f, knocked.dx, EPS, "10 px away from the shouter");
        for (float t = 0; t <= 6; t += 0.5f) {
            assertEquals(1f, knock(t, 1, false).alpha, EPS, "opaque at " + t);
        }
        assertEquals(0.5f, knock(12, 1, false).alpha, EPS);
        for (float t = 18; t <= 30; t += 0.5f) {
            assertEquals(0f, knock(t, 1, false).alpha, EPS, "faded out at " + t);
        }
        assertEquals(0.78f, knock(15, 1, false).scaleX, EPS, "it stays knocked aside as it fades");
    }

    @Test
    void aPausedBoxShrinksToItsDotsAndGrowsBackBeforeItTypesOn() {
        assertEquals(0f, SceneMotion.pauseShrink(0, 40, false), EPS, "its text's size as the pause starts");
        assertEquals(0.875f, SceneMotion.pauseShrink(2, 38, false), EPS, "most of the way at 2 ticks: it eases out");
        for (float t = 4; t <= 36; t += 0.5f) {
            assertEquals(1f, SceneMotion.pauseShrink(t, 40 - t, false), EPS, "the dots' size at " + t);
        }
        assertEquals(0.125f, SceneMotion.pauseShrink(38, 2, false), EPS, "most of the way back 2 ticks before: it eases out");
        assertEquals(0f, SceneMotion.pauseShrink(40, 0, false), EPS, "its text's size again as it types on");
        assertEquals(1f, SceneMotion.pauseShrink(100, Float.POSITIVE_INFINITY, false), EPS, "a stilled pause stays small");
        // A pause too short to shrink all the way turns back without a jump.
        assertEquals(SceneMotion.pauseShrink(2.999f, 3.001f, false), SceneMotion.pauseShrink(3.001f, 2.999f, false), 1e-2f);
        assertTrue(SceneMotion.pauseShrink(3, 3, false) < 1, "and never gets all the way");
        for (float t = 0; t <= 40; t += 0.5f) {
            assertEquals(1f, SceneMotion.pauseShrink(t, 40 - t, true), EPS, "under reduced motion, the dots' size at " + t);
        }
    }

    @Test
    void reducedMotionHasNoMoves() {
        for (float t = 0; t <= 20; t += 0.5f) {
            still(flinch(t, 1, true), "a flinch at " + t);
            still(grow(t, true), "a grow at " + t);
            still(knock(t, 1, true), "a knock at " + t);
        }
        // A knocked bubble still goes when it would: the timing is the same.
        assertEquals(1f, knock(6, 1, true).alpha, EPS);
        assertEquals(0.5f, knock(12, 1, true).alpha, EPS);
        assertEquals(0f, knock(18, 1, true).alpha, EPS);
    }
}
