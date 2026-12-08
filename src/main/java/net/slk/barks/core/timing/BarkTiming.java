package net.slk.barks.core.timing;

import java.util.Objects;
import java.util.Optional;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.ParsedLine;

/** Pure timing formulas for barks. All durations are in ticks. */
public final class BarkTiming {
    /** Default typing speed in characters per second. */
    public static final double DEFAULT_TYPING_CPS = 40.0;
    /** How long a finished bubble lingers before it is gone. */
    public static final int LINGER_TICKS = 80;
    /** Pause between a finished line and the next queued line. */
    public static final int GAP_TICKS = 5;
    /** Shortest hold, 2 seconds. */
    public static final int HOLD_MIN_TICKS = 40;
    /** Longest hold, 10 seconds. */
    public static final int HOLD_MAX_TICKS = 200;
    /** A scene's next turn starts this long after the line before it finishes typing. */
    public static final int BEAT_TICKS = 10;
    /** An aside's default delay into the typing of the line it reacts to. It never starts later than that line finishes typing. */
    public static final int ASIDE_DELAY_TICKS = 20;
    /** An aside's hold, unless its bark has its own duration. */
    public static final int ASIDE_HOLD_TICKS = 20;
    /** A pause's default length. */
    public static final int PAUSE_TICKS = 60;

    private BarkTiming() {}

    /** Returns the hold time for a line of the given length: {@code clamp(1.5 s + 0.06 s * characters, 2 s, 10 s)}. */
    public static int holdTicks(int characters) {
        long ticks = Math.round(20 * (1.5 + 0.06 * characters));
        return (int) Math.max(HOLD_MIN_TICKS, Math.min(HOLD_MAX_TICKS, ticks));
    }

    /**
     * Returns a glyph's typing weight: its own, divided by the emphasis factor when it is emphasised, so emphasised letters
     * take longer. The client shares the budget out by the same weights.
     */
    public static double weight(Glyph<?> glyph, float emphasisFactor) {
        double weight = glyph.typingWeight();
        return glyph.effects().contains(BarkMarkup.EM) ? weight / emphasisFactor : weight;
    }

    /** Returns the ticks needed to type a line, including its pauses, rounded up. */
    public static int typingTicks(ParsedLine<?> line, double charactersPerSecond) {
        return typingTicks(line, charactersPerSecond, 1f);
    }

    /** Returns the ticks needed to type a line, including its pauses, rounded up, with emphasised letters slowed by the factor. */
    public static int typingTicks(ParsedLine<?> line, double charactersPerSecond, float emphasisFactor) {
        double weight = 0;
        long pauses = 0;
        for (Glyph<?> glyph : line.glyphs()) {
            weight += weight(glyph, emphasisFactor);
            pauses += glyph.pauseTicksBefore();
        }
        return (int) Math.ceil(weight / charactersPerSecond * 20 + pauses);
    }

    /**
     * Returns the ticks needed to type the glyphs before an index, including the pauses before them, rounded up: the same
     * sum {@link #typingTicks(ParsedLine, double, float)} makes, cut short. At the line's length it is that sum.
     *
     * @param line          the parsed line
     * @param glyphIndex    the glyph to stop before, from 0 to the line's length
     * @param cps           the typing speed in characters per second
     * @param emphasisFactor how much emphasised letters are slowed
     * @return the ticks until the glyph at the index starts to show, or until the line is done
     */
    public static int typingTicksBefore(ParsedLine<?> line, int glyphIndex, double cps, float emphasisFactor) {
        double weight = 0;
        long pauses = 0;
        for (int i = 0; i < glyphIndex; i++) {
            Glyph<?> glyph = line.glyphs().get(i);
            weight += weight(glyph, emphasisFactor);
            pauses += glyph.pauseTicksBefore();
        }
        return (int) Math.ceil(weight / cps * 20 + pauses);
    }

