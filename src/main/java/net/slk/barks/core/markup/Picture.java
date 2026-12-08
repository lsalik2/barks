package net.slk.barks.core.markup;

/**
 * The item a picture glyph shows, as its inventory picture.
 *
 * @param item  the item's id, such as {@code minecraft:diamond}
 * @param large whether it is drawn at the inventory's size rather than letter height
 */
public record Picture(String item, boolean large) {}
