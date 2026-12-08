package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.data.CheckSpec.Condition;
import net.slk.barks.core.data.CheckSpec.Finished;
import net.slk.barks.core.data.CheckSpec.Holding;
import net.slk.barks.core.data.CheckSpec.Mark;
import net.slk.barks.core.data.CheckSpec.Met;
import net.slk.barks.core.data.CheckSpec.Not;
import net.slk.barks.core.data.CheckSpec.Picked;
import net.slk.barks.core.data.CheckSpec.Predicate;
import net.slk.barks.core.data.ReplySpec.PredicateRef;

/** The codec of a {@link CheckSpec}: the one kind key it has picks the codec that reads the rest. */
final class CheckCodecs {
    /**
     * The most {@code not}s a check may nest, one inside another. Each is read inside the one around it, so a deeper chain,
     * which a live entry can hold though a pack's file can't, could overflow the stack.
     */
    static final int MOST_NOTS = 64;

    private CheckCodecs() {}

    /**
     * Whether the {@code not}s of a check nest more than {@link #MOST_NOTS} deep, from this one in, counted without reading
     * them as checks: asked of the outermost first, it stops a chain before any of it is read.
     */
    private static <T> boolean nestsTooDeep(DynamicOps<T> ops, MapLike<T> check) {
        T inner = check.get("not");
        for (int depth = 1; inner != null; depth++) {
            if (depth > MOST_NOTS) {
                return true;
            }
            MapLike<T> map = ops.getMap(inner).result().orElse(null);
            inner = map == null ? null : map.get("not");
        }
        return false;
    }

    /** A strict codec of one kind: only its own keys. */
    private static <A extends CheckSpec> MapCodec<A> kind(MapCodec<A> fields, String... keys) {
        return TemplateCodecs.strict(fields, Set.of(keys));
    }

    /** An item's id, or a tag's with a {@code #} in front. */
    private static final Codec<Holding> HOLDING = Codec.STRING.comapFlatMap(text -> {
        boolean tag = text.startsWith("#");
        Identifier id = Identifier.tryParse(tag ? text.substring(1) : text);
        return id == null ? DataResult.error(() -> "an item's id, or a tag's with a # in front, not " + text)
                : DataResult.success(new Holding(id, tag));
    }, holding -> (holding.tag() ? "#" : "") + holding.itemOrTag());

    private static final MapCodec<Picked> PICKED_FIELDS = pickedFields();

