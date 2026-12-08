package net.slk.barks.client.motion;

import static net.slk.barks.client.motion.Easing.c01;
import static net.slk.barks.client.motion.Easing.lerp;
import static net.slk.barks.client.motion.Easing.outOver;

/**
 * How a set's reply bubbles come and go, as in the mockup the look was picked from. They pop in left to right, one after
 * another, each growing past its size and settling. When the set closes, the replies not picked shrink a little as they fade
 * out quickly, and the picked one holds, shaded, then fades as the next line arrives. Under reduced motion they only fade, on
 * the same timing. A reply scales about the middle of its box's bottom edge.
 */
public final class ReplyMotion {
    /** How far apart the replies start to pop in, in ticks, left to right. */
    public static final int STAGGER_TICKS = 4;
    /** How long a reply takes to pop in, in ticks. */
    public static final int ARRIVE_TICKS = 5;
    /** How far past its size a reply grows as it pops in. */
    public static final float ARRIVE_OVERSHOOT = 0.2f;
    /** How long a reply takes to fade in as it pops in, with motion on, in ticks: sooner than it grows. */
    private static final int POP_FADE_TICKS = 2;
    /** How long a reply that wasn't picked takes to leave once its set closes, in ticks. */
    public static final int LEAVE_TICKS = 6;
    /** The scale a reply that wasn't picked shrinks to as it leaves. */
    public static final float LEAVE_SCALE = 0.85f;
    /** How long the picked reply holds, shaded, once its set closes, in ticks. */
    public static final int PICKED_HOLD_TICKS = 6;
    /** How long the picked reply then takes to fade out, in ticks. */
    public static final int PICKED_FADE_TICKS = 8;

    private ReplyMotion() {}

    /**
     * Fills in a reply's transform at a moment: its opacity and its scale, from no change.
     *
     * @param tr            the transform to fill
     * @param index         the reply's place in its set, from 0, which it pops in by
     * @param sinceShown    ticks since its set showed, with the partial tick
     * @param sinceClosed   ticks since its set closed, with the partial tick; NaN while the set is open
     * @param picked        whether this reply is the one picked
     * @param reducedMotion whether motion is reduced, which leaves its scale at 1
     */
    public static void frame(BubbleTransform tr, int index, float sinceShown, float sinceClosed, boolean picked,
                             boolean reducedMotion) {
        tr.reset();
        float arriving = sinceShown - (float) index * STAGGER_TICKS;
        if (reducedMotion) {
            tr.alpha = c01(arriving / ARRIVE_TICKS);
        } else {
            tr.alpha = c01(arriving / POP_FADE_TICKS);
            float scale = outOver(arriving / ARRIVE_TICKS, ARRIVE_OVERSHOOT);
            tr.scaleX = scale;
            tr.scaleY = scale;
        }
        if (Float.isNaN(sinceClosed)) {
            return;
        }
        if (picked) {
            tr.alpha *= 1 - c01((sinceClosed - PICKED_HOLD_TICKS) / PICKED_FADE_TICKS);
            return;
        }
        float leave = c01(sinceClosed / LEAVE_TICKS);
        tr.alpha *= 1 - leave;
        if (!reducedMotion) {
            float scale = lerp(1, LEAVE_SCALE, leave);
            tr.scaleX *= scale;
            tr.scaleY *= scale;
        }
    }

    /**
     * Returns whether a reply is arriving or leaving at a moment, so it may pass over what is beside it.
     *
     * @param index       the reply's place in its set, from 0
     * @param sinceShown  ticks since its set showed, with the partial tick
     * @param sinceClosed ticks since its set closed, with the partial tick; NaN while the set is open
     * @return true while it pops in, and once its set has closed
     */
    public static boolean moving(int index, float sinceShown, float sinceClosed) {
        return sinceShown < (float) index * STAGGER_TICKS + ARRIVE_TICKS || !Float.isNaN(sinceClosed);
    }

    /**
     * Returns how long after its set closes a reply is gone.
     *
     * @param picked whether it is the one picked
     * @return the ticks: the picked one's hold and fade, or any other's leaving
     */
    public static int gone(boolean picked) {
        return picked ? PICKED_HOLD_TICKS + PICKED_FADE_TICKS : LEAVE_TICKS;
    }
}
