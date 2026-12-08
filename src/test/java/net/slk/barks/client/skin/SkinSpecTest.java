package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.skin.SkinSpec.Animation;
import net.slk.barks.client.skin.SkinSpec.Box;
import net.slk.barks.client.skin.SkinSpec.Part;
import net.slk.barks.client.skin.SkinSpec.Piece;
import net.slk.barks.client.skin.SkinSpec.Reply;
import net.slk.barks.client.skin.SkinSpec.Sides;
import net.slk.barks.client.skin.SkinSpec.Tab;
import net.slk.barks.client.skin.SkinSpec.Tail;
import net.slk.barks.client.skin.SkinSpec.Text;
import org.junit.jupiter.api.Test;

/** Skin files: what each key reads, what a file leaves out defaults to, and the problems a file or its picture can have. */
class SkinSpecTest {
    /** The mockup's wood sign, in the file's keys: a 22x24 picture with the box, the tail and the tab on it. */
    private static final String WOOD_SIGN = """
            {"texture": "test:wood_sign",
             "box": {"x": 0, "y": 0, "width": 13, "height": 13, "corner": 4},
             "tail": {"x": 15, "y": 0, "width": 7, "height": 4},
             "tab": {"x": 0, "y": 15, "width": 12, "height": 9, "corner": 3},
             "text": {"color": "#3B2410", "light": true}}""";

    /** Only what a skin needs: a 14x9 picture. */
    private static final String MINIMAL = """
            {"texture": "test:plain",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}}""";

    /** A skin with every key: a 40x40 picture in 2 frames. */
    private static final String FULL = """
            {"texture": "test:full",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": {"left": 3, "top": 2, "right": 4, "bottom": 3}},
             "outline": {"left": 1, "top": 0, "right": 2, "bottom": 1},
             "tail": {"x": 10, "y": 0, "width": 5, "height": 4, "overlap": 2},
             "tab": {"x": 0, "y": 10, "width": 7, "height": 5, "corner": 2, "inset": 3, "overlap": 1, "text": "#80FFEE00"},
             "text": {"color": "#C0101010", "shadow": true, "light": true, "centered": false},
             "padding": 5,
             "shapes": {"thought": {"box": {"x": 20, "y": 0, "width": 9, "height": 9, "corner": 4}},
                        "shout": {"tail": {"x": 30, "y": 0, "width": 3, "height": 3}},
                        "whisper": {"tail": {"x": 10, "y": 5, "width": 3, "height": 2, "overlap": 0}}},
             "edges": {"spiky": {"box": {"x": 20, "y": 10, "width": 9, "height": 9, "corner": 4},
                                 "tail": {"x": 30, "y": 10, "width": 3, "height": 3, "overlap": 0}}},
             "reply": {"box": {"x": 0, "y": 16, "width": 5, "height": 4, "corner": {"left": 2, "top": 1, "right": 2, "bottom": 2}}, "band": 2},
             "animation": {"frames": 2, "frame_time": 5},
             "player_choice": false,
             "name": "skin.test.full"}""";

    private static DataResult<SkinSpec> parse(String json) {
        return SkinSpec.parse(JsonParser.parseString(json));
    }

    private static SkinSpec parses(String json) {
        DataResult<SkinSpec> result = parse(json);
        assertTrue(result.error().isEmpty(), () -> result.error().get().message());
        return result.getOrThrow();
    }

    /** Parses a file that is wrong, and gives the error. */
    private static String problem(String json) {
        return parse(json).error().orElseThrow(() -> new AssertionError("no problem: " + json)).message();
    }

    private static void assertNamed(List<String> problems, String field) {
        assertTrue(problems.stream().anyMatch(problem -> problem.startsWith(field + ": ")), field + " is not in " + problems);
    }

    @Test
    void theMockupsSkinParses() {
        SkinSpec skin = parses(WOOD_SIGN);
        assertEquals(Identifier.fromNamespaceAndPath("test", "wood_sign"), skin.texture());
        assertEquals(new Box(new Piece(0, 0, 13, 13), Sides.all(4)), skin.box());
        assertEquals(new Tail(new Piece(15, 0, 7, 4), 1), skin.tail());
        assertEquals(Optional.of(new Tab(new Box(new Piece(0, 15, 12, 9), Sides.all(3)), 6, 4, 0xFFFFFFFF)), skin.tab());
        assertEquals(new Text(0xFF3B2410, false, true, true), skin.text());
        assertEquals(List.of(), skin.problems(22, 24), "every piece fits the mockup's picture");
    }

