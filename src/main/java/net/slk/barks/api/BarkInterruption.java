package net.slk.barks.api;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.slk.barks.core.timing.BarkTiming;
import org.jspecify.annotations.Nullable;

/**
 * What an interruption does to a scene. A scene has one, {@link BarkScene#interruption()}, which runs when one of its entity
 * speakers is hurt, if the scene {@link BarkScene.Builder#interruptWhenHurt() asks for that}, and when a mod calls
 * {@link BarkSceneHandle#interrupt()}; a mod may give another for one interruption, with
 * {@link BarkSceneHandle#interrupt(BarkInterruption)}.
 *
 * <p>A setting has three parts, which combine freely:
 * <ol>
 * <li>what the current line does: it {@link #keepGoing() keeps going}, {@link #pause() pauses} and later resumes, or is
 * {@link #cutOff() cut off} mid-word. Pick it with a factory;</li>
 * <li>a reaction line, such as a "!" bubble, or none: {@link #thenSay(Bark)};</li>
 * <li>what comes after: the scene {@link #thenEnd() ends}, or {@link #thenCarryOn() carries on}, which is the default.</li>
 * </ol>
 * So "carry on as if nothing happened" is {@code keepGoing()}, and a "!" as an NPC turns hostile is, say,
 * {@code cutOff().thenSay(bang).thenEnd()}.
 *
 * <p>The current lines are the scene's lines still thinking, opening or typing: none at a waiting step or between turns,
 * where only the reaction plays, and two when two speakers talk at once. The reaction starts at once, as a scene line, unless
 * the line keeps going and the reaction is its own speaker's: then it waits a beat after that line finishes typing. A pause
 * lasts its time, or until the reaction has finished typing, if that is later; then the line resumes and finishes, unless
 * the scene ends after it. With {@code thenEnd()} the scene ends {@link BarkOutcome#INTERRUPTED} once the reaction's turn
 * ends, or at once with no reaction, and a paused line doesn't resume: its pause lasts until the scene ends; with
 * {@code thenCarryOn()} the next turn waits for the response as it would for a turn, and a scene at a waiting step waits
 * there again.
 *
 * <p>A setting is immutable: each method gives a changed copy. Later 1.x versions may add other things a line can do. Each
 * query names what it is true for, and one added later answers false, or empty, to every query it doesn't name.
 */
public final class BarkInterruption {
    /** What the current line does, private so that no code switches over it. */
    private enum Line {
        KEEP_GOING("keepGoing"),
        PAUSE("pause"),
        CUT_OFF("cutOff");

        private final String label;

        Line(String label) {
            this.label = label;
        }
    }

    private final Line line;
    /** The pause's length, for a pause; 0 otherwise. */
    private final int pauseTicks;
    private final @Nullable Bark reaction;
    private final @Nullable BarkSpeaker reactionSpeaker;
    private final boolean ends;

    private BarkInterruption(Line line, int pauseTicks, @Nullable Bark reaction, @Nullable BarkSpeaker reactionSpeaker, boolean ends) {
        this.line = line;
        this.pauseTicks = pauseTicks;
        this.reaction = reaction;
        this.reactionSpeaker = reactionSpeaker;
        this.ends = ends;
    }

    /**
     * Gives a setting where the current line keeps going, with no reaction, and the scene carries on.
     *
     * @return the setting
     */
    public static BarkInterruption keepGoing() {
        return new BarkInterruption(Line.KEEP_GOING, 0, null, null, false);
    }

    /**
     * Gives a setting where the current line pauses for 3 seconds (60 ticks), with no reaction, and the scene carries on: the
     * scene's default. Its bubble shrinks to thinking dots, then grows back with the text that had shown and finishes
     * typing, and the scene's other speakers wait their turn meanwhile.
     *
     * @return the setting
     */
    public static BarkInterruption pause() {
        return pause(BarkTiming.PAUSE_TICKS);
    }

    /**
     * Gives a setting where the current line pauses for this long, as {@link #pause()} describes.
     *
     * @param ticks the pause, in ticks
     * @return the setting
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public static BarkInterruption pause(int ticks) {
        BarkChecks.atLeastOne("pause", ticks);
        return new BarkInterruption(Line.PAUSE, ticks, null, null, false);
    }

    /**
     * Gives a setting where the current line stops at once, mid-word, with a dash after its last letter, as a cut in does,
     * with no reaction, and the scene carries on.
     *
     * @return the setting
     */
    public static BarkInterruption cutOff() {
        return new BarkInterruption(Line.CUT_OFF, 0, null, null, false);
    }

