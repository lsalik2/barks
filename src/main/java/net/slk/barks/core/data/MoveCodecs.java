package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.BarkTypingReaction;

/**
 * The codecs of the eight moves. A move is its kind as a string, like {@code "pop"}, or an object with {@code kind} and the
 * move's numbers by their Java names in snake case, like {@code {"kind": "pop", "overshoot": 0.15}}. Numbers left out keep
 * the kind's defaults, and encoding writes only the numbers that differ from them, so a move with all its defaults is its
 * kind alone. A key or kind that is not known is an error naming it. An emotion's part may hold a mod's move instead, which
 * {@link #part} reads.
 */
final class MoveCodecs {
    static final Codec<BarkArrival> ARRIVAL = arrival();
    static final Codec<BarkLeaving> LEAVING = leaving();
    static final Codec<BarkTextMotion> TEXT_MOTION = textMotion();
    static final Codec<BarkLetters> LETTERS = letters();
    static final Codec<BarkBubbleMotion> BUBBLE_MOTION = bubbleMotion();
    static final Codec<BarkTypingReaction> TYPING_REACTION = typingReaction();
    static final Codec<BarkEmphasis> EMPHASIS = emphasis();
    static final Codec<BarkEdge> EDGE = edge();

    private MoveCodecs() {}

    /**
     * One part of an emotion as a file holds it: Barks's own move, and a mod's move beside it if the part has one.
     *
     * @param move   Barks's own move, which is the fallback when there is a custom move
     * @param custom the mod's move, or empty
     */
    record Part<M>(M move, Optional<BarkCustomMove> custom) {}

    /**
     * Gives the codec of one part of an emotion: Barks's own move, as {@code barks} reads it, or a mod's move. A mod's move
     * is its effect's id alone, like {@code "mymod:sway"}, or an object with the id as its {@code kind}, its settings as
     * numbers by name, and a {@code fallback} in one of Barks's own forms, like
     * {@code {"kind": "mymod:sway", "height": 2, "fallback": "wave"}}. Without a fallback it falls back on {@code unset}.
     * Encoding writes the id alone when the move sets nothing and falls back on {@code unset}, and otherwise leaves out a
     * fallback that is {@code unset}. Whether a mod registered the effect, as this kind and with those settings, the codec
     * doesn't ask: the server's loader does (see {@link EmotionChecks}), so a client keeps a move it has no effect for.
     *
     * @param barks the codec of Barks's own moves for the part
     * @param kind  the part
     * @param unset the move a new emotion has in the part
     * @throws IllegalArgumentException if {@code kind} is {@link BarkEffect.Kind#TAG}, which is not a part of an emotion
     */
    static <M> Codec<Part<M>> part(Codec<M> barks, BarkEffect.Kind kind, M unset) {
        return new Parts<>(barks, kind, unset);
    }

    /**
     * Gives the key an emotion file names a part by.
     *
     * @param part the part
     * @return the key, such as {@code text_motion}; a typing reaction's is {@code on_typing}
     * @throws IllegalArgumentException if {@code part} is {@link BarkEffect.Kind#TAG}, which is not a part of an emotion
     */
    static String key(BarkEffect.Kind part) {
        return switch (part) {
            case TAG -> throw new IllegalArgumentException("A tag effect goes around words, not in an emotion");
            case TYPING_REACTION -> "on_typing";
            default -> part.name().toLowerCase(Locale.ROOT);
        };
    }

