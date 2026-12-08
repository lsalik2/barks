package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.core.timing.BarkTiming;

/**
 * What an interruption does to a scene or conversation file, as {@link BarkInterruption} says. In JSON:
 * <ul>
 * <li>{@code line}, what the line being said does: {@code keep_going}, {@code pause}, {@code {"pause": ticks}} or
 * {@code cut_off}; {@code pause} by default;</li>
 * <li>{@code say}: a line said then, whose {@code role} is optional;</li>
 * <li>{@code then}: {@code end} or {@code carry_on}, the default.</li>
 * </ul>
 *
 * @param line what the line being said does, as an interruption with no reaction that carries on
 * @param say the line said then
 * @param ends whether the scene or conversation ends then
 */
public record InterruptionSpec(BarkInterruption line, Optional<Say> say, boolean ends) {
    /** The codec. */
    public static final Codec<InterruptionSpec> CODEC = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                            TemplateCodecs.optional("line", lineCodec(), BarkInterruption.pause()).forGetter(InterruptionSpec::line),
                            TemplateCodecs.optional("say", Say.CODEC).forGetter(InterruptionSpec::say),
                            TemplateCodecs.optional("then", thenCodec(), false).forGetter(InterruptionSpec::ends))
                    .apply(i, InterruptionSpec::new)),
            Set.of("line", "say", "then")), "an interruption");

    /**
     * The line said when the interruption comes: a line whose role is optional, with no pause or reaction, as it comes by
     * itself.
     *
     * @param role the role that says it; without one, the speaker Barks picks, as
     *     {@link BarkInterruption#thenSay(net.slk.barks.api.Bark)} says
     * @param text the line's text
     * @param options the line's options
     */
    public record Say(Optional<String> role, Component text, LineOptions options) {
        /** The codec: {@code role}, optional, {@code text}, required, and any line option. */
        public static final Codec<Say> CODEC = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                                TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Say::role),
                                TemplateCodecs.required("text", LineOptions.TextCodec.CODEC).forGetter(Say::text),
                                LineOptions.CODEC.forGetter(Say::options))
                        .apply(i, Say::new)),
                keys()), "an interruption's line");

        private static Set<String> keys() {
            Set<String> keys = new HashSet<>(LineOptions.KEYS);
            keys.addAll(Set.of("role", "text"));
            return Set.copyOf(keys);
        }
    }

    private static Codec<Boolean> thenCodec() {
        return Codec.STRING.comapFlatMap(
                then -> switch (then) {
                    case "end" -> DataResult.success(true);
                    case "carry_on" -> DataResult.success(false);
                    default -> DataResult.error(() -> "unknown then '" + then + "'; it is end or carry_on");
                },
                ends -> ends ? "end" : "carry_on");
    }

    /** The line: a name, or {@code {"pause": ticks}}. */
    private static Codec<BarkInterruption> lineCodec() {
        String lines = "the lines are keep_going, pause, {\"pause\": ticks} and cut_off";
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<BarkInterruption, T>> decode(DynamicOps<T> ops, T input) {
                Optional<String> name = ops.getStringValue(input).result();
                if (name.isPresent()) {
                    return switch (name.get()) {
                        case "keep_going" -> DataResult.success(Pair.of(BarkInterruption.keepGoing(), ops.empty()));
                        case "pause" -> DataResult.success(Pair.of(BarkInterruption.pause(), ops.empty()));
                        case "cut_off" -> DataResult.success(Pair.of(BarkInterruption.cutOff(), ops.empty()));
                        default -> TemplateCodecs.error("", "unknown line '" + name.get() + "'; " + lines);
                    };
                }
                Optional<MapLike<T>> map = ops.getMap(input).result();
                T ticks = map.map(m -> m.get("pause")).orElse(null);
                if (ticks == null || map.get().entries().count() != 1) {
                    return TemplateCodecs.error("", lines);
                }
                return TemplateCodecs.at("pause", TemplateCodecs.atLeast(1).parse(ops, ticks))
                        .map(pause -> Pair.of(BarkInterruption.pause(pause), ops.empty()));
            }

            @Override
            public <T> DataResult<T> encode(BarkInterruption input, DynamicOps<T> ops, T prefix) {
                if (input.keepsGoing()) {
                    return ops.mergeToPrimitive(prefix, ops.createString("keep_going"));
                }
                if (input.cutsOff()) {
                    return ops.mergeToPrimitive(prefix, ops.createString("cut_off"));
                }
                int pause = input.pauseTicks().orElseThrow();
                if (pause == BarkTiming.PAUSE_TICKS) {
                    return ops.mergeToPrimitive(prefix, ops.createString("pause"));
                }
                return ops.mapBuilder().add("pause", ops.createInt(pause)).build(prefix);
            }
        };
    }
}
