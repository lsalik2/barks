package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;
import net.minecraft.network.chat.Style;
import net.slk.barks.client.BubbleLayout;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.core.markup.Glyph;
import org.junit.jupiter.api.Test;

/** Letters are 6 wide and spaces 4, unless a test says otherwise; rows are 9 tall, as the font's lines are. */
class TextLayoutTest {
    private static final int LINE_HEIGHT = 9;
    private static final ToIntFunction<Glyph<Style>> ADVANCE = g -> g.codePoint() == ' ' ? 4 : 6;

    private static List<Glyph<Style>> glyphs(String text) {
        List<Glyph<Style>> glyphs = new ArrayList<>();
        text.codePoints().forEach(cp -> glyphs.add(new Glyph<>(cp, Style.EMPTY, Set.of(), 0, 1f)));
        return glyphs;
    }

    private static int[][] advances(List<List<Glyph<Style>>> rows, ToIntFunction<Glyph<Style>> advance) {
        int[][] advances = new int[rows.size()][];
        for (int r = 0; r < rows.size(); r++) {
            advances[r] = rows.get(r).stream().mapToInt(advance).toArray();
        }
        return advances;
    }

    private static GlyphPose[] poses(int n) {
        GlyphPose[] poses = new GlyphPose[n];
        for (int i = 0; i < n; i++) {
            poses[i] = new GlyphPose();
        }
        return poses;
    }

    /** The rows and line of "ab cdef", wrapped at its space into [ab] and [cdef]; the space is dropped. */
    private static TextLayout twoRows(List<Glyph<Style>> line) {
        List<List<Glyph<Style>>> rows = List.of(line.subList(0, 2), line.subList(3, 7));
        return TextLayout.of(rows, line, advances(rows, g -> 6), LINE_HEIGHT);
    }

    /** Today's text block: the widest row's advances, and every row a line tall, less the last row's gap. */
    private static int[] today(List<List<Glyph<Style>>> rows, ToIntFunction<Glyph<Style>> advance) {
        int width = 0;
        for (List<Glyph<Style>> row : rows) {
            width = Math.max(width, row.stream().mapToInt(advance).sum());
        }
        return new int[] {width, Math.max(1, rows.size()) * LINE_HEIGHT - 1};
    }

    @Test
    void restingSizeMatchesToday() {
        // Advances that differ by letter, as the font's do.
        ToIntFunction<Glyph<Style>> advance = g -> g.codePoint() == ' ' ? 4 : g.codePoint() == 'i' ? 2 : 3 + g.codePoint() % 4;
        for (String text : List.of("Welcome to the laboratory!",
                "Welcome to the laboratory! Every channeler starts the same way, and so will you, in time.")) {
            List<Glyph<Style>> line = glyphs(text);
            List<List<Glyph<Style>>> rows = BubbleLayout.wrap(line, advance, BubbleLayout.MAX_WIDTH);
            TextLayout layout = TextLayout.of(rows, line, advances(rows, advance), LINE_HEIGHT);
            TextLayout.Size size = layout.measure(poses(line.size()));
            int[] today = today(rows, advance);
            assertEquals(today[0], size.width(), text);
            assertEquals(today[1], size.height(), text);
        }
        List<Glyph<Style>> three = glyphs("Welcome to the laboratory! Every channeler starts the same way, and so will you.");
        List<List<Glyph<Style>>> rows = BubbleLayout.wrap(three, advance, BubbleLayout.MAX_WIDTH);
        assertEquals(3, rows.size());
        TextLayout.Size size = TextLayout.of(rows, three, advances(rows, advance), LINE_HEIGHT).measure(poses(three.size()));
        assertEquals(today(rows, advance)[0], size.width());
        assertEquals(3 * LINE_HEIGHT - 1, size.height());
    }

    @Test
    void restingPlacesMatchToday() {
        List<Glyph<Style>> line = glyphs("ab cdef");
        TextLayout layout = twoRows(line);
        GlyphPose[] poses = poses(line.size());
        float[] x = new float[line.size()];
        float[] y = new float[line.size()];
        layout.place(poses, 5, 4, true, 24, x, y);
        // Row 0 is 12 wide, centred in 24: it starts 6 in, as Placement.rowX puts it.
        assertEquals(Placement.rowX(5, 24, 12, true), x[0], 1e-5);
        assertEquals(Placement.rowX(5, 24, 12, true) + 6, x[1], 1e-5);
        assertEquals(4, y[0], 1e-5);
        for (int i = 3; i < 7; i++) {
            assertEquals(5 + 6 * (i - 3), x[i], 1e-5);
            assertEquals(4 + LINE_HEIGHT, y[i], 1e-5);
        }
        layout.place(poses, 5, 4, false, 24, x, y);
        assertEquals(5, x[0], 1e-5);
        assertEquals(11, x[1], 1e-5);
        // An odd slack leaves half a pixel to the left, as today.
        List<Glyph<Style>> odd = glyphs("abc");
        List<List<Glyph<Style>>> rows = List.of(odd);
        TextLayout.of(rows, odd, new int[][] {{6, 6, 5}}, LINE_HEIGHT).place(poses(3), 0, 0, true, 20, x, y);
        assertEquals(Placement.rowX(0, 20, 17, true), x[0], 1e-5);
    }

