package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.motion.BubbleMoves;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.BubblePainter;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Opening;
import net.slk.barks.client.style.Styles;
import net.slk.barks.client.style.TabLook;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

/**
 * A box that opens is painted once for each look its pixels make, not on every frame: its amounts of opening are told
 * apart by the whole pixels they come to, and the box it opens to is measured once for the bubble, not again at each
 * paint.
 */
class OpeningPaintTest {
    /** 120 frames a second, 6 to a tick. */
    private static final int FRAMES_A_TICK = 6;

    @Test
    void unfoldPaintsOncePerPixelSize() {
        BarkArrival unfold = BarkEmotions.SLEEPY.arrival();
        assertEquals(BarkArrival.Move.UNFOLD, unfold.move());
        assertEquals(14, unfold.ticks());
        Counting style = new Counting(Styles.of(BubbleStyleKind.DEFAULT));
        LookCache looks = new LookCache();
        BubbleRenderer.RestMetrics rest = new BubbleRenderer.RestMetrics();
        Set<List<Integer>> sizes = new HashSet<>();
        for (int frame = 0; frame <= unfold.ticks() * FRAMES_A_TICK; frame++) {
            float t = frame / (float) FRAMES_A_TICK;
            BubbleTransform transform = new BubbleTransform();
            BubbleMoves.arrive(transform, unfold, t, 0);
            BubbleBox box = box(transform, BarkEmotions.SLEEPY.edge(), t);
            Painted own = BubbleRenderer.paint(style.style, box, true, false, 0, null);
            sizes.add(List.of(own.width(), own.height()));
            int paints = style.paints;
            Painted look = BubbleRenderer.lookFor(looks, rest, style, box, true, false, 0, null);
            assertTrue(style.paints - paints <= 1, "frame " + frame + " painted " + (style.paints - paints) + " times");
            assertEquals(drawn(own), drawn(look), "frame " + frame + " is drawn as its own box paints");
        }
        assertTrue(sizes.size() > 5, sizes.size() + " pixel sizes");
        assertTrue(style.paints <= sizes.size() + 1, style.paints + " paints for " + sizes.size() + " pixel sizes");
        assertEquals(looks.size(), style.paints, "one paint for each look");
        assertEquals(1, style.measures, "the box it opens to is measured once, not again at each paint");
    }

    @Test
    void aTabWideningPaintsOncePerPixel() {
        // an open box too narrow for its tab, widening to hold it over 96 frames
        Counting style = new Counting(Styles.of(BubbleStyleKind.DEFAULT));
        LookCache looks = new LookCache();
        BubbleRenderer.RestMetrics rest = new BubbleRenderer.RestMetrics();
        Set<List<Object>> seen = new HashSet<>();
        Set<Integer> widths = new HashSet<>();
        for (int frame = 0; frame <= 96; frame++) {
            BubbleBox box = new BubbleBox(12, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, BarkEdge.plain(), 0,
                    1f, 1f, 1f, false, 40, frame / 96f, false, false, 0, null);
            Painted own = BubbleRenderer.paint(style.style, box, true, false, 0, "Alexandra");
            seen.add(drawn(own));
            widths.add(own.width());
            Painted look = BubbleRenderer.lookFor(looks, rest, style, box, true, false, 0, "Alexandra");
            assertEquals(drawn(own), drawn(look), "frame " + frame + " is drawn as its own box paints");
        }
        assertTrue(widths.size() > 10 && widths.size() < 97, widths.size() + " widths");
        assertEquals(widths.size(), style.paints, "a paint for each width the box widens through");
        assertEquals(seen.size(), style.paints);
        assertEquals(0, style.measures, "an open box isn't measured at rest");
    }

