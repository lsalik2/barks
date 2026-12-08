package net.slk.barks.client;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.timing.EffectTimings;
import org.jspecify.annotations.Nullable;

/** The hello the server sent while this client was connecting, kept for the connection. */
public final class ClientHandshake {
    private static volatile @Nullable ServerHelloPayload hello;

    private ClientHandshake() {}

    /** Keeps the server's hello. */
    public static void received(ServerHelloPayload hello) {
        ClientHandshake.hello = hello;
    }

    /** The server's hello, or empty when it sent none (a server without Barks, or one older than 0.6.0). */
    public static Optional<ServerHelloPayload> hello() {
        return Optional.ofNullable(hello);
    }

    /** The tags the server listed as its own, empty when there is no hello. */
    public static Set<String> serverTags() {
        ServerHelloPayload current = hello;
        return current == null ? Set.of() : current.tags();
    }

    /** The looks of the server's mod tags, empty when there is no hello. */
    public static Map<String, TagLook> modTags() {
        ServerHelloPayload current = hello;
        return current == null ? Map.of() : current.modTags();
    }

    /** The items the server makes large pictures of by default, empty when there is no hello. */
    public static Set<String> largeItems() {
        ServerHelloPayload current = hello;
        return current == null ? Set.of() : current.largeItems();
    }

    /**
     * The effects the server listed with their timing, so a line is timed here as the server timed it. Without a hello, or
     * with one that lists none, it finds none, and each custom move is timed by its fallback.
     */
    public static EffectTimings effectTimings() {
        ServerHelloPayload current = hello;
        if (current == null || current.effects().isEmpty()) {
            return EffectTimings.NONE;
        }
        Map<String, EffectTiming> effects = current.effects();
        return id -> Optional.ofNullable(effects.get(id.toString()));
    }

    /** Forgets the hello, when a new connection starts. */
    public static void reset() {
        hello = null;
    }
}
