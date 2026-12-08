package net.slk.barks.core.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagKind;
import org.junit.jupiter.api.Test;

class ShadesTest {
    /** Minecraft's greys, darkest first. */
    private static final List<NamedColor> GREYS = List.of(NamedColor.BLACK, NamedColor.DARK_GRAY, NamedColor.GRAY,
            NamedColor.WHITE);
    /** The greys between black and white, whose shades take their places among the greys rather than their own rules. */
    private static final Set<NamedColor> MIDDLE_GREYS = EnumSet.of(NamedColor.DARK_GRAY, NamedColor.GRAY);

    @Test
    void everyNamedColourHasReadableShades() {
        for (NamedColor color : NamedColor.values()) {
            assertTrue(Contrast.ratio(color.dark(), Shades.DARK_BACKGROUND) >= Shades.READABLE, color + " on dark bubbles");
            for (int background : Shades.LIGHT_BACKGROUNDS) {
                assertTrue(Contrast.ratio(color.light(), background) >= Shades.READABLE, color + " on light bubbles");
            }
        }
    }

    @Test
    void noTwoNamedColoursShareAShade() {
        for (boolean light : new boolean[] {false, true}) {
            Map<Integer, NamedColor> seen = new HashMap<>();
            for (NamedColor color : NamedColor.values()) {
                int shade = light ? color.light() : color.dark();
                NamedColor before = seen.put(shade, color);
                assertTrue(before == null, color + " and " + before + " share " + Integer.toHexString(shade)
                        + (light ? " on light bubbles" : " on dark bubbles"));
            }
        }
    }

    @Test
    void theGreysKeepMinecraftsOrder() {
        for (ToIntFunction<NamedColor> shade : List.<ToIntFunction<NamedColor>>of(NamedColor::dark, NamedColor::light)) {
            for (int i = 1; i < GREYS.size(); i++) {
                NamedColor darker = GREYS.get(i - 1);
                NamedColor lighter = GREYS.get(i);
                assertTrue(lightness(shade.applyAsInt(darker)) < lightness(shade.applyAsInt(lighter)),
                        darker + " is darker than " + lighter);
            }
        }
    }

    @Test
    void theGreysAreSpreadEvenlyBetweenBlacksShadeAndWhites() {
        // Even steps of lightness, each grey the nearest to its place: on dark bubbles from the darkest grey that reads,
        // black's, up to white; on light ones from black up to white's, the lightest that reads there
        for (ToIntFunction<NamedColor> shade : List.<ToIntFunction<NamedColor>>of(NamedColor::dark, NamedColor::light)) {
            double from = lightness(shade.applyAsInt(NamedColor.BLACK));
            double to = lightness(shade.applyAsInt(NamedColor.WHITE));
            for (int i = 1; i < GREYS.size() - 1; i++) {
                double place = from + (to - from) * i / (GREYS.size() - 1);
                int nearest = 0;
                for (int v = 1; v < 256; v++) {
                    if (Math.abs(lightness(v * 0x010101) - place) < Math.abs(lightness(nearest * 0x010101) - place)) {
                        nearest = v;
                    }
                }
                assertEquals(nearest * 0x010101, shade.applyAsInt(GREYS.get(i)), GREYS.get(i).name());
            }
        }
    }

    /** A grey's lightness, CIE L*, from 0 for black to 100 for white, which steps evenly to the eye. */
    private static double lightness(int grey) {
        double c = (grey & 0xFF) / 255.0;
        double y = c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        return y > 216.0 / 24389 ? 116 * Math.cbrt(y) - 16 : y * 24389 / 27;
    }

