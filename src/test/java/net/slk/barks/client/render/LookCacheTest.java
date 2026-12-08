package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

/**
 * The looks kept for every bubble: a look is painted once for its box, and every bubble whose box is the same, at that
 * moment or later, is given it. So a moving edge is painted once for each picture it has (2 for a crackling spiky edge, 16
 * for a drip, a wobbly edge's cycle in ticks), a skin in frames once for each frame, and a crowd saying the same line once
 * for all of it. A crowd saying different lines keeps every bubble's own pictures, however many, while their heap fits
 * {@link LookCache#BUDGET_BYTES}; past that, the looks least lately drawn are given up first.
 */
class LookCacheTest {
    /** The test pack's assets, with its sign in 4 frames, each 3 ticks long. */
    private static final Path TEST_ASSETS = Path.of("src", "gametest", "resources", "assets", "barks_test");

    private final LookCache cache = new LookCache();
    private final BubbleStyle player = Styles.of(BubbleStyleKind.DEFAULT);
    /** How many looks were painted. */
    private int paints;

    @Test
    void aCracklingSpikyEdgeIsPaintedTwice() {
        BarkEdge angry = BarkEmotions.ANGRY.edge();
        assertTrue(angry.flicker(), "angry's spikes crackle");
        assertEquals(2, ticks(player, angry, 118, 0, 8), "a crackling spiky edge has 2 pictures in its 8 ticks");
        assertEquals(10, changes(player, angry, 0, 40), "it changes every 4 ticks: 2 for every 8");
        assertEquals(0, ticks(player, angry, 118, 8, 40), "and every later tick is one of the 2 already painted");
    }

    @Test
    void aDripIsPaintedSixteenTimesACycle() {
        BarkEdge sad = BarkEmotions.SAD.edge();
        assertTrue(sad.drip(), "sad's edge drips");
        assertEquals(16, changes(player, sad, 0, 40), "the drip grows every 7 ticks for 28, then falls a row a tick for 12");
        assertEquals(16, ticks(player, sad, 118, 0, 40), "so 16 paints in its 40 ticks");
        assertEquals(0, ticks(player, sad, 118, 40, 80), "and none in the next 40");
    }

    @Test
    void aWobblyEdgeIsPaintedOnceForEachTickOfOneCycle() {
        BarkEdge dizzy = BarkEmotions.DIZZY.edge();
        assertEquals(0.5f, dizzy.speed(), "dizzy's edge ripples once every 2 seconds");
        assertEquals(40, ticks(player, dizzy, 118, 0, 40), "every tick of its first cycle is a picture of its own");
        assertEquals(0, ticks(player, dizzy, 118, 40, 80), "and the next cycle has the same pictures");
        assertEquals(20, ticks(player, BarkEmotions.SCARED.edge(), 118, 0, 20), "scared's edge, at 1 a second, has 20");
        assertEquals(0, ticks(player, BarkEmotions.SCARED.edge(), 118, 20, 60));
    }

    @Test
    void aSkinInFramesIsPaintedOnceForEachFrame() {
        SkinStyle sign = animatedSign();
        assertEquals(4, ticks(sign, BarkEdge.plain(), 118, 0, 24), "the sign's 4 frames, 3 ticks each, twice round");
    }

    @Test
    void aCrowdWithTheSameBoxIsPaintedOnceForEachPicture() {
        // 30 bubbles saying the same line at the same moment, each drawn each tick
        BarkEdge dizzy = BarkEmotions.DIZZY.edge();
        Set<Painted> looks = new HashSet<>();
        for (int t = 0; t < 80; t++) {
            Painted first = null;
            for (int bubble = 0; bubble < 30; bubble++) {
                Painted look = look(player, box(dizzy, 118, t, player));
                if (first == null) {
                    first = look;
                }
                assertSame(first, look, "every bubble of the crowd is given the same look");
                looks.add(look);
            }
        }
        assertEquals(40, paints, "one paint for each of the edge's 40 pictures, for the 30 bubbles together");
        assertEquals(40, looks.size());
    }

    @Test
    void thirtyDifferentDizzyBubblesStopPainting() {
        // 30 bubbles saying lines of 30 widths, so no two share a look: 1,200 pictures in all, each bubble's 40 kept
        BarkEdge dizzy = BarkEmotions.DIZZY.edge();
        assertEquals(30 * 40, crowd(player, dizzy, 0, 40), "every bubble paints each picture of its first cycle");
        assertEquals(0, crowd(player, dizzy, 40, 80), "and nothing after, however many other bubbles show");
        assertTrue(cache.bytes() <= LookCache.BUDGET_BYTES, cache.bytes() + " bytes kept");
        assertEquals(1200, cache.size());
    }

    @Test
    void thirtyDifferentSkinnedDizzyBubblesStopPainting() {
        // the same in the animated sign, whose edge's 40 pictures and art's 4 frames come round together every 120 ticks:
        // 3,600 images, which fit the budget
        SkinStyle sign = animatedSign();
        BarkEdge dizzy = BarkEmotions.DIZZY.edge();
        assertEquals(30 * 120, crowd(sign, dizzy, 0, 120));
        assertEquals(0, crowd(sign, dizzy, 120, 240), "nothing after the first 120 ticks");
        assertTrue(cache.bytes() <= LookCache.BUDGET_BYTES, cache.bytes() + " bytes kept");
    }

