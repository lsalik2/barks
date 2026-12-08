package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.Shades;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.ParsedLine;
import org.junit.jupiter.api.Test;

class GlyphColorsTest {
    private static final BubbleStyle PIXEL = Styles.of(BubbleStyleKind.PIXEL);

    /** A one-letter glyph in a style, with a paint. */
    private static Glyph<Style> glyph(Style style, Paint paint) {
        return new Glyph<>('x', style, Set.of(), 0, 1f, new Look(paint, null, null), List.of());
    }

    @Test
    void aComponentsOwnColourIsDrawnAsGivenEvenOnALightBubble() {
        Style yellow = Style.EMPTY.withColor(0xFFFF55);
        assertEquals(0xFFFFFF55, GlyphColors.argb(glyph(yellow, Paint.PLAIN), PIXEL, KindColors.DEFAULTS, 0));
    }

    @Test
    void aTagColourFollowsTheBubbleStyle() {
        Glyph<Style> yellow = glyph(Style.EMPTY, new Paint.Named(NamedColor.YELLOW));
        assertEquals(0xFFFFFF55, GlyphColors.argb(yellow, Styles.of(BubbleStyleKind.DEFAULT), KindColors.DEFAULTS, 0));
        assertEquals(0xFF55551C, GlyphColors.argb(yellow, PIXEL, KindColors.DEFAULTS, 0));
    }

    @Test
    void whiteOnALightStyleIsThatStylesText() {
        Glyph<Style> white = glyph(Style.EMPTY, new Paint.Named(NamedColor.WHITE));
        assertEquals(0xFF4A2810, GlyphColors.argb(white, Styles.of(BubbleStyleKind.PARCHMENT), KindColors.DEFAULTS, 0));
        assertEquals(0xFF28282C, GlyphColors.argb(white, PIXEL, KindColors.DEFAULTS, 0));
        assertEquals(0xFF000000 | NamedColor.WHITE.dark(),
                GlyphColors.argb(white, Styles.of(BubbleStyleKind.DEFAULT), KindColors.DEFAULTS, 0), "the dark shade");
    }

    @Test
    void aKindColoursTextThatBroughtItsOwnColour() {
        ParsedLine<Style> line = ComponentLines.parse(Component.literal("<character>")
                .append(Component.literal("Steve").withStyle(ChatFormatting.RED)).append("</character>"), MarkupContext.plain());
        Glyph<Style> s = line.glyphs().getFirst();
        assertEquals(0xFF55FF55, GlyphColors.argb(s, Styles.of(BubbleStyleKind.DEFAULT), KindColors.DEFAULTS, 0));
        assertEquals(TextColor.fromRgb(0x55FF55), GlyphColors.drawStyle(s, 0xFF55FF55).getColor());
    }

    @Test
    void plainTextTakesTheStylesTextColour() {
        assertEquals(PIXEL.textColor(), GlyphColors.argb(glyph(Style.EMPTY, Paint.PLAIN), PIXEL, KindColors.DEFAULTS, 0));
    }

    @Test
    void plainTextKeepsItsDrawStyle() {
        Style red = Style.EMPTY.withColor(ChatFormatting.RED);
        assertEquals(red, GlyphColors.drawStyle(glyph(red, Paint.PLAIN), 0xFF55FF55));
    }

    @Test
    void aMovingRainbowTakesItsHueEachFrameAndStandsStillUnderReducedMotion() {
        int[] cut = {0xFF404040, 0xFF123456};
        int[] rainbow = {-1, 3};
        int[] colors = new int[2];
        GlyphColors.frame(text(false, cut, rainbow), 10, colors);
        assertEquals(0xFF404040, colors[0]);
        assertEquals(0xFF000000 | Shades.rainbow(3, 10, true), colors[1], "Pixel is light");
        GlyphColors.frame(text(true, cut, rainbow), 10, colors);
        assertEquals(0xFF123456, colors[1], "the colour it was cut with");
    }

    /** A cut text on Pixel with only its colours, rainbow places and motion setting filled in. */
    private static BubbleRenderState.Text text(boolean reducedMotion, int[] colors, int[] rainbow) {
        return new BubbleRenderState.Text(PIXEL, reducedMotion, KindColors.DEFAULTS, null, List.of(),
                new FormattedCharSequence[colors.length], new Style[colors.length], colors, rainbow, new boolean[colors.length], 9,
                0, 0);
    }
}