    @Test
    void minecraftsOwnValueIsTheShadeWhereItIsReadable() {
        for (NamedColor color : NamedColor.values()) {
            if (MIDDLE_GREYS.contains(color)) {
                continue; // a grey's place among the greys comes first
            }
            if (Contrast.ratio(color.minecraft(), Shades.DARK_BACKGROUND) >= Shades.READABLE) {
                assertEquals(color.minecraft(), color.dark(), color.name());
            }
            if (Arrays.stream(Shades.LIGHT_BACKGROUNDS).allMatch(b -> Contrast.ratio(color.minecraft(), b) >= Shades.READABLE)) {
                assertEquals(color.minecraft(), color.light(), color.name());
            }
        }
    }

    @Test
    void aDarkShadeIsMinecraftsValueMixedTowardWhiteJustFarEnough() {
        for (NamedColor color : NamedColor.values()) {
            if (MIDDLE_GREYS.contains(color)) {
                continue; // a grey's place among the greys comes first
            }
            int k = 0;
            while (Contrast.ratio(towardWhite(color.minecraft(), k), Shades.DARK_BACKGROUND) < Shades.READABLE) {
                k++;
            }
            assertEquals(towardWhite(color.minecraft(), k), color.dark(), color.name() + ", " + k + "/255 of the way");
        }
    }

    /** {@code rgb} mixed {@code k}/255 of the way toward white, each channel rounded. */
    private static int towardWhite(int rgb, int k) {
        int out = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int c = (rgb >> shift) & 0xFF;
            out |= (int) Math.round(c + (255 - c) * k / 255.0) << shift;
        }
        return out;
    }

    @Test
    void theRainbowIsReadableAtEveryHue() {
        for (int i = 0; i < 360; i++) {
            float ticks = i * Shades.RAINBOW_TICKS / 360f; // a full turn of hues at glyph 0
            assertTrue(Contrast.ratio(Shades.rainbow(0, ticks, false), Shades.DARK_BACKGROUND) >= Shades.READABLE, "dark " + i);
            for (int background : Shades.LIGHT_BACKGROUNDS) {
                assertTrue(Contrast.ratio(Shades.rainbow(0, ticks, true), background) >= Shades.READABLE, "light " + i);
            }
        }
    }

    @Test
    void theRainbowMovesForwardAGlyphEveryFiveTicks() {
        assertEquals(Shades.rainbow(0, 0, false), Shades.rainbow(1, 5, false));
        assertNotEquals(Shades.rainbow(0, 0, false), Shades.rainbow(0, 5, false));
    }

    @Test
    void exactColoursNeverChange() {
        for (boolean light : new boolean[] {false, true}) {
            assertEquals(0x123456, Shades.rgb(new Paint.Exact(0x123456), light, KindColors.DEFAULTS, 0), "light " + light);
        }
    }

    @Test
    void aKindTakesThePlayersChoiceAndOnlyItsOwn() {
        KindColors kinds = KindColors.DEFAULTS.with(TagKind.ITEM, NamedColor.GOLD);
        assertEquals(0x714B00, Shades.rgb(new Paint.Kind(TagKind.ITEM), true, kinds, 0));
        assertEquals(0x55551C, Shades.rgb(new Paint.Kind(TagKind.QUEST), true, kinds, 0));
    }

    @Test
    void aGradientMixesItsEndsShades() {
        Paint gradient = new Paint.Gradient(new Paint.Named(NamedColor.YELLOW), new Paint.Exact(0x0000FF), 0.5f);
        assertEquals(0x2B2B8E, Shades.rgb(gradient, true, KindColors.DEFAULTS, 0));
    }

    @Test
    void aContrastRatioIsWcags() {
        assertEquals(21, Contrast.ratio(0xFFFFFF, 0x000000), 1e-9);
        assertEquals(Contrast.ratio(0x55551C, 0xC6C6C6), Contrast.ratio(0xC6C6C6, 0x55551C));
    }

    @Test
    void plainTextHasNoShade() {
        assertThrows(IllegalArgumentException.class, () -> Shades.rgb(Paint.PLAIN, false, KindColors.DEFAULTS, 0));
    }
}
