package net.slk.barks.client.render;

import java.util.Arrays;
import java.util.List;
import net.minecraft.network.chat.Style;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.core.markup.Glyph;

/**
 * Lays a bubble's text out at its letters' current sizes. The rows are the ones the line was wrapped into at its resting
 * sizes, so a letter that grows never moves to another row: its row grows instead, and the box with it. Built once per
 * bubble; measuring and placing allocate nothing but the size.
 */
public final class TextLayout {
    /**
     * The size of a text block, in font pixels.
     *
     * @param width  the widest row
     * @param height every row's height, less the last row's gap below its letters
     */
    public record Size(int width, int height) {}

    private final int lineHeight;
    /** For each row, the index in the line of its first glyph and one past its last. */
    private final int[] rowStart;
    private final int[] rowEnd;
    /** Each glyph's row, or -1 for a glyph the wrap dropped (a space at a break, or a line break). */
    private final int[] row;
    /** Each glyph's resting width; 0 for a dropped glyph. */
    private final int[] advance;
    /** Each glyph's resting cell height, gap included; 0 for a dropped glyph. */
    private final int[] height;
    /** Whether each row holds a cell taller than a line at rest (a full-size picture): its glyphs are centred on it. */
    private final boolean[] tall;

    private TextLayout(int lineHeight, int[] rowStart, int[] rowEnd, int[] row, int[] advance, int[] height) {
        this.lineHeight = lineHeight;
        this.rowStart = rowStart;
        this.rowEnd = rowEnd;
        this.row = row;
        this.advance = advance;
        this.height = height;
        this.tall = new boolean[rowStart.length];
        for (int r = 0; r < rowStart.length; r++) {
            for (int i = rowStart[r]; i < rowEnd[r]; i++) {
                tall[r] |= row[i] == r && height[i] > lineHeight;
            }
        }
    }

    /**
     * Records which row each of a line's glyphs is in, its index in the line, and its advance, with every glyph's cell a
     * line tall.
     *
     * @param rows       the line's glyphs wrapped into rows, top to bottom: the same glyph objects as in {@code line}, in
     *                   order, some left out
     * @param line       the line's glyphs
     * @param advances   each row's glyphs' widths at rest, in font pixels
     * @param lineHeight the height of a row at rest, gap included
     * @return the layout
     */
    public static TextLayout of(List<List<Glyph<Style>>> rows, List<Glyph<Style>> line, int[][] advances, int lineHeight) {
        int[][] heights = new int[advances.length][];
        for (int r = 0; r < advances.length; r++) {
            heights[r] = new int[advances[r].length];
            Arrays.fill(heights[r], lineHeight);
        }
        return of(rows, line, advances, heights, lineHeight);
    }

    /**
     * Records which row each of a line's glyphs is in, its index in the line, its advance and its cell's height. A picture
     * may be taller than a line, and its row grows to fit it.
     *
     * @param rows       the line's glyphs wrapped into rows, top to bottom: the same glyph objects as in {@code line}, in
     *                   order, some left out
     * @param line       the line's glyphs
     * @param advances   each row's glyphs' widths at rest, in font pixels
     * @param heights    each row's glyphs' cell heights at rest, gap included, in font pixels
     * @param lineHeight the height of a row at rest, gap included: the least a row is
     * @return the layout
     */
    public static TextLayout of(List<List<Glyph<Style>>> rows, List<Glyph<Style>> line, int[][] advances, int[][] heights,
            int lineHeight) {
        int[] rowOf = new int[line.size()];
        int[] advance = new int[line.size()];
        int[] height = new int[line.size()];
        Arrays.fill(rowOf, -1);
        int[] rowStart = new int[rows.size()];
        int[] rowEnd = new int[rows.size()];
        int index = 0;
        for (int r = 0; r < rows.size(); r++) {
            List<Glyph<Style>> glyphs = rows.get(r);
            rowStart[r] = index; // an empty row (two line breaks in a row) holds no glyph
            for (int g = 0; g < glyphs.size(); g++) {
                Glyph<Style> glyph = glyphs.get(g);
                while (line.get(index) != glyph) {
                    index++; // past the glyphs the wrap dropped
                }
                if (g == 0) {
                    rowStart[r] = index;
                }
                rowOf[index] = r;
                advance[index] = advances[r][g];
                height[index] = heights[r][g];
                index++;
            }
            rowEnd[r] = index;
        }
        return new TextLayout(lineHeight, rowStart, rowEnd, rowOf, advance, height);
    }

