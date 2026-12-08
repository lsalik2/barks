package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What a conversation file does as it ends one way, an {@code on_end} value: the marks it sets and clears, then its
 * {@link ActionSpec action}, run as the player. In JSON it is an action, as in 0.12, or an object
 * {@code {"run": <action>, "set_marks": [...], "clear_marks": [...]}}, each key optional; the marks are {@link MarkRef}s.
 *
 * @param run the commands run, if any
 * @param setMarks the marks set
 * @param clearMarks the marks cleared, before those set
 */
public record EndSpec(Optional<ActionSpec> run, List<MarkRef> setMarks, List<MarkRef> clearMarks) {
    private static final Codec<EndSpec> OBJECT = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                            TemplateCodecs.optional("run", ActionSpec.CODEC).forGetter(EndSpec::run),
                            TemplateCodecs.optional("set_marks", MarkRef.LIST, List.of()).forGetter(EndSpec::setMarks),
                            TemplateCodecs.optional("clear_marks", MarkRef.LIST, List.of()).forGetter(EndSpec::clearMarks))
                    .apply(i, EndSpec::new)),
            Set.of("run", "set_marks", "clear_marks")), "an ending");

    /** The codec: an action, or an object. An ending with only an action is written as the action. */
    public static final Codec<EndSpec> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<EndSpec, T>> decode(DynamicOps<T> ops, T input) {
            if (ops.getMap(input).isSuccess()) {
                return OBJECT.decode(ops, input);
            }
            return ActionSpec.CODEC.decode(ops, input).map(pair -> pair.mapFirst(EndSpec::of));
        }

        @Override
        public <T> DataResult<T> encode(EndSpec input, DynamicOps<T> ops, T prefix) {
            if (input.run().isPresent() && input.setMarks().isEmpty() && input.clearMarks().isEmpty()) {
                return ActionSpec.CODEC.encode(input.run().get(), ops, prefix);
            }
            return OBJECT.encode(input, ops, prefix);
        }
    };

    public EndSpec {
        setMarks = List.copyOf(setMarks);
        clearMarks = List.copyOf(clearMarks);
    }

    /**
     * An ending that only runs an action, as a 0.12 file writes one.
     *
     * @param run the action
     * @return the ending
     */
    static EndSpec of(ActionSpec run) {
        return new EndSpec(Optional.of(run), List.of(), List.of());
    }
}
