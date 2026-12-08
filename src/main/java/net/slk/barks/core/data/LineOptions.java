package net.slk.barks.core.data;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkShape;

/**
 * The options of a line that files can set, shared by line settings and by a line in a scene or a conversation. Each is
 * optional: {@code emotion} and {@code voice} (ids), {@code shape}, {@code tint}, {@code typing_speed} (characters per
 * second), {@code duration} and {@code thinking} (ticks), {@code chat} (also in chat), {@code speaker_name} (a text) and
 * {@code skin} (an id).
 * The codec reads these keys and leaves other keys alone, as a line has more of its own; {@link #KEYS} lists them.
 *
 * @param emotion the emotion's id
 * @param voice the voice's id
 * @param shape the bubble's shape
 * @param tint the tint as {@code 0xRRGGBB}
 * @param typingSpeed characters per second
 * @param duration the hold in ticks
 * @param thinking the thinking pause in ticks
 * @param chat whether the line also goes to chat
 * @param speakerName the name to show for the speaker
 * @param skin the skin's id
 */
public record LineOptions(
        Optional<Identifier> emotion, Optional<Identifier> voice, Optional<BarkShape> shape, Optional<Integer> tint,
        Optional<Double> typingSpeed, Optional<Integer> duration, Optional<Integer> thinking, Optional<Boolean> chat,
        Optional<Component> speakerName, Optional<Identifier> skin) {
    /** The keys the codec reads. */
    public static final Set<String> KEYS = Set.of(
            "emotion", "voice", "shape", "tint", "typing_speed", "duration", "thinking", "chat", "speaker_name", "skin");

    /** The codec: the ten options as keys of the map it is in. */
    public static final MapCodec<LineOptions> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                    Identifier.CODEC.optionalFieldOf("emotion").forGetter(LineOptions::emotion),
                    Identifier.CODEC.optionalFieldOf("voice").forGetter(LineOptions::voice),
                    shapeCodec().optionalFieldOf("shape").forGetter(LineOptions::shape),
                    tintCodec().optionalFieldOf("tint").forGetter(LineOptions::tint),
                    positive().optionalFieldOf("typing_speed").forGetter(LineOptions::typingSpeed),
                    ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("duration").forGetter(LineOptions::duration),
                    ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("thinking").forGetter(LineOptions::thinking),
                    Codec.BOOL.optionalFieldOf("chat").forGetter(LineOptions::chat),
                    TextCodec.CODEC.optionalFieldOf("speaker_name").forGetter(LineOptions::speakerName),
                    Identifier.CODEC.optionalFieldOf("skin").forGetter(LineOptions::skin))
            .apply(i, LineOptions::new));

    /**
     * Sets the options this has on a bark; the others stay as the builder has them.
     *
     * @param builder the bark to change
     */
    public void applyTo(Bark.Builder builder) {
        emotion.ifPresent(builder::emotion);
        voice.ifPresent(builder::voice);
        shape.ifPresent(builder::shape);
        tint.ifPresent(builder::tint);
        typingSpeed.ifPresent(builder::typingSpeed);
        duration.ifPresent(builder::duration);
        thinking.ifPresent(builder::thinking);
        chat.ifPresent(builder::alsoInChat);
        speakerName.ifPresent(builder::speakerName);
        skin.ifPresent(builder::skin);
    }

    private static Codec<BarkShape> shapeCodec() {
        return Codec.STRING.comapFlatMap(
                name -> {
                    for (BarkShape shape : BarkShape.values()) {
                        if (shape.name().toLowerCase(Locale.ROOT).equals(name)) {
                            return DataResult.success(shape);
                        }
                    }
                    return DataResult.error(() -> "Unknown shape '" + name + "'; the shapes are speech, thought, shout, whisper");
                },
                shape -> shape.name().toLowerCase(Locale.ROOT));
    }

    /** A tint is {@code "#RRGGBB"} or an int; it is written as the hex string. */
    private static Codec<Integer> tintCodec() {
        Codec<Integer> hex = Codec.STRING.comapFlatMap(
                text -> {
                    if (!text.matches("#[0-9a-fA-F]{6}")) {
                        return DataResult.error(() -> "A tint is \"#RRGGBB\" or a number, not '" + text + "'");
                    }
                    return DataResult.success(Integer.parseInt(text.substring(1), 16));
                },
                rgb -> String.format("#%06X", rgb & 0xFFFFFF));
        return Codec.either(hex, Codec.INT).xmap(either -> either.map(rgb -> rgb, rgb -> rgb & 0xFFFFFF), rgb -> Either.left(rgb));
    }

    private static Codec<Double> positive() {
        return Codec.DOUBLE.validate(speed -> speed > 0 && !Double.isInfinite(speed)
                ? DataResult.success(speed)
                : DataResult.error(() -> "typing_speed must be positive: " + speed));
    }

    /**
     * The codec of a text: a JSON string is literal text, in which Barks's tags stay as written, and anything else is a
     * text component as Minecraft's JSON writes it, like {@code {"translate": "a.b"}}.
     */
    public static final class TextCodec {
        /** The codec; Minecraft's own writes a literal with no style and no siblings as a string. */
        public static final Codec<Component> CODEC = ComponentSerialization.CODEC;

        private TextCodec() {}
    }
}