    @Test
    void budgetHoldsWithLargeSkinnedLooks() {
        // 1,000 skinned looks as big as a skin paints, 1 MiB of pixels each: about 63 fit
        SkinStyle sign = animatedSign();
        int side = SkinPainter.MAX_IMAGE;
        SkinTextures textures = new SkinTextures(new SkinTexturesTest.Recorder());
        Object bubble = new Object();
        long most = 0;
        for (int width = 1; width <= 1000; width++) {
            BubbleBox box = still(sign, width);
            Painted look = cache.get(LookCache.key(sign, box, true, false, 0, null), () -> big(sign, box, side));
            most = Math.max(most, cache.bytes());
            assertTrue(cache.bytes() <= LookCache.BUDGET_BYTES, "after " + width + ": " + cache.bytes() + " bytes kept");
            // drawing still works: the bubble's slot holds the image
            SkinTextures.Texture texture = textures.slotFor(bubble, look);
            assertTrue(texture.width() >= side && texture.height() >= side, texture.toString());
            textures.frame();
            textures.tick(0);
        }
        long each = LookCache.bytes(big(sign, still(sign, 1), side));
        assertEquals(LookCache.BUDGET_BYTES / each, cache.size(), "as many as fit, " + each + " bytes each");
        assertTrue(most > LookCache.BUDGET_BYTES - each, "the budget is used: " + most);
        // the last ones drawn are the ones kept
        int before = paints;
        look(sign, still(sign, 1000));
        assertEquals(before, paints);
    }

    @Test
    void theLooksLeastLatelyDrawnAreGivenUpFirst() {
        // looks of one size, and a budget of three and a half of them
        long each = LookCache.bytes(big(player, still(player, 1), 10));
        LookCache small = new LookCache(3 * each + each / 2);
        Painted first = small.get(key(1), () -> big(player, still(player, 1), 10));
        small.get(key(2), () -> big(player, still(player, 2), 10));
        small.get(key(3), () -> big(player, still(player, 3), 10));
        assertEquals(3, small.size());
        assertEquals(3 * each, small.bytes());
        assertSame(first, small.get(key(1), () -> big(player, still(player, 1), 10)), "drawn again, it is the most lately drawn");
        small.get(key(4), () -> big(player, still(player, 4), 10));
        assertEquals(3, small.size(), "one more than fits gives one up");
        assertEquals(3 * each, small.bytes());
        int before = paints;
        assertSame(first, small.get(key(1), () -> big(player, still(player, 1), 10)), "not the one drawn again");
        small.get(key(3), () -> big(player, still(player, 3), 10));
        assertEquals(before, paints, "nor the one drawn after it");
        small.get(key(2), () -> big(player, still(player, 2), 10));
        assertEquals(before + 1, paints, "the one least lately drawn was given up, and is painted again");
    }

    /** The key of a still box {@code width} wide in the player's style. */
    private LookCache.Key key(int width) {
        return LookCache.key(player, still(player, width), true, false, 0, null);
    }

    @Test
    void clearingGivesUpEveryLook() {
        SkinStyle sign = animatedSign();
        for (int t = 0; t < 12; t++) {
            look(sign, box(BarkEdge.plain(), 118, t, sign));
        }
        assertEquals(4, cache.size());
        assertTrue(cache.bytes() > 0);
        cache.clear(); // on a new level, a disconnect or a resource reload
        assertEquals(0, cache.size());
        assertEquals(0, cache.bytes());
        int before = paints;
        look(sign, box(BarkEdge.plain(), 118, 0, sign));
        assertEquals(before + 1, paints, "a look is painted again after a clear");
    }

    @Test
    void aLookIsPaintedForItsStyleShadeTabNameAndText() {
        BubbleBox box = still(player, 20).withTab(30);
        Painted plain = cache.get(LookCache.key(player, box, true, false, 0, "Alex"), () -> paint(player, box, true, 0, "Alex"));
        assertSame(plain, cache.get(LookCache.key(player, box, true, false, 0, "Alex"), () -> paint(player, box, true, 0, "Alex")));
        assertEquals(1, paints);
        Painted named = cache.get(LookCache.key(player, box, true, false, 0, "Sam"), () -> paint(player, box, true, 0, "Sam"));
        assertNotSame(plain, named, "another name on a tab of the same width is another look");
        assertEquals(2, paints);
        cache.get(LookCache.key(player, box, false, false, 0, "Alex"), () -> paint(player, box, false, 0, "Alex"));
        cache.get(LookCache.key(player, box, true, false, ReplyLayout.PICKED_SHADE, "Alex"),
                () -> paint(player, box, true, ReplyLayout.PICKED_SHADE, "Alex"));
        BubbleStyle other = Styles.of(BubbleStyleKind.SILVER);
        cache.get(LookCache.key(other, box, true, false, 0, "Alex"), () -> paint(other, box, true, 0, "Alex"));
        assertEquals(5, paints, "centring, a shade and a style each make another look");
        BubbleBox opening = new BubbleBox(20, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 0.5f,
                0.5f, 1f, false, 30);
        cache.get(LookCache.key(player, opening, true, false, 0, "Alex"), () -> paint(player, opening, true, 0, "Alex"));
        cache.get(LookCache.key(player, opening, true, false, 0, "Sam"), () -> paint(player, opening, true, 0, "Sam"));
        assertEquals(6, paints, "a box that doesn't show its tab yet is the same look whatever its name");
    }

