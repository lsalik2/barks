package net.slk.barks.core.config;

import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.TagKind;
import org.jspecify.annotations.Nullable;

/**
 * The colour a player gives each of the six kinds, in the client config. Each is one of Minecraft's named colours, stored by
 * its constant name, so it brings its shades along. A colour a file leaves out or misspells is read as {@code null}, and
 * {@link #orDefaults()} gives it its kind's default.
 *
 * @param item        the colour of {@code <item>}
 * @param achievement the colour of {@code <achievement>}
 * @param quest       the colour of {@code <quest>}
 * @param character   the colour of {@code <character>}
 * @param danger      the colour of {@code <danger>}
 * @param place       the colour of {@code <place>}
 */
public record KindColors(
        @Nullable NamedColor item,
        @Nullable NamedColor achievement,
        @Nullable NamedColor quest,
        @Nullable NamedColor character,
        @Nullable NamedColor danger,
        @Nullable NamedColor place) {
    /** Every kind in its default colour. */
    public static final KindColors DEFAULTS = new KindColors(TagKind.ITEM.defaultColor(), TagKind.ACHIEVEMENT.defaultColor(),
            TagKind.QUEST.defaultColor(), TagKind.CHARACTER.defaultColor(), TagKind.DANGER.defaultColor(),
            TagKind.PLACE.defaultColor());

    /**
     * Returns a kind's colour.
     *
     * @param kind the kind
     * @return its colour, or its default if it has none
     */
    public NamedColor of(TagKind kind) {
        NamedColor color = switch (kind) {
            case ITEM -> item;
            case ACHIEVEMENT -> achievement;
            case QUEST -> quest;
            case CHARACTER -> character;
            case DANGER -> danger;
            case PLACE -> place;
        };
        return color != null ? color : kind.defaultColor();
    }

    /**
     * Returns these colours with one kind's changed.
     *
     * @param kind  the kind
     * @param color its new colour
     * @return the new colours
     */
    public KindColors with(TagKind kind, NamedColor color) {
        return new KindColors(kind == TagKind.ITEM ? color : item, kind == TagKind.ACHIEVEMENT ? color : achievement,
                kind == TagKind.QUEST ? color : quest, kind == TagKind.CHARACTER ? color : character,
                kind == TagKind.DANGER ? color : danger, kind == TagKind.PLACE ? color : place);
    }

    /**
     * Returns these colours with each missing one at its kind's default.
     *
     * @return the colours, every one set
     */
    public KindColors orDefaults() {
        return new KindColors(of(TagKind.ITEM), of(TagKind.ACHIEVEMENT), of(TagKind.QUEST), of(TagKind.CHARACTER),
                of(TagKind.DANGER), of(TagKind.PLACE));
    }
}
