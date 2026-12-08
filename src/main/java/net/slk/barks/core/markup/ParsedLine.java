package net.slk.barks.core.markup;

import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The result of parsing a line's markup.
 *
 * @param glyphs        the visible characters, pictures and labels, in order
 * @param unknownTags   names of tags that were not recognized and were kept as literal text
 * @param hasMarkup     true when any tag or escape was consumed, so {@code plainText()} differs from the raw text
 * @param unknownItems  ids of items the line's item tags name but the parser doesn't know, shown without a picture
 * @param undegradable  true when the line uses a tag that Barks 0.6 can't drop without losing the line's meaning, such as
 *                      a word-less item tag, which it would show as nothing
 * @param valueRefs     what the line's value tags name, each once, in the line's order, leaving out a tag shown as text
 * @param missingValues what the value tags whose value was missing name: shown as {@code ?}, or as a pending mark for a
 *                      task
 * @param cutAt         the glyph index of the line's first {@code <cut>}, where a cut in or shout over lands, or empty
 * @param <S>           the style type
 */
public record ParsedLine<S>(List<Glyph<S>> glyphs, Set<String> unknownTags, boolean hasMarkup, Set<String> unknownItems,
        boolean undegradable, Set<ValueRef> valueRefs, Set<ValueRef> missingValues, OptionalInt cutAt) {
    /**
     * Makes the result of parsing a line with no {@code <cut>}.
     *
     * @param glyphs        the visible characters, pictures and labels, in order
     * @param unknownTags   names of tags that were not recognized and were kept as literal text
     * @param hasMarkup     true when any tag or escape was consumed
     * @param unknownItems  ids of items the line's item tags name but the parser doesn't know
     * @param undegradable  true when the line uses a tag that Barks 0.6 can't drop without losing the line's meaning
     * @param valueRefs     what the line's value tags name
     * @param missingValues what the value tags whose value was missing name
     */
    public ParsedLine(List<Glyph<S>> glyphs, Set<String> unknownTags, boolean hasMarkup, Set<String> unknownItems,
            boolean undegradable, Set<ValueRef> valueRefs, Set<ValueRef> missingValues) {
        this(glyphs, unknownTags, hasMarkup, unknownItems, undegradable, valueRefs, missingValues, OptionalInt.empty());
    }

    /**
     * Makes the result of parsing a line with no value tags.
     *
     * @param glyphs       the visible characters and pictures, in order
     * @param unknownTags  names of tags that were not recognized and were kept as literal text
     * @param hasMarkup    true when any tag or escape was consumed
     * @param unknownItems ids of items the line's item tags name but the parser doesn't know
     * @param undegradable true when the line uses a tag that Barks 0.6 can't drop without losing the line's meaning
     */
    public ParsedLine(List<Glyph<S>> glyphs, Set<String> unknownTags, boolean hasMarkup, Set<String> unknownItems,
            boolean undegradable) {
        this(glyphs, unknownTags, hasMarkup, unknownItems, undegradable, Set.of(), Set.of(), OptionalInt.empty());
    }

    /** Returns the visible text, without markup. A picture or a label shows as {@link Glyph#OBJECT}. */
    public String plainText() {
        StringBuilder sb = new StringBuilder();
        for (Glyph<S> g : glyphs) {
            sb.appendCodePoint(g.codePoint());
        }
        return sb.toString();
    }

    /** Returns the number of visible characters, each picture and label counted as one. */
    public int visibleCharacters() {
        return glyphs.size();
    }
}
