package net.slk.barks.client.render;

import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;

/**
 * One character in a style, as text the game draws, and set again in place: so a letter effect's swapped glyph or a glyph
 * among its extras is drawn each frame without making new text. The game reads text only when it draws the frame, after
 * every bubble is submitted, so a holder is never set again within a frame once its text is handed over.
 */
public final class SwapText implements FormattedCharSequence {
    private int codePoint = ' ';
    private Style style = Style.EMPTY;

    /**
     * Sets the character and its style.
     *
     * @param codePoint the character's Unicode code point
     * @param style     the style it is drawn in
     */
    public void set(int codePoint, Style style) {
        this.codePoint = codePoint;
        this.style = style;
    }

    /**
     * Returns the character.
     *
     * @return its code point
     */
    public int codePoint() {
        return codePoint;
    }

    /**
     * Returns the style the character is drawn in.
     *
     * @return the style
     */
    public Style style() {
        return style;
    }

    @Override
    public boolean accept(FormattedCharSink sink) {
        return sink.accept(0, style, codePoint);
    }
}
