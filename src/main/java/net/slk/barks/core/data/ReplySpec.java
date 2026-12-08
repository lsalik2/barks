package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

/**
 * A reply in a scene or conversation file. In JSON:
 * <ul>
 * <li>{@code text}, required;</li>
 * <li>{@code id}, required, so that a pick is remembered by it whatever the reply's place in the list;</li>
 * <li>{@code by_anyone}, true to let any player pick it;</li>
 * <li>{@code lines}: the lines said after it is picked, any of them a {@link TurnSpec one-of};</li>
 * <li>{@code run}: an {@link ActionSpec action}, run as it is picked;</li>
 * <li>{@code set_marks} and {@code clear_marks}: {@link MarkRef marks} set and cleared as it is picked, before its
 * {@code run}, in the memory of whoever picked it;</li>
 * <li>for a conversation's reply only: {@code go_to}, a moment, or {@code end: true}, one of which it needs;
 * {@code predicate}, a predicate's id or a predicate written inline; {@code condition}, the id of a check registered in
 * Java ({@link net.slk.barks.api.BarkConditions}); {@code checks}, a {@link CheckSpec list of checks}, which must hold too
 * for it to show; and {@code hand_off: true}, which tells what started the conversation as it is picked (see
 * {@link StartContext}). The loader refuses a scene's reply with any of these.</li>
 * </ul>
 *
 * @param id the reply's id, which a pick names
 * @param text what the player sees
 * @param byAnyone whether any player may pick it, not only the conversation's
 * @param lines the lines said after it is picked
 * @param run what runs as it is picked
 * @param goTo the moment it leads to
 * @param end whether it ends the conversation
 * @param predicate the predicate that must hold for it to show
 * @param condition the id of the Java check that must pass for it to show
 * @param checks the checks that must hold for it to show, with the predicate and the condition
 * @param setMarks the marks set as it is picked
 * @param clearMarks the marks cleared as it is picked, before those set
 * @param handOff whether picking it hands off
 */
public record ReplySpec(
        String id, Component text, boolean byAnyone, List<TurnSpec> lines, Optional<ActionSpec> run, Optional<String> goTo,
        boolean end, Optional<PredicateRef> predicate, Optional<Identifier> condition, List<CheckSpec> checks,
        List<MarkRef> setMarks, List<MarkRef> clearMarks, boolean handOff) {
    private static final Set<String> KEYS = Set.of("text", "id", "by_anyone", "lines", "run", "go_to", "end", "predicate", "condition",
            "checks", "set_marks", "clear_marks", "hand_off");

    private static final Codec<ReplySpec> CODEC = codec();

    /** The codec of a list of replies, one or more, each naming its id. */
    public static final Codec<List<ReplySpec>> LIST = TemplateCodecs.list(CODEC, 1, "replies need at least one reply");

    public ReplySpec {
        lines = List.copyOf(lines);
        checks = List.copyOf(checks);
        setMarks = List.copyOf(setMarks);
        clearMarks = List.copyOf(clearMarks);
    }

    /**
     * Whether it has a check: a predicate, a condition or checks, so that it may not show.
     *
     * @return true if it has any
     */
    public boolean checked() {
        return predicate.isPresent() || condition.isPresent() || !checks.isEmpty();
    }

    /** Gives the codec of a reply. */
    private static Codec<ReplySpec> codec() {
        return TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                                TemplateCodecs.required("id", TemplateCodecs.NAME).forGetter(ReplySpec::id),
                                TemplateCodecs.required("text", LineOptions.TextCodec.CODEC).forGetter(ReplySpec::text),
                                TemplateCodecs.optional("by_anyone", Codec.BOOL, false).forGetter(ReplySpec::byAnyone),
                                TemplateCodecs.optional("lines", TemplateCodecs.list(TurnSpec.CODEC), List.of()).forGetter(ReplySpec::lines),
                                TemplateCodecs.optional("run", ActionSpec.CODEC).forGetter(ReplySpec::run),
                                TemplateCodecs.optional("go_to", TemplateCodecs.NAME).forGetter(ReplySpec::goTo),
                                TemplateCodecs.optional("end", Codec.BOOL, false).forGetter(ReplySpec::end),
                                TemplateCodecs.optional("predicate", PredicateRef.CODEC).forGetter(ReplySpec::predicate),
                                TemplateCodecs.optional("condition", Identifier.CODEC).forGetter(ReplySpec::condition),
                                TemplateCodecs.optional("checks", CheckSpec.LIST, List.of()).forGetter(ReplySpec::checks),
                                TemplateCodecs.optional("set_marks", MarkRef.LIST, List.of()).forGetter(ReplySpec::setMarks),
                                TemplateCodecs.optional("clear_marks", MarkRef.LIST, List.of()).forGetter(ReplySpec::clearMarks),
                                TemplateCodecs.optional("hand_off", Codec.BOOL, false).forGetter(ReplySpec::handOff))
                        .apply(i, ReplySpec::new)),
                KEYS), "a reply");
    }

    /** The predicate a reply names: by its id, or written inline, as Minecraft's predicate JSON. */
    public sealed interface PredicateRef {
        /**
         * The codec: an id as a string, or an inline predicate as an object, which Minecraft's predicate codec decodes as the
         * file loads. Read with the server's registries, the ops a reload reads files with, it may name any registry's entries.
         */
        Codec<PredicateRef> CODEC = codec();

        /**
         * A predicate held by a data pack, by its id: looked up each time the reply's checks run, so a reload that removes it
         * is seen at once.
         *
         * @param id the predicate's id
         */
        record ById(Identifier id) implements PredicateRef {}

        /**
         * A predicate written in the file, as Minecraft's JSON writes one, decoded as the file loaded.
         *
         * @param condition the predicate
         */
        record Inline(LootItemCondition condition) implements PredicateRef {}

        private static Codec<PredicateRef> codec() {
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<PredicateRef, T>> decode(DynamicOps<T> ops, T input) {
                    if (ops.getStringValue(input).isSuccess()) {
                        return Identifier.CODEC.decode(ops, input).map(pair -> pair.mapFirst(ById::new));
                    }
                    if (ops.getMap(input).isError()) {
                        return TemplateCodecs.error("", "a predicate is an id, or a predicate written as an object");
                    }
                    return LootItemCondition.DIRECT_CODEC.decode(ops, input).map(pair -> pair.mapFirst(Inline::new));
                }

                @Override
                public <T> DataResult<T> encode(PredicateRef input, DynamicOps<T> ops, T prefix) {
                    return switch (input) {
                        case ById byId -> Identifier.CODEC.encode(byId.id(), ops, prefix);
                        case Inline inline -> LootItemCondition.DIRECT_CODEC.encode(inline.condition(), ops, prefix);
                    };
                }
            };
        }
    }
}
