package net.slk.barks.client;

import java.util.Arrays;
import java.util.List;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.timing.BarkTiming;

/**
 * When each glyph of a line appears while it types. The server gives the typing time; the client fits its own glyphs into
 * it, so a translation of a different length still types in the same time.
 */
public final class TypingSchedule {
    /** Absorbs floating-point error, so a glyph due at exactly tick n shows at tick n. */
    private static final double EPSILON = 1e-6;

    /** The tick, counted from the start of typing, at which each glyph appears; never decreasing. */
    private final double[] times;

    private TypingSchedule(double[] times) {
        this.times = times;
    }

    /**
     * Schedules glyphs over the typing time. The pauses are taken out of it first, and the rest, the budget, is shared out
     * by the glyphs' typing weights: glyph <i>i</i> appears at {@code Σ_{j≤i}(pause_j + weight_j / Σweight × budget)}. If the
     * pauses add up to more than the typing time, they are scaled down to fit it and the budget is 0.
     *
     * @param glyphs      the line's glyphs
     * @param typingTicks the line's typing time, from the server
     * @return the schedule
     */
    public static TypingSchedule of(List<? extends Glyph<?>> glyphs, int typingTicks) {
        return of(glyphs, typingTicks, 1f);
    }

    /**
     * Schedules glyphs as {@link #of(List, int)} does, with emphasised glyphs weighing {@code 1 / emphasisFactor} as much
     * as they would, so they take longer, as {@link BarkTiming#typingTicks(net.slk.barks.core.markup.ParsedLine, double, float)}
     * counts them on the server.
     *
     * @param glyphs         the line's glyphs
     * @param typingTicks    the line's typing time, from the server
     * @param emphasisFactor the emotion's emphasis typing factor
     * @return the schedule
     */
    public static TypingSchedule of(List<? extends Glyph<?>> glyphs, int typingTicks, float emphasisFactor) {
        double typing = Math.max(0, typingTicks);
        double pauses = 0;
        double weights = 0;
        for (Glyph<?> glyph : glyphs) {
            pauses += Math.max(0, glyph.pauseTicksBefore());
            weights += Math.max(0, BarkTiming.weight(glyph, emphasisFactor));
        }
        double pauseScale = 1;
        double budget = typing - pauses;
        if (pauses > typing) {
            pauseScale = typing / pauses;
            budget = 0;
        }
        double[] times = new double[glyphs.size()];
        double t = 0;
        for (int i = 0; i < times.length; i++) {
            Glyph<?> glyph = glyphs.get(i);
            t += Math.max(0, glyph.pauseTicksBefore()) * pauseScale;
            if (weights > 0) {
                t += Math.max(0, BarkTiming.weight(glyph, emphasisFactor)) / weights * budget;
            }
            times[i] = t;
        }
        return new TypingSchedule(times);
    }

    /**
     * Returns the schedule of a line cut short: its first {@code count} glyphs at their times, then one more, the dash, at
     * {@code dashAt}, the cut. A glyph kept that was due after the cut, as when a cut lands at a marker typing hadn't got to,
     * shows at the cut with the dash.
     *
     * @param count  how many glyphs the cut line keeps
     * @param dashAt when the dash appears, in ticks from the start of typing
     * @return the cut line's schedule
     */
    public TypingSchedule cut(int count, double dashAt) {
        double[] cut = Arrays.copyOf(times, count + 1);
        for (int i = 0; i < count; i++) {
            cut[i] = Math.min(cut[i], dashAt);
        }
        cut[count] = dashAt;
        return new TypingSchedule(cut);
    }

    /**
     * Returns when a glyph appears.
     *
     * @param index the glyph's index
     * @return the time in ticks from the start of typing
     * @throws IndexOutOfBoundsException if there is no such glyph
     */
    public double time(int index) {
        return times[index];
    }

    /**
     * Returns the first whole tick, counted from the start of typing, at which a glyph is visible.
     *
     * @param index the glyph's index
     * @return the tick
     * @throws IndexOutOfBoundsException if there is no such glyph
     */
    public int revealTick(int index) {
        return (int) Math.ceil(times[index] - EPSILON);
    }

    /**
     * Returns how many glyphs are visible at a time during typing.
     *
     * @param ticksIntoTyping ticks since typing started, with the partial tick
     * @return the number of glyphs visible, from the first
     */
    public int visibleCount(float ticksIntoTyping) {
        double t = ticksIntoTyping + EPSILON;
        int low = 0;
        int high = times.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (times[mid] <= t) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }
}