    @Test
    void aMinimalSkinParses() {
        SkinSpec skin = parses(MINIMAL);
        assertEquals(Sides.all(0), skin.outline());
        assertEquals(Sides.all(3), skin.padding(), "the padding is the corner");
        assertEquals(1, skin.tail().overlap());
        assertEquals(Optional.empty(), skin.tab());
        assertEquals(new Text(0xFF202020, false, false, true), skin.text());
        assertEquals(Map.of(), skin.shapes());
        assertEquals(Map.of(), skin.edges());
        assertEquals(Optional.empty(), skin.reply());
        assertEquals(Optional.empty(), skin.animation());
        assertTrue(skin.playerChoice());
        assertEquals(Optional.empty(), skin.name());
        assertEquals(List.of(), skin.problems(14, 9));
    }

    @Test
    void cornersPerSide() {
        SkinSpec skin = parses(MINIMAL.replace("\"corner\": 3", "\"corner\": {\"left\": 1, \"top\": 2, \"right\": 3, \"bottom\": 4}"));
        assertEquals(new Sides(1, 2, 3, 4), skin.box().corner());
        assertEquals(new Sides(1, 2, 3, 4), skin.padding(), "each side's padding is its corner");
        SkinSpec padded = parses(MINIMAL.replace("\"text\"", "\"outline\": {\"left\": 0, \"top\": 1, \"right\": 2, \"bottom\": 3}, "
                + "\"padding\": {\"left\": 4, \"top\": 5, \"right\": 6, \"bottom\": 7}, \"text\""));
        assertEquals(new Sides(0, 1, 2, 3), padded.outline());
        assertEquals(new Sides(4, 5, 6, 7), padded.padding());
        assertEquals(Sides.all(2), parses(MINIMAL.replace("\"text\"", "\"padding\": 2, \"text\"")).padding());
        // a side left out of the object form is an error, not a guess
        assertTrue(problem(MINIMAL.replace("\"corner\": 3", "\"corner\": {\"left\": 1, \"top\": 2, \"right\": 3}"))
                .contains("box.corner.bottom: missing"));
        assertTrue(problem(MINIMAL.replace("\"corner\": 3", "\"corner\": \"3\"")).startsWith("box.corner: "));
    }

