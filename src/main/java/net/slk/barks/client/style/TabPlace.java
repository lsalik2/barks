package net.slk.barks.client.style;

import java.util.OptionalInt;
import net.slk.barks.api.BarkShape;

/**
 * Where a name tab goes on its box, and how big it is. Barks's own tab ({@link #of}) is sized from its {@link TabLook}:
 * both a style's tab ({@link FramePainter}) and a skin's tab without tab art ({@link SkinPainter}) use it, so they share
 * one size, one place for the name, one outline and one widening of the box.
 *
 * @param width     how many columns the tab has
 * @param height    how many rows it has
 * @param inset     how many font pixels its left edge is in from the box's
 * @param overlap   how many of the box's top rows it covers: its bottom row is row {@code overlap - 1} of the box
 * @param nameX     how far the name's top-left corner is in from the tab's left edge
 * @param nameY     how far the name's top-left corner is down from the tab's top row
 * @param nameWidth the name's width, in font pixels
 */
record TabPlace(int width, int height, int inset, int overlap, int nameX, int nameY, int nameWidth) {
    /**
     * Returns Barks's tab in {@code look} round a name {@code nameWidth} across: its bands and padding on every side of
     * the name, which is one row of the game font tall ({@link FramePainter#TAB_TEXT_HEIGHT}).
     *
     * @param look      the tab's look
     * @param nameWidth the name's width, in font pixels
     * @return the tab's size and place
     */
    static TabPlace of(TabLook look, int nameWidth) {
        int bands = look.frame().bands().size();
        Frame.Pad pad = look.frame().pad();
        return new TabPlace(2 * bands + pad.left() + nameWidth + pad.right(),
                2 * bands + pad.top() + FramePainter.TAB_TEXT_HEIGHT + pad.bottom(), look.inset(), look.overlap(),
                bands + pad.left(), bands + pad.top(), nameWidth);
    }

    /** The tab's left column, in box coordinates. */
    int x() {
        return inset;
    }

    /** The tab's top row, in box coordinates: above the box, and so negative, for a tab taller than its overlap. */
    int y() {
        return overlap - height;
    }

    /**
     * Returns how many pixels a box {@code fullWidth} across widens to hold this tab with its inset on either side, when
     * it has widened {@code tabWiden} of the way ({@link BubbleBox#tabWiden}). A box that is already wide enough doesn't
     * widen.
     *
     * @param fullWidth the box's width without the widening
     * @param tabWiden  how far it has widened, from 0 to 1
     * @return the extra width
     */
    int widening(int fullWidth, float tabWiden) {
        return Math.round(tabWiden * Math.max(0, width + 2 * inset - fullWidth));
    }

    /**
     * Returns Barks's tab's outline: a box this size with two-pixel stair corners, and no tail or edge.
     *
     * @return the outline, with the tab's top-left pixel at {@code (0, 0)}
     */
    Silhouette.Outline outline() {
        return Silhouette.outline(width, height, BubbleBox.of(nameWidth, FramePainter.TAB_TEXT_HEIGHT, BarkShape.SPEECH,
                false, OptionalInt.empty(), 0f), 2, false);
    }
}
