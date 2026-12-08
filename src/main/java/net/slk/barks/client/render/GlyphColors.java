package net.slk.barks.client.render;

import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.slk.barks.client.render.BubbleRenderState.Text;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.look.Shades;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;

/**
 * The colour each glyph is drawn in on a bubble style. Text no tag colours keeps the colour the line's text gave it, or
 * takes the style's text colour, drawn as given and never shaded, so existing lines look as they did. A tag's colour takes
 * the shade that reads on the style's background ({@link Shades}), and colours its whole span, text that brought its own
 * colour included; {@code <white>} on a light style takes the style's text colour, so it reads as plain text there.
 */
public final class GlyphColors {
    private GlyphColors() {}

    /**
     * Returns the colour a glyph is drawn in.
     *
     * @param glyph the glyph
     * @param style the bubble style
     * @param kinds the colour of each kind
     * @param ticks the ticks since the bubble showed, with the partial tick, for a rainbow; 0 holds it still
     * @return the colour as 0xAARRGGBB, opaque
     */
    public static int argb(Glyph<Style> glyph, BubbleStyle style, KindColors kinds, float ticks) {
        Paint paint = glyph.look().paint();
        if (paint instanceof Paint.Plain) {
            TextColor own = style(glyph).getColor();
            return own == null ? style.textColor() : 0xFF000000 | own.getValue();
        }
        if (style.lightBackground() && paint instanceof Paint.Named(NamedColor color) && color == NamedColor.WHITE) {
            return style.textColor(); // white has no shade that reads on a light style, so it looks like plain text there
        }
        return 0xFF000000 | Shades.rgb(paint, style.lightBackground(), kinds, ticks);
    }

    /**
     * Returns the style a glyph is drawn with: its own, with a tag's colour set in it, since the font draws a style's colour
     * over the colour it is given. Text no tag colours keeps its style as it is.
     *
     * @param glyph the glyph
     * @param argb  its colour, from {@link #argb}
     * @return the style
     */
    public static Style drawStyle(Glyph<Style> glyph, int argb) {
        Style style = style(glyph);
        return glyph.look().paint() instanceof Paint.Plain ? style : style.withColor(TextColor.fromRgb(argb & 0xFFFFFF));
    }

    /**
     * Returns the style a glyph whose colour changes every frame is drawn with: its own without a colour, so the colour it
     * is drawn with each frame shows.
     */
    static Style frameStyle(Glyph<Style> glyph) {
        return style(glyph).withColor((TextColor) null);
    }

    /**
     * Fills in this frame's colour of each glyph: its colour from the cut, or for a rainbow while motion is on, its hue at
     * this moment.
     *
     * @param text   the cut text
     * @param ticks  the ticks since the bubble showed, with the partial tick
     * @param colors where the colours go, one per glyph of the line
     */
    static void frame(Text text, float ticks, int[] colors) {
        System.arraycopy(text.colors(), 0, colors, 0, colors.length);
        if (text.reducedMotion()) {
            return;
        }
        boolean light = text.style().lightBackground();
        int[] rainbow = text.rainbow();
        for (int i = 0; i < colors.length; i++) {
            if (rainbow[i] >= 0) {
                colors[i] = 0xFF000000 | Shades.rainbow(rainbow[i], ticks, light);
            }
        }
    }

    private static Style style(Glyph<Style> glyph) {
        return glyph.style() == null ? Style.EMPTY : glyph.style();
    }
}
