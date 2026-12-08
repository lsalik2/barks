package net.slk.barks.api.client;

/**
 * One letter of a bubble, as a {@link BarkLetterEffect} sees it for one frame: its inputs, and its pose, which the effect
 * may change. Barks hands an effect one view and moves it from letter to letter, so it is only valid during the call it was
 * passed to, and keeping it is a mistake.
 *
 * <p>The pose starts each frame as the moves before the effect left it (see {@link BarkLetterEffect}). Distances are in
 * font pixels, with y pointing down. A setter refuses, with {@link IllegalArgumentException}, a value that can't be
 * drawn, which switches the effect off unless the effect catches it. While the effect draws its
 * {@link BarkLetterEffect#extras extras}, every setter throws {@link IllegalStateException}.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkLetter {
    /**
     * Gives the letter's place in the line.
     *
     * @return its index, from 0, counting every glyph of the line, spaces included
     */
    int index();

    /**
     * Gives how many glyphs the line has.
     *
     * @return the line's length, spaces included
     */
    int count();

    /**
     * Gives the character the letter is.
     *
     * @return its Unicode code point; U+FFFC for an item's picture or a label drawn whole
     */
    int codePoint();

    /**
     * Gives the line's clock, as Barks's own moves get it: ticks since the bubble showed, which stand still while the line
     * is paused.
     *
     * @return the ticks, with the partial tick
     */
    float ticks();

    /**
     * Gives how long ago the letter typed.
     *
     * @return the ticks since it typed, with the partial tick; negative only under reduced motion, where a letter shows
     *     before it types
     */
    float sinceTyped();

    /**
     * Gives how long ago the letter's emphasised run finished typing, so an emphasis can wait for the whole run.
     *
     * @return the ticks since the run's last letter typed, negative while the run types; for a letter outside an
     *     emphasised run, {@link #sinceTyped()}
     */
    float sinceEmphasisTyped();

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
     * {@link BarkLetterEffect#handlesReducedMotion() handles it}.
     *
     * @return true under reduced motion
     */
    boolean reducedMotion();

    /**
     * Gives the effect's settings for this use of it: those the emotion or the tag's arguments set, and the declared
     * defaults.
     *
     * @return the settings
     */
    BarkEffectSettings settings();

    /**
     * Gives the letter's horizontal shift so far.
     *
     * @return the shift in pixels, positive to the right
     */
    float offsetX();

    /**
     * Shifts the letter sideways, in place of its shift so far.
     *
     * @param px the shift in pixels, positive to the right
     * @throws IllegalArgumentException if {@code px} is not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void offsetX(float px);

    /**
     * Gives the letter's vertical shift so far.
     *
     * @return the shift in pixels, positive downward
     */
    float offsetY();

    /**
     * Shifts the letter up or down, in place of its shift so far.
     *
     * @param px the shift in pixels, positive downward
     * @throws IllegalArgumentException if {@code px} is not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void offsetY(float px);

    /**
     * Gives the letter's drawn size so far.
     *
     * @return the size around the letter's centre, where 1 is its own
     */
    float scale();

    /**
     * Sizes the letter around its centre, in place of its size so far. It takes up no more room for it: see
     * {@link #roomX(float)}.
     *
     * @param scale the size, where 1 is its own and 0 hides it
     * @throws IllegalArgumentException if {@code scale} is negative or not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void scale(float scale);

    /**
     * Gives the letter's opacity so far.
     *
     * @return the opacity, 0 to 1
     */
    float alpha();

    /**
     * Sets the letter's opacity, in place of its opacity so far. The bubble's own fade still applies over it.
     *
     * @param alpha the opacity, clamped to 0 (hidden) to 1 (solid)
     * @throws IllegalArgumentException if {@code alpha} is not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void alpha(float alpha);

    /**
     * Gives the width the letter takes up in the line so far, from 0 to 4.
     *
     * @return the width as a share of the letter's own, where 1 is its own, from 0 to 4
     */
    float roomX();

    /**
     * Sets the width the letter takes up in the line, pushing the letters after it along, as Barks's stretch does.
     *
     * @param room the width as a share of the letter's own, where 1 is its own; held at 4 past that
     * @throws IllegalArgumentException if {@code room} is negative or not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void roomX(float room);

    /**
     * Gives the height the letter takes up in the line so far, from 0 to 4.
     *
     * @return the height as a share of the letter's own, where 1 is its own, from 0 to 4
     */
    float roomY();

    /**
     * Sets the height the letter takes up in the line, making its row taller, as Barks's swell does.
     *
     * @param room the height as a share of the letter's own, where 1 is its own; held at 4 past that
     * @throws IllegalArgumentException if {@code room} is negative or not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void roomY(float room);

    /**
     * Draws the letter in a colour of the effect's own this frame, in place of the colour its line gives it.
     *
     * @param rgb the colour as {@code 0xRRGGBB}; an alpha byte above it is ignored, as {@link #alpha(float)} sets the
     *            opacity
     * @throws IllegalStateException while the effect draws its extras
     */
    void color(int rgb);

    /**
     * Draws another character in the letter's place this frame, in the letter's style, as {@code <obf>} does. The letter
     * keeps its own room in the line.
     *
     * @param codePoint the Unicode code point to draw
     * @throws IllegalArgumentException if {@code codePoint} is not a valid Unicode code point
     * @throws IllegalStateException    while the effect draws its extras
     */
    void glyph(int codePoint);

    /**
     * Jolts the whole bubble down this frame, as Barks's stamp does when a stamped word lands. The bubble drops by the
     * largest jolt any letter asks for this frame. Under reduced motion the bubble keeps still, and a jolt does nothing.
     *
     * @param px how far the bubble drops, in pixels; 0 or less does nothing
     * @throws IllegalArgumentException if {@code px} is not finite
     * @throws IllegalStateException    while the effect draws its extras
     */
    void jolt(float px);
}
