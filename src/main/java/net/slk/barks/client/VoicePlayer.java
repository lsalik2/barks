package net.slk.barks.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkVoice;
import org.jspecify.annotations.Nullable;

/** Plays a line's voice blips as it types. */
public final class VoicePlayer {
    private VoicePlayer() {}

    /**
     * Plays one blip if the glyphs revealed since the last call include one whose index is a multiple of the voice's
     * {@code everyCharacters}: the first glyph blips, then every {@code everyCharacters}-th after it. Several such glyphs
     * revealed at once still make one blip. Nothing plays for a line without a voice, or while the client has no level.
     *
     * <p>Every blip plays in the Voice sound category. A blip with a position plays there, in the level, as the speaker's
     * voice: at an entity's eyes, a point, or above a block. One with no position, a screen spot's, plays at the listener,
     * the same from every side and at every distance, as if in the player's head.
     *
     * @param bubble             the bubble, whose {@code revealedSoFar} holds the count before this call
     * @param at                 where the blip plays, or null for one with no position
     * @param newlyRevealedTotal how many glyphs are revealed now
     */
    public static void onReveal(ClientBubble bubble, @Nullable Vec3 at, int newlyRevealedTotal) {
        if (bubble.voice().isEmpty()) {
            return;
        }
        BarkVoice voice = bubble.voice().get();
        int before = Math.max(0, bubble.revealedSoFar().get());
        int every = voice.everyCharacters();
        // The glyphs revealed now have indices before..newlyRevealedTotal-1: does that range hold a multiple of every?
        if (newlyRevealedTotal <= before || Math.floorDiv(newlyRevealedTotal - 1, every) == Math.floorDiv(before - 1, every)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            return;
        }
        RandomSource random = level.getRandom();
        float pitch = voice.pitch() * bubble.emotion().voicePitchMultiplier()
                * (1 + (random.nextFloat() * 2 - 1) * voice.pitchSpread());
        if (at == null) {
            // As a UI sound is placed, relative to the listener and not faded by distance, but in the Voice category, so the
            // player's voice volume sets it as it does every other speaker's.
            minecraft.getSoundManager().play(new SimpleSoundInstance(voice.sound().location(), SoundSource.VOICE,
                    voice.volume(), pitch, SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                    0, 0, 0, true));
        } else {
            level.playLocalSound(at.x, at.y, at.z, voice.sound(), SoundSource.VOICE, voice.volume(), pitch, false);
        }
    }
}
