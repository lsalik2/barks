package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.slk.barks.api.BarkReaction;
import org.jspecify.annotations.Nullable;

/**
 * A line in a scene or conversation file: who says it, by role, and what, with any {@link LineOptions line option}, a pause
 * before it and a reaction. In JSON:
 * <ul>
 * <li>{@code role} and {@code text}, both required;</li>
 * <li>any line option;</li>
 * <li>{@code pause_before}, in ticks;</li>
 * <li>{@code reaction}: {@code cut_in}, {@code shout_over}, {@code flinch}, {@code aside} or {@code at_same_time}, or an
 * object {@code {"kind": ..., "delay": ticks}} for the kinds that take a delay: a cut in, a shout over and an aside;</li>
 * <li>{@code checks}, a {@link CheckSpec list of checks}, on a moment's line only: the line is skipped as the moment begins
 * unless they all hold. The loader refuses them on any other line.</li>
 * </ul>
 * Or, wherever a line goes, a one-of: {@code {"one_of": [line, ...]}}, one plain line or more, of which one is said, picked at
 * random as its turn comes from those whose checks hold. No other key stands beside {@code one_of}, as each of its lines has
 * its own, and a one-of never holds another. The loader checks each of its lines as if it stood in the one-of's place. A
 * one-of's other components are its first line's, as a one-of {@link net.slk.barks.api.BarkTurn}'s accessors are: read its
 * {@link #choices()} for what it may say.
 *
 * @param role the role that says it
 * @param text the line's text
 * @param options the line's options
 * @param pauseBefore the pause before it, in ticks
 * @param reaction how it reacts to the line before it
 * @param checks the checks that must hold for it to be said, or none
 * @param alternatives for a one-of, the lines it says one of; empty for a plain line
 */
