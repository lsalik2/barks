package net.slk.barks.core.markup;

/**
 * Applies the text styles a line's tags ask for to a run's style. The parser calls it only for a glyph inside a style tag,
 * so a glyph outside one keeps its run's style as it was. It also lays a value's text over the style around its tag.
 *
 * @param <S> the style type
 */
@FunctionalInterface
public interface TextStyler<S> {
    /** Bold, from {@code <b>}. */
    int BOLD = 1;
    /** Italic. */
    int ITALIC = 2;
    /** Underlined. */
    int UNDERLINED = 4;
    /** Struck through. */
    int STRIKETHROUGH = 8;
    /** Scrambled: Minecraft's obfuscated text. */
    int OBFUSCATED = 16;
    /** Drawn in the enchanting-table alphabet, from {@code <enchanted>}. */
    int ENCHANTED = 32;

    /**
     * Returns the style with the given styles added.
     *
     * @param style  the run's style; may be {@code null}
     * @param styles the styles to add, as flags; never 0
     * @return the styled style
     */
    S apply(S style, int styles);

    /**
     * Returns a value's own style laid over the style of the text around its tag, so a value's letters take the look
     * around them where their own style says nothing. This default keeps the value's style as it is, which is enough for
     * parsing a line for its text and timing.
     *
     * @param value  the style of a run of the value's text; may be {@code null}
     * @param around the style of the run the value's tag sits in; may be {@code null}
     * @return the style the value's letters get, before the open spans' text styles are applied
     */
    default S over(S value, S around) {
        return value;
    }

    /**
     * Returns a styler that leaves every style as it was, for parsing a line for its text and timing only.
     *
     * @param <S> the style type
     * @return the styler
     */
    static <S> TextStyler<S> none() {
        return (style, styles) -> style;
    }
}