    private static MapCodec<Picked> pickedFields() {
        record Where(Identifier source, boolean scene, String at, String reply) {}
        MapCodec<Where> conversation = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("conversation", Identifier.CODEC).forGetter(Where::source),
                        TemplateCodecs.required("moment", TemplateCodecs.NAME).forGetter(Where::at),
                        TemplateCodecs.required("reply", TemplateCodecs.NAME).forGetter(Where::reply))
                .apply(i, (source, at, reply) -> new Where(source, false, at, reply)));
        MapCodec<Where> scene = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("scene", Identifier.CODEC).forGetter(Where::source),
                        TemplateCodecs.required("step", TemplateCodecs.NAME).forGetter(Where::at),
                        TemplateCodecs.required("reply", TemplateCodecs.NAME).forGetter(Where::reply))
                .apply(i, (source, at, reply) -> new Where(source, true, at, reply)));
        Set<String> keys = Set.of("conversation", "moment", "scene", "step", "reply");
        MapCodec<Where> where = new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return keys.stream().map(ops::createString);
            }

            @Override
            public <T> DataResult<Where> decode(DynamicOps<T> ops, MapLike<T> input) {
                boolean isScene = input.get("scene") != null;
                if (isScene == (input.get("conversation") != null)) {
                    return TemplateCodecs.error("", "picked is {conversation, moment, reply} or {scene, step, reply}");
                }
                return (isScene ? scene : conversation).decode(ops, input);
            }

            @Override
            public <T> RecordBuilder<T> encode(Where input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                return (input.scene() ? scene : conversation).encode(input, ops, prefix);
            }
        };
        Codec<Where> object = TemplateCodecs.object(TemplateCodecs.strict(where, keys), "picked");
        return RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("picked", object).forGetter(p -> new Where(p.source(), p.scene(), p.at(), p.reply())),
                        TemplateCodecs.optional("shared", Codec.BOOL, false).forGetter(Picked::shared),
                        TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Picked::role))
                .apply(i, (w, shared, role) -> new Picked(w.source(), w.scene(), w.at(), w.reply(), shared, role)));
    }

    /** The codec's fields: the kind picks the codec, so a check names one kind. */
    static MapCodec<CheckSpec> fields() {
        Map<String, MapCodec<? extends CheckSpec>> kinds = new LinkedHashMap<>();
        kinds.put("predicate", kind(TemplateCodecs.required("predicate", PredicateRef.CODEC).xmap(Predicate::new, Predicate::predicate),
                "predicate"));
        kinds.put("condition", kind(TemplateCodecs.required("condition", Identifier.CODEC).xmap(Condition::new, Condition::condition),
                "condition"));
        kinds.put("holding", kind(TemplateCodecs.required("holding", HOLDING), "holding"));
        MapCodec<Met> met = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("met", Codec.BOOL).forGetter(Met::expected),
                        TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Met::role))
                .apply(i, Met::new));
        kinds.put("met", kind(met, "met", "role"));
        MapCodec<Finished> finished = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("finished", Identifier.CODEC).forGetter(Finished::conversation),
                        TemplateCodecs.optional("shared", Codec.BOOL, false).forGetter(Finished::shared),
                        TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Finished::role))
                .apply(i, Finished::new));
        kinds.put("finished", kind(finished, "finished", "shared", "role"));
        kinds.put("picked", kind(PICKED_FIELDS, "picked", "shared", "role"));
        MapCodec<Mark> mark = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("mark", Identifier.CODEC).forGetter(Mark::mark),
                        TemplateCodecs.optional("shared", Codec.BOOL, false).forGetter(Mark::shared),
                        TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Mark::role))
                .apply(i, Mark::new));
        kinds.put("mark", kind(mark, "mark", "shared", "role"));
        kinds.put("not", kind(TemplateCodecs.required("not", Codec.lazyInitialized(() -> CheckSpec.CODEC)).xmap(Not::new, Not::check),
                "not"));
        String named = String.join(", ", new TreeSet<>(kinds.keySet()));
        return new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return Stream.concat(kinds.keySet().stream(), Stream.of("shared", "role")).map(ops::createString);
            }

            @Override
            public <T> DataResult<CheckSpec> decode(DynamicOps<T> ops, MapLike<T> input) {
                Set<String> present = new TreeSet<>();
                kinds.keySet().stream().filter(key -> input.get(key) != null).forEach(present::add);
                if (present.size() != 1) {
                    return TemplateCodecs.error("", "a check has exactly one of " + named + (present.isEmpty() ? "" : ", not "
                            + String.join(" and ", present)));
                }
                if (present.contains("not") && nestsTooDeep(ops, input)) {
                    return TemplateCodecs.error("", "may nest at most " + MOST_NOTS + " nots, one inside another");
                }
                return kinds.get(present.iterator().next()).decode(ops, input).map(check -> check);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> RecordBuilder<T> encode(CheckSpec input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                String key = switch (input) {
                    case Predicate p -> "predicate";
                    case Condition c -> "condition";
                    case Holding h -> "holding";
                    case Met m -> "met";
                    case Finished f -> "finished";
                    case Picked p -> "picked";
                    case Mark m -> "mark";
                    case Not n -> "not";
                };
                return ((MapCodec<CheckSpec>) kinds.get(key)).encode(input, ops, prefix);
            }
        };
    }
}
