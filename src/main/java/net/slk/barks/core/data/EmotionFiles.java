package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.core.data.MoveCodecs.Part;

/**
 * The JSON of an emotion file: the eight moves, as {@link MoveCodecs} reads them, and {@code typing_speed_multiplier} and
 * {@code voice_pitch_multiplier}. All are optional; what a file leaves out keeps {@link BarkEmotion#builder} 's default.
 * Each move may be a mod's move instead, with one of Barks's own as its fallback (see {@link MoveCodecs#part}). The id is
 * the file's, so it is not in the JSON. A move that is the default, with no mod's move, is left out when encoding.
 */
public final class EmotionFiles {
    private static final Set<String> KEYS = Set.of(
            "arrival", "leaving", "text_motion", "letters", "bubble_motion", "on_typing", "emphasis", "edge",
            "typing_speed_multiplier", "voice_pitch_multiplier");

    private EmotionFiles() {}

    /**
     * Gives the codec of the emotion file with an id.
     *
     * @param id the id the emotion gets, from the file's place
     * @return a codec that fails on a key or kind it doesn't know, naming it
     */
    public static Codec<BarkEmotion> codec(Identifier id) {
        BarkEmotion base = BarkEmotion.builder(id).build();
        return MoveCodecs.strict(
                        RecordCodecBuilder.<BarkEmotion>mapCodec(i -> i.group(
                                        part(MoveCodecs.ARRIVAL, BarkEffect.Kind.ARRIVAL, base.arrival(), BarkEmotion::arrival),
                                        part(MoveCodecs.LEAVING, BarkEffect.Kind.LEAVING, base.leaving(), BarkEmotion::leaving),
                                        part(MoveCodecs.TEXT_MOTION, BarkEffect.Kind.TEXT_MOTION, base.textMotion(), BarkEmotion::textMotion),
                                        part(MoveCodecs.LETTERS, BarkEffect.Kind.LETTERS, base.letters(), BarkEmotion::letters),
                                        part(MoveCodecs.BUBBLE_MOTION, BarkEffect.Kind.BUBBLE_MOTION, base.bubbleMotion(), BarkEmotion::bubbleMotion),
                                        part(MoveCodecs.TYPING_REACTION, BarkEffect.Kind.TYPING_REACTION, base.typingReaction(),
                                                BarkEmotion::typingReaction),
                                        part(MoveCodecs.EMPHASIS, BarkEffect.Kind.EMPHASIS, base.emphasis(), BarkEmotion::emphasis),
                                        part(MoveCodecs.EDGE, BarkEffect.Kind.EDGE, base.edge(), BarkEmotion::edge),
                                        Codec.FLOAT.optionalFieldOf("typing_speed_multiplier", 1f).forGetter(BarkEmotion::typingSpeedMultiplier),
                                        Codec.FLOAT.optionalFieldOf("voice_pitch_multiplier", 1f).forGetter(BarkEmotion::voicePitchMultiplier))
                                .apply(i, (arrival, leaving, textMotion, letters, bubbleMotion, onTyping, emphasis, edge, typing, pitch) -> {
                                    BarkEmotion.Builder b = BarkEmotion.builder(id);
                                    set(b, arrival, b::arrive);
                                    set(b, leaving, b::leave);
                                    set(b, textMotion, b::textMotion);
                                    set(b, letters, b::letters);
                                    set(b, bubbleMotion, b::bubbleMotion);
                                    set(b, onTyping, b::onTyping);
                                    set(b, emphasis, b::emphasis);
                                    set(b, edge, b::edge);
                                    return b.typingSpeedMultiplier(typing).voicePitchMultiplier(pitch).build();
                                })),
                        "emotion file",
                        KEYS)
                .codec();
    }

    /**
     * The field of one part, by its key. Encoding leaves it out when the part holds its default and no mod's move.
     *
     * @param barks the codec of Barks's own moves for the part
     * @param kind  the part
     * @param unset the move a new emotion has in the part
     * @param get   gets Barks's own move for the part from an emotion
     */
    private static <M> RecordCodecBuilder<BarkEmotion, Optional<Part<M>>> part(
            Codec<M> barks, BarkEffect.Kind kind, M unset, Function<BarkEmotion, M> get) {
        return MoveCodecs.part(barks, kind, unset).optionalFieldOf(MoveCodecs.key(kind)).forGetter(emotion -> {
            M move = get.apply(emotion);
            Optional<BarkCustomMove> custom = emotion.custom(kind);
            return custom.isEmpty() && move.equals(unset) ? Optional.empty() : Optional.of(new Part<>(move, custom));
        });
    }

    /** Puts a part a file sets into the builder: Barks's own move, and the mod's move beside it if there is one. */
    private static <M> void set(BarkEmotion.Builder b, Optional<Part<M>> part, Consumer<M> move) {
        part.ifPresent(p -> {
            move.accept(p.move());
            p.custom().ifPresent(b::custom);
        });
    }
}
