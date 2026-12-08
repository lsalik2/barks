package net.slk.barks.core.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.Barks;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.DefinitionsPayload;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The data definitions. {@link #current()} is the server's loaded files: the reload listener, or a live change
 * ({@link LiveSources}), swaps the whole snapshot in one write, so a reader sees either the old definitions or the new, never
 * a mix, and needs no lock. A client keeps what its server sent apart, as {@link #received(DefinitionsPayload)} stores it,
 * so that in singleplayer, where the client and the server share this class, a world switch can't mix the two up. Lookups
 * try the received definitions first, then the loaded files, then Java registrations.
 */
public final class Definitions {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The namespace of Barks' own built-in emotions, which every client has. */
    private static final String BUILT_IN = Barks.MOD_ID;

    private static volatile BarksData current = BarksData.EMPTY;
    private static volatile PackInput packInput = PackInput.EMPTY;
    private static volatile Received received = Received.NONE;

    private Definitions() {}

    /**
     * What the last reload read from the packs, and the registries it loaded them against, kept so that a live change
     * ({@link LiveSources}) can load the files again with its own, without reading the packs, exactly as that reload loaded
     * them ({@link LiveSources#load}).
     *
     * @param files the packs' files, in pack load order, lowest first
     * @param unreadable a problem line for each file that couldn't be read
     * @param registries the registries the reload loaded the files against, as Fabric gives a reload listener them: the
     *     reload's registries, with the tags it loaded, which an inline predicate is decoded with and a predicate's id is
     *     checked against; null for {@link #EMPTY}, before Barks' data has loaded
     */
    public record PackInput(List<DataFile> files, List<String> unreadable, HolderLookup.@Nullable Provider registries) {
        /** No files, nothing unreadable, and no registries. */
        public static final PackInput EMPTY = new PackInput(List.of(), List.of(), null);

        public PackInput {
            files = List.copyOf(files);
            unreadable = List.copyOf(unreadable);
        }
    }

    /** What a client's server sent, swapped whole like the snapshot. */
    private record Received(Map<Identifier, BarkEmotion> emotions, Map<Identifier, BarkVoice> voices) {
        static final Received NONE = new Received(Map.of(), Map.of());
    }

    /**
     * Gives the current definitions.
     *
     * @return the snapshot, which never changes
     */
    public static BarksData current() {
        return current;
    }

    /**
     * Makes a snapshot the current definitions.
     *
     * @param data the new definitions
     */
    public static void set(BarksData data) {
        current = data;
    }

    /**
     * Gives what the last reload read from the packs.
     *
     * @return the pack input, which never changes; {@link PackInput#EMPTY} before the first reload, and once the server has
     *     stopped
     */
    public static PackInput packInput() {
        return packInput;
    }

    /**
     * Keeps what a reload read from the packs, replacing what was kept before.
     *
     * @param input the pack input
     */
    public static void setPackInput(PackInput input) {
        packInput = input;
    }

    /**
     * Gives what the server sent a client for an emotion id.
     *
     * @param id the emotion id
     * @return the emotion the server sent, or empty if it sent none
     */
    public static Optional<BarkEmotion> receivedEmotion(Identifier id) {
        return Optional.ofNullable(received.emotions().get(id));
    }

    /**
     * Gives what the server sent a client for a voice id.
     *
     * @param id the voice id
     * @return the voice the server sent, or empty if it sent none
     */
    public static Optional<BarkVoice> receivedVoice(Identifier id) {
        return Optional.ofNullable(received.voices().get(id));
    }

    /**
     * Keeps what the server sent, replacing what was kept before. A definition that doesn't decode is logged and skipped.
     *
     * @param payload the server's definitions
     */
    public static void received(DefinitionsPayload payload) {
        received = new Received(
                decode(payload.emotions(), "emotion", EmotionFiles::codec, BarkEmotion::id),
                decode(payload.voices(), "voice", VoiceFiles::codec, BarkVoice::id));
    }

    /** Forgets what the server sent, as when the client leaves it. */
    public static void clearReceived() {
        received = Received.NONE;
    }

    /**
     * Builds what the server sends a client on {@link BarksProtocol#CURRENT this build's protocol}, as
     * {@link #toSend(int)} does.
     *
     * @return the payload
     */
    public static DefinitionsPayload toSend() {
        return toSend(BarksProtocol.CURRENT);
    }

    /**
     * Builds what the server sends a client on a protocol: the emotions and voices its files define, every one registered
     * in Java that isn't Barks' own, and each built-in a file overrides (it is among the files'). From
     * {@link BarksProtocol#NINTH} on, each emotion is sent as it is; a client before that knows no mod's moves, so it gets
     * each emotion {@link BarkEmotion#withFallbacks() with its fallbacks} in their place. Each is encoded on its own: one
     * that fails to is logged with its id and left out, and the rest are sent, so one bad definition never stops a player
     * joining or a reload reaching them.
     *
     * @param protocol the client's protocol
     * @return the payload
     */
    public static DefinitionsPayload toSend(int protocol) {
        return toSend(protocol, EmotionFiles::codec, VoiceFiles::codec);
    }

    /**
     * Sends the definitions again after a reload, replacing what each player had: to every player on
     * {@link BarksProtocol#SEVENTH} or later, as {@link #toSend(int)} builds them for the player's protocol. The payload
     * with each emotion's fallbacks in place is built the first time a player before {@link BarksProtocol#NINTH} is found,
     * so a server whose players all read the mods' moves never builds it, nor logs an emotion that fails to encode twice.
     *
     * @param players  the players on the server
     * @param protocol the protocol of a player's client
     * @param send     sends a player a payload
     * @param <P>      the players' type
     */
    public static <P> void sendReloaded(Iterable<P> players, ToIntFunction<P> protocol,
            BiConsumer<P, DefinitionsPayload> send) {
        sendReloaded(players, protocol, send, Definitions::toSend);
    }

    /** {@link #sendReloaded(Iterable, ToIntFunction, BiConsumer)} with this build, which a test counts. */
    static <P> void sendReloaded(Iterable<P> players, ToIntFunction<P> protocol, BiConsumer<P, DefinitionsPayload> send,
            IntFunction<DefinitionsPayload> build) {
        DefinitionsPayload definitions = build.apply(BarksProtocol.CURRENT);
        DefinitionsPayload withFallbacks = null;
        for (P player : players) {
            int version = protocol.applyAsInt(player);
            if (version >= BarksProtocol.NINTH) {
                send.accept(player, definitions);
            } else if (version >= BarksProtocol.SEVENTH) {
                if (withFallbacks == null) {
                    withFallbacks = build.apply(BarksProtocol.EIGHTH);
                }
                send.accept(player, withFallbacks);
            }
        }
    }

    /** {@link #toSend(int)} with these codecs, which a test swaps for one that fails. */
    static DefinitionsPayload toSend(int protocol, Function<Identifier, Codec<BarkEmotion>> emotionCodec,
            Function<Identifier, Codec<BarkVoice>> voiceCodec) {
        BarksData data = current;
        Map<Identifier, BarkEmotion> emotions = new LinkedHashMap<>();
        BarkEmotions.all().stream().filter(e -> !e.id().getNamespace().equals(BUILT_IN)).forEach(e -> emotions.put(e.id(), e));
        emotions.putAll(data.emotions());
        if (protocol < BarksProtocol.NINTH) {
            emotions.replaceAll((id, emotion) -> emotion.withFallbacks());
        }
        Map<Identifier, BarkVoice> voices = new LinkedHashMap<>();
        BarkVoices.all().stream().filter(v -> !v.id().getNamespace().equals(BUILT_IN)).forEach(v -> voices.put(v.id(), v));
        voices.putAll(data.voices());
        return new DefinitionsPayload(
                encode(List.copyOf(emotions.values()), "emotion", emotionCodec, BarkEmotion::id),
                encode(List.copyOf(voices.values()), "voice", voiceCodec, BarkVoice::id));
    }

    /**
     * Writes emotions and voices as a payload, each as its file's JSON with an {@code id}, in id order. One that can't be
     * written is logged and left out.
     *
     * @param emotions the emotions
     * @param voices the voices
     * @return the payload
     */
    public static DefinitionsPayload payloadOf(List<BarkEmotion> emotions, List<BarkVoice> voices) {
        return new DefinitionsPayload(
                encode(emotions, "emotion", EmotionFiles::codec, BarkEmotion::id),
                encode(voices, "voice", VoiceFiles::codec, BarkVoice::id));
    }

    /** Encodes each item on its own: one that fails is logged with its id and left out, which is a bug in Barks or its codec. */
    private static <T> List<String> encode(List<T> items, String kind, Function<Identifier, Codec<T>> codec, Function<T, Identifier> idOf) {
        List<String> texts = new ArrayList<>();
        items.stream().sorted(Comparator.comparing(idOf)).forEach(item -> {
            Identifier id = idOf.apply(item);
            try {
                JsonElement json = codec.apply(id).encodeStart(JsonOps.INSTANCE, item).getOrThrow();
                JsonObject object = new JsonObject();
                object.addProperty("id", id.toString());
                json.getAsJsonObject().entrySet().forEach(entry -> object.add(entry.getKey(), entry.getValue()));
                texts.add(object.toString());
            } catch (RuntimeException e) {
                LOGGER.error("Barks can't send the {} {} to players, which is a bug, so they don't get it: {}", kind, id, e.getMessage(), e);
            }
        });
        return texts;
    }

    private static <T> Map<Identifier, T> decode(
            List<String> texts, String kind, Function<Identifier, Codec<T>> codec, Function<T, Identifier> idOf) {
        Map<Identifier, T> items = new LinkedHashMap<>();
        for (String text : texts) {
            try {
                JsonObject object = JsonParser.parseString(text).getAsJsonObject();
                Identifier id = Identifier.tryParse(object.get("id").getAsString());
                if (id == null) {
                    throw new IllegalArgumentException("not a valid id");
                }
                object.remove("id");
                DataResult<T> parsed = codec.apply(id).parse(JsonOps.INSTANCE, object);
                items.put(idOf.apply(parsed.getOrThrow()), parsed.getOrThrow());
            } catch (RuntimeException e) {
                LOGGER.warn("Skipped a {} the server sent that doesn't decode: {}", kind, e.getMessage());
            }
        }
        return items;
    }
}
