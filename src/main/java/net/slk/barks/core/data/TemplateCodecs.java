package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.slk.barks.api.BarkTrigger;

/**
 * The pieces the scene, conversation and trigger codecs are made of, and the client's skin files'. Their errors say where
 * they are, as a file has many lines, replies and moments, and "unknown key" alone wouldn't say which:
 * {@code moments.greet.lines[1].emotoin: unknown key}.
 *
 * <p>DFU's errors are strings, and {@code RecordCodecBuilder} joins the errors of a record's fields with {@code "; "}, so a
 * path travels inside the string: an error is one or more entries, each {@link #PATH} + path + {@link #MESSAGE} + message.
 * Text with no entry, as a codec from elsewhere gives, is a message about the value itself. Each codec here puts its own key
 * or index in front of the paths of the errors it passes on, and {@link #readable} writes them as people read them.
 *
 * <p>A file may hold the two marker characters itself, in a key or in a value an error repeats. So the paths and messages
 * written here never hold them ({@link #clean}), and a marker counts as one only where an entry can start, at the start or
 * right after a join, with its path ended before any other marker: any other is text.
 */
public final class TemplateCodecs {
    /** Starts an entry's path. */
    private static final char PATH = '\u001E';
    /** Ends an entry's path and starts its message. */
    private static final char MESSAGE = '\u001F';
    /** How {@code DataResult} joins two errors. */
    private static final String JOIN = "; ";

    /** A name: a moment, a role, a waiting step or a reply's id, which can't be blank. */
    public static final Codec<String> NAME = Codec.STRING.validate(name -> name.isBlank()
            ? DataResult.error(() -> "a name can't be blank")
            : DataResult.success(name));

    /** A distance in blocks: positive and finite. */
    static final Codec<Double> DISTANCE = Codec.DOUBLE.validate(blocks -> blocks > 0 && !Double.isInfinite(blocks)
            ? DataResult.success(blocks)
            : DataResult.error(() -> "must be positive, not " + blocks));

    /**
     * A distance that entities are searched within, a trigger's {@code distance} or roles' {@code search_distance}: positive,
     * finite and at most {@link BarkTrigger#MAX_DISTANCE}. A near or idle trigger searches around each player within its
     * distance at every check, and a scene or conversation searches for its roles within its search distance as it starts.
     */
    static final Codec<Double> SEARCH_DISTANCE = DISTANCE.validate(blocks -> blocks <= BarkTrigger.MAX_DISTANCE
            ? DataResult.success(blocks)
            : DataResult.error(() -> "must be at most 128 blocks, not " + blocks));

    private TemplateCodecs() {}

    private record Entry(String path, String message) {}

    /**
     * Makes an error about a field.
     *
     * @param path the field's path from the value being decoded, or {@code ""} for the value itself
     */
    public static <T> DataResult<T> error(String path, String message) {
        return DataResult.error(() -> PATH + clean(path) + MESSAGE + clean(message));
    }

    /** Puts a key, like {@code lines}, or an index, like {@code [0]}, in front of the paths of a result's errors. */
    public static <T> DataResult<T> at(String segment, DataResult<T> result) {
        String cleaned = clean(segment);
        return result.mapError(message -> write(entries(message).stream()
                .map(entry -> new Entry(join(cleaned, entry.path()), entry.message()))
                .toList()));
    }

    /** Writes the two marker characters in a file's text as their Java escapes, so they are never taken for markers. */
    static String clean(String text) {
        if (text.indexOf(PATH) < 0 && text.indexOf(MESSAGE) < 0) {
            return text;
        }
        return text.replace(String.valueOf(PATH), "\\u001e").replace(String.valueOf(MESSAGE), "\\u001f");
    }

    /** The same error, as a result of another type. */
    public static <T> DataResult<T> same(DataResult<?> error) {
        return DataResult.error(error.error().orElseThrow().messageSupplier());
    }

    private static String join(String segment, String path) {
        if (path.isEmpty()) {
            return segment;
        }
        return path.startsWith("[") ? segment + path : segment + "." + path;
    }

    /**
     * Writes an error's entries as people read them: {@code path: message}, or the message alone for the value itself,
     * joined by {@code "; "}.
     *
     * @param message an error's message, from these codecs or any other
     * @return the message with its paths written out
     */
    static String readable(String message) {
        return entries(message).stream()
                .map(entry -> entry.path().isEmpty() ? entry.message() : entry.path() + ": " + entry.message())
                .collect(Collectors.joining(JOIN));
    }