    /**
     * Gives a copy with a reaction line, said by Barks' choice of speaker: for the hurt trigger the speaker who was hurt,
     * whether they were talking or listening; otherwise the speaker of the first current line, or with no current line, of
     * the scene's most recent line, or before any line of it has started, of its first turn.
     *
     * @param reaction the reaction line, a line like any other, with its own emotion, shape and voice
     * @return a copy with the reaction
     * @throws NullPointerException     if {@code reaction} is null
     * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}, which a scene's line
     *                                  can't have
     */
    public BarkInterruption thenSay(Bark reaction) {
        return new BarkInterruption(line, pauseTicks, BarkTurn.checkLine(reaction), null, ends);
    }

    /**
     * Gives a copy with a reaction line, said by this speaker.
     *
     * @param speaker  who or what says the reaction; one that isn't in the scene joins it as it speaks, and if another scene
     *                 holds it then, the reaction is skipped
     * @param reaction the reaction line
     * @return a copy with the reaction
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}
     */
    public BarkInterruption thenSay(BarkSpeaker speaker, Bark reaction) {
        Objects.requireNonNull(speaker, "speaker");
        return new BarkInterruption(line, pauseTicks, BarkTurn.checkLine(reaction), speaker, ends);
    }

    /**
     * Gives a copy after which the scene ends, as {@link BarkOutcome#INTERRUPTED}: once the reaction's turn ends, or at once
     * with no reaction. A paused line doesn't resume: its pause lasts its time, or until the reaction's turn ends if that is
     * later, and as the scene ends its thinking dots stay, then linger and leave as usual.
     *
     * @return a copy that ends the scene
     */
    public BarkInterruption thenEnd() {
        return new BarkInterruption(line, pauseTicks, reaction, reactionSpeaker, true);
    }

    /**
     * Gives a copy after which the scene carries on, the default: the next turn waits for the response as it would for a
     * turn, and a scene at a waiting step waits there again.
     *
     * @return a copy that carries the scene on
     */
    public BarkInterruption thenCarryOn() {
        return new BarkInterruption(line, pauseTicks, reaction, reactionSpeaker, false);
    }

    /**
     * Tells whether the current line keeps going.
     *
     * @return true for {@link #keepGoing()}
     */
    public boolean keepsGoing() {
        return line == Line.KEEP_GOING;
    }

    /**
     * Gives the pause, for a setting where the current line pauses.
     *
     * @return the pause in ticks, or empty if the line doesn't pause
     */
    public OptionalInt pauseTicks() {
        return line == Line.PAUSE ? OptionalInt.of(pauseTicks) : OptionalInt.empty();
    }

    /**
     * Tells whether the current line is cut off.
     *
     * @return true for {@link #cutOff()}
     */
    public boolean cutsOff() {
        return line == Line.CUT_OFF;
    }

    /**
     * Gives the reaction line.
     *
     * @return the reaction, or empty for none
     */
    public Optional<Bark> reaction() {
        return Optional.ofNullable(reaction);
    }

    /**
     * Gives who says the reaction line, if the setting names them.
     *
     * @return the speaker, or empty to leave it to Barks, as {@link #thenSay(Bark)} describes
     */
    public Optional<BarkSpeaker> reactionSpeaker() {
        return Optional.ofNullable(reactionSpeaker);
    }

    /**
     * Tells whether the scene ends after the interruption.
     *
     * @return true after {@link #thenEnd()}; false, for carrying on, by default
     */
    public boolean ends() {
        return ends;
    }

    /**
     * Compares this setting with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a setting with the same three parts
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkInterruption other && line == other.line && pauseTicks == other.pauseTicks
                && Objects.equals(reaction, other.reaction) && Objects.equals(reactionSpeaker, other.reactionSpeaker) && ends == other.ends;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the three parts
     */
    @Override
    public int hashCode() {
        return Objects.hash(line.ordinal(), pauseTicks, reaction, reactionSpeaker, ends);
    }

    /**
     * Describes this setting for logs: what the line does, the reaction and its speaker if it has them, and what comes after.
     *
     * @return a string such as {@code BarkInterruption[pause 60, carry on]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkInterruption[").append(line.label);
        if (line == Line.PAUSE) {
            sb.append(' ').append(pauseTicks);
        }
        if (reaction != null) {
            sb.append(", then say ").append(reaction);
            if (reactionSpeaker != null) {
                sb.append(" from ").append(reactionSpeaker);
            }
        }
        return sb.append(ends ? ", end]" : ", carry on]").toString();
    }
}
