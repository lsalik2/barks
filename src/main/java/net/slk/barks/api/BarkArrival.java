package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how a bubble arrives. A value is immutable: pick a move with one of the static factories, which give the
 * move with its defaults, then change a setting with the matching method, which gives a changed copy. A move without a
 * setting refuses it with an {@link IllegalStateException}. Each setting's Javadoc gives the range that looks right in
 * the motion playground; the API itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#FADE}: Fades in where it is. This is the default arrival.</li>
 * <li>{@link Move#POP}: Starts small, grows past full size, then settles.</li>
 * <li>{@link Move#RISE}: Floats up out of the speaker's head as it fades in.</li>
 * <li>{@link Move#DROP}: Falls in from above and bounces to a stop.</li>
 * <li>{@link Move#UNROLL}: Opens sideways from the tail. The text starts once it is open.</li>
 * <li>{@link Move#UNFOLD}: Grows upward from the tail. The text starts once it is open.</li>
 * <li>{@link Move#JELLY}: Lands squashed flat, then wobbles into shape.</li>
 * <li>{@link Move#BURST}: Slams in oversized and shudders.</li>
 * <li>{@link Move#PUFF}: Made for thoughts: the tail's dots appear from the head up, then the box puffs out. The text
 *     starts once it is open.</li>
 * </ul>
 */
public final class BarkArrival {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** Fades in where it is. This is the default arrival. */
        FADE("fade"),
        /** Starts small, grows past full size, then settles. */
        POP("pop"),
        /** Floats up out of the speaker's head as it fades in. */
        RISE("rise"),
        /** Falls in from above and bounces to a stop. */
        DROP("drop"),
        /** Opens sideways from the tail. The text starts once it is open. */
        UNROLL("unroll"),
        /** Grows upward from the tail. The text starts once it is open. */
        UNFOLD("unfold"),
        /** Lands squashed flat, then wobbles into shape. */
        JELLY("jelly"),
        /** Slams in oversized and shudders. */
        BURST("burst"),
        /**
         * Made for thoughts: the tail's dots appear from the head up, then the box puffs out. The text starts once it
         * is open.
         */
        PUFF("puff");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final int ticks;
    private final float startSize;
    private final float overshoot;
    private final float distance;
    private final float bounciness;
    private final float squash;
    private final int wobbles;
    private final float shudder;

    private BarkArrival(
            Move move, int ticks, float startSize, float overshoot, float distance, float bounciness, float squash,
            int wobbles, float shudder) {
        this.move = move;
        this.ticks = ticks;
        this.startSize = startSize;
        this.overshoot = overshoot;
        this.distance = distance;
        this.bounciness = bounciness;
        this.squash = squash;
        this.wobbles = wobbles;
        this.shudder = shudder;
    }

    /**
     * Gives the fade move. Fades in where it is. This is the default arrival. Its defaults: ticks 3.
     *
     * @return the move with its defaults
     */
    public static BarkArrival fade() {
        return new BarkArrival(Move.FADE, 3, 0f, 0f, 0f, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the pop move. Starts small, grows past full size, then settles. Its defaults: ticks 6, startSize 0.6,
     * overshoot 0.1.
     *
     * @return the move with its defaults
     */
    public static BarkArrival pop() {
        return new BarkArrival(Move.POP, 6, 0.6f, 0.1f, 0f, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the rise move. Floats up out of the speaker's head as it fades in. Its defaults: ticks 8, distance 8.
     *
     * @return the move with its defaults
     */
    public static BarkArrival rise() {
        return new BarkArrival(Move.RISE, 8, 0f, 0f, 8f, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the drop move. Falls in from above and bounces to a stop. Its defaults: ticks 12, distance 14, bounciness
     * 0.6.
     *
     * @return the move with its defaults
     */
    public static BarkArrival drop() {
        return new BarkArrival(Move.DROP, 12, 0f, 0f, 14f, 0.6f, 0f, 0, 0f);
    }

    /**
     * Gives the unroll move. Opens sideways from the tail. The text starts once it is open. Its defaults: ticks 7,
     * overshoot 0.1.
     *
     * @return the move with its defaults
     */
    public static BarkArrival unroll() {
        return new BarkArrival(Move.UNROLL, 7, 0f, 0.1f, 0f, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the unfold move. Grows upward from the tail. The text starts once it is open. Its defaults: ticks 7,
     * overshoot 0.1.
     *
     * @return the move with its defaults
     */
    public static BarkArrival unfold() {
        return new BarkArrival(Move.UNFOLD, 7, 0f, 0.1f, 0f, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the jelly move. Lands squashed flat, then wobbles into shape. Its defaults: ticks 14, squash 0.35, wobbles
     * 2.
     *
     * @return the move with its defaults
     */
    public static BarkArrival jelly() {
        return new BarkArrival(Move.JELLY, 14, 0f, 0f, 0f, 0f, 0.35f, 2, 0f);
    }

    /**
     * Gives the burst move. Slams in oversized and shudders. Its defaults: ticks 8, overshoot 0.3, shudder 1.5.
     *
     * @return the move with its defaults
     */
    public static BarkArrival burst() {
        return new BarkArrival(Move.BURST, 8, 0f, 0.3f, 0f, 0f, 0f, 0, 1.5f);
    }

    /**
     * Gives the puff move. Made for thoughts: the tail's dots appear from the head up, then the box puffs out. The text
     * starts once it is open. Its defaults: ticks 14, overshoot 0.15.
     *
     * @return the move with its defaults
     */
    public static BarkArrival puff() {
        return new BarkArrival(Move.PUFF, 14, 0f, 0.15f, 0f, 0f, 0f, 0, 0f);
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
     * Gives the length of the arrival in ticks.
     *
     * @return the length of the arrival in ticks, or 0 if this move has no such setting
     */
    public int ticks() {
        return ticks;
    }

    /**
     * Gives a copy with a different length of the arrival in ticks. The range that looks right: fade 1 to 20; pop 2 to
     * 20; rise 2 to 30; drop 4 to 30; unroll 2 to 24; unfold 2 to 24; jelly 4 to 30; burst 3 to 20; puff 6 to 30.
     *
     * @param ticks the new length of the arrival in ticks
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public BarkArrival ticks(int ticks) {
        BarkChecks.requireSetting(move.label, "ticks", move == Move.FADE || move == Move.POP
                || move == Move.RISE || move == Move.DROP || move == Move.UNROLL || move == Move.UNFOLD
                || move == Move.JELLY || move == Move.BURST || move == Move.PUFF);
        BarkChecks.atLeastOne("ticks", ticks);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the size the bubble starts at, as a fraction of its full size.
     *
     * @return the size the bubble starts at, as a fraction of its full size, or 0 if this move has no such setting
     */
    public float startSize() {
        return startSize;
    }

    /**
     * Gives a copy with a different size the bubble starts at, as a fraction of its full size. The range that looks
     * right: pop 0 to 1.
     *
     * @param startSize the new size the bubble starts at, as a fraction of its full size
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code startSize} is negative or not finite
     */
    public BarkArrival startSize(float startSize) {
        BarkChecks.requireSetting(move.label, "startSize", move == Move.POP);
        BarkChecks.zeroOrMore("startSize", startSize);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the fraction of its size the bubble grows past full size, where 0.1 means 10% bigger.
     *
     * @return the fraction of its size the bubble grows past full size, where 0.1 means 10% bigger, or 0 if this move
     *     has no such setting
     */
    public float overshoot() {
        return overshoot;
    }

    /**
     * Gives a copy with a different fraction of its size the bubble grows past full size, where 0.1 means 10% bigger.
     * The range that looks right: pop 0 to 0.6; unroll 0 to 0.4; unfold 0 to 0.4; burst 0 to 0.8; puff 0 to 0.4.
     *
     * @param overshoot the new fraction of its size the bubble grows past full size, where 0.1 means 10% bigger
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code overshoot} is negative or not finite
     */
    public BarkArrival overshoot(float overshoot) {
        BarkChecks.requireSetting(move.label, "overshoot", move == Move.POP || move == Move.UNROLL
                || move == Move.UNFOLD || move == Move.BURST || move == Move.PUFF);
        BarkChecks.zeroOrMore("overshoot", overshoot);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the distance in pixels the bubble travels (for drop, the height it falls from).
     *
     * @return the distance in pixels the bubble travels (for drop, the height it falls from), or 0 if this move has no
     *     such setting
     */
    public float distance() {
        return distance;
    }

    /**
     * Gives a copy with a different distance in pixels the bubble travels (for drop, the height it falls from). The
     * range that looks right: rise 1 to 24; drop 2 to 30.
     *
     * @param distance the new distance in pixels the bubble travels (for drop, the height it falls from)
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code distance} is negative or not finite
     */
    public BarkArrival distance(float distance) {
        BarkChecks.requireSetting(move.label, "distance", move == Move.RISE || move == Move.DROP);
        BarkChecks.zeroOrMore("distance", distance);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the share of its speed the dropping bubble keeps at each bounce, from 0 to 1.
     *
     * @return the share of its speed the dropping bubble keeps at each bounce, from 0 to 1, or 0 if this move has no
     *     such setting
     */
    public float bounciness() {
        return bounciness;
    }

    /**
     * Gives a copy with a different share of its speed the dropping bubble keeps at each bounce, from 0 to 1. The range
     * that looks right: drop 0 to 1.
     *
     * @param bounciness the new share of its speed the dropping bubble keeps at each bounce, from 0 to 1
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code bounciness} is negative or not finite
     */
    public BarkArrival bounciness(float bounciness) {
        BarkChecks.requireSetting(move.label, "bounciness", move == Move.DROP);
        BarkChecks.zeroOrMore("bounciness", bounciness);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the flatness of the landing, as a fraction of the bubble's height.
     *
     * @return the flatness of the landing, as a fraction of the bubble's height, or 0 if this move has no such setting
     */
    public float squash() {
        return squash;
    }

    /**
     * Gives a copy with a different flatness of the landing, as a fraction of the bubble's height. The range that looks
     * right: jelly 0.05 to 0.6.
     *
     * @param squash the new flatness of the landing, as a fraction of the bubble's height
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code squash} is negative or not finite
     */
    public BarkArrival squash(float squash) {
        BarkChecks.requireSetting(move.label, "squash", move == Move.JELLY);
        BarkChecks.zeroOrMore("squash", squash);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the number of wobbles before the bubble is still.
     *
     * @return the number of wobbles before the bubble is still, or 0 if this move has no such setting
     */
    public int wobbles() {
        return wobbles;
    }

    /**
     * Gives a copy with a different number of wobbles before the bubble is still. The range that looks right: jelly 1
     * to 5.
     *
     * @param wobbles the new number of wobbles before the bubble is still
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code wobbles} is below 1
     */
    public BarkArrival wobbles(int wobbles) {
        BarkChecks.requireSetting(move.label, "wobbles", move == Move.JELLY);
        BarkChecks.atLeastOne("wobbles", wobbles);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Gives the size in pixels of the shudder.
     *
     * @return the size in pixels of the shudder, or 0 if this move has no such setting
     */
    public float shudder() {
        return shudder;
    }

    /**
     * Gives a copy with a different size in pixels of the shudder. The range that looks right: burst 0 to 3.
     *
     * @param shudder the new size in pixels of the shudder
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code shudder} is negative or not finite
     */
    public BarkArrival shudder(float shudder) {
        BarkChecks.requireSetting(move.label, "shudder", move == Move.BURST);
        BarkChecks.zeroOrMore("shudder", shudder);
        return new BarkArrival(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Tells whether the text waits until the bubble has finished opening.
     *
     * @return true for {@link Move#UNROLL}, {@link Move#UNFOLD} and {@link Move#PUFF}
     */
    public boolean opensBeforeTyping() {
        return move == Move.UNROLL || move == Move.UNFOLD || move == Move.PUFF;
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkArrival v
                && move == v.move
                && ticks == v.ticks
                && Float.compare(startSize, v.startSize) == 0
                && Float.compare(overshoot, v.overshoot) == 0
                && Float.compare(distance, v.distance) == 0
                && Float.compare(bounciness, v.bounciness) == 0
                && Float.compare(squash, v.squash) == 0
                && wobbles == v.wobbles
                && Float.compare(shudder, v.shudder) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, ticks, startSize, overshoot, distance, bounciness, squash, wobbles, shudder);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkArrival[pop, ticks=6, startSize=0.6, overshoot=0.1]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkArrival[").append(move.label);
        if (move == Move.FADE || move == Move.POP || move == Move.RISE || move == Move.DROP
                || move == Move.UNROLL || move == Move.UNFOLD || move == Move.JELLY
                || move == Move.BURST || move == Move.PUFF) {
            sb.append(", ticks=").append(ticks);
        }
        if (move == Move.POP) {
            sb.append(", startSize=").append(startSize);
        }
        if (move == Move.POP || move == Move.UNROLL || move == Move.UNFOLD || move == Move.BURST || move == Move.PUFF) {
            sb.append(", overshoot=").append(overshoot);
        }
        if (move == Move.RISE || move == Move.DROP) {
            sb.append(", distance=").append(distance);
        }
        if (move == Move.DROP) {
            sb.append(", bounciness=").append(bounciness);
        }
        if (move == Move.JELLY) {
            sb.append(", squash=").append(squash);
        }
        if (move == Move.JELLY) {
            sb.append(", wobbles=").append(wobbles);
        }
        if (move == Move.BURST) {
            sb.append(", shudder=").append(shudder);
        }
        return sb.append(']').toString();
    }
}
