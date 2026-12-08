package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.ToIntFunction;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.Picture;
import org.junit.jupiter.api.Test;

/** Every glyph is 6 wide and a space 4 wide. */
class BubbleLayoutTest {
    private static final ToIntFunction<Glyph<String>> ADVANCE = g -> g.codePoint() == ' ' ? 4 : 6;

    private static List<Glyph<String>> glyphs(String text) {
        List<Glyph<String>> glyphs = new ArrayList<>();
        text.codePoints().forEach(cp -> glyphs.add(new Glyph<>(cp, null, Set.of(), 0, 1f)));
        return glyphs;
    }

    private static Glyph<String> picture() {
        return new Glyph<>(Glyph.OBJECT, null, Set.of(), 0, 1f,
                new Look(Paint.PLAIN, null, new Picture("minecraft:diamond", false)), List.of());
    }

    private static List<String> texts(List<List<Glyph<String>>> rows) {
        List<String> texts = new ArrayList<>();
        for (List<Glyph<String>> row : rows) {
            StringBuilder sb = new StringBuilder();
            row.forEach(g -> sb.appendCodePoint(g.codePoint()));
            texts.add(sb.toString());
        }
        return texts;
    }

    private static void assertNoRowWiderThan(int maxWidth, List<List<Glyph<String>>> rows) {
        for (List<Glyph<String>> row : rows) {
            int width = row.stream().mapToInt(ADVANCE).sum();
            assertTrue(width <= maxWidth, "row " + texts(List.of(row)) + " is " + width + " wide, more than " + maxWidth);
        }
    }

