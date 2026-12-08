package net.slk.barks.core.markup;

/**
 * Something a run of glyphs stands for as a whole. Every glyph of it shares one instance, so a chat line can turn the run
 * back into the one text it came from, in the reader's language.
 */
public sealed interface Atom {
    /**
     * An item's name, which a word-less item tag shows.
     *
     * @param translationKey the item's translation key
     * @param fallback       the name as the parser was given it, for a reader without the translation
     */
    record ItemName(String translationKey, String fallback) implements Atom {}

    /**
     * A key's name, which a key tag shows.
     *
     * @param mapping the key mapping's name, such as {@code key.inventory}
     */
    record Key(String mapping) implements Atom {}
}