    private static Codec<BarkArrival> arrival() {
        Kinds<BarkArrival> k = new Kinds<>("arrival", BarkArrival::move);
        k.kind("fade", BarkArrival::fade);
        k.kind("pop", BarkArrival::pop);
        k.kind("rise", BarkArrival::rise);
        k.kind("drop", BarkArrival::drop);
        k.kind("unroll", BarkArrival::unroll);
        k.kind("unfold", BarkArrival::unfold);
        k.kind("jelly", BarkArrival::jelly);
        k.kind("burst", BarkArrival::burst);
        k.kind("puff", BarkArrival::puff);
        k.integer("ticks", BarkArrival::ticks, BarkArrival::ticks);
        k.number("start_size", BarkArrival::startSize, BarkArrival::startSize);
        k.number("overshoot", BarkArrival::overshoot, BarkArrival::overshoot);
        k.number("distance", BarkArrival::distance, BarkArrival::distance);
        k.number("bounciness", BarkArrival::bounciness, BarkArrival::bounciness);
        k.number("squash", BarkArrival::squash, BarkArrival::squash);
        k.integer("wobbles", BarkArrival::wobbles, BarkArrival::wobbles);
        k.number("shudder", BarkArrival::shudder, BarkArrival::shudder);
        return k;
    }

    private static Codec<BarkLeaving> leaving() {
        Kinds<BarkLeaving> k = new Kinds<>("leaving", BarkLeaving::move);
        k.kind("fade", BarkLeaving::fade);
        k.kind("pop_out", BarkLeaving::popOut);
        k.kind("shrink", BarkLeaving::shrink);
        k.kind("float_away", BarkLeaving::floatAway);
        k.kind("sink", BarkLeaving::sink);
        k.kind("roll_up", BarkLeaving::rollUp);
        k.kind("deflate", BarkLeaving::deflate);
        k.integer("ticks", BarkLeaving::ticks, BarkLeaving::ticks);
        k.number("swell", BarkLeaving::swell, BarkLeaving::swell);
        k.number("distance", BarkLeaving::distance, BarkLeaving::distance);
        return k;
    }

    private static Codec<BarkTextMotion> textMotion() {
        Kinds<BarkTextMotion> k = new Kinds<>("text_motion", BarkTextMotion::move);
        k.kind("still", BarkTextMotion::still);
        k.kind("wave", BarkTextMotion::wave);
        k.kind("hop", BarkTextMotion::hop);
        k.kind("shake", BarkTextMotion::shake);
        k.kind("shiver", BarkTextMotion::shiver);
        k.kind("droop", BarkTextMotion::droop);
        k.kind("wobble", BarkTextMotion::wobble);
        k.kind("pulse", BarkTextMotion::pulse);
        k.number("height", BarkTextMotion::height, BarkTextMotion::height);
        k.number("speed", BarkTextMotion::speed, BarkTextMotion::speed);
        k.number("spread", BarkTextMotion::spread, BarkTextMotion::spread);
        k.integer("gap", BarkTextMotion::gap, BarkTextMotion::gap);
        k.number("amount", BarkTextMotion::amount, BarkTextMotion::amount);
        k.integer("every_ticks", BarkTextMotion::everyTicks, BarkTextMotion::everyTicks);
        k.number("flinches", BarkTextMotion::flinches, BarkTextMotion::flinches);
        k.number("sag", BarkTextMotion::sag, BarkTextMotion::sag);
        k.number("sway", BarkTextMotion::sway, BarkTextMotion::sway);
        k.number("size", BarkTextMotion::size, BarkTextMotion::size);
        return k;
    }

    private static Codec<BarkLetters> letters() {
        Kinds<BarkLetters> k = new Kinds<>("letters", BarkLetters::move);
        k.kind("instant", BarkLetters::instant);
        k.kind("fade", BarkLetters::fade);
        k.kind("drop", BarkLetters::drop);
        k.kind("rise", BarkLetters::rise);
        k.kind("pop", BarkLetters::pop);
        k.kind("slam", BarkLetters::slam);
        k.kind("slide", BarkLetters::slide);
        k.integer("ticks", BarkLetters::ticks, BarkLetters::ticks);
        k.number("distance", BarkLetters::distance, BarkLetters::distance);
        k.number("overshoot", BarkLetters::overshoot, BarkLetters::overshoot);
        k.number("start_size", BarkLetters::startSize, BarkLetters::startSize);
        return k;
    }

