package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.stream.Collectors;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.core.data.SceneTemplate.Audience;

/**
 * A conversation file, as it loads: immutable, so a conversation that is playing keeps the version it started with across a
 * reload. Its roles are filled as it starts. In JSON:
 * <ul>
 * <li>{@code start}, required: the moment it starts at, or a list of {@link StartChoice choices}, the first whose checks hold
 * being where it starts;</li>
 * <li>{@code roles}: an object of names to {@link RoleSpec roles}, filled in the order written;</li>
 * <li>{@code moments}, required: an object of names to {@link MomentSpec moments};</li>
 * <li>{@code talking_distance}: 10 blocks by default, as {@link BarkConversation#DEFAULT_TALKING_DISTANCE};</li>
 * <li>{@code search_distance}, how far from the player roles are filled: 16 blocks by default, and at most 128;</li>
 * <li>{@code range}, {@code audience}, {@code interruption} and {@code interrupt_when_hurt}, as a conversation has them;</li>
 * <li>{@code on_end}: an object from outcomes ({@code finished}, {@code interrupted}, {@code cancelled},
 * {@code speaker_gone}, {@code player_left}) to what it does when it ends that way: an {@link ActionSpec action}, or an
 * {@link EndSpec object} of an action and marks.</li>
 * </ul>
 *
 * @param start where it may start, in order: the last has no checks
 * @param roles the roles, in the order they fill
 * @param moments the moments by name, in the order written
 * @param talkingDistance how close the player must stay to the nearest speaker, in blocks
 * @param searchDistance how far from the player roles are filled, in blocks
 * @param range how far away its lines and replies can be seen, from each line's speaker
 * @param audience who sees it
 * @param interruption what an interruption does
 * @param interruptWhenHurt whether a speaker getting hurt interrupts it
 * @param onEnd what runs when it ends, by how it ended
 */
