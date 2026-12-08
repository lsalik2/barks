package net.slk.barks.client.style;

/** Receives the rectangles a {@link BubbleStyle} is made of, or the one image a skin's bubble is. */
public interface BubblePainter {
    /**
     * Fills the half-open rectangle {@code [x0, x1) x [y0, y1)}.
     *
     * @param x0   left edge, in font pixels
     * @param y0   top edge, in font pixels, y pointing down
     * @param x1   right edge (exclusive)
     * @param y1   bottom edge (exclusive)
     * @param argb colour as 0xAARRGGBB
     */
    void fill(int x0, int y0, int x1, int y1, int argb);

    /**
     * Paints a whole image at once, as a skin's bubble is painted ({@link SkinPainter}). The array is handed over: the
     * painter may keep it, and the style that painted it never changes it after.
     *
     * <p>By default the image is split into rectangles of one colour, as few as a style's are ({@link Canvas#emit}), each
     * passed to {@link #fill}, so a painter that only fills draws it too. Its pixels of 0 are left out.
     *
     * @param x      the image's left column, in box coordinates
     * @param y      the image's top row, in box coordinates
     * @param width  how many pixels each row has
     * @param height how many rows it has
     * @param argb   its pixels row by row from the top left, as 0xAARRGGBB with straight alpha, 0 where it is clear
     */
    default void image(int x, int y, int width, int height, int[] argb) {
        new Canvas(x, y, width, height, argb).emit(this);
    }

    /**
     * Hears that a skin's bubble was not painted, as its image would be wider or taller than
     * {@link SkinPainter#MAX_IMAGE}: no image comes, and the painter decides what to draw instead. By default it does
     * nothing, so the bubble is left undrawn.
     *
     * @param width  how wide the image would have been, in pixels
     * @param height how tall it would have been
     */
    default void tooBig(int width, int height) {
    }
}
