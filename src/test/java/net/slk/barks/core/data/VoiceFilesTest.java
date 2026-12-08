package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Voice files: the built-in voices round-trip, and a voice with no sound is an error naming it. */
class VoiceFilesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aVoiceRoundTrips() {
        for (BarkVoice voice : List.of(BarkVoices.BLIP, BarkVoices.DEEP, BarkVoices.BRIGHT, BarkVoices.VILLAGER)) {
            Codec<BarkVoice> codec = VoiceFiles.codec(voice.id());
            JsonElement json = codec.encodeStart(JsonOps.INSTANCE, voice).getOrThrow();
            assertEquals(voice, codec.parse(JsonOps.INSTANCE, json).getOrThrow(), voice.id() + " as " + json);
        }
    }

    @Test
    void soundIsRequired() {
        String message = VoiceFiles.codec(Identifier.fromNamespaceAndPath("test", "mute"))
                .parse(JsonOps.INSTANCE, JsonParser.parseString("{}"))
                .error()
                .orElseThrow()
                .message();
        assertTrue(message.contains("sound"), message);
    }
}
