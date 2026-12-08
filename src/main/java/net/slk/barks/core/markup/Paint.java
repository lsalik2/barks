package net.slk.barks.core.markup;

/**
 * A glyph's colour, as the line's tags give it. It stays symbolic until the renderer cuts the text for a bubble style, so a
 * named colour or a kind can take the shade that reads there.
 */
public sealed interface Paint {
    /** No tag colours the glyph: it keeps its run's own colour, or the bubble style's text colour. */
    Paint PLAIN = new Plain();

    /** The paint of a glyph no tag colours. Use {@link #PLAIN}. */
    record Plain() implements Paint {}

    /**
     * One of Minecraft's named colours, from a tag such as {@code <gold>}, drawn in its shade for the bubble style.
     *
     * @param color the colour
     */
    record Named(NamedColor color) implements Paint {}

    /**
     * A kind's colour, from a tag such as {@code <danger>}: the colour the player picked for it, or its default, in its
     * shade for the bubble style.
     *
     * @param kind the kind
     */
    record Kind(TagKind kind) implements Paint {}

    /**
     * An exact colour, from a tag such as {@code <#ff8800>}, drawn as written on every bubble style.
     *
     * @param rgb the colour as 0xRRGGBB
     */
    record Exact(int rgb) implements Paint {}

    /**
     * A glyph of a {@code <rainbow>} span, whose hue follows its place in the span and shifts over time.
     *
     * @param index the glyph's place in its span, from 0
     */
    record Rainbow(int index) implements Paint {}

    /**
     * A glyph of a {@code <gradient:a:b>} span, whose colour is mixed from the span's two ends by its place in the span.
     *
     * @param from the colour at the span's first glyph: a {@link Named} or {@link Exact} colour
     * @param to   the colour at the span's last glyph: a {@link Named} or {@link Exact} colour
     * @param t    the glyph's place in its span, from 0 at the first glyph to 1 at the last
     */
    record Gradient(Paint from, Paint to, float t) implements Paint {}
}
