package net.slk.barks.client.style;

import java.util.List;
import java.util.OptionalInt;
import net.slk.barks.api.BarkShape;

/**
 * {@link FramePainter} as 0.14.0 first had it, kept only to check that the faster painter paints the same
 * ({@code FramePainterEquivalenceTest}): every pixel inside a bubble works out its band by walking up, left, down and
 * right to the border, and every pixel outside it tries each shadow's copy in turn. It is otherwise as that painter was,
 * and must not be changed.
 */
final class ReferenceFramePainter {
    /** How many rows a tab's name takes: one row of the game font, less the gap under it. */
    static final int TAB_TEXT_HEIGHT = FramePainter.TAB_TEXT_HEIGHT;

    private ReferenceFramePainter() {
    }

    /**
     * Paints {@code box} in {@code frame}'s look, with its name tab in {@code tab}'s. The box is as big as the text with
     * the padding and the bands round it, and when it has a tab, at least as wide as the tab with its inset either side,
     * or as far towards that as it has widened ({@link BubbleBox#tabWiden}); or the share of that it has opened to. The tab
     * is painted only once the box is fully open and its body shows, and always whole, over the box's right edge while
     * the box is still widening to hold it. A lit box's band 1 is gold, its tail's too where the tail holds band 1.
     *
     * @param frame   the style's look
     * @param tab     the style's tab, or null for a style that never draws one
     * @param box     what to draw around
     * @param centred whether the style centres its text: a box widened for its tab keeps centred text in its middle, and
     *                text on the left at the left
     * @param painter receives the rectangles
     * @return where the box, the text, the tail's tip, the tab and its name are
     */
    static BubbleMetrics paint(Frame frame, TabLook tab, BubbleBox box, boolean centred, BubblePainter painter) {
        if (box.lit()) {
            frame = frame.lit();
        }
        int n = frame.bands().size();
        Frame.Pad pad = frame.pad();
        int fullWidth = 2 * n + pad.left() + box.textWidth() + pad.right();
        boolean hasTab = tab != null && box.tabWidth() > 0;
        int m = hasTab ? tab.frame().bands().size() : 0;
        Frame.Pad tabPad = hasTab ? tab.frame().pad() : null;
        int tabW = hasTab ? 2 * m + tabPad.left() + box.tabWidth() + tabPad.right() : 0;
        int tabH = hasTab ? 2 * m + tabPad.top() + TAB_TEXT_HEIGHT + tabPad.bottom() : 0;
        int extra = hasTab ? Math.round(box.tabWiden() * Math.max(0, tabW + 2 * tab.inset() - fullWidth)) : 0;
        int[] size = Silhouette.open(fullWidth + extra, 2 * n + pad.top() + box.textHeight() + pad.bottom(), box);
        int w = size[0];
        int h = size[1];
        Silhouette.Outline o = Silhouette.outline(w, h, box, 2, true);
        // its tab, once its box has opened all the way: no tail, and none of the box's edge or tint
        boolean showTab = hasTab && !box.bodyHidden() && box.widthOpen() >= 1f && box.heightOpen() >= 1f;
        Silhouette.Outline tabOutline = showTab ? Silhouette.outline(tabW, tabH, BubbleBox.of(box.tabWidth(),
                TAB_TEXT_HEIGHT, BarkShape.SPEECH, false, OptionalInt.empty(), 0f), 2, false) : null;
        int tabX = showTab ? tab.inset() : 0;
        int tabY = showTab ? tab.overlap() - tabH : 0;
        // the outline's grid, grown to hold each shadow's copy of it and the tab with its shadow
        int left = o.left;
        int top = o.top;
        int right = o.right();
        int bottom = o.bottom();
        for (Frame.Shadow s : frame.shadows()) {
            left = Math.min(left, o.left + s.dx());
            top = Math.min(top, o.top + s.dy());
            right = Math.max(right, o.right() + s.dx());
            bottom = Math.max(bottom, o.bottom() + s.dy());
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
        for (int y = top; y < bottom; y++) {
            float f = Math.clamp(y / (float) Math.max(1, h - 1), 0f, 1f);
            int fill = Silhouette.tinted(Frame.mix(frame.fillTop(), frame.fillBottom(), f), box);
            for (int x = left; x < right; x++) {
                canvas.set(x, y, o.get(x, y) ? pixel(frame, o, x, y, fill) : shadow(frame.shadows(), o, x, y));
            }
        }
        if (showTab) {
            paintTab(canvas, tab.frame(), tabOutline, tabW, tabH, tabX, tabY);
        }
        canvas.emit(painter);
        int textX = n + pad.left() + (centred ? extra / 2 : 0);
        if (!showTab) {
            return new BubbleMetrics(w, h, textX, n + pad.top(), w / 2, o.tipY);
        }
        return new BubbleMetrics(w, h, textX, n + pad.top(), w / 2, o.tipY, tabY, tabX + m + tabPad.left(),
                tabY + m + tabPad.top());
    }

    /**
     * Paints a tab {@code w} by {@code h} whose outline is {@code o}, with its top-left pixel at {@code (x0, y0)}, over
     * what the canvas already holds. Its pixels replace the box's, and its shadow, where the tab isn't, is laid over
     * whatever is beneath: the box, the box's shadow, or nothing.
     */
    private static void paintTab(Canvas canvas, Frame frame, Silhouette.Outline o, int w, int h, int x0, int y0) {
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
        for (int y = top; y < bottom; y++) {
            float f = Math.clamp(y / (float) Math.max(1, h - 1), 0f, 1f);
            int fill = Frame.mix(frame.fillTop(), frame.fillBottom(), f);
            for (int x = left; x < right; x++) {
                if (o.get(x, y)) {
                    canvas.set(x0 + x, y0 + y, pixel(frame, o, x, y, fill));
                    continue;
                }
                int shadow = shadow(frame.shadows(), o, x, y);
                if (shadow != 0) {
                    canvas.set(x0 + x, y0 + y, Frame.over(canvas.get(x0 + x, y0 + y), shadow));
                }
            }
        }
    }

    /**
     * The colour of a pixel of the bubble, whose row's fill is {@code fill}. An edge pixel is band 0. Inside the tail is
     * the fill or band 1's lit colour. Inside the body, the band is the fewest steps to the border, lit when that is up or
     * to the left (a tie goes up, then left, then down, then right), and the fill past the last band.
     */
    private static int pixel(Frame frame, Silhouette.Outline o, int x, int y, int fill) {
        List<Frame.Band> bands = frame.bands();
        if (o.edge(x, y)) {
            return bands.get(0).lit();
        }
        if (o.tail(x, y)) {
            return frame.tailBand() ? bands.get(1).lit() : fill;
        }
        int n = bands.size();
        int up = steps(o, x, y, 0, -1, n);
        int left = steps(o, x, y, -1, 0, n);
        int down = steps(o, x, y, 0, 1, n);
        int right = steps(o, x, y, 1, 0, n);
        int depth = Math.min(Math.min(up, left), Math.min(down, right));
        if (depth >= n) {
            return fill;
        }
        Frame.Band band = bands.get(depth);
        return up == depth || left == depth ? band.lit() : band.shaded();
    }

    /**
     * How many steps from {@code (x, y)} along {@code (dx, dy)} reach a {@link Silhouette.Outline#border} pixel, or
     * {@code limit} when none is nearer: only depths under the band count matter.
     */
    private static int steps(Silhouette.Outline o, int x, int y, int dx, int dy, int limit) {
        for (int k = 1; k < limit; k++) {
            if (o.border(x + dx * k, y + dy * k)) {
                return k;
            }
        }
        return limit;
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
