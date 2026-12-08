package net.slk.barks.core.config;

import net.slk.barks.api.BarkShape;

/** Server-side settings, stored in {@code barks-server.json}. */
public final class ServerConfig {
    /** Hearing range per bubble shape, in blocks. */
    public static final class Ranges {
        public double speech = 24;
        public double thought = 24;
        public double shout = 64;
        public double whisper = 8;
    }

    public Ranges ranges = new Ranges();
    public boolean allowSeeThrough = true;
    public boolean joinNotices = true;

    /** Returns the range in blocks for a shape. */
    public double range(BarkShape shape) {
        return switch (shape) {
            case SPEECH -> ranges.speech;
            case THOUGHT -> ranges.thought;
            case SHOUT -> ranges.shout;
            case WHISPER -> ranges.whisper;
        };
    }

    /**
     * Fixes this config in place, resetting any range that is not finite (Gson reads {@code NaN} and {@code Infinity}) or is 0
     * or less to its default, and returns it.
     */
    public ServerConfig sanitized() {
        Ranges defaults = new Ranges();
        if (ranges == null) {
            ranges = defaults;
            return this;
        }
        ranges.speech = valid(ranges.speech, defaults.speech);
        ranges.thought = valid(ranges.thought, defaults.thought);
        ranges.shout = valid(ranges.shout, defaults.shout);
        ranges.whisper = valid(ranges.whisper, defaults.whisper);
        return this;
    }

    private static double valid(double range, double fallback) {
        return Double.isFinite(range) && range > 0 ? range : fallback;
    }
}
