package net.slk.barks.client.motion;

import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkTypingReaction;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.style.BubbleStyle;
import org.jspecify.annotations.Nullable;

/** How far a bubble may reach past its box, so bubbles stacked above one another keep clear. */
public final class StackReach {
    /**
     * The largest spike, bump, ripple or sag drawn, in pixels, so a wild setting can't ask for a huge grid: a bigger one is
     * drawn at this size, and reaches only this far.
     */
    public static final int MAX_EDGE = 16;

    private StackReach() {}

    /**
     * Returns how many pixels a bubble with its emotion's own edge may reach past its box: {@link #of(BarkEmotion,
     * BubbleStyle, boolean, int, CustomEdge)} with no custom edge.
     *
     * @param emotion       the bubble's emotion
     * @param style         the style the bubble is drawn in
     * @param reducedMotion whether motion is reduced
     * @param boxHeight     the box's height in pixels
     * @return the reach in pixels
     */
    public static float of(BarkEmotion emotion, BubbleStyle style, boolean reducedMotion, int boxHeight) {
        return of(emotion, style, reducedMotion, boxHeight, null);
    }

    /**
     * Returns how many pixels a bubble may reach past its box, up or down: its edge as drawn, plus, with motion on, its
     * own motion and its reaction to typing. A mod's edge counts its reach in place of the emotion's edge.
     *
     * @param emotion       the bubble's emotion
     * @param style         the style the bubble is drawn in, a built-in one or a skin's; it doesn't change the reach, which
     *                      is the edge's as Barks draws it
     * @param reducedMotion whether motion is reduced
     * @param boxHeight     the box's height in pixels
     * @param customEdge    the mod's edge the box carries in place of its emotion's, or null for none
     * @return the reach in pixels
     */
    public static float of(BarkEmotion emotion, BubbleStyle style, boolean reducedMotion, int boxHeight,
                           @Nullable CustomEdge customEdge) {
        BarkEdge edge = emotion.edge();
        float reach = customEdge != null ? customEdge.reach() : switch (edge.move()) {
            case SPIKY, PUFFY -> Math.min(edge.size(), MAX_EDGE);
            case WOBBLY -> Math.min(edge.amount(), MAX_EDGE);
            case DROOPY -> Math.min(edge.sag(), MAX_EDGE) + 2;
            default -> 0;
        };
        if (reducedMotion) {
            return reach;
        }
        BarkBubbleMotion bubble = emotion.bubbleMotion();
        reach += switch (bubble.move()) {
            case BOB, SHAKE, SINK -> bubble.amount();
            case BREATHE -> bubble.amount() * boxHeight / 2f;
            default -> 0;
        };
        BarkTypingReaction typing = emotion.typingReaction();
        if (typing.move() == BarkTypingReaction.Move.HOP_EACH_WORD
                || typing.move() == BarkTypingReaction.Move.HOP_EACH_LETTER) {
            reach += typing.amount();
        }
        return reach;
    }

    /**
     * Returns the gap between two stacked bubbles: the base gap and the room the lower one's upward reach and the upper
     * one's downward reach need.
     *
     * @param baseGap    the gap with no motion, in pixels
     * @param lowerReach the lower bubble's reach
     * @param upperReach the upper bubble's reach
     * @return the gap in pixels
     */
    public static int gap(int baseGap, float lowerReach, float upperReach) {
        return baseGap + (int) Math.ceil(lowerReach + upperReach);
    }
}
