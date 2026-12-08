package net.slk.barks.client.style;

import static net.slk.barks.client.style.Frame.rgba;

import java.util.List;
import net.slk.barks.core.config.BubbleStyleKind;

/**
 * The bubble styles by kind. Every style is a frame of bands from a dark outline inward, a fill, a shadow and even
 * padding, with a name tab of its own look, drawn the same way ({@link FramePainter}); the values are the design's.
 */
public final class Styles {
    private static final int WHITE = 0xFFFFFFFF;
    /** Marble's and Gilded's fine gold frame, lit and shaded. */
    private static final Frame.Band GOLD = pair(rgba(232, 190, 90, 1), rgba(170, 128, 40, 1));
    /** Marble's and Gilded's dark slab of a shadow. */
    private static final List<Frame.Shadow> SLAB = List.of(shadow(1, 1, 0.7), shadow(2, 2, 0.7), shadow(2, 1, 0.7),
            shadow(1, 2, 0.7));
    /** Marble's and Gilded's dark name plate in gold, the name in pale gold capitals. */
    private static final TabLook PLATE = tab(List.of(band(rgba(14, 12, 10, 1)), GOLD), rgba(40, 38, 44, 0.98),
            rgba(40, 38, 44, 0.98), rgba(240, 220, 170, 1), 0.6, 4, true);

    private static final BubbleStyle DEFAULT = new DefaultStyle();
    /** Dark glass, a little more solid than Default, in a bright two-tone silver frame, with a light silver tab. */
    private static final BubbleStyle SILVER = new FramedStyle(new Frame(
            List.of(band(rgba(0, 0, 0, 0.95)), pair(rgba(228, 234, 246, 0.95), rgba(156, 166, 188, 0.95)),
                    band(rgba(10, 12, 18, 0.85))),
            rgba(26, 30, 40, 0.78), rgba(12, 14, 20, 0.86), true,
            List.of(shadow(1, 1, 0.5), shadow(2, 2, 0.3), shadow(1, 2, 0.3)), Frame.Pad.EVEN),
            tab(List.of(band(rgba(0, 0, 0, 0.95)), pair(rgba(255, 255, 255, 0.97), rgba(196, 204, 220, 0.97))),
                    rgba(226, 231, 242, 0.97), rgba(226, 231, 242, 0.97), rgba(30, 34, 44, 1), 0.5, 4, false),
            WHITE, true, false, true);
    /**
     * Vanilla's dark purple tooltip, its purple border a lit and shaded band inside a dark outline. Its tab is a pale
     * lavender plate, so it stands apart from the purple frame.
     */
    private static final BubbleStyle TOOLTIP = new FramedStyle(new Frame(
            List.of(band(rgba(6, 0, 8, 0.97)), pair(rgba(136, 64, 255, 0.92), rgba(64, 16, 150, 0.92)),
                    band(rgba(16, 0, 16, 0.94))),
            rgba(16, 0, 16, 0.94), rgba(26, 6, 34, 0.95), false,
            List.of(shadow(1, 1, 0.5), shadow(2, 2, 0.3), shadow(1, 2, 0.3)), Frame.Pad.EVEN),
            tab(List.of(band(rgba(6, 0, 8, 0.97))), rgba(232, 220, 255, 0.97), rgba(208, 190, 248, 0.97),
                    rgba(48, 12, 92, 1), 0.5, 4, false),
            WHITE, true, false, false);
    /** The white comic bubble, its black outline two pixels thick, with a hard comic shadow and a black caption tab. */
    private static final BubbleStyle PIXEL = new FramedStyle(new Frame(
            List.of(band(rgba(0, 0, 0, 1)), band(rgba(0, 0, 0, 1))),
            rgba(255, 255, 255, 0.98), rgba(234, 234, 240, 0.98), false,
            List.of(shadow(2, 2, 0.35), shadow(1, 1, 0.35), shadow(1, 2, 0.35), shadow(2, 1, 0.35)), Frame.Pad.EVEN),
            tab(List.of(band(rgba(0, 0, 0, 1))), rgba(24, 24, 28, 1), rgba(24, 24, 28, 1), WHITE, 0.35, 3, false),
            rgba(40, 40, 44, 1), false, true, false);
    /**
     * Vanilla's grey menu panel, its bevel two pixels deep, as vanilla's windows are, inside a black outline. Its tab is
     * one of vanilla's darker grey buttons, so it doesn't look like the panel.
     */
    private static final BubbleStyle PANEL = new FramedStyle(new Frame(
            List.of(band(rgba(0, 0, 0, 1)), pair(rgba(255, 255, 255, 1), rgba(85, 85, 85, 1)),
                    pair(rgba(232, 232, 232, 1), rgba(139, 139, 139, 1))),
            rgba(198, 198, 198, 1), rgba(198, 198, 198, 1), false,
            List.of(shadow(1, 1, 0.45), shadow(2, 2, 0.25), shadow(1, 2, 0.25)), Frame.Pad.EVEN),
            tab(List.of(band(rgba(0, 0, 0, 1)), pair(rgba(170, 170, 170, 1), rgba(68, 68, 68, 1))),
                    rgba(111, 111, 111, 1), rgba(111, 111, 111, 1), rgba(240, 240, 240, 1), 0.45, 4, false),
            rgba(64, 64, 64, 1), false, true, false);
    /** Parchment in a two-tone wooden frame, after Stardew Valley, with a parchment tab in a wooden frame. */
    private static final BubbleStyle PARCHMENT = new FramedStyle(new Frame(
            List.of(band(rgba(59, 33, 14, 1)), pair(rgba(214, 138, 62, 1), rgba(150, 84, 34, 1)),
                    pair(rgba(186, 110, 45, 1), rgba(130, 70, 28, 1)), band(rgba(92, 52, 22, 1))),
            rgba(246, 228, 184, 0.97), rgba(236, 202, 142, 0.97), true,
            List.of(shadow(1, 1, 0.45), shadow(0, 2, 0.3), shadow(1, 2, 0.3)), Frame.Pad.EVEN),
            tab(List.of(band(rgba(59, 33, 14, 1)), pair(rgba(214, 138, 62, 1), rgba(150, 84, 34, 1))),
                    rgba(250, 236, 200, 0.98), rgba(250, 236, 200, 0.98), rgba(74, 40, 16, 1), 0.45, 5, false),
            rgba(74, 40, 16, 1), false, true, true);
    /** An off-white box in a fine gold frame, with a dark slab behind it and a dark name plate in gold, after Hades. */
    private static final BubbleStyle MARBLE = new FramedStyle(new Frame(
            List.of(band(rgba(20, 16, 10, 1)), GOLD, band(rgba(40, 32, 20, 1))),
            rgba(238, 234, 224, 0.98), rgba(214, 208, 196, 0.98), true, SLAB, Frame.Pad.EVEN), PLATE,
            rgba(40, 38, 44, 1), false, true, true);
    /** Barks's dark box in Marble's gold frame, slab and name plate. */
    private static final BubbleStyle GILDED = new FramedStyle(new Frame(
            List.of(band(rgba(10, 8, 4, 1)), GOLD, band(rgba(20, 16, 10, 1))),
            rgba(36, 34, 40, 0.9), rgba(20, 18, 22, 0.94), true, SLAB, Frame.Pad.EVEN), PLATE,
            WHITE, true, false, true);

