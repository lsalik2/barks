package net.slk.barks.core.network;

import java.util.List;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;

/**
 * The protocol numbers two Barks use to agree on what the client can show.
 *
 * <p>{@link #NONE} means no Barks, or a Barks older than 0.6.0, which has no handshake. {@link #FIRST} is 0.6.0's.
 * {@link #FOURTH} is 0.9.0's. {@link #FIFTH} is 0.10.0's. {@link #SIXTH} is 0.11.0's. {@link #SEVENTH} is 0.12.0's,
 * 0.13.0's and 0.14.0's. {@link #EIGHTH} is 0.15.0's. {@link #NINTH} is 0.16.0's, 0.17.0's, 0.18.0's and 1.0.0's. A
 * release that adds a feature a client must know to show it bumps {@link #CURRENT}.
 */
public final class BarksProtocol {
    /** No Barks, or one older than 0.6.0. */
    public static final int NONE = 0;
    /** The protocol of 0.6.0. */
    public static final int FIRST = 1;
    /** The protocol of 0.7.0: key tags, word-less item tags and exact colours. */
    public static final int SECOND = 2;
    /** The protocol of 0.8.0: the reader's values travel with the line. Older readers get the values written into the text. */
    public static final int THIRD = 3;
    /** The protocol of 0.9.0: a line may come from a block, a point or a screen spot, which a client must know to show it. */
    public static final int FOURTH = 4;
    /** The protocol of 0.10.0: lines in parts, scenes and their reactions, pauses, and cut lines. */
    public static final int FIFTH = 5;
    /** The protocol of 0.11.0: replies a player can pick, and their conversations. */
    public static final int SIXTH = 6;
    /** The protocol of 0.12.0: the server sends its emotions and voices, which data files and Java can define. */
    public static final int SEVENTH = 7;
    /**
     * The protocol of 0.15.0: markup values, which a client must read as tags. Older readers get a markup value's words as a
     * text value.
     */
    public static final int EIGHTH = 8;
    /** The protocol of 0.16: custom effects; older readers get each emotion with its fallbacks in place. */
    public static final int NINTH = 9;
    /** The protocol this build speaks. */
    public static final int CURRENT = NINTH;
    /**
     * The longest mod version or tag name a hello may carry, in characters. It is a permanent wire limit: Barks 0.6.0
     * refuses a hello with a longer name, and a hello that holds one fails to encode, so a server listing a longer tag name
     * would fail every Barks player's join. The hellos' fixed fields can never take longer names; a later release that needs
     * them must send them in an extra field. The mod tag registry refuses a longer name when a tag is
     * registered.
     */
    public static final int MAX_NAME_LENGTH = 64;

    private BarksProtocol() {
    }

    /**
     * The lowest protocol that can show {@code bark}: {@link #SECOND} for a line with a key tag, a word-less item tag or an
     * exact colour, which 0.6 would drop and so lose the line's meaning, else {@link #FIRST}. The server sends the lines
     * that need more than a client has as chat.
     */
    public static int lowestFor(Bark bark) {
        ParsedLine<Object> parsed = BarkMarkup.parse(List.of(new StyledRun<>(bark.text().getString(), null)), MarkupContext.plain());
        return parsed.undegradable() ? SECOND : FIRST;
    }

    /**
     * The lowest protocol that can show {@code bark} from {@code speaker}: that of {@link #lowestFor(Bark)} for an entity,
     * and at least {@link #FOURTH} for any other speaker, which only a 0.9.0 client can place. The server sends the lines
     * that need more than a client has as chat.
     */
    public static int lowestFor(Bark bark, BarkSpeaker speaker) {
        return lowestFor(bark, speaker.entity().isPresent());
    }

    static int lowestFor(Bark bark, boolean isEntity) {
        return Math.max(lowestFor(bark), isEntity ? FIRST : FOURTH);
    }
}
