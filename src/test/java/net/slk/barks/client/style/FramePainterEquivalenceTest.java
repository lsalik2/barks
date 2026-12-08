package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

/**
 * {@link FramePainter} paints exactly what {@link ReferenceFramePainter}, the painter it was made faster from, painted:
 * the same rectangles in the same order, and the same metrics, its text block placed as the reference placed a centred
 * style's, for every style's frame and tab and for frames at the rules' ends, on boxes of every shape and several
 * sizes, with and without a tail, under every edge (each at its largest too, the moving ones at many frames), opening,
 * showing only its tail, lit, tinted and carrying a tab. And the outline's border, which both painters band from, is
 * still every pixel that is outside the bubble or beside the outside, and its painted rows, which the painter keeps to,
 * run from the first row with anything painted to the last.
 */
class FramePainterEquivalenceTest {
    private static final int A = 0xFF0A0B0C;
    private static final int B1 = 0xF0E0E4F0;
    private static final int B2 = 0xF09CA6BC;
    private static final int C = 0xD90A0C12;
    private static final int F1 = 0x801A1E28;
    private static final int F2 = 0xDC0C0E14;
    private static final int S = 0x59000000;
    private static final int MAX = StackReach.MAX_EDGE;

    /** A rectangle as the painter receives it. */
    private record Rect(int x0, int y0, int x1, int y1, int argb) {
    }

    /** A frame to paint and its tab, named for a failure's message. */
    private record Look(String name, Frame frame, TabLook tab) {
    }