    @Test
    void stretchWidensOnlyItsRow() {
        List<Glyph<Style>> line = glyphs("ab cdef");
        TextLayout layout = twoRows(line);
        GlyphPose[] poses = poses(line.size());
        assertEquals(24, layout.measure(poses).width());
        poses[0].layoutX = 3;
        poses[1].layoutX = 3;
        assertEquals(36, layout.measure(poses).width(), "row 0 is now the widest");
        poses[1].layoutX = 1;
        poses[0].layoutX = 2;
        assertEquals(24, layout.measure(poses).width(), "row 0 is 18 wide, so row 1 is still the widest");
        assertEquals(2 * LINE_HEIGHT - 1, layout.measure(poses).height(), "stretching never makes a row taller");
    }

    @Test
    void swellMakesItsRowTaller() {
        List<Glyph<Style>> line = glyphs("ab cdef");
        TextLayout layout = twoRows(line);
        GlyphPose[] poses = poses(line.size());
        for (int i = 3; i < 7; i++) {
            poses[i].layoutY = 2;
        }
        assertEquals(9 + 18 - 1, layout.measure(poses).height());
        float[] x = new float[line.size()];
        float[] y = new float[line.size()];
        int textY = 4;
        layout.place(poses, 5, textY, false, 24, x, y);
        assertEquals(textY, y[0], 1e-5);
        assertEquals(textY, y[1], 1e-5);
        for (int i = 3; i < 7; i++) {
            assertEquals(textY + 9, y[i], 1e-5);
            // drawn 18 tall, so the row ends where the text block does: its bottom stays on the anchor, and it grows up
            assertEquals(textY + layout.measure(poses).height() + 1, y[i] + LINE_HEIGHT * poses[i].layoutY, 1e-5);
        }
    }

    @Test
    void tallLettersSitOnTheirRowsBaseline() {
        List<Glyph<Style>> line = glyphs("ab cdef");
        TextLayout layout = twoRows(line);
        GlyphPose[] poses = poses(line.size());
        poses[4].layoutY = 2; // one letter of row 1 swells
        float[] x = new float[line.size()];
        float[] y = new float[line.size()];
        layout.place(poses, 0, 0, false, 24, x, y);
        assertEquals(9, y[4], 1e-5, "the tall letter fills its row from the top");
        assertEquals(18, y[3], 1e-5, "the others sit at its foot");
        assertEquals(18, y[5], 1e-5);
    }

    @Test
    void emphasisNeverRewraps() {
        // 15 letters, a 6-letter word and two spaces: 90 + 36 + 8 = 134 px, under the 140 px wrap.
        List<Glyph<Style>> line = glyphs("abcdefg HUGEEE hijklmno");
        List<List<Glyph<Style>>> rows = BubbleLayout.wrap(line, ADVANCE, BubbleLayout.MAX_WIDTH);
        assertEquals(1, rows.size());
        TextLayout layout = TextLayout.of(rows, line, advances(rows, ADVANCE), LINE_HEIGHT);
        GlyphPose[] poses = poses(line.size());
        assertEquals(134, layout.measure(poses).width());
        for (int i = 8; i < 14; i++) {
            poses[i].layoutX = 1.7f;
        }
        TextLayout.Size size = layout.measure(poses);
        assertEquals(Math.round(134 + 0.7f * 36), size.width());
        assertTrue(size.width() > BubbleLayout.MAX_WIDTH);
        assertEquals(LINE_HEIGHT - 1, size.height(), "still one row");
        float[] x = new float[line.size()];
        float[] y = new float[line.size()];
        layout.place(poses, 0, 0, false, size.width(), x, y);
        assertEquals(0, y[22], 1e-5, "the last letter stays on the first row");
        assertEquals(7 * 6 + 4 + 6 * 6 * 1.7f + 4, x[15], 1e-3, "and moves along with the word");
    }

    @Test
    void anEmptyLineIsOneRowTall() {
        TextLayout layout = TextLayout.of(List.of(), List.of(), new int[0][], LINE_HEIGHT);
        TextLayout.Size size = layout.measure(new GlyphPose[0]);
        assertEquals(0, size.width());
        assertEquals(LINE_HEIGHT - 1, size.height());
    }

    @Test
    void aLargePictureMakesItsRowTallerAndCentresTheLettersOnIt() {
        List<Glyph<Style>> line = glyphs("ab"); // "b" stands in for a large picture: 16 wide, 17 tall
        TextLayout layout = TextLayout.of(List.of(line), line, new int[][] {{6, 16}}, new int[][] {{9, 17}}, LINE_HEIGHT);
        GlyphPose[] poses = poses(2);
        assertEquals(new TextLayout.Size(22, 16), layout.measure(poses));
        float[] x = new float[2];
        float[] y = new float[2];
        layout.place(poses, 0, 0, false, 22, x, y);
        assertEquals(4f, y[0], "the 9-px letter cell is centred in the 17-px row: (17 - 9) / 2");
        assertEquals(0f, y[1], "the picture fills its row");
        assertEquals(6f, x[1]);
    }

    @Test
    void aRowWithNoLargePictureKeepsItsLettersOnTheFoot() {
        List<Glyph<Style>> line = glyphs("ab");
        TextLayout layout = TextLayout.of(List.of(line), line, new int[][] {{6, 8}}, new int[][] {{9, 9}}, LINE_HEIGHT);
        GlyphPose[] poses = poses(2);
        poses[1].layoutY = 2; // a swollen letter grows its row, and the other still stands on the foot
        float[] x = new float[2];
        float[] y = new float[2];
        layout.place(poses, 0, 0, false, 14, x, y);
        assertEquals(9f, y[0], "the letter stands on the foot of a row that only swelled");
        assertEquals(0f, y[1]);
    }
}
