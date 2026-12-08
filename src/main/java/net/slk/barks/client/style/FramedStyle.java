package net.slk.barks.client.style;

import java.util.Objects;

/**
 * A style drawn from fixed values: its {@link Frame} and its name tab's {@link TabLook}, which {@link FramePainter}
 * paints, and how its text is drawn.
 */
final class FramedStyle implements BubbleStyle {
    private final Frame frame;
    private final TabLook tab;
    private final int textColor;
    private final boolean textShadow;
    private final boolean light;
    private final boolean centred;

    /**
     * A style with these values.
     *
     * @param frame      how its bubble is drawn
     * @param tab        how its name tab is drawn
     * @param textColor  its text colour, as 0xAARRGGBB
     * @param textShadow whether its text is drawn with a drop shadow
     * @param light      whether its background is light, so a tag's colour takes its light shade
     * @param centred    whether each row of text is centred in the text block, rather than starting at its left
     */
    FramedStyle(Frame frame, TabLook tab, int textColor, boolean textShadow, boolean light, boolean centred) {
        this.frame = Objects.requireNonNull(frame, "frame");
        this.tab = Objects.requireNonNull(tab, "tab");
        this.textColor = textColor;
        this.textShadow = textShadow;
        this.light = light;
        this.centred = centred;
    }

    @Override
    public BubbleMetrics paint(BubbleBox box, BubblePainter painter) {
        return FramePainter.paint(frame, tab, box, painter);
    }

    @Override
    public Opening opening(BubbleBox box) {
        return FramePainter.opening(frame, tab, box);
    }

    /** How its bubble is drawn. */
    Frame frame() {
        return frame;
    }

    @Override
    public TabLook tab() {
        return tab;
    }

    @Override
    public int textColor() {
        return textColor;
    }

    @Override
    public boolean textShadow() {
        return textShadow;
    }

    @Override
    public boolean lightBackground() {
        return light;
    }

    @Override
    public boolean centredText() {
        return centred;
    }
}