    private static Codec<BarkBubbleMotion> bubbleMotion() {
        Kinds<BarkBubbleMotion> k = new Kinds<>("bubble_motion", BarkBubbleMotion::move);
        k.kind("still", BarkBubbleMotion::still);
        k.kind("bob", BarkBubbleMotion::bob);
        k.kind("breathe", BarkBubbleMotion::breathe);
        k.kind("shake", BarkBubbleMotion::shake);
        k.kind("shiver", BarkBubbleMotion::shiver);
        k.kind("sink", BarkBubbleMotion::sink);
        k.number("amount", BarkBubbleMotion::amount, BarkBubbleMotion::amount);
        k.number("speed", BarkBubbleMotion::speed, BarkBubbleMotion::speed);
        k.integer("every_ticks", BarkBubbleMotion::everyTicks, BarkBubbleMotion::everyTicks);
        k.number("sway", BarkBubbleMotion::sway, BarkBubbleMotion::sway);
        return k;
    }

    private static Codec<BarkTypingReaction> typingReaction() {
        Kinds<BarkTypingReaction> k = new Kinds<>("on_typing", BarkTypingReaction::move);
        k.kind("nothing", BarkTypingReaction::nothing);
        k.kind("hop_each_word", BarkTypingReaction::hopEachWord);
        k.kind("hop_each_letter", BarkTypingReaction::hopEachLetter);
        k.kind("squash_each_word", BarkTypingReaction::squashEachWord);
        k.kind("jolt_each_word", BarkTypingReaction::joltEachWord);
        k.number("amount", BarkTypingReaction::amount, BarkTypingReaction::amount);
        return k;
    }

    private static Codec<BarkEmphasis> emphasis() {
        Kinds<BarkEmphasis> k = new Kinds<>("emphasis", BarkEmphasis::move);
        k.kind("nothing", BarkEmphasis::nothing);
        k.kind("stretch", BarkEmphasis::stretch);
        k.kind("swell", BarkEmphasis::swell);
        k.kind("stamp", BarkEmphasis::stamp);
        k.number("width", BarkEmphasis::width, BarkEmphasis::width);
        k.number("size", BarkEmphasis::size, BarkEmphasis::size);
        k.number("typing_speed", BarkEmphasis::typingSpeed, BarkEmphasis::typingSpeed);
        k.integer("hold_ticks", BarkEmphasis::holdTicks, BarkEmphasis::holdTicks);
        k.number("snap_back", BarkEmphasis::snapBack, BarkEmphasis::snapBack);
        k.number("bounce_back", BarkEmphasis::bounceBack, BarkEmphasis::bounceBack);
        k.integer("ticks", BarkEmphasis::ticks, BarkEmphasis::ticks);
        k.number("jolt", BarkEmphasis::jolt, BarkEmphasis::jolt);
        // Last, as setting the hold afterwards clears it.
        k.last("until_it_goes", BarkEmphasis::heldUntilItGoes, BarkEmphasis::untilItGoes);
        return k;
    }

    private static Codec<BarkEdge> edge() {
        Kinds<BarkEdge> k = new Kinds<>("edge", BarkEdge::move);
        k.kind("plain", BarkEdge::plain);
        k.kind("spiky", BarkEdge::spiky);
        k.kind("puffy", BarkEdge::puffy);
        k.kind("wobbly", BarkEdge::wobbly);
        k.kind("droopy", BarkEdge::droopy);
        k.integer("size", BarkEdge::size, BarkEdge::size);
        k.integer("gap", BarkEdge::gap, BarkEdge::gap);
        k.flag("flicker", BarkEdge::flicker, BarkEdge::flicker);
        k.integer("amount", BarkEdge::amount, BarkEdge::amount);
        k.number("speed", BarkEdge::speed, BarkEdge::speed);
        k.integer("sag", BarkEdge::sag, BarkEdge::sag);
        k.flag("drip", BarkEdge::drip, BarkEdge::drip);
        return k;
    }

