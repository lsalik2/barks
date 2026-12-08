package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinChoice;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

/**
 * A skinned bubble's look as the renderer makes it: one image and no rectangles, trimmed to its painted rows, the picked
 * reply's shade over all of it, its tab's name only once the tab is painted, its art above the box kept as room from the
 * start, its frame moving only for a skin in frames and taken round them, and a bubble whose image would be too big drawn
 * in the player's style.
 */
class SkinnedLookTest {
    private static final int SIZE = 16;
    /** A 9x9 box whose top row is overhang above its outline, and a 5x3 tail. */
    private static final String OVERHANG = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "outline": {"left": 0, "top": 1, "right": 0, "bottom": 0},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}}""";
    /** A 7x7 box and a 5x3 tail in two frames, each 3 ticks long, stacked down the 16x16 picture. */
    private static final String FRAMES = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 7, "height": 7, "corner": 2},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"},
             "animation": {"frames": 2, "frame_time": 3}}""";

    @Test
    void aSkinPaintsOneImageAndNoRectangles() {
        SkinStyle style = style(OVERHANG);
        Painted look = BubbleRenderer.paint(style, box(true), true, false, 0, null);
        assertSame(style, look.style());
        assertNotNull(look.image());
        assertEquals(List.of(), look.rects());
        Painted reply = BubbleRenderer.paint(style, box(false), true, true, 0, null);
        Painted picked = BubbleRenderer.paint(style, box(false), true, true, ReplyLayout.PICKED_SHADE, null);
        assertEquals(List.of(), picked.marks(), "a skin lays the shade over its own image, so it has no marks");
        assertEquals(reply.image().argb().length, picked.image().argb().length);
        assertTrue(!Arrays.equals(reply.image().argb(), picked.image().argb()), "the picked reply's image is shaded");
        assertTrue(BubbleRenderer.paint(Styles.of(BubbleStyleKind.DEFAULT), box(true), true, false, 0, null).image() == null,
                "a built-in style paints rectangles, as before");
    }

    @Test
    void thePickedShadeCoversTheArtAboveTheBox() {
        SkinStyle style = style(OVERHANG, 0xFFC08040); // every pixel of the picture one warm colour
        Painted reply = BubbleRenderer.paint(style, box(false), true, true, 0, null);
        Painted picked = BubbleRenderer.paint(style, box(false), true, true, ReplyLayout.PICKED_SHADE, null);
        int x = reply.width() / 2;
        int art = pixel(reply.image(), x, -1);
        int shaded = pixel(picked.image(), x, -1);
        assertEquals(0xFF, ARGB.alpha(art), "the overhang's row above the box is painted");
        assertTrue(ARGB.red(shaded) < ARGB.red(art) && ARGB.green(shaded) < ARGB.green(art)
                        && ARGB.blue(shaded) < ARGB.blue(art),
                "the picked reply's shade darkens it too: " + Integer.toHexString(art) + " to " + Integer.toHexString(shaded));
    }

    @Test
    void aBubbleShowingOnlyItsTailIsTrimmedToTheTailsRows() {
        SkinStyle style = style(OVERHANG);
        Painted open = BubbleRenderer.paint(style, box(true), true, false, 0, null);
        assertEquals(-1, open.image().y(), "the open box's image starts at its overhang");
        Painted tail = BubbleRenderer.paint(style, tailOnly(0.5f), true, false, 0, null);
        Image image = tail.image();
        assertTrue(image.height() > 0 && image.y() >= tail.height() - 1,
                "only the tail's rows that show, from below the box's top: " + image.y() + " to " + (image.y() + image.height()));
        assertEquals(tail.bottom(), image.y() + image.height(), "down to the tail's tip");
        for (int row = 0; row < image.height(); row++) {
            int[] pixels = Arrays.copyOfRange(image.argb(), row * image.width(), (row + 1) * image.width());
            assertTrue(Arrays.stream(pixels).anyMatch(p -> p != 0), "row " + row + " has something painted");
        }
        assertEquals(0, BubbleRenderer.paint(style, tailOnly(0f), true, false, 0, null).image().height(),
                "nothing of the tail shows yet");
    }

    @Test
    void anImageIsTrimmedToItsPaintedRows() {
        int[] argb = {0, 0, 0, 1, 0, 2, 0, 0, 3, 0, 0, 0};
        Image trimmed = Image.trimmed(4, -2, 3, 4, argb);
        assertEquals(List.of(4, -1, 3, 2), List.of(trimmed.x(), trimmed.y(), trimmed.width(), trimmed.height()));
        assertArrayEquals(new int[] {1, 0, 2, 0, 0, 3}, trimmed.argb());
        int[] whole = {1, 0, 0, 2};
        assertSame(whole, Image.trimmed(0, 0, 2, 2, whole).argb(), "nothing to trim, so nothing is copied");
        assertEquals(0, Image.trimmed(0, 0, 2, 2, new int[4]).height());
    }

    @Test
    void aSkinsArtAboveTheBoxIsRoomButNeverATab() {
        SkinStyle style = style(OVERHANG);
        Painted plain = BubbleRenderer.paint(style, box(true), true, false, 0, null);
        assertNull(plain.tabText());
        assertEquals(-1, plain.top(), "the overhang's row above the box is room in the stack");
        assertEquals(-1, BubbleRenderer.paint(style, tailOnly(0.5f), true, false, 0, null).top(),
                "kept while only the tail shows, so the stack doesn't jump when the box does");
        Painted tabbed = BubbleRenderer.paint(style, box(true).withTab(30), true, false, 0, "Brann");
        assertNotNull(tabbed.tabText());
        assertTrue(tabbed.top() < -1, "the tab reaches higher than the overhang: " + tabbed.top());
        // the tab isn't painted while its box opens, though the overhang is: no name, and the tab's room from the start
        BubbleBox opening = new BubbleBox(20, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                0.5f, 1f, 1f, false, 30);
        Painted half = BubbleRenderer.paint(style, opening, true, false, 0, "Brann");
        assertNull(half.tabText(), "no name on a tab that isn't painted");
        assertEquals(tabbed.top(), half.top());
        Painted gone = BubbleRenderer.paint(style, box(true).withTab(30).withTabGone(true), true, false, 0, null);
        assertNull(gone.tabText());
        assertEquals(-1, gone.top(), "a box the tab left keeps only its overhang's room");
    }

    @Test
    void onlyASkinInFramesMovesItsArtFrame() {
        assertEquals(0, BubbleRenderer.artFrame(Styles.of(BubbleStyleKind.PARCHMENT), 40f, false), "a built-in style");
        assertEquals(0, BubbleRenderer.artFrame(style(OVERHANG), 40f, false), "a still skin");
        SkinStyle frames = style(FRAMES);
        assertEquals(0, BubbleRenderer.artFrame(frames, 2.9f, false));
        assertEquals(1, BubbleRenderer.artFrame(frames, 3f, false));
        assertEquals(1, BubbleRenderer.artFrame(frames, 40f, false), "the 13th frame shown, taken round the skin's 2");
        assertEquals(0, BubbleRenderer.artFrame(frames, 42f, false), "the 14th");
        assertEquals(0, BubbleRenderer.artFrame(frames, 40f, true), "still under reduced motion");
        // a skin of one frame never moves, so its look isn't painted again as time passes
        SkinStyle one = style(FRAMES.replace("\"frames\": 2", "\"frames\": 1"));
        for (float since : new float[] {0f, 3f, 40f, 1e6f}) {
            assertEquals(0, BubbleRenderer.artFrame(one, since, false), "one frame, " + since + " ticks in");
        }
        Painted first = BubbleRenderer.paint(frames, box(true).withArtFrame(0), true, false, 0, null);
        Painted second = BubbleRenderer.paint(frames, box(true).withArtFrame(1), true, false, 0, null);
        assertTrue(!Arrays.equals(first.image().argb(), second.image().argb()), "each frame is painted from its own art");
    }

    /** A 9x9 box and a 5x3 tail, with a padding of 32 round the text. */
    private static final String PADDED = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"},
             "padding": 32}""";

    @Test
    void aBubbleTooBigForItsSkinIsDrawnInThePlayersStyleAndLoggedOnce() {
        ClientConfig before = BarksConfig.client();
        Skins skinsBefore = Skins.current();
        Log log = new Log();
        try {
            ClientConfig parchment = new ClientConfig();
            parchment.style = BubbleStyleKind.PARCHMENT;
            BarksConfig.setClient(parchment);
            Skins.set(Skins.build(List.of(), List.of(), problem -> { }));
            SkinStyle padded = style(PADDED, "test:too_big");
            // 448 pixels of text and 32 of padding on either side make an image 512 wide, which is painted
            Painted fits = BubbleRenderer.paint(padded, wide(448), true, false, 0, null);
            assertSame(padded, fits.style());
            assertEquals(SkinPainter.MAX_IMAGE, fits.image().width());
            // 2 pixels more pass 512, so the bubble is drawn in the player's style, with no image; twice, but logged once
            for (int paint = 0; paint < 2; paint++) {
                Painted tooBig = BubbleRenderer.paint(padded, wide(450), true, false, 0, null);
                assertSame(Styles.of(BubbleStyleKind.PARCHMENT), tooBig.style(), "paint " + paint);
                assertNull(tooBig.image(), "paint " + paint);
                assertTrue(!tooBig.rects().isEmpty(), "Parchment paints its rectangles, paint " + paint);
                assertEquals(BubbleRenderer.paint(Styles.of(BubbleStyleKind.PARCHMENT), wide(450), true, false, 0, null).rects(),
                        tooBig.rects(), "as Parchment paints that box, paint " + paint);
            }
            assertEquals(List.of("WARN Barks skin test:too_big would paint a 514\u00d775 bubble, over 512\u00d7512; drawn in the "
                    + "player's style"), log.lines);
        } finally {
            log.detach();
            BarksConfig.setClient(before);
            Skins.set(skinsBefore);
        }
    }

    @Test
    void aBubbleTooBigForItsSkinWearsAPacksRedrawOfThePlayersStyleOrElseBarkssOwn() {
        ClientConfig before = BarksConfig.client();
        Skins skinsBefore = Skins.current();
        Log log = new Log();
        try {
            ClientConfig pixel = new ClientConfig();
            pixel.style = BubbleStyleKind.PIXEL;
            BarksConfig.setClient(pixel);
            int[] argb = new int[SIZE * SIZE];
            Arrays.fill(argb, 0xFF808080);
            SkinSpec redrawn = SkinSpec.parse(JsonParser.parseString(PADDED)).getOrThrow();
            Skins.set(Skins.build(List.of(new Skins.Loaded(Identifier.fromNamespaceAndPath("barks", "pixel"), "test", redrawn, SIZE, SIZE,
                    argb)), List.of(), problem -> { }));
            BubbleStyle redraw = SkinChoice.look(Skins.current(), Identifier.fromNamespaceAndPath("barks", "pixel")).orElseThrow();
            assertTrue(redraw instanceof SkinStyle, "the pack redraws Pixel: " + redraw);
            // a skin too big for a bubble whose redraw of the player's style fits it: the redraw
            Painted inRedraw = BubbleRenderer.paint(style(PADDED.replace("\"padding\": 32", "\"padding\": 64"), "test:too_big_for_redraw"),
                    wide(400), true, false, 0, null);
            assertSame(redraw, inRedraw.style());
            assertNotNull(inRedraw.image());
            // the redraw itself too big: Pixel as Barks draws it
            Painted own = BubbleRenderer.paint(redraw, wide(450), true, false, 0, null);
            assertSame(Styles.of(BubbleStyleKind.PIXEL), own.style());
            assertNull(own.image());
            assertEquals(2, log.lines.size(), log.lines.toString());
            assertTrue(log.lines.get(1).startsWith("WARN Barks skin barks:pixel would paint a 514\u00d7"), log.lines.toString());
        } finally {
            log.detach();
            BarksConfig.setClient(before);
            Skins.set(skinsBefore);
        }
    }

    /** An open, unlit box round {@code width} by 9 pixels of text, with a tail. */
    private static BubbleBox wide(int width) {
        return BubbleBox.of(width, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
    }

    /** Collects what the barks logger logs while it is attached. */
    private static final class Log extends AbstractAppender {
        final List<String> lines = new CopyOnWriteArrayList<>();

        Log() {
            super("SkinnedLookTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            ((Logger) LogManager.getLogger("barks")).addAppender(this);
        }

        void detach() {
            ((Logger) LogManager.getLogger("barks")).removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            lines.add(event.getLevel() + " " + event.getMessage().getFormattedMessage());
        }
    }

    /** An open, unlit box round 20 by 9 pixels of text, with a tail or not. */
    private static BubbleBox box(boolean tail) {
        return BubbleBox.of(20, 9, BarkShape.SPEECH, tail, OptionalInt.empty(), 0.35f);
    }

    /** The box with only its tail showing, this much of it. */
    private static BubbleBox tailOnly(float reveal) {
        return new BubbleBox(20, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 1f, 1f, reveal,
                true, 0);
    }

    /** The pixel of an image at a place in box coordinates. */
    private static int pixel(Image image, int x, int y) {
        return image.argb()[(y - image.y()) * image.width() + x - image.x()];
    }

    /** A skin whose 16x16 picture is a ramp of greys, each pixel a shade lighter than the one before. */
    private static SkinStyle style(String json) {
        int[] argb = new int[SIZE * SIZE];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | i * 0x010101;
        }
        return style(json, argb);
    }

    /** A skin whose 16x16 picture is one colour. */
    private static SkinStyle style(String json, int color) {
        int[] argb = new int[SIZE * SIZE];
        Arrays.fill(argb, color);
        return style(json, argb);
    }

    private static SkinStyle style(String json, int[] argb) {
        return style(json, argb, "test:skin");
    }

    /** A skin of this id whose 16x16 picture is a ramp of greys. */
    private static SkinStyle style(String json, String id) {
        int[] argb = new int[SIZE * SIZE];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | i * 0x010101;
        }
        return style(json, argb, id);
    }

    private static SkinStyle style(String json, int[] argb, String id) {
        SkinSpec spec = SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
        return new SkinStyle(new Skin(Identifier.parse(id), spec, SIZE, SIZE, argb));
    }
}
