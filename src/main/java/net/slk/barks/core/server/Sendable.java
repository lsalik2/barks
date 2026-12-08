package net.slk.barks.core.server;

import io.netty.buffer.Unpooled;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whether a mod's text can be sent to a player, tried on the server thread as it will be sent. Vanilla refuses a translation
 * with an argument that isn't a text, a string, a number or a boolean, such as a {@code Duration}, and a text too long to
 * write. On the netty thread that failure disconnects the player, as a custom payload isn't skippable, so a text is tried here
 * first: a value as it is looked up ({@link ValueLookup}), a line's text and its speaker's name as the line is said (see
 * {@code BarkEngine.sendable}), and each reply's text as its set is made ({@link ReplySet}).
 */
final class Sendable {
    /** The most code points of plain words sent for a text that can't be sent, when even its plain words are too long. */
    static final int MAX_PLAIN_LENGTH = 4096;
    /** The most code points of a text that can't be sent that its error shows, and that tell one such text from another. */
    private static final int SHOWN = 80;
    /**
     * The most texts logged as ones that can't be sent while the game runs: reaching it is said once, and later ones fall
     * back without a message.
     */
    private static final int MAX_WARNED = 256;
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /**
     * The texts already logged as ones that can't be sent, each by what it is and the key of the first translation in it
     * (see {@link #firstTranslationKey}), or its first words for a text with none, so each is logged once while the game runs.
     */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    /** Set once {@link #WARNED} is full and that has been logged. */
    private static final AtomicBoolean FULL = new AtomicBoolean();

    private Sendable() {}

    /**
     * Whether a text can be sent to a player: it is encoded as the payloads encode it, into a scratch buffer.
     *
     * @param registries the server's registries
     */
    static boolean encodes(Component text, RegistryAccess registries) {
        return failure(text, registries) == null;
    }

    /**
     * Why a text can't be sent to a player: it is encoded as the payloads encode it, into a scratch buffer.
     *
     * @param registries the server's registries
     * @return what the encode threw, or null if the text can be sent
     */
    static @Nullable RuntimeException failure(Component text, RegistryAccess registries) {
        RegistryFriendlyByteBuf scratch = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(scratch, text);
            return null;
        } catch (RuntimeException e) {
            return e;
        } finally {
            scratch.release();
        }
    }

    /**
     * A text as it can be sent: the text itself if it can be, else its plain words, as the server writes them, with no styles,
     * cut to their first {@value #MAX_PLAIN_LENGTH} code points and an ellipsis if even those are too long to send. One that
     * can't be is logged at ERROR with what its encode threw, once for each {@code what} and text, a text told by the first
     * translation in it, so a countdown's values are one text. Only the first 256 texts are logged, and reaching that is said.
     *
     * @param registries the server's registries
     * @param what       what the text is, for the log, such as "a line's text"
     */
    static Component orPlain(Component text, RegistryAccess registries, String what) {
        RuntimeException failure = failure(text, registries);
        if (failure == null) {
            return text;
        }
        String plain = text.getString();
        Component sent = Component.literal(plain);
        boolean cut = !encodes(sent, registries);
        if (cut) {
            sent = Component.literal(first(plain, MAX_PLAIN_LENGTH) + "…");
        }
        String key = firstTranslationKey(text);
        if (WARNED.size() < MAX_WARNED && WARNED.add(what + "\n" + (key != null ? key : first(plain, SHOWN)))) {
            String shown = first(plain, SHOWN);
            LOGGER.error("Barks can't send {} to a player, \"{}\": a translation's arguments must be text, strings, numbers or"
                    + " booleans, and the text must be short enough to send. It shows as its plain words{}", what,
                    shown.length() < plain.length() ? shown + "..." : plain,
                    cut ? ", cut to its first " + MAX_PLAIN_LENGTH + " characters" : "", failure);
            if (WARNED.size() >= MAX_WARNED && FULL.compareAndSet(false, true)) {
                LOGGER.error("Barks has logged {} texts it can't send and logs no more of them this session", MAX_WARNED);
            }
        }
        return sent;
    }

    /**
     * The key of the first translation in a text, depth first: the text itself, then each of its siblings with theirs, in
     * order. A mod's {@code literal("Back in ").append(translatable(key, duration))} is told by its key, whatever its value.
     *
     * @return the key, or null for a text with no translation
     */
    private static @Nullable String firstTranslationKey(Component text) {
        if (text.getContents() instanceof TranslatableContents translatable) {
            return translatable.getKey();
        }
        for (Component sibling : text.getSiblings()) {
            String key = firstTranslationKey(sibling);
            if (key != null) {
                return key;
            }
        }
        return null;
    }

    /**
     * Forgets every text logged as one that can't be sent, and that the log was full, so they are logged again. For tests
     * only.
     */
    static void forgetWarnings() {
        WARNED.clear();
        FULL.set(false);
    }

    /** A string's first code points, or the whole string if it has no more. */
    private static String first(String text, int codePoints) {
        return text.codePointCount(0, text.length()) <= codePoints ? text : text.substring(0, text.offsetByCodePoints(0, codePoints));
    }
}
