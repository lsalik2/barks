package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.BubblePainter;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.TabLook;
import org.junit.jupiter.api.Test;

/**
 * A skin's style: its text as the file says, its name tab's colour from the tab art or else the text, its bubbles painted
 * by {@link SkinPainter}; and a skin, which keeps its own copy of a picture it fits.
 */
class SkinStyleTest {
    private static final int SIZE = 16;
    private static final String PLAIN = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#C0102030", "shadow": true, "light": true, "centered": false}}""";
    private static final String TABBED = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "tab": {"x": 0, "y": 9, "width": 7, "height": 7, "corner": 2, "inset": 2, "overlap": 1, "text": "#FFEE00"},
             "text": {"color": "#202020"}}""";

    @Test
    void theTextIsTheSkins() {
        Skin skin = skin(PLAIN);
        SkinStyle style = new SkinStyle(skin);
        assertSame(skin, style.skin());
        assertEquals(0xC0102030, style.textColor());
        assertTrue(style.textShadow());
        assertTrue(style.lightBackground());
        assertFalse(style.centredText());
        SkinStyle defaults = new SkinStyle(skin(TABBED));
        assertEquals(0xFF202020, defaults.textColor());
        assertFalse(defaults.textShadow());
        assertFalse(defaults.lightBackground());
        assertTrue(defaults.centredText());
    }

    @Test
    void theTabsNameIsInTheTabArtsColourOrElseTheTexts() {
        TabLook drawn = new SkinStyle(skin(TABBED)).tab();
        assertEquals(0xFFFFEE00, drawn.nameColor());
        assertFalse(drawn.capitals());
        TabLook barks = new SkinStyle(skin(PLAIN)).tab();
        assertEquals(0xC0102030, barks.nameColor());
        assertFalse(barks.capitals());
        // Barks's own tab sits 6 in and over the box's top 4 rows
        assertEquals(6, barks.inset());
        assertEquals(4, barks.overlap());
    }

    @Test
    void itPaintsWithTheSkinPainter() {
        for (String json : List.of(PLAIN, TABBED)) {
            Skin skin = skin(json);
            SkinStyle style = new SkinStyle(skin);
            BubbleBox box = BubbleBox.of(3, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f).withTab(20);
            List<int[]> painted = new ArrayList<>();
            List<int[]> expected = new ArrayList<>();
            BubbleMetrics metrics = style.paint(box, recorder(painted));
            assertEquals(SkinPainter.paint(skin, box, recorder(expected)), metrics);
            assertEquals(1, painted.size());
            assertTrue(Arrays.equals(expected.getFirst(), painted.getFirst()));
        }
    }

    @Test
    void aSkinKeepsItsOwnCopyOfThePicture() {
        int[] argb = sheet();
        Skin skin = new Skin(Identifier.fromNamespaceAndPath("test", "skin"), spec(PLAIN), SIZE, SIZE, argb);
        argb[3] = 0;
        assertEquals(0xFF000003, skin.pixel(3, 0));
        assertEquals(SIZE, skin.width());
        assertEquals(SIZE, skin.height());
        assertEquals(Identifier.fromNamespaceAndPath("test", "skin"), skin.id());
    }

    @Test
    void aClearPixelIsZero() {
        int[] argb = sheet();
        argb[5] = 0x00FFFFFF;
        Skin skin = new Skin(Identifier.fromNamespaceAndPath("test", "skin"), spec(PLAIN), SIZE, SIZE, argb);
        assertEquals(0, skin.pixel(5, 0));
    }

    @Test
    void aSkinRefusesAPictureItDoesNotFit() {
        Identifier id = Identifier.fromNamespaceAndPath("test", "skin");
        // too few pixels for its size
        assertThrows(IllegalArgumentException.class, () -> new Skin(id, spec(PLAIN), SIZE, SIZE, new int[SIZE]));
        // a picture too small for the tail
        assertThrows(IllegalArgumentException.class, () -> new Skin(id, spec(PLAIN), 10, 10, new int[100]));
    }

    /** A painter that keeps each image it is handed. */
    private static BubblePainter recorder(List<int[]> images) {
        return new BubblePainter() {
            @Override
            public void fill(int x0, int y0, int x1, int y1, int argb) {
                throw new AssertionError("a skin paints one image, not rectangles");
            }

            @Override
            public void image(int x, int y, int width, int height, int[] argb) {
                int[] whole = Arrays.copyOf(argb, argb.length + 4);
                whole[argb.length] = x;
                whole[argb.length + 1] = y;
                whole[argb.length + 2] = width;
                whole[argb.length + 3] = height;
                images.add(whole);
            }
        };
    }

    private static Skin skin(String json) {
        return new Skin(Identifier.fromNamespaceAndPath("test", "skin"), spec(json), SIZE, SIZE, sheet());
    }

    private static SkinSpec spec(String json) {
        return SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
    }

    /** A 16x16 picture whose every pixel is opaque, numbered from the top left. */
    private static int[] sheet() {
        int[] argb = new int[SIZE * SIZE];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | i;
        }
        return argb;
    }
}
