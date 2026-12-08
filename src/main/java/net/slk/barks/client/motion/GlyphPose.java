package net.slk.barks.client.motion;

/** How one glyph is moved, sized and faded at one moment. Distances are in font pixels, y pointing down. */
public final class GlyphPose {
    /**
     * The most room a letter may take, as a share of its own, whoever sizes it: Barks's stretch and swell, or a mod's
     * effect. It keeps a data file or a mod's bug from making the box as big as it likes.
     */
    public static final float MAX_ROOM = 4f;

    /** The horizontal shift. */
    public float dx;
    /** The vertical shift, y down. */
    public float dy;
    /** The drawn size around the glyph's centre; it takes up no room. */
    public float scale = 1;
    /** How opaque the glyph is, 0 to 1. */
    public float alpha = 1;
    /** The width the glyph takes up in the layout, as a multiple of its own. */
    public float layoutX = 1;
    /** The height the glyph takes up in the layout, as a multiple of its own. */
    public float layoutY = 1;
    /** Whether an effect gave the glyph a colour of its own, {@link #rgb}, in place of its line's. */
    public boolean recolored;
    /** The colour an effect gave the glyph, as {@code 0xRRGGBB}, when {@link #recolored}. */
    public int rgb;
    /** The code point an effect draws in the glyph's place, or -1 to draw the glyph itself. */
    public int glyph = -1;

    /** Sets everything back to no change. */
    public void reset() {
        dx = 0;
        dy = 0;
        scale = 1;
        alpha = 1;
        layoutX = 1;
        layoutY = 1;
        recolored = false;
        rgb = 0;
        glyph = -1;
    }
}
