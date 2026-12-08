package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.slk.barks.api.BarkVoice;

/**
 * The JSON of a voice file: {@code sound} (required), a sound event id, and {@code every_characters}, {@code volume},
 * {@code pitch} and {@code pitch_spread}. What a file leaves out keeps {@link BarkVoice#builder} 's default. The id is the
 * file's, so it is not in the JSON.
 */
public final class VoiceFiles {
    private static final Set<String> KEYS = Set.of("sound", "every_characters", "volume", "pitch", "pitch_spread");

    private VoiceFiles() {}

    /**
     * Gives the codec of the voice file with an id.
     *
     * @param id the id the voice gets, from the file's place
     * @return a codec that fails on a key it doesn't know, or a missing sound, naming it
     */
    public static Codec<BarkVoice> codec(Identifier id) {
        // The sound is made from its id, not looked up, so a voice for a sound a client lacks still loads and is silent.
        BarkVoice base = BarkVoice.builder(id, SoundEvent.createVariableRangeEvent(id)).build();
        return MoveCodecs.strict(
                        RecordCodecBuilder.<BarkVoice>mapCodec(i -> i.group(
                                        Identifier.CODEC.fieldOf("sound").forGetter(v -> v.sound().location()),
                                        Codec.INT.optionalFieldOf("every_characters", base.everyCharacters()).forGetter(BarkVoice::everyCharacters),
                                        Codec.FLOAT.optionalFieldOf("volume", base.volume()).forGetter(BarkVoice::volume),
                                        Codec.FLOAT.optionalFieldOf("pitch", base.pitch()).forGetter(BarkVoice::pitch),
                                        Codec.FLOAT.optionalFieldOf("pitch_spread", base.pitchSpread()).forGetter(BarkVoice::pitchSpread))
                                .apply(i, (sound, every, volume, pitch, spread) -> BarkVoice.builder(id, SoundEvent.createVariableRangeEvent(sound))
                                        .everyCharacters(every)
                                        .volume(volume)
                                        .pitch(pitch)
                                        .pitchSpread(spread)
                                        .build())),
                        "voice file",
                        KEYS)
                .codec();
    }
}
