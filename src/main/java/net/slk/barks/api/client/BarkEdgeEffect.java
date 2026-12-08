package net.slk.barks.api.client;

/**
 * The code that draws a custom edge in an emotion: it reshapes the bubble's outline, pixel by pixel, as Barks's own spiky,
 * puffy, wobbly and droopy edges do. Register it with {@link BarkClientEffects#registerEdgeEffect}.
 *
 * <p>Barks lays out the outline as it does for a plain edge: the box, with the corners the style cuts or a shout's jags,
 * and the tail under it. It then calls {@link #shape}, which may add pixels to the body and cut them from it, within
 * {@link #reach()} pixels of the box. Afterwards, on a bubble with a tail, it clears what the effect added under the box
 * around the tail's mouth, 4 pixels either side of the tail's middle, so the tail stands clear of the edge, as it does under
 * Barks's own edges. The style then paints the outline as it paints Barks's own edges: its bands, fill and shadow follow the
 * new shape, and a skin cuts the shape into its art. A skin's art for the fallback edge isn't used.
 *
 * <p>Barks paints each look once and keeps it, and bubbles that look the same share it, at the same moment or later, as a
 * crowd saying the same line does. So {@link #shape} runs once for each distinct look, not once for each bubble. A bubble's
 * look changes when its box's pixels change: at each whole-pixel size it passes through as it opens, closes or grows, and
 * when it carries a name tab. An {@link #animated()} edge has a new look each tick, with {@link BarkOutline#ticks()}
 * counting them. So keep {@link #shape} to what its outline gives it: one that draws a random pattern, with
 * {@code Math.random()} say, gives every bubble with that look the one pattern. Bubbles stacked above one another keep
 * {@link #reach()} pixels apart, so the edge never reaches into the next one.
 *
 * <p>When the player reduces motion, the effect is used only if it {@link #handlesReducedMotion() handles reduced motion},
 * and is then shaped once, at tick 0. In place of one that doesn't, the bubble draws the fallback edge.
 *
 * <p>An effect that throws is logged once and switched off, and the bubble is painted again with its fallback edge, until
 * the player rejoins a server or reloads resources. So does one whose {@link #reach()}, {@link #animated()} or
 * {@link #handlesReducedMotion()} throws.
 */
@FunctionalInterface
public interface BarkEdgeEffect {
    /**
     * Shapes the outline of a look with the effect, which every bubble that looks the same shares. Called when the look is
     * painted: once for each distinct look while Barks keeps it, so once while a box's pixels stay the same, and each tick
     * for an {@link #animated()} edge.
     *
     * @param outline the outline, its inputs and its pixels; only valid during this call
     */
    void shape(BarkOutline outline);

    /**
     * Gives how far the edge may reach past the box, on every side: the room {@link #shape} may add pixels in, and the room
     * stacked bubbles keep clear for it. Barks asks once for each line, when its bubble first draws the edge, and holds a
     * reach below 0 at 0 and one above 16 at 16, as it holds its own edges.
     *
     * @return the reach in pixels; 4 by default
     */
    default int reach() {
        return 4;
    }

    /**
     * Tells whether the edge moves, so that Barks shapes it again each tick rather than once. Barks asks once for each
     * line, when its bubble first draws the edge, as it asks {@link #reach()}, and keeps the answer for the line.
     *
     * @return false by default
     */
    default boolean animated() {
        return false;
    }

    /**
     * Tells whether the effect handles reduced motion itself: when the player reduces motion, it is still used, with
     * {@link BarkOutline#reducedMotion()} true, and shaped once, at tick 0, and should then keep the edge still. An effect
     * that doesn't is replaced by its fallback under reduced motion. Barks asks once for each line, when its bubble first
     * draws under reduced motion.
     *
     * @return false by default
     */
    default boolean handlesReducedMotion() {
        return false;
    }
}
