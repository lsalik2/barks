package net.slk.barks.client.style;

import java.util.Arrays;

/**
 * Counts how deep each pixel of a grid lies inside a shape: its fewest steps up, left, down or right to the shape's
 * border, and which way that is, a tie going up, then left, then down, then right. {@link FramePainter} picks each pixel's
 * band by it, lit where the way is up or left and shaded otherwise, and {@link SkinPainter} picks the ring of a skin's art
 * by it, and its gold band.
 *
 * <p>The steps are counted in two passes over the grid rather than walked from every pixel: the first, from the top left,
 * counts each pixel's run of inside pixels up to it and left of it, and keeps the shorter ({@link #upLeft}); the second,
 * from the bottom right, counts its runs down and right, and so has the nearest border every way. The second pass is
 * handed each pixel in turn, each row from its right end ({@link #startRow}, {@link #border}, {@link #inside}), so a
 * painter may paint each pixel as it is reached, as {@link FramePainter} and {@link SkinPainter} do; or {@link #count}
 * keeps every count. A run stops counting at a cap, past which how deep a pixel is makes no difference.
 *
 * <p>A pixel's count packs both: {@code steps << 2 | way}, read with {@link #steps}, {@link #way} and {@link #lit}.
 */
final class BorderSteps {
    /** The way to the nearest border: up. */
    static final int UP = 0;
    /** The way to the nearest border: left. */
    static final int LEFT = 1;
    /** The way to the nearest border: down. */
    static final int DOWN = 2;
    /** The way to the nearest border: right. */
    static final int RIGHT = 3;

    /** The runs through each column so far: up it in the first pass, down it in the second. */
    private final int[] column;
    private final int cap;
    /** The run along the row so far, in the second pass. */
    private int row;

    /**
     * Counts over a grid {@code width} across, up to {@code cap} steps.
     *
     * @param width the grid's width
     * @param cap   the most steps counted: a pixel deeper is counted as this deep
     */
    BorderSteps(int width, int cap) {
        this.column = new int[width];
        this.cap = cap;
    }

    /**
     * Counts every inside pixel's steps to the border every way, both passes over the whole grid. A pixel next to a
     * border pixel is 1 step in.
     *
     * @param border whether each pixel, by grid index {@code gy * width + gx}, is outside the shape or on its border
     * @param width  the grid's width
     * @param from   the first row to count; every row before it must be all border
     * @param to     the row just past the last to count; every row from it on must be all border
     * @param cap    the most steps counted
     * @return each pixel's count by grid index; 0 for a border pixel
     */
    static int[] count(boolean[] border, int width, int from, int to, int cap) {
        BorderSteps steps = new BorderSteps(width, cap);
        int[] counted = steps.upLeft(border, from, to);
        for (int gy = to - 1; gy >= from; gy--) {
            steps.startRow();
            for (int gx = width - 1, i = gy * width + gx; gx >= 0; gx--, i--) {
                if (border[i]) {
                    steps.border(gx);
                } else {
                    counted[i] = steps.inside(gx, counted[i]);
                }
            }
        }
        return counted;
    }

    /**
     * The first pass: every inside pixel's fewer steps up or left to the border, and which way that is. It leaves the
     * second pass ready to start, at the bottom row's right end.
     *
     * @param border whether each pixel, by grid index {@code gy * width + gx}, is outside the shape or on its border
     * @param from   the first row to count; every row before it must be all border
     * @param to     the row just past the last to count; every row from it on must be all border
     * @return each pixel's count up or left by grid index, its way {@link #UP} or {@link #LEFT}; 0 for a border pixel
     */
    int[] upLeft(boolean[] border, int from, int to) {
        int[] counted = new int[border.length];
        // the rows with nothing inside are all border, so the runs start again from nothing at the first row that has
        for (int gy = from; gy < to; gy++) {
            upLeftRow(border, gy, counted);
        }
        endUpLeft();
        return counted;
    }

    /**
     * The first pass over one row, the rows above it already passed: each of its inside pixels' fewer steps up or left to
     * the border, and which way that is. A painter that works out the border a row at a time passes each row as it has it,
     * then ends the pass ({@link #endUpLeft}).
     *
     * @param border  whether each pixel, by grid index {@code gy * width + gx}, is outside the shape or on its border, known
     *                for this row and the rows above it
     * @param gy      the row; the first passed must follow rows that are all border
     * @param counted where each pixel's count up or left goes, by grid index, its way {@link #UP} or {@link #LEFT}; a border
     *                pixel's is left as it is
     */
    void upLeftRow(boolean[] border, int gy, int[] counted) {
        int width = column.length;
        int left = 0;
        for (int gx = 0, i = gy * width; gx < width; gx++, i++) {
            if (border[i]) {
                column[gx] = 0;
                left = 0;
                continue;
            }
            column[gx] = Math.min(cap, column[gx] + 1);
            left = Math.min(cap, left + 1);
            counted[i] = column[gx] <= left ? column[gx] << 2 | UP : left << 2 | LEFT;
        }
    }

    /** Ends the first pass, leaving the second ready to start at the bottom row's right end. */
    void endUpLeft() {
        Arrays.fill(column, 0);
        row = 0;
    }

    /** Starts the second pass's next row up, at its right end. */
    void startRow() {
        row = 0;
    }

    /** Passes the second pass over a border pixel in column {@code gx}: the runs through it start again. */
    void border(int gx) {
        column[gx] = 0;
        row = 0;
    }

    /**
     * Passes the second pass over an inside pixel in column {@code gx}, and returns its count every way.
     *
     * @param gx     its column on the grid
     * @param upLeft its count up or left, from {@link #upLeft}
     * @return its count: the fewer steps of the two passes, up or left on a tie
     */
    int inside(int gx, int upLeft) {
        int down = Math.min(cap, column[gx] + 1);
        column[gx] = down;
        row = Math.min(cap, row + 1);
        if (Math.min(down, row) >= upLeft >> 2) {
            return upLeft;
        }
        return down <= row ? down << 2 | DOWN : row << 2 | RIGHT;
    }

    /** How many steps in a counted pixel is. */
    static int steps(int counted) {
        return counted >> 2;
    }

    /** Which way a counted pixel's nearest border is: {@link #UP}, {@link #LEFT}, {@link #DOWN} or {@link #RIGHT}. */
    static int way(int counted) {
        return counted & 3;
    }

    /** Whether a counted pixel's nearest border is up or to the left, where a band is lit. */
    static boolean lit(int counted) {
        return (counted & 2) == 0;
    }
}
