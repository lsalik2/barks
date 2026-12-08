package net.slk.barks.client.render;

import static net.slk.barks.client.render.BubbleRenderer.PIXEL;
import static net.slk.barks.client.render.BubbleRenderer.VIEW_MARGIN;
import static net.slk.barks.client.render.BubbleRenderer.outOfView;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.Arrays;
import java.util.OptionalInt;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

class OutOfViewTest {
    /** A 70 degree view, the game's default, reaches tan(35 degrees) up and down. */
    private static final double HALF_HEIGHT = Math.tan(Math.toRadians(35));
    /** On a 16:9 window it reaches that times 16/9 to either side. */
    private static final double HALF_WIDTH = HALF_HEIGHT * 16 / 9;
    /** A little, against rounding at the margin's edge. */
    private static final double EPSILON = 1e-3;
    /** How far off the bubbles below stand, in blocks. */
    private static final double DEPTH = 4;
    /** A 9x9 box with its outline 2 pixels in from its art's left and right sides, so 2 columns of overhang either side. */
    private static final String SIDE_OVERHANG = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "outline": {"left": 2, "top": 0, "right": 2, "bottom": 0},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}}""";

    private static boolean out(double left, double bottom, double right, double top) {
        return outOfView(left, bottom, right, top, HALF_WIDTH, HALF_HEIGHT, VIEW_MARGIN);
    }

    @Test
    void aRectangleInTheMiddleIsInView() {
        assertFalse(out(-0.2, -0.1, 0.2, 0.1));
    }

    @Test
    void aRectangleReachingIntoTheViewIsInView() {
        assertFalse(out(HALF_WIDTH - 0.01, 0, HALF_WIDTH + 1, 0.2)); // its left edge just inside the right side
        assertFalse(out(-HALF_WIDTH - 1, 0, -HALF_WIDTH + 0.01, 0.2));
        assertFalse(out(0, HALF_HEIGHT - 0.01, 0.2, HALF_HEIGHT + 1));
        assertFalse(out(0, -HALF_HEIGHT - 1, 0.2, -HALF_HEIGHT + 0.01));
        assertFalse(out(-5, -5, 5, 5)); // bigger than the view on every side
    }

    @Test
    void aRectangleWithinTheMarginIsInView() {
        double edge = VIEW_MARGIN - EPSILON;
        assertFalse(out(HALF_WIDTH + edge, 0, HALF_WIDTH + 1, 0.2));
        assertFalse(out(-HALF_WIDTH - 1, 0, -HALF_WIDTH - edge, 0.2));
        assertFalse(out(0, HALF_HEIGHT + edge, 0.2, HALF_HEIGHT + 1));
        assertFalse(out(0, -HALF_HEIGHT - 1, 0.2, -HALF_HEIGHT - edge));
    }

    @Test
    void aRectangleWhollyPastTheMarginOnAnySideIsOutOfView() {
        double edge = VIEW_MARGIN + EPSILON;
        assertTrue(out(HALF_WIDTH + edge, 0, HALF_WIDTH + 1, 0.2)); // to the right
        assertTrue(out(-HALF_WIDTH - 1, 0, -HALF_WIDTH - edge, 0.2)); // to the left
        assertTrue(out(0, HALF_HEIGHT + edge, 0.2, HALF_HEIGHT + 1)); // above
        assertTrue(out(0, -HALF_HEIGHT - 1, 0.2, -HALF_HEIGHT - edge)); // below
        assertTrue(out(HALF_WIDTH + edge, HALF_HEIGHT + edge, HALF_WIDTH + 1, HALF_HEIGHT + 1)); // past a corner
    }

    @Test
    void theViewIsWiderThanItIsTall() {
        // Past the height's reach and the margin, but within the width's: in view to the side, out of it above.
        double from = HALF_HEIGHT + VIEW_MARGIN + 0.05;
        double to = from + 0.1;
        assertFalse(out(from, 0, to, 0.2));
        assertTrue(out(0, from, 0.2, to));
    }

    @Test
    void aBubbleIsInViewWhileItsEdgeAndMotionReachIntoIt() {
        Painted look = BubbleRenderer.paint(Styles.of(BubbleStyleKind.DEFAULT), box(), true, false, 0, null);
        assertNull(look.image(), "a built-in style paints rectangles");
        double across = pastRightSide(look, 4); // its box 4 font pixels past the view's right side and its margin
        assertTrue(bubbleOut(look, 0, across), "with nothing past its box, it is out of view");
        assertTrue(bubbleOut(look, 3, across), "3 pixels of reach don't come back into the view");
        assertFalse(bubbleOut(look, 5, across), "5 do");
        assertFalse(bubbleOut(look, 16, across), "a 16 pixel edge does");
        assertTrue(bubbleOut(look, 16, pastRightSide(look, 17)), "a 16 pixel edge 17 pixels past doesn't");
    }

    @Test
    void aBubbleIsMeasuredAtThePlayersBubbleSize() {
        Painted look = BubbleRenderer.paint(Styles.of(BubbleStyleKind.DEFAULT), box(), true, false, 0, null);
        assertTrue(look.tipX() + 0.5 > 4, "its tail's tip is more than 4 pixels from its box's left edge: " + look.tipX());
        // At the full size, its box's left edge 2 font pixels inside the view's right side and its margin.
        double across = pastRightSide(look, -2, PIXEL);
        assertFalse(bubbleOut(look, 0, across, PIXEL), "at the full size, its box reaches 2 pixels into the view");
        assertTrue(bubbleOut(look, 0, across, PIXEL / 2), "at half size, its box stops short of the view");
        // Its reach is in font pixels too, so it is half as far at half size.
        double half = pastRightSide(look, 4, PIXEL / 2);
        assertTrue(bubbleOut(look, 3, half, PIXEL / 2), "3 half-size pixels of reach don't come back into the view");
        assertFalse(bubbleOut(look, 5, half, PIXEL / 2), "5 do");
    }

    @Test
    void theMarginGrowsWithTheBubbleSizeOver100Percent() {
        // The margin covers motion that isn't measured, such as a shiver, which is in font pixels: at 150% it reaches half as
        // far again, so the margin does too. Under 100% it stays as it is.
        Painted look = BubbleRenderer.paint(Styles.of(BubbleStyleKind.DEFAULT), box(), true, false, 0, null);
        double past = VIEW_MARGIN * 1.25; // the box's left edge this far past the view's right side, at a depth of 1
        assertTrue(boxPast(look, past, PIXEL), "at 100%, a box a quarter of the margin past it is out of view");
        assertFalse(boxPast(look, past, PIXEL * 1.5f), "at 150%, the margin is half as wide again, and the box is in view");
        assertTrue(boxPast(look, VIEW_MARGIN * 1.55, PIXEL * 1.5f), "but not past that");
        assertTrue(boxPast(look, past, PIXEL * 0.75f), "at 75%, the margin is as at 100%");
        assertFalse(boxPast(look, VIEW_MARGIN * 0.9, PIXEL * 0.5f), "and at 50% too");
    }

    @Test
    void aBubbleIsInViewWhileItsSkinsOverhangReachesIntoIt() {
        Painted look = BubbleRenderer.paint(skin(SIDE_OVERHANG), box(), true, false, 0, null);
        Image image = look.image();
        assertNotNull(image, "a skin paints an image");
        assertEquals(-2, image.x(), "its art starts 2 columns left of its box");
        assertEquals(look.width() + 2, image.x() + image.width(), "and ends 2 right of it");
        // Its box's right edge 1 font pixel past the view's left side and its margin: its overhang reaches back in.
        double across = -(HALF_WIDTH + VIEW_MARGIN) * DEPTH - (1 + look.width() - look.tipX() - 0.5) * PIXEL;
        assertFalse(bubbleOut(look, 0, across), "2 columns of overhang reach 1 pixel back into the view");
        double further = across - 2 * PIXEL;
        assertTrue(bubbleOut(look, 0, further), "3 pixels past, they don't");
        assertFalse(bubbleOut(look, 2, further), "with 2 pixels of reach past its art, they do");
    }

    @Test
    void aViewOfNoKnownSizeLeavesNothingOut() {
        // A window of no height gives an endless width, or none that can be told when it has no width either.
        assertFalse(outOfView(100, 0, 101, 0.2, Double.POSITIVE_INFINITY, HALF_HEIGHT, VIEW_MARGIN));
        assertFalse(outOfView(100, 100, 101, 101, Double.NaN, Double.NaN, VIEW_MARGIN));
    }

    /**
     * Whether a bubble at its full size, {@link #DEPTH} off, its bottom edge level with the middle of the view and its tail's
     * tip {@code across} blocks to the right of it, is out of view with {@code reach} pixels past its box and its art.
     */
    private static boolean bubbleOut(Painted look, float reach, double across) {
        return bubbleOut(look, reach, across, PIXEL);
    }

    /** Whether a bubble is out of view as the other {@code bubbleOut} says, with a font pixel this size in the world. */
    private static boolean bubbleOut(Painted look, float reach, double across, float pixel) {
        return outOfView(look, 1f, reach, pixel, across, 0, DEPTH, HALF_WIDTH, HALF_HEIGHT);
    }

    /**
     * Whether a bubble with nothing past its box, {@link #DEPTH} off, its bottom edge level with the middle of the view, is out
     * of view with its box's left edge {@code past} the view's right side at a depth of 1, with a font pixel this size.
     */
    private static boolean boxPast(Painted look, double past, float pixel) {
        double across = (HALF_WIDTH + past) * DEPTH + (look.tipX() + 0.5) * pixel;
        return bubbleOut(look, 0, across, pixel);
    }

    /** Where to put a bubble's tail tip, in blocks across, for its box's left edge to be this many pixels past the right side. */
    private static double pastRightSide(Painted look, double pixels) {
        return pastRightSide(look, pixels, PIXEL);
    }

    /** Where to put a bubble's tail tip, as the other {@code pastRightSide} says, with a font pixel this size in the world. */
    private static double pastRightSide(Painted look, double pixels, float pixel) {
        return (HALF_WIDTH + VIEW_MARGIN) * DEPTH + (pixels + look.tipX() + 0.5) * pixel;
    }

    /** A speech bubble's open box with a tail, round a 20 by 9 pixel text. */
    private static BubbleBox box() {
        return BubbleBox.of(20, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
    }

    /** A skin of a 16x16 picture all one opaque grey. */
    private static SkinStyle skin(String json) {
        int[] argb = new int[16 * 16];
        Arrays.fill(argb, 0xFF808080);
        SkinSpec spec = SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
        return new SkinStyle(new Skin(Identifier.parse("test:skin"), spec, 16, 16, argb));
    }
}
