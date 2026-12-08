package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

class TabNamesTest {
    /** Six font pixels a character, as the brief measures; each letter of the tests is one character. */
    private static final ToIntFunction<String> WIDTH = s -> 6 * s.length();

    @Test
    void aShortNameIsKept() {
        assertEquals("Brann", TabNames.fit("Brann", false, WIDTH, 140));
    }

    @Test
    void capitalsAreTheRootLocales() {
        Locale was = Locale.getDefault();
        // Turkish capitals an i as a dotted I, which the root locale doesn't
        Locale.setDefault(Locale.forLanguageTag("tr"));
        try {
            assertEquals("BRANN ISTANBUL", TabNames.fit("Brann istanbul", true, WIDTH, 140));
        } finally {
            Locale.setDefault(was);
        }
    }

    @Test
    void aLongNameIsCutWithAnEllipsis() {
        String name = "Abcdefghijklmnopqrstuvwxyzabcd";
        assertEquals(30, name.length());
        String fit = TabNames.fit(name, false, WIDTH, 140);
        assertTrue(fit.endsWith("…"), fit);
        assertTrue(WIDTH.applyAsInt(fit) <= 140, fit);
        String kept = fit.substring(0, fit.length() - 1);
        assertTrue(name.startsWith(kept), fit);
        assertTrue(WIDTH.applyAsInt(name.substring(0, kept.length() + 1) + "…") > 140, "one more letter would not fit");
        assertEquals("Abcdefghijklmnopqrstuv…", fit);
    }

    @Test
    void aNameJustAsWideAsTheMostIsKept() {
        String name = "Abcdefghijklmnopqrst";
        assertEquals(name, TabNames.fit(name, false, s -> 7 * s.length(), 140));
    }

    @Test
    void aLongNameInCapitalsIsMeasuredInCapitals() {
        // capitals twice as wide as small letters: the capitals' width is what is cut to
        ToIntFunction<String> width = s -> s.chars().map(c -> Character.isUpperCase(c) ? 12 : 6).sum();
        assertEquals("brann the brave", TabNames.fit("brann the brave", false, width, 140));
        assertEquals("BRANN THE BR…", TabNames.fit("brann the brave", true, width, 140));
    }

    @Test
    void theSpacesBeforeAnEllipsisAreDropped() {
        // "Brann the" and its space fit before the ellipsis, but the space is dropped
        assertEquals("Brann the…", TabNames.fit("Brann the wanderer", false, WIDTH, 66));
    }

    @Test
    void aCutNeverSplitsALetter() {
        String face = "😀"; // one letter, two chars
        ToIntFunction<String> width = s -> 6 * s.codePointCount(0, s.length());
        assertEquals(face.repeat(22) + "…", TabNames.fit(face.repeat(30), false, width, 140));
    }

    @Test
    void theMostIsTheBubblesTextWidth() {
        assertEquals(140, TabNames.MAX_WIDTH);
    }
}
