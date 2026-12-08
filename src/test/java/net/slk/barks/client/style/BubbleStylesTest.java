package net.slk.barks.client.style;

import static net.slk.barks.core.config.BubbleStyleKind.DEFAULT;
import static net.slk.barks.core.config.BubbleStyleKind.GILDED;
import static net.slk.barks.core.config.BubbleStyleKind.MARBLE;
import static net.slk.barks.core.config.BubbleStyleKind.PANEL;
import static net.slk.barks.core.config.BubbleStyleKind.PARCHMENT;
import static net.slk.barks.core.config.BubbleStyleKind.PIXEL;
import static net.slk.barks.core.config.BubbleStyleKind.SILVER;
import static net.slk.barks.core.config.BubbleStyleKind.TOOLTIP;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.look.Contrast;
import net.slk.barks.core.look.Shades;
import net.slk.barks.core.markup.NamedColor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class BubbleStylesTest {
    private static final int TW = 20;
    private static final int TH = 8;
    /** How far the test grid reaches past the box on every side: an edge or a shadow can reach past it. */
    private static final int MARGIN = 20;
    /**
     * The darkness the tests draw Default at, except where its design's values are checked: at 0.5 its fill, black at 0.5,
     * differs from its shadow, black at 0.35, so a test can tell the two apart.
     */
    private static final float DARKNESS = 0.5f;
    /** The darkness the design gives Default's values at, the option's default. */
    private static final float DESIGN_DARKNESS = 0.35f;
    /** Marble's and Gilded's gold band, lit and shaded. */
    private static final int GOLD = r(232, 190, 90, 1);
    private static final int GOLD_SHADED = r(170, 128, 40, 1);
    /** Where Marble's and Gilded's flourishes once sat, counted outward from the top-right and the bottom-left corners. */
    private static final int[][] FLOURISH = {{1, 1}, {2, 2}, {3, 2}, {2, 3}};

    /**
     * Records each pixel's last colour and how many times it was covered, on a grid whose top-left pixel is
     * {@code (left, top)} in box coordinates. The arrays are indexed from that corner.
     */
    static final class RasterPainter implements BubblePainter {
        static final int SIZE = 80;
        final int left;
        final int top;
        final int width;
        final int height;
        final int[][] colour;
        final int[][] count;

        RasterPainter() {
            this(0, 0, SIZE, SIZE);
        }

        RasterPainter(int left, int top, int width, int height) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.colour = new int[height][width];
            this.count = new int[height][width];
        }

        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
            assertTrue(x0 >= left && y0 >= top && x1 <= left + width && y1 <= top + height && x0 < x1 && y0 < y1,
                    "bad rect " + x0 + "," + y0 + "," + x1 + "," + y1);
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    colour[y - top][x - left] = argb;
                    count[y - top][x - left]++;
                }
            }
        }

        boolean covered(int x, int y) {
            return x >= left && y >= top && x < left + width && y < top + height && count[y - top][x - left] > 0;
        }

        /** The colour at {@code (x, y)} in box coordinates, or 0 off the grid. */
        int at(int x, int y) {
            return covered(x, y) ? colour[y - top][x - left] : 0;
        }

        int max() {
            int m = 0;
            for (int[] row : count) {
                for (int c : row) {
                    m = Math.max(m, c);
                }
            }
            return m;
        }
    }

    /**
     * A style's look as the design gives it ("The values"), Default's at {@link #DESIGN_DARKNESS}.
     *
     * @param bands      each band from the outline in, as {lit, shaded}: lit along the top and down the left, shaded
     *                   along the bottom and down the right
     * @param fillTop    the fill's colour on the box's top row
     * @param fillBottom its colour on the bottom row
     * @param tailBand   whether the tail holds band 1's lit colour, rather than the fill
     * @param shadows    the shadow's copies, each {dx, dy, argb}, in the design's order
     */
    private record Design(int[][] bands, int fillTop, int fillBottom, boolean tailBand, int[]... shadows) {
        int outline() {
            return bands[0][0];
        }

        /** Band 1's lit colour. */
        int lit() {
            return bands[1][0];
        }

        /** Whether {@code argb} is one of the shadow's colours. */
        boolean shadow(int argb) {
            return Arrays.stream(shadows).anyMatch(s -> s[2] == argb);
        }

        /** The colour of the first copy listed that falls right of the box: the one that wins beside it. */
        int firstRight() {
            return Arrays.stream(shadows).filter(s -> s[0] > 0).findFirst().orElseThrow()[2];
        }

        int reachRight() {
            return Arrays.stream(shadows).mapToInt(s -> s[0]).max().orElseThrow();
        }

        int reachDown() {
            return Arrays.stream(shadows).mapToInt(s -> s[1]).max().orElseThrow();
        }
    }

    private static Design design(BubbleStyleKind kind) {
        return switch (kind) {
            // the bevel: the fill under the faint rim, then the light or the dark, as today
            case DEFAULT -> new Design(bands(one(black(0.85)), one(black(0.85)), pair(0x8B8E8E8E, 0xA1222222)),
                    black(0.35), black(0.35), false, s(1, 1, 0.35), s(2, 1, 0.35), s(1, 2, 0.35), s(2, 2, 0.35));
            case SILVER -> new Design(bands(one(black(0.95)), pair(r(228, 234, 246, 0.95), r(156, 166, 188, 0.95)),
                    one(r(10, 12, 18, 0.85))), r(26, 30, 40, 0.78), r(12, 14, 20, 0.86), true,
                    s(1, 1, 0.5), s(2, 2, 0.3), s(1, 2, 0.3));
            case TOOLTIP -> new Design(bands(one(r(6, 0, 8, 0.97)), pair(r(136, 64, 255, 0.92), r(64, 16, 150, 0.92)),
                    one(r(16, 0, 16, 0.94))), r(16, 0, 16, 0.94), r(26, 6, 34, 0.95), false,
                    s(1, 1, 0.5), s(2, 2, 0.3), s(1, 2, 0.3));
            case PIXEL -> new Design(bands(one(black(1)), one(black(1))), r(255, 255, 255, 0.98), r(234, 234, 240, 0.98),
                    false, s(2, 2, 0.35), s(1, 1, 0.35), s(1, 2, 0.35), s(2, 1, 0.35));
            case PANEL -> new Design(bands(one(black(1)), pair(r(255, 255, 255, 1), r(85, 85, 85, 1)),
                    pair(r(232, 232, 232, 1), r(139, 139, 139, 1))), r(198, 198, 198, 1), r(198, 198, 198, 1), false,
                    s(1, 1, 0.45), s(2, 2, 0.25), s(1, 2, 0.25));
            case PARCHMENT -> new Design(bands(one(r(59, 33, 14, 1)), pair(r(214, 138, 62, 1), r(150, 84, 34, 1)),
                    pair(r(186, 110, 45, 1), r(130, 70, 28, 1)), one(r(92, 52, 22, 1))), r(246, 228, 184, 0.97),
                    r(236, 202, 142, 0.97), true, s(1, 1, 0.45), s(0, 2, 0.3), s(1, 2, 0.3));
            case MARBLE -> new Design(bands(one(r(20, 16, 10, 1)), pair(GOLD, GOLD_SHADED), one(r(40, 32, 20, 1))),
                    r(238, 234, 224, 0.98), r(214, 208, 196, 0.98), true,
                    s(1, 1, 0.7), s(2, 2, 0.7), s(2, 1, 0.7), s(1, 2, 0.7));
            case GILDED -> new Design(bands(one(r(10, 8, 4, 1)), pair(GOLD, GOLD_SHADED), one(r(20, 16, 10, 1))),
                    r(36, 34, 40, 0.9), r(20, 18, 22, 0.94), true,
                    s(1, 1, 0.7), s(2, 2, 0.7), s(2, 1, 0.7), s(1, 2, 0.7));
        };
    }

    /**
     * A style's name tab as the design gives it ("The values"). Every tab has the padding (3, 2, 3, 1), one shadow a pixel
     * right of it and below, and sits 6 in from the box's left edge.
     *
     * @param bands      each band from the outline in, as {lit, shaded}
     * @param fillTop    the fill's colour on the tab's top row
     * @param fillBottom its colour on the bottom row
     * @param name       the name's colour
     * @param shadow     the shadow's opacity
     * @param overlap    how many rows of the box's top the tab covers
     * @param capitals   whether the name is written in capitals
     */
    private record TabDesign(int[][] bands, int fillTop, int fillBottom, int name, double shadow, int overlap,
                             boolean capitals) {
    }

    private static TabDesign tabDesign(BubbleStyleKind kind) {
        return switch (kind) {
            case DEFAULT -> new TabDesign(bands(one(black(0.85))), r(16, 16, 20, 0.85), r(16, 16, 20, 0.85),
                    0xFFFFFFFF, 0.35, 3, false);
            case SILVER -> new TabDesign(bands(one(black(0.95)), pair(r(255, 255, 255, 0.97), r(196, 204, 220, 0.97))),
                    r(226, 231, 242, 0.97), r(226, 231, 242, 0.97), r(30, 34, 44, 1), 0.5, 4, false);
            case TOOLTIP -> new TabDesign(bands(one(r(6, 0, 8, 0.97))), r(232, 220, 255, 0.97), r(208, 190, 248, 0.97),
                    r(48, 12, 92, 1), 0.5, 4, false);
            case PIXEL -> new TabDesign(bands(one(black(1))), r(24, 24, 28, 1), r(24, 24, 28, 1), 0xFFFFFFFF, 0.35, 3,
                    false);
            case PANEL -> new TabDesign(bands(one(black(1)), pair(r(170, 170, 170, 1), r(68, 68, 68, 1))),
                    r(111, 111, 111, 1), r(111, 111, 111, 1), r(240, 240, 240, 1), 0.45, 4, false);
            case PARCHMENT -> new TabDesign(bands(one(r(59, 33, 14, 1)), pair(r(214, 138, 62, 1), r(150, 84, 34, 1))),
                    r(250, 236, 200, 0.98), r(250, 236, 200, 0.98), r(74, 40, 16, 1), 0.45, 5, false);
            case MARBLE, GILDED -> new TabDesign(bands(one(r(14, 12, 10, 1)), pair(GOLD, GOLD_SHADED)),
                    r(40, 38, 44, 0.98), r(40, 38, 44, 0.98), r(240, 220, 170, 1), 0.6, 4, true);
        };
    }

    private static int[][] bands(int[]... bands) {
        return bands;
    }

    /** A band of one colour. */
    private static int[] one(int argb) {
        return new int[] {argb, argb};
    }

    /** A band lit along the top and the left, and shaded along the bottom and the right. */
    private static int[] pair(int lit, int shaded) {
        return new int[] {lit, shaded};
    }

    /** The colour {@code (r, g, b)} at {@code opacity}, from 0 to 1, as the design writes it. */
    private static int r(int r, int g, int b, double opacity) {
        return Frame.rgba(r, g, b, opacity);
    }

    private static int black(double opacity) {
        return r(0, 0, 0, opacity);
    }

    /** A shadow's copy, {@code (dx, dy)} off the bubble, in black at {@code opacity}. */
    private static int[] s(int dx, int dy, double opacity) {
        return new int[] {dx, dy, black(opacity)};
    }

    private static BubbleBox box(BarkShape shape, boolean tail) {
        return BubbleBox.of(TW, TH, shape, tail, OptionalInt.empty(), DARKNESS);
    }

    /** A box at the darkness the design gives Default's values at. */
    private static BubbleBox designed(boolean tail) {
        return BubbleBox.of(TW, TH, BarkShape.SPEECH, tail, OptionalInt.empty(), DESIGN_DARKNESS);
    }

    /** A fully open box with {@code edge} at {@code frame}. */
    private static BubbleBox edged(int textWidth, BarkShape shape, boolean tail, BarkEdge edge, int frame) {
        return opened(textWidth, shape, tail, edge, frame, 1f, 1f);
    }

    private static BubbleBox opened(int textWidth, BarkShape shape, boolean tail, BarkEdge edge, int frame,
                                    float widthOpen, float heightOpen) {
        return new BubbleBox(textWidth, TH, shape, tail, OptionalInt.empty(), DARKNESS, edge, frame, widthOpen,
                heightOpen, 1f, false, 0);
    }

    /**
     * A reply aimed at, lit, in every style and at both ends of the darkness: as big as the unlit one, its text in the same
     * place; its outline, band 0, the same; its band 1 all gold, lit along the top and the left and shaded along the bottom
     * and the right; and every other pixel, inside it or out, as the unlit one has it.
     */
    @Test
    void aLitReplyHasAGoldBandOneInEveryStyle() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (float darkness : new float[] {DESIGN_DARKNESS, 1f}) {
                String at = kind + " at darkness " + darkness;
                BubbleBox reply = BubbleBox.of(30, TH, BarkShape.SPEECH, false, OptionalInt.empty(), darkness);
                BubbleMetrics[] unlitMetrics = new BubbleMetrics[1];
                BubbleMetrics[] litMetrics = new BubbleMetrics[1];
                RasterPainter unlit = paint(kind, reply, unlitMetrics);
                RasterPainter lit = paint(kind, reply.withLit(true), litMetrics);
                assertEquals(unlitMetrics[0], litMetrics[0], at + ": as big, its text in the same place");
                assertEquals(1, lit.max(), at + ": no pixel painted twice");
                Silhouette.Outline o = Silhouette.outline(unlitMetrics[0].width(), unlitMetrics[0].height(), reply, 2, true);
                int outline = 0;
                int litGold = 0;
                int shadedGold = 0;
                for (int y = lit.top; y < lit.top + lit.height; y++) {
                    for (int x = lit.left; x < lit.left + lit.width; x++) {
                        boolean bandOne = o.get(x, y) && !o.edge(x, y)
                                && (o.border(x - 1, y) || o.border(x + 1, y) || o.border(x, y - 1) || o.border(x, y + 1));
                        if (bandOne) {
                            int c = lit.at(x, y);
                            assertTrue(c == Frame.AIMED_GOLD.lit() || c == Frame.AIMED_GOLD.shaded(),
                                    at + ": band 1 is gold at " + x + "," + y + ": " + Integer.toHexString(c));
                            litGold += c == Frame.AIMED_GOLD.lit() ? 1 : 0;
                            shadedGold += c == Frame.AIMED_GOLD.shaded() ? 1 : 0;
                            continue;
                        }
                        assertEquals(unlit.covered(x, y), lit.covered(x, y), at + ": covered as unlit at " + x + "," + y);
                        assertEquals(unlit.at(x, y), lit.at(x, y), at + ": as unlit at " + x + "," + y);
                        outline += o.edge(x, y) ? 1 : 0;
                    }
                }
                assertTrue(outline > 0, at + ": its outline is there, unchanged");
                assertTrue(litGold > 0 && shadedGold > 0, at + ": gold lit and shaded: " + litGold + ", " + shadedGold);
                assertEquals(Frame.AIMED_GOLD.lit(), lit.at(unlitMetrics[0].width() / 2, 1), at + ": lit along the top");
                assertEquals(Frame.AIMED_GOLD.shaded(), lit.at(unlitMetrics[0].width() - 2, unlitMetrics[0].height() / 2),
                        at + ": shaded down the right");
            }
        }
    }

    /** Paints on a grid that reaches {@link #MARGIN} past the box on every side, and further right and below. */
    private static RasterPainter paint(BubbleStyleKind kind, BubbleBox box, BubbleMetrics[] out) {
        RasterPainter p = new RasterPainter(-MARGIN, -MARGIN, box.textWidth() + 2 * MARGIN + 30,
                box.textHeight() + 2 * MARGIN + 50);
        BubbleMetrics m = Styles.of(kind).paint(box, p);
        if (out != null) {
            out[0] = m;
        }
        return p;
    }

    /** Whether {@code argb} is one of the style's shadow colours. */
    private static boolean shadow(BubbleStyleKind kind, int argb) {
        return design(kind).shadow(argb);
    }

    /** Whether nothing of the bubble is at the pixel: it is empty, or holds only the style's shadow. */
    private static boolean bare(BubbleStyleKind kind, RasterPainter p, int x, int y) {
        return !p.covered(x, y) || shadow(kind, p.at(x, y));
    }

    @Test
    void theStylesInTheirOptionsOrder() {
        assertArrayEquals(new BubbleStyleKind[] {DEFAULT, SILVER, TOOLTIP, PIXEL, PANEL, PARCHMENT, MARBLE, GILDED},
                BubbleStyleKind.values());
    }

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void eachStylesFrameIsTheDesigns(BubbleStyleKind kind) {
        Design d = design(kind);
        BubbleMetrics[] m = new BubbleMetrics[1];
        // no tail, so the bottom outline runs whole under the middle column
        RasterPainter p = paint(kind, designed(false), m);
        int w = m[0].width();
        int h = m[0].height();
        int n = d.bands().length;
        int x = w / 2;
        // band 0 is the outline; each band k is k pixels in from it
        for (int k = 0; k < n; k++) {
            assertEquals(d.bands()[k][0], p.at(x, k), kind + ": band " + k + " lit along the top");
            assertEquals(d.bands()[k][0], p.at(k, h / 2), kind + ": band " + k + " lit down the left");
            assertEquals(d.bands()[k][1], p.at(x, h - 1 - k), kind + ": band " + k + " shaded along the bottom");
            assertEquals(d.bands()[k][1], p.at(w - 1 - k, h / 2), kind + ": band " + k + " shaded down the right");
        }
        assertEquals(Frame.mix(d.fillTop(), d.fillBottom(), n / (float) (h - 1)), p.at(x, n),
                kind + ": the fill just inside the bands, near its top colour");
        assertEquals(Frame.mix(d.fillTop(), d.fillBottom(), (h - 1 - n) / (float) (h - 1)), p.at(x, h - 1 - n),
                kind + ": and near its bottom colour");
    }

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void eachStylesTailIsTheDesigns(BubbleStyleKind kind) {
        Design d = design(kind);
        BubbleMetrics[] m = new BubbleMetrics[1];
        RasterPainter p = paint(kind, designed(true), m);
        int h = m[0].height();
        int cx = m[0].width() / 2;
        int inside = d.tailBand() ? d.lit() : d.fillBottom();
        assertEquals(inside, p.at(cx, h), kind + ": inside the tail");
        assertEquals(inside, p.at(cx, h + 1), kind + ": inside the tail");
        assertEquals(d.outline(), p.at(cx - 3, h), kind + ": the tail's outline");
        assertEquals(d.outline(), p.at(cx + 3, h), kind + ": the tail's outline");
        assertEquals(d.outline(), p.at(cx, h + 3), kind + ": the tail's tip");
        assertEquals(h + 3, m[0].tailTipY(), kind.name());
        assertEquals(d.fillBottom(), p.at(cx, h - 1), kind + ": the tail opens into the fill");
    }

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void eachStylesShadowIsTheDesigns(BubbleStyleKind kind) {
        Design d = design(kind);
        BubbleMetrics[] m = new BubbleMetrics[1];
        RasterPainter p = paint(kind, designed(false), m);
        int w = m[0].width();
        int h = m[0].height();
        assertEquals(d.firstRight(), p.at(w, h / 2), kind + ": the first copy listed wins beside the box");
        assertEquals(d.shadows()[0][2], p.at(w / 2, h), kind + ": and under it");
        assertTrue(p.covered(w - 1 + d.reachRight(), h / 2) && !p.covered(w + d.reachRight(), h / 2),
                kind + ": the shadow reaches " + d.reachRight() + " right of the box");
        assertTrue(p.covered(w / 2, h - 1 + d.reachDown()) && !p.covered(w / 2, h + d.reachDown()),
                kind + ": and " + d.reachDown() + " below it");
        // right of the box and below it there is only the shadow, in each of its colours
        Set<Integer> seen = new TreeSet<>();
        for (int y = 0; y < h + 4; y++) {
            for (int x = 0; x < w + 4; x++) {
                if ((x >= w || y >= h) && p.covered(x, y)) {
                    assertTrue(d.shadow(p.at(x, y)), kind + ": only the shadow at " + x + "," + y);
                    seen.add(p.at(x, y));
                }
            }
        }
        Set<Integer> colours = new TreeSet<>();
        for (int[] s : d.shadows()) {
            colours.add(s[2]);
        }
        assertEquals(colours, seen, kind.name());
    }

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void eachStylesTabIsTheDesigns(BubbleStyleKind kind) {
        TabDesign d = tabDesign(kind);
        TabLook tab = Styles.of(kind).tab();
        int m = d.bands().length;
        assertEquals(m, tab.frame().bands().size(), kind.name());
        for (int k = 0; k < m; k++) {
            assertEquals(Frame.Band.pair(d.bands()[k][0], d.bands()[k][1]), tab.frame().bands().get(k), kind + ": band " + k);
        }
        assertEquals(d.fillTop(), tab.frame().fillTop(), kind.name());
        assertEquals(d.fillBottom(), tab.frame().fillBottom(), kind.name());
        assertEquals(new Frame.Pad(3, 2, 3, 1), tab.frame().pad(), kind.name());
        assertEquals(List.of(new Frame.Shadow(1, 1, black(d.shadow()))), tab.frame().shadows(), kind.name());
        assertEquals(d.name(), tab.nameColor(), kind.name());
        assertEquals(0xFF, tab.nameColor() >>> 24, kind + ": the name is opaque");
        assertEquals(6, tab.inset(), kind.name());
        assertEquals(d.overlap(), tab.overlap(), kind.name());
        assertEquals(d.capitals(), tab.capitals(), kind.name());
        // and painted so: each band k pixels in from the tab's outline, the fill inside, over the box's top-left corner
        BubbleMetrics[] out = new BubbleMetrics[1];
        RasterPainter p = paint(kind, designed(false).withTab(30), out);
        int tabW = 2 * m + 3 + 30 + 3;
        int tabH = 2 * m + 2 + 8 + 1;
        int top = d.overlap() - tabH;
        int bottom = d.overlap() - 1;
        int x = 6 + tabW / 2;
        int y = top + tabH / 2;
        assertEquals(top, out[0].top(), kind.name());
        assertEquals(6 + m + 3, out[0].tabX(), kind.name());
        assertEquals(top + m + 2, out[0].tabY(), kind.name());
        for (int k = 0; k < m; k++) {
            assertEquals(d.bands()[k][0], p.at(x, top + k), kind + ": band " + k + " lit along the top");
            assertEquals(d.bands()[k][0], p.at(6 + k, y), kind + ": band " + k + " lit down the left");
            assertEquals(d.bands()[k][1], p.at(x, bottom - k), kind + ": band " + k + " shaded along the bottom");
            assertEquals(d.bands()[k][1], p.at(6 + tabW - 1 - k, y), kind + ": band " + k + " shaded down the right");
        }
        assertEquals(Frame.mix(d.fillTop(), d.fillBottom(), m / (float) (tabH - 1)), p.at(x, top + m),
                kind + ": the fill just inside the bands, near its top colour");
        assertEquals(Frame.mix(d.fillTop(), d.fillBottom(), (tabH - 1 - m) / (float) (tabH - 1)), p.at(x, bottom - m),
                kind + ": and near its bottom colour");
        assertEquals(1, p.max(), kind.name());
        if (kind == DEFAULT) {
            // Default's tab is the same at every darkness
            for (float darkness : new float[] {0f, 1f}) {
                RasterPainter q = paint(kind, BubbleBox.of(TW, TH, BarkShape.SPEECH, false, OptionalInt.empty(), darkness)
                        .withTab(30), null);
                assertEquals(d.bands()[0][0], q.at(x, top), "the tab's outline at " + darkness);
                assertEquals(d.fillTop(), q.at(x, top + m), "the tab's fill at " + darkness);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void noTabReachesTheFirstLine(BubbleStyleKind kind) {
        // a text block wide enough that a short name's tab doesn't widen the box, so only the tab and its shadow differ
        BubbleBox box = BubbleBox.of(60, TH, BarkShape.SPEECH, true, OptionalInt.empty(), DESIGN_DARKNESS);
        BubbleMetrics[] plain = new BubbleMetrics[1];
        BubbleMetrics[] tabbed = new BubbleMetrics[1];
        RasterPainter without = paint(kind, box, plain);
        RasterPainter with = paint(kind, box.withTab(20), tabbed);
        assertEquals(plain[0].width(), tabbed[0].width(), kind.name());
        assertEquals(plain[0].textY(), tabbed[0].textY(), kind.name());
        int lowest = Integer.MIN_VALUE;
        for (int y = with.top; y < with.top + with.height; y++) {
            for (int x = with.left; x < with.left + with.width; x++) {
                if (with.covered(x, y) != without.covered(x, y) || with.at(x, y) != without.at(x, y)) {
                    lowest = Math.max(lowest, y);
                }
            }
        }
        int overlap = Styles.of(kind).tab().overlap();
        assertTrue(overlap - 1 < tabbed[0].textY() - 1, kind + ": the tab's bottom row leaves a free row above the text");
        assertEquals(overlap, lowest, kind + ": the tab's shadow is the lowest it reaches");
        assertTrue(lowest < tabbed[0].textY() - 1, kind + ": a free row between the tab and the first line, at "
                + (tabbed[0].textY() - 1));
    }

    @Test
    void theLightStyles() {
        Set<BubbleStyleKind> light = EnumSet.of(PIXEL, PANEL, PARCHMENT, MARBLE);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            assertEquals(light.contains(kind), Styles.of(kind).lightBackground(), kind.name());
        }
    }

    @Test
    void theCentredStyles() {
        Set<BubbleStyleKind> centred = EnumSet.of(DEFAULT, SILVER, PARCHMENT, MARBLE, GILDED);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            assertEquals(centred.contains(kind), Styles.of(kind).centredText(), kind.name());
        }
    }

    @Test
    void textColoursAndShadows() {
        Set<BubbleStyleKind> shadowed = EnumSet.of(DEFAULT, SILVER, TOOLTIP, GILDED);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            int text = switch (kind) {
                case DEFAULT, SILVER, TOOLTIP, GILDED -> 0xFFFFFFFF;
                case PIXEL -> r(40, 40, 44, 1);
                case PANEL -> r(64, 64, 64, 1);
                case PARCHMENT -> r(74, 40, 16, 1);
                case MARBLE -> r(40, 38, 44, 1);
            };
            assertEquals(text, Styles.of(kind).textColor(), kind.name());
            assertEquals(shadowed.contains(kind), Styles.of(kind).textShadow(), kind.name());
        }
    }

    @Test
    void defaultFollowsTheDarkness() {
        // {darkness, the fill's alpha, the outline's alpha}: the outline is the darkness and a half, at most whole
        for (float[] c : new float[][] {{0.35f, 89, 217}, {0f, 0, 128}, {1f, 255, 255}}) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(DEFAULT,
                    BubbleBox.of(TW, TH, BarkShape.SPEECH, false, OptionalInt.empty(), c[0]), m);
            int w = m[0].width();
            int h = m[0].height();
            assertEquals((int) c[1] << 24, p.at(w / 2, h / 2), "the fill at " + c[0]);
            assertEquals((int) c[2] << 24, p.at(w / 2, 0), "the outline at " + c[0]);
            assertEquals((int) c[2] << 24, p.at(w / 2, 1), "band 1 at " + c[0]);
            assertEquals(black(0.35), p.at(w, h / 2), "the shadow, the same at " + c[0]);
            if (c[0] == 0f) {
                assertTrue(!p.covered(w / 2, h / 2), "a fully see-through box paints no fill, but keeps its outline");
                assertEquals(0x4DFFFFFF, p.at(w / 2, 2), "the bevel's lit side over no fill: the rim and the light");
            }
            if (c[0] == 0.35f) {
                // today's bevel: the fill under the faint rim, then the light or the dark
                assertEquals(0x8B8E8E8E, p.at(w / 2, 2), "the bevel lit along the top");
                assertEquals(0x8B8E8E8E, p.at(2, h / 2), "and down the left");
                assertEquals(0xA1222222, p.at(w / 2, h - 3), "the bevel shaded along the bottom");
                assertEquals(0xA1222222, p.at(w - 3, h / 2), "and down the right");
            }
        }
    }

    @Test
    void noStyleHasFlourishes() {
        // Marble and Gilded once had gold flourishes about the top-right and bottom-left corners: none has them now
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, box(BarkShape.SPEECH, true), m);
            int w = m[0].width();
            int h = m[0].height();
            for (int[] f : FLOURISH) {
                for (int[] at : new int[][] {{w - 1 + f[0], -f[1]}, {-f[0], h - 1 + f[1]}}) {
                    assertTrue(!p.covered(at[0], at[1]), kind + " has no flourish at " + at[0] + "," + at[1]);
                }
            }
        }
    }

    @Test
    void aTallTextBlockKeepsEvenPadding() {
        // three rows of text, a row of text and a 16-pixel picture row, and the tests' usual block
        int[][] blocks = {{60, 26}, {60, 17}, {TW, TH}};
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            int n = design(kind).bands().length;
            for (int[] b : blocks) {
                BubbleMetrics[] m = new BubbleMetrics[1];
                paint(kind, BubbleBox.of(b[0], b[1], BarkShape.SPEECH, true, OptionalInt.empty(), DARKNESS), m);
                String what = kind + " " + b[0] + "x" + b[1];
                assertEquals(n + 5, m[0].textX(), what);
                assertEquals(n + 4, m[0].textY(), what);
                assertEquals(2 * n + 10 + b[0], m[0].width(), what);
                assertEquals(2 * n + 8 + b[1], m[0].height(), what);
            }
        }
    }

    @Test
    void everyStyleHasStairCorners() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, box(BarkShape.SPEECH, false), m);
            int w = m[0].width();
            int h = m[0].height();
            int outline = p.at(w / 2, 0);
            // each corner: the three pixels the stair cuts, and the outline's pixel just inside them
            int[][] corners = {{0, 0, 1, 1}, {w - 1, 0, -1, 1}, {0, h - 1, 1, -1}, {w - 1, h - 1, -1, -1}};
            for (int[] c : corners) {
                String what = kind + " at the corner " + c[0] + "," + c[1];
                assertTrue(bare(kind, p, c[0], c[1]) && bare(kind, p, c[0] + c[2], c[1])
                        && bare(kind, p, c[0], c[1] + c[3]), what);
                assertEquals(outline, p.at(c[0] + c[2], c[1] + c[3]), what);
            }
        }
    }

    @Test
    void everyStylesThoughtDotsHoldItsTail() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            Design d = design(kind);
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, BubbleBox.of(TW, TH, BarkShape.THOUGHT, true, OptionalInt.empty(),
                    DESIGN_DARKNESS), m);
            int cx = m[0].width() / 2;
            int h = m[0].height();
            assertEquals(h + 9, m[0].tailTipY(), kind.name());
            int inside = d.tailBand() ? d.lit() : d.fillBottom();
            for (int[] in : new int[][] {{cx - 1, h + 3}, {cx, h + 3}, {cx - 1, h + 4}, {cx, h + 4}, {cx - 2, h + 8}}) {
                assertEquals(inside, p.at(in[0], in[1]), kind + " at " + in[0] + "," + in[1]);
            }
            for (int[] edge : new int[][] {{cx - 2, h + 3}, {cx, h + 2}, {cx - 3, h + 8}, {cx - 2, h + 9}}) {
                assertEquals(d.outline(), p.at(edge[0], edge[1]), kind + " at " + edge[0] + "," + edge[1]);
            }
        }
    }

    @Test
    void noStyleCoversAPixelTwice() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (BarkShape shape : BarkShape.values()) {
                for (boolean tail : new boolean[] {true, false}) {
                    assertEquals(1, paint(kind, box(shape, tail), null).max(), kind + " " + shape + " " + tail);
                }
            }
        }
    }

    @Test
    void everyStyleDrawsEveryShape() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (BarkShape shape : BarkShape.values()) {
                for (boolean tail : new boolean[] {true, false}) {
                    for (int width : new int[] {0, 1, 5, TW}) {
                        String what = kind + " " + shape + " " + tail + " " + width;
                        BubbleMetrics[] m = new BubbleMetrics[1];
                        RasterPainter p = paint(kind, BubbleBox.of(width, TH, shape, tail, OptionalInt.empty(),
                                DARKNESS), m);
                        int w = m[0].width();
                        int h = m[0].height();
                        assertTrue(w > 0 && h > 0, what);
                        int bottom = tail ? m[0].tailTipY() : h - 1;
                        for (int y = p.top; y < p.top + p.height; y++) {
                            for (int x = p.left; x < p.left + p.width; x++) {
                                if (!p.covered(x, y)) {
                                    continue;
                                }
                                String at = what + " at " + x + "," + y;
                                if (shadow(kind, p.at(x, y))) {
                                    // the shadow falls at most 2 pixels right of the bubble and below it
                                    assertTrue(x >= 0 && x <= w + 1 && y >= 1 && y <= bottom + 2, at);
                                    continue;
                                }
                                // the rest is the bubble: the box, and its tail under it
                                assertTrue(x >= 0 && x < w && y >= 0 && y <= bottom, at);
                                if (y == h && shape != BarkShape.THOUGHT) {
                                    // a tail's top row hangs from the box, never off a cut corner
                                    assertTrue(!bare(kind, p, x, h - 1), at);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void shapeTraits() {
        assertEquals(1.25f, ShapeTraits.of(BarkShape.SHOUT).scale());
        assertEquals(0.8f, ShapeTraits.of(BarkShape.WHISPER).scale());
        assertEquals(0.6f, ShapeTraits.of(BarkShape.WHISPER).alpha());
        assertEquals(new ShapeTraits(1f, 1f), ShapeTraits.of(BarkShape.SPEECH));
        assertEquals(new ShapeTraits(1f, 1f), ShapeTraits.of(BarkShape.THOUGHT));
    }

    @Test
    void tintReplacesFillRgbInEveryStyleAndKeepsBorders() {
        int tint = 0xFF0000;
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter plain = paint(kind, box(BarkShape.SPEECH, true), m);
            RasterPainter tinted = paint(kind, BubbleBox.of(TW, TH, BarkShape.SPEECH, true, OptionalInt.of(tint),
                    DARKNESS), null);
            int h = m[0].height();
            // Default's bevel, which is worked out from the fill under it, with and without the tint
            int[] bevel = bevel(black(DARKNESS));
            int[] tintedBevel = bevel(withTint(black(DARKNESS), tint));
            int filled = 0;
            int bevelled = 0;
            for (int y = plain.top; y < plain.top + plain.height; y++) {
                int fill = rowFill(kind, y, h);
                for (int x = plain.left; x < plain.left + plain.width; x++) {
                    String at = kind + " at " + x + "," + y;
                    assertEquals(plain.covered(x, y), tinted.covered(x, y), at);
                    int was = plain.at(x, y);
                    int expected = was;
                    if (plain.covered(x, y) && was == fill) {
                        expected = withTint(was, tint);
                        filled++;
                    } else if (kind == DEFAULT && (was == bevel[0] || was == bevel[1])) {
                        expected = was == bevel[0] ? tintedBevel[0] : tintedBevel[1];
                        bevelled++;
                    }
                    assertEquals(expected, tinted.at(x, y), at + ": the fill takes the tint, the rest keeps its colour");
                }
            }
            assertTrue(filled > 0, kind + " has fill");
            assertTrue(kind != DEFAULT || bevelled > 0, kind + " has a bevel");
        }
    }

    @Test
    void aTintedDefaultsBevelIsWorkedOutFromTheTintedFill() {
        BubbleMetrics[] m = new BubbleMetrics[1];
        RasterPainter p = paint(DEFAULT, BubbleBox.of(TW, TH, BarkShape.SPEECH, false, OptionalInt.of(0xFF0000),
                DARKNESS), m);
        int w = m[0].width();
        int h = m[0].height();
        int tintedFill = 0x80FF0000;
        int rim = Frame.over(tintedFill, 0x21FFFFFF);
        int lit = Frame.over(rim, 0x33FFFFFF);
        int shaded = Frame.over(rim, 0x59000000);
        assertEquals(0xA6FF7676, lit, "today's bevel lights the tint so");
        assertEquals(tintedFill, p.at(w / 2, h / 2));
        assertEquals(lit, p.at(w / 2, 2), "lit along the top");
        assertEquals(lit, p.at(2, h / 2), "and down the left");
        assertEquals(shaded, p.at(w / 2, h - 3), "shaded along the bottom");
        assertEquals(shaded, p.at(w - 3, h / 2), "and down the right");
        assertEquals(0xFF000000, p.at(w / 2, 0), "the outline stays dark");
        assertEquals(0xFF000000, p.at(w / 2, 1));
    }

    @Test
    void everyNamedColourAndTheRainbowReadOnEveryDarkStylesFill() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            if (Styles.of(kind).lightBackground()) {
                continue;
            }
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, designed(false), m);
            int n = design(kind).bands().length;
            int h = m[0].height();
            // the fill's every row, top to bottom, behind the text; its opacity aside, as the shades are measured
            for (int y = n; y < h - n; y++) {
                int fill = p.at(m[0].width() / 2, y) & 0xFFFFFF;
                for (NamedColor color : NamedColor.values()) {
                    assertTrue(Contrast.ratio(color.dark(), fill) >= Shades.READABLE,
                            color + " on " + kind + " at row " + y + ": " + Contrast.ratio(color.dark(), fill));
                }
                for (int i = 0; i < 360; i++) {
                    int hue = Shades.rainbow(0, i * Shades.RAINBOW_TICKS / 360f, false);
                    assertTrue(Contrast.ratio(hue, fill) >= Shades.READABLE, "the rainbow on " + kind + " at " + i);
                }
            }
        }
    }

    /** {@code argb} with {@code tint}'s colour and its own opacity, as a tinted fill is. */
    private static int withTint(int argb, int tint) {
        return (argb & 0xFF000000) | tint;
    }

    /** Default's bevel over {@code fill}, {lit, shaded}: the fill under the faint rim, then the light or the dark. */
    private static int[] bevel(int fill) {
        int rim = Frame.over(fill, 0x21FFFFFF);
        return new int[] {Frame.over(rim, 0x33FFFFFF), Frame.over(rim, 0x59000000)};
    }

    /**
     * The fill's colour on row {@code y} of a box {@code h} high, in a box drawn at {@link #DARKNESS}: Default's fill is
     * black at it, and every other style's runs from its top colour to its bottom one.
     */
    private static int rowFill(BubbleStyleKind kind, int y, int h) {
        if (kind == DEFAULT) {
            return black(DARKNESS);
        }
        return Frame.mix(design(kind).fillTop(), design(kind).fillBottom(),
                Math.clamp(y / (float) Math.max(1, h - 1), 0f, 1f));
    }

    private static boolean[][] covered(BubbleStyleKind kind, BarkShape shape) {
        RasterPainter p = paint(kind, box(shape, true), null);
        boolean[][] c = new boolean[p.height][p.width];
        for (int y = 0; y < p.height; y++) {
            for (int x = 0; x < p.width; x++) {
                c[y][x] = p.count[y][x] > 0;
            }
        }
        return c;
    }

    @Test
    void shoutDiffersFromSpeech() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            assertTrue(!Arrays.deepEquals(covered(kind, BarkShape.SHOUT), covered(kind, BarkShape.SPEECH)),
                    kind.name());
        }
    }

    @Test
    void spikyAddsSpikesOutsideTheBox() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, edged(TW, BarkShape.SPEECH, true, BarkEdge.spiky(), 0), m);
            boolean above = false;
            boolean left = false;
            for (int y = p.top; y < p.top + p.height; y++) {
                for (int x = p.left; x < p.left + p.width; x++) {
                    if (p.covered(x, y)) {
                        above |= y < 0;
                        left |= x < 0;
                    }
                }
            }
            assertTrue(above && left, kind + " spikes above and to the left of the box");
        }
        // with flicker, every fourth tick the top spikes move half a gap along: they crackle
        BarkEdge spiky = BarkEdge.spiky();
        BubbleMetrics[] m = new BubbleMetrics[1];
        Set<Integer> still = tips(paint(DEFAULT, edged(TW, BarkShape.SPEECH, true, spiky, 0), m));
        Set<Integer> moved = tips(paint(DEFAULT, edged(TW, BarkShape.SPEECH, true, spiky, 4), null));
        Set<Integer> shifted = new TreeSet<>();
        for (int x : still) {
            if (x + spiky.gap() / 2 <= m[0].width() - 3) { // a spike past the top-right corner is left out
                shifted.add(x + spiky.gap() / 2);
            }
        }
        assertTrue(!still.isEmpty() && !moved.isEmpty());
        assertEquals(shifted, moved);
    }

    /** The columns of the top spikes' tips, the row a default spike's size above the box. */
    private static Set<Integer> tips(RasterPainter p) {
        Set<Integer> xs = new TreeSet<>();
        for (int x = p.left; x < p.left + p.width; x++) {
            if (p.covered(x, -BarkEdge.spiky().size())) {
                xs.add(x);
            }
        }
        return xs;
    }

    @Test
    void nonPlainShoutHasNoJag() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter jagged = paint(kind, edged(TW, BarkShape.SHOUT, true, BarkEdge.plain(), 0), m);
            RasterPainter puffy = paint(kind, edged(TW, BarkShape.SHOUT, true, BarkEdge.puffy(), 0), null);
            int w = m[0].width();
            boolean notched = false;
            for (int x = 2; x < w - 2; x++) {
                notched |= !jagged.covered(x, 0);
                assertTrue(puffy.covered(x, 0), kind + ": a puffy shout's top row is whole, at " + x);
            }
            assertTrue(notched, kind + ": a plain shout keeps its jag");
            assertTrue(bare(kind, puffy, 0, 0) && bare(kind, puffy, w - 1, 0), kind.name());
            assertTrue(bare(kind, puffy, 1, 0) && bare(kind, puffy, 0, 1) && bare(kind, puffy, w - 2, 0)
                    && bare(kind, puffy, w - 1, 1), kind + " has stair corners");
        }
    }

    @Test
    void droopyLowersTheTail() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (BarkShape shape : BarkShape.values()) {
                BubbleMetrics[] plain = new BubbleMetrics[1];
                BubbleMetrics[] droopy = new BubbleMetrics[1];
                paint(kind, edged(TW, shape, true, BarkEdge.plain(), 0), plain);
                paint(kind, edged(TW, shape, true, BarkEdge.droopy(), 0), droopy);
                int w = plain[0].width();
                int sag = (int) Math.round(3 * Math.sin(Math.PI * (w / 2 + 0.5) / w));
                assertEquals(plain[0].tailTipY() + sag, droopy[0].tailTipY(), kind + " " + shape);
                assertEquals(plain[0].tailTipX(), droopy[0].tailTipX(), kind + " " + shape);
                assertEquals(plain[0].width(), droopy[0].width(), kind + " " + shape);
                assertEquals(plain[0].height(), droopy[0].height(), kind + " " + shape);
            }
        }
    }

    @Test
    void openingShrinksTheBox() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] full = new BubbleMetrics[1];
            BubbleMetrics[] open = new BubbleMetrics[1];
            paint(kind, box(BarkShape.SPEECH, true), full);
            paint(kind, opened(TW, BarkShape.SPEECH, true, BarkEdge.plain(), 0, 0.5f, 1f), open);
            assertEquals(Math.max(6, Math.round(full[0].width() * 0.5f)), open[0].width(), kind.name());
            assertEquals(full[0].height(), open[0].height(), kind.name());
            assertEquals(full[0].textX(), open[0].textX(), kind.name());
            assertEquals(full[0].textY(), open[0].textY(), kind.name());
            paint(kind, opened(TW, BarkShape.SPEECH, true, BarkEdge.plain(), 0, 1f, 0.5f), open);
            assertEquals(full[0].width(), open[0].width(), kind.name());
            assertEquals(Math.max(5, Math.round(full[0].height() * 0.5f)), open[0].height(), kind.name());
            paint(kind, opened(TW, BarkShape.SPEECH, true, BarkEdge.plain(), 0, 0f, 0f), open);
            assertEquals(6, open[0].width(), kind.name());
            assertEquals(5, open[0].height(), kind.name());
        }
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleMetrics[] m = new BubbleMetrics[1];
            RasterPainter p = paint(kind, new BubbleBox(TW, TH, BarkShape.SPEECH, true, OptionalInt.empty(), DARKNESS,
                    BarkEdge.plain(), 0, 1f, 1f, 0.5f, true, 0), m);
            int tip = m[0].tailTipY();
            assertEquals(m[0].height() + 3, tip, kind + ": a speech tail's four rows");
            boolean[] shown = new boolean[2];
            for (int y = p.top; y < p.top + p.height; y++) {
                for (int x = p.left; x < p.left + p.width; x++) {
                    if (!p.covered(x, y)) {
                        continue;
                    }
                    if (shadow(kind, p.at(x, y))) {
                        assertTrue(y >= tip && y <= tip + 2, kind + " shadow at " + x + "," + y);
                    } else {
                        assertTrue(y == tip - 1 || y == tip, kind + ": only the tail's lower half, not " + x + "," + y);
                        shown[y - tip + 1] = true;
                    }
                }
            }
            assertTrue(shown[0] && shown[1], kind.name());
        }
    }

    @Test
    void extremeEdgesPaintCleanly() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (BarkShape shape : BarkShape.values()) {
                for (boolean tail : new boolean[] {true, false}) {
                    for (int width : new int[] {1, TW, 420}) {
                        for (float[] open : new float[][] {{1f, 1f}, {0.2f, 0.3f}}) {
                            for (BarkEdge edge : new BarkEdge[] {BarkEdge.spiky().size(3), BarkEdge.puffy().size(4)}) {
                                assertPaintsCleanly(kind, opened(width, shape, tail, edge, 0, open[0], open[1]));
                            }
                            for (int frame = 0; frame <= 20; frame++) {
                                assertPaintsCleanly(kind, opened(width, shape, tail, BarkEdge.wobbly().amount(2), frame,
                                        open[0], open[1]));
                            }
                            for (int frame = 0; frame <= 40; frame++) {
                                assertPaintsCleanly(kind, opened(width, shape, tail, BarkEdge.droopy().sag(5), frame,
                                        open[0], open[1]));
                            }
                        }
                    }
                }
            }
        }
    }

    /** Paints without throwing, covers no pixel twice, and keeps a pointed tail hanging from the box. */
    private static void assertPaintsCleanly(BubbleStyleKind kind, BubbleBox box) {
        String what = kind + " " + box;
        BubbleMetrics[] m = new BubbleMetrics[1];
        RasterPainter p = paint(kind, box, m);
        assertEquals(1, p.max(), what);
        if (box.tail() && box.shape() != BarkShape.THOUGHT) {
            int cx = m[0].tailTipX();
            int top = m[0].tailTipY() - (box.shape() == BarkShape.WHISPER ? 2 : 3);
            for (int y = top - 1; y <= m[0].tailTipY(); y++) {
                assertTrue(!bare(kind, p, cx, y), what + ": the tail is attached at " + cx + "," + y);
            }
        }
    }
}
