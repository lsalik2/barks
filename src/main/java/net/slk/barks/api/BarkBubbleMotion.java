package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how the whole bubble moves while it is up; the motion eases in over the bubble's first 8 ticks. A value is
 * immutable: pick a move with one of the static factories, which give the move with its defaults, then change a setting
 * with the matching method, which gives a changed copy. A move without a setting refuses it with an {@link
 * IllegalStateException}. Each setting's Javadoc gives the range that looks right in the motion playground; the API
 * itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#STILL}: The bubble stays put.</li>
 * <li>{@link Move#BOB}: Floats gently up and down.</li>
 * <li>{@link Move#BREATHE}: Swells and shrinks a little, slowly.</li>
 * <li>{@link Move#SHAKE}: The whole bubble shakes.</li>
 * <li>{@link Move#SHIVER}: The whole bubble trembles sideways.</li>
 * <li>{@link Move#SINK}: Sags slowly lower, swaying a little.</li>
 * </ul>
 */
public final class BarkBubbleMotion {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** The bubble stays put. */
        STILL("still"),
        /** Floats gently up and down. */
        BOB("bob"),
        /** Swells and shrinks a little, slowly. */
        BREATHE("breathe"),
        /** The whole bubble shakes. */
        SHAKE("shake"),
        /** The whole bubble trembles sideways. */
        SHIVER("shiver"),
        /** Sags slowly lower, swaying a little. */
        SINK("sink");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final float amount;
    private final float speed;
    private final int everyTicks;
    private final float sway;

    private BarkBubbleMotion(Move move, float amount, float speed, int everyTicks, float sway) {
        this.move = move;
        this.amount = amount;
        this.speed = speed;
        this.everyTicks = everyTicks;
        this.sway = sway;
    }

    /**
     * Gives the still move. The bubble stays put. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion still() {
        return new BarkBubbleMotion(Move.STILL, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the bob move. Floats gently up and down. Its defaults: amount 1, speed 0.5.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion bob() {
        return new BarkBubbleMotion(Move.BOB, 1f, 0.5f, 0, 0f);
    }

    /**
     * Gives the breathe move. Swells and shrinks a little, slowly. Its defaults: amount 0.03, speed 0.4.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion breathe() {
        return new BarkBubbleMotion(Move.BREATHE, 0.03f, 0.4f, 0, 0f);
    }

    /**
     * Gives the shake move. The whole bubble shakes. Its defaults: amount 1, everyTicks 1.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion shake() {
        return new BarkBubbleMotion(Move.SHAKE, 1f, 0f, 1, 0f);
    }

    /**
     * Gives the shiver move. The whole bubble trembles sideways. Its defaults: amount 0.5.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion shiver() {
        return new BarkBubbleMotion(Move.SHIVER, 0.5f, 0f, 0, 0f);
    }

    /**
     * Gives the sink move. Sags slowly lower, swaying a little. Its defaults: amount 3, sway 0.5.
     *
     * @return the move with its defaults
     */
    public static BarkBubbleMotion sink() {
        return new BarkBubbleMotion(Move.SINK, 3f, 0f, 0, 0.5f);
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
     * Gives the size of the motion: pixels, or for breathe a fraction of the bubble's size where 0.03 means 3% bigger.
     *
     * @return the size of the motion: pixels, or for breathe a fraction of the bubble's size where 0.03 means 3%
     *     bigger, or 0 if this move has no such setting
     */
    public float amount() {
        return amount;
    }

    /**
     * Gives a copy with a different size of the motion: pixels, or for breathe a fraction of the bubble's size where
     * 0.03 means 3% bigger. The range that looks right: bob 0.25 to 4; breathe 0.01 to 0.1; shake 0.25 to 3; shiver 0.1
     * to 1.5; sink 0.5 to 8.
     *
     * @param amount the new size of the motion: pixels, or for breathe a fraction of the bubble's size where 0.03 means
     *               3% bigger
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code amount} is negative or not finite
     */
    public BarkBubbleMotion amount(float amount) {
        BarkChecks.requireSetting(move.label, "amount", move == Move.BOB || move == Move.BREATHE
                || move == Move.SHAKE || move == Move.SHIVER || move == Move.SINK);
        BarkChecks.zeroOrMore("amount", amount);
        return new BarkBubbleMotion(move, amount, speed, everyTicks, sway);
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
     * Gives a copy with a different speed in cycles a second. The range that looks right: bob 0.1 to 2; breathe 0.1 to
     * 2.
     *
     * @param speed the new speed in cycles a second
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code speed} is not above 0 or is not finite
     */
    public BarkBubbleMotion speed(float speed) {
        BarkChecks.requireSetting(move.label, "speed", move == Move.BOB || move == Move.BREATHE);
        BarkChecks.above0("speed", speed);
        return new BarkBubbleMotion(move, amount, speed, everyTicks, sway);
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
    public BarkBubbleMotion everyTicks(int everyTicks) {
        BarkChecks.requireSetting(move.label, "everyTicks", move == Move.SHAKE);
        BarkChecks.atLeastOne("everyTicks", everyTicks);
        return new BarkBubbleMotion(move, amount, speed, everyTicks, sway);
    }

    /**
     * Gives the distance in pixels of the sway.
     *
     * @return the distance in pixels of the sway, or 0 if this move has no such setting
     */
    public float sway() {
        return sway;
    }

    /**
     * Gives a copy with a different distance in pixels of the sway. The range that looks right: sink 0 to 2.
     *
     * @param sway the new distance in pixels of the sway
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code sway} is negative or not finite
     */
    public BarkBubbleMotion sway(float sway) {
        BarkChecks.requireSetting(move.label, "sway", move == Move.SINK);
        BarkChecks.zeroOrMore("sway", sway);
        return new BarkBubbleMotion(move, amount, speed, everyTicks, sway);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkBubbleMotion v
                && move == v.move
                && Float.compare(amount, v.amount) == 0
                && Float.compare(speed, v.speed) == 0
                && everyTicks == v.everyTicks
                && Float.compare(sway, v.sway) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, amount, speed, everyTicks, sway);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkBubbleMotion[bob, amount=1.0, speed=0.5]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkBubbleMotion[").append(move.label);
        if (move == Move.BOB || move == Move.BREATHE || move == Move.SHAKE || move == Move.SHIVER
                || move == Move.SINK) {
            sb.append(", amount=").append(amount);
        }
        if (move == Move.BOB || move == Move.BREATHE) {
            sb.append(", speed=").append(speed);
        }
        if (move == Move.SHAKE) {
            sb.append(", everyTicks=").append(everyTicks);
        }
        if (move == Move.SINK) {
            sb.append(", sway=").append(sway);
        }
        return sb.append(']').toString();
    }
}
