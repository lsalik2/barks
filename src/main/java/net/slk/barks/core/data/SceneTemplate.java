package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * A scene file, as it loads: immutable, so a scene that is playing keeps the version it started with across a reload. Its
 * roles are filled as it starts. In JSON:
 * <ul>
 * <li>{@code roles}: an object of names to {@link RoleSpec roles}, filled in the order written;</li>
 * <li>{@code steps}, required: each a {@link TurnSpec line or a one-of}, without checks, or a waiting step
 * {@code {"wait": name, "timeout": ticks, "replies": [...], "replies_under": role}}, which needs a timeout if it has no
 * replies; its {@link ReplySpec replies} may set and clear marks, but have no checks and no hand-off;</li>
 * <li>{@code search_distance}, how far from the player or place roles are filled: 16 blocks by default, and at most 128;</li>
 * <li>{@code range}, {@code audience}, {@code interruption} and {@code interrupt_when_hurt}, as a scene has them.</li>
 * </ul>
 *
 * @param roles the roles, in the order they fill
 * @param steps the steps, in order
 * @param searchDistance how far from the player or place roles are filled, in blocks
 * @param range how far away its lines can be seen, from each line's speaker
 * @param audience who sees it
 * @param interruption what an interruption does
 * @param interruptWhenHurt whether a speaker getting hurt interrupts it
 */
public record SceneTemplate(
        List<RoleSpec.Named> roles, List<Step> steps, double searchDistance, Optional<Double> range, Audience audience,
        Optional<InterruptionSpec> interruption, boolean interruptWhenHurt) {
    private static final Set<String> KEYS = Set.of(
            "roles", "steps", "search_distance", "range", "audience", "interruption", "interrupt_when_hurt");

    /** The codec, whose errors name the field. */
    public static final Codec<SceneTemplate> CODEC = TemplateCodecs.readable(TemplateCodecs.object(TemplateCodecs.strict(
                    RecordCodecBuilder.mapCodec(i -> i.group(
                                    TemplateCodecs.optional("roles", RoleSpec.ROLES, List.of()).forGetter(SceneTemplate::roles),
                                    TemplateCodecs.required("steps", TemplateCodecs.list(Step.CODEC)).forGetter(SceneTemplate::steps),
                                    TemplateCodecs.optional("search_distance", TemplateCodecs.SEARCH_DISTANCE, RoleSpec.DEFAULT_SEARCH_DISTANCE)
                                            .forGetter(SceneTemplate::searchDistance),
                                    TemplateCodecs.optional("range", TemplateCodecs.DISTANCE).forGetter(SceneTemplate::range),
                                    TemplateCodecs.optional("audience", Audience.CODEC, Audience.EVERYONE).forGetter(SceneTemplate::audience),
                                    TemplateCodecs.optional("interruption", InterruptionSpec.CODEC).forGetter(SceneTemplate::interruption),
                                    TemplateCodecs.optional("interrupt_when_hurt", Codec.BOOL, false).forGetter(SceneTemplate::interruptWhenHurt))
                            .apply(i, SceneTemplate::new)),
                    KEYS),
            "a scene"));

    public SceneTemplate {
        roles = List.copyOf(roles);
        steps = List.copyOf(steps);
    }

    /** Who sees a scene or a conversation from a file. */
    public enum Audience {
        /** Everyone in range: the default. */
        EVERYONE,
        /** Only the player it is for. */
        PLAYER;

        /** The codec: the name in lower case. */
        public static final Codec<Audience> CODEC = Codec.STRING.comapFlatMap(
                name -> {
                    for (Audience audience : values()) {
                        if (audience.name().toLowerCase(Locale.ROOT).equals(name)) {
                            return DataResult.success(audience);
                        }
                    }
                    return DataResult.error(() -> "unknown audience '" + name + "'; it is everyone or player");
                },
                audience -> audience.name().toLowerCase(Locale.ROOT));
    }

    /** A step of a scene file: a line, or a waiting step, which has the key {@code wait}. */
    public sealed interface Step {
        /** The codec. */
        Codec<Step> CODEC = codec();

        /**
         * A line, or a one-of.
         *
         * @param turn the line or one-of
         */
        record Line(TurnSpec turn) implements Step {}

        /**
         * A waiting step.
         *
         * @param name the step's name, unique in the scene
         * @param timeout how long it waits before the scene carries on, in ticks; a step with no replies needs one
         * @param replies the replies it offers, or none
         * @param repliesUnder the role the replies hang under, if not the last line's
         */
        record Wait(String name, OptionalInt timeout, List<ReplySpec> replies, Optional<String> repliesUnder) implements Step {
            public Wait {
                replies = List.copyOf(replies);
            }
        }

        private static Codec<Step> codec() {
            Codec<Wait> wait = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                                    TemplateCodecs.required("wait", TemplateCodecs.NAME).forGetter(Wait::name),
                                    TemplateCodecs.optional("timeout", TemplateCodecs.atLeast(1)).forGetter(w -> boxed(w.timeout())),
                                    TemplateCodecs.optional("replies", ReplySpec.LIST, List.of()).forGetter(Wait::replies),
                                    TemplateCodecs.optional("replies_under", TemplateCodecs.NAME).forGetter(Wait::repliesUnder))
                            .apply(i, (name, timeout, replies, under) ->
                                    new Wait(name, timeout.map(OptionalInt::of).orElse(OptionalInt.empty()), replies, under))),
                    Set.of("wait", "timeout", "replies", "replies_under")), "a waiting step");
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<Step, T>> decode(DynamicOps<T> ops, T input) {
                    Optional<MapLike<T>> map = ops.getMap(input).result();
                    if (map.isEmpty()) {
                        return TemplateCodecs.error("", "a step is a line, or a waiting step {\"wait\": name, ...}");
                    }
                    if (map.get().get("wait") != null) {
                        return wait.decode(ops, input).map(pair -> pair.mapFirst(step -> step));
                    }
                    return TurnSpec.CODEC.decode(ops, input).map(pair -> pair.mapFirst(Line::new));
                }

                @Override
                public <T> DataResult<T> encode(Step input, DynamicOps<T> ops, T prefix) {
                    return switch (input) {
                        case Line line -> TurnSpec.CODEC.encode(line.turn(), ops, prefix);
                        case Wait w -> wait.encode(w, ops, prefix);
                    };
                }
            };
        }

        private static Optional<Integer> boxed(OptionalInt value) {
            return value.isPresent() ? Optional.of(value.getAsInt()) : Optional.empty();
        }
    }
}