    /**
     * Returns the row a glyph is in.
     *
     * @param index the glyph's index in the line
     * @return its row, or -1 if the wrap dropped it
     */
    public int row(int index) {
        return row[index];
    }

    /**
     * Returns a glyph's width at rest.
     *
     * @param index the glyph's index in the line
     * @return its advance in font pixels; 0 if the wrap dropped it
     */
    public int advance(int index) {
        return advance[index];
    }

    /**
     * Measures the text block at the letters' current layout sizes: the widest row at their {@code layoutX}, and the
     * rows' heights, each as tall as its tallest cell times that glyph's {@code layoutY} (never less than a line), less the
     * last row's gap. A line with no rows is one row tall, as today.
     *
     * @param poses one pose per glyph of the line
     * @return the size, rounded to whole pixels
     */
    public Size measure(GlyphPose[] poses) {
        float width = 0;
        float height = 0;
        for (int r = 0; r < rowStart.length; r++) {
            width = Math.max(width, rowWidth(poses, r));
            height += rowHeight(poses, r);
        }
        if (rowStart.length == 0) {
            height = lineHeight;
        }
        return new Size(Math.round(width), Math.round(height) - 1);
    }

    /**
     * Writes where each glyph goes: the top-left corner of its cell at its layout size, {@code advance × layoutX} wide and
     * {@code height × layoutY} tall. Rows stack down from {@code textY}. In a row that holds a cell taller than a line (a
     * full-size picture) every glyph is centred on the row's middle, so the text's middle meets the picture's; in any other
     * row the glyphs stand on its foot, so a swollen letter reaches up. Each row starts at {@code textX}, or is centred in the text block, with half a pixel
     * of slack to the left as {@link Placement#rowX} leaves it. A glyph the wrap dropped is left as it was.
     *
     * @param poses     one pose per glyph of the line
     * @param textX     x of the text block's left edge
     * @param textY     y of the text block's top edge
     * @param centred   whether the style centres its rows
     * @param textWidth width of the text block, as {@link #measure} gave it
     * @param x         receives each glyph's x, by its index in the line
     * @param y         receives each glyph's y, by its index in the line
     */
    public void place(GlyphPose[] poses, int textX, int textY, boolean centred, int textWidth, float[] x, float[] y) {
        float top = textY;
        for (int r = 0; r < rowStart.length; r++) {
            float rowHeight = rowHeight(poses, r);
            float at = textX + (centred ? (int) ((textWidth - rowWidth(poses, r)) / 2) : 0);
            for (int i = rowStart[r]; i < rowEnd[r]; i++) {
                if (row[i] != r) {
                    continue;
                }
                x[i] = at;
                float spare = rowHeight - height[i] * poses[i].layoutY;
                y[i] = top + (tall[r] ? spare / 2 : spare);
                at += advance[i] * poses[i].layoutX;
            }
            top += rowHeight;
        }
    }

    private float rowWidth(GlyphPose[] poses, int r) {
        float width = 0;
        for (int i = rowStart[r]; i < rowEnd[r]; i++) {
            width += advance[i] * poses[i].layoutX; // a dropped glyph's advance is 0
        }
        return width;
    }

    /** The height of a row's tallest cell at its glyph's {@code layoutY}, but never less than a line. */
    private float rowHeight(GlyphPose[] poses, int r) {
        float rowHeight = lineHeight;
        for (int i = rowStart[r]; i < rowEnd[r]; i++) {
            if (row[i] == r) {
                rowHeight = Math.max(rowHeight, height[i] * poses[i].layoutY);
            }
        }
        return rowHeight;
    }
}
