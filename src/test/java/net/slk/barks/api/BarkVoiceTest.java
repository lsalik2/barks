package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.junit.jupiter.api.Test;

class BarkVoiceTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    private static SoundEvent grunt() {
        return SoundEvent.createVariableRangeEvent(id("test", "grunt"));
    }

    @Test
    void unsetOptionsMatchTheBuiltIns() {
        SoundEvent sound = grunt();
        BarkVoice voice = BarkVoice.builder(id("test", "plain"), sound).build();
        assertEquals(id("test", "plain"), voice.id());
        assertEquals(sound, voice.sound());
        assertEquals(0.6f, voice.volume());
        assertEquals(1f, voice.pitch());
        assertEquals(0.08f, voice.pitchSpread());
        assertEquals(2, voice.everyCharacters());
    }

    @Test
    void setOptionsAreKept() {
        BarkVoice voice = BarkVoice.builder(id("test", "grunt"), grunt())
                .volume(0.5f)
                .pitch(0.8f)
                .pitchSpread(0.1f)
                .everyCharacters(3)
                .build();
        assertEquals(0.5f, voice.volume());
        assertEquals(0.8f, voice.pitch());
        assertEquals(0.1f, voice.pitchSpread());
        assertEquals(3, voice.everyCharacters());
    }

    @Test
    void badValuesAreRefused() {
        BarkVoice.Builder builder = BarkVoice.builder(id("test", "bad"), grunt());
        assertThrows(IllegalArgumentException.class, () -> builder.volume(0f));
        assertThrows(IllegalArgumentException.class, () -> builder.pitch(0f));
        assertThrows(IllegalArgumentException.class, () -> builder.pitchSpread(-0.1f));
        assertThrows(IllegalArgumentException.class, () -> builder.pitchSpread(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> builder.everyCharacters(0));
    }

    @Test
    void nullsAreRefused() {
        SoundEvent sound = grunt();
        assertThrows(NullPointerException.class, () -> BarkVoice.builder(null, sound));
        assertThrows(NullPointerException.class, () -> BarkVoice.builder(id("test", "null"), null));
    }

    @Test
    void equalValuesAreEqual() {
        SoundEvent sound = grunt();
        BarkVoice a = BarkVoice.builder(id("test", "v"), sound).pitch(0.8f).build();
        BarkVoice b = BarkVoice.builder(id("test", "v"), sound).pitch(0.8f).build();
        BarkVoice c = BarkVoice.builder(id("test", "v"), sound).pitch(0.9f).build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }
}
