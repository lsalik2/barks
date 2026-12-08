package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how the bubble reacts to the typing. A value is immutable: pick a move with one of the static factories,
 * which give the move with its defaults, then change a setting with the matching method, which gives a changed copy. A
 * move without a setting refuses it with an {@link IllegalStateException}. Each setting's Javadoc gives the range that
 * looks right in the motion playground; the API itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#NOTHING}: The bubble ignores the typing.</li>
 * <li>{@link Move#HOP_EACH_WORD}: Hops up a little as each word starts.</li>
 * <li>{@link Move#HOP_EACH_LETTER}: Flutters with every letter.</li>
 * <li>{@link Move#SQUASH_EACH_WORD}: Squashes down as each word starts, like a beat.</li>
 * <li>{@link Move#JOLT_EACH_WORD}: Jerks sideways as each word starts, alternating sides.</li>
 * </ul>
 */
public final class BarkTypingReaction {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** The bubble ignores the typing. */
        NOTHING("nothing"),
        /** Hops up a little as each word starts. */
        HOP_EACH_WORD("hopEachWord"),
        /** Flutters with every letter. */
        HOP_EACH_LETTER("hopEachLetter"),
        /** Squashes down as each word starts, like a beat. */
        SQUASH_EACH_WORD("squashEachWord"),
        /** Jerks sideways as each word starts, alternating sides. */
        JOLT_EACH_WORD("joltEachWord");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final float amount;

    private BarkTypingReaction(Move move, float amount) {
        this.move = move;
        this.amount = amount;
    }

    /**
     * Gives the nothing move. The bubble ignores the typing. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkTypingReaction nothing() {
        return new BarkTypingReaction(Move.NOTHING, 0f);
    }

    /**
     * Gives the hopEachWord move. Hops up a little as each word starts. Its defaults: amount 1.
     *
     * @return the move with its defaults
     */
    public static BarkTypingReaction hopEachWord() {
        return new BarkTypingReaction(Move.HOP_EACH_WORD, 1f);
    }

    /**
     * Gives the hopEachLetter move. Flutters with every letter. Its defaults: amount 0.5.
     *
     * @return the move with its defaults
     */
    public static BarkTypingReaction hopEachLetter() {
        return new BarkTypingReaction(Move.HOP_EACH_LETTER, 0.5f);
    }

    /**
     * Gives the squashEachWord move. Squashes down as each word starts, like a beat. Its defaults: amount 0.08.
     *
     * @return the move with its defaults
     */
    public static BarkTypingReaction squashEachWord() {
        return new BarkTypingReaction(Move.SQUASH_EACH_WORD, 0.08f);
    }

    /**
     * Gives the joltEachWord move. Jerks sideways as each word starts, alternating sides. Its defaults: amount 1.
     *
     * @return the move with its defaults
     */
    public static BarkTypingReaction joltEachWord() {
        return new BarkTypingReaction(Move.JOLT_EACH_WORD, 1f);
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
     * Gives the size of the reaction: pixels, or for squashEachWord a fraction of the bubble's height where 0.08 means
     * 8%.
     *
     * @return the size of the reaction: pixels, or for squashEachWord a fraction of the bubble's height where 0.08
     *     means 8%, or 0 if this move has no such setting
     */
    public float amount() {
        return amount;
    }

    /**
     * Gives a copy with a different size of the reaction: pixels, or for squashEachWord a fraction of the bubble's
     * height where 0.08 means 8%. The range that looks right: hopEachWord 0.25 to 4; hopEachLetter 0.25 to 3;
     * squashEachWord 0.02 to 0.25; joltEachWord 0.25 to 4.
     *
     * @param amount the new size of the reaction: pixels, or for squashEachWord a fraction of the bubble's height where
     *               0.08 means 8%
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code amount} is negative or not finite
     */
    public BarkTypingReaction amount(float amount) {
        BarkChecks.requireSetting(move.label, "amount", move == Move.HOP_EACH_WORD
                || move == Move.HOP_EACH_LETTER || move == Move.SQUASH_EACH_WORD
                || move == Move.JOLT_EACH_WORD);
        BarkChecks.zeroOrMore("amount", amount);
        return new BarkTypingReaction(move, amount);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkTypingReaction v
                && move == v.move
                && Float.compare(amount, v.amount) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, amount);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkTypingReaction[hopEachWord, amount=1.0]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkTypingReaction[").append(move.label);
        if (move == Move.HOP_EACH_WORD || move == Move.HOP_EACH_LETTER || move == Move.SQUASH_EACH_WORD
                || move == Move.JOLT_EACH_WORD) {
            sb.append(", amount=").append(amount);
        }
        return sb.append(']').toString();
    }
}
