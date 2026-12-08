package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how a bubble leaves. A value is immutable: pick a move with one of the static factories, which give the
 * move with its defaults, then change a setting with the matching method, which gives a changed copy. A move without a
 * setting refuses it with an {@link IllegalStateException}. Each setting's Javadoc gives the range that looks right in
 * the motion playground; the API itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#FADE}: Fades out where it is. This is the default way to leave.</li>
 * <li>{@link Move#POP_OUT}: Swells for a moment, then pops.</li>
 * <li>{@link Move#SHRINK}: Shrinks back down into the tail.</li>
 * <li>{@link Move#FLOAT_AWAY}: Drifts up and fades.</li>
 * <li>{@link Move#SINK}: Sinks down into the speaker and fades.</li>
 * <li>{@link Move#ROLL_UP}: Closes in from the sides, like unroll in reverse.</li>
 * <li>{@link Move#DEFLATE}: Squashes flat as it fades.</li>
 * </ul>
 */
public final class BarkLeaving {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** Fades out where it is. This is the default way to leave. */
        FADE("fade"),
        /** Swells for a moment, then pops. */
        POP_OUT("popOut"),
        /** Shrinks back down into the tail. */
        SHRINK("shrink"),
        /** Drifts up and fades. */
        FLOAT_AWAY("floatAway"),
        /** Sinks down into the speaker and fades. */
        SINK("sink"),
        /** Closes in from the sides, like unroll in reverse. */
        ROLL_UP("rollUp"),
        /** Squashes flat as it fades. */
        DEFLATE("deflate");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final int ticks;
    private final float swell;
    private final float distance;

    private BarkLeaving(Move move, int ticks, float swell, float distance) {
        this.move = move;
        this.ticks = ticks;
        this.swell = swell;
        this.distance = distance;
    }

    /**
     * Gives the fade move. Fades out where it is. This is the default way to leave. Its defaults: ticks 10.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving fade() {
        return new BarkLeaving(Move.FADE, 10, 0f, 0f);
    }

    /**
     * Gives the popOut move. Swells for a moment, then pops. Its defaults: ticks 5, swell 0.15.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving popOut() {
        return new BarkLeaving(Move.POP_OUT, 5, 0.15f, 0f);
    }

    /**
     * Gives the shrink move. Shrinks back down into the tail. Its defaults: ticks 6.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving shrink() {
        return new BarkLeaving(Move.SHRINK, 6, 0f, 0f);
    }

    /**
     * Gives the floatAway move. Drifts up and fades. Its defaults: ticks 12, distance 10.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving floatAway() {
        return new BarkLeaving(Move.FLOAT_AWAY, 12, 0f, 10f);
    }

    /**
     * Gives the sink move. Sinks down into the speaker and fades. Its defaults: ticks 16, distance 8.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving sink() {
        return new BarkLeaving(Move.SINK, 16, 0f, 8f);
    }

    /**
     * Gives the rollUp move. Closes in from the sides, like unroll in reverse. Its defaults: ticks 8.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving rollUp() {
        return new BarkLeaving(Move.ROLL_UP, 8, 0f, 0f);
    }

    /**
     * Gives the deflate move. Squashes flat as it fades. Its defaults: ticks 10.
     *
     * @return the move with its defaults
     */
    public static BarkLeaving deflate() {
        return new BarkLeaving(Move.DEFLATE, 10, 0f, 0f);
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
     * Gives the length of the departure in ticks.
     *
     * @return the length of the departure in ticks, or 0 if this move has no such setting
     */
    public int ticks() {
        return ticks;
    }

    /**
     * Gives a copy with a different length of the departure in ticks. The range that looks right: fade 1 to 30; popOut
     * 2 to 15; shrink 2 to 20; floatAway 4 to 30; sink 4 to 30; rollUp 2 to 20; deflate 3 to 24.
     *
     * @param ticks the new length of the departure in ticks
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public BarkLeaving ticks(int ticks) {
        BarkChecks.requireSetting(move.label, "ticks", move == Move.FADE || move == Move.POP_OUT
                || move == Move.SHRINK || move == Move.FLOAT_AWAY || move == Move.SINK
                || move == Move.ROLL_UP || move == Move.DEFLATE);
        BarkChecks.atLeastOne("ticks", ticks);
        return new BarkLeaving(move, ticks, swell, distance);
    }

    /**
     * Gives the fraction of its size the bubble swells before it pops, where 0.15 means 15% bigger.
     *
     * @return the fraction of its size the bubble swells before it pops, where 0.15 means 15% bigger, or 0 if this move
     *     has no such setting
     */
    public float swell() {
        return swell;
    }

    /**
     * Gives a copy with a different fraction of its size the bubble swells before it pops, where 0.15 means 15% bigger.
     * The range that looks right: popOut 0 to 0.5.
     *
     * @param swell the new fraction of its size the bubble swells before it pops, where 0.15 means 15% bigger
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code swell} is negative or not finite
     */
    public BarkLeaving swell(float swell) {
        BarkChecks.requireSetting(move.label, "swell", move == Move.POP_OUT);
        BarkChecks.zeroOrMore("swell", swell);
        return new BarkLeaving(move, ticks, swell, distance);
    }

    /**
     * Gives the distance in pixels the bubble travels.
     *
     * @return the distance in pixels the bubble travels, or 0 if this move has no such setting
     */
    public float distance() {
        return distance;
    }

    /**
     * Gives a copy with a different distance in pixels the bubble travels. The range that looks right: floatAway 2 to
     * 30; sink 2 to 20.
     *
     * @param distance the new distance in pixels the bubble travels
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code distance} is negative or not finite
     */
    public BarkLeaving distance(float distance) {
        BarkChecks.requireSetting(move.label, "distance", move == Move.FLOAT_AWAY || move == Move.SINK);
        BarkChecks.zeroOrMore("distance", distance);
        return new BarkLeaving(move, ticks, swell, distance);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkLeaving v
                && move == v.move
                && ticks == v.ticks
                && Float.compare(swell, v.swell) == 0
                && Float.compare(distance, v.distance) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, ticks, swell, distance);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkLeaving[popOut, ticks=5, swell=0.15]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkLeaving[").append(move.label);
        if (move == Move.FADE || move == Move.POP_OUT || move == Move.SHRINK || move == Move.FLOAT_AWAY
                || move == Move.SINK || move == Move.ROLL_UP || move == Move.DEFLATE) {
            sb.append(", ticks=").append(ticks);
        }
        if (move == Move.POP_OUT) {
            sb.append(", swell=").append(swell);
        }
        if (move == Move.FLOAT_AWAY || move == Move.SINK) {
            sb.append(", distance=").append(distance);
        }
        return sb.append(']').toString();
    }
}