    @Test
    void aLooksBytesCountItsRectanglesAndPixels() {
        Painted rects = look(player, still(player, 40));
        assertTrue(rects.rects().size() > 10);
        assertEquals(LookCache.LOOK_BYTES + (long) LookCache.RECT_BYTES * rects.rects().size(), LookCache.bytes(rects));
        SkinStyle sign = animatedSign();
        Painted image = look(sign, still(sign, 40));
        assertEquals(LookCache.LOOK_BYTES + LookCache.IMAGE_BYTES + 4L * image.image().argb().length, LookCache.bytes(image));
    }

    /**
     * How many looks 30 bubbles with lines of 30 widths, 82 to 140 font pixels as {@code BarksMotionCheck}'s crowds say,
     * painted from tick {@code from} to {@code to}, each drawn each tick.
     */
    private int crowd(BubbleStyle style, BarkEdge edge, int from, int to) {
        int before = paints;
        for (int t = from; t < to; t++) {
            for (int bubble = 0; bubble < 30; bubble++) {
                look(style, box(edge, 82 + 2 * bubble, t, style));
            }
        }
        return paints - before;
    }

    /** How many looks one bubble's ticks from {@code from} to {@code to} painted, in that style with that edge. */
    private int ticks(BubbleStyle style, BarkEdge edge, int width, int from, int to) {
        int before = paints;
        for (int t = from; t < to; t++) {
            look(style, box(edge, width, t, style));
        }
        return paints - before;
    }

    /** How many of one bubble's ticks from {@code from} to {@code to} have a box other than the tick before's. */
    private static int changes(BubbleStyle style, BarkEdge edge, int from, int to) {
        int changes = 0;
        BubbleBox last = null;
        for (int t = from; t < to; t++) {
            BubbleBox box = box(edge, 118, t, style);
            if (!box.equals(last)) {
                changes++;
            }
            last = box;
        }
        return changes;
    }

    /** A look as the renderer asks for one, counting each paint. */
    private Painted look(BubbleStyle style, BubbleBox box) {
        return cache.get(LookCache.key(style, box, true, false, 0, null), () -> paint(style, box, true, 0, null));
    }

    private Painted paint(BubbleStyle style, BubbleBox box, boolean centred, int shade, String tabName) {
        paints++;
        return BubbleRenderer.paint(style, box, centred, false, shade, tabName);
    }

    /** A skinned look whose image is {@code side} pixels square, as a skin paints a huge bubble, counted as a paint. */
    private Painted big(BubbleStyle style, BubbleBox box, int side) {
        paints++;
        Image image = new Image(0, 0, side, side, new int[side * side]);
        return new Painted(style, box, List.of(), image, List.of(), side, side, side, 0, side / 2, 0, 0, 0xFF000000, false,
                true, null, 0, 0, 0xFF000000, false, 0);
    }

    /** A box {@code width} wide of one row of text in that style and edge, {@code t} ticks after its bubble showed. */
    static BubbleBox box(BarkEdge edge, int width, int t, BubbleStyle style) {
        return new BubbleBox(width, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, edge,
                BubbleBox.edgeFrame(edge, null, t, false), 1f, 1f, 1f, false, 0, 1f, false, false,
                BubbleRenderer.artFrame(style, t, false), null);
    }

    /** A still box {@code width} wide, a new size for each width. */
    private static BubbleBox still(BubbleStyle style, int width) {
        return new BubbleBox(width, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0, 1f, 1f, 1f,
                false, 0, 1f, false, false, BubbleRenderer.artFrame(style, 0, false), null);
    }

    /** The test pack's animated sign, read from its files. */
    static SkinStyle animatedSign() {
        try {
            SkinSpec spec = SkinSpec.parse(JsonParser.parseString(Files.readString(
                    TEST_ASSETS.resolve(Path.of("barks", "skins", "wood_sign_animated.json"))))).getOrThrow();
            BufferedImage picture = ImageIO.read(TEST_ASSETS.resolve(Path.of("textures", "skins", "wood_sign_animated.png"))
                    .toFile());
            int width = picture.getWidth();
            int height = picture.getHeight();
            int[] argb = picture.getRGB(0, 0, width, height, null, 0, width);
            SkinStyle sign = new SkinStyle(new Skin(Identifier.parse("barks_test:wood_sign_animated"), spec, width, height,
                    argb));
            SkinSpec.Animation animation = spec.animation().orElseThrow();
            assertEquals(4, animation.frames());
            assertEquals(3, animation.frameTime());
            return sign;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
