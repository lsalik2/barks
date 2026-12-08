package net.slk.barks.core.network;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The codec for the reader's values, which travel in extra field 1 of the show payload from Barks 0.8.0.
 *
 * <p>The body is a varint count, then for each value its key, a varint kind, and a varint length followed by that many
 * bytes. The kinds are append-only: 0 text (a component), 1 number (a varlong), 2 seconds (a varlong), 3 countdown (a varint
 * of ticks), 4 progress (two varlongs, have then goal), 5 done (a boolean), 6 missing and 7 unknown (both empty), and from
 * 0.15.0, 8 markup (a component, as text's). A reader skips, by its length, a value whose kind it doesn't know or whose key
 * it can't read, and that value then shows as {@code ?}. So a reader on protocol 7 or older, which would show a markup value
 * as {@code ?}, is never sent one: the server sends it the value's words as text.
 */
public final class ValueField {
    /**
     * The longest key a value may have on the wire, in characters. Writers keep keys within it, and leave out a value whose
     * key is longer; readers skip a value with a longer key, which then shows {@code ?}.
     */
    public static final int MAX_KEY_LENGTH = 256;

    private static final int TEXT = 0;
    private static final int NUMBER = 1;
    private static final int SECONDS = 2;
    private static final int COUNTDOWN = 3;
    private static final int PROGRESS = 4;
    private static final int DONE = 5;
    private static final int MISSING = 6;
    private static final int UNKNOWN = 7;
    private static final int MARKUP = 8;

    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The keys of the values already logged as unwritable, so each is logged once while the game runs. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private ValueField() {
    }

    /**
     * Writes the values, in their order. A value whose key is too long for the wire is left out. Writing a value never
     * throws, since it runs as the packet goes out, where a throw would disconnect the player: a value that can't be
     * written, such as a text or markup whose translation has an argument Minecraft can't send, is written as missing, so it
     * shows {@code ?}, and logged once for its key.
     *
     * @param buf    the buffer to write the field's body to
     * @param values the values
     */
    public static void write(RegistryFriendlyByteBuf buf, ReaderValues values) {
        List<Map.Entry<ValueRef, Resolved>> entries = new ArrayList<>();
        for (Map.Entry<ValueRef, Resolved> entry : values.values().entrySet()) {
            if (entry.getKey().key().length() <= MAX_KEY_LENGTH) {
                entries.add(entry);
            }
        }
        buf.writeVarInt(entries.size());
        for (Map.Entry<ValueRef, Resolved> entry : entries) {
            String key = entry.getKey().key();
            buf.writeUtf(key, MAX_KEY_LENGTH);
            RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(Unpooled.buffer(), buf.registries(), buf.ids());
            try {
                int kind;
                try {
                    kind = writeBody(body, entry.getValue());
                } catch (RuntimeException e) {
                    if (WARNED.add(key)) {
                        LOGGER.error("A bark value ({}) can't be sent to a player: it shows ? there", key, e);
                    }
                    body.clear(); // whatever was written of it before it failed
                    kind = MISSING;
                }
                buf.writeVarInt(kind);
                buf.writeVarInt(body.readableBytes());
                buf.writeBytes(body);
            } finally {
                body.release();
            }
        }
    }

    /** Writes a value's body and returns its kind. */
    private static int writeBody(RegistryFriendlyByteBuf body, Resolved resolved) {
        return switch (resolved) {
            case Resolved.Of(BarkValue.Text(var text)) -> {
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(body, text);
                yield TEXT;
            }
            case Resolved.Of(BarkValue.Number(long value)) -> {
                body.writeVarLong(value);
                yield NUMBER;
            }
            case Resolved.Seconds(long seconds) -> {
                body.writeVarLong(seconds);
                yield SECONDS;
            }
            case Resolved.Of(BarkValue.Countdown countdown) -> {
                body.writeVarInt(countdown.ticks());
                yield COUNTDOWN;
            }
            case Resolved.Of(BarkValue.Progress(long have, long goal)) -> {
                body.writeVarLong(have);
                body.writeVarLong(goal);
                yield PROGRESS;
            }
            case Resolved.Of(BarkValue.Done(boolean done)) -> {
                body.writeBoolean(done);
                yield DONE;
            }
            case Resolved.Of(BarkValue.Markup(var markup)) -> {
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(body, markup);
                yield MARKUP;
            }
            case Resolved.Missing _ -> MISSING;
            case Resolved.Unknown _ -> UNKNOWN;
        };
    }

    /**
     * Reads the values written by {@link #write}. A value of a kind this version doesn't know, with a key it can't read, or
     * with a body that doesn't decode, is skipped and isn't in the result, and a field that is cut short or has a bad length
     * ends the read with the values read so far. It never throws.
     *
     * @param buf the buffer holding the field's body
     * @return the values
     */
    public static ReaderValues read(RegistryFriendlyByteBuf buf) {
        Map<ValueRef, Resolved> values = new LinkedHashMap<>();
        try {
            int count = buf.readVarInt();
            for (int i = 0; i < count && buf.isReadable(); i++) {
                String key = buf.readUtf();
                int kind = buf.readVarInt();
                int length = buf.readVarInt();
                if (length < 0 || length > buf.readableBytes()) {
                    break;
                }
                RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(buf.readSlice(length), buf.registries(), buf.ids());
                Optional<ValueRef> ref = key.length() > MAX_KEY_LENGTH ? Optional.empty() : ValueRef.fromKey(key);
                if (ref.isEmpty()) {
                    continue;
                }
                try {
                    Resolved resolved = readBody(kind, body);
                    if (resolved != null) {
                        values.put(ref.get(), resolved);
                    }
                } catch (RuntimeException e) {
                    // A body that doesn't decode is skipped like an unknown kind: that value shows as ?.
                }
            }
        } catch (RuntimeException e) {
            // A field cut short or with a bad length ends the read: the values before it stand and the rest show ?.
        }
        return new ReaderValues(values);
    }

    /** Reads a value's body, or returns null for a kind this version doesn't know. */
    private static Resolved readBody(int kind, RegistryFriendlyByteBuf body) {
        return switch (kind) {
            case TEXT -> new Resolved.Of(BarkValue.text(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(body)));
            case NUMBER -> new Resolved.Of(BarkValue.number(body.readVarLong()));
            case SECONDS -> new Resolved.Seconds(body.readVarLong());
            case COUNTDOWN -> new Resolved.Of(BarkValue.countdown(java.time.Duration.ofMillis(body.readVarInt() * 50L)));
            case PROGRESS -> new Resolved.Of(BarkValue.progress(body.readVarLong(), body.readVarLong()));
            case DONE -> new Resolved.Of(BarkValue.done(body.readBoolean()));
            case MISSING -> new Resolved.Missing();
            case UNKNOWN -> new Resolved.Unknown();
            case MARKUP -> new Resolved.Of(BarkValue.markup(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(body)));
            default -> null;
        };
    }
}
