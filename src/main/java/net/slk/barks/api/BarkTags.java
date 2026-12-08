package net.slk.barks.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;

/**
 * The registry of mods' markup tags. Register on the server, in a common initializer; a mod needs no client code. The
 * server sends its tags' looks to every client that joins, and a client draws only the definitions in that hello.
 * {@link #get} and {@link #all} on a client reflect only that side's own registrations.
 */
public final class BarkTags {
    private static final Map<Identifier, BarkTag> REGISTRY = new ConcurrentHashMap<>();

    private BarkTags() {}

    /**
     * Registers a tag so lines can use it as {@code <namespace:path>}.
     *
     * @param tag the tag to add
     * @return {@code tag}, for assigning to a constant
     * @throws IllegalArgumentException if the tag's path is empty or has a {@code /}, its namespace is a name Barks reserves
     *                                  ({@code barks} or the name of one of its 1.0 tags), its id is already registered as a
     *                                  tag or as a {@link BarkEffect}, its name is over 64 characters, or it would take the
     *                                  list of tag names a server sends past 1024, Barks's own and the tag effects included
     */
    public static synchronized BarkTag register(BarkTag tag) {
        Optional<String> refusal = refusal(tag.id(), REGISTRY.keySet(), BarkEffects.ids(), BarkEffects.tagEffects());
        if (refusal.isPresent()) {
            throw new IllegalArgumentException(refusal.get());
        }
        REGISTRY.put(tag.id(), tag);
        return tag;
    }

    /**
     * Looks up a registered tag.
     *
     * @param id the tag's id
     * @return the tag, or empty if none is registered under {@code id}
     */
    public static Optional<BarkTag> get(Identifier id) {
        return Optional.ofNullable(REGISTRY.get(id));
    }

    /**
     * Returns every registered tag.
     *
     * @return a snapshot of the tags
     */
    public static Collection<BarkTag> all() {
        return Set.copyOf(REGISTRY.values());
    }

    /**
     * Why a tag with this id can't be registered next to those tags and those effects ({@code tagEffects} of them tags),
     * or empty if it can.
     */
    static Optional<String> refusal(Identifier id, Set<Identifier> registered, Set<Identifier> effects, int tagEffects) {
        String name = id.toString();
        if (id.getPath().isEmpty() || id.getPath().contains("/")) {
            return Optional.of("A bark tag's path must be non-empty with no '/': " + name);
        }
        if (BarkMarkup.isReservedNamespace(id.getNamespace())) {
            return Optional.of("A bark tag's namespace can't be a name Barks reserves, 'barks' or one of its 1.0 tag names: " + name);
        }
        if (registered.contains(id)) {
            return Optional.of("Bark tag already registered: " + name);
        }
        if (effects.contains(id)) {
            return Optional.of("A bark effect is already registered as " + name + ", and an id names one thing");
        }
        if (name.length() > BarksProtocol.MAX_NAME_LENGTH) {
            return Optional.of("A bark tag's name is at most " + BarksProtocol.MAX_NAME_LENGTH + " characters: " + name);
        }
        if (BarkMarkup.TAG_NAMES.size() + registered.size() + tagEffects + 1 > ServerHelloPayload.MAX_TAGS) {
            return Optional.of("Too many bark tags: a server lists at most " + ServerHelloPayload.MAX_TAGS
                    + " names, Barks's own and the tag effects included");
        }
        return Optional.empty();
    }
}
