package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LinePartsTest {
    private static StyledRun<String> run(String text, String style) {
        return new StyledRun<>(text, style);
    }

    private static List<StyledRun<String>> one(String text) {
        return List.of(run(text, "s"));
    }

    @Test
    void splitsAtNext() {
        List<List<StyledRun<String>>> parts = LineParts.split(List.of(run("One<next>Tw", "a"), run("o<next>Three", "b")));
        assertEquals(List.of(List.of(run("One", "a")), List.of(run("Tw", "a"), run("o", "b")), List.of(run("Three", "b"))), parts);
    }

    @Test
    void aLineWithoutNextIsOnePartAsItIs() {
        List<StyledRun<String>> runs = one("Just this");
        assertEquals(List.of(runs), LineParts.split(runs));
    }

    @Test
    void anEscapedNextDoesNotSplit() {
        List<List<StyledRun<String>>> parts = LineParts.split(one("One\\<next>Two"));
        assertEquals(1, parts.size());
        assertEquals("One\\<next>Two", parts.get(0).get(0).text());
    }

    @Test
    void blankPartsAreDropped() {
        assertEquals(List.of(one("One")), LineParts.split(one("<next>One<next> <next>")));
    }

    @Test
    void aTagOpenAtNextDoesNotCarryOver() {
        List<List<StyledRun<String>>> parts = LineParts.split(one("<wave>a<next>b</wave>"));
        assertEquals(2, parts.size());
        ParsedLine<String> first = BarkMarkup.parse(parts.get(0));
        ParsedLine<String> second = BarkMarkup.parse(parts.get(1));
        assertEquals(List.of(BarkMarkup.WAVE), List.copyOf(first.glyphs().get(0).effects()));
        assertTrue(second.glyphs().get(0).effects().isEmpty());
        assertEquals("b</wave>", second.plainText());
    }

    @Test
    void aTranslationWithOtherPartsJoinsOrSkips() {
        List<List<StyledRun<String>>> three = List.of(one("A"), one("B"), one("C"));
        assertEquals(one("A"), LineParts.pick(three, 0, 2));
        assertEquals(List.of(run("B", "s"), run(" ", "s"), run("C", "s")), LineParts.pick(three, 1, 2));
        assertEquals(one("C"), LineParts.pick(three, 2, 3));
        assertEquals(List.of(), LineParts.pick(List.of(one("A")), 1, 2));
    }

    /** Parts joined onto the last are joined with a space, as chat joins them, in the style of the run before it. */
    @Test
    void joinedPartsHaveASpaceBetweenThem() {
        List<List<StyledRun<String>>> parts = List.of(one("un"), List.of(run("trois", "a")), List.of(run("quatre", "b"), run("!", "c")));
        assertEquals(List.of(run("trois", "a"), run(" ", "a"), run("quatre", "b"), run("!", "c")), LineParts.pick(parts, 1, 2));
    }
}
