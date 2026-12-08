package net.slk.barks.api.client;

/**
 * A bubble's outline, as a {@link BarkEdgeEffect} shapes it: its inputs, and its pixels, which the effect may add to and
 * cut from. Barks hands an effect one view and reuses it, so it is only valid during the call it was passed to, and keeping
 * it is a mistake.
 *
 * <p>Pixels are in box coordinates, one per font pixel: {@code (0, 0)} is the box's top-left pixel, x grows to the right
 * and y down. The box fills {@code 0} to {@link #width()} {@code - 1} across and {@code 0} to {@link #height()}
 * {@code - 1} down, so pixels outside it have negative coordinates on the left and above. The effect's room is the box and
 * {@link #reach()} pixels round it on every side: from {@code -reach()} to {@code width() + reach() - 1} across, and from
 * {@code -reach()} to {@code height() + reach() - 1} down. The outline starts as a plain edge's: the box, with the corners
 * the style cuts or a shout's jags, and the tail under it.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkOutline {
    /**
     * Gives the box's width, as far as it is open.
     *
     * @return the width in pixels
     */
    int width();

    /**
     * Gives the box's height, as far as it is open.
     *
     * @return the height in pixels
     */
    int height();

    /**
     * Gives how far the effect's room reaches past the box, on every side: its {@link BarkEdgeEffect#reach()}, held
     * between 0 and 16.
     *
     * @return the reach in pixels
     */
    int reach();

    /**
     * Gives the time: the whole ticks since the bubble showed, for an {@link BarkEdgeEffect#animated() animated} edge.
     *
     * @return the ticks; 0 for an edge that isn't animated, and under reduced motion
     */
    int ticks();

    /**
     * Tells whether the player reduces motion. An effect is used under reduced motion only if it
     * {@link BarkEdgeEffect#handlesReducedMotion() handles it}.
     *
     * @return true under reduced motion
     */
    boolean reducedMotion();

    /**
     * Gives the effect's settings for this use of it: those the emotion sets, and the declared defaults.
     *
     * @return the settings
     */
    BarkEffectSettings settings();

    /**
     * Tells whether a pixel is filled: part of the body or of the tail.
     *
     * @param x the pixel's column
     * @param y the pixel's row
     * @return true for a pixel of the body or the tail; false for any other, inside the room or not
     * @throws IllegalStateException if called outside {@link BarkEdgeEffect#shape}
     */
    boolean filled(int x, int y);

    /**
     * Adds a pixel to the body. A pixel of the tail stays the tail, and one outside the room is left alone.
     *
     * @param x the pixel's column
     * @param y the pixel's row
     * @throws IllegalStateException if called outside {@link BarkEdgeEffect#shape}
     */
    void fill(int x, int y);

    /**
     * Cuts a pixel from the body. The tail, and a pixel outside the room, are left alone.
     *
     * @param x the pixel's column
     * @param y the pixel's row
     * @throws IllegalStateException if called outside {@link BarkEdgeEffect#shape}
     */
    void clear(int x, int y);
}
