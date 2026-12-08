package net.slk.barks.client.style;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * How a style draws its bubble, as values that {@link FramePainter} paints: bands of colour from the outline in, a fill
 * inside them, what the tail holds, the shadow behind, and the space around the text. Colours are 0xAARRGGBB with
 * straight alpha.
 *
 * @param bands      the bands from the outside in: band 0 is the outline, on the silhouette's border pixels, band 1 the
 *                   ring just inside it, and so on
 * @param fillTop    the fill's colour on the box's top row
 * @param fillBottom the fill's colour on its bottom row, blended evenly down the rows between; the same as
 *                   {@code fillTop} for a fill of one colour
 * @param tailBand   whether the tail holds band 1's lit colour inside its outline, rather than the fill
 * @param shadows    copies of the silhouette drawn behind it, the first listed winning where they overlap
 * @param pad        the space between the last band and the text
 */
record Frame(List<Band> bands, int fillTop, int fillBottom, boolean tailBand, List<Shadow> shadows, Pad pad) {
    /** The gold band 1 of a lit box, as the reply aimed at is, in every style ({@link BubbleBox#lit}). */
    static final Band AIMED_GOLD = Band.pair(rgba(255, 214, 90, 1), rgba(214, 160, 40, 1));

    /** Keeps copies of the lists, and refuses a frame with no outline, or a tail of band 1 with no band 1. */
    Frame {
        bands = List.copyOf(bands);
        shadows = List.copyOf(shadows);
        Objects.requireNonNull(pad, "pad");
        if (bands.isEmpty()) {
            throw new IllegalArgumentException("a frame needs band 0, its outline");
        }
        if (tailBand && bands.size() < 2) {
            throw new IllegalArgumentException("a tail of band 1 needs a band 1");
        }
    }

    /**
     * Returns this frame as a lit box has it: its band 1 in {@link #AIMED_GOLD}, its outline and everything else as they
     * are. A frame of its outline alone has no band 1 to turn gold, and stays as it is.
     *
     * @return the frame, lit
     */
    Frame lit() {
        if (bands.size() < 2) {
            return this;
        }
        List<Band> gold = new ArrayList<>(bands);
        gold.set(1, AIMED_GOLD);
        return new Frame(gold, fillTop, fillBottom, tailBand, shadows, pad);
    }

    /**
     * A ring of the frame: one colour, or a pair that is lit where the nearest border is above or to the left, and
     * shaded where it is below or to the right.
     *
     * @param lit    its colour where the nearest border is above or to the left
     * @param shaded its colour where the nearest border is below or to the right
     */
    record Band(int lit, int shaded) {
        /** A band of one colour. */
        static Band of(int argb) {
            return new Band(argb, argb);
        }

        /** A band lit along the top and the left, and shaded along the bottom and the right. */
        static Band pair(int lit, int shaded) {
            return new Band(lit, shaded);
        }
    }

    /**
     * A copy of the silhouette drawn behind the bubble in one colour, only where the bubble isn't.
     *
     * @param dx   how many font pixels right of the bubble it falls
     * @param dy   how many font pixels below it
     * @param argb its colour
     */
    record Shadow(int dx, int dy, int argb) {
    }

    /**
     * The space between the last band and the text, in font pixels.
     *
     * @param left   left of the text
     * @param top    above it
     * @param right  right of it
     * @param bottom below it
     */
    record Pad(int left, int top, int right, int bottom) {
        /** Every style's padding: 5 left and right of the text, 4 above it and 4 below. */
        static final Pad EVEN = new Pad(5, 4, 5, 4);
        /** Every name tab's padding: 3 left and right of the name, 2 above it and 1 below. */
        static final Pad TAB = new Pad(3, 2, 3, 1);
    }

    /** The colour {@code (r, g, b)} at {@code opacity}, from 0 to 1, as 0xAARRGGBB. */
    static int rgba(int r, int g, int b, double opacity) {
        return (int) Math.round(opacity * 255) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | b & 0xFF;
    }

    /** The colour {@code t} of the way from {@code top} to {@code bottom}, each channel blended alike, alpha included. */
    static int mix(int top, int bottom, float t) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = (top >>> shift) & 0xFF;
            int b = (bottom >>> shift) & 0xFF;
            out |= Math.round(a + (b - a) * t) << shift;
        }
        return out;
    }

    /** {@code top} laid over {@code bottom}, both 0xAARRGGBB with straight alpha. */
    static int over(int bottom, int top) {
        double at = (top >>> 24) / 255.0;
        double ab = (bottom >>> 24) / 255.0;
        double a = at + ab * (1 - at);
        if (a <= 0) {
            return 0;
        }
        int out = (int) Math.round(a * 255) << 24;
        for (int shift = 0; shift < 24; shift += 8) {
            double ct = (top >>> shift) & 0xFF;
            double cb = (bottom >>> shift) & 0xFF;
            out |= (int) Math.round((ct * at + cb * ab * (1 - at)) / a) << shift;
        }
        return out;
    }
}
