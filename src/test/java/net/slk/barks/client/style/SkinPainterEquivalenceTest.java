package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import org.junit.jupiter.api.Test;

/**
 * {@link SkinPainter} paints every look as {@link SkinPainterReference}, the painter as it was before it cut a reshaped
 * body's art in one pass, does as it painted a skin that centres its rows: the same metrics, the same image, pixel for
 * pixel, or the same size when it is too big. Only where the art's corners make the box bigger than the padded text is
 * the text's place left out, as the painter now puts the text in the middle of that room. Every skin in the test pack
 * and the docs examples is painted, and three more, with an outline on every side and a gold band of 2, with a gold
 * band of 0, and with a padding under its corners, through every shape, with a tail and without, every built-in
 * emotion's edge and more, at each frame of its cycle and of the skin's art; and replies, lit and shaded, tabs, tints,
 * boxes opening, a mod's edge and a box too big to paint.
 */
class SkinPainterEquivalenceTest {
    private static final Path TEST_PACK = Path.of("src", "gametest", "resources");
    private static final Path DOCS = Path.of("docs", "examples");

    /** The skins painted, by name. */
    private static final Map<String, Skin> SKINS = skins();

    @Test
    void everyEdgeAtEveryFrameOfItsCycleInEveryShape() {
        int paints = 0;
        for (Map.Entry<String, Skin> skin : SKINS.entrySet()) {
            for (Map.Entry<String, BarkEdge> edge : edges().entrySet()) {
                for (int frame : frames(edge.getValue())) {
                    for (BarkShape shape : BarkShape.values()) {
                        for (boolean tail : new boolean[] {true, false}) {
                            // the art's frame moves on with the edge's, as the renderer moves both on with the ticks
                            BubbleBox box = new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f, edge.getValue(),
                                    frame, 1f, 1f, 1f, false, 0, 1f, false, false, frame, null);
                            paints += same(skin, box, false, 0,
                                    edge.getKey() + " frame " + frame + " " + shape + " tail " + tail);
                        }
                    }
                }
            }
        }
        assertTrue(paints > 10_000, paints + " looks");
    }

    @Test
    void repliesLitShadedTabbedTintedAndSized() {
        int paints = 0;
        int[][] sizes = {{1, 1}, {3, 2}, {20, 8}, {60, 17}, {113, 8}, {140, 35}};
        for (Map.Entry<String, Skin> skin : SKINS.entrySet()) {
            for (Map.Entry<String, BarkEdge> edge : some().entrySet()) {
                for (int frame : new int[] {0, 5, 13, 33}) {
                    for (BarkShape shape : new BarkShape[] {BarkShape.SPEECH, BarkShape.THOUGHT, BarkShape.SHOUT}) {
                        for (int[] size : sizes) {
                            for (int variant = 0; variant < 32; variant++) {
                                boolean reply = (variant & 1) != 0;
                                boolean lit = (variant & 2) != 0;
                                int shade = (variant & 4) != 0 ? 0x5530A0FF : 0;
                                int tab = (variant & 8) != 0 ? 30 : 0;
                                OptionalInt tint = (variant & 16) != 0 ? OptionalInt.of(0xC08040) : OptionalInt.empty();
                                BubbleBox box = new BubbleBox(size[0], size[1], shape, true, tint, 0.35f, edge.getValue(),
                                        frame, 1f, 1f, 1f, false, tab, 1f, lit, false, frame, null);
                                paints += same(skin, box, reply, shade, edge.getKey() + " frame " + frame + " " + shape
                                        + " " + size[0] + "x" + size[1] + " variant " + variant);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(paints > 10_000, paints + " looks");
    }

    @Test
    void boxesOpeningAndTheirTailsShowing() {
        int paints = 0;
        float[] opens = {0f, 0.1f, 0.35f, 0.7f, 1f};
        for (Map.Entry<String, Skin> skin : SKINS.entrySet()) {
            for (Map.Entry<String, BarkEdge> edge : some().entrySet()) {
                for (float widthOpen : opens) {
                    for (float heightOpen : opens) {
                        for (boolean lit : new boolean[] {false, true}) {
                            BubbleBox box = new BubbleBox(40, 17, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f,
                                    edge.getValue(), 7, widthOpen, heightOpen, 1f, false, 30, widthOpen, lit, false, 1,
                                    null);
                            paints += same(skin, box, false, 0, edge.getKey() + " open " + widthOpen + "x"
                                    + heightOpen + " lit " + lit);
                        }
                    }
                }
                for (float reveal : opens) {
                    for (BarkShape shape : BarkShape.values()) {
                        BubbleBox box = new BubbleBox(40, 8, shape, true, OptionalInt.empty(), 0.35f, edge.getValue(), 3,
                                0f, 0f, reveal, true, 0, 1f, false, false, 0, null);
                        paints += same(skin, box, false, 0, edge.getKey() + " tail only " + reveal + " " + shape);
                    }
                }
                for (boolean gone : new boolean[] {false, true}) {
                    for (float widen : new float[] {0f, 0.5f, 1f}) {
                        BubbleBox box = new BubbleBox(6, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f,
                                edge.getValue(), 11, 1f, 1f, 1f, false, 50, widen, false, gone, 2, null);
                        paints += same(skin, box, false, 0, edge.getKey() + " tab gone " + gone + " widen " + widen);
                    }
                }
            }
        }
        assertTrue(paints > 1_000, paints + " looks");
    }

    @Test
    void aModsEdgeAndABoxTooBig() {
        CustomEdge nub = CustomEdgeTest.edge("equivalence_nub", 2, outline -> {
            outline.fill(-1, 6);
            outline.fill(-2, 6);
            outline.clear(0, 0);
            outline.clear(1, 0);
        });
        for (Map.Entry<String, Skin> skin : SKINS.entrySet()) {
            for (BarkShape shape : BarkShape.values()) {
                for (boolean tail : new boolean[] {true, false}) {
                    for (boolean reply : new boolean[] {true, false}) {
                        BubbleBox box = new BubbleBox(20, 8, shape, tail, OptionalInt.empty(), 0.35f,
                                BarkEdge.spiky().size(3), 4, 1f, 1f, 1f, false, 0, 1f, reply, false, 0, nub);
                        same(skin, box, reply, 0, "custom " + shape + " tail " + tail + " reply " + reply);
                    }
                }
            }
            for (BarkEdge edge : List.of(BarkEdge.plain(), BarkEdge.wobbly())) {
                BubbleBox huge = new BubbleBox(600, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f, edge, 3, 1f, 1f,
                        1f, false, 0, 1f, false, false, 0, null);
                Painted wide = paint(true, skin.getValue(), huge, false, 0);
                assertTrue(wide.tooBig != null, "too big to paint");
                same(skin, huge, false, 0, "too big " + edge.move());
            }
        }
    }

    /**
     * Paints the look both ways and checks they agree: in every metric, but for the text's place where the art's
     * corners leave room round the padded text ({@link #fillsCorners}).
     *
     * @return 1, for counting
     */
    private static int same(Map.Entry<String, Skin> skin, BubbleBox box, boolean reply, int shade, String what) {
        Painted expected = paint(false, skin.getValue(), box, reply, shade);
        Painted actual = paint(true, skin.getValue(), box, reply, shade);
        String where = skin.getKey() + ": " + what;
        if (fillsCorners(skin.getValue().spec(), box)) {
            assertEquals(expected.metrics, actual.metrics, where);
        } else {
            assertEquals(withoutText(expected.metrics), withoutText(actual.metrics), where);
        }
        assertArrayEquals(expected.tooBig, actual.tooBig, where);
        assertArrayEquals(expected.place, actual.place, where);
        assertArrayEquals(expected.argb, actual.argb, where);
        return 1;
    }

    /**
     * Whether the padded text is as wide and as tall as the corners inside the outline of every box the skin draws: its
     * own, its reply's, and each shape's and edge's. Then no art leaves room round the text, and the painter puts it
     * where the reference did. Of the looks painted here, only the smallest lines, 1 by 1 and 3 by 2, in the wood sign
     * padded by 2, are short of the corners; every other skin's padding clears them.
     */
    private static boolean fillsCorners(SkinSpec spec, BubbleBox box) {
        SkinSpec.Sides pad = spec.padding();
        int width = pad.left() + box.textWidth() + pad.right();
        int height = pad.top() + box.textHeight() + pad.bottom();
        List<SkinSpec.Box> arts = new ArrayList<>();
        arts.add(spec.box());
        spec.reply().flatMap(SkinSpec.Reply::box).ifPresent(arts::add);
        spec.shapes().values().forEach(part -> part.box().ifPresent(arts::add));
        spec.edges().values().forEach(part -> part.box().ifPresent(arts::add));
        return arts.stream().map(art -> art.innerCorner(spec.outline())).allMatch(
                corner -> width >= corner.left() + corner.right() && height >= corner.top() + corner.bottom());
    }

    /**
     * {@code m} without the text's place: where the art's corners leave room round the padded text, the painter puts
     * the text in the middle of it, as {@link SkinPainterTest} checks, and the reference didn't.
     */
    private static BubbleMetrics withoutText(BubbleMetrics m) {
        return new BubbleMetrics(m.width(), m.height(), 0, 0, m.tailTipX(), m.tailTipY(), m.top(), m.tabX(), m.tabY());
    }

    /**
     * Paints a look with the painter, or with the reference as it painted a skin that centres its rows: the painter
     * places every skin's text block so, whether the skin centres its rows or not.
     */
    private static Painted paint(boolean now, Skin skin, BubbleBox box, boolean reply, int shade) {
        Painted painted = new Painted();
        painted.metrics = now ? SkinPainter.paint(skin, box, reply, shade, painted)
                : SkinPainterReference.paint(skin, box, true, reply, shade, painted);
        return painted;
    }

    /**
     * The edges painted: every built-in emotion's, by name, and more of each kind: spikes of other sizes and gaps, still
     * and crackling; puffs; ripples of other amounts and speeds; and droops with and without the drip.
     */
    private static Map<String, BarkEdge> edges() {
        Map<String, BarkEdge> edges = new LinkedHashMap<>();
        edges.put("plain", BarkEdge.plain());
        List<BarkEmotion> emotions = new ArrayList<>(BarkEmotions.all());
        emotions.sort((a, b) -> a.id().toString().compareTo(b.id().toString()));
        for (BarkEmotion emotion : emotions) {
            edges.put(emotion.id().toString(), emotion.edge());
        }
        edges.put("spiky 1", BarkEdge.spiky().size(1));
        edges.put("spiky 4 gap 3 crackling", BarkEdge.spiky().size(4).gap(3).flicker(true));
        edges.put("puffy", BarkEdge.puffy());
        edges.put("puffy 4", BarkEdge.puffy().size(4));
        edges.put("wobbly", BarkEdge.wobbly());
        edges.put("wobbly 4 at 2", BarkEdge.wobbly().amount(4).speed(2f));
        edges.put("wobbly 1 at 0.25", BarkEdge.wobbly().amount(1).speed(0.25f));
        edges.put("droopy", BarkEdge.droopy());
        edges.put("droopy 5 dripping", BarkEdge.droopy().sag(5).drip(true));
        edges.put("droopy 1 dripping", BarkEdge.droopy().sag(1).drip(true));
        return edges;
    }

    /** A few edges, one of each kind that moves and the plain one, for the looks that vary in other ways. */
    private static Map<String, BarkEdge> some() {
        Map<String, BarkEdge> edges = new LinkedHashMap<>();
        edges.put("plain", BarkEdge.plain());
        edges.put("spiky crackling", BarkEdge.spiky().flicker(true));
        edges.put("puffy", BarkEdge.puffy());
        edges.put("wobbly", BarkEdge.wobbly());
        edges.put("droopy dripping", BarkEdge.droopy().drip(true));
        return edges;
    }

    /** Each frame an edge shows over its cycle, as {@link BubbleBox#edgeFrame} works them out tick by tick. */
    private static Set<Integer> frames(BarkEdge edge) {
        Set<Integer> frames = new LinkedHashSet<>();
        for (int t = 0; t < 160; t++) {
            frames.add(BubbleBox.edgeFrame(edge, null, t, false));
        }
        return frames;
    }

    /**
     * The skins painted: the test pack's four and the docs example's, from their files, and the test pack's sign three times
     * more: with an outline of 1 at its left, right and bottom as well as its top's 5, and a gold band 2 deep; with its gold
     * band on the outline's border itself, 0 deep, where each pixel is lit by its neighbours; and with a padding of 2, under
     * its corners, so the smallest lines have room round them.
     */
    private static Map<String, Skin> skins() {
        Map<String, Skin> skins = new LinkedHashMap<>();
        Path pack = TEST_PACK.resolve(Path.of("assets", "barks_test"));
        for (String name : List.of("wood_sign", "wood_sign_animated", "wood_sign_minimal")) {
            skins.put("barks_test:" + name, skin(pack, name, null));
        }
        skins.put("default_redraw", skin(TEST_PACK.resolve(Path.of("resourcepacks", "default_redraw", "assets", "barks")),
                "default", null));
        skins.put("docs mypack:wood_sign", skin(DOCS.resolve(Path.of("assets", "mypack")), "wood_sign", null));
        skins.put("barks_test:wood_sign outlined all round, band 2", skin(pack, "wood_sign", json -> json
                .replace("\"outline\": { \"left\": 0, \"top\": 5, \"right\": 0, \"bottom\": 0 }",
                        "\"outline\": { \"left\": 1, \"top\": 5, \"right\": 1, \"bottom\": 1 }")
                .replace("\"band\": 1", "\"band\": 2")));
        skins.put("barks_test:wood_sign, band 0", skin(pack, "wood_sign",
                json -> json.replace("\"band\": 1", "\"band\": 0")));
        // a padding under its corners, so the smallest lines have room round them
        skins.put("barks_test:wood_sign, padding 2", skin(pack, "wood_sign",
                json -> json.replace("\"padding\": 5", "\"padding\": 2")));
        assertTrue(skins.get("barks_test:wood_sign outlined all round, band 2").spec().outline().left() == 1);
        return skins;
    }

    /** A skin read from a pack's folder: its file and its picture, the file changed by {@code edit} if given. */
    private static Skin skin(Path assets, String name, java.util.function.UnaryOperator<String> edit) {
        try {
            String json = Files.readString(assets.resolve(Path.of("barks", "skins", name + ".json")));
            if (edit != null) {
                String edited = edit.apply(json);
                assertTrue(!edited.equals(json), "the edit changed " + name);
                json = edited;
            }
            SkinSpec spec = SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
            BufferedImage picture = ImageIO.read(assets.resolve(Path.of("textures", "skins", name + ".png")).toFile());
            int width = picture.getWidth();
            int height = picture.getHeight();
            int[] argb = picture.getRGB(0, 0, width, height, null, 0, width);
            return new Skin(Identifier.fromNamespaceAndPath("equivalence", name), spec, width, height, argb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What a paint handed its painter, and where it said everything landed. */
    private static final class Painted implements BubblePainter {
        BubbleMetrics metrics;
        int[] place;
        int[] argb;
        int[] tooBig;
        int images;

        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
            throw new AssertionError("a skin paints one image, not rectangles");
        }

        @Override
        public void image(int x, int y, int width, int height, int[] argb) {
            assertEquals(0, images++, "one image");
            this.place = new int[] {x, y, width, height};
            this.argb = argb.clone();
        }

        @Override
        public void tooBig(int width, int height) {
            assertEquals(0, images++, "one image or one size");
            this.tooBig = new int[] {width, height};
        }
    }
}
