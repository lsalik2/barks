package net.slk.barks.client.motion;

import static net.slk.barks.client.motion.Easing.c01;
import static net.slk.barks.client.motion.Easing.cycle;
import static net.slk.barks.client.motion.Easing.inQuad;
import static net.slk.barks.client.motion.Easing.jitter;
import static net.slk.barks.client.motion.Easing.kick;
import static net.slk.barks.client.motion.Easing.lerp;
import static net.slk.barks.client.motion.Easing.outCubic;
import static net.slk.barks.client.motion.Easing.outOver;

import java.util.Set;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.core.markup.BarkMarkup;

/** The maths of what a glyph does: the line's text motion, tags, appearing, and emphasis. */
public final class GlyphMoves {
    private static final float TPS = 20f;
    /** The moves a tag can name, in the order they apply. */
    private static final BarkTextMotion.Move[] TAGGABLE = {
        BarkTextMotion.Move.WAVE, BarkTextMotion.Move.HOP, BarkTextMotion.Move.SHAKE, BarkTextMotion.Move.SHIVER,
        BarkTextMotion.Move.DROOP, BarkTextMotion.Move.WOBBLE, BarkTextMotion.Move.PULSE,
    };
    /** Each move with its default settings, by ordinal, for the glyphs a tag moves: made once, so a frame allocates none. */
    private static final BarkTextMotion[] DEFAULTS = new BarkTextMotion[BarkTextMotion.Move.values().length];

    static {
        for (BarkTextMotion.Move move : BarkTextMotion.Move.values()) {
            DEFAULTS[move.ordinal()] = defaultsOf(move);
        }
    }

    private GlyphMoves() {}

    /**
     * Applies the text motions on glyph {@code i} of {@code n}. A move applies when it is the line's, with the line's
     * settings, or when the glyph has its tag, with the move's default settings. Both times are in ticks since shown.
     */
    public static void text(GlyphPose g, BarkTextMotion line, Set<String> tags, int i, int n, float t, float typedAt, int seed) {
        for (BarkTextMotion.Move move : TAGGABLE) {
            BarkTextMotion d;
            if (line.move() == move) {
                d = line;
            } else if (tags.contains(tagOf(move))) {
                d = DEFAULTS[move.ordinal()];
            } else {
                continue;
            }
            switch (move) {
                case WAVE -> g.dy += d.height() * (float) Math.sin(cycle(d.speed(), t) - i * d.spread());
                case HOP -> {
                    float len = n + d.gap();
                    float pos = ((t / TPS * d.speed()) % 1) * len;
                    float k = pos - i;
                    if (k >= 0 && k < 2) {
                        g.dy -= d.height() * (float) Math.sin(Math.PI * k / 2);
                    }
                }
                case SHAKE -> {
                    int k = (int) Math.floor(t / Math.max(1, d.everyTicks()));
                    g.dx += jitter(seed, i, k, 0) * d.amount();
                    g.dy += jitter(seed, i, k, 1) * d.amount();
                }
                case SHIVER -> {
                    int k = (int) Math.floor(t);
                    g.dx += jitter(seed, i, k, 2) * d.amount();
                    g.dy += jitter(seed, i, k, 3) * d.amount() * 0.3f;
                    int w = (int) Math.floor(t / 10);
                    if ((jitter(seed, 999, w, 4) + 1) / 2 < d.flinches() / 2 && t % 10 < 2) {
                        g.dx += jitter(seed, 998, w, 5) < 0 ? -1.5f : 1.5f;
                    }
                }
                case DROOP -> g.dy += d.sag() * outCubic((t - typedAt) / 30) * (0.4f + 0.6f * i / Math.max(1, n - 1))
                        + d.sway() * 0.5f * (float) Math.sin(cycle(0.3f, t) - i * 0.35f);
                case WOBBLE -> {
                    float ph = cycle(d.speed(), t) + i * 1.3f;
                    g.dx += d.size() * (float) Math.cos(ph);
                    g.dy += d.size() * 0.7f * (float) Math.sin(ph);
                }
                case PULSE -> g.scale *= 1 + d.size() * Math.max(0, (float) Math.sin(cycle(d.speed(), t) - i * 0.5f));
                default -> { }
            }
        }
    }

