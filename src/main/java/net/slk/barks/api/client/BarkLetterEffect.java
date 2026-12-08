package net.slk.barks.api.client;

/**
 * The code that draws an effect on letters: a tag around words, or a custom text motion, letters or emphasis in an emotion.
 * Register it with {@link BarkClientEffects#registerLetterEffect}.
 *
 * <p>Each frame, Barks poses each letter in this order, and calls an effect at its place in it:
 * <ol>
 * <li>the emphasis, on each letter of an emphasised run that has typed: a custom emphasis, or else Barks's own;</li>
 * <li>Barks's own text motion and tags, such as {@code <wave>}: under a custom text motion, only the tags;</li>
 * <li>a custom text motion;</li>
 * <li>the tag effects around the letter, outermost first;</li>
 * <li>how the letter appears: custom letters, or else Barks's own, except on a letter Barks's stamp emphasises.</li>
 * </ol>
 * Steps 2 to 5 run on each letter that has typed. Each effect sees the pose the steps before it left, and may change it.
 *
 * <p>When the player reduces motion, Barks's own moves keep still, and only the effects that
 * {@link #handlesReducedMotion() handle reduced motion} are called; each letter then shows whole once the bubble opens,
 * typed or not. An effect that doesn't is replaced by its fallback, or, for a tag, by nothing.
 *
 * <p>An effect that throws is logged once and switched off, and its fallback draws from the next frame, until the player
 * rejoins a server or reloads resources. So does one that passes a setter a value it refuses.
 */
@FunctionalInterface
public interface BarkLetterEffect {
    /**
     * Poses one letter for this frame. Called each frame for each letter the effect is on, at the effect's place in the
     * order above, with the pose the moves before it left.
     *
     * @param letter the letter, its inputs and its pose; only valid during this call
     */
    void pose(BarkLetter letter);

    /**
     * Draws extras around one letter for this frame, such as ghost copies or sparks: called after every effect has posed
     * it, before any letter of the line is drawn, so the extras sit behind the line's letters, except perhaps in a bubble
     * shown through walls, where only a copy of a letter's own character is sure to stay behind that letter (see
     * {@link BarkExtras}). The letter's pose may be read but not changed. It draws nothing by default.
     *
     * @param letter the letter, its inputs and its pose; only valid during this call, and every setter of its pose throws
     *               {@link IllegalStateException}
     * @param extras what draws the extras, at the letter; only valid during this call
     */
    default void extras(BarkLetter letter, BarkExtras extras) {}

    /**
     * Tells whether the effect handles reduced motion itself: when the player reduces motion, it is still called, with
     * {@link BarkLetter#reducedMotion()} true, and should then keep its letters still. An effect that doesn't is replaced by
     * its fallback under reduced motion, or, for a tag, by nothing.
     *
     * @return false by default
     */
    default boolean handlesReducedMotion() {
        return false;
    }
}
