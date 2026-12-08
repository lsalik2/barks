package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes what an emphasised word, written {@code <em>...</em>}, does. A value is immutable: pick a move with one of
 * the static factories, which give the move with its defaults, then change a setting with the matching method, which
 * gives a changed copy. A move without a setting refuses it with an {@link IllegalStateException}. Each setting's
 * Javadoc gives the range that looks right in the motion playground; the API itself only refuses values that cannot
 * work.
 *
 * <ul>
 * <li>{@link Move#NOTHING}: Emphasised words look like the rest.</li>
 * <li>{@link Move#STRETCH}: The word types out wide, and the bubble widens with each letter. Then it snaps back.</li>
 * <li>{@link Move#SWELL}: The word grows tall and wide, and the bubble grows with it. Then both settle back.</li>
 * <li>{@link Move#STAMP}: Each letter slams down big, and the bubble jolts.</li>
 * </ul>
 */
public final class BarkEmphasis {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** Emphasised words look like the rest. */
        NOTHING("nothing"),
        /** The word types out wide, and the bubble widens with each letter. Then it snaps back. */
        STRETCH("stretch"),
        /** The word grows tall and wide, and the bubble grows with it. Then both settle back. */
        SWELL("swell"),
        /** Each letter slams down big, and the bubble jolts. */
        STAMP("stamp");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    /** The hold of stretch and swell by default, which a word held until the bubble leaves keeps too. */
    private static final int DEFAULT_HOLD_TICKS = 20;

    private final Move move;
    private final float width;
    private final float size;
    private final float typingSpeed;
    private final int holdTicks;
    private final boolean heldUntilItGoes;
    private final float snapBack;
    private final float bounceBack;
    private final int ticks;
    private final float jolt;

    private BarkEmphasis(
            Move move, float width, float size, float typingSpeed, int holdTicks, boolean heldUntilItGoes,
            float snapBack, float bounceBack, int ticks, float jolt) {
        this.move = move;
        this.width = width;
        this.size = size;
        this.typingSpeed = typingSpeed;
        this.holdTicks = holdTicks;
        this.heldUntilItGoes = heldUntilItGoes;
        this.snapBack = snapBack;
        this.bounceBack = bounceBack;
        this.ticks = ticks;
        this.jolt = jolt;
    }

    /**
     * Gives the nothing move. Emphasised words look like the rest. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkEmphasis nothing() {
        return new BarkEmphasis(Move.NOTHING, 0f, 0f, 0f, 0, false, 0f, 0f, 0, 0f);
    }

    /**
     * Gives the stretch move. The word types out wide, and the bubble widens with each letter. Then it snaps back. Its
     * defaults: width 1.7, typingSpeed 0.4, holdTicks 20, snapBack 0.3, which takes each letter 0.21 below its normal
     * room on the way back.
     *
     * @return the move with its defaults
     */
    public static BarkEmphasis stretch() {
        return new BarkEmphasis(Move.STRETCH, 1.7f, 0f, 0.4f, DEFAULT_HOLD_TICKS, false, 0.3f, 0f, 0, 0f);
    }

    /**
     * Gives the swell move. The word grows tall and wide, and the bubble grows with it. Then both settle back. Its
     * defaults: size 1.8, typingSpeed 0.4, holdTicks 20, bounceBack 0.3, which takes each letter 0.24 below its normal
     * room on the way back.
     *
     * @return the move with its defaults
     */
    public static BarkEmphasis swell() {
        return new BarkEmphasis(Move.SWELL, 0f, 1.8f, 0.4f, DEFAULT_HOLD_TICKS, false, 0f, 0.3f, 0, 0f);
    }

    /**
     * Gives the stamp move. Each letter slams down big, and the bubble jolts. Its defaults: size 3, typingSpeed 0.3,
     * ticks 4, jolt 2.
     *
     * @return the move with its defaults
     */
    public static BarkEmphasis stamp() {
        return new BarkEmphasis(Move.STAMP, 0f, 3f, 0.3f, 0, false, 0f, 0f, 4, 2f);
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
     * Gives the width of the word, as a multiple of its normal width.
     *
     * @return the width of the word, as a multiple of its normal width, or 0 if this move has no such setting
     */
    public float width() {
        return width;
    }

    /**
     * Gives a copy with a different width of the word, as a multiple of its normal width. The range that looks right:
     * stretch 1.1 to 3. A word is laid out at most 4 times its normal width, so a larger width is held at 4.
     *
     * @param width the new width of the word, as a multiple of its normal width
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code width} is not above 0 or is not finite
     */
    public BarkEmphasis width(float width) {
        BarkChecks.requireSetting(move.label, "width", move == Move.STRETCH);
        BarkChecks.above0("width", width);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the size of the word, as a multiple of its normal size (for stamp, the size each letter starts at).
     *
     * @return the size of the word, as a multiple of its normal size (for stamp, the size each letter starts at), or 0
     *     if this move has no such setting
     */
    public float size() {
        return size;
    }

    /**
     * Gives a copy with a different size of the word, as a multiple of its normal size (for stamp, the size each letter
     * starts at). The range that looks right: swell 1.1 to 3; stamp 1.5 to 5. A swollen word is laid out at most 4 times
     * its normal size, so a larger size is held at 4; the size a stamped letter starts at isn't held.
     *
     * @param size the new size of the word, as a multiple of its normal size (for stamp, the size each letter starts
     *             at)
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code size} is not above 0 or is not finite
     */
    public BarkEmphasis size(float size) {
        BarkChecks.requireSetting(move.label, "size", move == Move.SWELL || move == Move.STAMP);
        BarkChecks.above0("size", size);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the typing speed inside the word, as a multiple of the normal speed.
     *
     * @return the typing speed inside the word, as a multiple of the normal speed, or 0 if this move has no such
     *     setting
     */
    public float typingSpeed() {
        return typingSpeed;
    }

    /**
     * Gives a copy with a different typing speed inside the word, as a multiple of the normal speed. The range that
     * looks right: stretch 0.1 to 1; swell 0.1 to 1; stamp 0.1 to 1.
     *
     * @param typingSpeed the new typing speed inside the word, as a multiple of the normal speed
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code typingSpeed} is not above 0 or is not finite
     */
    public BarkEmphasis typingSpeed(float typingSpeed) {
        BarkChecks.requireSetting(move.label, "typingSpeed", move == Move.STRETCH || move == Move.SWELL
                || move == Move.STAMP);
        BarkChecks.above0("typingSpeed", typingSpeed);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the number of ticks the word stays big before it settles back; setting it clears {@link #untilItGoes()}.
     * While the word is held until the bubble leaves, this is the move's default, 20, and isn't used.
     *
     * @return the number of ticks the word stays big before it settles back; setting it clears {@link #untilItGoes()},
     *     20 while the word is held until the bubble leaves, or 0 if this move has no such setting
     */
    public int holdTicks() {
        return holdTicks;
    }

    /**
     * Gives a copy with a different number of ticks the word stays big before it settles back; setting it clears {@link
     * #untilItGoes()}. The range that looks right: stretch 0 to 59; swell 0 to 59.
     *
     * @param holdTicks the new number of ticks the word stays big before it settles back; setting it clears {@link
     *                  #untilItGoes()}
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code holdTicks} is negative
     */
    public BarkEmphasis holdTicks(int holdTicks) {
        BarkChecks.requireSetting(move.label, "holdTicks", move == Move.STRETCH || move == Move.SWELL);
        BarkChecks.zeroOrMore("holdTicks", holdTicks);
        return new BarkEmphasis(move, width, size, typingSpeed, holdTicks, false, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Tells whether the word stays big until the bubble leaves.
     *
     * @return whether the word stays big until the bubble leaves, or false if this move has no such setting
     */
    public boolean heldUntilItGoes() {
        return heldUntilItGoes;
    }

    /**
     * Gives the overshoot of the snap back, as a fraction of the stretch: on the way back, each letter dips below its normal
     * room by (width − 1) × snapBack, stopping at no room at all, so the defaults, width 1.7 and snapBack 0.3, take it 0.21
     * below. It is measured on the letters, not the bubble.
     *
     * @return the overshoot of the snap back, as a fraction of the stretch, or 0 if this move has no such setting
     */
    public float snapBack() {
        return snapBack;
    }

    /**
     * Gives a copy with a different overshoot of the snap back, as a fraction of the stretch: on the way back, each letter
     * dips below its normal room by (width − 1) × snapBack, stopping at no room at all. It is measured on the letters, not
     * the bubble. The range that looks right: stretch 0 to 0.8.
     *
     * @param snapBack the new overshoot of the snap back, as a fraction of the stretch
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code snapBack} is negative or not finite
     */
    public BarkEmphasis snapBack(float snapBack) {
        BarkChecks.requireSetting(move.label, "snapBack", move == Move.STRETCH);
        BarkChecks.zeroOrMore("snapBack", snapBack);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the overshoot of the bounce back, as a fraction of the swell: on the way back, each letter dips below its normal
     * room by (size − 1) × bounceBack, across and up, stopping at no room at all, so the defaults, size 1.8 and bounceBack
     * 0.3, take it 0.24 below. It is measured on the letters, not the bubble.
     *
     * @return the overshoot of the bounce back, as a fraction of the swell, or 0 if this move has no such setting
     */
    public float bounceBack() {
        return bounceBack;
    }

    /**
     * Gives a copy with a different overshoot of the bounce back, as a fraction of the swell: on the way back, each letter
     * dips below its normal room by (size − 1) × bounceBack, across and up, stopping at no room at all. It is measured on the
     * letters, not the bubble. The range that looks right: swell 0 to 0.8.
     *
     * @param bounceBack the new overshoot of the bounce back, as a fraction of the swell
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code bounceBack} is negative or not finite
     */
    public BarkEmphasis bounceBack(float bounceBack) {
        BarkChecks.requireSetting(move.label, "bounceBack", move == Move.SWELL);
        BarkChecks.zeroOrMore("bounceBack", bounceBack);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the length in ticks of each letter's slam.
     *
     * @return the length in ticks of each letter's slam, or 0 if this move has no such setting
     */
    public int ticks() {
        return ticks;
    }

    /**
     * Gives a copy with a different length in ticks of each letter's slam. The range that looks right: stamp 2 to 10.
     *
     * @param ticks the new length in ticks of each letter's slam
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public BarkEmphasis ticks(int ticks) {
        BarkChecks.requireSetting(move.label, "ticks", move == Move.STAMP);
        BarkChecks.atLeastOne("ticks", ticks);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the size in pixels of the bubble's jolt.
     *
     * @return the size in pixels of the bubble's jolt, or 0 if this move has no such setting
     */
    public float jolt() {
        return jolt;
    }

    /**
     * Gives a copy with a different size in pixels of the bubble's jolt. The range that looks right: stamp 0 to 4.
     *
     * @param jolt the new size in pixels of the bubble's jolt
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code jolt} is negative or not finite
     */
    public BarkEmphasis jolt(float jolt) {
        BarkChecks.requireSetting(move.label, "jolt", move == Move.STAMP);
        BarkChecks.zeroOrMore("jolt", jolt);
        return new BarkEmphasis(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives a copy whose word stays big until the bubble leaves, instead of for a number of ticks. Its
     * {@link #holdTicks()} goes back to the move's default, so emphases that differ only in the hold they had before are
     * equal once held. Setting {@link #holdTicks(int)} afterwards clears this.
     *
     * @return a copy held until the bubble leaves
     * @throws IllegalStateException if this move has no such setting
     */
    public BarkEmphasis untilItGoes() {
        BarkChecks.requireSetting(move.label, "untilItGoes", move == Move.STRETCH || move == Move.SWELL);
        return new BarkEmphasis(
                move, width, size, typingSpeed, DEFAULT_HOLD_TICKS, true, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Gives the typing speed to use inside the emphasised word.
     *
     * @return {@link #typingSpeed()} for stretch, swell and stamp, and 1 for nothing
     */
    public float typingFactor() {
        return move == Move.NOTHING ? 1f : typingSpeed;
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkEmphasis v
                && move == v.move
                && Float.compare(width, v.width) == 0
                && Float.compare(size, v.size) == 0
                && Float.compare(typingSpeed, v.typingSpeed) == 0
                && holdTicks == v.holdTicks
                && heldUntilItGoes == v.heldUntilItGoes
                && Float.compare(snapBack, v.snapBack) == 0
                && Float.compare(bounceBack, v.bounceBack) == 0
                && ticks == v.ticks
                && Float.compare(jolt, v.jolt) == 0;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(
                move, width, size, typingSpeed, holdTicks, heldUntilItGoes, snapBack, bounceBack, ticks, jolt);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkEmphasis[stamp, size=3.0, typingSpeed=0.3, ticks=4, jolt=2.0]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkEmphasis[").append(move.label);
        if (move == Move.STRETCH) {
            sb.append(", width=").append(width);
        }
        if (move == Move.SWELL || move == Move.STAMP) {
            sb.append(", size=").append(size);
        }
        if (move == Move.STRETCH || move == Move.SWELL || move == Move.STAMP) {
            sb.append(", typingSpeed=").append(typingSpeed);
        }
        if (move == Move.STRETCH || move == Move.SWELL) {
            sb.append(", holdTicks=").append((heldUntilItGoes ? "untilItGoes" : String.valueOf(holdTicks)));
        }
        if (move == Move.STRETCH) {
            sb.append(", snapBack=").append(snapBack);
        }
        if (move == Move.SWELL) {
            sb.append(", bounceBack=").append(bounceBack);
        }
        if (move == Move.STAMP) {
            sb.append(", ticks=").append(ticks);
        }
        if (move == Move.STAMP) {
            sb.append(", jolt=").append(jolt);
        }
        return sb.append(']').toString();
    }
}