    /**
     * Checks that a map has no key outside the allowed ones.
     *
     * @param what what the map is, for the message
     * @return the map, or an error naming the first key that is not allowed
     */
    static <O> DataResult<MapLike<O>> onlyKeys(DynamicOps<O> ops, MapLike<O> map, Set<String> allowed, String what) {
        List<String> unknown = new ArrayList<>();
        map.entries().forEach(entry -> {
            String key = ops.getStringValue(entry.getFirst()).result().orElse(String.valueOf(entry.getFirst()));
            if (!allowed.contains(key)) {
                unknown.add(key);
            }
        });
        if (unknown.isEmpty()) {
            return DataResult.success(map);
        }
        return DataResult.error(() -> "Unknown key '" + unknown.getFirst() + "' in " + what + "; the keys are "
                + String.join(", ", allowed));
    }

    /**
     * Makes a map codec strict: it fails on a key it doesn't read, and a value the Java API refuses is an error rather than
     * an exception.
     *
     * @param what what the map is, for the messages
     * @param keys every key the codec reads
     */
    static <A> MapCodec<A> strict(MapCodec<A> inner, String what, Set<String> keys) {
        return new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return inner.keys(ops);
            }

            @Override
            public <T> DataResult<A> decode(DynamicOps<T> ops, MapLike<T> input) {
                return onlyKeys(ops, input, keys, what).flatMap(map -> {
                    try {
                        return inner.decode(ops, map);
                    } catch (IllegalArgumentException | IllegalStateException e) {
                        return DataResult.error(() -> what + ": " + e.getMessage());
                    }
                });
            }

