package net.slk.barks.api.client;

/**
 * What draws extras around one letter, such as ghost copies or sparks, for {@link BarkLetterEffect#extras}. Extras are
 * drawn before any letter of the line. In the world and in a screen spot's bubble they sit behind all its letters,
 * their own and the ones beside them, though in the world a glyph may still show over a letter's text shadow. In a
 * bubble shown through walls, and in the faint part of a bubble behind a block, they are drawn first too, but aren't
 * promised to land behind the letters, except a copy of a letter's own character, which stays behind that letter. They
 * are drawn inside the bubble's own drawing: they are faded and scaled with the bubble, and their alpha is multiplied
 * by the letter's and the bubble's. A glyph is drawn in the letter's style, with the text shadow the bubble gives its
 * letters. Only a box that is partly open, as it opens or closes, clips them: then an extra that doesn't fit wholly
 * inside it is left out, as a letter is, and while the box is open an extra may draw past its border. So keep extras
 * near their letter.
 *
 * <p>Coordinates are in pixels from the letter's drawn top-left, with y pointing down. Barks hands an effect one of these
 * and moves it from letter to letter, so it is only valid during the call it was passed to. Each method refuses, with
 * {@link IllegalArgumentException}, a value that can't be drawn, which switches the effect off unless the effect catches
 * it, as a refused pose does.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkExtras {
    /**
     * Draws a character with its top-left at a spot, in the letter's style (a plain one beside an item's picture), and with
     * the text shadow the bubble gives its letters, if it gives them one.
     *
     * @param codePoint the Unicode code point to draw
     * @param x         the spot's distance right of the letter's top-left, in pixels
     * @param y         the spot's distance below the letter's top-left, in pixels
     * @param argb      the colour as {@code 0xAARRGGBB}
     * @throws IllegalArgumentException if {@code codePoint} is not a valid Unicode code point, or {@code x} or {@code y}
     *                                  is not finite
     */
    void glyph(int codePoint, float x, float y, int argb);

    /**
     * Fills a rectangle. One whose right edge isn't right of its left, or whose bottom isn't below its top, fills nothing.
     *
     * @param x0   the left edge, in pixels right of the letter's top-left
     * @param y0   the top edge, in pixels below the letter's top-left
     * @param x1   the right edge, in pixels right of the letter's top-left
     * @param y1   the bottom edge, in pixels below the letter's top-left
     * @param argb the colour as {@code 0xAARRGGBB}
     * @throws IllegalArgumentException if an edge is not finite
     */
    void fill(float x0, float y0, float x1, float y1, int argb);
}
