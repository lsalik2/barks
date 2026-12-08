package net.slk.barks.core.look;

/** The WCAG 2 contrast ratio between two colours, the measure that says whether a shade reads on a background. */
public final class Contrast {
    private Contrast() {}

    /**
     * Returns the contrast ratio between two colours: from 1, for two colours of the same luminance, to 21, for black on
     * white. Which colour is the text and which the background doesn't matter.
     *
     * @param rgb        one colour, as 0xRRGGBB
     * @param background the other, as 0xRRGGBB
     * @return the ratio
     */
    public static double ratio(int rgb, int background) {
        double a = luminance(rgb);
        double b = luminance(background);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    /** A colour's relative luminance, from 0 for black to 1 for white. */
    private static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16) + 0.7152 * linear(rgb >> 8) + 0.0722 * linear(rgb);
    }

    /** An sRGB channel, the low byte of {@code channel}, made linear. */
    private static double linear(int channel) {
        double c = (channel & 0xFF) / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
