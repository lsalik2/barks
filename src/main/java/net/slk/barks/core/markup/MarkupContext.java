package net.slk.barks.core.markup;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Everything a parse needs to know that the line itself doesn't say. Build one from {@link #plain()} and its {@code with}
 * methods, so a component added later doesn't change the code that builds one.
 *
 * @param styler     applies the text styles of the line's tags to a run's style
 * @param dropped    the tag names a newer server listed, whose tags are dropped quietly when this parser doesn't know them
 * @param modTags    the looks of the mods' tags, by their whole names
 * @param effectTags the mods' tag effects, each id with the names of the settings its arguments set, in order
 * @param largeItems the items whose pictures are large unless the line says otherwise
 * @param items      names the items the line's item tags name
 * @param keys       names the keys the line's key tags name
 * @param values     gives the values the line's value tags show, for the line's reader
 * @param <S>        the style type
 */
public record MarkupContext<S>(TextStyler<S> styler, Set<String> dropped, Map<String, TagLook> modTags,
        Map<String, List<String>> effectTags, Set<String> largeItems, ItemNames items, KeyNames keys, Values<S> values) {
    /** Names items, in the reader's language. */
    @FunctionalInterface
    public interface ItemNames {
        /**
         * Returns an item's name.
         *
         * @param item the item's id, such as {@code minecraft:diamond}
         * @return its name, or empty if there is no such item
         */
        Optional<ItemName> name(String item);
    }

    /** Names keys, as the reader's game does. */
    @FunctionalInterface
    public interface KeyNames {
        /**
         * Returns a key's name.
         *
         * @param mapping the key mapping's name, such as {@code key.inventory}
         * @return the name of the key it is bound to, or empty if there is no such mapping
         */
        Optional<String> name(String mapping);
    }

    /**
     * Gives the values a line's value tags show, for the line's reader.
     *
     * @param <S> the style type
     */
    @FunctionalInterface
    public interface Values<S> {
        /**
         * Returns a value.
         *
         * @param ref what the value tag names
         * @return the value, or {@link Filled.Missing} if there is none
         */
        Filled<S> value(ValueRef ref);
    }

    /**
     * An item's name.
     *
     * @param text           the name in the reader's language
     * @param translationKey the item's translation key
     */
    public record ItemName(String text, String translationKey) {}

    public MarkupContext {
        dropped = Set.copyOf(dropped);
        modTags = Map.copyOf(modTags);
        Map<String, List<String>> effects = new HashMap<>();
        effectTags.forEach((id, settings) -> effects.put(id, List.copyOf(settings)));
        effectTags = Map.copyOf(effects);
        largeItems = Set.copyOf(largeItems);
    }

    /**
     * Returns a context that knows nothing: no styles, nothing dropped, no mod tags or tag effects, no large items, every item
     * unknown, every key one letter, {@code "?"}, and every value missing, so a value tag times as one letter too.
     *
     * @param <S> the style type
     * @return the context
     */
    public static <S> MarkupContext<S> plain() {
        return new MarkupContext<>(TextStyler.none(), Set.of(), Map.of(), Map.of(), Set.of(), item -> Optional.empty(),
                mapping -> Optional.of("?"), ref -> new Filled.Missing<>());
    }

    /**
     * Returns this context with another styler.
     *
     * @param styler applies the text styles of the line's tags to a run's style
     * @return the new context
     */
    public MarkupContext<S> withStyler(TextStyler<S> styler) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other dropped tag names.
     *
     * @param dropped the tag names a newer server listed
     * @return the new context
     */
    public MarkupContext<S> withDropped(Set<String> dropped) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other mod tags.
     *
     * @param modTags the looks of the mods' tags, by their whole names
     * @return the new context
     */
    public MarkupContext<S> withModTags(Map<String, TagLook> modTags) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other tag effects.
     *
     * @param effectTags the mods' tag effects, each id with the names of the settings its arguments set, in order
     * @return the new context
     */
    public MarkupContext<S> withEffectTags(Map<String, List<String>> effectTags) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other large items.
     *
     * @param largeItems the items whose pictures are large unless the line says otherwise
     * @return the new context
     */
    public MarkupContext<S> withLargeItems(Set<String> largeItems) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other item names.
     *
     * @param items names the items the line's item tags name
     * @return the new context
     */
    public MarkupContext<S> withItems(ItemNames items) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other key names.
     *
     * @param keys names the keys the line's key tags name
     * @return the new context
     */
    public MarkupContext<S> withKeys(KeyNames keys) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }

    /**
     * Returns this context with other values.
     *
     * @param values gives the values the line's value tags show, for the line's reader
     * @return the new context
     */
    public MarkupContext<S> withValues(Values<S> values) {
        return new MarkupContext<>(styler, dropped, modTags, effectTags, largeItems, items, keys, values);
    }
}
