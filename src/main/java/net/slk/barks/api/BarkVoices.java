package net.slk.barks.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.slk.barks.core.data.Definitions;

/**
 * The voice registry and Barks' built-in voices, which use only vanilla sounds.
 *
 * <p>Loading this class needs Minecraft's registries to be bootstrapped.
 */
public final class BarkVoices {
    private static final Map<Identifier, BarkVoice> REGISTRY = new ConcurrentHashMap<>();

    /** A short hat tick every 2 characters. */
    public static final BarkVoice BLIP = builtIn("blip", SoundEvents.NOTE_BLOCK_HAT.value(), 2);
    /** A low bass note every 2 characters. */
    public static final BarkVoice DEEP = builtIn("deep", SoundEvents.NOTE_BLOCK_BASS.value(), 2);
    /** A chime every 3 characters. */
    public static final BarkVoice BRIGHT = builtIn("bright", SoundEvents.NOTE_BLOCK_CHIME.value(), 3);
    /** A villager mumble every 12 characters. */
    public static final BarkVoice VILLAGER = builtIn("villager", SoundEvents.VILLAGER_AMBIENT, 12);

    private BarkVoices() {}

    private static BarkVoice builtIn(String path, SoundEvent sound, int everyCharacters) {
        return register(BarkVoice.builder(Identifier.fromNamespaceAndPath(Barks.MOD_ID, path), sound)
                .everyCharacters(everyCharacters)
                .build());
    }

    /**
     * Registers a voice so barks can refer to it by id.
     *
     * @param voice the voice to add
     * @return {@code voice}, for assigning to a constant
     * @throws IllegalArgumentException if a voice with the same id is already registered
     */
    public static BarkVoice register(BarkVoice voice) {
        if (REGISTRY.putIfAbsent(voice.id(), voice) != null) {
            throw new IllegalArgumentException("Bark voice already registered: " + voice.id());
        }
        return voice;
    }

    /**
     * Looks up a voice. The current definitions answer first: on a client they are what the server sent, and on a server
     * the voices of the loaded data files. Voices registered in Java answer when no file defines the id, so a data
     * pack can replace a registered voice. Registering a voice on the server alone is enough: the server sends each client
     * every voice it has that isn't one of Barks' built-ins, registered in Java or defined by a file, and a built-in too
     * when a file overrides it.
     *
     * @param id the voice id
     * @return the voice, or empty if none is defined or registered under {@code id}
     */
    public static Optional<BarkVoice> get(Identifier id) {
        Optional<BarkVoice> sent = Definitions.receivedVoice(id);
        if (sent.isPresent()) {
            return sent;
        }
        BarkVoice defined = Definitions.current().voices().get(id);
        return defined != null ? Optional.of(defined) : Optional.ofNullable(REGISTRY.get(id));
    }

    /**
     * Returns every voice registered in Java, Barks' own included. Voices that data files define are not in it.
     *
     * @return a snapshot of the registered voices
     */
    public static Collection<BarkVoice> all() {
        return Set.copyOf(REGISTRY.values());
    }
}
