package net.slk.barks.api;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.network.BarksProtocol;
import org.jspecify.annotations.Nullable;

/**
 * The registry of mods' values, which lines show with {@code <value:NS:PATH>} and {@code <task:NS:PATH>}. Register on the
 * server, in a common initializer; a mod needs no client code.
 */
public final class BarkValues {
    private static final Map<Identifier, Source> REGISTRY = new ConcurrentHashMap<>();

    private BarkValues() {}

    /**
     * Works out a value for one reader.
     *
     * <p>It runs on the server thread as a line starts, once for each reader, however many times the line names the value,
     * and only for the players the line reaches: a player out of its range or outside its audience is never asked. It runs
     * for every reader of every line that names it, so it must be quick. It may read any game state. It must not say, stop
     * or cancel a line: a line said or ended from inside a source is acted on at once, in the middle of another line's
     * start, which reorders other lines' callbacks.
     *
     * <p>A source that throws, or returns null, makes the line show {@code ?} there, or a pending mark in a task, and is
     * logged once for its name.
     */
    @FunctionalInterface
    public interface Source {
        /**
         * Works out the value for one reader.
         *
         * @param speaker who or what says the line: an entity, a block, a point or a screen spot, whose accessors say which
         * @param reader  the player the line is for
         * @return the value, or null for none, which shows {@code ?}
         */
        @Nullable BarkValue value(BarkSpeaker speaker, ServerPlayer reader);
    }

    /**
     * Registers a value so lines can use it as {@code <value:namespace:path>}. Call it in a common initializer.
     *
     * @param name   the value's name
     * @param source what works the value out for a reader
     * @return {@code name}, for assigning to a constant
     * @throws IllegalArgumentException if the name's path is empty or has a {@code /}, its namespace is a name Barks reserves
     *                                  ({@code barks} or the name of one of its 1.0 tags), it is already registered, or it is
     *                                  over 64 characters
     */
    public static synchronized Identifier register(Identifier name, Source source) {
        java.util.Objects.requireNonNull(source, "source");
        Optional<String> refusal = refusal(name, REGISTRY.keySet());
        if (refusal.isPresent()) {
            throw new IllegalArgumentException(refusal.get());
        }
        REGISTRY.put(name, source);
        return name;
    }

    /**
     * Looks up a registered value's source.
     *
     * @param name the value's name
     * @return the source, or empty if none is registered under {@code name}
     */
    public static Optional<Source> get(Identifier name) {
        return Optional.ofNullable(REGISTRY.get(name));
    }

    /** Why a value with this name can't be registered next to those, or empty if it can. */
    static Optional<String> refusal(Identifier name, Set<Identifier> registered) {
        String text = name.toString();
        if (name.getPath().isEmpty() || name.getPath().contains("/")) {
            return Optional.of("A bark value's path must be non-empty with no '/': " + text);
        }
        if (BarkMarkup.isReservedNamespace(name.getNamespace())) {
            return Optional.of("A bark value's namespace can't be a name Barks reserves, 'barks' or one of its 1.0 tag names: "
                    + text);
        }
        if (registered.contains(name)) {
            return Optional.of("Bark value already registered: " + text);
        }
        if (text.length() > BarksProtocol.MAX_NAME_LENGTH) {
            return Optional.of("A bark value's name is at most " + BarksProtocol.MAX_NAME_LENGTH + " characters: " + text);
        }
        return Optional.empty();
    }
}
