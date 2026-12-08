package net.slk.barks.client.style;

import java.util.Arrays;
import java.util.List;

/**
 * Draws a bubble from a {@link Frame}'s values, as the mockups do. The silhouette is the box with two-pixel stair
 * corners, the shape's or the emotion's edge, or a mod's, and the tail. Its border pixels are the outline, band 0; each pixel inside
 * takes the band as deep as its fewest steps up, left, down or right to the border, and the fill past the last band.
 * The tail holds the fill or band 1 inside its outline, and the shadow falls where the bubble isn't. A lit box, as the
 * reply aimed at is, has its band 1 in gold ({@link Frame#AIMED_GOLD}). A name tab, a small box of its own
 * {@link TabLook}, is drawn over the box's top-left corner by the same rules, never lit. Everything is set on one
 * {@link Canvas}, so no pixel is filled twice.
 */
final class FramePainter {
    /** How many rows a tab's name takes: one row of the game font, less the gap under it. */
    static final int TAB_TEXT_HEIGHT = 8;

    private FramePainter() {
    }

    /**
     * Paints {@code box} in {@code frame}'s look, with its name tab in {@code tab}'s. The box is as big as the text with
     * the padding and the bands round it, and when it has a tab, at least as wide as the tab with its inset either side,
     * or as far towards that as it has widened ({@link BubbleBox#tabWiden}); or the share of that it has opened to. The tab
     * is painted only once the box is fully open and its body shows ({@link BubbleBox#open()}), and always whole, over the
     * box's right edge while the box is still widening to hold it. A box whose tab has moved off it
     * ({@link BubbleBox#tabGone}) keeps only its widening, as it narrows back. A lit box's band 1 is gold, its tail's too
     * where the tail holds band 1. The text block sits in the middle of a box widened for its tab, in every style: a style
     * that keeps its text on the left ({@link BubbleStyle#centredText}) starts each row at the block's left, not the
     * box's.
     *
     * @param frame   the style's look
     * @param tab     the style's tab, or null for a style that never draws one
     * @param box     what to draw around
     * @param painter receives the rectangles
     * @return where the box, the text, the tail's tip, the tab and its name are
     */
    static BubbleMetrics paint(Frame frame, TabLook tab, BubbleBox box, BubblePainter painter) {
        if (box.lit()) {
            frame = frame.lit();
        }
        int n = frame.bands().size();
        Frame.Pad pad = frame.pad();
        boolean hasTab = tab != null && box.tabWidth() > 0;
        TabPlace place = hasTab ? TabPlace.of(tab, box.tabWidth()) : null;
        int tabW = hasTab ? place.width() : 0;
        int tabH = hasTab ? place.height() : 0;
        Opening opening = opening(frame, place, box);
        int extra = opening.widening();
        int w = opening.width();
        int h = opening.height();
        Silhouette.Outline o = Silhouette.outline(w, h, box, 2, true);
        // its tab, once its box has opened all the way, unless it has moved off it: no tail, and none of the box's edge or
        // tint
        boolean showTab = hasTab && box.showsTab();
        Silhouette.Outline tabOutline = showTab ? place.outline() : null;
        int tabX = showTab ? place.x() : 0;
        int tabY = showTab ? place.y() : 0;
        // the outline's grid, from its first row with anything painted to its last, grown to hold each shadow's copy of
        // that, and the tab with its shadow; the rows left out would only be empty
        int left = o.left;
        int top = o.top + o.paintedFrom();
        int right = o.right();
        int bottom = o.top + o.paintedTo();
        int paintedTop = top;
        int paintedBottom = bottom;
        for (Frame.Shadow s : frame.shadows()) {
            left = Math.min(left, o.left + s.dx());
            top = Math.min(top, paintedTop + s.dy());
            right = Math.max(right, o.right() + s.dx());
            bottom = Math.max(bottom, paintedBottom + s.dy());
        }
        if (showTab) {
            left = Math.min(left, tabX);
            top = Math.min(top, tabY);
            right = Math.max(right, tabX + tabW);
            bottom = Math.max(bottom, tabY + tabH);
            for (Frame.Shadow s : tab.frame().shadows()) {
                left = Math.min(left, tabX + s.dx());
                top = Math.min(top, tabY + s.dy());
                right = Math.max(right, tabX + tabW + s.dx());
                bottom = Math.max(bottom, tabY + tabH + s.dy());
            }
        }
        Canvas canvas = new Canvas(left, top, right - left, bottom - top);
        shadows(canvas, frame.shadows(), o);
        bubble(canvas, frame, o, 0, 0, h, box);
        if (showTab) {
            paintTab(canvas, tab.frame(), tabOutline, tabW, tabH, tabX, tabY);
        }
        canvas.emit(painter);
        // the text block in the middle of the room the box widened by for its tab, in every style
        int textX = n + pad.left() + extra / 2;
        if (!showTab) {
            return new BubbleMetrics(w, h, textX, n + pad.top(), w / 2, o.tipY);
        }
        return new BubbleMetrics(w, h, textX, n + pad.top(), w / 2, o.tipY, tabY, tabX + place.nameX(),
                tabY + place.nameY());
    }

