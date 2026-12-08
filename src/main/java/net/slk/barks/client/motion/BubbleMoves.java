package net.slk.barks.client.motion;

import static net.slk.barks.client.motion.Easing.c01;
import static net.slk.barks.client.motion.Easing.cycle;
import static net.slk.barks.client.motion.Easing.inCubic;
import static net.slk.barks.client.motion.Easing.jitter;
import static net.slk.barks.client.motion.Easing.kick;
import static net.slk.barks.client.motion.Easing.lerp;
import static net.slk.barks.client.motion.Easing.outBounce;
import static net.slk.barks.client.motion.Easing.outCubic;
import static net.slk.barks.client.motion.Easing.outOver;

import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkTypingReaction;

/** The maths of what a bubble does: arriving, leaving, its own motion, and reacting to typing. */
public final class BubbleMoves {
    private static final float RAMP_TICKS = 8f;

    private BubbleMoves() {}

    /** Applies an arrival {@code t} ticks after the bubble showed. */
    public static void arrive(BubbleTransform tr, BarkArrival a, float t, int seed) {
        float p = c01(t / a.ticks());
        switch (a.move()) {
            case FADE -> tr.alpha *= p;
            case POP -> {
                float s = p < 0.5f
                        ? lerp(a.startSize(), 1 + a.overshoot(), p * 2)
                        : lerp(1 + a.overshoot(), 1, (p - 0.5f) * 2);
                tr.scaleX *= s;
                tr.scaleY *= s;
                tr.alpha *= c01(t / 3);
            }
            case RISE -> {
                tr.dy += a.distance() * (1 - outCubic(p));
                tr.alpha *= c01(p * 1.5f);
            }
            case DROP -> {
                tr.dy -= a.distance() * (1 - lerp(outCubic(p), outBounce(p), a.bounciness()));
                tr.alpha *= c01(p * 4);
            }
            case UNROLL -> {
                tr.widthOpen = outOver(p, a.overshoot());
                tr.alpha *= c01(p * 4 + 0.2f);
            }
            case UNFOLD -> {
                tr.heightOpen = outOver(p, a.overshoot());
                tr.alpha *= c01(p * 4 + 0.2f);
            }
            case JELLY -> {
                float k = (1 - p) * (1 - p) * a.squash() * (float) Math.cos(p * a.wobbles() * 2 * Math.PI);
                tr.scaleX *= 1 + k;
                tr.scaleY *= 1 - k;
                tr.alpha *= c01(p * 5);
            }
            case BURST -> {
                float s = t < 2 ? lerp(0.5f, 1 + a.overshoot(), t / 2) : t < 4 ? lerp(1 + a.overshoot(), 1, (t - 2) / 2) : 1;
                tr.scaleX *= s;
                tr.scaleY *= s;
                if (t >= 2 && p < 1) {
                    float f = (1 - p) * a.shudder();
                    int k = (int) Math.floor(t);
                    tr.dx += jitter(seed, 0, k, 7) * f;
                    tr.dy += jitter(seed, 0, k, 8) * f;
                }
                tr.alpha *= c01(t / 2 + 0.2f);
            }
            case PUFF -> {
                if (p < 0.4f) {
                    tr.bodyHidden = true;
                    tr.tailReveal = p / 0.4f;
                } else {
                    float s = outOver((p - 0.4f) / 0.6f, a.overshoot());
                    tr.widthOpen = lerp(0.2f, 1, s);
                    tr.heightOpen = lerp(0.3f, 1, s);
                }
            }
        }
    }

