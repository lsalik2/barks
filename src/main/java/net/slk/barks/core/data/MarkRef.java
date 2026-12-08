package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * A mark a file sets or clears, in {@code set_marks} or {@code clear_marks}: a mark id, which means this NPC's memory, or
 * {@code {"mark": "<id>", "shared": true, "role": "<name>"}}.
 *
 * @param mark the mark's id
 * @param shared whether it is in the player's shared memory
 * @param role the role whose NPC's memory it is in, or empty for this NPC's
 */
public record MarkRef(Identifier mark, boolean shared, Optional<String> role) {
    private static final Codec<MarkRef> OBJECT = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                    TemplateCodecs.required("mark", Identifier.CODEC).forGetter(MarkRef::mark),
                    TemplateCodecs.optional("shared", Codec.BOOL, false).forGetter(MarkRef::shared),
                    TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(MarkRef::role))
            .apply(i, MarkRef::new)), Set.of("mark", "shared", "role")), "a mark");

    /** The codec: a mark id as a string, or an object. */
    public static final Codec<MarkRef> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<MarkRef, T>> decode(DynamicOps<T> ops, T input) {
            if (ops.getStringValue(input).isSuccess()) {
                return Identifier.CODEC.decode(ops, input).map(pair -> pair.mapFirst(id -> new MarkRef(id, false, Optional.empty())));
            }
            return OBJECT.decode(ops, input);
        }

        @Override
        public <T> DataResult<T> encode(MarkRef input, DynamicOps<T> ops, T prefix) {
            if (!input.shared() && input.role().isEmpty()) {
                return Identifier.CODEC.encode(input.mark(), ops, prefix);
            }
            return OBJECT.encode(input, ops, prefix);
        }
    };

    /** The codec of a list of marks. */
    public static final Codec<List<MarkRef>> LIST = TemplateCodecs.list(CODEC);
}
