package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import org.junit.jupiter.api.Test;

/** Escaped text parses back to itself, with no markup applied: a player can't pause, speed up or shake a line. */
class BarkTextTest {
    private static ParsedLine<Object> parse(String text) {
        return BarkMarkup.parse(List.of(new StyledRun<>(text, null)));
    }

    private static void assertNoMarkupApplied(String raw, ParsedLine<Object> line) {
        assertEquals(raw, line.plainText(), "the text of " + raw);
        assertEquals(Set.of(), line.unknownTags(), "unknown tags in " + raw);
        for (Glyph<Object> glyph : line.glyphs()) {
            assertEquals(Set.of(), glyph.effects(), "effects in " + raw);
            assertEquals(0, glyph.pauseTicksBefore(), "pauses in " + raw);
            assertEquals(1f, glyph.typingWeight(), "speed changes in " + raw);
        }
    }

    @Test
    void escapedPauseParsesBackToPlainText() {
        assertNoMarkupApplied("<pause:5>", parse(BarkText.escape("<pause:5>")));
    }

    @Test
    void everyKindOfTagStaysText() {
        for (String raw : List.of("<pause:2000000000>", "<shake>loud</shake>", "<speed:100>fast", "<<wave>>", "a < b > c",
                "\\<tremble>", "a\\b", "plain")) {
            assertNoMarkupApplied(raw, parse(BarkText.escape(raw)));
        }
    }

    @Test
    void escapePutsABackslashBeforeEveryOpeningBracket() {
        assertEquals("\\<pause:5> \\<b>", BarkText.escape("<pause:5> <b>"));
        assertEquals("no tags", BarkText.escape("no tags"));
    }

    @Test
    void textEndingInABackslashEscapesNoTagAfterIt() {
        // the backslash would escape the < of the tag that follows the text, so a zero-width non-joiner comes after it
        assertEquals("a\\\u200C", BarkText.escape("a\\"));
        ParsedLine<Object> line = parse("<gold>" + BarkText.escape("a\\") + "</gold>");
        assertEquals("a\\\u200C", line.plainText(), "</gold> closes the gold, and isn't text");
        assertEquals(Set.of(), line.unknownTags());
        assertEquals("a\\\u200C", BarkText.literal("a\\").getString());
        assertEquals("a\\b", BarkText.escape("a\\b"), "a backslash inside the text is left as it is");
    }

    @Test
    void literalIsTheEscapedText() {
        assertEquals("\\<shake>Bob\\</shake>", BarkText.literal("<shake>Bob</shake>").getString());
    }

    @Test
    void anEscapedTranslationArgumentStaysText() {
        Component line = Component.translatableWithFallback("mymod.greeting", "<wave>Hello</wave>, %s!",
                BarkText.literal("<pause:2000000000>Steve"));
        ParsedLine<Object> parsed = parse(line.getString());
        assertEquals("Hello, <pause:2000000000>Steve!", parsed.plainText());
        assertEquals(0, parsed.glyphs().stream().mapToInt(Glyph::pauseTicksBefore).sum(), "the argument adds no pause");
        assertEquals(Set.of(BarkMarkup.WAVE), parsed.glyphs().getFirst().effects(), "the translation's own tags still apply");
    }
}
