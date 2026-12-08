package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * A line of a trigger file that plays {@code lines}: a text, any {@link LineOptions line option}, and the {@link CheckSpec
 * checks} that must hold for it to be picked. In JSON, {@code text} is required and the rest is optional.
 *
 * @param text the line's text
 * @param options the line's options
 * @param checks the checks that must hold for it to be one of those picked from, or none
 */
public record TriggerLine(Component text, LineOptions options, List<CheckSpec> checks) {
    private static final Set<String> KEYS = keys();

    /** The codec. */
    public static final Codec<TriggerLine> CODEC = TemplateCodecs.object(TemplateCodecs.strict(
                    RecordCodecBuilder.mapCodec(i -> i.group(
                                    TemplateCodecs.required("text", LineOptions.TextCodec.CODEC).forGetter(TriggerLine::text),
                                    LineOptions.CODEC.forGetter(TriggerLine::options),
                                    TemplateCodecs.optional("checks", CheckSpec.LIST, List.of()).forGetter(TriggerLine::checks))
                            .apply(i, TriggerLine::new)),
                    KEYS),
            "a line");

    public TriggerLine {
        checks = List.copyOf(checks);
    }

    private static Set<String> keys() {
        Set<String> keys = new HashSet<>(LineOptions.KEYS);
        keys.addAll(Set.of("text", "checks"));
        return Set.copyOf(keys);
    }
}
