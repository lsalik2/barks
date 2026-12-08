package net.slk.barks.client.motion;

import static net.slk.barks.client.motion.Easing.c01;
import static net.slk.barks.client.motion.Easing.inCubic;
import static net.slk.barks.client.motion.Easing.kick;
import static net.slk.barks.client.motion.Easing.lerp;
import static net.slk.barks.client.motion.Easing.outCubic;
import static net.slk.barks.client.motion.Easing.outOver;

/**
 * The short moves a scene's reactions add to a bubble's transform, on top of its own motion: a flinch, a shout over's grow
 * and the knock it gives the line it cuts. They are short and drawn only with motion on; under reduced motion none of them
 * moves the bubble, and a knocked bubble only fades, on the same timing. Each takes the ticks since its moment and, where it
 * pushes the bubble, which way is away from the shouter: 1 for right, -1 for left. A paused line's box shrinks to its
 * thinking dots too ({@link #pauseShrink}).
 */
public final class SceneMotion {
    /** How long a flinch's kick lasts, in ticks: it jumps back and returns. */
    private static final int KICK_TICKS = 8;
    /** How far a flinch's kick reaches at its peak, in font pixels. */
    private static final float KICK_DISTANCE = 8;
    /** How far a flinch's kick jumps up at its peak, in font pixels. */
    private static final float KICK_RISE = 2;
    /** The scale at a flinch's peak. */
    private static final float KICK_SCALE = 0.88f;
    /** How long the wobble after a flinch's kick lasts, in ticks, as it fades. */
    private static final int WOBBLE_TICKS = 10;
    /** How far the wobble reaches either way at first, in font pixels. */
    private static final float WOBBLE_DISTANCE = 1;
    /** How fast the wobble swings, in radians a tick. */
    private static final float WOBBLE_RATE = 2.2f;
    /** How long a flinch lasts, kick and wobble, in ticks. */
    public static final int FLINCH_TICKS = KICK_TICKS + WOBBLE_TICKS;
    /** How long a shout over's grow lasts, in ticks: it overshoots, then settles. */
    public static final int GROW_TICKS = 7;
    /** How far past its size a shout over grows. */
    private static final float GROW_OVERSHOOT = 0.25f;
    /** How long a knock takes to push the bubble aside, in ticks. */
    private static final int PUSH_TICKS = 5;
    /** How far a knock pushes the bubble away from the shouter, in font pixels. */
    private static final float PUSH_DISTANCE = 10;
    /** How far a knock pushes the bubble down, in font pixels. */
    private static final float PUSH_DROP = 3;
    /**
     * How far a knock may carry a bubble from its resting place, in its own pixels, on any side: its push aside, further
     * than its push down.
     */
    public static final float KNOCK_REACH = Math.max(PUSH_DISTANCE, PUSH_DROP);
    /** The scale a knock shrinks the bubble to. */
    private static final float PUSH_SCALE = 0.78f;
    /** When a knocked bubble starts to fade, in ticks after the knock. */
    private static final int FADE_FROM = 6;
    /** How long a knocked bubble takes to fade out, in ticks. */
    private static final int FADE_TICKS = 12;
    /** How long a knocked bubble lasts, in ticks from the knock: it is gone once it has faded. */
    public static final int KNOCK_TICKS = FADE_FROM + FADE_TICKS;
    /** The scale an aside is drawn at: a small, quick bubble. */
    public static final float ASIDE_SCALE = 0.8f;
    /** How long a paused line's box takes to shrink to its dots, and to grow back before it types on, in ticks. */
    private static final int SHRINK_TICKS = 4;

    private SceneMotion() {}

    /**
     * Applies a flinch {@code t} ticks after it: a kick away from the shouter and a little up, the bubble shrinking as it
     * goes, then a wobble either way that fades and settles.
     *
     * @param tr            the transform to add to
     * @param t             ticks since the flinch, with the partial tick
     * @param away          which way is away from the shouter: 1 for right, -1 for left
     * @param reducedMotion whether motion is reduced, which leaves the bubble still
     */
    public static void flinch(BubbleTransform tr, float t, float away, boolean reducedMotion) {
        if (reducedMotion || t < 0 || t >= FLINCH_TICKS) {
            return;
        }
        float k = kick(t, KICK_TICKS);
        tr.dx += away * KICK_DISTANCE * k;
        tr.dy -= KICK_RISE * k;
        float s = lerp(1, KICK_SCALE, k);
        tr.scaleX *= s;
        tr.scaleY *= s;
        if (t > KICK_TICKS) {
            float w = t - KICK_TICKS;
            tr.dx += away * WOBBLE_DISTANCE * (float) Math.sin(w * WOBBLE_RATE) * (1 - w / WOBBLE_TICKS);
        }
    }

    /**
     * Applies a shout over's grow {@code t} ticks after its bubble showed: it grows past its size, then settles at it.
     *
     * @param tr            the transform to add to
     * @param t             ticks since the bubble showed, with the partial tick
     * @param reducedMotion whether motion is reduced, which leaves the bubble its size
     */
    public static void grow(BubbleTransform tr, float t, boolean reducedMotion) {
        if (reducedMotion || t < 0 || t >= GROW_TICKS) {
            return;
        }
        float s = outOver(t / GROW_TICKS, GROW_OVERSHOOT);
        tr.scaleX *= s;
        tr.scaleY *= s;
    }

    /**
     * Returns how far a paused line's box has shrunk from its text's size to its thinking dots': it shrinks as the pause
     * starts, and grows back by the time the line types on, each easing out. A pause too short for both turns back part of
     * the way. Under reduced motion the box is the dots' size the whole pause.
     *
     * @param since         ticks since the pause started, with the partial tick
     * @param until         ticks until the line types on, with the partial tick; infinite if it never does
     * @param reducedMotion whether motion is reduced, which shrinks the box at once
     * @return 0 for the text's size, up to 1 for the dots'
     */
    public static float pauseShrink(float since, float until, boolean reducedMotion) {
        if (reducedMotion) {
            return 1;
        }
        return Math.min(outCubic(since / SHRINK_TICKS), inCubic(until / SHRINK_TICKS));
    }

    /**
     * Applies a knock {@code t} ticks after it: the bubble is pushed away from the shouter and down as it shrinks, then
     * fades out. Under reduced motion it only fades, on the same timing.
     *
     * @param tr            the transform to add to
     * @param t             ticks since the knock, with the partial tick
     * @param away          which way is away from the shouter: 1 for right, -1 for left
     * @param reducedMotion whether motion is reduced
     */
    public static void knock(BubbleTransform tr, float t, float away, boolean reducedMotion) {
        if (t < 0) {
            return;
        }
        tr.alpha *= 1 - c01((t - FADE_FROM) / FADE_TICKS);
        if (reducedMotion) {
            return;
        }
        float p = outCubic(t / PUSH_TICKS);
        tr.dx += away * PUSH_DISTANCE * p;
        tr.dy += PUSH_DROP * p;
        float s = lerp(1, PUSH_SCALE, p);
        tr.scaleX *= s;
        tr.scaleY *= s;
    }
}
