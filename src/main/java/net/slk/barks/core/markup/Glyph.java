package net.slk.barks.core.markup;

import java.util.List;
import java.util.Set;

/**
 * One visible character of a parsed line, or one glyph drawn whole: an item picture or a label.
 *
 * @param codePoint        the Unicode code point; {@link #OBJECT} for a picture or a label
 * @param style            the style of the run the character came from; may be {@code null}
 * @param effects          the effect ids active on this character
 * @param pauseTicksBefore ticks to wait before typing this character
 * @param typingWeight     relative time this character takes to type, where 1 is normal speed
 * @param look             its colour, the item name it is part of, and the item or label it shows if it is drawn whole
 * @param tagEffects       the mods' tag effects on this character, outermost first; empty for most glyphs
 * @param <S>              the style type
 */
public record Glyph<S>(int codePoint, S style, Set<String> effects, int pauseTicksBefore, float typingWeight, Look look,
        List<TagEffect> tagEffects) {
    /**
     * The code point of a glyph drawn whole, a picture or a label: U+FFFC, the object replacement character, so plain text
     * marks where it is.
     */
    public static final int OBJECT = 0xFFFC;

    /**
     * Makes an ordinary glyph, with {@link Look#PLAIN} and no tag effects.
     *
     * @param codePoint        the Unicode code point
     * @param style            the style of the run the character came from; may be {@code null}
     * @param effects          the effect ids active on this character
     * @param pauseTicksBefore ticks to wait before typing this character
     * @param typingWeight     relative time this character takes to type, where 1 is normal speed
     */
    public Glyph(int codePoint, S style, Set<String> effects, int pauseTicksBefore, float typingWeight) {
        this(codePoint, style, effects, pauseTicksBefore, typingWeight, Look.PLAIN, List.of());
    }
}