    @Test
    void shortLineStaysOnOneRow() {
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("Hello there"), ADVANCE, BubbleLayout.MAX_WIDTH);
        assertEquals(List.of("Hello there"), texts(rows));
    }

    @Test
    void wrapsAtTheLastSpaceThatFits() {
        // Ruling R2: width 70, as "laboratory!" alone is 66 wide.
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("Welcome to the laboratory!"), ADVANCE, 70);
        assertEquals(List.of("Welcome to", "the", "laboratory!"), texts(rows));
        assertNoRowWiderThan(70, rows);
    }

    @Test
    void everySpaceAtABreakIsDropped() {
        // The break falls on the second of two spaces, then after the second of two spaces.
        assertEquals(List.of("aaaa", "bbbb"), texts(BubbleLayout.wrap(glyphs("aaaa  bbbb"), ADVANCE, 30)));
        assertEquals(List.of("aaa", "bbbb"), texts(BubbleLayout.wrap(glyphs("aaa  bbbb"), ADVANCE, 40)));
    }

    @Test
    void longWordBreaksMidWord() {
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("x".repeat(40)), ADVANCE, 140);
        assertEquals(List.of(23, 17), rows.stream().map(List::size).toList());
        assertNoRowWiderThan(140, rows);
    }

    @Test
    void cjkWrapsWithoutSpaces() {
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("研".repeat(50)), ADVANCE, 140);
        assertNoRowWiderThan(140, rows);
        assertEquals(50, rows.stream().mapToInt(List::size).sum());
        assertTrue(rows.size() > 1, "50 glyphs of 6 do not fit in one row of 140");
    }

    @Test
    void newlineForcesABreak() {
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("Hi\nthere"), ADVANCE, BubbleLayout.MAX_WIDTH);
        assertEquals(List.of("Hi", "there"), texts(rows));
    }

    @Test
    void veryLongLineNeverThrows() {
        List<List<Glyph<String>>> rows = BubbleLayout.wrap(glyphs("x".repeat(1000)), ADVANCE, 140);
        assertEquals((int) Math.ceil(1000 / 23.0), rows.size());
        assertNoRowWiderThan(140, rows);
        assertEquals(1000, rows.stream().mapToInt(List::size).sum());
    }

    @Test
    void aPictureGoesToTheNextRowWithTheWordBeforeIt() {
        List<Glyph<String>> glyphs = glyphs("ab cd");
        glyphs.add(picture());
        // "ab cd" is 28 wide and fits in 30; the picture doesn't, so "cd" goes down with it. This passes already, and pins it.
        assertEquals(List.of("ab", "cd￼"), texts(BubbleLayout.wrap(glyphs, ADVANCE, 30)));
    }

    @Test
    void aPictureNeverStartsARowAfterABreakInsideAWord() {
        List<Glyph<String>> glyphs = glyphs("abcd");
        glyphs.add(picture());
        assertEquals(List.of("abc", "d￼"), texts(BubbleLayout.wrap(glyphs, ADVANCE, 24)));
    }

    private static ParsedLine<String> line(List<Glyph<String>> glyphs, OptionalInt cutAt) {
        return new ParsedLine<>(glyphs, Set.of(), false, Set.of(), false, Set.of(), Set.of(), cutAt);
    }

    /**
     * A line that wraps to more than {@link BubbleLayout#MAX_ROWS} rows keeps the glyphs of its first 32, the last of them
     * an ellipsis in its look, and is wrapped again. Five words of "word" fit in a row of 140, so 280 words make 56 rows.
     */
    @Test
    void aLineOverTheRowCapEndsInAnEllipsis() {
        List<Glyph<String>> glyphs = new ArrayList<>();
        "word ".repeat(280).strip().codePoints().forEach(cp -> glyphs.add(new Glyph<>(cp, "red", Set.of(BarkMarkup.WAVE), 0, 1f)));
        assertEquals(56, BubbleLayout.wrap(glyphs, ADVANCE, BubbleLayout.MAX_WIDTH).size());
        BubbleLayout.Fitted<String> fitted = BubbleLayout.fit(line(glyphs, OptionalInt.of(2000)), ADVANCE, BubbleLayout.MAX_WIDTH);
        List<String> rows = texts(fitted.rows());
        assertEquals(BubbleLayout.MAX_ROWS, rows.size());
        assertEquals("word word word word word", rows.getFirst());
        assertEquals("word word word word wor\u2026", rows.getLast());
        Glyph<String> ellipsis = fitted.line().glyphs().getLast();
        assertEquals(0x2026, ellipsis.codePoint());
        assertSame(ellipsis, fitted.rows().getLast().getLast(), "the rows are the kept glyphs, wrapped again");
        assertEquals("red", ellipsis.style());
        assertEquals(Set.of(BarkMarkup.WAVE), ellipsis.effects());
        // 160 words of 4 letters and the 159 spaces between them, the last letter the ellipsis.
        assertEquals(799, fitted.line().glyphs().size());
        assertEquals(glyphs.subList(0, 798), fitted.line().glyphs().subList(0, 798), "the glyphs before it are the line's own");
        assertEquals(OptionalInt.of(799), fitted.line().cutAt(), "a cut marker past the kept glyphs lands at their end");
        assertEquals(OptionalInt.of(10),
                BubbleLayout.fit(line(glyphs, OptionalInt.of(10)), ADVANCE, BubbleLayout.MAX_WIDTH).line().cutAt());
        assertNoRowWiderThan(BubbleLayout.MAX_WIDTH, fitted.rows());
        // An ellipsis wider than the letter it takes the place of keeps fewer letters, so it still fits on the last row.
        ToIntFunction<Glyph<String>> wide = g -> g.codePoint() == 0x2026 ? 20 : ADVANCE.applyAsInt(g);
        BubbleLayout.Fitted<String> wider = BubbleLayout.fit(line(glyphs, OptionalInt.empty()), wide, BubbleLayout.MAX_WIDTH);
        assertEquals(BubbleLayout.MAX_ROWS, wider.rows().size());
        assertEquals("word word word word w\u2026", texts(wider.rows()).getLast());
    }

    /** An ordinary long line, of 600 characters of plain words, wraps to fewer than 32 rows and keeps every glyph. */
    @Test
    void anOrdinaryLongLineIsNotCut() {
        List<Glyph<String>> glyphs = glyphs("The quick brown fox jumps over the lazy dog. ".repeat(14).substring(0, 600));
        ParsedLine<String> line = line(glyphs, OptionalInt.empty());
        BubbleLayout.Fitted<String> fitted = BubbleLayout.fit(line, ADVANCE, BubbleLayout.MAX_WIDTH);
        assertSame(line, fitted.line());
        assertEquals(600, fitted.line().glyphs().size());
        assertEquals(BubbleLayout.wrap(glyphs, ADVANCE, BubbleLayout.MAX_WIDTH), fitted.rows());
        assertTrue(fitted.rows().size() < BubbleLayout.MAX_ROWS, fitted.rows().size() + " rows");
    }

    /** A line whose rows past the cap are all blank loses them without an ellipsis, as nothing that shows was cut. */
    @Test
    void blankRowsPastTheCapAreDroppedWithoutAnEllipsis() {
        List<Glyph<String>> glyphs = glyphs("hi" + "\n".repeat(40));
        assertEquals(40, BubbleLayout.wrap(glyphs, ADVANCE, BubbleLayout.MAX_WIDTH).size());
        BubbleLayout.Fitted<String> fitted = BubbleLayout.fit(line(glyphs, OptionalInt.empty()), ADVANCE, BubbleLayout.MAX_WIDTH);
        assertEquals(List.of("hi"), texts(fitted.rows()));
        assertEquals("hi", fitted.line().plainText());
        // Rows of spaces are blank too.
        BubbleLayout.Fitted<String> spaces = BubbleLayout.fit(line(glyphs("hi" + "\n  ".repeat(40)), OptionalInt.empty()), ADVANCE,
                BubbleLayout.MAX_WIDTH);
        assertEquals("hi", spaces.line().plainText());
        // A letter past the cap is cut, so the last glyph kept is an ellipsis.
        BubbleLayout.Fitted<String> cut = BubbleLayout.fit(line(glyphs("hi" + "\n".repeat(40) + "x"), OptionalInt.empty()),
                ADVANCE, BubbleLayout.MAX_WIDTH);
        assertEquals("h\u2026", cut.line().plainText());
    }
}
