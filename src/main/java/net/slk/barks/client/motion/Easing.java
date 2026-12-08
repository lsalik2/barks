package net.slk.barks.client.motion;

/** The easing curves and the repeatable noise the motion maths uses. */
public final class Easing {
    private static final float TPS = 20f;

    private Easing() {}

    /** Clamps a value to 0 to 1. */
    public static float c01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /** Blends from a to b as t goes from 0 to 1. */
    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Eases out: fast at first, slowing to a stop. */
    public static float outCubic(float p) {
        float q = 1 - c01(p);
        return 1 - q * q * q;
    }

    /** Eases in: slow at first, then speeding up. */
    public static float inCubic(float p) {
        float q = c01(p);
        return q * q * q;
    }

    /** Eases in, quadratically. */
    public static float inQuad(float p) {
        float q = c01(p);
        return q * q;
    }

    /** Rises to {@code 1 + o} at 60% of the way, then settles at 1. */
    public static float outOver(float p, float o) {
        p = c01(p);
        return p < 0.6f ? (1 + o) * outCubic(p / 0.6f) : 1 + o * (1 - outCubic((p - 0.6f) / 0.4f));
    }

    /** Falls to 1 and bounces to a stop. */
    public static float outBounce(float p) {
        p = c01(p);
        float n = 7.5625f;
        float d = 2.75f;
        if (p < 1 / d) {
            return n * p * p;
        }
        if (p < 2 / d) {
            p -= 1.5f / d;
            return n * p * p + 0.75f;
        }
        if (p < 2.5f / d) {
            p -= 2.25f / d;
            return n * p * p + 0.9375f;
        }
        p -= 2.625f / d;
        return n * p * p + 0.984375f;
    }

    /** A half sine over {@code len} ticks from 0, and 0 outside it. */
    public static float kick(float a, float len) {
        return a < 0 || a > len ? 0 : (float) Math.sin(Math.PI * a / len);
    }

    /** The angle in radians after {@code t} ticks at some cycles a second. */
    public static float cycle(float perSecond, float t) {
        return (float) (2 * Math.PI * perSecond * t / TPS);
    }

    /**
     * The ticks one cycle takes at some cycles a second, {@code 20 / perSecond}, when that is a whole number of ticks, so
     * {@link #cycle} at a tick and at that many ticks later is the same angle, a whole turn on; 0 when it isn't whole.
     */
    public static int cycleTicks(float perSecond) {
        float ticks = TPS / perSecond;
        return ticks >= 1 && ticks <= Integer.MAX_VALUE && ticks == (int) ticks ? (int) ticks : 0;
    }

    /** A repeatable random number from -1 to 1 for a glyph, tick and axis. */
    public static float jitter(int seed, int i, int tick, int axis) {
        int h = seed * 0x9E3779B9 + i * 0x85EBCA6B + tick * 0xC2B2AE35 + axis * 0x27D4EB2F;
        h ^= h >>> 16;
        h *= 0x7FEB352D;
        h ^= h >>> 15;
        h *= 0x846CA68B;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0xFFFFFF * 2f - 1f;
    }
}
