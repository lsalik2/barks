package net.slk.barks.client.motion;

/** How a bubble is moved, scaled and faded at one moment. Distances are in font pixels, y pointing down. */
public final class BubbleTransform {
    /** How opaque the bubble is, 0 to 1. */
    public float alpha = 1;
    /** The horizontal scale around the tail. */
    public float scaleX = 1;
    /** The vertical scale around the tail. */
    public float scaleY = 1;
    /** The horizontal shift. */
    public float dx;
    /** The vertical shift, y down. */
    public float dy;
    /** How far open the body is sideways, as a multiple of its width. */
    public float widthOpen = 1;
    /** How far open the body is upward, as a multiple of its height. */
    public float heightOpen = 1;
    /** How much of the tail's dots show while the body is hidden, 0 to 1. */
    public float tailReveal = 1;
    /** Whether only the tail shows. */
    public boolean bodyHidden;

    /** Sets everything back to no change. */
    public void reset() {
        alpha = 1;
        scaleX = 1;
        scaleY = 1;
        dx = 0;
        dy = 0;
        widthOpen = 1;
        heightOpen = 1;
        tailReveal = 1;
        bodyHidden = false;
    }
}
