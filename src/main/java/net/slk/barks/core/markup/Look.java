package net.slk.barks.core.markup;

import org.jspecify.annotations.Nullable;

/**
 * What a glyph looks like beyond its run's style. The paint stays symbolic until the renderer cuts the text for a bubble
 * style, so a named colour can take the shade that reads on it.
 *
 * @param paint   the glyph's colour
 * @param atom    the item name or key name the glyph is part of, shared by every glyph of it, so a chat line can turn it
 *                back into one text; {@code null} for an ordinary glyph
 * @param picture the item a picture glyph shows; {@code null} for a letter
 * @param label   the text a label glyph shows, a task's mark or a countdown; {@code null} for a letter
 */
public record Look(Paint paint, @Nullable Atom atom, @Nullable Picture picture, @Nullable Label label) {
    /** An ordinary letter's look: the run's own colour, part of nothing, and no picture or label. */
    public static final Look PLAIN = new Look(Paint.PLAIN, null, null);

    /**
     * Makes the look of a glyph that is no label.
     *
     * @param paint   the glyph's colour
     * @param atom    the item name or key name the glyph is part of; {@code null} for an ordinary glyph
     * @param picture the item a picture glyph shows; {@code null} for a letter
     */
    public Look(Paint paint, @Nullable Atom atom, @Nullable Picture picture) {
        this(paint, atom, picture, null);
    }
}