    @Test
    void aPuffPaintsOncePerTailRowAndSize() {
        BarkArrival puff = BarkArrival.puff();
        Counting style = new Counting(Styles.of(BubbleStyleKind.DEFAULT));
        LookCache looks = new LookCache();
        BubbleRenderer.RestMetrics rest = new BubbleRenderer.RestMetrics();
        Set<List<Object>> seen = new HashSet<>();
        int hidden = 0;
        int frames = puff.ticks() * FRAMES_A_TICK;
        for (int frame = 0; frame <= frames; frame++) {
            float t = frame / (float) FRAMES_A_TICK;
            BubbleTransform transform = new BubbleTransform();
            BubbleMoves.arrive(transform, puff, t, 0);
            hidden += transform.bodyHidden ? 1 : 0;
            BubbleBox box = box(transform, BarkEdge.plain(), t);
            Painted own = BubbleRenderer.paint(style.style, box, true, false, 0, null);
            seen.add(drawn(own));
            Painted look = BubbleRenderer.lookFor(looks, rest, style, box, true, false, 0, null);
            assertEquals(drawn(own), drawn(look), "frame " + frame + " is drawn as its own box paints");
        }
        assertTrue(hidden > 20, hidden + " frames show only the tail");
        assertEquals(seen.size(), style.paints, "a paint for each look the tail's rows and the box's sizes make");
        assertTrue(style.paints < frames / 2, style.paints + " paints in " + frames + " frames");
        assertEquals(1, style.measures);
    }

