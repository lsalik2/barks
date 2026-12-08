package net.slk.barks.core.markup;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The six kinds of thing a line can mark with a tag, so players spot them in every mod that uses Barks. Each has its own
 * colour, which a player may change in Barks's options.
 */
public enum TagKind {
    /** An item, {@code <item>}: aqua. */
    ITEM(NamedColor.AQUA),
    /** An achievement, {@code <achievement>}: gold. */
    ACHIEVEMENT(NamedColor.GOLD),
    /** A quest, {@code <quest>}: yellow. */
    QUEST(NamedColor.YELLOW),
    /** A character, an NPC or a player, {@code <character>}: green. */
    CHARACTER(NamedColor.GREEN),
    /** A danger, {@code <danger>}: red. */
    DANGER(NamedColor.RED),
    /** A place, {@code <place>}: light purple. */
    PLACE(NamedColor.LIGHT_PURPLE);

    private static final Map<String, TagKind> BY_NAME =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(TagKind::tagName, Function.identity()));

    private final NamedColor defaultColor;

    TagKind(NamedColor defaultColor) {
        this.defaultColor = defaultColor;
    }

    /**
     * Returns the kind's tag name, such as {@code item}.
     *
     * @return the name, in lower case
     */
    public String tagName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the colour the kind has until a player picks another.
     *
     * @return the colour
     */
    public NamedColor defaultColor() {
        return defaultColor;
    }

    /**
     * Returns the kind a tag names.
     *
     * @param name the name, as {@link #tagName()} gives it
     * @return the kind, or empty if no kind has that name
     */
    public static Optional<TagKind> byName(String name) {
        return Optional.ofNullable(BY_NAME.get(name));
    }
}
