package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReplyMotionTest {
    private static final float EPS = 1e-4f;
    /** A set that hasn't closed. */
    private static final float OPEN = Float.NaN;
    /** Long after the set showed: every reply has arrived. */
    private static final float ARRIVED = 40;

    private static BubbleTransform at(int index, float sinceShown, float sinceClosed, boolean picked, boolean reducedMotion) {
        BubbleTransform tr = new BubbleTransform();
        tr.alpha = 0.3f; // left over from another frame: the motion sets it again
        ReplyMotion.frame(tr, index, sinceShown, sinceClosed, picked, reducedMotion);
        return tr;
    }

    @Test
    void repliesPopInLeftToRight() {
        assertEquals(4, ReplyMotion.STAGGER_TICKS);
        assertEquals(0f, at(1, 4, OPEN, false, false).alpha, EPS, "reply 1 starts 4 ticks in");
        assertTrue(at(1, 5, OPEN, false, false).alpha > 0, "and shows a tick later");
        for (float t = 0; t <= 8; t += 0.5f) {
            BubbleTransform tr = at(2, t, OPEN, false, false);
            assertEquals(0f, tr.alpha, EPS, "reply 2 doesn't show before 8 ticks, at " + t);
            assertEquals(0f, tr.scaleX, EPS, "nor has any size, at " + t);
        }
        BubbleTransform popping = at(2, 9, OPEN, false, false);
        assertTrue(popping.alpha > 0 && popping.scaleX > 0, "reply 2's arrival starts at 8 ticks: " + popping.alpha);
        float peak = 0;
        for (float t = 8; t <= 8 + ReplyMotion.ARRIVE_TICKS; t += 0.25f) {
            BubbleTransform tr = at(2, t, OPEN, false, false);
            assertEquals(tr.scaleX, tr.scaleY, EPS, "it grows evenly, at " + t);
            peak = Math.max(peak, tr.scaleX);
        }
        assertTrue(peak > 1.15f, "its scale passes 1 as it arrives: " + peak);
        for (float t : new float[] {13, 14, 20, 200}) {
            BubbleTransform tr = at(2, t, OPEN, false, false);
            assertEquals(1f, tr.scaleX, EPS, "and settles at 1, at " + t);
            assertEquals(1f, tr.alpha, EPS, "fully shown, at " + t);
        }
    }

    @Test
    void aPickedReplyHoldsThenFades() {
        for (float t = 0; t <= 6; t += 0.5f) {
            assertEquals(1f, at(1, ARRIVED, t, true, false).alpha, EPS, "it holds through 6 ticks after the pick, at " + t);
        }
        assertEquals(0.5f, at(1, ARRIVED, 10, true, false).alpha, EPS);
        assertEquals(1f, at(1, ARRIVED, 10, true, false).scaleX, EPS, "it fades without shrinking");
        for (float t : new float[] {14, 15, 40}) {
            assertEquals(0f, at(1, ARRIVED, t, true, false).alpha, EPS, "gone from 14 ticks, at " + t);
        }
        assertEquals(14, ReplyMotion.gone(true));
    }

    @Test
    void unpickedRepliesLeaveQuickly() {
        BubbleTransform half = at(0, ARRIVED, 3, false, false);
        assertEquals(0.5f, half.alpha, EPS);
        assertEquals(0.925f, half.scaleX, EPS, "shrinking as it fades");
        BubbleTransform gone = at(0, ARRIVED, 6, false, false);
        assertEquals(0f, gone.alpha, EPS);
        assertEquals(0.85f, gone.scaleX, EPS);
        assertEquals(0.85f, gone.scaleY, EPS);
        assertEquals(6, ReplyMotion.gone(false));
    }

    @Test
    void reducedMotionOnlyFades() {
        for (float t = 0; t <= 30; t += 0.5f) {
            for (BubbleTransform tr : new BubbleTransform[] {at(2, t, OPEN, false, true), at(1, ARRIVED, t, false, true),
                    at(1, ARRIVED, t, true, true)}) {
                assertEquals(1f, tr.scaleX, EPS, "the scale is 1 throughout, at " + t);
                assertEquals(1f, tr.scaleY, EPS, "the scale is 1 throughout, at " + t);
            }
        }
        assertEquals(0f, at(2, 8, OPEN, false, true).alpha, EPS, "reply 2 starts at 8 ticks");
        assertEquals(0.5f, at(2, 10.5f, OPEN, false, true).alpha, EPS, "and fades in over its arrival's 5 ticks");
        assertEquals(1f, at(2, 13, OPEN, false, true).alpha, EPS);
        assertEquals(0f, at(1, ARRIVED, 6, false, true).alpha, EPS, "an unpicked reply is gone 6 ticks after the close");
        assertEquals(1f, at(1, ARRIVED, 6, true, true).alpha, EPS, "a picked one holds 6 ticks");
        assertEquals(0.5f, at(1, ARRIVED, 10, true, true).alpha, EPS);
        assertEquals(0f, at(1, ARRIVED, 14, true, true).alpha, EPS);
    }
}