    /** Applies a letter's way of appearing, {@code sinceTyped} ticks after it was typed. */
    public static void appear(GlyphPose g, BarkLetters l, float sinceTyped) {
        float a = sinceTyped;
        switch (l.move()) {
            case INSTANT -> { }
            case FADE -> g.alpha *= c01(a / l.ticks());
            case DROP -> {
                g.dy -= l.distance() * (1 - outCubic(a / l.ticks()));
                g.alpha *= c01(a / 1.5f + 0.2f);
            }
            case RISE -> {
                g.dy += l.distance() * (1 - outCubic(a / l.ticks()));
                g.alpha *= c01(a / 1.5f + 0.2f);
            }
            case POP -> {
                if (a < l.ticks()) {
                    float h = l.ticks() / 2f;
                    g.scale *= a < h ? lerp(0.2f, 1 + l.overshoot(), a / h) : lerp(1 + l.overshoot(), 1, (a - h) / h);
                }
            }
            case SLAM -> {
                if (a < l.ticks()) {
                    g.scale *= l.startSize() - (l.startSize() - 1) * inQuad(a / l.ticks());
                    g.alpha *= c01(a + 0.3f);
                }
            }
            case SLIDE -> {
                g.dx += l.distance() * (1 - outCubic(a / l.ticks()));
                g.alpha *= c01(a / 2 + 0.2f);
            }
        }
    }

    /**
     * Applies the emphasis to a letter of an emphasised run that has been typed. {@code runEnd} is when the run's last
     * letter is typed, and a hold of "until it goes" never settles. Returns this letter's jolt of the bubble in pixels,
     * for stamp. Under reduced motion stretch and swell hold their full size without settling, and stamp does nothing.
     */
    public static float emphasise(GlyphPose g, BarkEmphasis e, float sinceTyped, float t, float runEnd, boolean reducedMotion) {
        switch (e.move()) {
            case STRETCH, SWELL -> {
                boolean stretch = e.move() == BarkEmphasis.Move.STRETCH;
                // held at the room a mod's letter may take, before the easing, so the snap back overshoots as it does below
                float tx = Math.min(stretch ? e.width() : e.size(), GlyphPose.MAX_ROOM);
                float ty = stretch ? 1 : Math.min(e.size(), GlyphPose.MAX_ROOM);
                float f = reducedMotion ? 1 : outCubic(sinceTyped / 3);
                if (!reducedMotion && !e.heldUntilItGoes()) {
                    float st = runEnd + 3 + e.holdTicks();
                    if (t > st) {
                        f = 1 - outOver((t - st) / 6, stretch ? e.snapBack() : e.bounceBack());
                    }
                }
                // the snap back overshoots, which may not take the room below 0 or, for a word narrower than its own, past 4:
                // the room a mod's letter effect reads is one it can set back
                g.layoutX = Math.clamp(1 + (tx - 1) * f, 0f, GlyphPose.MAX_ROOM);
                g.layoutY = Math.clamp(1 + (ty - 1) * f, 0f, GlyphPose.MAX_ROOM);
                return 0;
            }
            case STAMP -> {
                if (reducedMotion) {
                    return 0;
                }
                if (sinceTyped < e.ticks()) {
                    g.scale = e.size() - (e.size() - 1) * inQuad(sinceTyped / e.ticks());
                    g.alpha = c01(sinceTyped + 0.3f);
                }
                return e.jolt() * kick(sinceTyped - e.ticks(), 4);
            }
            default -> {
                return 0;
            }
        }
    }

    private static String tagOf(BarkTextMotion.Move move) {
        return switch (move) {
            case WAVE -> BarkMarkup.WAVE;
            case HOP -> BarkMarkup.HOP;
            case SHAKE -> BarkMarkup.SHAKE;
            case SHIVER -> BarkMarkup.SHIVER;
            case DROOP -> BarkMarkup.DROOP;
            case WOBBLE -> BarkMarkup.WOBBLE;
            case PULSE -> BarkMarkup.PULSE;
            default -> "";
        };
    }

    private static BarkTextMotion defaultsOf(BarkTextMotion.Move move) {
        return switch (move) {
            case WAVE -> BarkTextMotion.wave();
            case HOP -> BarkTextMotion.hop();
            case SHAKE -> BarkTextMotion.shake();
            case SHIVER -> BarkTextMotion.shiver();
            case DROOP -> BarkTextMotion.droop();
            case WOBBLE -> BarkTextMotion.wobble();
            case PULSE -> BarkTextMotion.pulse();
            default -> BarkTextMotion.still();
        };
    }
}
