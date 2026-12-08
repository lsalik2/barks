package net.slk.barks.client.style;

/** A bubble look: paints a box as rectangles and says how its text is drawn. */
public interface BubbleStyle {
    /** Paints the bubble for {@code box} and reports where everything landed. */
    BubbleMetrics paint(BubbleBox box, BubblePainter painter);

    /**
     * Returns how far {@code box} has opened, how much of its tail shows and how far it has widened for its tab, in the
     * whole pixels {@link #paint} paints them, without painting it. Two boxes that differ only in those amounts are
     * painted the same while their openings are the same.
     *
     * @param box what to draw around
     * @return the opening
     */
    Opening opening(BubbleBox box);

    /** The text colour as 0xAARRGGBB. */
    int textColor();

    /** Whether the text is drawn with a drop shadow. */
    boolean textShadow();

    /**
     * Returns how the style draws a name tab, which {@link #paint} draws over the box's top-left corner when the box has
     * one ({@link BubbleBox#tabWidth}).
     *
     * @return the tab's look
     */
    TabLook tab();

    /**
     * Returns whether the text sits on a light background, so a tag's colour takes its light shade there.
     *
     * @return true for the light styles, false for the dark and see-through ones
     */
    boolean lightBackground();

    /**
     * Returns whether each row of text is centred in the text block; if not, rows start at its left edge.
     *
     * @return true to centre the rows
     */
    boolean centredText();
}
