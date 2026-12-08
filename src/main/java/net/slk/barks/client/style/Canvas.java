package net.slk.barks.client.style;

import java.util.Arrays;

/**
 * A small pixel grid that is painted as the fewest non-overlapping rectangles of one colour ({@link #emit}), or handed
 * over whole as one image, as a skin's bubble is ({@link #emitImage}). 0 means empty. Its top-left pixel is
 * {@code (left, top)} in box coordinates, which may be negative: an edge can reach left of the box and above it.
 */
final class Canvas {
    private final int left;
    private final int top;
    private final int width;
    private final int height;
    private final int[] px;

    Canvas(int left, int top, int width, int height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
        this.px = new int[width * height];
    }

    /**
     * A canvas over pixels already painted, which become its own: {@code px} holds its rows, {@code width} pixels each,
     * from its top-left pixel {@code (left, top)} in box coordinates.
     *
     * @throws IllegalArgumentException when {@code px} isn't {@code width} by {@code height} pixels
     */
    Canvas(int left, int top, int width, int height, int[] px) {
        if (width < 0 || height < 0 || px.length != width * height) {
            throw new IllegalArgumentException("an image of " + px.length + " pixels isn't " + width + "x" + height);
        }
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
        this.px = px;
    }

    /** The grid's left column, in box coordinates. */
    int left() {
        return left;
    }

    /** The grid's top row, in box coordinates. */
    int top() {
        return top;
    }

    /** How many columns the grid has. */
    int width() {
        return width;
    }

    /** How many rows the grid has. */
    int height() {
        return height;
    }

    /**
     * The grid's pixels, row by row from its top-left one, 0 where empty. The array is the canvas's own: writing to it
     * paints the canvas.
     */
    int[] pixels() {
        return px;
    }

    /**
     * Hands the whole grid to the painter as one image ({@link BubblePainter#image}), empty pixels and all. The grid is
     * handed over, so the canvas is not painted on after.
     */
    void emitImage(BubblePainter painter) {
        painter.image(left, top, width, height, px);
    }

    /** Sets the pixel at {@code (x, y)} in box coordinates; a pixel off the grid is ignored. */
    void set(int x, int y, int argb) {
        int gx = x - left;
        int gy = y - top;
        if (gx >= 0 && gx < width && gy >= 0 && gy < height) {
            px[gy * width + gx] = argb;
        }
    }

    /**
     * Sets row {@code y}'s pixels from {@code x0} up to {@code x1}, not including it, in box coordinates, as
     * {@link #set} sets each of them; the part off the grid is ignored.
     */
    void setRow(int y, int x0, int x1, int argb) {
        int gy = y - top;
        int from = Math.max(0, x0 - left);
        int to = Math.min(width, x1 - left);
        if (gy >= 0 && gy < height && from < to) {
            Arrays.fill(px, gy * width + from, gy * width + to, argb);
        }
    }

    /** The pixel at {@code (x, y)} in box coordinates, or 0 when it is empty or off the grid. */
    int get(int x, int y) {
        int gx = x - left;
        int gy = y - top;
        return gx >= 0 && gx < width && gy >= 0 && gy < height ? px[gy * width + gx] : 0;
    }

    /** Emits horizontal runs, merging identical runs of consecutive rows, in box coordinates. */
    void emit(BubblePainter painter) {
        int[] open = new int[4 * width]; // x0, x1, colour and y0 of each run still growing downward, oldest first
        int[] row = new int[3 * width]; // x0, x1 and colour of this row's runs
        // A row's runs never overlap, so each is known by its first column: this row's run starting at each column, and
        // whether an open run kept growing into this row starts there, each stamped with its row (plus one) so that stale
        // entries need no clearing.
        int[] rowAt = new int[width];
        int[] rowStamp = new int[width];
        int[] keptStamp = new int[width];
        int opened = 0;
        for (int y = 0; y <= height; y++) {
            int runs = y < height ? runs(y, row) : 0;
            int stamp = y + 1;
            for (int r = 0; r < runs; r++) {
                rowAt[row[3 * r]] = r;
                rowStamp[row[3 * r]] = stamp;
            }
            int kept = 0;
            for (int o = 0; o < opened; o++) {
                int at = 4 * o;
                int x0 = open[at];
                int r = rowStamp[x0] == stamp ? 3 * rowAt[x0] : -1;
                if (r >= 0 && row[r + 1] == open[at + 1] && row[r + 2] == open[at + 2]) {
                    System.arraycopy(open, at, open, 4 * kept++, 4);
                    keptStamp[x0] = stamp;
                } else {
                    painter.fill(open[at] + left, open[at + 3] + top, open[at + 1] + left, y + top, open[at + 2]);
                }
            }
            opened = kept;
            for (int r = 0; r < runs; r++) {
                int at = 3 * r;
                if (keptStamp[row[at]] != stamp) {
                    int to = 4 * opened++;
                    open[to] = row[at];
                    open[to + 1] = row[at + 1];
                    open[to + 2] = row[at + 2];
                    open[to + 3] = y;
                }
            }
        }
    }

    /** Writes row {@code y}'s runs of one colour into {@code out}, left to right, and returns how many there are. */
    private int runs(int y, int[] out) {
        int n = 0;
        int base = y * width;
        int x = 0;
        while (x < width) {
            int c = px[base + x];
            if (c == 0) {
                x++;
                continue;
            }
            int start = x;
            while (x < width && px[base + x] == c) {
                x++;
            }
            out[3 * n] = start;
            out[3 * n + 1] = x;
            out[3 * n + 2] = c;
            n++;
        }
        return n;
    }
}
