package net.slk.barks.core.markup;

/**
 * What a mod's tag looks like: a colour and text styles, as the server's hello defines them.
 *
 * @param paint  the tag's colour: a {@link Paint.Named} or {@link Paint.Exact} one
 * @param styles the tag's text styles, as {@link TextStyler} flags
 */
public record TagLook(Paint paint, int styles) {
    public TagLook {
        if (!(paint instanceof Paint.Named) && !(paint instanceof Paint.Exact)) {
            throw new IllegalArgumentException("A mod tag's colour is named or exact: " + paint);
        }
    }
}
