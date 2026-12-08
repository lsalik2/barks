package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.style.BubbleStylesTest.RasterPainter;
import org.junit.jupiter.api.Test;

/**
 * Fitting a skin's art to a bubble ({@link SkinPainter}), on a made-up picture whose every pixel's colour says where on
 * the picture it is, so a test can say which art pixel landed where: the box's corners as drawn, its edges and middle
 * repeating, the overhang outside the outline, the tail, the name tab with and without art, the tint, and the one image
 * the painter is handed; and Barks's shapes and edges cut into the art, the art of a shape, an edge or a reply in place of
 * Barks's, the gold band, the shade and the frames.
 */
class SkinPainterTest {
    /** The test picture's width and height. */
    private static final int SHEET = 64;
    /** The tail art's top row, half see-through at its second pixel: the box shows through it. */
    private static final int HALF = 0x80000000 | px(21, 0) & 0xFFFFFF;

    /** A 9x9 box with corners of 3, and a 7x4 tail whose top row lies over the box's bottom row. */
    private static final String BOX9 = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 20, "y": 0, "width": 7, "height": 4, "overlap": 1},
             "text": {"color": "#202020"}}""";
    /** A 10x8 box whose corners differ on each side: 2 on the left, 3 at the top, 4 on the right and 1 at the bottom. */
    private static final String UNEVEN = """
            {"texture": "test:sheet",
             "box": {"x": 30, "y": 0, "width": 10, "height": 8, "corner": {"left": 2, "top": 3, "right": 4, "bottom": 1}},
             "tail": {"x": 20, "y": 0, "width": 7, "height": 4},
             "text": {"color": "#202020"}}""";
    /** A 13x13 box with corners of 6, so a middle of 1, and a padding of 1. */
    private static final String BIG = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 10, "width": 13, "height": 13, "corner": 6},
             "tail": {"x": 20, "y": 0, "width": 7, "height": 4},
             "text": {"color": "#202020"},
             "padding": 1}""";
    /** A 13x13 box with corners of 5 whose outer 2 pixels on every side are a drawn shadow ring, outside the outline. */
    private static final String RING = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 30, "width": 13, "height": 13, "corner": 5},
             "outline": 2,
             "tail": {"x": 20, "y": 0, "width": 7, "height": 4},
             "text": {"color": "#202020"}}""";
    /** {@link #BOX9} with a 9x12 tab whose corners are 3 at the sides and 2 at the top and bottom, 4 in, over 2 rows. */
    private static final String TABBED = with(BOX9, """
            "tab": {"x": 40, "y": 20, "width": 9, "height": 12, "corner": {"left": 3, "top": 2, "right": 3, "bottom": 2},
                    "inset": 4, "overlap": 2, "text": "#FFEE00"}""");

    /** The box art of {@link #BOX9}, {@link #UNEVEN} and {@link #BIG}, and the tail of {@link #BOX9}, as parts write them. */
    private static final String BOX9_BOX = "{\"x\": 0, \"y\": 0, \"width\": 9, \"height\": 9, \"corner\": 3}";
    private static final String UNEVEN_BOX = "{\"x\": 30, \"y\": 0, \"width\": 10, \"height\": 8, "
            + "\"corner\": {\"left\": 2, \"top\": 3, \"right\": 4, \"bottom\": 1}}";
    private static final String BIG_BOX = "{\"x\": 0, \"y\": 10, \"width\": 13, \"height\": 13, \"corner\": 6}";
    private static final String TAIL9 = "{\"x\": 20, \"y\": 0, \"width\": 7, \"height\": 4, \"overlap\": 1}";
    /** Two more tails: 5x3 over the box's bottom row, and 3x5 over its bottom 2. */
    private static final String TAIL_A = "{\"x\": 50, \"y\": 0, \"width\": 5, \"height\": 3}";
    private static final String TAIL_B = "{\"x\": 50, \"y\": 10, \"width\": 3, \"height\": 5, \"overlap\": 2}";
    /**
     * {@link #BOX9} with art for three shapes and three edges, some with a box and a tail, some with only one, padded by 3
     * as {@link #BOX9} is, so its boxes are sized as {@link #plainSkin}'s; without it, the padding would clear the biggest
     * corners, {@link #BIG}'s.
     */
    private static final String PARTS = with(BOX9, """
            "padding": 3,
            "shapes": {"shout": {"box": %s}, "thought": {"tail": %s}, "whisper": {"box": %s, "tail": %s}},
            "edges": {"spiky": {"box": %s, "tail": %s}, "wobbly": {"box": %s}, "droopy": {"tail": %s}}"""
            .formatted(UNEVEN_BOX, TAIL_A, UNEVEN_BOX, TAIL_A, BIG_BOX, TAIL_B, BIG_BOX, TAIL_B));

    @Test
    void cornersAreCopiedExactly() {
        Fit fit = paint(skin(BOX9), box(20, 8, false));
        assertEquals(26, fit.metrics().width());
        assertEquals(14, fit.metrics().height());
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 3; i++) {
                assertEquals(px(i, j), fit.at(i, j), "top left");
                assertEquals(px(6 + i, j), fit.at(23 + i, j), "top right");
                assertEquals(px(i, 6 + j), fit.at(i, 11 + j), "bottom left");
                assertEquals(px(6 + i, 6 + j), fit.at(23 + i, 11 + j), "bottom right");
            }
        }
    }

    @Test
    void edgesAndMiddleRepeatAndNeverStretch() {
        // The art is 9 across with a middle of 3: boxes narrower than it, as wide and wider, ending on a tile and mid-tile.
        for (int textWidth : new int[] {1, 2, 3, 4, 5, 20}) {
            for (int textHeight : new int[] {1, 3, 4, 8}) {
                Fit fit = paint(skin(BOX9), box(textWidth, textHeight, false));
                int w = 3 + textWidth + 3;
                int h = 3 + textHeight + 3;
                assertEquals(w, fit.metrics().width());
                assertEquals(h, fit.metrics().height());
                assertEquals(List.of(0, 0, w, h), fit.painter().bounds());
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        assertEquals(px(slice(x, w, 3, 3, 9), slice(y, h, 3, 3, 9)), fit.at(x, y),
                                textWidth + "x" + textHeight + " at " + x + ", " + y);
                    }
                }
            }
        }
        // a middle 4 across: the art's three middle columns, then its first again, never one of them drawn wider
        Fit fit = paint(skin(BOX9), box(4, 8, false));
        assertEquals(List.of(px(3, 0), px(4, 0), px(5, 0), px(3, 0)),
                List.of(fit.at(3, 0), fit.at(4, 0), fit.at(5, 0), fit.at(6, 0)));
    }

    @Test
    void unevenCornersPerSide() {
        Fit fit = paint(skin(UNEVEN), box(9, 5, false));
        int w = 2 + 9 + 4;
        int h = 3 + 5 + 1;
        assertEquals(w, fit.metrics().width());
        assertEquals(h, fit.metrics().height());
        assertEquals(2, fit.metrics().textX());
        assertEquals(3, fit.metrics().textY());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                assertEquals(px(30 + slice(x, w, 2, 4, 10), slice(y, h, 3, 1, 8)), fit.at(x, y), "at " + x + ", " + y);
            }
        }
        // the right corner's four columns end each row, and the bottom corner's one row ends each column
        assertEquals(List.of(px(36, 0), px(37, 0), px(38, 0), px(39, 0)),
                List.of(fit.at(11, 0), fit.at(12, 0), fit.at(13, 0), fit.at(14, 0)));
        assertEquals(px(39, 7), fit.at(14, 8));
        // the middle's fourth row, then its first again
        assertEquals(px(32, 6), fit.at(2, 6));
        assertEquals(px(32, 3), fit.at(2, 7));
    }

    @Test
    void aTinyLineKeepsWholeCorners() {
        // One pixel of text with a padding of 1 needs a box 3 across, but the corners are 6 on each side: the box is 12
        // across and down, and every corner is whole, the left one's columns and the right one's meeting with no middle.
        // The text sits in the middle of the room left over: 9 across and 2 down.
        Fit fit = paint(skin(BIG), box(1, 8, false));
        assertEquals(12, fit.metrics().width());
        assertEquals(12, fit.metrics().height());
        assertEquals(1 + 9 / 2, fit.metrics().textX());
        assertEquals(1 + 2 / 2, fit.metrics().textY());
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 12; x++) {
                assertEquals(px(x < 6 ? x : x + 1, 10 + (y < 6 ? y : y + 1)), fit.at(x, y), "at " + x + ", " + y);
            }
        }
        // the thinking dots' one row of text, and no text at all, keep the corners whole too
        for (int[] text : new int[][] {{1, 1}, {0, 0}}) {
            Fit dots = paint(skin(BIG), box(text[0], text[1], false));
            assertEquals(12, dots.metrics().width());
            assertEquals(12, dots.metrics().height());
            assertEquals(px(5, 15), dots.at(5, 5));
            assertEquals(px(7, 17), dots.at(6, 6));
        }
    }

    @Test
    void aShortLineSitsInTheMiddleOfCornersBiggerThanIt() {
        // BIG's corners make the box at least 12 across and down, more than a padding of 1 round a short line needs: the
        // room left over is split either side of the text, across and down, and with the room a tab widens the box by.
        for (int[] text : new int[][] {{4, 8}, {1, 8}, {3, 1}, {4, 8, 30}}) {
            BubbleBox box = box(text[0], text[1], false);
            BubbleMetrics m = paint(skin(BIG), text.length > 2 ? box.withTab(text[2]) : box).metrics();
            int left = m.textX();
            int right = m.width() - (m.textX() + text[0]);
            int above = m.textY();
            int below = m.height() - (m.textY() + text[1]);
            String what = text[0] + "x" + text[1] + (text.length > 2 ? " under a tab" : "") + ", in a box " + m.width()
                    + "x" + m.height();
            assertTrue(Math.abs(left - right) <= 1, what + ": " + left + " px left of the text, " + right + " right");
            assertTrue(Math.abs(above - below) <= 1, what + ": " + above + " px above the text, " + below + " below");
        }
        // 1 + 4 + 1 across and 1 + 8 + 1 down, in a box 12 by 12
        BubbleMetrics m = paint(skin(BIG), box(4, 8, false)).metrics();
        assertEquals(List.of(12, 12, 1 + 6 / 2, 1 + 2 / 2), List.of(m.width(), m.height(), m.textX(), m.textY()));
    }

    @Test
    void paddingDefaultsToTheCorners() {
        Fit fit = paint(skin(BOX9), box(20, 8, false));
        assertEquals(3, fit.metrics().textX());
        assertEquals(3, fit.metrics().textY());
        assertEquals(3 + 20 + 3, fit.metrics().width());
        assertEquals(3 + 8 + 3, fit.metrics().height());
        // a padding of its own sizes the box instead
        Fit padded = paint(skin(with(BOX9, "\"padding\": {\"left\": 1, \"top\": 2, \"right\": 4, \"bottom\": 0}")),
                box(20, 8, false));
        assertEquals(1, padded.metrics().textX());
        assertEquals(2, padded.metrics().textY());
        assertEquals(1 + 20 + 4, padded.metrics().width());
        assertEquals(2 + 8, padded.metrics().height());
    }

    @Test
    void theTailHangsCentredAndOverlaps() {
        for (int textWidth : new int[] {20, 21}) {
            Fit fit = paint(skin(BOX9), box(textWidth, 8, true));
            int w = 3 + textWidth + 3;
            int h = 14;
            int x0 = w / 2 - 3;
            assertEquals(10, x0);
            // its top row lies over the box's bottom row, and the rest hangs below
            for (int j = 0; j < 4; j++) {
                for (int i = 0; i < 7; i++) {
                    if (j > 0 || i >= 2 && i <= 5) {
                        assertEquals(px(20 + i, j), fit.at(x0 + i, h - 1 + j), "tail at " + i + ", " + j);
                    }
                }
            }
            // where the tail's art is clear the box shows, and where it is half clear the box shows through it
            int boxBottom = px(slice(x0, w, 3, 3, 9), 8);
            assertEquals(boxBottom, fit.at(x0, h - 1));
            assertEquals(px(slice(x0 + 6, w, 3, 3, 9), 8), fit.at(x0 + 6, h - 1));
            assertEquals(Frame.over(px(slice(x0 + 1, w, 3, 3, 9), 8), HALF), fit.at(x0 + 1, h - 1));
            // nothing beside it below the box
            assertEquals(0, fit.at(x0 - 1, h));
            assertEquals(0, fit.at(x0 + 7, h));
            // its tip is the art's last row, under the box's middle
            assertEquals(w / 2, fit.metrics().tailTipX());
            assertEquals(h + 2, fit.metrics().tailTipY());
            assertEquals(List.of(0, 0, w, h + 3), fit.painter().bounds());
        }
    }

    @Test
    void noTailForRepliesAndScreenSpots() {
        Fit fit = paint(skin(BOX9), box(20, 8, false));
        assertEquals(14, fit.metrics().tailTipY());
        assertEquals(13, fit.metrics().tailTipX());
        assertEquals(List.of(0, 0, 26, 14), fit.painter().bounds());
        // the box's bottom row is the art's, with no tail over it
        for (int x = 0; x < 26; x++) {
            assertEquals(px(slice(x, 26, 3, 3, 9), 8), fit.at(x, 13), "at " + x);
        }
    }

    @Test
    void puffsTailRevealShowsOnlyItsRows() {
        // While only the tail shows, Barks's own tail shows from its tip up: none of its 4 rows, then 1, 2, and all 4. The
        // tail's art does the same from its own tip, its bottom rows as many as Barks's tail shows, and no box.
        float[] reveals = {0f, 0.25f, 0.5f, 1f};
        int[] shown = {0, 1, 2, 4};
        for (int k = 0; k < reveals.length; k++) {
            BubbleBox box = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                    1f, 1f, reveals[k], true, 0);
            Silhouette.Outline barks = Silhouette.outline(26, 14, box, 2, true);
            int barksShown = 0;
            for (int y = 14; y <= barks.tipY; y++) {
                barksShown += barks.tailRowShows(y) ? 1 : 0;
            }
            assertEquals(shown[k], barksShown, "Barks's own tail at " + reveals[k]);
            Fit fit = paint(skin(BOX9), box);
            // the art's rows are 13 to 16
            for (int y = -4; y < 20; y++) {
                for (int x = -4; x < 30; x++) {
                    boolean shows = y > 16 - shown[k] && y <= 16 && x >= 10 && x < 17;
                    assertEquals(shows ? sheet(20 + x - 10, y - 13) : 0, fit.at(x, y),
                            "at " + reveals[k] + ", " + x + ", " + y);
                }
            }
        }
    }

    @Test
    void overhangIsCopiedAndDepthCountsFromTheOutline() {
        // corners of 5 with an outline of 2: 3 of each corner lie inside the box, which pads the text by 3
        Fit fit = paint(skin(RING), box(20, 8, false));
        int w = 3 + 20 + 3;
        int h = 3 + 8 + 3;
        assertEquals(w, fit.metrics().width());
        assertEquals(h, fit.metrics().height());
        assertEquals(3, fit.metrics().textX());
        assertEquals(3, fit.metrics().textY());
        // the box's edge is the outline, the art's third pixel in from each side, with the ring's 2 pixels outside it
        assertEquals(List.of(-2, -2, w + 4, h + 4), fit.painter().bounds());
        assertEquals(px(2, 32), fit.at(0, 0));
        assertEquals(px(10, 40), fit.at(w - 1, h - 1));
        assertEquals(px(0, 30), fit.at(-2, -2));
        assertEquals(px(12, 42), fit.at(w + 1, h + 1));
        // the ring above the box is painted above it
        assertEquals(-2, fit.metrics().top());
        // the ring is copied as drawn at the corners, and repeats along the sides as the edges do
        for (int y = -2; y < h + 2; y++) {
            for (int x = -2; x < w + 2; x++) {
                assertEquals(px(slice(x + 2, w + 4, 5, 5, 13), 30 + slice(y + 2, h + 4, 5, 5, 13)), fit.at(x, y),
                        "at " + x + ", " + y);
            }
        }
    }

    @Test
    void tabArtHoldsTheName() {
        Fit fit = paint(skin(TABBED), box(20, 8, false).withTab(10));
        // 3 + 10 + 3 across and 2 + 8 + 2 down, 4 in from the box's left and over its top 2 rows
        int x0 = 4;
        int y0 = 2 - 12;
        for (int j = 0; j < 12; j++) {
            for (int i = 0; i < 16; i++) {
                assertEquals(px(40 + slice(i, 16, 3, 3, 9), 20 + slice(j, 12, 2, 2, 12)), fit.at(x0 + i, y0 + j),
                        "tab at " + i + ", " + j);
            }
        }
        assertEquals(26, fit.metrics().width());
        assertEquals(y0, fit.metrics().top());
        assertEquals(x0 + 3, fit.metrics().tabX());
        assertEquals(y0 + 2, fit.metrics().tabY());
        assertEquals(y0, fit.painter().y);
        // beside it, the box's top row is the box's art, with nothing above it
        assertEquals(px(3, 0), fit.at(3, 0));
        assertEquals(px(slice(20, 26, 3, 3, 9), 0), fit.at(20, 0));
        assertEquals(0, fit.at(3, -1));
        assertEquals(0, fit.at(20, -1));
        // a box narrower than its tab with its inset either side widens to hold it, and the text block keeps to its
        // middle, whether the skin centres its rows or starts them at the block's left
        Fit narrow = paint(skin(TABBED), box(4, 8, false).withTab(10));
        assertEquals(16 + 2 * 4, narrow.metrics().width());
        assertEquals(3 + (24 - 10) / 2, narrow.metrics().textX());
    }

    @Test
    void withoutTabArtBarksDrawsATabInTheSkinsColours() {
        Fit fit = paint(skin(BOX9), box(20, 8, false).withTab(10));
        // the outline: the box art's outline pixel at the middle of its left side; the fill: the middle piece's centre
        int outline = px(0, 4);
        int fill = px(4, 4);
        // Barks's tab, 1 + 3 + 10 + 3 + 1 across and 1 + 2 + 8 + 1 + 1 down, 6 in and over the box's top 4 rows
        int x0 = 6;
        int y0 = 4 - 13;
        assertEquals(0, fit.at(x0, y0), "the stair corner is cut");
        assertEquals(0, fit.at(x0 + 1, y0));
        assertEquals(0, fit.at(x0, y0 + 1));
        assertEquals(outline, fit.at(x0 + 2, y0));
        assertEquals(outline, fit.at(x0, y0 + 2));
        assertEquals(outline, fit.at(x0 + 17, y0 + 6));
        assertEquals(fill, fit.at(x0 + 9, y0 + 6));
        assertEquals(fill, fit.at(x0 + 9, 2));
        assertEquals(outline, fit.at(x0 + 9, 3), "its bottom row, over the box");
        assertEquals(px(3, 3), fit.at(x0, 3), "the box, under its cut corner");
        // Barks adds no shadow to a skin
        assertEquals(0, fit.at(x0 + 18, y0 + 1));
        assertEquals(y0, fit.metrics().top());
        assertEquals(x0 + 1 + 3, fit.metrics().tabX());
        assertEquals(y0 + 1 + 2, fit.metrics().tabY());
        // the outline pixel is the one at the outline's inset, past the overhang
        Fit ring = paint(skin(RING), box(20, 8, false).withTab(10));
        assertEquals(px(2, 36), ring.at(x0 + 2, y0));
        assertEquals(px(6, 36), ring.at(x0 + 9, y0 + 6));
    }

    @Test
    void noTabUntilTheBoxIsOpen() {
        // Barks's tab is 1 + 3 + 10 + 3 + 1 across, 6 in; the tab art 3 + 10 + 3 across, 4 in
        String[] skins = {BOX9, TABBED};
        int[] tabRoom = {18 + 2 * 6, 16 + 2 * 4};
        for (int k = 0; k < skins.length; k++) {
            Skin skin = skin(skins[k]);
            BubbleBox opening = new BubbleBox(20, 8, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f, BarkEdge.plain(),
                    0, 0.5f, 1f, 1f, false, 10);
            BubbleBox tailOnly = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(),
                    0, 1f, 1f, 1f, true, 10);
            BubbleBox gone = box(20, 8, false).withTab(10).withTabGone(true);
            for (BubbleBox box : List.of(opening, tailOnly, gone)) {
                Fit fit = paint(skin, box);
                assertEquals(0, fit.metrics().top());
                assertEquals(0, fit.metrics().tabX());
                assertEquals(0, fit.metrics().tabY());
                assertTrue(fit.painter().y >= 0, "nothing above the box");
            }
            // a box its tab has moved off keeps its widening as it narrows back
            Fit narrowing = paint(skin, box(4, 8, false).withTab(10).widened(0.5f).withTabGone(true));
            assertEquals(10 + Math.round(0.5f * (tabRoom[k] - 10)), narrowing.metrics().width());
            assertEquals(0, narrowing.metrics().top());
        }
    }

    @Test
    void tintMultipliesOnlyTheMiddle() {
        int tint = 0x8040C0;
        Fit plain = paint(skin(RING), box(20, 8, true));
        Fit tinted = paint(skin(RING), BubbleBox.of(20, 8, BarkShape.SPEECH, true, OptionalInt.of(tint), 0.35f));
        assertEquals(plain.painter().bounds(), tinted.painter().bounds());
        int w = 26;
        int h = 14;
        for (int y = -2; y < h + 5; y++) {
            for (int x = -2; x < w + 2; x++) {
                // the middle piece is 5 in from the art's edge, the art 2 outside the box
                boolean middle = x + 2 >= 5 && x + 2 < w + 4 - 5 && y + 2 >= 5 && y + 2 < h + 4 - 5;
                assertEquals(middle ? multiplied(plain.at(x, y), tint) : plain.at(x, y), tinted.at(x, y),
                        "at " + x + ", " + y);
            }
        }
        // a middle pixel by hand: each of red, green and blue times the tint's over 255, its alpha kept
        assertEquals(px(6, 37), plain.at(13, 5));
        assertEquals(0xFF000000 | (6 * 0x80 / 255) << 16 | (37 * 0x40 / 255) << 8 | 0x5A * 0xC0 / 255, tinted.at(13, 5));
    }

    @Test
    void theDefaultPaddingAndTheSmallestBoxCountTheCornersInsideTheOutline() {
        // Corners of 5 and an outline of 2 show 3 of each corner inside the box: text padded by default starts exactly
        // where the middle piece starts, and ends where it ends, across and down.
        Fit fit = paint(skin(RING), box(20, 8, false));
        BubbleMetrics m = fit.metrics();
        for (int x = m.textX() - 1; x <= m.textX() + 20; x++) {
            boolean text = x >= m.textX() && x < m.textX() + 20;
            int column = artX(fit.at(x, m.textY()));
            assertEquals(text, column >= 5 && column < 8, "column " + x + " is art column " + column);
        }
        for (int y = m.textY() - 1; y <= m.textY() + 8; y++) {
            boolean text = y >= m.textY() && y < m.textY() + 8;
            int row = artY(fit.at(m.textX(), y)) - 30;
            assertEquals(text, row >= 5 && row < 8, "row " + y + " is art row " + row);
        }
        // With no padding, the smallest box is the corners inside the outline, 3 + 3 each way: with the ring outside it,
        // the corners are whole, and there is no middle.
        Fit smallest = paint(skin(with(RING, "\"padding\": 0")), box(1, 1, false));
        assertEquals(6, smallest.metrics().width());
        assertEquals(6, smallest.metrics().height());
        assertEquals(List.of(-2, -2, 10, 10), smallest.painter().bounds());
        for (int y = -2; y < 8; y++) {
            for (int x = -2; x < 8; x++) {
                int i = x + 2;
                int j = y + 2;
                assertEquals(px(i < 5 ? i : i + 3, 30 + (j < 5 ? j : j + 3)), smallest.at(x, y), "at " + x + ", " + y);
            }
        }
        // a padding of its own counts from the outline
        Fit padded = paint(skin(with(RING, "\"padding\": 1")), box(20, 8, false));
        assertEquals(1, padded.metrics().textX());
        assertEquals(1 + 20 + 1, padded.metrics().width());
    }

    @Test
    void theTopIsTheHighestRowPaintedAboveTheBox() {
        // without a tab, the ring's 2 rows above the box
        BubbleMetrics ring = paint(skin(RING), box(20, 8, true)).metrics();
        assertEquals(List.of(-2, 0, 0), List.of(ring.top(), ring.tabX(), ring.tabY()));
        // Barks's tab reaches higher, to its top 9 rows above the box; its name's corner is as before
        BubbleMetrics tabbed = paint(skin(RING), box(20, 8, true).withTab(10)).metrics();
        assertEquals(List.of(-9, 6 + 1 + 3, -9 + 1 + 2), List.of(tabbed.top(), tabbed.tabX(), tabbed.tabY()));
        // tab art 8 rows tall over the box's top 7 reaches only 1 row above it, the ring 2
        String low = with(RING, """
                "tab": {"x": 40, "y": 20, "width": 9, "height": 8, "corner": {"left": 3, "top": 0, "right": 3, "bottom": 0},
                        "inset": 4, "overlap": 7}""");
        BubbleMetrics lowTab = paint(skin(low), box(20, 8, true).withTab(10)).metrics();
        assertEquals(List.of(-2, 4 + 3, -1), List.of(lowTab.top(), lowTab.tabX(), lowTab.tabY()));
        // a box still opening shows the ring but not its tab yet; one with only its tail showing paints nothing above
        BubbleBox opening = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                0.5f, 0.5f, 1f, false, 10);
        BubbleMetrics open = paint(skin(RING), opening).metrics();
        assertEquals(List.of(-2, 0, 0), List.of(open.top(), open.tabX(), open.tabY()));
        BubbleBox tailOnly = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                1f, 1f, 1f, true, 10);
        assertEquals(0, paint(skin(RING), tailOnly).metrics().top());
        // with no overhang above and no tab, nothing
        assertEquals(0, paint(skin(BOX9), box(20, 8, true)).metrics().top());
    }

    @Test
    void paintCallsImageExactlyOnce() {
        BubbleBox opening = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                0.3f, 0.6f, 1f, false, 10);
        BubbleBox tailOnly = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                1f, 1f, 0.5f, true, 0);
        List<BubbleBox> boxes = List.of(box(20, 8, false), box(20, 8, true), box(3, 8, true).withTab(12), opening, tailOnly,
                BubbleBox.of(20, 8, BarkShape.SPEECH, true, OptionalInt.of(0x8040C0), 0.35f));
        for (String json : List.of(BOX9, UNEVEN, BIG, RING, TABBED)) {
            for (BubbleBox box : boxes) {
                ImagePainter painter = new ImagePainter();
                SkinPainter.paint(skin(json), box, painter);
                assertEquals(1, painter.images, box.toString());
                assertEquals(0, painter.fills, box.toString());
            }
        }
    }

    @Test
    void theDefaultImageSplitsIntoFills() {
        // a painter that only fills gets the image as rectangles of one colour, each pixel once, the clear ones left out
        int a = 0xFF102030;
        int b = 0x80405060;
        int c = 0xFFA0B0C0;
        int[] argb = {
            a, a, 0, b,
            a, a, 0, b,
            c, c, c, 0};
        RasterPainter raster = new RasterPainter(-4, -4, 10, 10);
        raster.image(-2, -1, 4, 3, argb);
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 4; x++) {
                int expected = argb[y * 4 + x];
                assertEquals(expected != 0, raster.covered(x - 2, y - 1), "covered at " + x + ", " + y);
                assertEquals(expected, raster.at(x - 2, y - 1), "at " + x + ", " + y);
            }
        }
        assertEquals(1, raster.max());
        assertEquals(0, raster.at(-3, -1));
        assertEquals(0, raster.at(2, 1));
        // a skin painted into it fills just the pixels of its image
        BubbleBox box = box(20, 8, true).withTab(10);
        ImagePainter image = new ImagePainter();
        SkinPainter.paint(skin(RING), box, image);
        RasterPainter filled = new RasterPainter(-20, -20, 80, 80);
        SkinPainter.paint(skin(RING), box, filled);
        for (int y = -20; y < 60; y++) {
            for (int x = -20; x < 60; x++) {
                assertEquals(image.at(x, y), filled.at(x, y), "at " + x + ", " + y);
            }
        }
        assertEquals(1, filled.max());
    }

    @Test
    void anOpeningBoxKeepsTheOutsideOfEachCorner() {
        // A box opening from narrow is narrower than its corners for a moment: each corner keeps its outer side, and they
        // meet in the middle.
        BubbleBox opening = new BubbleBox(1, 8, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                0.3f, 1f, 1f, false, 0);
        Fit fit = paint(skin(BIG), opening);
        assertEquals(6, fit.metrics().width());
        assertEquals(12, fit.metrics().height());
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 6; x++) {
                assertEquals(px(x < 3 ? x : x + 7, 10 + (y < 6 ? y : y + 1)), fit.at(x, y), "at " + x + ", " + y);
            }
        }
    }

    @Test
    void aShoutWithoutArtHasJagsInItsOutline() {
        // Barks's shout notches its outline 2 on, 2 off from each corner: in a box 26 by 14, the top and bottom rows lose
        // these columns, and the left and right columns these rows.
        int w = 26;
        int h = 14;
        Set<Integer> columns = Set.of(0, 3, 4, 7, 8, 11, 12, 13, 14, 17, 18, 21, 22, 25);
        Set<Integer> rows = Set.of(0, 3, 4, 9, 10, 13);
        Fit fit = paint(skin(BOX9), edged(BarkShape.SHOUT, BarkEdge.plain(), 0, false));
        Fit plain = paint(skin(BOX9), box(20, 8, false));
        assertEquals(plain.painter().bounds(), fit.painter().bounds());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean notch = (y == 0 || y == h - 1) && columns.contains(x) || (x == 0 || x == w - 1) && rows.contains(y);
                if (notch) {
                    assertEquals(0, fit.at(x, y), "the notch at " + x + ", " + y + " is cleared");
                }
                if (Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y)) >= 3 + 1) {
                    assertEquals(plain.at(x, y), fit.at(x, y), "deeper than the corner and a notch, at " + x + ", " + y);
                }
            }
        }
        // beside each notch, inside it, is the outline of that side: the art's top row under a top notch, its left column
        // right of a left notch
        for (int x : columns) {
            if (x > 0 && x < w - 1) {
                assertEquals(0, artY(fit.at(x, 1)), "under the top notch at " + x);
                assertEquals(0, ring(fit.at(x, 1)));
                assertEquals(8, artY(fit.at(x, h - 2)), "over the bottom notch at " + x);
                assertEquals(0, ring(fit.at(x, h - 2)));
            }
        }
        for (int y : rows) {
            if (y > 0 && y < h - 1) {
                assertEquals(0, artX(fit.at(1, y)), "right of the left notch at " + y);
                assertEquals(0, ring(fit.at(1, y)));
                assertEquals(8, artX(fit.at(w - 2, y)), "left of the right notch at " + y);
                assertEquals(0, ring(fit.at(w - 2, y)));
            }
        }
        // the corners keep their art but for the corner pixel the jag cuts off
        assertEquals(List.of(px(1, 0), px(0, 1), px(1, 1)), List.of(fit.at(1, 0), fit.at(0, 1), fit.at(1, 1)));
        assertEquals(List.of(px(7, 0), px(8, 1), px(7, 1)), List.of(fit.at(w - 2, 0), fit.at(w - 1, 1), fit.at(w - 2, 1)));
    }

    @Test
    void spikesTakeTheOutlineColour() {
        // Spikes 3 tall, 6 apart: along the top at 4, 10, 16 and 22, down the sides at 4 and 10, and along the bottom only
        // clear of the tail, at 4 and 22.
        BubbleBox box = edged(BarkShape.SPEECH, BarkEdge.spiky().size(3).flicker(false), 0, true);
        Fit fit = paint(skin(BOX9), box);
        for (int x : new int[] {4, 10, 16, 22}) {
            assertEquals(px(slice(x, 26, 3, 3, 9), 0), fit.at(x, -3), "the tip at " + x + " is the top's outline");
            assertEquals(px(slice(x, 26, 3, 3, 9), 1), fit.at(x, -2), "and the ring under it the top's ring 1");
        }
        for (int y : new int[] {4, 10}) {
            assertEquals(px(0, slice(y, 14, 3, 3, 9)), fit.at(-3, y), "the left tip at " + y);
            assertEquals(px(8, slice(y, 14, 3, 3, 9)), fit.at(28, y), "the right tip at " + y);
        }
        for (int x : new int[] {4, 22}) {
            assertEquals(px(slice(x, 26, 3, 3, 9), 8), fit.at(x, 16), "the bottom tip at " + x);
        }
        // every pixel on a spike's edge is the outline of the side it stands on
        Silhouette.Outline o = Silhouette.outline(26, 14, box, 0, true);
        int edgePixels = 0;
        for (int y = o.top; y < o.bottom(); y++) {
            for (int x = o.left; x < o.right(); x++) {
                boolean outside = x < 0 || y < 0 || x >= 26 || y >= 14;
                if (outside && o.body(x, y) && !(o.body(x - 1, y) && o.body(x + 1, y) && o.body(x, y - 1) && o.body(x, y + 1))) {
                    assertEquals(0, ring(fit.at(x, y)), "a spike's edge at " + x + ", " + y);
                    edgePixels++;
                }
            }
        }
        assertTrue(edgePixels > 40, edgePixels + " edge pixels");
    }

    @Test
    void puffsAndTheDripTakeTheRingsAtTheirDepth() {
        // Puffs of 3 along the top and bottom at 6, 13 and 20, and down each side at 7: from the edge in, the outline, the
        // rings 1 and 2, and then, where the puff joins the box, the middle, the box's own outline under it gone.
        Fit puffy = paint(skin(BOX9), edged(BarkShape.SPEECH, BarkEdge.puffy(), 0, false));
        for (int x : new int[] {6, 13, 20}) {
            assertEquals(List.of(0, 1, 2, -1), rings(puffy, x, -3, x, -2, x, -1, x, 0), "the top puff at " + x);
            assertEquals(List.of(0, 1, 2, -1), rings(puffy, x, 16, x, 15, x, 14, x, 13), "the bottom puff at " + x);
            assertEquals(0, artY(puffy.at(x, -3)));
            assertEquals(8, artY(puffy.at(x, 16)));
        }
        assertEquals(List.of(0, 1, 2, -1), rings(puffy, -3, 7, -2, 7, -1, 7, 0, 7), "the left puff");
        assertEquals(List.of(0, 1, 2, -1), rings(puffy, 28, 7, 27, 7, 26, 7, 25, 7), "the right puff");
        assertEquals(0, artX(puffy.at(-3, 7)));
        assertEquals(8, artX(puffy.at(28, 7)));
        // A droop of 3 whose drip has formed 3 rows below it, under column 6: the droop's rings follow its curve, the drip
        // is outlined, with ring 1 down its middle, and the slumped top corners are cleared.
        Fit droopy = paint(skin(BOX9), edged(BarkShape.SPEECH, BarkEdge.droopy(), 21, false));
        assertEquals(List.of(0, 1, 2, -1), rings(droopy, 13, 16, 13, 15, 13, 14, 13, 13), "the droop's middle");
        assertEquals(8, artY(droopy.at(13, 16)));
        for (int[] at : new int[][] {{6, 16}, {5, 17}, {7, 17}, {5, 18}, {7, 18}, {5, 19}, {6, 19}, {7, 19}}) {
            assertEquals(0, ring(droopy.at(at[0], at[1])), "the drip's edge at " + at[0] + ", " + at[1]);
        }
        assertEquals(List.of(1, 1), rings(droopy, 6, 17, 6, 18), "the drip's middle");
        assertEquals(0, droopy.at(6, 20));
        for (int[] at : new int[][] {{0, 0}, {1, 0}, {2, 0}, {0, 1}, {1, 1}, {0, 2}, {25, 0}, {24, 0}, {23, 0}, {25, 1}, {24, 1},
            {25, 2}}) {
            assertEquals(0, droopy.at(at[0], at[1]), "the slumped corner at " + at[0] + ", " + at[1]);
        }
    }

    @Test
    void aWobblyBoxsMiddleIsUnchanged() {
        Fit plain = paint(skin(BOX9), box(20, 8, false));
        for (int frame = 0; frame < 12; frame++) {
            BubbleBox box = edged(BarkShape.SPEECH, BarkEdge.wobbly().amount(2), frame, false);
            Fit fit = paint(skin(BOX9), box);
            Silhouette.Outline o = Silhouette.outline(26, 14, box, 0, true);
            for (int y = 0; y < 14; y++) {
                for (int x = 0; x < 26; x++) {
                    if (Math.min(Math.min(x, 25 - x), Math.min(y, 13 - y)) >= 3 + 2) {
                        assertEquals(plain.at(x, y), fit.at(x, y), "deeper than the corner and the ripple, at " + x + ", " + y);
                    }
                    if (!o.body(x, y)) {
                        assertEquals(0, fit.at(x, y), "a dent at " + x + ", " + y + " at " + frame);
                    }
                }
            }
            // the outline moves with the ripple: each column's highest pixel is the top's outline, its lowest the bottom's
            for (int x = 3; x < 23; x++) {
                int top = -3;
                while (fit.at(x, top) == 0) {
                    top++;
                }
                int bottom = 16;
                while (fit.at(x, bottom) == 0) {
                    bottom--;
                }
                assertTrue(top >= -2 && top <= 2 && bottom >= 11 && bottom <= 15, "column " + x + " runs " + top + " to " + bottom);
                assertEquals(0, artY(fit.at(x, top)), "the top of column " + x + " at " + frame);
                assertEquals(0, ring(fit.at(x, top)));
                assertEquals(8, artY(fit.at(x, bottom)), "the bottom of column " + x + " at " + frame);
                assertEquals(0, ring(fit.at(x, bottom)));
            }
        }
    }

    @Test
    void overhangIsNeverBent() {
        // A ring drawn 2 outside the outline stays as drawn under every edge, but where the edge itself reaches over it.
        Fit plain = paint(skin(RING), box(20, 8, false));
        List<BarkEdge> edges = List.of(BarkEdge.wobbly().amount(2), BarkEdge.droopy(), BarkEdge.spiky().size(3).flicker(false),
                BarkEdge.puffy().size(2));
        for (BarkEdge edge : edges) {
            for (int frame : new int[] {0, 5, 21}) {
                BubbleBox box = edged(BarkShape.SPEECH, edge, frame, false);
                Fit fit = paint(skin(RING), box);
                Silhouette.Outline o = Silhouette.outline(26, 14, box, 0, true);
                for (int y = -2; y < 16; y++) {
                    for (int x = -2; x < 28; x++) {
                        boolean outside = x < 0 || y < 0 || x >= 26 || y >= 14;
                        if (outside && !o.body(x, y)) {
                            assertEquals(plain.at(x, y), fit.at(x, y), edge.move() + " at " + frame + ", " + x + ", " + y);
                        }
                    }
                }
            }
        }
        // where a spike crosses the ring, it takes the rings counted from the outline, 2 in from the art's edge
        Fit spiky = paint(skin(RING), edged(BarkShape.SPEECH, BarkEdge.spiky().size(3).flicker(false), 0, false));
        int column = slice(4 + 2, 30, 5, 5, 13);
        assertEquals(List.of(px(column, 32), px(column, 33), px(column, 34)),
                List.of(spiky.at(4, -3), spiky.at(4, -2), spiky.at(4, -1)));
    }

    @Test
    void thoughtDotsWithoutArtUseTheSkinsColours() {
        // Barks's round dots under a box 26 by 14: a 4-pixel dot 2 rows down, and a 3-pixel one below it to the left. Their
        // edge is the art's outline, the pixel halfway down its left side, and their middle the middle piece's centre.
        int outline = px(0, 4);
        int fill = px(4, 4);
        Map<List<Integer>, Integer> dots = new HashMap<>();
        int[][] spans = {{16, 12, 14}, {17, 11, 15}, {18, 11, 15}, {19, 12, 14}, {21, 11, 12}, {22, 10, 13}, {23, 11, 12}};
        for (int[] span : spans) {
            for (int x = span[1]; x < span[2]; x++) {
                dots.put(List.of(x, span[0]), outline);
            }
        }
        for (int[] at : new int[][] {{12, 17}, {13, 17}, {12, 18}, {13, 18}, {11, 22}}) {
            dots.put(List.of(at[0], at[1]), fill);
        }
        Fit fit = paint(skin(BOX9), edged(BarkShape.THOUGHT, BarkEdge.plain(), 0, true));
        for (int y = 14; y < 26; y++) {
            for (int x = -2; x < 28; x++) {
                assertEquals(dots.getOrDefault(List.of(x, y), 0), fit.at(x, y), "at " + x + ", " + y);
            }
        }
        assertEquals(13, fit.metrics().tailTipX());
        assertEquals(23, fit.metrics().tailTipY());
        // a tint colours their middles as it does the middle piece
        int tint = 0x8040C0;
        Fit tinted = paint(skin(BOX9), new BubbleBox(20, 8, BarkShape.THOUGHT, true, OptionalInt.of(tint), 0.35f,
                BarkEdge.plain(), 0, 1f, 1f, 1f, false, 0));
        assertEquals(List.of(outline, multiplied(fill, tint)), List.of(tinted.at(12, 16), tinted.at(12, 17)));
        // while only the tail shows, the dots show from the bottom up, as Barks's own do
        BubbleBox half = new BubbleBox(20, 8, BarkShape.THOUGHT, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 1f,
                1f, 0.5f, true, 0);
        Fit revealing = paint(skin(BOX9), half);
        Silhouette.Outline o = Silhouette.outline(26, 14, half, 0, true);
        for (int y = -2; y < 26; y++) {
            for (int x = -2; x < 28; x++) {
                boolean shows = dots.containsKey(List.of(x, y)) && o.tailRowShows(y);
                assertEquals(shows ? dots.get(List.of(x, y)) : 0, revealing.at(x, y), "revealing at " + x + ", " + y);
            }
        }
    }

    @Test
    void drawnShapeArtReplacesJagsAndDots() {
        // A drawn shout is its own box with no jags, a drawn thought its own tail with no dots, and each falls back on the
        // skin's box or tail for what it doesn't draw: each is painted as a speech bubble of that box and tail would be.
        Skin parts = skin(PARTS);
        assertSamePaint(plainSkin(UNEVEN_BOX, TAIL9), parts, BarkShape.SHOUT, BarkEdge.plain());
        assertSamePaint(plainSkin(BOX9_BOX, TAIL_A), parts, BarkShape.THOUGHT, BarkEdge.plain());
        assertSamePaint(plainSkin(UNEVEN_BOX, TAIL_A), parts, BarkShape.WHISPER, BarkEdge.plain());
        // its tail shows from the tip up as the speech bubble's does
        BubbleBox thought = new BubbleBox(20, 8, BarkShape.THOUGHT, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                1f, 1f, 0.5f, true, 0);
        BubbleBox speech = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                1f, 1f, 0.5f, true, 0);
        assertSame(paint(plainSkin(BOX9_BOX, TAIL_A), speech), paint(parts, thought), "a thought's tail revealing");
        // an edge without art is still cut into a shape's art
        Fit puffyShout = paint(parts, edged(BarkShape.SHOUT, BarkEdge.puffy(), 0, true));
        Fit puffySpeech = paint(plainSkin(UNEVEN_BOX, TAIL9), edged(BarkShape.SPEECH, BarkEdge.puffy(), 0, true));
        assertSame(puffySpeech, puffyShout, "a puffy shout");
        assertNotEquals(0, puffyShout.at(6, -3), "with its puffs");
    }

    @Test
    void drawnEdgeArtReplacesTheEdge() {
        // A drawn edge is its own box and tail, with none of Barks's spikes, ripples or droop, and doesn't bend as its edge
        // moves: it is painted as a speech bubble of that box and tail would be, at every tick.
        Skin parts = skin(PARTS);
        for (int frame = 0; frame < 45; frame += 4) {
            assertSamePaint(plainSkin(BIG_BOX, TAIL_B), parts, BarkShape.SPEECH, BarkEdge.spiky().size(3), frame);
            assertSamePaint(plainSkin(BIG_BOX, TAIL9), parts, BarkShape.SPEECH, BarkEdge.wobbly().amount(3), frame);
            assertSamePaint(plainSkin(BOX9_BOX, TAIL_B), parts, BarkShape.SPEECH, BarkEdge.droopy().sag(5), frame);
        }
        Fit spiky = paint(parts, edged(BarkShape.SPEECH, BarkEdge.spiky().size(3), 0, true));
        assertTrue(spiky.painter().y >= 0 && spiky.painter().x >= 0, "no spike above or left of the box");
        // a thought whose drawn edge has no tail keeps Barks's dots, in the colours of the edge's box
        Skin edges = skin(with(BOX9, "\"padding\": 3, \"edges\": {\"wobbly\": {\"box\": " + BIG_BOX + "}}"));
        assertSame(paint(plainSkin(BIG_BOX, TAIL9), edged(BarkShape.THOUGHT, BarkEdge.plain(), 0, true)),
                paint(edges, edged(BarkShape.THOUGHT, BarkEdge.wobbly(), 7, true)), "a wobbly thought's dots");
    }

    @Test
    void edgeArtWinsOverShapeArt() {
        // When a shape and an edge both have art, the edge's box and tail are drawn; what the edge leaves out is the
        // shape's, and what neither draws is the skin's own. Barks cuts in neither the edge nor the shout's jags.
        Skin parts = skin(PARTS);
        assertSamePaint(plainSkin(BIG_BOX, TAIL_B), parts, BarkShape.WHISPER, BarkEdge.spiky().size(3));
        assertSamePaint(plainSkin(BIG_BOX, TAIL_A), parts, BarkShape.THOUGHT, BarkEdge.wobbly().amount(2));
        assertSamePaint(plainSkin(BIG_BOX, TAIL9), parts, BarkShape.SHOUT, BarkEdge.wobbly().amount(2));
        assertSamePaint(plainSkin(UNEVEN_BOX, TAIL_B), parts, BarkShape.SHOUT, BarkEdge.droopy());
        // a shout whose edge has art and whose shape has none gets no jags either
        Skin edges = skin(with(BOX9, "\"edges\": {\"spiky\": {\"tail\": " + TAIL_A + "}}"));
        assertSamePaint(plainSkin(BOX9_BOX, TAIL_A), edges, BarkShape.SHOUT, BarkEdge.spiky());
    }

    @Test
    void aCustomEdgeOnASkinIgnoresTheSkinsEdgeArt() {
        // A nub of two pixels left of the box, and its top-left corner cut. PARTS has art for spiky, a box and a tail; a
        // custom edge whose fallback is spiky is cut into the skin's own art, as on a skin with no edge art, and as Barks's
        // own edges are.
        CustomEdge nub = CustomEdgeTest.edge("skin_nub", 2, outline -> {
            outline.fill(-1, 6);
            outline.fill(-2, 6);
            outline.clear(0, 0);
        });
        Skin parts = skin(PARTS);
        for (boolean tail : new boolean[] {true, false}) {
            BubbleBox box = edged(BarkShape.SPEECH, BarkEdge.spiky().size(3), 0, tail).withCustomEdge(nub);
            Fit fit = paint(parts, box);
            assertSame(paint(plainSkin(BOX9_BOX, TAIL9), box), fit, "the skin's own box and tail, tail " + tail);
            assertEquals(List.of(0, 0), rings(fit, -2, 6, -1, 6), "the nub is the left side's outline");
            assertEquals(0, fit.at(0, 0), "the corner is cut");
            assertEquals(0, fit.at(-3, 6));
        }
    }

    @Test
    void aReplyUsesReplyArtWithoutATail() {
        Skin replies = skin(with(BOX9, "\"padding\": 3, \"reply\": {\"box\": " + UNEVEN_BOX + "}"));
        Fit reply = paint(replies, box(20, 8, true), true, 0);
        assertSame(paint(plainSkin(UNEVEN_BOX, TAIL9), box(20, 8, false)), reply, "the reply's box, with no tail");
        assertEquals(14, reply.metrics().tailTipY());
        // without reply art, the skin's own box, still with no tail
        assertSame(paint(skin(BOX9), box(20, 8, false)), paint(skin(BOX9), box(20, 8, true), true, 0), "the skin's box");
        // a reply never takes a shape's or an edge's art: Barks cuts its shape and edge into the reply's box
        for (BarkShape shape : List.of(BarkShape.SHOUT, BarkShape.THOUGHT)) {
            for (BarkEdge edge : List.of(BarkEdge.plain(), BarkEdge.spiky().size(3), BarkEdge.wobbly())) {
                BubbleBox box = edged(shape, edge, 3, true);
                assertSame(paint(skin(BOX9), box, true, 0), paint(skin(PARTS), box, true, 0), shape + " " + edge.move());
            }
        }
        // and the four-argument paint is a bubble's, not a reply's, with no shade
        BubbleBox tailed = edged(BarkShape.SHOUT, BarkEdge.spiky(), 0, true);
        assertSame(paint(skin(PARTS), tailed, false, 0), paint(skin(PARTS), tailed), "the shortcut");
    }

    @Test
    void aLitReplyHasGoldAtItsBandDepth() {
        // band 0 is the outline itself: each of its pixels is lit where the pixel above it or left of it is outside
        for (int band : new int[] {1, 2, 0}) {
            Skin skin = skin(band == 1 ? BOX9 : with(BOX9, "\"reply\": {\"band\": " + band + "}"));
            Fit unlit = paint(skin, box(20, 8, false), true, 0);
            Fit lit = paint(skin, box(20, 8, false).withLit(true), true, 0);
            assertEquals(unlit.painter().bounds(), lit.painter().bounds());
            int gold = 0;
            for (int y = 0; y < 14; y++) {
                for (int x = 0; x < 26; x++) {
                    int depth = Math.min(Math.min(x, 25 - x), Math.min(y, 13 - y));
                    // lit where the nearest border is up or left, as a style's band 1 is
                    int expected = depth != band ? unlit.at(x, y)
                            : y == depth || x == depth ? Frame.AIMED_GOLD.lit() : Frame.AIMED_GOLD.shaded();
                    assertEquals(expected, lit.at(x, y), "band " + band + " at " + x + ", " + y);
                    gold += depth == band ? 1 : 0;
                }
            }
            assertEquals(2 * (26 - 2 * band) + 2 * (14 - 2 * band) - 4, gold);
        }
        // the band follows Barks's edge: a spike's pixel one step in is gold, its tip and the pixel below are not
        Fit spiky = paint(skin(BOX9), edged(BarkShape.SPEECH, BarkEdge.spiky().size(3).flicker(false), 0, false).withLit(true),
                true, 0);
        assertEquals(Frame.AIMED_GOLD.lit(), spiky.at(4, -2));
        assertEquals(px(slice(4, 26, 3, 3, 9), 0), spiky.at(4, -3));
        assertEquals(px(slice(4, 26, 3, 3, 9), 2), spiky.at(4, -1));
        // at band 0, a spike's edge is gold: lit where the pixel above it or left of it is outside, as on a top spike and
        // every tip, and shaded where only the pixel below it or right of it is, as on a right spike's lower slope
        Fit edge = paint(skin(with(BOX9, "\"reply\": {\"band\": 0}")),
                edged(BarkShape.SPEECH, BarkEdge.spiky().size(3).flicker(false), 0, false).withLit(true), true, 0);
        assertEquals(List.of(Frame.AIMED_GOLD.lit(), Frame.AIMED_GOLD.lit(), Frame.AIMED_GOLD.lit()),
                List.of(edge.at(4, -3), edge.at(3, -2), edge.at(5, -2)));
        assertEquals(px(slice(4, 26, 3, 3, 9), 1), edge.at(4, -2), "one step in is the art's ring 1");
        assertEquals(List.of(Frame.AIMED_GOLD.lit(), Frame.AIMED_GOLD.shaded(), Frame.AIMED_GOLD.shaded()),
                List.of(edge.at(28, 4), edge.at(26, 6), edge.at(27, 5)), "the right spike's tip and lower slope");
    }

    @Test
    void theShadeDarkensEveryPaintedPixel() {
        int shade = Frame.rgba(0, 0, 0, 0.3);
        for (String json : List.of(RING, TABBED)) {
            for (BubbleBox box : List.of(box(20, 8, true).withTab(10), edged(BarkShape.THOUGHT, BarkEdge.puffy(), 0, true))) {
                Fit plain = paint(skin(json), box, false, 0);
                Fit shaded = paint(skin(json), box, false, shade);
                assertEquals(plain.painter().bounds(), shaded.painter().bounds());
                assertEquals(plain.metrics(), shaded.metrics());
                int painted = 0;
                for (int y = shaded.painter().y; y < shaded.painter().y + shaded.painter().height; y++) {
                    for (int x = shaded.painter().x; x < shaded.painter().x + shaded.painter().width; x++) {
                        int under = plain.at(x, y);
                        assertEquals(under == 0 ? 0 : Frame.over(under, shade), shaded.at(x, y), "at " + x + ", " + y);
                        painted += under == 0 ? 0 : 1;
                    }
                }
                assertTrue(painted > 26 * 14, painted + " pixels");
            }
        }
    }

    @Test
    void framesStepDownTheSheet() {
        // Two frames of 32 rows: the second is the first with another blue. A box at frame k is painted as a still skin of
        // frame k mod 2 is, its box, tail, tab art, Barks's tab and dots alike.
        IntBinaryOperator first = SkinPainterTest::sheet;
        IntBinaryOperator second = (x, y) -> sheet(x, y) == 0 ? 0 : sheet(x, y) & 0xFFFFFF00 | 0x77;
        for (String json : List.of(TABBED, BOX9)) {
            Skin animated = skin(with(json, "\"animation\": {\"frames\": 2, \"frame_time\": 3}"),
                    (x, y) -> y < 32 ? first.applyAsInt(x, y) : second.applyAsInt(x, y - 32));
            Skin[] still = {skin(json, first), skin(json, second)};
            List<BubbleBox> boxes = List.of(box(20, 8, true).withTab(10), edged(BarkShape.THOUGHT, BarkEdge.spiky(), 0, true),
                    BubbleBox.of(20, 8, BarkShape.SPEECH, true, OptionalInt.of(0x8040C0), 0.35f));
            for (BubbleBox box : boxes) {
                for (int frame : new int[] {0, 1, 2, 3, 7, -1}) {
                    assertSame(paint(still[Math.floorMod(frame, 2)], box), paint(animated, box.withArtFrame(frame)),
                            json.length() + " " + box + " at frame " + frame);
                }
                assertNotEquals(paint(animated, box).at(13, 6), paint(animated, box.withArtFrame(1)).at(13, 6));
            }
        }
        // a still skin has one frame, whatever the box says
        assertSame(paint(skin(BOX9), box(20, 8, true)), paint(skin(BOX9), box(20, 8, true).withArtFrame(3)), "a still skin");
        // a box is at frame 0 unless it is told otherwise, and keeps its frame through each copy
        assertEquals(0, box(20, 8, true).artFrame());
        assertEquals(0, edged(BarkShape.SPEECH, BarkEdge.plain(), 0, true).artFrame());
        BubbleBox framed = box(20, 8, true).withArtFrame(5);
        assertEquals(5, framed.artFrame());
        assertEquals(List.of(5, 5, 5, 5), List.of(framed.withLit(true).artFrame(), framed.withTab(4).artFrame(),
                framed.widened(0.5f).artFrame(), framed.withTabGone(true).artFrame()));
        assertNotEquals(box(20, 8, true), framed);
    }

    @Test
    void extremeEdgesStayInsideTheCanvas() {
        int max = StackReach.MAX_EDGE;
        List<BubbleBox> boxes = new ArrayList<>();
        boxes.add(edged(BarkShape.SPEECH, BarkEdge.spiky().size(max), 0, true));
        boxes.add(edged(BarkShape.SHOUT, BarkEdge.spiky().size(max), 4, false));
        boxes.add(edged(BarkShape.SPEECH, BarkEdge.puffy().size(max), 0, true));
        boxes.add(edged(BarkShape.THOUGHT, BarkEdge.puffy().size(max), 0, true));
        for (int frame : new int[] {0, 21, 30, 39}) {
            boxes.add(edged(BarkShape.SPEECH, BarkEdge.droopy().sag(max), frame, true));
            boxes.add(edged(BarkShape.THOUGHT, BarkEdge.droopy().sag(max), frame, true));
        }
        for (BubbleBox box : boxes) {
            for (String json : List.of(BOX9, RING)) {
                Fit fit = paint(skin(json), box);
                Silhouette.Outline o = Silhouette.outline(26, 14, box, 0, true);
                int[] painted = {0, 0};
                for (int y = o.top; y < o.bottom(); y++) {
                    for (int x = o.left; x < o.right(); x++) {
                        if (o.body(x, y) || box.shape() == BarkShape.THOUGHT && o.tail(x, y)) {
                            assertNotEquals(0, fit.at(x, y), box.edge().move() + " at " + x + ", " + y + " is on the image");
                            painted[y < 0 ? 0 : 1]++;
                        }
                    }
                }
                assertTrue(painted[0] > 0 || box.edge().move() == BarkEdge.Move.DROOPY, "something above the box");
            }
        }
        // a tail hangs from under the droop's middle, 16 rows down, as Barks's own does
        Fit droopy = paint(skin(BOX9), edged(BarkShape.SPEECH, BarkEdge.droopy().sag(max).drip(false), 0, true));
        assertEquals(14 + 16 + 2, droopy.metrics().tailTipY());
        assertEquals(px(23, 3), droopy.at(13, 32));
        assertEquals(px(23, 1), droopy.at(13, 30));
    }

    /** A box at rest for 20 by 8 of text in {@code shape}, with {@code edge} as far as {@code edgeFrame} ticks in. */
    private static BubbleBox edged(BarkShape shape, BarkEdge edge, int edgeFrame, boolean tail) {
        return new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f, edge, edgeFrame, 1f, 1f, 1f, false, 0);
    }

    /** A skin of just this box art and tail, padded by 3 as {@link #BOX9} is, so its boxes are sized alike. */
    private static Skin plainSkin(String box, String tail) {
        return skin("{\"texture\": \"test:sheet\", \"box\": " + box + ", \"tail\": " + tail
                + ", \"text\": {\"color\": \"#202020\"}, \"padding\": 3}");
    }

    /**
     * Checks that {@code skin} paints a {@code shape} bubble with {@code edge}, with a tail and without, as
     * {@code expected} paints a plain speech bubble.
     */
    private static void assertSamePaint(Skin expected, Skin skin, BarkShape shape, BarkEdge edge) {
        assertSamePaint(expected, skin, shape, edge, 0);
    }

    private static void assertSamePaint(Skin expected, Skin skin, BarkShape shape, BarkEdge edge, int edgeFrame) {
        for (boolean tail : new boolean[] {true, false}) {
            assertSame(paint(expected, edged(BarkShape.SPEECH, BarkEdge.plain(), 0, tail)),
                    paint(skin, edged(shape, edge, edgeFrame, tail)), shape + " " + edge.move() + " " + edgeFrame + " " + tail);
        }
    }

    /** Checks that two paints report the same and hand over the same image. */
    private static void assertSame(Fit expected, Fit actual, String what) {
        assertEquals(expected.metrics(), actual.metrics(), what);
        assertEquals(expected.painter().bounds(), actual.painter().bounds(), what);
        assertArrayEquals(expected.painter().argb, actual.painter().argb, what);
    }

    /** The rings of {@link #BOX9}'s art at each of these places, {@code x, y} by {@code x, y} ({@link #ring}). */
    private static List<Integer> rings(Fit fit, int... at) {
        List<Integer> rings = new ArrayList<>();
        for (int i = 0; i < at.length; i += 2) {
            rings.add(ring(fit.at(at[i], at[i + 1])));
        }
        return rings;
    }

    /**
     * Which ring of {@link #BOX9}'s art a painted pixel came from: 0 for an edge piece's outermost pixel, 1 and 2 for the
     * next ones in, and -1 for the middle piece. A corner pixel, or one from elsewhere on the picture, fails.
     */
    private static int ring(int argb) {
        int x = artX(argb);
        int y = artY(argb);
        assertTrue(argb >>> 24 == 0xFF && (argb & 0xFF) == 0x5A && x < 9 && y < 9, String.format("not box art: %08X", argb));
        boolean middleX = x >= 3 && x <= 5;
        boolean middleY = y >= 3 && y <= 5;
        assertTrue(middleX || middleY, "a corner pixel, at " + x + ", " + y);
        if (middleX && middleY) {
            return -1;
        }
        return middleX ? Math.min(y, 8 - y) : Math.min(x, 8 - x);
    }

    /** A box at rest for text {@code textWidth} by {@code textHeight}, with or without a tail. */
    private static BubbleBox box(int textWidth, int textHeight, boolean tail) {
        return BubbleBox.of(textWidth, textHeight, BarkShape.SPEECH, tail, OptionalInt.empty(), 0.35f);
    }

    /** Paints {@code box} in {@code skin}. */
    private static Fit paint(Skin skin, BubbleBox box) {
        ImagePainter painter = new ImagePainter();
        BubbleMetrics metrics = SkinPainter.paint(skin, box, painter);
        assertEquals(1, painter.images);
        return new Fit(metrics, painter);
    }

    /** Paints {@code box} in {@code skin}, as a reply or not, with {@code shade} over it or none for 0. */
    private static Fit paint(Skin skin, BubbleBox box, boolean reply, int shade) {
        ImagePainter painter = new ImagePainter();
        BubbleMetrics metrics = SkinPainter.paint(skin, box, reply, shade, painter);
        assertEquals(1, painter.images);
        return new Fit(metrics, painter);
    }

    /** The skin a file reads as, on the test picture. */
    private static Skin skin(String json) {
        return skin(json, SkinPainterTest::sheet);
    }

    /** The skin a file reads as, on a picture {@link #SHEET} square whose pixel at {@code (x, y)} is {@code pixels}'. */
    private static Skin skin(String json, IntBinaryOperator pixels) {
        SkinSpec spec = SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
        int[] argb = new int[SHEET * SHEET];
        for (int y = 0; y < SHEET; y++) {
            for (int x = 0; x < SHEET; x++) {
                argb[y * SHEET + x] = pixels.applyAsInt(x, y);
            }
        }
        return new Skin(Identifier.fromNamespaceAndPath("test", "skin"), spec, SHEET, SHEET, argb);
    }

    /** A skin file with one more key, {@code entry}, written {@code "key": value}. */
    private static String with(String json, String entry) {
        return json.replaceFirst("\\{", "{" + entry.replace("$", "\\$") + ",\n");
    }

    /** The colour of the test picture's pixel at {@code (x, y)}, which says where it is: opaque, with x red and y green. */
    private static int px(int x, int y) {
        return 0xFF000000 | x << 16 | y << 8 | 0x5A;
    }

    /** The test picture's pixel: {@link #px}, but for the tail art's top row, clear at its ends and half clear at 21. */
    private static int sheet(int x, int y) {
        if (y == 0 && (x == 20 || x == 26)) {
            return 0;
        }
        return y == 0 && x == 21 ? HALF : px(x, y);
    }

    /**
     * Which of the art's columns, or rows, lands at place {@code i} of a span {@code n} long, from art {@code len} long with
     * corners {@code lo} and {@code hi}: the corners as drawn, and the middle repeating from its start between them.
     */
    private static int slice(int i, int n, int lo, int hi, int len) {
        if (i < lo) {
            return i;
        }
        if (i >= n - hi) {
            return len - (n - i);
        }
        return lo + (i - lo) % (len - lo - hi);
    }

    /** The test picture's column a painted pixel came from, as {@link #px} writes it. */
    private static int artX(int argb) {
        return (argb >>> 16) & 0xFF;
    }

    /** The test picture's row a painted pixel came from, as {@link #px} writes it. */
    private static int artY(int argb) {
        return (argb >>> 8) & 0xFF;
    }

    /** {@code argb}'s red, green and blue each times the tint's, over 255, its alpha kept. */
    private static int multiplied(int argb, int tint) {
        int out = argb & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            out |= ((argb >>> shift) & 0xFF) * ((tint >>> shift) & 0xFF) / 255 << shift;
        }
        return out;
    }

    /** What a paint reported, and the image it painted. */
    private record Fit(BubbleMetrics metrics, ImagePainter painter) {
        int at(int x, int y) {
            return painter.at(x, y);
        }
    }

    /** Records the image a painter is handed, and how many images and rectangles it was handed. */
    private static final class ImagePainter implements BubblePainter {
        int images;
        int fills;
        int x;
        int y;
        int width;
        int height;
        int[] argb = new int[0];

        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
            fills++;
        }

        @Override
        public void image(int x, int y, int width, int height, int[] argb) {
            assertEquals(width * height, argb.length);
            images++;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.argb = argb;
        }

        /** The image's pixel at {@code (bx, by)} in box coordinates, or 0 off it. */
        int at(int bx, int by) {
            int gx = bx - x;
            int gy = by - y;
            return gx >= 0 && gx < width && gy >= 0 && gy < height ? argb[gy * width + gx] : 0;
        }

        /** The image's left column, top row, width and height. */
        List<Integer> bounds() {
            return List.of(x, y, width, height);
        }
    }
}