    /** Returns the ticks an arrival opens the bubble for before typing starts: its length if it opens first, else 0. */
    public static int openingTicks(BarkArrival arrival) {
        return arrival.opensBeforeTyping() ? arrival.ticks() : 0;
    }

    /**
     * Returns the ticks an emotion's arrival opens the bubble for before typing starts. A custom arrival counts when the
     * timings find its effect as an arrival: then it is the move's {@link #ticksOf ticks} if the effect opens before
     * typing, else 0. Otherwise the fallback counts, as {@link #openingTicks(BarkArrival)} gives it.
     *
     * @param emotion the line's emotion
     * @param timings finds the effects' timing
     * @return the ticks before typing starts
     * @throws NullPointerException if {@code emotion} or {@code timings} is null
     */
    public static int openingTicks(BarkEmotion emotion, EffectTimings timings) {
        Objects.requireNonNull(emotion, "emotion");
        Objects.requireNonNull(timings, "timings");
        return emotion.custom(BarkEffect.Kind.ARRIVAL)
                .flatMap(move -> timingOf(move, timings).map(timing -> timing.opensBeforeTyping() ? ticksOf(move, timing) : 0))
                .orElseGet(() -> openingTicks(emotion.arrival()));
    }

    /**
     * Returns how much an emotion slows its emphasised letters, as a factor of the line's speed. A custom emphasis counts
     * when the timings find its effect as an emphasis: then it is the move's {@link #typingSpeedOf typing speed}.
     * Otherwise the fallback's {@link net.slk.barks.api.BarkEmphasis#typingFactor() typing factor} counts.
     *
     * @param emotion the line's emotion
     * @param timings finds the effects' timing
     * @return the factor emphasised letters are typed at, where 0.5 is half speed
     * @throws NullPointerException if {@code emotion} or {@code timings} is null
     */
    public static float emphasisFactor(BarkEmotion emotion, EffectTimings timings) {
        Objects.requireNonNull(emotion, "emotion");
        Objects.requireNonNull(timings, "timings");
        return emotion.custom(BarkEffect.Kind.EMPHASIS)
                .flatMap(move -> timingOf(move, timings).map(timing -> typingSpeedOf(move, timing)))
                .orElseGet(() -> emotion.emphasis().typingFactor());
    }

    /**
     * Returns the length of a custom arrival or leaving: the move's own {@link BarkEffect#TICKS} setting, rounded, if it
     * sets one, else its effect's.
     *
     * @param move   the custom move
     * @param timing its effect's timing
     * @return the length in ticks
     */
    public static int ticksOf(BarkCustomMove move, EffectTiming timing) {
        Float ticks = move.settings().get(BarkEffect.TICKS);
        return ticks != null ? Math.round(ticks) : timing.ticks();
    }

    /**
     * Returns how fast a custom emphasis types its words: the move's own {@link BarkEffect#TYPING_SPEED} setting, if it
     * sets one, else its effect's.
     *
     * @param move   the custom move
     * @param timing its effect's timing
     * @return the factor of the line's speed, where 0.5 is half speed
     */
    public static float typingSpeedOf(BarkCustomMove move, EffectTiming timing) {
        Float speed = move.settings().get(BarkEffect.TYPING_SPEED);
        return speed != null ? speed : timing.typingSpeed();
    }

    /** Finds the timing of a custom move's effect, if the timings know the effect with the move's kind. */
    private static Optional<EffectTiming> timingOf(BarkCustomMove move, EffectTimings timings) {
        return timings.of(move.id()).filter(timing -> timing.kind() == move.kind());
    }

    /**
     * Returns the full turn length: thinking, the arrival's opening, typing and hold, saturating at
     * {@link Integer#MAX_VALUE} instead of overflowing.
     */
    public static int turnTicks(int thinking, int opening, int typing, int hold) {
        return (int) Math.min(Integer.MAX_VALUE, (long) thinking + opening + typing + hold);
    }
}
