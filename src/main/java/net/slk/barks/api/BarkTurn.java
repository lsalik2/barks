package net.slk.barks.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * One line of a {@link BarkScene}: who says it and what, with the scene's extras, a pause before it and a
 * {@link BarkReaction}. A turn is immutable: make one with {@link #of(BarkSpeaker, Bark)}, and get a changed copy from
 * {@link #pauseBefore(int)} or {@link #reaction(BarkReaction)}.
 *
 * <p>The line keeps its usual options, but the scene decides who sees it and when it starts, so a turn refuses a bark with its
 * own audience, range or {@link Bark.Builder#interrupt() interrupt()}: set the audience and range on the scene.
 *
 * <p>A turn made with {@link #oneOf(BarkTurn, BarkTurn...)} says one of several turns, picked at random as its time comes, so
 * a line said again and again needn't be word for word the same.
 */
public final class BarkTurn {
    private final BarkSpeaker speaker;
    private final Bark bark;
    private final int pauseBeforeTicks;
    private final @Nullable BarkReaction reaction;
    /** The turns a one-of picks among; empty for a plain turn. */
    private final List<BarkTurn> alternatives;

    private BarkTurn(BarkSpeaker speaker, Bark bark, int pauseBeforeTicks, @Nullable BarkReaction reaction, List<BarkTurn> alternatives) {
        this.speaker = speaker;
        this.bark = bark;
        this.pauseBeforeTicks = pauseBeforeTicks;
        this.reaction = reaction;
        this.alternatives = alternatives;
    }

    /**
     * Makes a turn, with no pause and no reaction.
     *
     * @param speaker who or what says the line
     * @param bark    the line
     * @return the turn
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}
     */
    public static BarkTurn of(BarkSpeaker speaker, Bark bark) {
        Objects.requireNonNull(speaker, "speaker");
        return new BarkTurn(speaker, checkLine(bark), 0, null, List.of());
    }

    /**
     * Makes a turn for an entity: {@link #of(BarkSpeaker, Bark)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity that says the line
     * @param bark    the line
     * @return the turn
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}
     */
    public static BarkTurn of(Entity speaker, Bark bark) {
        return of(BarkSpeaker.of(speaker), bark);
    }

    /**
     * Makes a turn that, when its time comes, plays one of these turns, picked at random, each as likely as the others. The
     * turn picked plays as it would alone, with its own speaker, line, pause and reaction; in a conversation file, only those
     * whose checks hold are picked from, and a one-of none of whose checks hold is skipped. A one-of can't hold another, and
     * gets its pause and reaction from the turn picked, so set them on its turns.
     *
     * <p>Wherever a turn's speaker or reaction counts as the scene is built, each of its turns must pass, as if it stood in
     * the one-of's place: so a one-of first in a scene can't hold a cut in. The scene or conversation holds every one of their
     * speakers while it plays, as it might say any. A moment or scene passes over a one-of of asides alone, as it does an
     * aside. Replies with no speaker named that come after any other one-of hang under its speaker when all its turns have
     * one speaker and none is an aside; otherwise which speaker they would hang under depends on the turn picked, so
     * {@code build()} refuses them, and they name theirs with {@link BarkReplies#under(BarkSpeaker)}.
     *
     * @param first the first turn
     * @param more  the other turns, if any
     * @return the one-of
     * @throws NullPointerException     if a turn, or {@code more}, is null
     * @throws IllegalArgumentException if a turn is itself a one-of
     */
    public static BarkTurn oneOf(BarkTurn first, BarkTurn... more) {
        Objects.requireNonNull(more, "more");
        List<BarkTurn> all = new ArrayList<>(1 + more.length);
        all.add(Objects.requireNonNull(first, "first"));
        for (BarkTurn turn : more) {
            all.add(Objects.requireNonNull(turn, "a one-of's turn"));
        }
        for (BarkTurn turn : all) {
            if (!turn.alternatives.isEmpty()) {
                throw new IllegalArgumentException("a one-of can't hold another one-of: give this one its turns instead: " + turn);
            }
        }
        return new BarkTurn(first.speaker, first.bark, first.pauseBeforeTicks, first.reaction, List.copyOf(all));
    }

    /** Refuses a pause or reaction of a one-of's own: each of its turns has its own. */
    private void notAOneOf(String what) {
        if (!alternatives.isEmpty()) {
            throw new IllegalStateException("a one-of plays the " + what + " of the turn it picks: set it on its turns instead: " + this);
        }
    }

    /** Refuses a scene's line with what the scene decides: an audience, a range or interrupt(). */
    static Bark checkLine(Bark bark) {
        Objects.requireNonNull(bark, "bark");
        if (bark.audience().isPresent()) {
            throw new IllegalArgumentException("a scene's line can't have its own audience, as the scene decides who sees it: " + bark);
        }
        if (bark.range().isPresent()) {
            throw new IllegalArgumentException("a scene's line can't have its own range, as the scene decides who sees it: " + bark);
        }
        if (bark.interrupt()) {
            throw new IllegalArgumentException("a scene's line can't interrupt, as the scene decides when it starts: " + bark);
        }
        return bark;
    }

    /**
     * Gives a copy that waits longer before its line: the pause comes on top of the beat after the line before it. A line at
     * the same time as the one before it starts this much later than that one.
     *
     * @param ticks the extra wait, in ticks
     * @return a copy with the pause
     * @throws IllegalArgumentException if {@code ticks} is negative
     * @throws IllegalStateException    if this is a one-of, whose turns each have their own pause
     */
    public BarkTurn pauseBefore(int ticks) {
        notAOneOf("pause");
        BarkChecks.zeroOrMore("pauseBefore", ticks);
        return new BarkTurn(speaker, bark, ticks, reaction, alternatives);
    }

    /**
     * Gives a copy whose line reacts to the line before it, as the reaction says. {@link BarkScene.Builder#build()} checks
     * that the reaction has a line to react to.
     *
     * @param reaction the reaction
     * @return a copy with the reaction
     * @throws NullPointerException  if {@code reaction} is null
     * @throws IllegalStateException if this is a one-of, whose turns each have their own reaction
     */
    public BarkTurn reaction(BarkReaction reaction) {
        Objects.requireNonNull(reaction, "reaction");
        notAOneOf("reaction");
        return new BarkTurn(speaker, bark, pauseBeforeTicks, reaction, alternatives);
    }

    /**
     * Gives who or what says the line. For a one-of, its first turn's.
     *
     * @return the speaker
     */
    public BarkSpeaker speaker() {
        return speaker;
    }

    /**
     * Gives the line, as the turn was made with it: the scene's audience and range are added as its turn comes. For a one-of,
     * its first turn's.
     *
     * @return the bark
     */
    public Bark bark() {
        return bark;
    }

    /**
     * Gives the pause before the line. For a one-of, its first turn's: the turn picked waits its own.
     *
     * @return the ticks, on top of the beat; 0 by default
     */
    public int pauseBeforeTicks() {
        return pauseBeforeTicks;
    }

    /**
     * Gives how the line reacts to the line before it. For a one-of, its first turn's: the turn picked reacts as its own says.
     *
     * @return the reaction, or empty for a line that waits its turn
     */
    public Optional<BarkReaction> reaction() {
        return Optional.ofNullable(reaction);
    }

    /**
     * Gives the turns a one-of picks among, as {@link #oneOf(BarkTurn, BarkTurn...)} was given them.
     *
     * @return an unmodifiable list, in order; empty for a plain turn
     */
    public List<BarkTurn> alternatives() {
        return alternatives;
    }

    /**
     * Compares this turn with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a turn of the same speaker and bark, with the same pause and reaction, or a one-of of equal
     *         turns in the same order
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkTurn other && speaker.equals(other.speaker) && bark.equals(other.bark)
                && pauseBeforeTicks == other.pauseBeforeTicks && Objects.equals(reaction, other.reaction)
                && alternatives.equals(other.alternatives);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the speaker, the bark, the pause, the reaction and a one-of's turns
     */
    @Override
    public int hashCode() {
        return Objects.hash(speaker, bark, pauseBeforeTicks, reaction, alternatives);
    }

    /**
     * Describes this turn for logs: the speaker, the bark, and the pause and reaction if it has them; for a one-of, its turns.
     *
     * @return a string such as {@code BarkTurn[BarkSpeaker[...], Bark{text="Hi"}, pause 20, BarkReaction[flinch]]}, or
     *         {@code BarkTurn.oneOf[BarkTurn[...], BarkTurn[...]]}
     */
    @Override
    public String toString() {
        if (!alternatives.isEmpty()) {
            return "BarkTurn.oneOf" + alternatives;
        }
        StringBuilder sb = new StringBuilder("BarkTurn[").append(speaker).append(", ").append(bark);
        if (pauseBeforeTicks > 0) {
            sb.append(", pause ").append(pauseBeforeTicks);
        }
        if (reaction != null) {
            sb.append(", ").append(reaction);
        }
        return sb.append(']').toString();
    }
}
