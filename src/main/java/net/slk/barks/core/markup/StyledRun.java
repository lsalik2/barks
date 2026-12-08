package net.slk.barks.core.markup;

/**
 * A piece of text carrying one style.
 *
 * @param text  the text, which may contain markup tags
 * @param style the style of every character in the text; may be {@code null}
 * @param <S>   the style type
 */
public record StyledRun<S>(String text, S style) {}
