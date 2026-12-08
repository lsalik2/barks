package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how each letter shows up as it is typed. A value is immutable: pick a move with one of the static
 * factories, which give the move with its defaults, then change a setting with the matching method, which gives a
 * changed copy. A move without a setting refuses it with an {@link IllegalStateException}. Each setting's Javadoc gives
 * the range that looks right in the motion playground; the API itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#INSTANT}: Each letter just appears.</li>
 * <li>{@link Move#FADE}: Each letter fades in.</li>
 * <li>{@link Move#DROP}: Each letter falls into place.</li>
 * <li>{@link Move#RISE}: Each letter rises into place.</li>
 * <li>{@link Move#POP}: Each letter pops in past its size.</li>
 * <li>{@link Move#SLAM}: Each letter slams down from big to normal.</li>
 * <li>{@link Move#SLIDE}: Each letter slides in from the right.</li>
 * </ul>
 */
public final class BarkLetters {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** Each letter just appears. */
        INSTANT("instant"),
        /** Each letter fades in. */
        FADE("fade"),
        /** Each letter falls into place. */
        DROP("drop"),
        /** Each letter rises into place. */
        RISE("rise"),
        /** Each letter pops in past its size. */
        POP("pop"),
        /** Each letter slams down from big to normal. */
        SLAM("slam"),
        /** Each letter slides in from the right. */
        SLIDE("slide");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final int ticks;
    private final float distance;
    private final float overshoot;
    private final float startSize;

    private BarkLetters(Move move, int ticks, float distance, float overshoot, float startSize) {
        this.move = move;
        this.ticks = ticks;
        this.distance = distance;
        this.overshoot = overshoot;
        this.startSize = startSize;
    }

    /**
     * Gives the instant move. Each letter just appears. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkLetters instant() {
        return new BarkLetters(Move.INSTANT, 0, 0f, 0f, 0f);
    }

    /**
     * Gives the fade move. Each letter fades in. Its defaults: ticks 4.
     *
     * @return the move with its defaults
     */
    public static BarkLetters fade() {
        return new BarkLetters(Move.FADE, 4, 0f, 0f, 0f);
    }

    /**
     * Gives the drop move. Each letter falls into place. Its defaults: ticks 5, distance 6.
     *
     * @return the move with its defaults
     */
    public static BarkLetters drop() {
        return new BarkLetters(Move.DROP, 5, 6f, 0f, 0f);
    }

    /**
     * Gives the rise move. Each letter rises into place. Its defaults: ticks 5, distance 4.
     *
     * @return the move with its defaults
     */
    public static BarkLetters rise() {
        return new BarkLetters(Move.RISE, 5, 4f, 0f, 0f);
    }

    /**
     * Gives the pop move. Each letter pops in past its size. Its defaults: ticks 4, overshoot 0.4.
     *
     * @return the move with its defaults
     */
    public static BarkLetters pop() {
        return new BarkLetters(Move.POP, 4, 0f, 0.4f, 0f);
    }

    /**
     * Gives the slam move. Each letter slams down from big to normal. Its defaults: ticks 4, startSize 2.5.
     *
     * @return the move with its defaults
     */
    public static BarkLetters slam() {
        return new BarkLetters(Move.SLAM, 4, 0f, 0f, 2.5f);
    }

    /**
     * Gives the slide move. Each letter slides in from the right. Its defaults: ticks 5, distance 6.
     *
     * @return the move with its defaults
     */
    public static BarkLetters slide() {
        return new BarkLetters(Move.SLIDE, 5, 6f, 0f, 0f);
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
     * Gives the length of each letter's appearance in ticks.
     *
     * @return the length of each letter's appearance in ticks, or 0 if this move has no such setting
     */
    public int ticks() {
        return ticks;
    }

    /**
     * Gives a copy with a different length of each letter's appearance in ticks. The range that looks right: fade 1 to
     * 12; drop 2 to 12; rise 2 to 12; pop 2 to 12; slam 2 to 12; slide 2 to 12.
     *
     * @param ticks the new length of each letter's appearance in ticks
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public BarkLetters ticks(int ticks) {
        BarkChecks.requireSetting(move.label, "ticks", move == Move.FADE || move == Move.DROP
                || move == Move.RISE || move == Move.POP || move == Move.SLAM || move == Move.SLIDE);
        BarkChecks.atLeastOne("ticks", ticks);
        return new BarkLetters(move, ticks, distance, overshoot, startSize);
    }

    /**
     * Gives the distance in pixels each letter travels.
     *
     * @return the distance in pixels each letter travels, or 0 if this move has no such setting
     */
    public float distance() {
        return distance;
    }

    /**
     * Gives a copy with a different distance in pixels each letter travels. The range that looks right: drop 1 to 12;
     * rise 1 to 12; slide 1 to 16.
     *
     * @param distance the new distance in pixels each letter travels
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code distance} is negative or not finite
     */
    public BarkLetters distance(float distance) {
        BarkChecks.requireSetting(move.label, "distance", move == Move.DROP || move == Move.RISE || move == Move.SLIDE);
        BarkChecks.zeroOrMore("distance", distance);
        return new BarkLetters(move, ticks, distance, overshoot, startSize);
    }

    /**
     * Gives the fraction of its size a letter grows past full size, where 0.4 means 40% bigger.
     *
     * @return the fraction of its size a letter grows past full size, where 0.4 means 40% bigger, or 0 if this move has
     *     no such setting
     */
    public float overshoot() {
        return overshoot;
    }

    /**
     * Gives a copy with a different fraction of its size a letter grows past full size, where 0.4 means 40% bigger. The
     * range that looks right: pop 0 to 1.
     *
     * @param overshoot the new fraction of its size a letter grows past full size, where 0.4 means 40% bigger
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code overshoot} is negative or not finite
     */
    public BarkLetters overshoot(float overshoot) {
        BarkChecks.requireSetting(move.label, "overshoot", move == Move.POP);
        BarkChecks.zeroOrMore("overshoot", overshoot);
        return new BarkLetters(move, ticks, distance, overshoot, startSize);
    }

    /**
     * Gives the size a letter starts at, as a multiple of its full size.
     *
     * @return the size a letter starts at, as a multiple of its full size, or 0 if this move has no such setting
     */
    public float startSize() {
        return startSize;
    }

    /**
     * Gives a copy with a different size a letter starts at, as a multiple of its full size. The range that looks
     * right: slam 1.5 to 5.
     *
     * @param startSize the new size a letter starts at, as a multiple of its full size
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code startSize} is not above 0 or is not finite
     */
    public BarkLetters startSize(float startSize) {
        BarkChecks.requireSetting(move.label, "startSize", move == Move.SLAM);
        BarkChecks.above0("startSize", startSize);
        return new BarkLetters(move, ticks, distance, overshoot, startSize);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkLetters v
                && move == v.move
                && ticks == v.ticks
                && Float.compare(distance, v.distance) == 0
                && Float.compare(overshoot, v.overshoot) == 0
                && Float.compare(startSize, v.startSize) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, ticks, distance, overshoot, startSize);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkLetters[slam, ticks=4, startSize=2.5]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkLetters[").append(move.label);
        if (move == Move.FADE || move == Move.DROP || move == Move.RISE || move == Move.POP
                || move == Move.SLAM || move == Move.SLIDE) {
            sb.append(", ticks=").append(ticks);
        }
        if (move == Move.DROP || move == Move.RISE || move == Move.SLIDE) {
            sb.append(", distance=").append(distance);
        }
        if (move == Move.POP) {
            sb.append(", overshoot=").append(overshoot);
        }
        if (move == Move.SLAM) {
            sb.append(", startSize=").append(startSize);
        }
        return sb.append(']').toString();
    }
}