    @Test
    void everyFrameOfAnOpeningIsDrawnAsItsOwnBoxPaints() {
        // one bubble's measures of the box it opens to, kept through every style, shape, edge and opening as a bubble's are
        BubbleRenderer.RestMetrics rest = new BubbleRenderer.RestMetrics();
        List<BubbleStyle> styles = List.of(Styles.of(BubbleStyleKind.DEFAULT), Styles.of(BubbleStyleKind.PIXEL),
                Styles.of(BubbleStyleKind.MARBLE), skin("wood_sign"), LookCacheTest.animatedSign());
        List<Opener> openers = List.of(new Opener("unroll", BarkArrival.unroll().overshoot(0.3f)),
                new Opener("unfold", BarkArrival.unfold()), new Opener("puff", BarkArrival.puff()), new Opener("roll up", null));
        int frames = 0;
        for (BubbleStyle style : styles) {
            for (Opener opener : openers) {
                for (BarkShape shape : List.of(BarkShape.SPEECH, BarkShape.THOUGHT)) {
                    for (BarkEdge edge : List.of(BarkEdge.plain(), BarkEmotions.ANGRY.edge())) {
                        for (boolean reply : List.of(false, true)) {
                            for (Tab tab : Tab.values()) {
                                LookCache looks = new LookCache();
                                Set<List<Object>> seen = new HashSet<>();
                                int ticks = opener.ticks();
                                for (int frame = 0; frame <= ticks * FRAMES_A_TICK; frame++) {
                                    float t = frame / (float) FRAMES_A_TICK;
                                    float f = frame / (float) (ticks * FRAMES_A_TICK);
                                    BubbleTransform transform = opener.at(t, f);
                                    BubbleBox box = new BubbleBox(12, 8, shape, !reply, OptionalInt.empty(), 0.35f, edge,
                                            BubbleBox.edgeFrame(edge, null, t, false), transform.widthOpen,
                                            transform.heightOpen, transform.tailReveal, transform.bodyHidden,
                                            tab == Tab.NONE ? 0 : 40, tab.widen(f), reply, tab == Tab.LEAVING,
                                            BubbleRenderer.artFrame(style, t, false), null);
                                    String name = tab == Tab.NONE ? null : "Sam";
                                    Painted own = BubbleRenderer.paint(style, box, true, reply, 0, name);
                                    Painted look = BubbleRenderer.lookFor(looks, rest, style, box, true, reply, 0, name);
                                    String context = style + ", " + opener.name + ", " + shape + ", " + edge.move() + ", "
                                            + (reply ? "a reply" : "a line") + ", tab " + tab + ", frame " + frame;
                                    assertEquals(drawn(own), drawn(look), context);
                                    seen.add(List.of(drawn(own), box.withoutAmounts()));
                                    frames++;
                                }
                                if (tab == Tab.NONE && !(shape == BarkShape.THOUGHT && opener.name.equals("puff"))) {
                                    // Otherwise the same drawing can be two looks: a thought's tail has rows with no dot,
                                    // and two widenings for a tab not painted yet can come to the same width and the same
                                    // place for the text.
                                    assertEquals(seen.size(), looks.size(), style + ", " + opener.name + ", " + shape + ", "
                                            + edge.move() + ", " + (reply ? "a reply" : "a line")
                                            + ": a look for each drawing of each box but for its amounts");
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(frames > 10_000, frames + " frames");
    }

    /** Whether a box has its speaker's tab, and if so, whether the tab is moving onto it or off it as it opens. */
    private enum Tab {
        NONE, ARRIVING, LEAVING;

        /** How far the box has widened for its tab, {@code f} of the way through its opening. */
        float widen(float f) {
            return switch (this) {
                case NONE -> 1f;
                case ARRIVING -> f;
                case LEAVING -> 1 - f;
            };
        }
    }

    /** An arrival that opens a box, or with none, a roll-up leaving. */
    private record Opener(String name, BarkArrival arrival) {
        int ticks() {
            return arrival != null ? arrival.ticks() : BarkLeaving.rollUp().ticks();
        }

        /** The transform {@code t} ticks in, {@code f} of the way through. */
        BubbleTransform at(float t, float f) {
            BubbleTransform transform = new BubbleTransform();
            if (arrival != null) {
                BubbleMoves.arrive(transform, arrival, t, 0);
            } else {
                BubbleMoves.leave(transform, BarkLeaving.rollUp(), f);
            }
            return transform;
        }
    }

    /** The test pack's skin {@code name}, read from its files. */
    private static SkinStyle skin(String name) {
        try {
            Path assets = Path.of("src", "gametest", "resources", "assets", "barks_test");
            SkinSpec spec = SkinSpec.parse(JsonParser.parseString(Files.readString(
                    assets.resolve(Path.of("barks", "skins", name + ".json"))))).getOrThrow();
            BufferedImage picture = ImageIO.read(assets.resolve(Path.of("textures", "skins", name + ".png")).toFile());
            int width = picture.getWidth();
            int height = picture.getHeight();
            int[] argb = picture.getRGB(0, 0, width, height, null, 0, width);
            return new SkinStyle(new Skin(Identifier.parse("barks_test:" + name), spec, width, height, argb));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A box {@code 118} wide of one row of text, as the renderer makes it for a line {@code t} ticks after it showed. */
    private static BubbleBox box(BubbleTransform transform, BarkEdge edge, float t) {
        return new BubbleBox(118, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, edge,
                BubbleBox.edgeFrame(edge, null, t, false), transform.widthOpen, transform.heightOpen, transform.tailReveal,
                transform.bodyHidden, 0, 1f, false, false, 0, null);
    }

    /**
     * What the renderer draws from a look: all it holds but the style and the box it was painted for, and of that box what
     * the renderer reads.
     */
    static List<Object> drawn(Painted look) {
        Image image = look.image();
        List<Object> drawn = new ArrayList<>(List.of(look.rects(), look.marks(), look.width(), look.height(),
                look.bottom(), look.top(), look.tipX(), look.textX(), look.textY(), look.textColor(), look.textShadow(),
                look.centredText(), text(look.tabText()), look.tabX(), look.tabY(), look.tabColor(), look.tabShadow(),
                look.shade(), look.clipped(), look.lit(), look.tail(), look.box().bodyHidden(), look.box().textWidth()));
        if (image != null) {
            drawn.addAll(List.of(image.x(), image.y(), image.width(), image.height(),
                    Arrays.stream(image.argb()).boxed().toList()));
        }
        return drawn;
    }

    private static String text(FormattedCharSequence text) {
        if (text == null) {
            return "";
        }
        StringBuilder s = new StringBuilder();
        text.accept((index, style, codePoint) -> {
            s.appendCodePoint(codePoint);
            return true;
        });
        return s.toString();
    }

    /** A style that counts its paints, and apart from them, its measures of a box with nothing painted. */
    static final class Counting implements BubbleStyle {
        final BubbleStyle style;
        int paints;
        int measures;

        Counting(BubbleStyle style) {
            this.style = style;
        }

        @Override
        public BubbleMetrics paint(BubbleBox box, BubblePainter painter) {
            if (painter == BubbleRenderer.NO_PAINT) {
                measures++;
            } else {
                paints++;
            }
            return style.paint(box, painter);
        }

        @Override
        public Opening opening(BubbleBox box) {
            return style.opening(box);
        }

        @Override
        public int textColor() {
            return style.textColor();
        }

        @Override
        public boolean textShadow() {
            return style.textShadow();
        }

        @Override
        public TabLook tab() {
            return style.tab();
        }

        @Override
        public boolean lightBackground() {
            return style.lightBackground();
        }

        @Override
        public boolean centredText() {
            return style.centredText();
        }
    }
}
