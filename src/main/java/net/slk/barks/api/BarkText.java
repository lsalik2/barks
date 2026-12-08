package net.slk.barks.api;

import net.minecraft.network.chat.Component;

/**
 * Keeps text you don't control from acting as Barks markup.
 *
 * <p>Barks reads its tags in the whole text of a line once it is translated, translation arguments included. So text a player
 * controls, like an item renamed in an anvil, sign text or a chat message, placed in a line or passed as a translation
 * argument, can add tags: {@code <pause:2000000000>} stalls the speaker's queue for years, and effect tags shake or wave the
 * line. Escape such text before you use it, and its tags show as plain text instead.
 *
 * <pre>{@code
 * Barks.say(merchant, Component.translatable("chat.mymod.merchant.likes", BarkText.literal(item.getHoverName().getString())));
 * }</pre>
 */
public final class BarkText {
    /** Zero-width non-joiner (U+200C), put after text that ends in a backslash, which shows as nothing. */
    private static final String ZERO_WIDTH_NON_JOINER = "\u200C";

    private BarkText() {}

    /**
     * Escapes markup: puts a backslash before every {@code <}, so no tag in the text is read as one. Text that ends in a
     * backslash gets a zero-width non-joiner (U+200C) after it, which shows as nothing, so the backslash can't escape the
     * {@code <} of a tag that comes after the text in a line: {@code "<gold>" + escape("a\\") + "</gold>"} still closes the
     * gold.
     *
     * @param raw the text to escape
     * @return the text with every {@code <} written as {@code \<}, and a zero-width non-joiner after a backslash at its end
     * @throws NullPointerException if {@code raw} is null
     */
    public static String escape(String raw) {
        String escaped = raw.replace("<", "\\<");
        return escaped.endsWith("\\") ? escaped + ZERO_WIDTH_NON_JOINER : escaped;
    }

    /**
     * Makes a plain text component whose text shows exactly as given, tags included. Text that ends in a backslash has a
     * zero-width non-joiner after it, which shows as nothing ({@link #escape}).
     *
     * @param raw the text
     * @return {@code Component.literal(escape(raw))}
     * @throws NullPointerException if {@code raw} is null
     */
    public static Component literal(String raw) {
        return Component.literal(escape(raw));
    }
}
