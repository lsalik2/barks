package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import org.junit.jupiter.api.Test;

class ScreenLayoutTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 200;
    private static final int GAP = 2;
    /** The newest box, then an older one above it. */
    private static final int[] WIDTHS = {40, 30};
    private static final int[] HEIGHTS = {20, 10};

    @Test
    void theNewestBoxCentresOnTheSpot() {
        int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0.5f, new int[] {40}, new int[] {20}, GAP);
        assertEquals(1, placed.length);
        assertArrayEquals(new int[] {180, 90}, placed[0]);
    }

    @Test
    void olderBoxesStackUpward() {
        int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0.5f, WIDTHS, HEIGHTS, GAP);
        assertEquals(2, placed.length);
        assertArrayEquals(new int[] {180, 90}, placed[0]);
        assertEquals(placed[0][1] - GAP, placed[1][1] + HEIGHTS[1], "the older box's bottom is the gap above the newest's top");
        assertEquals(placed[0][0] + WIDTHS[0] / 2, placed[1][0] + WIDTHS[1] / 2, "both are centred on the same x");
    }

    @Test
    void aSpotAtACornerKeepsTheBubbleOnScreen() {
        for (float corner : new float[] {0f, 1f}) {
            int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, corner, corner, WIDTHS, HEIGHTS, GAP);
            for (int i = 0; i < placed.length; i++) {
                int[] at = placed[i];
                assertTrue(at[0] >= 0 && at[0] + WIDTHS[i] <= WIDTH && at[1] >= 0 && at[1] + HEIGHTS[i] <= HEIGHT,
                        "box " + i + " at the corner (" + corner + ", " + corner + ") lies inside the screen: "
                                + at[0] + ", " + at[1]);
            }
            // Shifted as one, not squeezed: the stack keeps its shape.
            assertEquals(placed[0][1] - GAP, placed[1][1] + HEIGHTS[1], "the gap holds at " + corner);
            assertEquals(placed[0][0] + WIDTHS[0] / 2, placed[1][0] + WIDTHS[1] / 2, "the centres line up at " + corner);
        }
        // Pushed right against the corner it was asked for, and no further.
        assertArrayEquals(new int[] {0, 12}, ScreenLayout.place(WIDTH, HEIGHT, 0f, 0f, WIDTHS, HEIGHTS, GAP)[0]);
        assertArrayEquals(new int[] {WIDTH - 40, HEIGHT - 20},
                ScreenLayout.place(WIDTH, HEIGHT, 1f, 1f, WIDTHS, HEIGHTS, GAP)[0]);
    }

    @Test
    void aStackTallerThanTheScreenKeepsItsNewestBoxOnScreen() {
        int[] widths = {40, 40, 40};
        int[] heights = {80, 80, 80};
        for (float y : new float[] {0f, 0.5f, 1f}) {
            int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, y, widths, heights, GAP);
            int[] newest = placed[0];
            assertTrue(newest[1] >= 0 && newest[1] + heights[0] <= HEIGHT,
                    "the newest box is wholly on screen at y " + y + ": its top is at " + newest[1]);
            assertEquals(HEIGHT - heights[0], newest[1], "the newest box sits at the bottom, so the most of the stack shows");
            assertTrue(placed[2][1] < 0, "the oldest box runs off the top: its top is at " + placed[2][1]);
            assertEquals(placed[0][1] - GAP, placed[1][1] + heights[1], "the stack keeps its gaps at y " + y);
            assertEquals(placed[1][1] - GAP, placed[2][1] + heights[2], "the stack keeps its gaps at y " + y);
        }
    }

    @Test
    void aSpotOffTheScreenOrNotANumberStaysOnIt() {
        // The client takes the spot as the server sent it, so it guards itself: NaN is the middle, and the rest is clamped.
        assertArrayEquals(new int[] {180, 90},
                ScreenLayout.place(WIDTH, HEIGHT, Float.NaN, Float.NaN, new int[] {40}, new int[] {20}, GAP)[0]);
        assertArrayEquals(new int[] {WIDTH - 40, 0},
                ScreenLayout.place(WIDTH, HEIGHT, Float.POSITIVE_INFINITY, -3f, new int[] {40}, new int[] {20}, GAP)[0]);
    }

    @Test
    void eachPairHasItsOwnGapAndTheMarginKeepsEdgesOnScreen() {
        int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, 1f, 1f, new int[] {40, 30, 20}, new int[] {20, 10, 10},
                new int[] {2, 6}, 3, new int[3]);
        assertArrayEquals(new int[] {WIDTH - 40 - 3, HEIGHT - 20 - 3}, placed[0], "the margin is kept clear at the corner");
        assertEquals(placed[0][1] - 2, placed[1][1] + 10);
        assertEquals(placed[1][1] - 6, placed[2][1] + 10);
    }

    @Test
    void aTabOnTheNewestBoxRaisesTheOnesAboveByItsRoom() {
        int[][] plain = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0.5f, WIDTHS, HEIGHTS, new int[] {GAP}, 0, new int[2]);
        int[][] tabbed = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0.5f, WIDTHS, HEIGHTS, new int[] {GAP}, 0, new int[] {10, 0});
        assertArrayEquals(new int[] {180, 90}, tabbed[0], "the newest box, not its tab, centres on the spot");
        assertEquals(tabbed[0][1] - 10 - GAP, tabbed[1][1] + HEIGHTS[1], "the older box's bottom is the gap above the tab");
        assertEquals(plain[0][1] - GAP, plain[1][1] + HEIGHTS[1], "with no tab, the plain gap above the box");
    }

    @Test
    void aTabStaysOnScreen() {
        // A spot at the top: the stack comes down far enough that the tab 10 above the newest box shows whole.
        int[][] placed = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0f, new int[] {40}, new int[] {20}, new int[0], 0,
                new int[] {10});
        assertEquals(10, placed[0][1], "the box's top is the tab's height down from the screen's top");
        // And with a box above it, that box's top is what has to show.
        int[][] stacked = ScreenLayout.place(WIDTH, HEIGHT, 0.5f, 0f, WIDTHS, HEIGHTS, new int[] {GAP}, 0, new int[] {10, 0});
        assertEquals(0, stacked[1][1], "the older box's top is at the screen's top");
        assertEquals(stacked[0][1] - 10 - GAP, stacked[1][1] + HEIGHTS[1], "and the tab keeps its room");
    }

    private static SpeakerBubbles<String> bubbles(int... lineIds) {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        for (int id : lineIds) {
            bubbles.add(new SpeakerBubbles.Entry<>(id, "b" + id, new BubbleTimeline(0, 0, 1, 1, 100, 1)));
        }
        return bubbles;
    }

    @Test
    void overlappingSpotsDrawOldestFirstWhateverTheMapOrder() {
        ClientSpeaker.OnScreen a = new ClientSpeaker.OnScreen(.5f, .5f);
        ClientSpeaker.OnScreen b = new ClientSpeaker.OnScreen(.5f, .5f + .01f);
        ClientSpeaker.OnScreen c = new ClientSpeaker.OnScreen(.1f, .1f);
        for (int round = 0; round < 20; round++) {
            Map<ClientSpeaker, SpeakerBubbles<String>> all = new HashMap<>();
            all.put(b, bubbles(7, 9));
            all.put(new ClientSpeaker.OfEntity(3), bubbles(1));
            all.put(c, bubbles(12));
            all.put(a, bubbles(4, 11));
            all.put(new ClientSpeaker.OnScreen(.9f, .9f), bubbles());
            for (int i = 0; i < round; i++) {
                all.put(new ClientSpeaker.OfEntity(100 + i), bubbles(i));
            }
            List<ClientSpeaker.OnScreen> order = ScreenLayout.inDrawingOrder(all).stream().map(Map.Entry::getKey).toList();
            assertEquals(List.of(a, b, c), order);
        }
    }
}
