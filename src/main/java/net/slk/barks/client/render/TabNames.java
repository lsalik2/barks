package net.slk.barks.client.render;

import java.util.Locale;
import java.util.function.ToIntFunction;
import net.slk.barks.client.BubbleLayout;

/** Fits a speaker's name to its bubble's name tab. */
final class TabNames {
    /** The widest a tab's name gets, in font pixels: as wide as a bubble's text. */
    static final int MAX_WIDTH = BubbleLayout.MAX_WIDTH;
    private static final String ELLIPSIS = "…";

    private TabNames() {}

    /**
     * Returns the name as its tab shows it: in capitals of the root locale if the style writes it so, and if it is wider
     * than {@code max}, cut after the most whole letters that fit with an ellipsis after them, less any spaces just before
     * it.
     *
     * @param name     the speaker's name, as plain text
     * @param capitals whether the style writes names in capitals
     * @param width    the width of a text in the tab's font, in font pixels
     * @param max      the widest the name may be, in font pixels
     * @return the name to show, at most {@code max} wide; an ellipsis alone, or nothing, if no letter fits
     */
    static String fit(String name, boolean capitals, ToIntFunction<String> width, int max) {
        String text = capitals ? name.toUpperCase(Locale.ROOT) : name;
        if (width.applyAsInt(text) <= max) {
            return text;
        }
        // the most letters that fit before the ellipsis, found by halving: a longer start is never narrower
        int letters = text.codePointCount(0, text.length());
        int fits = 0;
        int over = letters;
        while (over - fits > 1) {
            int mid = (fits + over) >>> 1;
            if (width.applyAsInt(start(text, mid) + ELLIPSIS) <= max) {
                fits = mid;
            } else {
                over = mid;
            }
        }
        String kept = start(text, fits).stripTrailing();
        if (kept.isEmpty() && width.applyAsInt(ELLIPSIS) > max) {
            return "";
        }
        return kept + ELLIPSIS;
    }

    /** The first {@code letters} code points of {@code text}. */
    private static String start(String text, int letters) {
        return text.substring(0, text.offsetByCodePoints(0, letters));
    }
}