    @Test
    void theDefaultPaddingIsTheCornerInsideTheOutline() {
        SkinSpec skin = parses(MINIMAL.replace("\"text\"", "\"outline\": {\"left\": 0, \"top\": 1, \"right\": 2, \"bottom\": 3}, \"text\""));
        assertEquals(new Sides(3, 2, 1, 0), skin.box().innerCorner(skin.outline()));
        assertEquals(new Sides(3, 2, 1, 0), skin.padding(), "each side's padding is its corner less its outline");
        assertFalse(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, skin).getOrThrow().getAsJsonObject().has("padding"),
                "the default padding is left out");
        // a padding of the whole corner is written, so it reads back as it was
        SkinSpec whole = parses(MINIMAL.replace("\"text\"", "\"outline\": 1, \"padding\": 3, \"text\""));
        assertEquals(Sides.all(3), whole.padding());
        assertEquals(whole, parses(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, whole).getOrThrow().toString()));
        // an outline deeper than its corner still reads, with no padding there, and is a problem against the picture
        SkinSpec deep = parses(MINIMAL.replace("\"text\"", "\"outline\": 4, \"text\""));
        assertEquals(Sides.all(0), deep.padding());
        assertNamed(deep.problems(14, 9), "outline");
    }

    /** {@link #MINIMAL} with a thought, a spiky edge and replies of their own box art, each with bigger corners on one side. */
    private static final String BIG_CORNERS = MINIMAL.replace("\"text\"", """
            "outline": 1,
             "shapes": {"thought": {"box": {"x": 0, "y": 9, "width": 13, "height": 13, "corner": {"left": 6, "top": 1, "right": 2, "bottom": 3}}}},
             "edges": {"spiky": {"box": {"x": 13, "y": 9, "width": 13, "height": 13, "corner": {"left": 2, "top": 5, "right": 1, "bottom": 2}}},
                       "droopy": {"tail": {"x": 9, "y": 0, "width": 5, "height": 3}}},
             "reply": {"box": {"x": 26, "y": 9, "width": 13, "height": 13, "corner": {"left": 1, "top": 1, "right": 7, "bottom": 2}}},
             "text\"""");

    @Test
    void theDefaultPaddingClearsTheCornersOfEveryBox() {
        // The box's corners are 3, the thought's are biggest on the left, the spiky edge's at the top and the reply's on the
        // right: a file without a padding has on each side the biggest of them, less the outline of 1, so text sits on no
        // box's corner. A tail-only part adds nothing.
        SkinSpec skin = parses(BIG_CORNERS);
        assertEquals(new Sides(6 - 1, 5 - 1, 7 - 1, 3 - 1), skin.padding());
        assertEquals(List.of(), skin.problems(40, 22));
        assertFalse(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, skin).getOrThrow().getAsJsonObject().has("padding"),
                "the default padding is left out");
        assertEquals(skin, parses(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, skin).getOrThrow().toString()));
        // the box's own corner, where it is the biggest
        SkinSpec thought = parses(MINIMAL.replace("\"text\"", "\"shapes\": {\"thought\": {\"box\": {\"x\": 0, \"y\": 0, \"width\": 9, "
                + "\"height\": 9, \"corner\": {\"left\": 4, \"top\": 1, \"right\": 1, \"bottom\": 1}}}}, \"text\""));
        assertEquals(new Sides(4, 3, 3, 3), thought.padding());
    }

    @Test
    void anExplicitPaddingIsKeptWhateverTheBoxes() {
        for (String padding : List.of("1", "{\"left\": 0, \"top\": 9, \"right\": 2, \"bottom\": 3}", "{\"left\": 5, \"top\": 4, \"right\": 6, \"bottom\": 2}")) {
            SkinSpec skin = parses(BIG_CORNERS.replace("\"text\"", "\"padding\": " + padding + ", \"text\""));
            Sides written = padding.length() == 1 ? Sides.all(1) : padding.contains("\"left\": 0") ? new Sides(0, 9, 2, 3) : new Sides(5, 4, 6, 2);
            assertEquals(written, skin.padding(), padding);
            // it reads back the same, written out, or left out when it is what a file without it has
            assertEquals(skin, parses(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, skin).getOrThrow().toString()), padding);
        }
    }

    @Test
    void everyKeyReads() {
        SkinSpec skin = parses(FULL);
        assertEquals(new Sides(1, 0, 2, 1), skin.outline());
        assertEquals(new Tail(new Piece(10, 0, 5, 4), 2), skin.tail());
        assertEquals(Optional.of(new Tab(new Box(new Piece(0, 10, 7, 5), Sides.all(2)), 3, 1, 0x80FFEE00)), skin.tab());
        assertEquals(new Text(0xC0101010, true, true, false), skin.text());
        assertEquals(Sides.all(5), skin.padding());
        assertEquals(new Part(Optional.of(new Box(new Piece(20, 0, 9, 9), Sides.all(4))), Optional.empty()),
                skin.shapes().get(BarkShape.THOUGHT));
        assertEquals(new Part(Optional.empty(), Optional.of(new Tail(new Piece(30, 0, 3, 3), 1))), skin.shapes().get(BarkShape.SHOUT));
        assertEquals(new Part(Optional.empty(), Optional.of(new Tail(new Piece(10, 5, 3, 2), 0))), skin.shapes().get(BarkShape.WHISPER));
        assertEquals(new Part(Optional.of(new Box(new Piece(20, 10, 9, 9), Sides.all(4))), Optional.of(new Tail(new Piece(30, 10, 3, 3), 0))),
                skin.edges().get(BarkEdge.Move.SPIKY));
        assertEquals(Optional.of(new Reply(Optional.of(new Box(new Piece(0, 16, 5, 4), new Sides(2, 1, 2, 2))), 2)), skin.reply());
        assertEquals(Optional.of(new Animation(2, 5)), skin.animation());
        assertFalse(skin.playerChoice());
        assertEquals(Optional.of("skin.test.full"), skin.name());
        assertEquals(List.of(), skin.problems(40, 40));
        assertEquals(new Reply(Optional.empty(), 1), parses(MINIMAL.replace("\"text\"", "\"reply\": {}, \"text\"")).reply().orElseThrow());
        assertEquals(new Animation(4, 1), parses(MINIMAL.replace("\"text\"", "\"animation\": {\"frames\": 4}, \"text\"")).animation().orElseThrow());
    }

    @Test
    void aFullSkinRoundTrips() {
        SkinSpec skin = parses(FULL);
        assertEquals(skin, parses(SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, skin).getOrThrow().toString()));
        SkinSpec minimal = parses(MINIMAL);
        assertEquals(JsonParser.parseString(MINIMAL), SkinSpec.CODEC.encodeStart(JsonOps.INSTANCE, minimal).getOrThrow(),
                "the defaults are left out");
    }

    @Test
    void theRecordsRefuseWhatAFileCannotSay() {
        // so a skin made in Java holds what the checks and the painter count on, like at least one frame
        assertThrows(IllegalArgumentException.class, () -> new Piece(-1, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new Piece(0, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Sides(0, 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Tail(new Piece(0, 0, 1, 1), -1));
        assertThrows(IllegalArgumentException.class, () -> new Tab(new Box(new Piece(0, 0, 3, 3), Sides.all(1)), -1, 4, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> new Reply(Optional.empty(), -1));
        assertThrows(IllegalArgumentException.class, () -> new Animation(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Animation(2, 0));
        assertThrows(IllegalArgumentException.class, () -> new Part(Optional.empty(), Optional.empty()));
    }

    @Test
    void aShapeOrEdgeWithNoArtIsAnError() {
        // {} would draw the skin's box and tail with none of Barks's dots, jags or edge, which no file means to ask for
        for (String key : List.of("thought", "shout", "whisper")) {
            String message = problem(MINIMAL.replace("\"text\"", "\"shapes\": {\"" + key + "\": {}}, \"text\""));
            assertTrue(message.startsWith("shapes." + key + ": "), message);
            assertTrue(message.contains("a box, a tail or both"), message);
        }
        for (String key : List.of("spiky", "puffy", "wobbly", "droopy")) {
            assertTrue(problem(MINIMAL.replace("\"text\"", "\"edges\": {\"" + key + "\": {}}, \"text\"")).startsWith("edges." + key + ": "),
                    key);
        }
        // one is enough
        String box = "{\"box\": {\"x\": 0, \"y\": 0, \"width\": 9, \"height\": 9, \"corner\": 3}}";
        String tail = "{\"tail\": {\"x\": 9, \"y\": 0, \"width\": 5, \"height\": 3}}";
        SkinSpec skin = parses(MINIMAL.replace("\"text\"", "\"shapes\": {\"shout\": " + box + "}, \"edges\": {\"droopy\": " + tail + "}, \"text\""));
        assertTrue(skin.shapes().get(BarkShape.SHOUT).box().isPresent());
        assertTrue(skin.edges().get(BarkEdge.Move.DROOPY).tail().isPresent());
    }

    @Test
    void anUnknownKeyIsAProblem() {
        assertTrue(problem(MINIMAL.replace("\"box\"", "\"boxx\"")).startsWith("boxx: unknown key"));
        assertTrue(problem(MINIMAL.replace("\"corner\"", "\"corners\"")).startsWith("box.corners: unknown key"));
        assertTrue(problem(MINIMAL.replace("\"color\"", "\"colour\"")).startsWith("text.colour: unknown key"));
        // the key is centered, as color is spelled
        assertEquals("text.centred: unknown key; the keys are centered, color, light, shadow",
                problem(MINIMAL.replace("\"#202020\"", "\"#202020\", \"centred\": false")));
        assertFalse(parses(MINIMAL.replace("\"#202020\"", "\"#202020\", \"centered\": false")).text().centered());
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"tab\": {\"x\": 0, \"y\": 0, \"width\": 3, \"height\": 3, \"corner\": 1, "
                + "\"text_color\": \"#FFFFFF\"}, \"text\"")).startsWith("tab.text_color: unknown key"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"animation\": {\"frames\": 2, \"frametime\": 2}, \"text\""))
                .startsWith("animation.frametime: unknown key"));
    }

    @Test
    void aWrongValueNamesItsField() {
        assertTrue(problem(MINIMAL.replace("\"x\": 0, \"y\": 0, \"width\": 9", "\"x\": -1, \"y\": 0, \"width\": 9")).startsWith("box.x: "));
        assertTrue(problem(MINIMAL.replace("\"width\": 5", "\"width\": 0")).startsWith("tail.width: "));
        assertTrue(problem(MINIMAL.replace("\"width\": 5", "\"width\": 4.5")).startsWith("tail.width: "), "a fraction is not cut down");
        assertTrue(problem(MINIMAL.replace("\"corner\": 3", "\"corner\": -1")).startsWith("box.corner: "));
        assertTrue(problem(MINIMAL.replace("\"color\": \"#202020\"", "\"shadow\": true")).startsWith("text.color: missing"));
        assertTrue(problem(MINIMAL.replace("\"tail\": {\"x\": 9, \"y\": 0, \"width\": 5, \"height\": 3},", "")).startsWith("tail: missing"));
        assertTrue(problem(MINIMAL.replace("\"test:plain\"", "\"Test:Plain\"")).startsWith("texture: "));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"name\": \" \", \"text\"")).startsWith("name: "));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"animation\": {\"frames\": 0}, \"text\"")).startsWith("animation.frames: "));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"animation\": {\"frames\": 2, \"frame_time\": 0}, \"text\""))
                .startsWith("animation.frame_time: "));
        for (String color : List.of("\"202020\"", "\"#20202\"", "\"#2020202\"", "\"#GG2020\"", "2105376", "\"#FF202020FF\"")) {
            assertTrue(problem(MINIMAL.replace("\"#202020\"", color)).startsWith("text.color: "), color);
        }
        assertEquals(0x00202020, parses(MINIMAL.replace("\"#202020\"", "\"#00202020\"")).text().color(), "an alpha of 0 is kept");
        assertTrue(problem("[]").startsWith("a skin is an object"));
    }

    @Test
    void sizesAtTheirMaximumsLoad() {
        // 64 for the padding, the outline and the tab's inset, and 256 for every piece's width and height
        SkinSpec padded = parses(MINIMAL.replace("\"text\"", "\"padding\": 64, \"outline\": 64, \"text\""));
        assertEquals(Sides.all(SkinSpec.MAX_INSET), padded.padding());
        assertEquals(Sides.all(SkinSpec.MAX_INSET), padded.outline());
        assertEquals(new Sides(64, 1, 64, 2), parses(MINIMAL.replace("\"text\"", "\"padding\": {\"left\": 64, \"top\": 1, \"right\": 64, "
                + "\"bottom\": 2}, \"outline\": {\"left\": 0, \"top\": 64, \"right\": 0, \"bottom\": 64}, \"text\"")).padding());
        String box = "\"box\": {\"x\": 0, \"y\": 0, \"width\": 256, \"height\": 256, \"corner\": 3}";
        String tail = "\"tail\": {\"x\": 0, \"y\": 0, \"width\": 256, \"height\": 256}";
        SkinSpec big = parses("{\"texture\": \"test:big\", " + box + ", " + tail + ", \"tab\": {\"x\": 0, \"y\": 0, \"width\": 256, \"height\": 256, "
                + "\"corner\": 3, \"inset\": 64}, \"text\": {\"color\": \"#202020\"}, \"shapes\": {\"thought\": {" + box + ", " + tail + "}}, "
                + "\"edges\": {\"spiky\": {" + box + ", " + tail + "}}, \"reply\": {" + box + "}}");
        assertEquals(new Piece(0, 0, SkinSpec.MAX_PIECE, SkinSpec.MAX_PIECE), big.box().piece());
        assertEquals(64, big.tab().orElseThrow().inset());
        assertEquals(List.of(), big.problems(256, 256));
    }

    @Test
    void aSizePastItsMaximumIsAProblemNamingItsField() {
        assertEquals("padding: must be at most 64, not 65", problem(MINIMAL.replace("\"text\"", "\"padding\": 65, \"text\"")));
        assertEquals("padding: must be at most 64, not 200", problem(MINIMAL.replace("\"text\"", "\"padding\": 200, \"text\"")));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"padding\": {\"left\": 1, \"top\": 65, \"right\": 1, \"bottom\": 1}, \"text\""))
                .startsWith("padding.top: must be at most 64, not 65"));
        assertEquals("outline: must be at most 64, not 65", problem(MINIMAL.replace("\"text\"", "\"outline\": 65, \"text\"")));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"outline\": {\"left\": 0, \"top\": 0, \"right\": 65, \"bottom\": 0}, \"text\""))
                .startsWith("outline.right: must be at most 64, not 65"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"tab\": {\"x\": 0, \"y\": 0, \"width\": 5, \"height\": 5, \"corner\": 1, "
                + "\"inset\": 65}, \"text\"")).startsWith("tab.inset: must be at most 64, not 65"));
        assertTrue(problem(MINIMAL.replace("\"width\": 9", "\"width\": 257")).startsWith("box.width: must be at most 256, not 257"));
        assertTrue(problem(MINIMAL.replace("\"height\": 3", "\"height\": 257")).startsWith("tail.height: must be at most 256, not 257"));
        String big = "{\"x\": 0, \"y\": 0, \"width\": 257, \"height\": 9, \"corner\": 3}";
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"tab\": " + big + ", \"text\"")).startsWith("tab.width: must be at most 256"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"shapes\": {\"thought\": {\"box\": " + big + "}}, \"text\""))
                .startsWith("shapes.thought.box.width: must be at most 256"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"edges\": {\"droopy\": {\"tail\": {\"x\": 0, \"y\": 0, \"width\": 5, "
                + "\"height\": 257}}}, \"text\"")).startsWith("edges.droopy.tail.height: must be at most 256"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"reply\": {\"box\": " + big + "}, \"text\"")).startsWith("reply.box.width: must be "
                + "at most 256"));
        // a number past what an int holds names the field's maximum, which the schema says too
        assertEquals("padding: must be a whole number at most 64, not 3.0E10", problem(MINIMAL.replace("\"text\"", "\"padding\": 3.0E10, \"text\"")));
        assertTrue(problem(MINIMAL.replace("\"width\": 9", "\"width\": 3.0E10")).startsWith("box.width: must be a whole number at most 256, not 3.0E10"));
        assertTrue(problem(MINIMAL.replace("\"x\": 9", "\"x\": 3.0E10")).startsWith("tail.x: must be a whole number at most 2147483647, not 3.0E10"));
        assertTrue(problem(MINIMAL.replace("\"width\": 9", "\"width\": 4.5")).startsWith("box.width: must be a whole number, not 4.5"));
    }

    @Test
    void aPieceOutsideTheSheetIsAProblem() {
        SkinSpec skin = parses(MINIMAL.replace("\"width\": 9, \"height\": 9", "\"width\": 13, \"height\": 13")
                .replace("\"x\": 9", "\"x\": 0"));
        List<String> problems = skin.problems(10, 10);
        assertNamed(problems, "box.piece");
        assertEquals(1, problems.size(), problems.toString());
        assertEquals(List.of(), skin.problems(13, 13));
        List<String> wood = parses(WOOD_SIGN).problems(21, 23);
        assertNamed(wood, "tail.piece");
        assertNamed(wood, "tab.piece");
    }

    @Test
    void cornersBiggerThanTheBoxAreAProblem() {
        assertNamed(parses(MINIMAL.replace("\"corner\": 3", "\"corner\": 5")).problems(14, 9), "box.corner");
        // corners that meet leave no middle to repeat
        assertNamed(parses(MINIMAL.replace("\"corner\": 3", "\"corner\": {\"left\": 4, \"top\": 1, \"right\": 5, \"bottom\": 1}"))
                .problems(14, 9), "box.corner");
        assertNamed(parses(MINIMAL.replace("\"corner\": 3", "\"corner\": {\"left\": 1, \"top\": 4, \"right\": 1, \"bottom\": 5}"))
                .problems(14, 9), "box.corner");
        assertEquals(List.of(), parses(MINIMAL.replace("\"corner\": 3", "\"corner\": 4")).problems(14, 9));
        assertNamed(parses(WOOD_SIGN.replace("\"corner\": 3", "\"corner\": 6")).problems(22, 24), "tab.corner");
    }

    @Test
    void framesMustDivideTheSheet() {
        String small = """
                {"texture": "test:flicker", "box": {"x": 0, "y": 0, "width": 3, "height": 3, "corner": 1},
                 "tail": {"x": 3, "y": 0, "width": 2, "height": 2}, "text": {"color": "#FFFFFF"}, "animation": {"frames": %d}}""";
        assertEquals(List.of(), parses(small.formatted(4)).problems(5, 16));
        List<String> three = parses(small.formatted(3)).problems(5, 16);
        assertNamed(three, "animation.frames");
        assertEquals(1, three.size(), three.toString());
        // each piece fits one frame, which is the picture's height over the frames
        assertNamed(parses(small.formatted(8)).problems(5, 16), "box.piece");
    }

    @Test
    void everyEdgeAndShapeKeyParses() {
        String part = "{\"box\": {\"x\": 0, \"y\": 0, \"width\": 9, \"height\": 9, \"corner\": 3}}";
        SkinSpec skin = parses(MINIMAL.replace("\"text\"", "\"shapes\": {\"thought\": " + part + ", \"shout\": " + part + ", \"whisper\": "
                + part + "}, \"edges\": {\"spiky\": " + part + ", \"puffy\": " + part + ", \"wobbly\": " + part + ", \"droopy\": " + part
                + "}, \"text\""));
        assertEquals(EnumSet.of(BarkShape.THOUGHT, BarkShape.SHOUT, BarkShape.WHISPER), EnumSet.copyOf(skin.shapes().keySet()));
        assertEquals(EnumSet.of(BarkEdge.Move.SPIKY, BarkEdge.Move.PUFFY, BarkEdge.Move.WOBBLY, BarkEdge.Move.DROOPY),
                EnumSet.copyOf(skin.edges().keySet()));
        // speech and plain are what a bubble is without a shape's or an edge's art, so they are no keys
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"shapes\": {\"speech\": " + part + "}, \"text\""))
                .startsWith("shapes.speech: unknown key; the keys are shout, thought, whisper"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"edges\": {\"plain\": " + part + "}, \"text\""))
                .startsWith("edges.plain: unknown key; the keys are droopy, puffy, spiky, wobbly"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"edges\": {\"puffy\": {\"box\": {}}}, \"text\"")).contains("edges.puffy.box.x: missing"));
        assertTrue(problem(MINIMAL.replace("\"text\"", "\"shapes\": {\"shout\": {\"tail\": 1}}, \"text\"")).startsWith("shapes.shout.tail: "));
    }

    @Test
    void partsAndRepliesAreCheckedAsTheBoxAndTailAre() {
        List<String> problems = parses(FULL).problems(31, 40);
        assertEquals(Set.of("shapes.shout.tail.piece", "edges.spiky.tail.piece"),
                Set.copyOf(problems.stream().map(problem -> problem.substring(0, problem.indexOf(':'))).toList()), problems.toString());
        assertNamed(parses(FULL).problems(28, 40), "shapes.thought.box.piece");
        assertNamed(parses(FULL.replace("\"left\": 2, \"top\": 1, \"right\": 2, \"bottom\": 2", "\"left\": 2, \"top\": 2, \"right\": 2, \"bottom\": 2"))
                .problems(40, 40), "reply.box.corner");
        assertNamed(parses(FULL.replace("\"animation\": {\"frames\": 2, \"frame_time\": 5}", "\"animation\": {\"frames\": 3}")).problems(40, 40),
                "animation.frames");
    }

    @Test
    void overlapsAndTheOutlineMustFit() {
        assertNamed(parses(MINIMAL.replace("\"height\": 3", "\"height\": 3, \"overlap\": 4")).problems(14, 9), "tail.overlap");
        assertEquals(List.of(), parses(MINIMAL.replace("\"height\": 3", "\"height\": 3, \"overlap\": 3")).problems(14, 9));
        assertNamed(parses(WOOD_SIGN.replace("\"corner\": 3", "\"corner\": 3, \"overlap\": 10")).problems(22, 24), "tab.overlap");
        // what is outside the outline is drawn as it is, so it lies in the corners and never in the middle, which repeats
        List<String> deep = parses(MINIMAL.replace("\"text\"", "\"outline\": {\"left\": 0, \"top\": 4, \"right\": 0, \"bottom\": 0}, \"text\""))
                .problems(14, 9);
        assertNamed(deep, "outline");
        assertTrue(deep.getFirst().contains("box.corner"), deep.toString());
        assertEquals(List.of(), parses(MINIMAL.replace("\"text\"", "\"outline\": 3, \"text\"")).problems(14, 9));
        assertTrue(parses(FULL.replace("\"outline\": {\"left\": 1, \"top\": 0, \"right\": 2, \"bottom\": 1}", "\"outline\": 3")).problems(40, 40)
                .stream().anyMatch(problem -> problem.startsWith("outline: ") && problem.contains("reply.box.corner")));
    }
}