public record TurnSpec(String role, Component text, LineOptions options, int pauseBefore, Optional<BarkReaction> reaction,
        List<CheckSpec> checks, List<TurnSpec> alternatives) {
    /** The key of a one-of, which stands alone. */
    private static final String ONE_OF = "one_of";

    /**
     * The keys a line has, its own and the line options, and {@code one_of}: an unknown key's problem lists them, so a
     * misspelled {@code one_of} points to it. A map with {@code one_of} is read as a one-of before a line's keys are looked at.
     */
    static final Set<String> KEYS = keys();

    /** The codec of a plain line, as each of a one-of's lines is. */
    private static final Codec<TurnSpec> LINE = TemplateCodecs.object(TemplateCodecs.strict(
                    RecordCodecBuilder.mapCodec(i -> i.group(
                                    TemplateCodecs.required("role", TemplateCodecs.NAME).forGetter(TurnSpec::role),
                                    TemplateCodecs.required("text", LineOptions.TextCodec.CODEC).forGetter(TurnSpec::text),
                                    LineOptions.CODEC.forGetter(TurnSpec::options),
                                    TemplateCodecs.optional("pause_before", TemplateCodecs.atLeast(0), 0).forGetter(TurnSpec::pauseBefore),
                                    TemplateCodecs.optional("reaction", Reactions.CODEC).forGetter(TurnSpec::reaction),
                                    TemplateCodecs.optional("checks", CheckSpec.LIST, List.of()).forGetter(TurnSpec::checks))
                            .apply(i, TurnSpec::line)),
                    KEYS),
            "a line");

    /** The codec of one of a one-of's lines: a plain line, as a one-of never holds another. */
    private static final Codec<TurnSpec> ALTERNATIVE = new Codec<>() {
        @Override
        public <T> DataResult<Pair<TurnSpec, T>> decode(DynamicOps<T> ops, T input) {
            if (oneOfObject(ops, input) != null) {
                return TemplateCodecs.error("", "a one_of can't hold another one_of: list its lines in this one");
            }
            return LINE.decode(ops, input);
        }

        @Override
        public <T> DataResult<T> encode(TurnSpec input, DynamicOps<T> ops, T prefix) {
            return LINE.encode(input, ops, prefix);
        }
    };

    /** The codec of a one-of's lines: one or more. */
    private static final Codec<List<TurnSpec>> ALTERNATIVES = TemplateCodecs.list(ALTERNATIVE, 1, "a one_of needs at least one line");

    /** The codec: a line, or a one-of, {@code {"one_of": [line, ...]}}, which no other key stands beside. */
    public static final Codec<TurnSpec> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<TurnSpec, T>> decode(DynamicOps<T> ops, T input) {
            MapLike<T> map = oneOfObject(ops, input);
            if (map == null) {
                return LINE.decode(ops, input);
            }
            Optional<String> beside = map.entries()
                    .map(entry -> ops.getStringValue(entry.getFirst()).result().orElse(String.valueOf(entry.getFirst())))
                    .filter(key -> !key.equals(ONE_OF))
                    .findFirst();
            if (beside.isPresent()) {
                return TemplateCodecs.error(beside.get(), "a one_of stands alone, with no other key beside it: each of its lines has its own");
            }
            return TemplateCodecs.at(ONE_OF, ALTERNATIVES.parse(ops, map.get(ONE_OF))).map(lines -> Pair.of(oneOf(lines), ops.empty()));
        }

        @Override
        public <T> DataResult<T> encode(TurnSpec input, DynamicOps<T> ops, T prefix) {
            if (input.alternatives().isEmpty()) {
                return LINE.encode(input, ops, prefix);
            }
            return ops.mapBuilder().add(ONE_OF, ALTERNATIVES.encodeStart(ops, input.alternatives())).build(prefix);
        }
    };

    public TurnSpec {
        checks = List.copyOf(checks);
        alternatives = List.copyOf(alternatives);
    }

    /** A plain line. */
    static TurnSpec line(String role, Component text, LineOptions options, int pauseBefore, Optional<BarkReaction> reaction,
            List<CheckSpec> checks) {
        return new TurnSpec(role, text, options, pauseBefore, reaction, checks, List.of());
    }

    /** A one-of of these plain lines, one or more, whose other components are its first line's. */
    static TurnSpec oneOf(List<TurnSpec> lines) {
        TurnSpec first = lines.getFirst();
        return new TurnSpec(first.role, first.text, first.options, first.pauseBefore, first.reaction, first.checks, lines);
    }

    /** The object a one-of is written as, or null for anything that isn't one: an object with the key {@code one_of}. */
    private static <T> @Nullable MapLike<T> oneOfObject(DynamicOps<T> ops, T input) {
        MapLike<T> map = ops.getMap(input).result().orElse(null);
        return map != null && map.get(ONE_OF) != null ? map : null;
    }

    /**
     * Gives the lines this may say: a one-of's alternatives, or the line itself.
     *
     * @return one line or more
     */
    public List<TurnSpec> choices() {
        return alternatives.isEmpty() ? List.of(this) : alternatives;
    }

    private static Set<String> keys() {
        Set<String> keys = new HashSet<>(LineOptions.KEYS);
        keys.addAll(Set.of("role", "text", "pause_before", "reaction", "checks", ONE_OF));
        return Set.copyOf(keys);
    }

    /** The codec of a reaction: its kind, or an object of its kind and a delay. */
    static final class Reactions {
        /** The kinds by name, each with its factory and, for a kind that takes one, its factory with a delay. */
        private record Kind(Supplier<BarkReaction> plain, IntFunction<BarkReaction> delayed) {}

        private static final Map<String, Kind> KINDS = kinds();
        private static final String NAMES = String.join(", ", KINDS.keySet());

        static final Codec<BarkReaction> CODEC = new Codec<>() {
            @Override
            public <T> DataResult<Pair<BarkReaction, T>> decode(DynamicOps<T> ops, T input) {
                Optional<String> name = ops.getStringValue(input).result();
                if (name.isPresent()) {
                    return kind(name.get()).map(kind -> Pair.of(kind.plain().get(), ops.empty()));
                }
                Optional<MapLike<T>> map = ops.getMap(input).result();
                if (map.isEmpty()) {
                    return TemplateCodecs.error("", "a reaction is a kind like \"aside\", or {\"kind\": ..., \"delay\": ticks}");
                }
                return object(ops, map.get()).map(reaction -> Pair.of(reaction, ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(BarkReaction input, DynamicOps<T> ops, T prefix) {
                String name = nameOf(input);
                if (input.delayTicks().isEmpty()) {
                    return ops.mergeToPrimitive(prefix, ops.createString(name));
                }
                return ops.mapBuilder()
                        .add("kind", ops.createString(name))
                        .add("delay", ops.createInt(input.delayTicks().getAsInt()))
                        .build(prefix);
            }
        };

        private Reactions() {}

        private static Map<String, Kind> kinds() {
            Map<String, Kind> kinds = new LinkedHashMap<>();
            kinds.put("cut_in", new Kind(BarkReaction::cutIn, BarkReaction::cutIn));
            kinds.put("shout_over", new Kind(BarkReaction::shoutOver, BarkReaction::shoutOver));
            kinds.put("flinch", new Kind(BarkReaction::flinch, null));
            kinds.put("aside", new Kind(BarkReaction::aside, BarkReaction::aside));
            kinds.put("at_same_time", new Kind(BarkReaction::atSameTime, null));
            return kinds;
        }

        private static DataResult<Kind> kind(String name) {
            Kind kind = KINDS.get(name);
            return kind == null
                    ? DataResult.error(() -> "unknown reaction '" + name + "'; the reactions are " + NAMES)
                    : DataResult.success(kind);
        }

        private static <T> DataResult<BarkReaction> object(DynamicOps<T> ops, MapLike<T> map) {
            Optional<String> unknown = map.entries().map(entry -> ops.getStringValue(entry.getFirst()).result().orElse(""))
                    .filter(key -> !key.equals("kind") && !key.equals("delay")).findFirst();
            if (unknown.isPresent()) {
                return TemplateCodecs.error(unknown.get(), "unknown key; the keys are delay, kind");
            }
            T kindValue = map.get("kind");
            if (kindValue == null) {
                return TemplateCodecs.error("kind", "missing; the reactions are " + NAMES);
            }
            DataResult<Kind> kind = TemplateCodecs.at("kind", Codec.STRING.parse(ops, kindValue).flatMap(Reactions::kind));
            T delay = map.get("delay");
            if (kind.isError() || delay == null) {
                return kind.map(k -> k.plain().get());
            }
            if (kind.getOrThrow().delayed() == null) {
                String name = ops.getStringValue(kindValue).getOrThrow();
                return TemplateCodecs.error("delay", name + " takes no delay; only cut_in, shout_over and aside do");
            }
            return TemplateCodecs.at("delay", TemplateCodecs.atLeast(0).parse(ops, delay)).map(ticks -> kind.getOrThrow().delayed().apply(ticks));
        }

        /** Names a reaction's kind as a file writes it. */
        static String nameOf(BarkReaction reaction) {
            if (reaction.shoutsOver()) {
                return "shout_over";
            }
            if (reaction.cutsIn()) {
                return "cut_in";
            }
            if (reaction.flinches()) {
                return "flinch";
            }
            if (reaction.isAside()) {
                return "aside";
            }
            if (reaction.isAtSameTime()) {
                return "at_same_time";
            }
            throw new IllegalArgumentException("a reaction files can't write: " + reaction);
        }
    }
}
