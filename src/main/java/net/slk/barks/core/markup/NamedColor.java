package net.slk.barks.core.markup;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Minecraft's 16 named colours, in Minecraft's order, each with the two shades a tag draws it in: the dark shade on the
 * dark and see-through bubble styles and in chat, and the light shade on the light styles. No two colours share a shade on
 * either. A shade is Minecraft's own value where that reads on its backgrounds (see
 * {@link net.slk.barks.core.look.Shades}). Otherwise the dark shade is Minecraft's value mixed toward white, in steps of
 * 1/255, just far enough to read, and the light shade is a darker value near it that reads.
 *
 * <p>The greys, black, dark grey, grey and white, keep Minecraft's order on both, and are spread in even steps of lightness
 * (CIE L*) over the greys that read there, so each looks its own. On the dark styles they run from black's shade, the
 * darkest grey that reads, #8A8A8A, through #B0B0B0 and #D7D7D7 to white; on the light ones from black through #1F1F1F and
 * #373737 to white's shade, #525252. Dark grey and grey take their places in these steps rather than the rules above.
 */
public enum NamedColor {
    BLACK(0x000000, 0x8A8A8A, 0x000000),
    DARK_BLUE(0x0000AA, 0x8181D5, 0x0000AA),
    DARK_GREEN(0x00AA00, 0x00AA00, 0x006100),
    DARK_AQUA(0x00AAAA, 0x00AAAA, 0x005C5C),
    DARK_RED(0xAA0000, 0xCE6D6D, 0xAA0000),
    DARK_PURPLE(0xAA00AA, 0xCA60CA, 0x950095),
    GOLD(0xFFAA00, 0xFFAA00, 0x714B00),
    GRAY(0xAAAAAA, 0xD7D7D7, 0x373737),
    DARK_GRAY(0x555555, 0xB0B0B0, 0x1F1F1F),
    BLUE(0x5555FF, 0x7A7AFF, 0x4040C0),
    GREEN(0x55FF55, 0x55FF55, 0x205F20),
    AQUA(0x55FFFF, 0x55FFFF, 0x1E5B5B),
    RED(0xFF5555, 0xFF5555, 0x923131),
    LIGHT_PURPLE(0xFF55FF, 0xFF55FF, 0x852C85),
    YELLOW(0xFFFF55, 0xFFFF55, 0x55551C),
    WHITE(0xFFFFFF, 0xFFFFFF, 0x525252);

    private static final Map<String, NamedColor> BY_NAME =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(NamedColor::tagName, Function.identity()));

    private final int minecraft;
    private final int dark;
    private final int light;

    NamedColor(int minecraft, int dark, int light) {
        this.minecraft = minecraft;
        this.dark = dark;
        this.light = light;
    }

    /**
     * Returns the colour's name as a tag names it, which is Minecraft's: {@code light_purple} for {@link #LIGHT_PURPLE}.
     *
     * @return the name, in lower case
     */
    public String tagName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns Minecraft's own value of the colour.
     *
     * @return the colour as 0xRRGGBB
     */
    public int minecraft() {
        return minecraft;
    }

    /**
     * Returns the shade drawn on the dark and see-through bubble styles and in chat.
     *
     * @return the colour as 0xRRGGBB
     */
    public int dark() {
        return dark;
    }

    /**
     * Returns the shade drawn on the light bubble styles.
     *
     * @return the colour as 0xRRGGBB
     */
    public int light() {
        return light;
    }

    /**
     * Returns the colour a tag names.
     *
     * @param name the name, as {@link #tagName()} gives it
     * @return the colour, or empty if no colour has that name
     */
    public static Optional<NamedColor> byName(String name) {
        return Optional.ofNullable(BY_NAME.get(name));
    }
}