            @Override
            public <T> RecordBuilder<T> encode(A input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                return inner.encode(input, ops, prefix);
            }
        };
    }

    /** The codec of one part of an emotion: Barks's own move, or a mod's move with Barks's own as its fallback. */
    private static final class Parts<M> implements Codec<Part<M>> {
        private final Codec<M> barks;
        private final BarkEffect.Kind kind;
        private final M unset;
        private final String what;

        Parts(Codec<M> barks, BarkEffect.Kind kind, M unset) {
            this.barks = barks;
            this.kind = kind;
            this.unset = unset;
            this.what = key(kind);
        }

        /** The id a mod's move names: a string holding a colon, or such a string as an object's kind. */
        private static <O> Optional<String> modsMove(DynamicOps<O> ops, O input) {
            Optional<String> text = ops.getStringValue(input).result();
            if (text.isEmpty()) {
                text = ops.getMap(input).result().map(map -> map.get("kind")).flatMap(kind -> ops.getStringValue(kind).result());
            }
            return text.filter(name -> name.indexOf(':') >= 0);
        }

        @Override
        public <O> DataResult<Pair<Part<M>, O>> decode(DynamicOps<O> ops, O input) {
            Optional<String> name = modsMove(ops, input);
            if (name.isEmpty()) {
                return barks.decode(ops, input).map(read -> read.mapFirst(move -> new Part<>(move, Optional.empty())));
            }
            return custom(ops, input, name.get()).map(part -> Pair.of(part, ops.empty()));
        }

        private <O> DataResult<Part<M>> custom(DynamicOps<O> ops, O input, String name) {
            Identifier id = Identifier.tryParse(name);
            if (id == null) {
                return DataResult.error(() -> what + " '" + name + "' is not an effect's id: a namespace and a path of lowercase"
                        + " letters, digits and _ . -");
            }
            BarkCustomMove move = BarkCustomMove.of(kind, id);
            Optional<MapLike<O>> map = ops.getMap(input).result();
            if (map.isEmpty()) {
                return DataResult.success(new Part<>(unset, Optional.of(move)));
            }
            M fallback = unset;
            for (Pair<O, O> entry : map.get().entries().toList()) {
                String key = ops.getStringValue(entry.getFirst()).result().orElse(String.valueOf(entry.getFirst()));
                O value = entry.getSecond();
                if (key.equals("kind")) {
                    continue;
                }
                if (key.equals("fallback")) {
                    Optional<String> modsFallback = modsMove(ops, value);
                    if (modsFallback.isPresent()) {
                        return DataResult.error(() -> what + " fallback: a fallback is one of Barks's own moves, not a mod's like "
                                + modsFallback.get());
                    }
                    DataResult<M> read = barks.parse(ops, value);
                    if (read.error().isPresent()) {
                        String why = read.error().get().message();
                        return DataResult.error(() -> what + " fallback: " + why);
                    }
                    fallback = read.getOrThrow();
                    continue;
                }
                Optional<Number> number = ops.getNumberValue(value).result();
                if (number.isEmpty()) {
                    return DataResult.error(() -> what + " " + key + ": a setting of " + name + " must be a number, not " + value);
                }
                try {
                    move = move.setting(key, number.get().floatValue());
                } catch (IllegalArgumentException e) {
                    String why = e.getMessage();
                    return DataResult.error(() -> what + " " + key + ": " + why);
                }
            }
            return DataResult.success(new Part<>(fallback, Optional.of(move)));
        }

        @Override
        public <O> DataResult<O> encode(Part<M> input, DynamicOps<O> ops, O prefix) {
            if (input.custom().isEmpty()) {
                return barks.encode(input.move(), ops, prefix);
            }
            BarkCustomMove move = input.custom().get();
            boolean unsetFallback = input.move().equals(unset);
            if (move.settings().isEmpty() && unsetFallback) {
                return ops.mergeToPrimitive(prefix, ops.createString(move.id().toString()));
            }
            RecordBuilder<O> record = ops.mapBuilder();
            record.add("kind", ops.createString(move.id().toString()));
            move.settings().forEach((key, value) -> record.add(key, ops.createFloat(value)));
            if (!unsetFallback) {
                record.add("fallback", barks.encodeStart(ops, input.move()));
            }
            return record.build(prefix);
        }
    }

    /** One number a move has. */
    private record Setting<M>(String key, Function<M, Object> get, BiFunction<M, Object, M> set) {}

    /** The codec of one kind of move: its kinds, and the settings the kinds share. */
    private static final class Kinds<M> implements Codec<M> {
        private final String what;
        private final Function<M, Enum<?>> kindOf;
        private final Map<String, Supplier<M>> kinds = new LinkedHashMap<>();
        private final List<Setting<M>> settings = new ArrayList<>();

        Kinds(String what, Function<M, Enum<?>> kindOf) {
            this.what = what;
            this.kindOf = kindOf;
        }

        void kind(String name, Supplier<M> factory) {
            kinds.put(name.toLowerCase(Locale.ROOT), factory);
        }

        void number(String key, Function<M, Float> get, BiFunction<M, Float, M> set) {
            settings.add(new Setting<>(key, m -> get.apply(m), (m, v) -> set.apply(m, (Float) v)));
        }

        void integer(String key, Function<M, Integer> get, BiFunction<M, Integer, M> set) {
            settings.add(new Setting<>(key, m -> get.apply(m), (m, v) -> set.apply(m, (Integer) v)));
        }

        void flag(String key, Function<M, Boolean> get, BiFunction<M, Boolean, M> set) {
            settings.add(new Setting<>(key, m -> get.apply(m), (m, v) -> set.apply(m, (Boolean) v)));
        }

        /** A flag applied after every number, which only does anything when it is true. */
        void last(String key, Function<M, Boolean> get, Function<M, M> apply) {
            settings.add(new Setting<>(key, m -> get.apply(m), (m, v) -> Boolean.TRUE.equals(v) ? apply.apply(m) : m));
        }

        private Set<String> keys() {
            Set<String> keys = new LinkedHashSet<>();
            keys.add("kind");
            settings.forEach(s -> keys.add(s.key()));
            return keys;
        }

        private String kindsList() {
            return String.join(", ", kinds.keySet());
        }

        @Override
        public <O> DataResult<Pair<M, O>> decode(DynamicOps<O> ops, O input) {
            DataResult<String> text = ops.getStringValue(input);
            if (text.result().isPresent()) {
                return named(text.result().get()).map(m -> Pair.of(m, ops.empty()));
            }
            DataResult<MapLike<O>> map = ops.getMap(input);
            if (map.result().isEmpty()) {
                return DataResult.error(() -> what + " must be a kind like \"pop\" or an object with a kind");
            }
            return onlyKeys(ops, map.result().get(), keys(), what).flatMap(m -> object(ops, m))
                    .map(m -> Pair.of(m, ops.empty()));
        }

        private DataResult<M> named(String kind) {
            Supplier<M> factory = kinds.get(kind);
            if (factory == null) {
                return DataResult.error(() -> "Unknown " + what + " kind '" + kind + "'; the kinds are " + kindsList());
            }
            return DataResult.success(factory.get());
        }

        private <O> DataResult<M> object(DynamicOps<O> ops, MapLike<O> map) {
            O kind = map.get("kind");
            if (kind == null) {
                return DataResult.error(() -> what + " needs a kind; the kinds are " + kindsList());
            }
            DataResult<String> text = ops.getStringValue(kind);
            if (text.result().isEmpty()) {
                return DataResult.error(() -> what + " kind must be a string");
            }
            DataResult<M> result = named(text.result().get());
            for (Setting<M> setting : settings) {
                O value = map.get(setting.key());
                if (value == null || result.result().isEmpty()) {
                    continue;
                }
                DataResult<Object> read = readValue(ops, setting, value);
                if (read.error().isPresent()) {
                    return DataResult.error(() -> what + " " + setting.key() + ": " + read.error().get().message());
                }
                try {
                    result = DataResult.success(setting.set().apply(result.result().get(), read.result().get()));
                } catch (IllegalArgumentException | IllegalStateException e) {
                    String why = e.getMessage();
                    return DataResult.error(() -> what + " " + setting.key() + ": " + why);
                }
            }
            return result;
        }

        private <O> DataResult<Object> readValue(DynamicOps<O> ops, Setting<M> setting, O value) {
            Object sample = setting.get().apply(kinds.values().iterator().next().get());
            if (sample instanceof Boolean) {
                return ops.getBooleanValue(value).map(b -> (Object) b);
            }
            DataResult<Number> number = ops.getNumberValue(value);
            if (sample instanceof Integer) {
                return number.flatMap(n -> n.doubleValue() == n.intValue()
                        ? DataResult.success((Object) n.intValue())
                        : DataResult.error(() -> "must be a whole number: " + n));
            }
            return number.map(n -> (Object) n.floatValue());
        }

        @Override
        public <O> DataResult<O> encode(M input, DynamicOps<O> ops, O prefix) {
            String kind = kindOf.apply(input).name().toLowerCase(Locale.ROOT);
            M base = Objects.requireNonNull(kinds.get(kind), kind).get();
            Map<String, O> changed = new LinkedHashMap<>();
            for (Setting<M> setting : settings) {
                Object value = setting.get().apply(input);
                if (!Objects.equals(value, setting.get().apply(base))) {
                    changed.put(setting.key(), writeValue(ops, value));
                }
            }
            if (changed.isEmpty()) {
                return ops.mergeToPrimitive(prefix, ops.createString(kind));
            }
            RecordBuilder<O> record = ops.mapBuilder();
            record.add("kind", ops.createString(kind));
            changed.forEach((key, value) -> record.add(key, value));
            return record.build(prefix);
        }

        private <O> O writeValue(DynamicOps<O> ops, Object value) {
            return switch (value) {
                case Boolean b -> ops.createBoolean(b);
                case Integer i -> ops.createInt(i);
                default -> ops.createFloat((Float) value);
            };
        }
    }
}
