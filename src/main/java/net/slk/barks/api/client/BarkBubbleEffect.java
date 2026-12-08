package net.slk.barks.api.client;

/**
 * The code that draws an effect on the whole bubble: a custom bubble motion, typing reaction, arrival or leaving in an
 * emotion. Register it with {@link BarkClientEffects#registerBubbleEffect}.
 *
 * <p>Each frame, Barks poses the bubble in this order, and calls an effect at its place in it:
 * <ol>
 * <li>the arrival, while the bubble arrives: a custom arrival, for its ticks, or else Barks's own;</li>
 * <li>the bubble motion: a custom one, or else Barks's own;</li>
 * <li>the typing reaction: a custom one, or else Barks's own;</li>
 * <li>the drop of a jolt Barks's stamp or a custom emphasis asks for; a jolt another letter effect asks for is added
 * after the leaving;</li>
 * <li>the leaving, once the bubble leaves: a custom leaving, or else Barks's own.</li>
 * </ol>
 * Each effect sees the pose the steps before it left, and may change it. A bubble that leaves quickly, as an interrupted
 * line's does, fades instead of leaving its emotion's way, custom or not.
 *
 * <p>An arrival or a leaving should time itself by {@link BarkBubble#progress()}, which runs from 0 toward 1 over an
 * arrival's ticks, and from 0 to 1 over a leaving's. Barks times each by its {@link net.slk.barks.api.BarkEffect#TICKS
 * ticks}, except that a leaving under reduced motion takes as long as Barks's plain fade. Once an arrival's ticks end the
 * bubble is at rest, so an arrival should end at its rest pose.
 *
 * <p>When the player reduces motion, only the effects that {@link #handlesReducedMotion() handle reduced motion} are
 * called. In place of one that doesn't, the bubble does what Barks's own moves do then: it arrives and leaves by a short
 * fade, and keeps still in between.
 *
 * <p>An effect that throws is logged once and switched off, and its fallback draws from the next frame, until the player
 * rejoins a server or reloads resources. So does one that passes a setter a value it refuses.
 */
@FunctionalInterface
public interface BarkBubbleEffect {
    /**
     * Poses the bubble for this frame. Called each frame the effect runs, at its place in the order above, with the pose
     * the moves before it left.
     *
     * @param bubble the bubble, its inputs and its pose; only valid during this call
     */
    void pose(BarkBubble bubble);

    /**
     * Tells whether the effect handles reduced motion itself: when the player reduces motion, it is still called, with
     * {@link BarkBubble#reducedMotion()} true, and should then keep the bubble still. An effect that doesn't is replaced by
     * its fallback under reduced motion.
     *
     * @return false by default
     */
    default boolean handlesReducedMotion() {
        return false;
    }
}