    /** Applies a leaving at progress {@code q}, 0 to 1. */
    public static void leave(BubbleTransform tr, BarkLeaving l, float q) {
        switch (l.move()) {
            case FADE -> tr.alpha *= 1 - q;
            case POP_OUT -> {
                float s = q < 0.4f
                        ? lerp(1, 1 + l.swell(), outCubic(q / 0.4f))
                        : lerp(1 + l.swell(), 0, inCubic((q - 0.4f) / 0.6f));
                tr.scaleX *= s;
                tr.scaleY *= s;
                tr.alpha *= q < 0.8f ? 1 : (1 - q) / 0.2f;
            }
            case SHRINK -> {
                float s = 1 - inCubic(q);
                tr.scaleX *= s;
                tr.scaleY *= s;
                tr.alpha *= 1 - q * q * q * q;
            }
            case FLOAT_AWAY -> {
                tr.dy -= l.distance() * (float) Math.pow(q, 1.5);
                tr.alpha *= 1 - q;
            }
            case SINK -> {
                tr.dy += l.distance() * q * q;
                tr.alpha *= 1 - q;
            }
            case ROLL_UP -> {
                tr.widthOpen = 1 - inCubic(q) * 0.95f;
                tr.alpha *= q < 0.7f ? 1 : (1 - q) / 0.3f;
            }
            case DEFLATE -> {
                tr.scaleY *= 1 - 0.85f * inCubic(q);
                tr.scaleX *= 1 + 0.15f * q;
                tr.alpha *= 1 - q * q;
            }
        }
    }

    /** Applies the bubble's own motion {@code t} ticks after it showed, easing in over 8 ticks. */
    public static void move(BubbleTransform tr, BarkBubbleMotion m, float t, int seed) {
        float ramp = c01(t / RAMP_TICKS);
        switch (m.move()) {
            case STILL -> { }
            case BOB -> tr.dy += m.amount() * (float) Math.sin(cycle(m.speed(), t)) * ramp;
            case BREATHE -> {
                float s = 1 + m.amount() * (float) Math.sin(cycle(m.speed(), t)) * ramp;
                tr.scaleX *= s;
                tr.scaleY *= s;
            }
            case SHAKE -> {
                int k = (int) Math.floor(t / Math.max(1, m.everyTicks()));
                tr.dx += jitter(seed, 1, k, 10) * m.amount() * ramp;
                tr.dy += jitter(seed, 1, k, 11) * m.amount() * ramp;
            }
            case SHIVER -> tr.dx += jitter(seed, 1, (int) Math.floor(t), 12) * m.amount() * ramp;
            case SINK -> {
                tr.dy += m.amount() * outCubic(t / 60);
                tr.dx += m.sway() * (float) Math.sin(cycle(0.25f, t));
            }
        }
    }

    /**
     * Applies the bubble's reaction to typing at {@code t} ticks since shown. The lists hold when each word and each
     * letter starts, in ticks since shown.
     */
    public static void react(BubbleTransform tr, BarkTypingReaction r, float t, float[] wordStarts, float[] letterStarts) {
        react(tr, r, t, wordStarts, wordStarts.length, letterStarts, letterStarts.length);
    }

    /**
     * Applies the bubble's reaction to typing as {@link #react(BubbleTransform, BarkTypingReaction, float, float[], float[])}
     * does, to the first {@code words} words and {@code letters} letters only: those typed so far, when typing is held back.
     */
    public static void react(BubbleTransform tr, BarkTypingReaction r, float t, float[] wordStarts, int words,
            float[] letterStarts, int letters) {
        BarkTypingReaction.Move move = r.move();
        if (move == BarkTypingReaction.Move.NOTHING) {
            return;
        }
        boolean eachLetter = move == BarkTypingReaction.Move.HOP_EACH_LETTER;
        float[] list = eachLetter ? letterStarts : wordStarts;
        int count = eachLetter ? letters : words;
        float len = eachLetter ? 2 : move == BarkTypingReaction.Move.SQUASH_EACH_WORD ? 4 : 3;
        float best = 0;
        float sign = 1;
        for (int i = 0; i < count; i++) {
            float k = kick(t - list[i], len);
            if (k > best) {
                best = k;
                sign = i % 2 != 0 ? -1 : 1;
            }
        }
        switch (move) {
            case SQUASH_EACH_WORD -> {
                tr.scaleY *= 1 - r.amount() * best;
                tr.scaleX *= 1 + r.amount() * best;
            }
            case JOLT_EACH_WORD -> tr.dx += sign * r.amount() * best;
            default -> tr.dy -= r.amount() * best;
        }
    }
}
