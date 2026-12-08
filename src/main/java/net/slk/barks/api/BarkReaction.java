package net.slk.barks.api;

import java.util.OptionalInt;

/**
 * How a scene's line reacts to the line before it. Set it on the reacting line's turn with
 * {@link BarkTurn#reaction(BarkReaction)}; a turn without one waits for the line before it to finish typing, then a short
 * beat. A value is immutable: get one from a factory.
 *
 * <ul>
 * <li>{@link #cutIn()}: the line starts before the one before it is done, which stops where it was, mid-word, with a dash.</li>
 * <li>{@link #shoutOver()}: a cut in whose bubble grows over the cut one, which is knocked aside and fades out.</li>
 * <li>{@link #flinch()}: the scene's other showing bubbles jump back, wobble and settle, as the line comes on its turn.</li>
 * <li>{@link #aside()}: a small, quick bubble while the line before it is typing. It isn't a turn: nobody waits for it.</li>
 * <li>{@link #atSameTime()}: the line starts with the one before it, and both type together.</li>
 * </ul>
 *
 * <p>A cut in, a shout over, an aside and a line at the same time react to a line: the turn right before them must be a line,
 * not the scene's start or a waiting step, and the turn they react to, the closest one before them that isn't an aside, must
 * be another speaker's. {@link BarkScene.Builder#build()} refuses a scene that breaks this. A flinch reacts to nothing, so it
 * may come anywhere.
 *
 * <p>Later 1.x versions may add kinds of reaction. Each query names the kinds it is true for, and a kind added later answers
 * false to every query it doesn't name, so code that asks the queries in turn needs a fallback.
 */
public final class BarkReaction {
    /** The kinds, private so that no code switches over them. */
    private enum Kind {
        CUT_IN("cutIn"),
        SHOUT_OVER("shoutOver"),
        FLINCH("flinch"),
        ASIDE("aside"),
        AT_SAME_TIME("atSameTime");

        private final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    private static final BarkReaction CUT_IN = new BarkReaction(Kind.CUT_IN, -1);
    private static final BarkReaction SHOUT_OVER = new BarkReaction(Kind.SHOUT_OVER, -1);
    private static final BarkReaction FLINCH = new BarkReaction(Kind.FLINCH, -1);
    private static final BarkReaction ASIDE = new BarkReaction(Kind.ASIDE, -1);
    private static final BarkReaction AT_SAME_TIME = new BarkReaction(Kind.AT_SAME_TIME, -1);

    private final Kind kind;
    /** The ticks into the reacted-to line's typing, or -1 for the kind's own default. */
    private final int delayTicks;

    private BarkReaction(Kind kind, int delayTicks) {
        this.kind = kind;
        this.delayTicks = delayTicks;
    }

    /**
     * Gives a cut in that lands where the line before it marks the cut, with {@code <cut>}. A line with no marker is cut
     * halfway through its typing. Either way the cut lands no later than that line finishes typing.
     *
     * @return the reaction
     */
    public static BarkReaction cutIn() {
        return CUT_IN;
    }

    /**
     * Gives a cut in that lands this long after the line before it starts typing, if that line marks no cut with
     * {@code <cut>}: a marker wins. It lands no later than that line finishes typing.
     *
     * @param ticksIntoTyping the ticks from when the line before it starts typing
     * @return the reaction
     * @throws IllegalArgumentException if {@code ticksIntoTyping} is negative
     */
    public static BarkReaction cutIn(int ticksIntoTyping) {
        BarkChecks.zeroOrMore("ticksIntoTyping", ticksIntoTyping);
        return new BarkReaction(Kind.CUT_IN, ticksIntoTyping);
    }

    /**
     * Gives a shout over: a cut in, landing as {@link #cutIn()} does, whose bubble grows over the cut one, which is knocked
     * aside and fades out at once.
     *
     * @return the reaction
     */
    public static BarkReaction shoutOver() {
        return SHOUT_OVER;
    }