    private Styles() {
    }

    /** The style for {@code kind}. */
    public static BubbleStyle of(BubbleStyleKind kind) {
        return switch (kind) {
            case DEFAULT -> DEFAULT;
            case SILVER -> SILVER;
            case TOOLTIP -> TOOLTIP;
            case PIXEL -> PIXEL;
            case PANEL -> PANEL;
            case PARCHMENT -> PARCHMENT;
            case MARBLE -> MARBLE;
            case GILDED -> GILDED;
        };
    }

    /** A band of one colour. */
    private static Frame.Band band(int argb) {
        return Frame.Band.of(argb);
    }

    /** A band lit along the top and the left, and shaded along the bottom and the right. */
    private static Frame.Band pair(int lit, int shaded) {
        return Frame.Band.pair(lit, shaded);
    }

    /** A copy of the bubble in black at {@code opacity}, {@code dx} right of it and {@code dy} below. */
    private static Frame.Shadow shadow(int dx, int dy, double opacity) {
        return new Frame.Shadow(dx, dy, rgba(0, 0, 0, opacity));
    }

    /**
     * A name tab: {@code bands} round a fill running from {@code fillTop} down to {@code fillBottom}, with the tab's
     * padding and a shadow a pixel right of it and below at {@code shadow}'s opacity; the name in {@code name}, in
     * capitals if {@code capitals}; 6 in from the box's left edge and over {@code overlap} of its top rows.
     */
    private static TabLook tab(List<Frame.Band> bands, int fillTop, int fillBottom, int name, double shadow, int overlap,
                               boolean capitals) {
        return new TabLook(new Frame(bands, fillTop, fillBottom, false, List.of(shadow(1, 1, shadow)), Frame.Pad.TAB), name,
                6, overlap, capitals);
    }
}
