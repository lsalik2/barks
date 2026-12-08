package net.slk.barks.client.render;

import java.util.function.IntUnaryOperator;

/** Picks the letters of scrambled text for players who asked for reduced motion, where Minecraft's own would flicker. */
final class Scramble {
    private static final int FIRST = 33;
    private static final int LAST = 126;

    private Scramble() {}

    /**
     * Returns the letter a scrambled glyph shows instead of itself: a printable ASCII letter of the same width, so the line
     * keeps its shape, chosen by the seed so it never changes.
     *
     * @param codePoint the glyph's own code point
     * @param width     the width of a code point in the glyph's style
     * @param seed      picks among the candidates
     * @return the letter, or {@code codePoint} if no other letter has its width
     */
    static int pick(int codePoint, IntUnaryOperator width, int seed) {
        int own = width.applyAsInt(codePoint);
        int[] same = new int[LAST - FIRST + 1];
        int size = 0;
        for (int cp = FIRST; cp <= LAST; cp++) {
            if (cp != codePoint && width.applyAsInt(cp) == own) {
                same[size++] = cp;
            }
        }
        return size == 0 ? codePoint : same[Math.floorMod(seed * 0x9E3779B9, size)];
    }

    /**
     * Returns a label's text as scrambled text shows it: each letter swapped as {@link #pick} swaps a scrambled glyph, the
     * letter at index {@code k} with the seed plus {@code k}, so the text keeps each letter's width, and the same text
     * scrambles the same way each time.
     *
     * @param text  the label's text
     * @param width the width of a code point in the label's style
     * @param seed  picks among the candidates for its first letter
     * @return the scrambled text, as long as the text in code points
     */
    static String text(String text, IntUnaryOperator width, int seed) {
        int[] letters = text.codePoints().toArray();
        StringBuilder out = new StringBuilder(text.length());
        for (int k = 0; k < letters.length; k++) {
            out.appendCodePoint(pick(letters[k], width, seed + k));
        }
        return out.toString();
    }
}
