package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Rect;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

class ReplyLayoutTest {
    /** How far past a box the coverage grids reach on every side. */
    private static final int MARGIN = 3;

    private static List<List<Integer>> rows(int[] widths) {
        return ReplyLayout.rows(widths, 140, 3).stream().map(row -> Arrays.stream(row).boxed().toList()).toList();
    }

    @Test
    void repliesShareARowWhileTheyFit() {
        assertEquals(List.of(List.of(0, 1, 2)), rows(new int[] {40, 60, 30}), "40 + 3 + 60 + 3 + 30 = 136 fits in 140");
        assertEquals(List.of(List.of(0), List.of(1, 2)), rows(new int[] {80, 70, 30}),
                "80 + 3 + 70 = 153 doesn't fit, so 70 starts a new row, and 30 joins it");
        assertEquals(List.of(), rows(new int[0]), "no replies make no rows");
    }

    @Test
    void aWideReplyTakesItsOwnRow() {
        assertEquals(List.of(List.of(0), List.of(1), List.of(2)), rows(new int[] {30, 150, 30}));
    }

    @Test
    void rowsAreCentredOnTheAnchor() {
        assertEquals(-(40 + 3 + 60) / 2f, ReplyLayout.rowLeft(new int[] {40, 60}, new int[] {0, 1}, 3), 1e-6f);
        assertEquals(-(70 + 3 + 30) / 2f, ReplyLayout.rowLeft(new int[] {80, 70, 30}, new int[] {1, 2}, 3), 1e-6f,
                "a later row counts only its own replies");
        assertEquals(-15f, ReplyLayout.rowLeft(new int[] {30}, new int[] {0}, 3), 1e-6f, "a row of one has no gap");
    }

    /**
     * The picked reply's shade is black at 0.3 over its box, the same in every style: it covers each pixel the style painted on
     * the box once, whatever the player's darkness, and nothing else, so a style's clear corners and its drop shadow, outside
     * the box, stay as they are.
     */
    @Test
    void aPickedRepliesShadeCoversItsBoxOnceInEveryStyle() {
        assertEquals(0x4D000000, ReplyLayout.PICKED_SHADE, "black at 0.3: 0.3 * 255 rounds to 0x4D");
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            for (float darkness : new float[] {0.35f, 1f}) {
                List<Rect> painted = new ArrayList<>();
                BubbleMetrics metrics = Styles.of(kind).paint(BubbleBox.of(30, 8, BarkShape.SPEECH, false, OptionalInt.empty(), darkness),
                        (x0, y0, x1, y1, argb) -> painted.add(new Rect(x0, y0, x1, y1, argb)));
                int width = metrics.width();
                int height = metrics.height();
                List<Rect> shade = ReplyLayout.shade(painted, width, height, ReplyLayout.PICKED_SHADE);
                assertTrue(shade.stream().allMatch(rect -> rect.argb() == ReplyLayout.PICKED_SHADE), kind + ": all in the shade's colour");
                int[][] paintedCount = cover(painted, width, height);
                int[][] shadeCount = cover(shade, width, height);
                int shaded = 0;
                for (int y = -MARGIN; y < height + MARGIN; y++) {
                    for (int x = -MARGIN; x < width + MARGIN; x++) {
                        boolean onBox = x >= 0 && y >= 0 && x < width && y < height && paintedCount[y + MARGIN][x + MARGIN] > 0;
                        assertEquals(onBox ? 1 : 0, shadeCount[y + MARGIN][x + MARGIN],
                                kind + " at darkness " + darkness + ": the shade covers " + x + "," + y + (onBox ? " once" : " not at all"));
                        shaded += onBox ? 1 : 0;
                    }
                }
                assertTrue(shaded > width * height / 2, kind + ": the shade covers the box: " + shaded + " pixels");
            }
        }
    }

    @Test
    void aReplyNotAimedAtIsAtHalfStrength() {
        assertEquals(0.5f, ReplyLayout.DIMMED);
        assertEquals(0.5f, ReplyLayout.strength(false, false, false));
    }

    @Test
    void theAimedAndThePickedAreWhole() {
        assertEquals(1f, ReplyLayout.strength(true, false, false));
        assertEquals(1f, ReplyLayout.strength(false, true, false));
    }

    /** The reply clicked stays whole while the server answers, though it isn't lit then: it never dims as it is picked. */
    @Test
    void theReplyWhosePickWasSentIsWholeWhileItWaits() {
        assertEquals(1f, ReplyLayout.strength(false, false, true));
    }

    /** At rest, a dimmed reply is drawn at 0.5, no fainter than a picture may be, and its pictures show. */
    @Test
    void aDimmedReplyAtRestKeepsItsPictures() {
        assertTrue(1f * ReplyLayout.strength(false, false, false) >= ItemPictures.MIN_ALPHA);
        float dimmed = ReplyLayout.strength(false, false, false);
        assertTrue(ItemPictures.shows(1f * dimmed, dimmed, 1f, 1f));
    }

    /**
     * The dimming never counts towards whether a picture shows: faded by the distance, a dimmed reply's picture shows and
     * hides just where an undimmed one's would.
     */
    @Test
    void aDimmedRepliesPictureFadesWithTheDistanceAsAnUndimmedOnes() {
        float dimmed = ReplyLayout.strength(false, false, false);
        assertTrue(ItemPictures.shows(0.6f * dimmed, dimmed, 1f, 1f), "shown at a distance fade of 0.6");
        assertTrue(ItemPictures.shows(0.6f, 1f, 1f, 1f), "as an undimmed one's");
        assertFalse(ItemPictures.shows(0.45f * dimmed, dimmed, 1f, 1f), "hidden under 0.5");
        assertFalse(ItemPictures.shows(0.45f, 1f, 1f, 1f), "as an undimmed one's");
    }

    /** How many of the rectangles cover each pixel of a box and {@link #MARGIN} around it, indexed from that corner. */
    private static int[][] cover(List<Rect> rects, int width, int height) {
        int[][] count = new int[height + 2 * MARGIN][width + 2 * MARGIN];
        for (Rect rect : rects) {
            for (int y = Math.max(rect.y0(), -MARGIN); y < Math.min(rect.y1(), height + MARGIN); y++) {
                for (int x = Math.max(rect.x0(), -MARGIN); x < Math.min(rect.x1(), width + MARGIN); x++) {
                    count[y + MARGIN][x + MARGIN]++;
                }
            }
        }
        return count;
    }
}
