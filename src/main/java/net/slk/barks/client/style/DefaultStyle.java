package net.slk.barks.client.style;

import java.util.List;
import java.util.OptionalInt;

/**
 * The see-through dark bubble, so the world shows through it, in Pixel's shape: a two-pixel dark outline and a hard
 * shadow around a bevel of a faint light rim, lit along the top and left and shaded along the bottom and right. The
 * player's darkness option sets the fill's opacity, and the outline's is 0.5 more, at most whole. A line's tint colours
 * the fill, and so the bevel over it, as it always has. White text with a shadow, centred. An emotion's edge is outlined,
 * bevelled and shadowed the same way. Its name tab is a dark caption, the same at every darkness.
 */
final class DefaultStyle implements BubbleStyle {
    /** The faint light line just inside the outline. */
    private static final int RIM = 0x21FFFFFF;
    /** The bevel's top and left edges, over the rim. */
    private static final int LIGHT = 0x33FFFFFF;
    /** The bevel's bottom and right edges, over the rim. */
    private static final int DARK = 0x59000000;
    /** The hard shadow, the same at every darkness. */
    private static final List<Frame.Shadow> SHADOW = List.of(new Frame.Shadow(1, 1, Frame.rgba(0, 0, 0, 0.35)),
            new Frame.Shadow(2, 1, Frame.rgba(0, 0, 0, 0.35)), new Frame.Shadow(1, 2, Frame.rgba(0, 0, 0, 0.35)),
            new Frame.Shadow(2, 2, Frame.rgba(0, 0, 0, 0.35)));
    /** The dark caption tab: white on near-black, in an outline as dark as the box's at the default darkness. */
    private static final TabLook TAB = new TabLook(new Frame(List.of(Frame.Band.of(Frame.rgba(0, 0, 0, 0.85))),
            Frame.rgba(16, 16, 20, 0.85), Frame.rgba(16, 16, 20, 0.85), false,
            List.of(new Frame.Shadow(1, 1, Frame.rgba(0, 0, 0, 0.35))), Frame.Pad.TAB), 0xFFFFFFFF, 6, 3, false);

    /**
     * The frame last painted, with the darkness and tint it was worked out for, kept together, since they rarely change
     * from one paint to the next.
     */
    private record Cached(float darkness, OptionalInt tint, Frame frame) {
    }

    private volatile Cached cached;

    /**
     * The frame at {@code darkness} and {@code tint}: the fill black at that opacity, in the tint's colour if there is
     * one; two bands of outline black at 0.5 more opacity, at most whole, so a fully see-through box keeps its edge; and
     * the bevel inside them, worked out over the fill, so it lights and shades the tint.
     *
     * @param darkness the fill's opacity, 0 to 1; a value outside is taken as the nearest end
     * @param tint     an RGB colour replacing the fill's, if present
     * @return the frame
     */
    static Frame frame(float darkness, OptionalInt tint) {
        double d = Math.clamp(darkness, 0f, 1f);
        int black = Frame.rgba(0, 0, 0, d);
        int fill = tint.isPresent() ? (black & 0xFF000000) | (tint.getAsInt() & 0xFFFFFF) : black;
        Frame.Band outline = Frame.Band.of(Frame.rgba(0, 0, 0, Math.min(1, d + 0.5)));
        int rim = Frame.over(fill, RIM);
        Frame.Band bevel = Frame.Band.pair(Frame.over(rim, LIGHT), Frame.over(rim, DARK));
        return new Frame(List.of(outline, outline, bevel), fill, fill, false, SHADOW, Frame.Pad.EVEN);
    }

    @Override
    public BubbleMetrics paint(BubbleBox box, BubblePainter painter) {
        return FramePainter.paint(frameFor(box), TAB, box, painter);
    }

    @Override
    public Opening opening(BubbleBox box) {
        return FramePainter.opening(frameFor(box), TAB, box);
    }

    /** The frame at the box's darkness and tint, kept from the last time while they stay the same. */
    private Frame frameFor(BubbleBox box) {
        Cached c = cached;
        if (c == null || Float.compare(c.darkness(), box.darkness()) != 0 || !c.tint().equals(box.tint())) {
            c = new Cached(box.darkness(), box.tint(), frame(box.darkness(), box.tint()));
            cached = c;
        }
        return c.frame();
    }

    @Override
    public TabLook tab() {
        return TAB;
    }

    @Override
    public int textColor() {
        return 0xFFFFFFFF;
    }

    @Override
    public boolean textShadow() {
        return true;
    }

    @Override
    public boolean lightBackground() {
        return false;
    }

    @Override
    public boolean centredText() {
        return true;
    }
}
