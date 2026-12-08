package net.slk.barks.api;

import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * The sound a speaker makes while a line is typed. A voice is immutable: build one with
 * {@link #builder(Identifier, SoundEvent)} and register it with {@link BarkVoices#register(BarkVoice)}.
 */
public final class BarkVoice {
    private final Identifier id;
    private final SoundEvent sound;
    private final float volume;
    private final float pitch;
    private final float pitchSpread;
    private final int everyCharacters;

    private BarkVoice(Builder b) {
        this.id = b.id;
        this.sound = b.sound;
        this.volume = b.volume;
        this.pitch = b.pitch;
        this.pitchSpread = b.pitchSpread;
        this.everyCharacters = b.everyCharacters;
    }

    /**
     * Starts building a voice. Unset options are a volume of 0.6, a pitch of 1, a pitch spread of 0.08 and a blip every
     * 2 characters.
     *
     * @param id    the voice's unique id
     * @param sound the sound played for each blip
     * @return a new builder
     * @throws NullPointerException if {@code id} or {@code sound} is null
     */
    public static Builder builder(Identifier id, SoundEvent sound) {
        return new Builder(Objects.requireNonNull(id, "id"), Objects.requireNonNull(sound, "sound"));
    }

    /**
     * Gives the voice's id.
     *
     * @return the voice's unique id
     */
    public Identifier id() {
        return id;
    }

    /**
     * Gives the blip sound.
     *
     * @return the sound played for each blip
     */
    public SoundEvent sound() {
        return sound;
    }

    /**
     * Gives the blip volume.
     *
     * @return the volume
     */
    public float volume() {
        return volume;
    }

    /**
     * Gives the base pitch.
     *
     * @return the pitch
     */
    public float pitch() {
        return pitch;
    }

    /**
     * Gives the random pitch change.
     *
     * @return the largest change, up or down, per blip
     */
    public float pitchSpread() {
        return pitchSpread;
    }

    /**
     * Gives the blip spacing.
     *
     * @return how many typed characters pass between blips
     */
    public int everyCharacters() {
        return everyCharacters;
    }

    /**
     * Compares this voice with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a voice with every field equal, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkVoice v
                && id.equals(v.id)
                && sound.equals(v.sound)
                && Float.compare(volume, v.volume) == 0
                && Float.compare(pitch, v.pitch) == 0
                && Float.compare(pitchSpread, v.pitchSpread) == 0
                && everyCharacters == v.everyCharacters;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of every field
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, sound, volume, pitch, pitchSpread, everyCharacters);
    }

    /**
     * Describes this voice for logs: every field, by name.
     *
     * @return a string such as {@code BarkVoice[id=..., sound=..., ...]}
     */
    @Override
    public String toString() {
        return "BarkVoice[id=" + id + ", sound=" + sound + ", volume=" + volume + ", pitch=" + pitch
                + ", pitchSpread=" + pitchSpread + ", everyCharacters=" + everyCharacters + "]";
    }

    /** Builds a {@link BarkVoice}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private final Identifier id;
        private final SoundEvent sound;
        private float volume = 0.6f;
        private float pitch = 1f;
        private float pitchSpread = 0.08f;
        private int everyCharacters = 2;

        private Builder(Identifier id, SoundEvent sound) {
            this.id = id;
            this.sound = sound;
        }

        /**
         * Sets the blip volume.
         *
         * @param volume the volume
         * @return this builder
         * @throws IllegalArgumentException if {@code volume} is not positive
         */
        public Builder volume(float volume) {
            if (!(volume > 0f)) {
                throw new IllegalArgumentException("volume must be positive: " + volume);
            }
            this.volume = volume;
            return this;
        }

        /**
         * Sets the base pitch.
         *
         * @param pitch the pitch
         * @return this builder
         * @throws IllegalArgumentException if {@code pitch} is not positive
         */
        public Builder pitch(float pitch) {
            if (!(pitch > 0f)) {
                throw new IllegalArgumentException("pitch must be positive: " + pitch);
            }
            this.pitch = pitch;
            return this;
        }

        /**
         * Sets the random pitch change.
         *
         * @param pitchSpread the largest change, up or down, per blip; 0 gives every blip the same pitch
         * @return this builder
         * @throws IllegalArgumentException if {@code pitchSpread} is negative
         */
        public Builder pitchSpread(float pitchSpread) {
            if (!(pitchSpread >= 0f)) {
                throw new IllegalArgumentException("pitchSpread must not be negative: " + pitchSpread);
            }
            this.pitchSpread = pitchSpread;
            return this;
        }

        /**
         * Sets the blip spacing.
         *
         * @param everyCharacters how many typed characters pass between blips
         * @return this builder
         * @throws IllegalArgumentException if {@code everyCharacters} is below 1
         */
        public Builder everyCharacters(int everyCharacters) {
            if (everyCharacters < 1) {
                throw new IllegalArgumentException("everyCharacters must be at least 1: " + everyCharacters);
            }
            this.everyCharacters = everyCharacters;
            return this;
        }

        /**
         * Builds the voice.
         *
         * @return a new voice
         */
        public BarkVoice build() {
            return new BarkVoice(this);
        }
    }
}