public record ConversationTemplate(
        List<StartChoice> start, List<RoleSpec.Named> roles, SequencedMap<String, MomentSpec> moments, double talkingDistance,
        double searchDistance, Optional<Double> range, Audience audience, Optional<InterruptionSpec> interruption,
        boolean interruptWhenHurt, Map<BarkOutcome, EndSpec> onEnd) {
    private static final Set<String> KEYS = Set.of("start", "roles", "moments", "talking_distance", "search_distance", "range",
            "audience", "interruption", "interrupt_when_hurt", "on_end");

    /** The codec, whose errors name the field. */
    public static final Codec<ConversationTemplate> CODEC = TemplateCodecs.readable(TemplateCodecs.object(TemplateCodecs.strict(
                    RecordCodecBuilder.mapCodec(i -> i.group(
                                    TemplateCodecs.required("start", StartChoice.LIST).forGetter(ConversationTemplate::start),
                                    TemplateCodecs.optional("roles", RoleSpec.ROLES, List.of()).forGetter(ConversationTemplate::roles),
                                    TemplateCodecs.required("moments", TemplateCodecs.map(MomentSpec.CODEC)).forGetter(ConversationTemplate::moments),
                                    TemplateCodecs.optional("talking_distance", TemplateCodecs.DISTANCE, BarkConversation.DEFAULT_TALKING_DISTANCE)
                                            .forGetter(ConversationTemplate::talkingDistance),
                                    TemplateCodecs.optional("search_distance", TemplateCodecs.SEARCH_DISTANCE, RoleSpec.DEFAULT_SEARCH_DISTANCE)
                                            .forGetter(ConversationTemplate::searchDistance),
                                    TemplateCodecs.optional("range", TemplateCodecs.DISTANCE).forGetter(ConversationTemplate::range),
                                    TemplateCodecs.optional("audience", Audience.CODEC, Audience.EVERYONE).forGetter(ConversationTemplate::audience),
                                    TemplateCodecs.optional("interruption", InterruptionSpec.CODEC).forGetter(ConversationTemplate::interruption),
                                    TemplateCodecs.optional("interrupt_when_hurt", Codec.BOOL, false).forGetter(ConversationTemplate::interruptWhenHurt),
                                    TemplateCodecs.optional("on_end", onEndCodec(), Map.of()).forGetter(ConversationTemplate::onEnd))
                            .apply(i, ConversationTemplate::new)),
                    KEYS),
            "a conversation"));

    public ConversationTemplate {
        start = List.copyOf(start);
        roles = List.copyOf(roles);
        moments = TemplateCodecs.ordered(moments);
        onEnd = Map.copyOf(onEnd);
    }

    /** The outcomes {@code on_end} names, as the file writes them. */
    private static Map<String, BarkOutcome> outcomes() {
        Map<String, BarkOutcome> outcomes = new LinkedHashMap<>();
        Arrays.stream(BarkOutcome.values()).forEach(outcome -> outcomes.put(outcome.name().toLowerCase(Locale.ROOT), outcome));
        return outcomes;
    }

    private static Codec<Map<BarkOutcome, EndSpec>> onEndCodec() {
        Map<String, BarkOutcome> outcomes = outcomes();
        return TemplateCodecs.map(EndSpec.CODEC).flatXmap(
                byName -> {
                    Map<BarkOutcome, EndSpec> byOutcome = new EnumMap<>(BarkOutcome.class);
                    for (Map.Entry<String, EndSpec> entry : byName.entrySet()) {
                        BarkOutcome outcome = outcomes.get(entry.getKey());
                        if (outcome == null) {
                            return TemplateCodecs.error(entry.getKey(), "unknown outcome; the outcomes are " + String.join(", ", outcomes.keySet()));
                        }
                        byOutcome.put(outcome, entry.getValue());
                    }
                    return DataResult.success(byOutcome);
                },
                byOutcome -> DataResult.success(TemplateCodecs.ordered(byOutcome.entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .collect(Collectors.toMap(entry -> entry.getKey().name().toLowerCase(Locale.ROOT), Map.Entry::getValue,
                                (a, b) -> a, LinkedHashMap::new)))));
    }

    /**
     * A moment a conversation may start at, and the checks that must hold for it to start there. In JSON, a moment's name,
     * which has no checks, or {@code {"moment": <name>, "checks": [...]}}. {@code start} is one name, which is one choice, or a
     * list of choices, of which the first whose checks hold is where it starts: so the last has none, which the loader checks.
     *
     * @param moment the moment
     * @param checks the checks, or none
     */
    public record StartChoice(String moment, List<CheckSpec> checks) {
        private static final Codec<StartChoice> OBJECT = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                                TemplateCodecs.required("moment", TemplateCodecs.NAME).forGetter(StartChoice::moment),
                                TemplateCodecs.optional("checks", CheckSpec.LIST, List.of()).forGetter(StartChoice::checks))
                        .apply(i, StartChoice::new)),
                Set.of("moment", "checks")), "a start choice");

        /** The codec of one choice: a name, or an object. A choice with no checks is written as its name. */
        private static final Codec<StartChoice> CODEC = new Codec<>() {
            @Override
            public <T> DataResult<Pair<StartChoice, T>> decode(DynamicOps<T> ops, T input) {
                if (ops.getStringValue(input).isSuccess()) {
                    return TemplateCodecs.NAME.decode(ops, input).map(pair -> pair.mapFirst(name -> new StartChoice(name, List.of())));
                }
                return OBJECT.decode(ops, input);
            }

            @Override
            public <T> DataResult<T> encode(StartChoice input, DynamicOps<T> ops, T prefix) {
                return input.checks().isEmpty() ? TemplateCodecs.NAME.encode(input.moment(), ops, prefix) : OBJECT.encode(input, ops, prefix);
            }
        };

        private static final Codec<List<StartChoice>> CHOICES = TemplateCodecs.list(CODEC, 1, "a list of start choices needs one");

        /** The codec of {@code start}: a moment's name, or a list of choices. One choice with no checks is written as its name. */
        static final Codec<List<StartChoice>> LIST = new Codec<>() {
            @Override
            public <T> DataResult<Pair<List<StartChoice>, T>> decode(DynamicOps<T> ops, T input) {
                if (ops.getStringValue(input).isSuccess()) {
                    return CODEC.decode(ops, input).map(pair -> pair.mapFirst(List::of));
                }
                if (ops.getStream(input).isSuccess()) {
                    return CHOICES.decode(ops, input);
                }
                return TemplateCodecs.error("", "the start is a moment's name, or a list of choices");
            }

            @Override
            public <T> DataResult<T> encode(List<StartChoice> input, DynamicOps<T> ops, T prefix) {
                return input.size() == 1 && input.getFirst().checks().isEmpty() ? CODEC.encode(input.getFirst(), ops, prefix)
                        : CHOICES.encode(input, ops, prefix);
            }
        };

        public StartChoice {
            checks = List.copyOf(checks);
        }
    }
}
