package net.slk.barks.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;

/**
 * Where a screen spot's stack of bubbles goes on the HUD, in GUI pixels, with y pointing down. The newest bubble's box
 * centres on the spot, and each older one stands above the one before it, centred on the same x, and above its name tab
 * when it has one, as a speaker's stack in the world stands above its anchor. Then the whole stack is shifted, never
 * squeezed, so all of it stays on screen, the name tab included. A stack too tall for the screen keeps its newest box
 * whole, at the bottom of the screen, and its oldest boxes run off the top.
 */
public final class ScreenLayout {
    private ScreenLayout() {}

    /**
     * Places a stack whose bubbles are all the same gap apart, with no margin round it.
     *
     * @param screenWidth  the screen's width, in GUI pixels
     * @param screenHeight the screen's height, in GUI pixels
     * @param x            the spot, from 0 at the left to 1 at the right
     * @param y            the spot, from 0 at the top to 1 at the bottom
     * @param boxWidths    the boxes' widths, newest first
     * @param boxHeights   the boxes' heights, newest first
     * @param gap          the space between two stacked boxes
     * @return each box's top-left corner as {@code {x, y}}, newest first
     * @see #place(int, int, float, float, int[], int[], int[], int, int[])
     */
    public static int[][] place(int screenWidth, int screenHeight, float x, float y, int[] boxWidths, int[] boxHeights,
                                int gap) {
        int[] gaps = new int[Math.max(0, boxHeights.length - 1)];
        Arrays.fill(gaps, gap);
        return place(screenWidth, screenHeight, x, y, boxWidths, boxHeights, gaps, 0, new int[boxHeights.length]);
    }

    /**
     * Places a stack of boxes on the screen. The spot is taken as the client was sent it, so it is guarded here: NaN is the
     * middle, and anything else is clamped to 0 to 1. The margin is kept clear round the stack, for what a bubble draws past
     * its box, such as a spiky edge; a stack too wide for the screen keeps its left side on it.
     *
     * @param screenWidth  the screen's width, in GUI pixels
     * @param screenHeight the screen's height, in GUI pixels
     * @param x            the spot, from 0 at the left to 1 at the right
     * @param y            the spot, from 0 at the top to 1 at the bottom
     * @param boxWidths    the boxes' widths, newest first
     * @param boxHeights   the boxes' heights, newest first
     * @param gaps         the space between box {@code i} and box {@code i + 1} above it, for each pair, as in
     *                     {@link Placement#stackOffsets}
     * @param margin       how far past its box any bubble may draw, in GUI pixels
     * @param above        how far above its top edge each box's name tab, or a skin's art, reaches, in GUI pixels, newest
     *                     first; 0 for a box without either. The box above stands that much higher
     * @return each box's top-left corner as {@code {x, y}}, newest first
     */
    public static int[][] place(int screenWidth, int screenHeight, float x, float y, int[] boxWidths, int[] boxHeights,
                                int[] gaps, int margin, int[] above) {
        int count = boxHeights.length;
        int[][] placed = new int[count][];
        if (count == 0) {
            return placed;
        }
        float centreX = fraction(x) * screenWidth;
        float centreY = fraction(y) * screenHeight;
        int bottom = Math.round(centreY - boxHeights[0] / 2f) + boxHeights[0]; // the newest box's
        int[] stands = new int[count]; // each box with its tab's room above it
        for (int i = 0; i < count; i++) {
            stands[i] = boxHeights[i] + above[i];
        }
        int[] lifts = Placement.stackOffsets(stands, gaps);
        int left = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int top = Integer.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            int boxX = Math.round(centreX - boxWidths[i] / 2f);
            int boxY = bottom - lifts[i] - boxHeights[i];
            placed[i] = new int[] {boxX, boxY};
            left = Math.min(left, boxX);
            right = Math.max(right, boxX + boxWidths[i]);
            top = Math.min(top, boxY - above[i]);
        }
        int dx = shift(left - margin, right + margin, screenWidth);
        // The top is brought on first, then the bottom, which is the newest box's: the newest wins when the stack can't fit.
        int dy = Math.min(shift(top - margin, bottom + margin, screenHeight), screenHeight - margin - bottom);
        for (int[] at : placed) {
            at[0] += dx;
            at[1] += dy;
        }
        return placed;
    }

    /**
     * How far to move a span to bring it on screen: left past the far edge if need be, then right past the near one, so the
     * near edge wins for a span wider than the screen.
     */
    private static int shift(int from, int to, int size) {
        return Math.max(-from, Math.min(0, size - to));
    }

    /** A spot's fraction as it is placed: NaN as the middle, and clamped to 0 to 1. */
    private static float fraction(float value) {
        return Float.isNaN(value) ? 0.5f : Math.clamp(value, 0f, 1f);
    }

    /**
     * The screen spots in the order they draw, so that spots that overlap always stack the same way: by the line id of each
     * one's oldest current bubble, oldest first, so a newer spot draws on top. Speakers that are not screen spots, and spots
     * with no bubble, are left out.
     *
     * @param speakers every speaker's bubbles
     * @param <B>      the bubble object
     * @return the screen spots' entries, in drawing order
     */
    static <B> List<Map.Entry<ClientSpeaker.OnScreen, SpeakerBubbles<B>>> inDrawingOrder(
            Map<ClientSpeaker, SpeakerBubbles<B>> speakers) {
        List<Map.Entry<ClientSpeaker.OnScreen, SpeakerBubbles<B>>> spots = new ArrayList<>();
        for (Map.Entry<ClientSpeaker, SpeakerBubbles<B>> speaker : speakers.entrySet()) {
            if (speaker.getKey() instanceof ClientSpeaker.OnScreen spot && !speaker.getValue().entries().isEmpty()) {
                spots.add(Map.entry(spot, speaker.getValue()));
            }
        }
        spots.sort(Comparator.comparingInt(spot -> spot.getValue().entries().getFirst().lineId()));
        return spots;
    }
}
