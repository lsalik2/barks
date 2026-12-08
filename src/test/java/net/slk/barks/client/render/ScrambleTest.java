package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

class ScrambleTest {
    private static final IntUnaryOperator WIDTH = cp -> cp == 'i' || cp == 'l' ? 2 : 6;

    @Test
    void aScrambledLetterKeepsItsWidthAndItsSeed() {
        int picked = Scramble.pick('a', WIDTH, 7);
        assertEquals(6, WIDTH.applyAsInt(picked));
        assertNotEquals('a', picked);
        assertEquals(picked, Scramble.pick('a', WIDTH, 7), "the same seed, the same letter");
    }

    @Test
    void aLetterWithNoOtherOfItsWidthStaysItself() {
        assertEquals('x', Scramble.pick('x', cp -> cp == 'x' ? 9 : 6, 3));
    }

    @Test
    void aScrambledLabelKeepsEachLettersWidthAndIsFixed() {
        IntUnaryOperator width = cp -> cp == '1' || cp == ':' || cp == 'i' || cp == 'l' ? 2 : 6;
        String scrambled = Scramble.text("1:04:32", width, 7);
        int[] own = "1:04:32".codePoints().toArray();
        int[] shown = scrambled.codePoints().toArray();
        assertEquals(own.length, shown.length);
        for (int k = 0; k < own.length; k++) {
            assertEquals(width.applyAsInt(own[k]), width.applyAsInt(shown[k]), "letter " + k + " keeps its width");
            assertNotEquals(own[k], shown[k], "letter " + k + " is scrambled");
            assertEquals(Scramble.pick(own[k], width, 7 + k), shown[k], "letter " + k + " is picked with the seed plus its index");
        }
        assertEquals(scrambled, Scramble.text("1:04:32", width, 7), "the same seed, the same text");
    }
}
