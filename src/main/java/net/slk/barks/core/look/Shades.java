package net.slk.barks.core.look;

import net.minecraft.util.Mth;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;

/**
 * The colour a tag's paint is drawn in, on a dark or a light background. A named colour, and so a kind, takes its shade for
 * the background, which reads at {@link #READABLE} or better there and is no other named colour's
 * ({@link NamedColor}); an exact colour is drawn as written. A rainbow's hues are readable too. A gradient mixes its ends'
 * shades, so its middle may read a little less well between two dark ends.
 */
public final class Shades {
    /** The least contrast ratio a shade has on its backgrounds, by {@link Contrast#ratio}: WCAG's for ordinary text. */
    public static final double READABLE = 4.5;
    /**
     * The background the dark shades are measured on: Gilded's fill at its top, the lightest of the dark styles' fills,
     * so a shade that reads on it reads on every dark style's.
     */
    public static final int DARK_BACKGROUND = 0x242228;
    /** The backgrounds the light shades are measured on: Pixel's fill and Panel's. */
    public static final int[] LIGHT_BACKGROUNDS = {0xFFFFFF, 0xC6C6C6};
    /** A rainbow's hues come round once every this many glyphs. */
    public static final int RAINBOW_GLYPHS = 16;
    /** A rainbow's hues move round once every this many ticks, so they move forward a glyph every 5 ticks. */
    public static final int RAINBOW_TICKS = 80;

    /** Panel's fill, the darker of the light backgrounds: a colour that reads on it reads on Pixel's white too. */
    private static final int PANEL = 0xC6C6C6;
    /** The rainbow on light bubbles, at each whole degree of hue. */
    private static final int[] LIGHT_RAINBOW = lightRainbow();

    private Shades() {}

    /**
     * Returns the colour a paint is drawn in.
     *
     * @param paint the paint; not {@link Paint#PLAIN}, which keeps its text's own colour
     * @param light whether the background is light, so the light shades are drawn
     * @param kinds the colour of each kind
     * @param ticks the ticks since the bubble showed, with the partial tick, for a rainbow; 0 holds it still
     * @return the colour as 0xRRGGBB
     * @throws IllegalArgumentException for {@link Paint#PLAIN}
     */
    public static int rgb(Paint paint, boolean light, KindColors kinds, float ticks) {
        return switch (paint) {
            case Paint.Plain plain -> throw new IllegalArgumentException("Plain text has no shade: it keeps its own colour");
            case Paint.Named named -> shade(named.color(), light);
            case Paint.Kind kind -> shade(kinds.of(kind.kind()), light);
            case Paint.Exact exact -> exact.rgb() & 0xFFFFFF;
            case Paint.Rainbow rainbow -> rainbow(rainbow.index(), ticks, light);
            case Paint.Gradient gradient -> mix(rgb(gradient.from(), light, kinds, ticks), rgb(gradient.to(), light, kinds, ticks),
                    gradient.t());
        };
    }

    /**
     * Returns a rainbow glyph's colour. Its hue, in turns, is {@code index / 16 - ticks / 80}, so a full turn of hues spans
     * 16 glyphs and moves forward a glyph every 5 ticks. On a dark background it is a pale hue at full value. On a light one
     * it is a full hue at the brightest value that still reads on Panel, worked out for each whole degree of hue, to which
     * the hue is rounded.
     *
     * @param index the glyph's place in its rainbow, from 0
     * @param ticks the ticks since the bubble showed, with the partial tick; 0 holds it still
     * @param light whether the background is light
     * @return the colour as 0xRRGGBB
     */
    public static int rainbow(int index, float ticks, boolean light) {
        float hue = Mth.frac((float) index / RAINBOW_GLYPHS - ticks / RAINBOW_TICKS);
        if (light) {
            return LIGHT_RAINBOW[Math.round(hue * 360) % 360];
        }
        return Mth.hsvToRgb(hue < 1f ? hue : 0f, 0.5f, 1f); // frac can round a hue just under 0 up to 1
    }

    private static int shade(NamedColor color, boolean light) {
        return light ? color.light() : color.dark();
    }

    /** Mixes two colours per sRGB channel: {@code a} at 0, {@code b} at 1. */
    private static int mix(int a, int b, float t) {
        int out = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int ca = (a >> shift) & 0xFF;
            int cb = (b >> shift) & 0xFF;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }

    /** The full hue at each whole degree, at the largest value, in steps of 1/255, that reads on Panel. */
    private static int[] lightRainbow() {
        int[] colors = new int[360];
        for (int degree = 0; degree < colors.length; degree++) {
            float hue = degree / 360f;
            int color = 0;
            for (int value = 255; value >= 0; value--) {
                color = Mth.hsvToRgb(hue, 1f, value / 255f);
                if (Contrast.ratio(color, PANEL) >= READABLE) {
                    break;
                }
            }
            colors[degree] = color;
        }
        return colors;
    }
}