    /**
     * Every style's look, Default's at its darkness's ends and tinted, and frames at the rules' ends: only an outline, more
     * bands than a small box has room for, a tail of band 1, shadows up and to the left of the bubble as well as down and
     * to the right, and a tab of two bands.
     */
    private static List<Look> looks() {
        List<Look> looks = new ArrayList<>();
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            if (style instanceof FramedStyle framed) {
                looks.add(new Look(kind.name(), framed.frame(), framed.tab()));
            }
        }
        TabLook defaultTab = Styles.of(BubbleStyleKind.DEFAULT).tab();
        looks.add(new Look("DEFAULT 0.35", DefaultStyle.frame(0.35f, OptionalInt.empty()), defaultTab));
        looks.add(new Look("DEFAULT 0", DefaultStyle.frame(0f, OptionalInt.empty()), defaultTab));
        looks.add(new Look("DEFAULT 1", DefaultStyle.frame(1f, OptionalInt.empty()), defaultTab));
        looks.add(new Look("DEFAULT tinted", DefaultStyle.frame(0.6f, OptionalInt.of(0x3366CC)), defaultTab));
        Frame.Pad pad = new Frame.Pad(5, 4, 5, 4);
        List<Frame.Shadow> shadows = List.of(new Frame.Shadow(1, 1, S), new Frame.Shadow(-1, -2, 0x40102030),
                new Frame.Shadow(0, 3, 0x30405060), new Frame.Shadow(3, 0, 0x20708090), new Frame.Shadow(1, 1, 0x10FFFFFF));
        TabLook twoBands = new TabLook(new Frame(List.of(Frame.Band.of(A), Frame.Band.pair(B1, B2)), F2, F1, false,
                shadows, new Frame.Pad(3, 2, 3, 1)), 0xFFFFFFFF, 4, 5, true);
        looks.add(new Look("outline only", new Frame(List.of(Frame.Band.of(A)), F1, F2, false,
                List.of(new Frame.Shadow(1, 1, S)), pad), twoBands));
        looks.add(new Look("seven bands", new Frame(List.of(Frame.Band.of(A), Frame.Band.pair(B1, B2), Frame.Band.of(C),
                Frame.Band.pair(B2, B1), Frame.Band.pair(C, A), Frame.Band.of(B2), Frame.Band.pair(F1, F2)), F1, F2, true,
                shadows, new Frame.Pad(1, 0, 2, 1)), twoBands));
        looks.add(new Look("tail of band 1", new Frame(List.of(Frame.Band.of(A), Frame.Band.pair(B1, B2)), F2, F1, true,
                List.of(), pad), twoBands));
        looks.add(new Look("no padding", new Frame(List.of(Frame.Band.of(A), Frame.Band.pair(B1, B2), Frame.Band.of(C)),
                F1, F2, false, shadows, new Frame.Pad(0, 0, 0, 0)), null));
        return looks;
    }

    /** Every edge, each at its largest and past it too, the moving ones at many frames, each with that frame. */
    private static List<Object[]> edges() {
        List<Object[]> edges = new ArrayList<>();
        edges.add(new Object[] {BarkEdge.plain(), 0});
        for (int size : new int[] {1, 3, MAX, MAX + 4}) {
            edges.add(new Object[] {BarkEdge.spiky().size(size), 0});
            edges.add(new Object[] {BarkEdge.spiky().size(size).gap(2).flicker(true), 4});
            edges.add(new Object[] {BarkEdge.puffy().size(size), 0});
            edges.add(new Object[] {BarkEdge.droopy().sag(size), 0});
            for (int frame : new int[] {0, 9, 20, 30, 35, 39}) {
                edges.add(new Object[] {BarkEdge.droopy().sag(size).drip(true), frame});
            }
        }
        edges.add(new Object[] {BarkEdge.spiky().size(2).gap(9), 0});
        edges.add(new Object[] {BarkEdge.droopy().sag(0).drip(true), 13});
        for (int amount : new int[] {0, 1, 2, MAX, MAX + 4}) {
            for (int frame : new int[] {0, 3, 7, 13, 21}) {
                edges.add(new Object[] {BarkEdge.wobbly().amount(amount).speed(0.5f), frame});
            }
        }
        return edges;
    }

    /** The text sizes painted: none, a letter, a short line, the Motion check's crowd's line, and three rows. */
    private static final int[][] SIZES = {{0, 0}, {1, 8}, {20, 8}, {118, 8}, {60, 26}};

    @Test
    void everyEdgeOnEveryShapeAndSizePaintsAsBefore() {
        int painted = 0;
        for (Look look : looks()) {
            for (Object[] edge : edges()) {
                for (BarkShape shape : BarkShape.values()) {
                    for (boolean tail : new boolean[] {true, false}) {
                        for (int[] size : SIZES) {
                            same(look, new BubbleBox(size[0], size[1], shape, tail, OptionalInt.empty(), 0.35f,
                                    (BarkEdge) edge[0], (int) edge[1], 1f, 1f, 1f, false, 0));
                            painted++;
                        }
                    }
                }
            }
        }
        assertTrue(painted > 10_000, "painted " + painted);
    }

    @Test
    void openingTailOnlyLitTintedAndTabbedBoxesPaintAsBefore() {
        List<Object[]> edges = List.of(new Object[] {BarkEdge.plain(), 0}, new Object[] {BarkEdge.spiky().size(MAX), 0},
                new Object[] {BarkEdge.wobbly().amount(2).speed(0.5f), 7},
                new Object[] {BarkEdge.droopy().sag(MAX).drip(true), 35}, new Object[] {BarkEdge.puffy().size(3), 0});
        float[][] opens = {{1f, 1f}, {0.3f, 1f}, {1f, 0.5f}, {0.05f, 0.05f}, {1.1f, 1.2f}};
        for (Look look : looks()) {
            for (Object[] edge : edges) {
                for (BarkShape shape : BarkShape.values()) {
                    for (boolean tail : new boolean[] {true, false}) {
                        for (float[] open : opens) {
                            same(look, new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f, (BarkEdge) edge[0],
                                    (int) edge[1], open[0], open[1], 1f, false, 0));
                        }
                        for (float reveal : new float[] {0f, 0.4f, 1f}) {
                            same(look, new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f, (BarkEdge) edge[0],
                                    (int) edge[1], 0.2f, 0.2f, reveal, true, 0));
                        }
                        BubbleBox box = new BubbleBox(20, 8, shape, tail, OptionalInt.of(0x3366CC), 0.8f,
                                (BarkEdge) edge[0], (int) edge[1], 1f, 1f, 1f, false, 0);
                        same(look, box);
                        same(look, box.withLit(true));
                        for (int tabWidth : new int[] {1, 30, 90}) {
                            for (float widen : new float[] {0f, 0.5f, 1f}) {
                                same(look, box.withTab(tabWidth).widened(widen));
                                same(look, box.withTab(tabWidth).widened(widen).withLit(true));
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Each moving edge painted at every tick of two of its cycles, from the tick itself and from the frame its box keeps
     * ({@link BubbleBox#edgeFrame}), makes the same rectangles in every look, so the look painted in the first cycle is the
     * look of every cycle after. And the frame takes only as many values as the edge has pictures: 2 for a crackling spiky
     * edge, 16 for a drip, and a wobbly edge's cycle in ticks when that is whole. A wobbly edge whose cycle isn't whole
     * ticks keeps the tick.
     */
    @Test
    void aMovingEdgePaintsTheSameFromItsFrameAsFromTheTick() {
        record Moving(BarkEdge edge, int cycle, int pictures) {
        }
        List<Moving> moving = List.of(
                new Moving(BarkEdge.spiky(), 8, 2),
                new Moving(BarkEdge.spiky().size(MAX).gap(2), 8, 2),
                new Moving(BarkEdge.droopy(), 40, 16),
                new Moving(BarkEdge.droopy().sag(MAX), 40, 16),
                new Moving(BarkEdge.wobbly(), 20, 20),
                new Moving(BarkEdge.wobbly().speed(0.5f), 40, 40),
                new Moving(BarkEdge.wobbly().amount(2).speed(2f), 10, 10),
                new Moving(BarkEdge.wobbly().amount(MAX).speed(0.25f), 80, 80),
                new Moving(BarkEdge.wobbly().amount(2).speed(0.2f), 100, 100),
                new Moving(BarkEdge.wobbly().amount(2).speed(2.5f), 8, 8));
        int painted = 0;
        for (Moving edge : moving) {
            Set<Integer> frames = new TreeSet<>();
            for (int t = 0; t < 2 * edge.cycle(); t++) {
                int frame = BubbleBox.edgeFrame(edge.edge(), null, t + 0.25f, false);
                frames.add(frame);
                for (Look look : looks()) {
                    for (BarkShape shape : BarkShape.values()) {
                        for (boolean tail : new boolean[] {true, false}) {
                            List<Rect> fromTick = rects(look, new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f,
                                    edge.edge(), t, 1f, 1f, 1f, false, 0));
                            List<Rect> fromFrame = rects(look, new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f,
                                    edge.edge(), frame, 1f, 1f, 1f, false, 0));
                            assertEquals(fromTick, fromFrame, look.name() + ": " + edge.edge() + " at tick " + t
                                    + " painted from frame " + frame + ", " + shape + (tail ? " with a tail" : ""));
                            painted++;
                        }
                    }
                }
            }
            assertEquals(edge.pictures(), frames.size(), edge.edge() + " takes the frames " + frames);
        }
        assertTrue(painted > 20_000, "painted " + painted);
        // a cycle of 20 / 0.3 = 66.7 ticks, or 20 / 3 = 6.7, isn't whole: the frame is the tick
        for (float speed : new float[] {0.3f, 3f}) {
            for (int t = 0; t < 200; t++) {
                assertEquals(t, BubbleBox.edgeFrame(BarkEdge.wobbly().speed(speed), null, t + 0.5f, false));
            }
        }
        // under reduced motion, and for an edge that holds still, it is 0
        for (BarkEdge still : List.of(BarkEdge.plain(), BarkEdge.puffy(), BarkEdge.spiky().flicker(false),
                BarkEdge.droopy().drip(false))) {
            assertEquals(0, BubbleBox.edgeFrame(still, null, 37.5f, false), still.toString());
        }
        assertEquals(0, BubbleBox.edgeFrame(BarkEdge.wobbly(), null, 37.5f, true));
    }

    /** The rectangles {@link FramePainter} paints {@code box} in {@code look} with. */
    private static List<Rect> rects(Look look, BubbleBox box) {
        List<Rect> rects = new ArrayList<>();
        FramePainter.paint(look.frame(), look.tab(), box,
                (x0, y0, x1, y1, argb) -> rects.add(new Rect(x0, y0, x1, y1, argb)));
        return rects;
    }

    @Test
    void theBorderIsEveryPixelOutsideOrBesideTheOutsideAndThePaintedRowsHoldTheBubble() {
        int checked = 0;
        for (Object[] edge : edges()) {
            for (BarkShape shape : BarkShape.values()) {
                for (boolean tail : new boolean[] {true, false}) {
                    for (int cut = 0; cut <= 2; cut++) {
                        BubbleBox box = new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f, (BarkEdge) edge[0],
                                (int) edge[1], 1f, 1f, 1f, false, 0);
                        Silhouette.Outline o = Silhouette.outline(6 + 10 + 20, 6 + 8 + 8, box, cut, cut == 2);
                        // the painted rows run from the first with anything painted to the last
                        int first = Integer.MAX_VALUE;
                        int last = Integer.MIN_VALUE;
                        for (int y = o.top; y < o.bottom(); y++) {
                            for (int x = o.left; x < o.right(); x++) {
                                if (o.get(x, y)) {
                                    first = Math.min(first, y - o.top);
                                    last = Math.max(last, y - o.top);
                                }
                            }
                        }
                        assertEquals(first, o.paintedFrom(), box + " cut " + cut);
                        assertEquals(last + 1, o.paintedTo(), box + " cut " + cut);
                        for (int y = o.top - 1; y <= o.bottom(); y++) {
                            for (int x = o.left - 1; x <= o.right(); x++) {
                                boolean outside = !o.get(x, y) || !o.get(x - 1, y) || !o.get(x + 1, y) || !o.get(x, y - 1)
                                        || !o.get(x, y + 1);
                                assertEquals(outside, o.border(x, y), box + " cut " + cut + " at " + x + "," + y);
                                checked++;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(checked > 1_000_000, "checked " + checked);
    }

    /**
     * Paints {@code box} in {@code look} with both painters, and checks they made the same rectangles and metrics. The
     * reference paints every look as it painted a centred one: the painter now puts every style's text block in the
     * middle of a box widened for its tab, as the reference did only for a style that centres its rows.
     */
    private static void same(Look look, BubbleBox box) {
        List<Rect> before = new ArrayList<>();
        BubbleMetrics was = ReferenceFramePainter.paint(look.frame(), look.tab(), box, true,
                (x0, y0, x1, y1, argb) -> before.add(new Rect(x0, y0, x1, y1, argb)));
        List<Rect> now = new ArrayList<>();
        BubbleMetrics is = FramePainter.paint(look.frame(), look.tab(), box,
                (x0, y0, x1, y1, argb) -> now.add(new Rect(x0, y0, x1, y1, argb)));
        assertEquals(was, is, look.name() + ": " + box);
        assertEquals(before, now, look.name() + ": " + box);
    }
}
