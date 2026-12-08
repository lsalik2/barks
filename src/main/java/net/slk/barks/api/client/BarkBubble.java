package net.slk.barks.api.client;

/**
 * The whole bubble, as a {@link BarkBubbleEffect} sees it for one frame: its inputs, and its pose, which the effect may
 * change. Barks hands an effect one view and reuses it, so it is only valid during the call it was passed to, and keeping
 * it is a mistake.
 *
 * <p>The pose starts each frame as the moves before the effect left it (see {@link BarkBubbleEffect}). Distances are in
 * font pixels, with y pointing down, and the bubble scales around its tail. A setter refuses, with
 * {@link IllegalArgumentException}, a value that can't be drawn, which switches the effect off unless the effect catches
 * it.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkBubble {
    /**
     * Gives the time, as Barks's own move of the effect's kind gets it: ticks since the bubble showed. For a typing reaction
     * it is the line's clock, which stands still while the line is paused, as {@link #wordStart} and {@link #letterStart}
     * are.
     *
     * @return the ticks, with the partial tick
     */
    float ticks();

    /**
     * Gives how far along an arrival or a leaving is. An arrival is called only while its ticks run, so its progress never
     * quite reaches 1: once its ticks end, the bubble is at rest, with no arrival posing it. So an arrival should end at
     * the rest pose: fully open, solid, at its own size and in its own place.
     *
     * @return for an arrival, from 0 toward 1 over its ticks; for a leaving, 0 to 1 as the bubble leaves, as
     *     {@link #leaving()}; 0 for a bubble motion and a typing reaction
     */
    float progress();

    /**
     * Gives how far the bubble has left.
     *
     * @return 0 until it starts to leave, then 0 to 1 as it leaves
     */
    float leaving();

    /**
     * Gives the bubble's random seed, the same every frame, so an effect can jitter each bubble its own way.
     *
     * @return the seed
     */
    int seed();

    /**
     * Tells whether the player reduces motion. An effect is called under reduced motion only if it
     * {@link BarkBubbleEffect#handlesReducedMotion() handles it}.
     *
     * @return true under reduced motion
     */
    boolean reducedMotion();

    /**
     * Gives the effect's settings for this use of it: those the emotion sets, the declared defaults, and for an arrival or
     * a leaving its {@link net.slk.barks.api.BarkEffect#TICKS ticks}.
     *
     * @return the settings
     */
    BarkEffectSettings settings();

    /**
     * Gives how many words have started typing so far, on the line's clock: those whose first letter has typed.
     *
     * @return the count, 0 before the first letter types
     */
    int words();

    /**
     * Gives when a word started typing: when its first letter typed.
     *
     * @param i the word's index, from 0, among those that have started
     * @return the time on the line's clock, in ticks since the bubble showed
     * @throws IndexOutOfBoundsException if {@code i} is negative, or not below {@link #words()}
     */
    float wordStart(int i);

    /**
     * Gives how many letters have typed so far, on the line's clock. Spaces don't count.
     *
     * @return the count, 0 before the first letter types
     */
    int letters();

    /**
     * Gives when a letter typed.
     *
     * @param i the letter's index, from 0, among those that have typed, spaces left out
     * @return the time on the line's clock, in ticks since the bubble showed
     * @throws IndexOutOfBoundsException if {@code i} is negative, or not below {@link #letters()}
     */
    float letterStart(int i);

    /**
     * Gives the bubble's opacity so far.
     *
     * @return the opacity, 0 to 1
     */
    float alpha();

    /**
     * Sets the bubble's opacity, in place of its opacity so far.
     *
     * @param alpha the opacity, clamped to 0 (hidden) to 1 (solid)
     * @throws IllegalArgumentException if {@code alpha} is not finite
     */
    void alpha(float alpha);

    /**
     * Gives the bubble's horizontal size so far.
     *
     * @return the size around the tail, where 1 is its own
     */
    float scaleX();

    /**
     * Sizes the bubble sideways around its tail, in place of its size so far.
     *
     * @param scale the size, where 1 is its own and 0 hides it
     * @throws IllegalArgumentException if {@code scale} is negative or not finite
     */
    void scaleX(float scale);

    /**
     * Gives the bubble's vertical size so far.
     *
     * @return the size around the tail, where 1 is its own
     */
    float scaleY();

    /**
     * Sizes the bubble up and down around its tail, in place of its size so far.
     *
     * @param scale the size, where 1 is its own and 0 hides it
     * @throws IllegalArgumentException if {@code scale} is negative or not finite
     */
    void scaleY(float scale);

    /**
     * Gives the bubble's horizontal shift so far.
     *
     * @return the shift in pixels, positive to the right
     */
    float offsetX();

    /**
     * Shifts the bubble sideways, in place of its shift so far.
     *
     * @param px the shift in pixels, positive to the right
     * @throws IllegalArgumentException if {@code px} is not finite
     */
    void offsetX(float px);

    /**
     * Gives the bubble's vertical shift so far.
     *
     * @return the shift in pixels, positive downward
     */
    float offsetY();

    /**
     * Shifts the bubble up or down, in place of its shift so far.
     *
     * @param px the shift in pixels, positive downward
     * @throws IllegalArgumentException if {@code px} is not finite
     */
    void offsetY(float px);

    /**
     * Gives how far the bubble's box is open sideways so far.
     *
     * @return the box's width as a share of its own, where 1 is fully open; Barks's own unroll goes a little past 1 as it
     *     overshoots
     */
    float openWidth();

    /**
     * Opens the bubble's box sideways part of the way, or past open for an overshoot, in place of how far it was open, as
     * Barks's unroll does. A box never shrinks below a few pixels, and letters that don't fit a box opened part of the way
     * are left out.
     *
     * @param open the box's width as a share of its own, clamped to 0 (as shut as it goes) to 2: 1 is fully open, and up
     *             to 2 leaves room to overshoot and settle back, as unroll does
     * @throws IllegalArgumentException if {@code open} is not finite
     */
    void openWidth(float open);

    /**
     * Gives how far the bubble's box is open upward so far.
     *
     * @return the box's height as a share of its own, where 1 is fully open; Barks's own unfold goes a little past 1 as
     *     it overshoots
     */
    float openHeight();

    /**
     * Opens the bubble's box upward part of the way, or past open for an overshoot, in place of how far it was open, as
     * Barks's unfold does. A box never shrinks below a few pixels, and letters that don't fit a box opened part of the way
     * are left out.
     *
     * @param open the box's height as a share of its own, clamped to 0 (as shut as it goes) to 2: 1 is fully open, and up
     *             to 2 leaves room to overshoot and settle back, as unfold does
     * @throws IllegalArgumentException if {@code open} is not finite
     */
    void openHeight(float open);

    /**
     * Gives how much of the tail shows while the body is hidden, so far.
     *
     * @return the share of the tail, from its tip up, 0 to 1
     */
    float tailReveal();

    /**
     * Sets how much of the tail shows while the body is hidden, from its tip up, as Barks's puff grows it from the speaker.
     * It changes nothing while the body shows.
     *
     * @param reveal the share of the tail, clamped to 0 (none) to 1 (all)
     * @throws IllegalArgumentException if {@code reveal} is not finite
     */
    void tailReveal(float reveal);

    /**
     * Tells whether only the tail shows so far.
     *
     * @return true if the body, its text with it, is hidden
     */
    boolean bodyHidden();

    /**
     * Hides the bubble's body and its text, leaving only the tail, or shows them again, in place of whether they were
     * hidden.
     *
     * @param hidden true to show only the tail
     */
    void bodyHidden(boolean hidden);
}