    /**
     * Gives a shout over that lands as {@link #cutIn(int)} does.
     *
     * @param ticksIntoTyping the ticks from when the line before it starts typing
     * @return the reaction
     * @throws IllegalArgumentException if {@code ticksIntoTyping} is negative
     */
    public static BarkReaction shoutOver(int ticksIntoTyping) {
        BarkChecks.zeroOrMore("ticksIntoTyping", ticksIntoTyping);
        return new BarkReaction(Kind.SHOUT_OVER, ticksIntoTyping);
    }

    /**
     * Gives a flinch: the line comes on its turn, as a line without a reaction does, and the scene's other showing bubbles
     * jump back, wobble and settle. Nobody is cut off.
     *
     * @return the reaction
     */
    public static BarkReaction flinch() {
        return FLINCH;
    }

    /**
     * Gives an aside that starts a second into the typing of the line it reacts to. It is a small bubble that holds a second,
     * unless its bark has its own {@link Bark.Builder#duration(int) duration}. Nobody waits for it, and the talker isn't
     * interrupted, but the scene isn't finished until the aside is done.
     *
     * @return the reaction
     */
    public static BarkReaction aside() {
        return ASIDE;
    }

    /**
     * Gives an aside that starts this long into the typing of the line it reacts to, and no later than that line finishes
     * typing.
     *
     * @param ticksIntoTyping the ticks from when the line it reacts to starts typing
     * @return the reaction
     * @throws IllegalArgumentException if {@code ticksIntoTyping} is negative
     */
    public static BarkReaction aside(int ticksIntoTyping) {
        BarkChecks.zeroOrMore("ticksIntoTyping", ticksIntoTyping);
        return new BarkReaction(Kind.ASIDE, ticksIntoTyping);
    }

    /**
     * Gives a line at the same time: it starts on the same tick as the line it reacts to, and both type together. The next
     * turn waits for whichever of the two finishes typing later.
     *
     * @return the reaction
     */
    public static BarkReaction atSameTime() {
        return AT_SAME_TIME;
    }

    /**
     * Tells whether the line cuts the one before it off: true for a cut in and a shout over.
     *
     * @return true for {@link #cutIn()} and {@link #shoutOver()}, with or without a delay
     */
    public boolean cutsIn() {
        return kind == Kind.CUT_IN || kind == Kind.SHOUT_OVER;
    }

    /**
     * Tells whether the line shouts over the one before it, knocking it aside.
     *
     * @return true for {@link #shoutOver()}, with or without a delay
     */
    public boolean shoutsOver() {
        return kind == Kind.SHOUT_OVER;
    }

    /**
     * Tells whether the scene's other bubbles flinch as the line comes.
     *
     * @return true for {@link #flinch()}
     */
    public boolean flinches() {
        return kind == Kind.FLINCH;
    }

    /**
     * Tells whether the line is an aside, which isn't a turn.
     *
     * @return true for {@link #aside()}, with or without a delay
     */
    public boolean isAside() {
        return kind == Kind.ASIDE;
    }

    /**
     * Tells whether the line starts at the same time as the one it reacts to.
     *
     * @return true for {@link #atSameTime()}
     */
    public boolean isAtSameTime() {
        return kind == Kind.AT_SAME_TIME;
    }

    /**
     * Gives the delay this reaction was given, into the typing of the line it reacts to.
     *
     * @return the ticks from that line's typing start, or empty for the kind's own default, and for a kind that takes none
     */
    public OptionalInt delayTicks() {
        return delayTicks < 0 ? OptionalInt.empty() : OptionalInt.of(delayTicks);
    }

    /**
     * Compares this reaction with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a reaction of the same kind with the same delay, or none
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkReaction other && kind == other.kind && delayTicks == other.delayTicks;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the kind and the delay
     */
    @Override
    public int hashCode() {
        return 31 * kind.ordinal() + delayTicks;
    }

    /**
     * Describes this reaction for logs: its kind, by its factory's name, and its delay, if it has one.
     *
     * @return a string such as {@code BarkReaction[cutIn, 15 ticks into typing]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkReaction[").append(kind.label);
        if (delayTicks >= 0) {
            sb.append(", ").append(delayTicks).append(" ticks into typing");
        }
        return sb.append(']').toString();
    }
}