    /** Gives a codec whose errors are {@link #readable}, for a file's whole codec. */
    public static <A> Codec<A> readable(Codec<A> codec) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
                return codec.decode(ops, input).mapError(TemplateCodecs::readable);
            }

            @Override
            public <T> DataResult<T> encode(A input, DynamicOps<T> ops, T prefix) {
                return codec.encode(input, ops, prefix);
            }
        };
    }

    private static List<Entry> entries(String message) {
        List<Entry> entries = new ArrayList<>();
        String path = "";
        int text = 0;
        for (int at = 0; at < message.length(); at++) {
            int middle = middleOf(message, at);
            if (middle < 0) {
                continue;
            }
            add(entries, path, message.substring(text, at));
            path = message.substring(at + 1, middle);
            text = middle + 1;
            at = middle;
        }
        add(entries, path, message.substring(text));
        return entries;
    }

    /**
     * Finds where an entry's path ends, if one starts at an index: a {@link #PATH} at the start or right after a join, then a
     * {@link #MESSAGE} before any other marker.
     *
     * @return the index of the {@link #MESSAGE}, or -1 if no entry starts there
     */
    private static int middleOf(String message, int at) {
        if (message.charAt(at) != PATH || (at > 0 && !message.startsWith(JOIN, at - JOIN.length()))) {
            return -1;
        }
        for (int i = at + 1; i < message.length(); i++) {
            char c = message.charAt(i);
            if (c == MESSAGE) {
                return i;
            }
            if (c == PATH) {
                return -1;
            }
        }
        return -1;
    }

    /** Adds an entry, unless it is the empty text before the first one; any marker left in its text is text. */
    private static void add(List<Entry> entries, String path, String text) {
        String message = trimJoin(text);
        if (!path.isEmpty() || !message.isEmpty() || !entries.isEmpty()) {
            entries.add(new Entry(clean(path), clean(message)));
        }
    }

    private static String trimJoin(String text) {
        return text.endsWith(JOIN) ? text.substring(0, text.length() - JOIN.length()) : text;
    }

    private static String write(List<Entry> entries) {
        return entries.stream().map(entry -> PATH + entry.path() + MESSAGE + entry.message()).collect(Collectors.joining(JOIN));
    }

    /** A field that must be there. */
    public static <A> MapCodec<A> required(String key, Codec<A> codec) {
        return field(key, codec, Optional.empty()).xmap(Optional::orElseThrow, Optional::of);
    }

    /** A field that may be left out. */
    public static <A> MapCodec<Optional<A>> optional(String key, Codec<A> codec) {
        return field(key, codec, Optional.of(Optional.empty()));
    }

    /** A field that may be left out, for this value; it is left out when encoding that value. */
    public static <A> MapCodec<A> optional(String key, Codec<A> codec, A byDefault) {
        return optional(key, codec).xmap(value -> value.orElse(byDefault),
                value -> Objects.equals(value, byDefault) ? Optional.empty() : Optional.of(value));
    }

    /**
     * Reads a field, naming its key in its errors.
     *
     * @param absent the value when the key isn't there, or empty if the field is required
     */
    private static <A> MapCodec<Optional<A>> field(String key, Codec<A> codec, Optional<Optional<A>> absent) {
        return new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return Stream.of(ops.createString(key));
            }

            @Override
            public <T> DataResult<Optional<A>> decode(DynamicOps<T> ops, MapLike<T> input) {
                T value = input.get(key);
                if (value == null) {
                    return absent.map(DataResult::success).orElseGet(() -> error(key, "missing"));
                }
                return at(key, codec.parse(ops, value)).map(Optional::of);
            }

            @Override
            public <T> RecordBuilder<T> encode(Optional<A> input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                return input.map(value -> prefix.add(key, codec.encodeStart(ops, value))).orElse(prefix);
            }
        };
    }

    /**
     * Makes an object's fields strict: a key they don't read is an error naming it, and a value the Java API refuses, as a
     * constructor's check throws, is an error about the object rather than an exception.
     *
     * @param keys every key the fields read
     */
    public static <A> MapCodec<A> strict(MapCodec<A> fields, Set<String> keys) {
        String known = String.join(", ", new TreeSet<>(keys));
        return new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return fields.keys(ops);
            }

            @Override
            public <T> DataResult<A> decode(DynamicOps<T> ops, MapLike<T> input) {
                Optional<String> unknown = input.entries()
                        .map(entry -> ops.getStringValue(entry.getFirst()).result().orElse(String.valueOf(entry.getFirst())))
                        .filter(key -> !keys.contains(key))
                        .findFirst();
                if (unknown.isPresent()) {
                    return error(unknown.get(), "unknown key; the keys are " + known);
                }
                try {
                    return fields.decode(ops, input);
                } catch (IllegalArgumentException | IllegalStateException e) {
                    return error("", e.getMessage());
                }
            }

            @Override
            public <T> RecordBuilder<T> encode(A input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                return fields.encode(input, ops, prefix);
            }
        };
    }

    /**
     * Gives the codec of an object, whose error for anything else says what it should be.
     *
     * @param what what the object is, like {@code "a line"}
     */
    public static <A> Codec<A> object(MapCodec<A> fields, String what) {
        Codec<A> codec = fields.codec();
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
                if (ops.getMap(input).isError()) {
                    return error("", what + " is an object");
                }
                return codec.decode(ops, input);
            }

            @Override
            public <T> DataResult<T> encode(A input, DynamicOps<T> ops, T prefix) {
                return codec.encode(input, ops, prefix);
            }
        };
    }

    /** A whole number of at least {@code min}, like a count of ticks. */
    static Codec<Integer> atLeast(int min) {
        return Codec.INT.validate(n -> n >= min ? DataResult.success(n) : DataResult.error(() -> "must be at least " + min + ", not " + n));
    }

    /** A list, whose errors name the index; it stops at the first element that is wrong. */
    public static <A> Codec<List<A>> list(Codec<A> element) {
        return list(element, 0, "");
    }

    /**
     * A list of at least {@code min} elements, whose errors name the index; it stops at the first element that is wrong.
     *
     * @param element the codec of each element
     * @param min the fewest elements it may have
     * @param fewer the error for fewer than that
     */
    static <A> Codec<List<A>> list(Codec<A> element, int min, String fewer) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<List<A>, T>> decode(DynamicOps<T> ops, T input) {
                DataResult<Stream<T>> stream = ops.getStream(input);
                if (stream.isError()) {
                    return error("", "is a list");
                }
                List<T> values = stream.getOrThrow().toList();
                if (values.size() < min) {
                    return error("", fewer);
                }
                List<A> out = new ArrayList<>(values.size());
                for (int i = 0; i < values.size(); i++) {
                    DataResult<A> value = at("[" + i + "]", element.parse(ops, values.get(i)));
                    if (value.isError()) {
                        return same(value);
                    }
                    out.add(value.getOrThrow());
                }
                return DataResult.success(Pair.of(List.copyOf(out), ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(List<A> input, DynamicOps<T> ops, T prefix) {
                List<T> values = new ArrayList<>(input.size());
                for (int i = 0; i < input.size(); i++) {
                    DataResult<T> value = element.encodeStart(ops, input.get(i));
                    if (value.isError()) {
                        return value;
                    }
                    values.add(value.getOrThrow());
                }
                return ops.mergeToList(prefix, values);
            }
        };
    }

    /**
     * An object of names to values, in the order the file writes them, whose errors name the key. It stops at the first
     * value that is wrong.
     */
    static <A> Codec<SequencedMap<String, A>> map(Codec<A> value) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<SequencedMap<String, A>, T>> decode(DynamicOps<T> ops, T input) {
                DataResult<MapLike<T>> map = ops.getMap(input);
                if (map.isError()) {
                    return error("", "is an object");
                }
                SequencedMap<String, A> out = new LinkedHashMap<>();
                for (Pair<T, T> entry : map.getOrThrow().entries().toList()) {
                    String key = ops.getStringValue(entry.getFirst()).getOrThrow();
                    DataResult<A> read = at(key, value.parse(ops, entry.getSecond()));
                    if (read.isError()) {
                        return same(read);
                    }
                    out.put(key, read.getOrThrow());
                }
                return DataResult.success(Pair.of(Collections.unmodifiableSequencedMap(out), ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(SequencedMap<String, A> input, DynamicOps<T> ops, T prefix) {
                RecordBuilder<T> record = ops.mapBuilder();
                for (Map.Entry<String, A> entry : input.entrySet()) {
                    record.add(entry.getKey(), value.encodeStart(ops, entry.getValue()));
                }
                return record.build(prefix);
            }
        };
    }

    /** An immutable copy of a map that keeps its order. */
    static <A> SequencedMap<String, A> ordered(Map<String, A> map) {
        return Collections.unmodifiableSequencedMap(new LinkedHashMap<>(map));
    }
}
