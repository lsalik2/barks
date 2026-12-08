package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.client.style.BubbleStylesTest.RasterPainter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FramePainterTest {
    /** The outline, band 0. */
    private static final int A = 0xFF0A0B0C;
    /** Band 1's lit and shaded colours. */
    private static final int B1 = 0xF0E0E4F0;
    private static final int B2 = 0xF09CA6BC;
    /** Band 2. */
    private static final int C = 0xD90A0C12;
    /** The fill at the top and the bottom of the box. */
    private static final int F1 = 0x801A1E28;
    private static final int F2 = 0xDC0C0E14;
    /** The shadow. */
    private static final int S = 0x59000000;
    private static final Frame F = new Frame(List.of(Frame.Band.of(A), Frame.Band.pair(B1, B2), Frame.Band.of(C)),
            F1, F2, false, List.of(new Frame.Shadow(1, 1, S)), new Frame.Pad(5, 4, 5, 4));
    /** The tab's fill and its name's colour. */
    private static final int P = 0xF8E2E7F2;
    private static final int NAME = 0xFF1E222C;
    /** A tab of one band, the outline, round a fill of one colour, with the shadow's colour: 6 in, 3 over the box. */
    private static final TabLook T = new TabLook(new Frame(List.of(Frame.Band.of(A)), P, P, false,
            List.of(new Frame.Shadow(1, 1, S)), new Frame.Pad(3, 2, 3, 1)), NAME, 6, 3, false);
    /** How far the test grid reaches left of and above the box: far enough for an edge at its largest. */
    private static final int MARGIN = 32;
    private static final int GRID = 160;

    private RasterPainter painter;

    @BeforeEach
    void paintTheTestFrame() {
        paint(F, box(20, 8));
    }

    private static BubbleBox box(int textWidth, int textHeight) {
        return BubbleBox.of(textWidth, textHeight, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
    }

    /** A fully open 20 by 8 box with a tail and {@code edge} at {@code frame}. */
    private static BubbleBox edged(BarkShape shape, BarkEdge edge, int frame) {
        return new BubbleBox(20, 8, shape, true, OptionalInt.empty(), 0.35f, edge, frame, 1f, 1f, 1f, false, 0);
    }

    /** A 20 by 8 box with a tail, {@code widthOpen} and {@code heightOpen} of the way open. */
    private static BubbleBox opened(float widthOpen, float heightOpen) {
        return new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, widthOpen,
                heightOpen, 1f, false, 0);
    }

    /** A 20 by 8 box of which only the tail shows. */
    private static BubbleBox tailOnly() {
        return new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 1f, 1f, 1f,
                true, 0);
    }

    /**
     * Every shape with a spiky and a puffy edge of {@code size}, a wobbly one of {@code amount} and a dripping droopy one
     * sagging {@code size}, the moving ones at many frames.
     */
    private static List<BubbleBox> edgedBoxes(int size, int amount) {
        List<BubbleBox> boxes = new ArrayList<>();
        for (BarkShape shape : BarkShape.values()) {
            boxes.add(edged(shape, BarkEdge.spiky().size(size), 0));
            boxes.add(edged(shape, BarkEdge.spiky().size(size), 4)); // the flicker's other place
            boxes.add(edged(shape, BarkEdge.puffy().size(size), 0));
            for (int frame = 0; frame <= 20; frame++) {
                boxes.add(edged(shape, BarkEdge.wobbly().amount(amount), frame));
            }
            for (int frame = 0; frame <= 40; frame++) {
                boxes.add(edged(shape, BarkEdge.droopy().sag(size).drip(true), frame));
            }
        }
        return boxes;
    }

    private static Frame withTailBand(Frame frame) {
        return new Frame(frame.bands(), frame.fillTop(), frame.fillBottom(), true, frame.shadows(), frame.pad());
    }

    private static Frame withShadows(Frame frame, Frame.Shadow... shadows) {
        return new Frame(frame.bands(), frame.fillTop(), frame.fillBottom(), frame.tailBand(), List.of(shadows),
                frame.pad());
    }

    /** Paints {@code frame} around {@code box} on a fresh grid that reaches {@link #MARGIN} left of and above the box. */
    private BubbleMetrics paint(Frame frame, BubbleBox box) {
        return paintWithTab(frame, null, box);
    }

    /** Paints {@code frame} and {@code tab} around {@code box}, as {@link #paint} does. */
    private BubbleMetrics paintWithTab(Frame frame, TabLook tab, BubbleBox box) {
        painter = new RasterPainter(-MARGIN, -MARGIN, GRID, GRID);
        return FramePainter.paint(frame, tab, box, painter);
    }

    /** A rectangle as the painter receives it. */
    private record Rect(int x0, int y0, int x1, int y1, int argb) {
    }

    /** The rectangles {@code frame} and {@code tab} are painted as around {@code box}, in order. */
    private static List<Rect> rects(Frame frame, TabLook tab, BubbleBox box) {
        List<Rect> rects = new ArrayList<>();
        FramePainter.paint(frame, tab, box, (x0, y0, x1, y1, argb) -> rects.add(new Rect(x0, y0, x1, y1, argb)));
        return rects;
    }

    /** The colour last painted at {@code (x, y)}, in box coordinates, or 0 if nothing was. */
    private int at(int x, int y) {
        return painter.at(x, y);
    }

    @Test
    void sizeIsBandsAndPaddingAroundTheText() {
        BubbleMetrics m = paint(F, box(20, 8));
        assertEquals(36, m.width()); // 3 + 5 + 20 + 5 + 3
        assertEquals(22, m.height()); // 3 + 4 + 8 + 4 + 3
        assertEquals(8, m.textX());
        assertEquals(7, m.textY());
        assertEquals(18, m.tailTipX());
        assertEquals(25, m.tailTipY()); // a speech tail's four rows below the box
    }

    @Test
    void bandsRunFromTheOutlineIn() {
        // top, left lit; bottom, right shaded; x = 8 keeps clear of the tail's mouth
        assertEquals(A, at(18, 0));
        assertEquals(B1, at(18, 1));
        assertEquals(C, at(18, 2));
        assertEquals(B1, at(1, 11));
        assertEquals(B2, at(34, 11));
        assertEquals(B2, at(8, 20));
        assertEquals(A, at(8, 21));
        assertEquals(Frame.mix(F1, F2, 3f / 21), at(18, 3));
    }

    @Test
    void aLitBoxHasAGoldBandInsideItsOutline() {
        assertEquals(0xFFFFD65A, Frame.AIMED_GOLD.lit(), "(255, 214, 90) whole");
        assertEquals(0xFFD6A028, Frame.AIMED_GOLD.shaded(), "(214, 160, 40) whole");
        // a reply's box: no tail
        BubbleBox reply = BubbleBox.of(20, 8, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f);
        BubbleMetrics unlit = paint(F, reply);
        BubbleMetrics lit = paint(F, reply.withLit(true));
        assertEquals(unlit, lit, "a lit box is as big as an unlit one, its text in the same place");
        assertEquals(A, at(18, 0)); // the outline stays
        assertEquals(Frame.AIMED_GOLD.lit(), at(18, 1));
        assertEquals(Frame.AIMED_GOLD.lit(), at(1, 11));
        assertEquals(Frame.AIMED_GOLD.shaded(), at(34, 11));
        assertEquals(Frame.AIMED_GOLD.shaded(), at(18, 20));
        assertEquals(A, at(18, 21));
        // band 2, the fill and the shadow are as before
        assertEquals(C, at(18, 2));
        assertEquals(Frame.mix(F1, F2, 3f / 21), at(18, 3));
        assertEquals(S, at(36, 10));
        assertEquals(1, painter.max());
    }

    @Test
    void aBoxStaysLitWithItsTabAndItsWidening() {
        assertFalse(box(20, 8).lit(), "a box is unlit unless told");
        BubbleBox lit = box(20, 8).withLit(true);
        assertTrue(lit.lit());
        assertTrue(lit.withTab(30).lit());
        assertTrue(lit.widened(0.5f).lit());
        assertFalse(lit.withLit(false).lit());
        assertEquals(box(20, 8), lit.withLit(false));
    }

    @Test
    void aTieBetweenSidesGoesUpThenLeftThenDownThenRight() {
        // Each of these is two steps from two sides, so in band 2: one colour in the test frame, a pair below. (2, 2) is
        // nearest the top and the left, (33, 2) the top and the right, (2, 19) the left and the bottom: lit. (33, 19)
        // is nearest the bottom and the right: shaded.
        assertEquals(C, at(2, 2));
        assertEquals(C, at(33, 19));
        Frame paired = new Frame(List.of(Frame.Band.of(A), Frame.Band.of(C), Frame.Band.pair(B1, B2)), F1, F2, false,
                List.of(), new Frame.Pad(5, 4, 5, 4));
        paint(paired, box(20, 8));
        assertEquals(B1, at(2, 2));
        assertEquals(B1, at(33, 2));
        assertEquals(B1, at(2, 19));
        assertEquals(B2, at(33, 19));
    }

    @Test
    void theFillRunsFromTopToBottom() {
        assertEquals(Frame.mix(F1, F2, 18f / 21), at(8, 18));
        assertEquals(Frame.mix(F1, F2, 11f / 21), at(18, 11));
    }

    @Test
    void theTailIsOutlinedAndHoldsTheFillOrBandOne() {
        assertEquals(A, at(15, 22)); // the tail's top row's left end
        assertEquals(A, at(21, 22)); // and its right end
        assertEquals(A, at(18, 25)); // its tip
        assertEquals(F2, at(18, 22)); // inside it, past the box's last row, the fill's bottom colour (t clamps to 1)
        assertEquals(F2, at(18, 23));
        paint(withTailBand(F), box(20, 8));
        assertEquals(B1, at(18, 22));
        assertEquals(B1, at(18, 23));
        assertEquals(A, at(15, 22));
        assertEquals(A, at(18, 25));
        assertEquals(B2, at(8, 20)); // the body is as before
    }

    @Test
    void theShadowFallsOnlyWhereTheBubbleIsNot() {
        assertEquals(S, at(36, 10));
        assertEquals(A, at(35, 10)); // the bubble keeps its own pixel
        assertEquals(S, at(19, 26)); // under the tail's tip
        assertEquals(0, at(36, 1)); // beside the cut corner, nothing of the bubble is up and to the left
        assertEquals(1, painter.max());
    }

    @Test
    void theFirstShadowListedWins() {
        int s2 = 0x40000000;
        paint(withShadows(F, new Frame.Shadow(1, 1, S), new Frame.Shadow(2, 2, s2)), box(20, 8));
        assertEquals(S, at(36, 10)); // under both: the first
        assertEquals(s2, at(37, 10)); // under the second alone, which the canvas grows to hold
        assertEquals(1, painter.max());
    }

    @Test
    void onlyTheTailWhileOnlyTheTailShows() {
        paint(F, tailOnly());
        for (int y = -MARGIN; y < GRID - MARGIN; y++) {
            for (int x = -MARGIN; x < GRID - MARGIN; x++) {
                assertTrue(!painter.covered(x, y) || y >= 22, "only the tail and its shadow, not " + x + "," + y);
            }
        }
        assertEquals(A, at(18, 25));
    }

    @Test
    void aTintReplacesTheFillsColourAndKeepsItsOpacity() {
        paint(F, BubbleBox.of(20, 8, BarkShape.SPEECH, true, OptionalInt.of(0x3366CC), 0.35f));
        assertEquals((Frame.mix(F1, F2, 11f / 21) & 0xFF000000) | 0x3366CC, at(18, 11));
        assertEquals((Frame.mix(F1, F2, 3f / 21) & 0xFF000000) | 0x3366CC, at(18, 3));
        assertEquals((F2 & 0xFF000000) | 0x3366CC, at(18, 23)); // the tail's fill too
        assertEquals(A, at(18, 0));
        assertEquals(B1, at(18, 1));
        assertEquals(C, at(18, 2));
        assertEquals(B2, at(34, 11));
        assertEquals(A, at(18, 25));
        assertEquals(S, at(36, 10));
    }

    @Test
    void everyPixelBesideTheOutsideIsTheOutline() {
        for (BubbleBox box : edgedBoxes(3, 2)) {
            paint(F, box);
            for (int y = -MARGIN; y < GRID - MARGIN; y++) {
                for (int x = -MARGIN; x < GRID - MARGIN; x++) {
                    int c = at(x, y);
                    if (!painter.covered(x, y) || c == S) {
                        continue;
                    }
                    boolean besideTheOutside = outside(x - 1, y) || outside(x + 1, y) || outside(x, y - 1)
                            || outside(x, y + 1);
                    assertTrue(!besideTheOutside || c == A, box + " at " + x + "," + y);
                }
            }
        }
    }

    /** Whether nothing of the bubble is at the pixel: nothing is painted there, or only the shadow. */
    private boolean outside(int x, int y) {
        return !painter.covered(x, y) || at(x, y) == S;
    }

    @Test
    void noEdgePaintsAPixelTwice() {
        for (BubbleBox box : edgedBoxes(StackReach.MAX_EDGE, StackReach.MAX_EDGE)) {
            paint(F, box);
            assertEquals(1, painter.max(), box.toString());
            // the tab over an edge that reaches above the box takes its pixels
            BubbleMetrics m = paintWithTab(F, T, box.withTab(30));
            assertNotEquals(0, m.top(), box.toString());
            assertEquals(1, painter.max(), box + " with its tab");
        }
    }

    @Test
    void aCustomEdgePaintsNoPixelTwice() {
        // edges at the largest reach that fill their whole room, carve all of the box but a row, and scatter pixels in and
        // out of it
        int max = StackReach.MAX_EDGE;
        List<CustomEdge> edges = List.of(
                CustomEdgeTest.edge("frame_flood", max, outline -> {
                    for (int y = -outline.reach(); y < outline.height() + outline.reach(); y++) {
                        for (int x = -outline.reach(); x < outline.width() + outline.reach(); x++) {
                            outline.fill(x, y);
                        }
                    }
                }),
                CustomEdgeTest.edge("frame_carve", max, outline -> {
                    for (int y = 0; y < outline.height(); y++) {
                        for (int x = 0; x < outline.width(); x++) {
                            if (y != outline.height() / 2) {
                                outline.clear(x, y);
                            }
                        }
                    }
                }),
                CustomEdgeTest.edge("frame_scatter", max, outline -> {
                    for (int y = -outline.reach(); y < outline.height() + outline.reach(); y++) {
                        for (int x = -outline.reach(); x < outline.width() + outline.reach(); x++) {
                            if ((x * 7 + y * 3) % 5 == 0) {
                                outline.fill(x, y);
                            } else if ((x + y) % 3 == 0) {
                                outline.clear(x, y);
                            }
                        }
                    }
                }));
        for (CustomEdge edge : edges) {
            for (BarkShape shape : BarkShape.values()) {
                for (BubbleBox box : List.of(edged(shape, BarkEdge.plain(), 0).withCustomEdge(edge),
                        BubbleBox.of(20, 8, shape, false, OptionalInt.empty(), 0.35f).withCustomEdge(edge))) {
                    paint(F, box);
                    assertEquals(1, painter.max(), edge.id() + " " + box);
                    assertEquals(edge == edges.getFirst(), painter.covered(-max, 3), edge.id() + " paints its room");
                    // the tab over an edge that reaches above the box takes its pixels
                    paintWithTab(F, T, box.withTab(30));
                    assertEquals(1, painter.max(), edge.id() + " " + box + " with its tab");
                }
            }
        }
    }

    @Test
    void theTabSitsOverTheTopLeftCorner() {
        BubbleMetrics m = paintWithTab(F, T, box(20, 8).withTab(30));
        int tabW = 2 + 3 + 30 + 3;
        int tabH = 2 + 2 + 8 + 1;
        assertEquals(3 - tabH, m.top());
        assertEquals(6 + 1 + 3, m.tabX());
        assertEquals(3 - tabH + 1 + 2, m.tabY());
        assertEquals(A, at(6 + tabW / 2, 3 - tabH)); // its outline's top row
        assertEquals(P, at(6 + tabW / 2, 3 - tabH + 1));
        // its left edge 6 in from the box's, and its bottom row the third of the box, in place of the box's band 2
        assertEquals(A, at(6, 3 - tabH + 2));
        assertFalse(painter.covered(5, 3 - tabH + 2));
        assertEquals(A, at(6 + tabW - 1, 3 - tabH + 2));
        assertEquals(A, at(6 + tabW / 2, 2));
        assertEquals(P, at(6 + tabW / 2, 1));
        // its stair corners
        assertFalse(painter.covered(6, 3 - tabH));
        assertFalse(painter.covered(7, 3 - tabH));
        assertFalse(painter.covered(6, 3 - tabH + 1));
        assertEquals(A, at(7, 3 - tabH + 1));
        assertEquals(1, painter.max());
    }

    @Test
    void aBoxIsAtLeastAsWideAsItsTabAndInsets() {
        int tabW = 2 + 3 + 60 + 3;
        BubbleMetrics plain = paint(F, box(4, 8));
        assertEquals(20, plain.width()); // 3 + 5 + 4 + 5 + 3
        BubbleMetrics widened = paintWithTab(F, T, box(4, 8).withTab(60));
        assertEquals(tabW + 12, widened.width());
        assertEquals(8 + (tabW + 12 - 20) / 2, widened.textX(), "the text block stays in the middle");
        assertEquals(widened.width() / 2, widened.tailTipX());
        assertEquals(plain.height(), widened.height());
        assertEquals(plain.textY(), widened.textY());
        // a box opens to its widened width
        assertEquals(Math.round((tabW + 12) * 0.5f), paintWithTab(F, T, new BubbleBox(4, 8, BarkShape.SPEECH, true,
                OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 0.5f, 1f, 1f, false, 60)).width());
        // a box wide enough already keeps its width
        BubbleMetrics wide = paint(F, box(100, 8));
        BubbleMetrics tabbed = paintWithTab(F, T, box(100, 8).withTab(30));
        assertEquals(wide.width(), tabbed.width());
        assertEquals(wide.textX(), tabbed.textX());
    }

    @Test
    void aBoxWidensForItsTabAsFarAsItHasEasedWhileTheTabIsWholeFromTheStart() {
        int tabW = 2 + 3 + 60 + 3;
        int tabH = 2 + 2 + 8 + 1;
        // Its first frame with the tab: the box is its own 20 wide, and the tab is all there, overhanging it, its name too.
        BubbleMetrics first = paintWithTab(F, T, box(4, 8).withTab(60).widened(0f));
        assertEquals(20, first.width());
        assertEquals(8, first.textX());
        assertEquals(3 - tabH, first.top());
        assertEquals(6 + 1 + 3, first.tabX());
        assertEquals(A, at(6 + tabW - 1, 3 - tabH + 2)); // the tab's right edge, well past the box's
        // halfway, and at the end, where it holds the tab with its inset either side
        BubbleMetrics half = paintWithTab(F, T, box(4, 8).withTab(60).widened(0.5f));
        assertEquals(20 + Math.round(0.5f * (tabW + 12 - 20)), half.width());
        assertEquals(8 + (half.width() - 20) / 2, half.textX(), "the text block stays in the middle");
        assertEquals(tabW + 12, paintWithTab(F, T, box(4, 8).withTab(60).widened(1f)).width());
        assertEquals(tabW + 12, paintWithTab(F, T, box(4, 8).withTab(60)).width(), "a box widens in full unless told");
    }

    @Test
    void theTabsShadowIsBlendedOverTheBox() {
        paintWithTab(F, T, box(20, 8).withTab(30));
        int right = 6 + 2 + 3 + 30 + 3; // the column just right of the tab
        assertEquals(Frame.over(A, S), at(right, 0));
        assertEquals(Frame.over(B1, S), at(right, 1));
        assertEquals(Frame.over(Frame.mix(F1, F2, 3f / 21), S), at(6 + 19, 3)); // under its bottom row, over the fill
        assertEquals(S, at(right, -3)); // over nothing, its own colour
        assertEquals(1, painter.max());
    }

    @Test
    void noTabWhileTheBoxOpensOrOnlyTheTailShows() {
        for (BubbleBox box : new BubbleBox[] {opened(0.5f, 1f), opened(1f, 0.5f), tailOnly()}) {
            BubbleMetrics m = paintWithTab(F, T, box.withTab(30));
            assertEquals(0, m.top(), box.toString());
            assertEquals(0, m.tabX(), box.toString());
            assertEquals(0, m.tabY(), box.toString());
            for (int y = -MARGIN; y < 0; y++) {
                for (int x = -MARGIN; x < GRID - MARGIN; x++) {
                    assertTrue(!painter.covered(x, y), box + ": nothing above the box at " + x + "," + y);
                }
            }
        }
        // a box past its full size, as it overshoots on arriving, is fully open
        assertEquals(3 - 13, paintWithTab(F, T, opened(1.1f, 1f).withTab(30)).top());
    }

    @Test
    void noTabForAWidthOfNothing() {
        assertEquals(rects(F, null, box(20, 8)), rects(F, T, box(20, 8)));
        assertEquals(rects(F, null, box(20, 8)), rects(F, T, box(20, 8).withTab(0)));
        BubbleMetrics m = paintWithTab(F, T, box(20, 8).withTab(0));
        assertEquals(paint(F, box(20, 8)), m);
        assertEquals(0, m.top());
    }

    @Test
    void aTintLeavesTheTabAlone() {
        paintWithTab(F, T, BubbleBox.of(20, 8, BarkShape.SPEECH, true, OptionalInt.of(0x3366CC), 0.35f).withTab(30));
        assertEquals(P, at(6 + 19, 3 - 13 + 1));
        assertEquals(P, at(6 + 19, 1));
        assertEquals((Frame.mix(F1, F2, 11f / 21) & 0xFF000000) | 0x3366CC, at(18, 11));
    }

    @Test
    void aFrameHasAnOutlineAndABandOneForItsTail() {
        Frame.Pad pad = new Frame.Pad(5, 4, 5, 4);
        assertThrows(IllegalArgumentException.class, () -> new Frame(List.of(), F1, F2, false, List.of(), pad));
        assertThrows(IllegalArgumentException.class, () -> new Frame(List.of(Frame.Band.of(A)), F1, F2, true, List.of(),
                pad));
    }

    @Test
    void rgbaTakesAnOpacityFromZeroToOne() {
        assertEquals(0xFFE8BE5A, Frame.rgba(232, 190, 90, 1));
        assertEquals(0x59000000, Frame.rgba(0, 0, 0, 0.35));
        assertEquals(0xD9000000, Frame.rgba(0, 0, 0, 0.85));
        assertEquals(0x00FFFFFF, Frame.rgba(255, 255, 255, 0));
    }

    @Test
    void mixBlendsEveryChannelAlphaIncluded() {
        assertEquals(0x80102030, Frame.mix(0x80102030, 0xC0405060, 0f));
        assertEquals(0xC0405060, Frame.mix(0x80102030, 0xC0405060, 1f));
        assertEquals(0xA0283848, Frame.mix(0x80102030, 0xC0405060, 0.5f));
        assertEquals(0x01010101, Frame.mix(0, 0x01010101, 0.5f)); // halves round up
    }

    @Test
    void overIsTheDefaultStylesBlend() {
        int rim = Frame.over(0x59000000, 0x21FFFFFF);
        assertEquals(0x6E4C4C4C, rim);
        assertEquals(0x8B8E8E8E, Frame.over(rim, 0x33FFFFFF));
        assertEquals(0xA1222222, Frame.over(rim, 0x59000000));
        assertEquals(0, Frame.over(0, 0));
    }
}