    /**
     * Returns how far {@code box} has opened in {@code frame}'s look with its name tab in {@code tab}'s, in whole pixels, as
     * {@link #paint} paints it ({@link BubbleStyle#opening}).
     *
     * @param frame the style's look; lit or not, its size is the same
     * @param tab   the style's tab, or null for a style that never draws one
     * @param box   what to draw around
     * @return the opening
     */
    static Opening opening(Frame frame, TabLook tab, BubbleBox box) {
        return opening(frame, tab != null && box.tabWidth() > 0 ? TabPlace.of(tab, box.tabWidth()) : null, box);
    }

    /**
     * The box's opening: as big as the text with the padding and the bands round it, widened as far towards its tab with
     * its inset either side as it has widened, and opened that share of the way.
     */
    private static Opening opening(Frame frame, TabPlace place, BubbleBox box) {
        int n = frame.bands().size();
        Frame.Pad pad = frame.pad();
        int fullWidth = 2 * n + pad.left() + box.textWidth() + pad.right();
        int fullHeight = 2 * n + pad.top() + box.textHeight() + pad.bottom();
        int extra = place != null ? place.widening(fullWidth, box.tabWiden()) : 0;
        return Silhouette.opening(fullWidth, fullHeight, extra, box, true);
    }

    /**
     * Paints a tab {@code w} by {@code h} whose outline is {@code o}, with its top-left pixel at {@code (x0, y0)}, over
     * what the canvas already holds. Its pixels replace the box's, and its shadow, where the tab isn't, is laid over
     * whatever is beneath: the box, the box's shadow, or nothing. A skin without tab art paints Barks's tab this way
     * ({@link SkinPainter}).
     */
    static void paintTab(Canvas canvas, Frame frame, Silhouette.Outline o, int w, int h, int x0, int y0) {
        int left = 0;
        int top = 0;
        int right = w;
        int bottom = h;
        for (Frame.Shadow s : frame.shadows()) {
            left = Math.min(left, s.dx());
            top = Math.min(top, s.dy());
            right = Math.max(right, w + s.dx());
            bottom = Math.max(bottom, h + s.dy());
        }
        // the shadow first, over what is beneath: the tab's own pixels, painted after, are never under it
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                if (o.get(x, y)) {
                    continue;
                }
                int shadow = shadow(frame.shadows(), o, x, y);
                if (shadow != 0) {
                    canvas.set(x0 + x, y0 + y, Frame.over(canvas.get(x0 + x, y0 + y), shadow));
                }
            }
        }
        bubble(canvas, frame, o, x0, y0, h, null);
    }

    /**
     * Lays each shadow's copy of the bubble whose outline is {@code o} on the canvas, a row's run of the bubble at a time,
     * the last listed first, so that where copies overlap the first listed wins. The bubble is painted over them after, so
     * that a shadow shows only where the bubble isn't.
     */
    private static void shadows(Canvas canvas, List<Frame.Shadow> shadows, Silhouette.Outline o) {
        if (shadows.isEmpty()) {
            return;
        }
        // each row's runs of the bubble, as {y, x0, x1} with x1 exclusive
        int[] runs = new int[3 * o.height * 2];
        int count = 0;
        for (int gy = o.paintedFrom(); gy < o.paintedTo(); gy++) {
            int base = gy * o.width;
            int gx = 0;
            while (gx < o.width) {
                if (!o.painted(base + gx)) {
                    gx++;
                    continue;
                }
                int start = gx;
                while (gx < o.width && o.painted(base + gx)) {
                    gx++;
                }
                if (count + 3 > runs.length) {
                    runs = Arrays.copyOf(runs, 2 * runs.length);
                }
                runs[count++] = gy + o.top;
                runs[count++] = start + o.left;
                runs[count++] = gx + o.left;
            }
        }
        for (int s = shadows.size() - 1; s >= 0; s--) {
            Frame.Shadow shadow = shadows.get(s);
            for (int r = 0; r < count; r += 3) {
                canvas.setRow(runs[r] + shadow.dy(), runs[r + 1] + shadow.dx(), runs[r + 2] + shadow.dx(), shadow.argb());
            }
        }
    }

    /**
     * Paints the bubble whose outline is {@code o}, {@code h} rows tall, with its top-left pixel at {@code (x0, y0)} on the
     * canvas. Its border pixels are the outline, band 0. Inside the tail is the fill or band 1's lit colour. Elsewhere
     * inside, the band is the fewest steps up, left, down or right to the border ({@link BorderSteps}), lit when that is up
     * or to the left (a tie goes up, then left, then down, then right), and the fill past the last band. The fill runs from
     * its top colour on row 0 to its bottom colour on row {@code h - 1}, in the tint's colour if {@code tinted} has one.
     *
     * @param tinted the box whose tint colours the fill, or null for a fill as the frame has it, as a tab's
     */
    private static void bubble(Canvas canvas, Frame frame, Silhouette.Outline o, int x0, int y0, int h,
                               BubbleBox tinted) {
        List<Frame.Band> bands = frame.bands();
        int n = bands.size();
        int[] lit = new int[n];
        int[] shaded = new int[n];
        for (int i = 0; i < n; i++) {
            lit[i] = bands.get(i).lit();
            shaded[i] = bands.get(i).shaded();
        }
        int width = o.width;
        int from = o.paintedFrom();
        int to = o.paintedTo();
        boolean[] border = o.borders();
        // a run stops counting at the band count, since any deeper is the fill; each pixel is painted as the second pass
        // reaches it
        BorderSteps runs = new BorderSteps(width, n);
        int[] upLeft = runs.upLeft(border, from, to);
        for (int gy = to - 1; gy >= from; gy--) {
            int y = gy + o.top;
            int fill = Frame.mix(frame.fillTop(), frame.fillBottom(), Math.clamp(y / (float) Math.max(1, h - 1), 0f, 1f));
            if (tinted != null) {
                fill = Silhouette.tinted(fill, tinted);
            }
            int tail = frame.tailBand() ? lit[1] : fill;
            runs.startRow();
            for (int gx = width - 1, i = gy * width + gx; gx >= 0; gx--, i--) {
                int x = gx + o.left;
                if (border[i]) {
                    runs.border(gx);
                    if (o.painted(i)) {
                        canvas.set(x0 + x, y0 + y, lit[0]);
                    }
                    continue;
                }
                int counted = runs.inside(gx, upLeft[i]);
                if (o.tail(i)) {
                    canvas.set(x0 + x, y0 + y, tail);
                    continue;
                }
                int depth = BorderSteps.steps(counted);
                canvas.set(x0 + x, y0 + y, depth >= n ? fill : BorderSteps.lit(counted) ? lit[depth] : shaded[depth]);
            }
        }
    }

    /** The colour of the first shadow, in list order, whose copy of the bubble covers the pixel, or 0 for none. */
    private static int shadow(List<Frame.Shadow> shadows, Silhouette.Outline o, int x, int y) {
        for (Frame.Shadow s : shadows) {
            if (o.get(x - s.dx(), y - s.dy())) {
                return s.argb();
            }
        }
        return 0;
    }
}
