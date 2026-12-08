package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how the letters of a showing line move, for the bubble's whole life. A value is immutable: pick a move with
 * one of the static factories, which give the move with its defaults, then change a setting with the matching method,
 * which gives a changed copy. A move without a setting refuses it with an {@link IllegalStateException}. Each setting's
 * Javadoc gives the range that looks right in the motion playground; the API itself only refuses values that cannot
 * work.
 *
 * <ul>
 * <li>{@link Move#STILL}: The letters stay put. Tags can still move single words.</li>
 * <li>{@link Move#WAVE}: Letters bob in a smooth wave.</li>
 * <li>{@link Move#HOP}: Letters jump one after another, like a ripple running along the line.</li>
 * <li>{@link Move#SHAKE}: Each letter jumps to a new spot every few ticks.</li>
 * <li>{@link Move#SHIVER}: A tiny, fast tremor with the odd flinch.</li>
 * <li>{@link Move#DROOP}: Letters sag lower the longer they are up, with a slow sway.</li>
 * <li>{@link Move#WOBBLE}: Letters drift in small circles, out of step.</li>
 * <li>{@link Move#PULSE}: Letters swell and shrink in a wave.</li>
 * </ul>
 */
public final class BarkTextMotion {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** The letters stay put. Tags can still move single words. */
        STILL("still"),
        /** Letters bob in a smooth wave. */
        WAVE("wave"),
        /** Letters jump one after another, like a ripple running along the line. */
        HOP("hop"),
        /** Each letter jumps to a new spot every few ticks. */
        SHAKE("shake"),
        /** A tiny, fast tremor with the odd flinch. */
        SHIVER("shiver"),
        /** Letters sag lower the longer they are up, with a slow sway. */
        DROOP("droop"),
        /** Letters drift in small circles, out of step. */
        WOBBLE("wobble"),
        /** Letters swell and shrink in a wave. */
        PULSE("pulse");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final float height;
    private final float speed;
    private final float spread;
    private final int gap;
    private final float amount;
    private final int everyTicks;
    private final float flinches;
    private final float sag;
    private final float sway;
    private final float size;

    private BarkTextMotion(
            Move move, float height, float speed, float spread, int gap, float amount, int everyTicks, float flinches,
            float sag, float sway, float size) {
        this.move = move;
        this.height = height;
        this.speed = speed;
        this.spread = spread;
        this.gap = gap;
        this.amount = amount;
        this.everyTicks = everyTicks;
        this.flinches = flinches;
        this.sag = sag;
        this.sway = sway;
        this.size = size;
    }

    /**
     * Gives the still move. The letters stay put. Tags can still move single words. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion still() {
        return new BarkTextMotion(Move.STILL, 0f, 0f, 0f, 0, 0f, 0, 0f, 0f, 0f, 0f);
    }

    /**
     * Gives the wave move. Letters bob in a smooth wave. Its defaults: height 1.5, speed 0.95, spread 0.6.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion wave() {
        return new BarkTextMotion(Move.WAVE, 1.5f, 0.95f, 0.6f, 0, 0f, 0, 0f, 0f, 0f, 0f);
    }

    /**
     * Gives the hop move. Letters jump one after another, like a ripple running along the line. Its defaults: height
     * 2.5, speed 0.7, gap 4.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion hop() {
        return new BarkTextMotion(Move.HOP, 2.5f, 0.7f, 0f, 4, 0f, 0, 0f, 0f, 0f, 0f);
    }

    /**
     * Gives the shake move. Each letter jumps to a new spot every few ticks. Its defaults: amount 1, everyTicks 1.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion shake() {
        return new BarkTextMotion(Move.SHAKE, 0f, 0f, 0f, 0, 1f, 1, 0f, 0f, 0f, 0f);
    }

    /**
     * Gives the shiver move. A tiny, fast tremor with the odd flinch. Its defaults: amount 0.5, flinches 0.3.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion shiver() {
        return new BarkTextMotion(Move.SHIVER, 0f, 0f, 0f, 0, 0.5f, 0, 0.3f, 0f, 0f, 0f);
    }

    /**
     * Gives the droop move. Letters sag lower the longer they are up, with a slow sway. Its defaults: sag 2, sway 0.5.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion droop() {
        return new BarkTextMotion(Move.DROOP, 0f, 0f, 0f, 0, 0f, 0, 0f, 2f, 0.5f, 0f);
    }

    /**
     * Gives the wobble move. Letters drift in small circles, out of step. Its defaults: speed 0.5, size 1.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion wobble() {
        return new BarkTextMotion(Move.WOBBLE, 0f, 0.5f, 0f, 0, 0f, 0, 0f, 0f, 0f, 1f);
    }

    /**
     * Gives the pulse move. Letters swell and shrink in a wave. Its defaults: speed 0.8, size 0.25.
     *
     * @return the move with its defaults
     */
    public static BarkTextMotion pulse() {
        return new BarkTextMotion(Move.PULSE, 0f, 0.8f, 0f, 0, 0f, 0, 0f, 0f, 0f, 0.25f);
    }

    /**
     * Gives the move.
     *
     * @return which move this is
     */
    public Move move() {
        return move;
    }

    /**
     * Gives the height in pixels the letters rise.
     *
     * @return the height in pixels the letters rise, or 0 if this move has no such setting
     */
    public float height() {
        return height;
    }

    /**
     * Gives a copy with a different height in pixels the letters rise. The range that looks right: wave 0.5 to 4; hop 1
     * to 6.
     *
     * @param height the new height in pixels the letters rise
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code height} is negative or not finite
     */
    public BarkTextMotion height(float height) {
        BarkChecks.requireSetting(move.label, "height", move == Move.WAVE || move == Move.HOP);
        BarkChecks.zeroOrMore("height", height);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the speed in cycles a second.
     *
     * @return the speed in cycles a second, or 0 if this move has no such setting
     */
    public float speed() {
        return speed;
    }

    /**
     * Gives a copy with a different speed in cycles a second. The range that looks right: wave 0.2 to 3; hop 0.2 to 2;
     * wobble 0.1 to 2; pulse 0.2 to 3.
     *
     * @param speed the new speed in cycles a second
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code speed} is not above 0 or is not finite
     */
    public BarkTextMotion speed(float speed) {
        BarkChecks.requireSetting(move.label, "speed", move == Move.WAVE || move == Move.HOP
                || move == Move.WOBBLE || move == Move.PULSE);
        BarkChecks.above0("speed", speed);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the spread of the wave along the line.
     *
     * @return the spread of the wave along the line, or 0 if this move has no such setting
     */
    public float spread() {
        return spread;
    }

    /**
     * Gives a copy with a different spread of the wave along the line. The range that looks right: wave 0 to 1.5.
     *
     * @param spread the new spread of the wave along the line
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code spread} is negative or not finite
     */
    public BarkTextMotion spread(float spread) {
        BarkChecks.requireSetting(move.label, "spread", move == Move.WAVE);
        BarkChecks.zeroOrMore("spread", spread);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the number of letters the ripple rests between hops.
     *
     * @return the number of letters the ripple rests between hops, or 0 if this move has no such setting
     */
    public int gap() {
        return gap;
    }

    /**
     * Gives a copy with a different number of letters the ripple rests between hops. The range that looks right: hop 0
     * to 12.
     *
     * @param gap the new number of letters the ripple rests between hops
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code gap} is negative
     */
    public BarkTextMotion gap(int gap) {
        BarkChecks.requireSetting(move.label, "gap", move == Move.HOP);
        BarkChecks.zeroOrMore("gap", gap);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the distance in pixels each letter jumps.
     *
     * @return the distance in pixels each letter jumps, or 0 if this move has no such setting
     */
    public float amount() {
        return amount;
    }

    /**
     * Gives a copy with a different distance in pixels each letter jumps. The range that looks right: shake 0.25 to 3;
     * shiver 0.1 to 1.5.
     *
     * @param amount the new distance in pixels each letter jumps
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code amount} is negative or not finite
     */
    public BarkTextMotion amount(float amount) {
        BarkChecks.requireSetting(move.label, "amount", move == Move.SHAKE || move == Move.SHIVER);
        BarkChecks.zeroOrMore("amount", amount);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the number of ticks between jumps.
     *
     * @return the number of ticks between jumps, or 0 if this move has no such setting
     */
    public int everyTicks() {
        return everyTicks;
    }

    /**
     * Gives a copy with a different number of ticks between jumps. The range that looks right: shake 1 to 6.
     *
     * @param everyTicks the new number of ticks between jumps
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code everyTicks} is below 1
     */
    public BarkTextMotion everyTicks(int everyTicks) {
        BarkChecks.requireSetting(move.label, "everyTicks", move == Move.SHAKE);
        BarkChecks.atLeastOne("everyTicks", everyTicks);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the number of flinches a second.
     *
     * @return the number of flinches a second, or 0 if this move has no such setting
     */
    public float flinches() {
        return flinches;
    }

    /**
     * Gives a copy with a different number of flinches a second. The range that looks right: shiver 0 to 1.
     *
     * @param flinches the new number of flinches a second
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code flinches} is negative or not finite
     */
    public BarkTextMotion flinches(float flinches) {
        BarkChecks.requireSetting(move.label, "flinches", move == Move.SHIVER);
        BarkChecks.zeroOrMore("flinches", flinches);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the distance in pixels the letters sag.
     *
     * @return the distance in pixels the letters sag, or 0 if this move has no such setting
     */
    public float sag() {
        return sag;
    }

    /**
     * Gives a copy with a different distance in pixels the letters sag. The range that looks right: droop 0 to 5.
     *
     * @param sag the new distance in pixels the letters sag
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code sag} is negative or not finite
     */
    public BarkTextMotion sag(float sag) {
        BarkChecks.requireSetting(move.label, "sag", move == Move.DROOP);
        BarkChecks.zeroOrMore("sag", sag);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the distance in pixels of the slow sway.
     *
     * @return the distance in pixels of the slow sway, or 0 if this move has no such setting
     */
    public float sway() {
        return sway;
    }

    /**
     * Gives a copy with a different distance in pixels of the slow sway. The range that looks right: droop 0 to 2.
     *
     * @param sway the new distance in pixels of the slow sway
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code sway} is negative or not finite
     */
    public BarkTextMotion sway(float sway) {
        BarkChecks.requireSetting(move.label, "sway", move == Move.DROOP);
        BarkChecks.zeroOrMore("sway", sway);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Gives the size of the drift in pixels (for wobble) or of the swell as a fraction (for pulse, where 0.25 means 25%
     * bigger).
     *
     * @return the size of the drift in pixels (for wobble) or of the swell as a fraction (for pulse, where 0.25 means
     *     25% bigger), or 0 if this move has no such setting
     */
    public float size() {
        return size;
    }

    /**
     * Gives a copy with a different size of the drift in pixels (for wobble) or of the swell as a fraction (for pulse,
     * where 0.25 means 25% bigger). The range that looks right: wobble 0.25 to 3; pulse 0.05 to 0.8.
     *
     * @param size the new size of the drift in pixels (for wobble) or of the swell as a fraction (for pulse, where 0.25
     *             means 25% bigger)
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code size} is negative or not finite
     */
    public BarkTextMotion size(float size) {
        BarkChecks.requireSetting(move.label, "size", move == Move.WOBBLE || move == Move.PULSE);
        BarkChecks.zeroOrMore("size", size);
        return new BarkTextMotion(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkTextMotion v
                && move == v.move
                && Float.compare(height, v.height) == 0
                && Float.compare(speed, v.speed) == 0
                && Float.compare(spread, v.spread) == 0
                && gap == v.gap
                && Float.compare(amount, v.amount) == 0
                && everyTicks == v.everyTicks
                && Float.compare(flinches, v.flinches) == 0
                && Float.compare(sag, v.sag) == 0
                && Float.compare(sway, v.sway) == 0
                && Float.compare(size, v.size) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, height, speed, spread, gap, amount, everyTicks, flinches, sag, sway, size);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkTextMotion[wave, height=1.5, speed=0.95, spread=0.6]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkTextMotion[").append(move.label);
        if (move == Move.WAVE || move == Move.HOP) {
            sb.append(", height=").append(height);
        }
        if (move == Move.WAVE || move == Move.HOP || move == Move.WOBBLE || move == Move.PULSE) {
            sb.append(", speed=").append(speed);
        }
        if (move == Move.WAVE) {
            sb.append(", spread=").append(spread);
        }
        if (move == Move.HOP) {
            sb.append(", gap=").append(gap);
        }
        if (move == Move.SHAKE || move == Move.SHIVER) {
            sb.append(", amount=").append(amount);
        }
        if (move == Move.SHAKE) {
            sb.append(", everyTicks=").append(everyTicks);
        }
        if (move == Move.SHIVER) {
            sb.append(", flinches=").append(flinches);
        }
        if (move == Move.DROOP) {
            sb.append(", sag=").append(sag);
        }
        if (move == Move.DROOP) {
            sb.append(", sway=").append(sway);
        }
        if (move == Move.WOBBLE || move == Move.PULSE) {
            sb.append(", size=").append(size);
        }
        return sb.append(']').toString();
    }
}
