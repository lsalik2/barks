package net.slk.barks.api;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;

/**
 * The registry of mods' effects. Register in a common initializer, so both sides know each effect: the server loads the
 * emotions that use it, reads its tags in lines and times lines by it, and a client registers the code that draws it only
 * once it is registered here. The server sends its effects to every client that joins, and a client draws only the
 * effects in that hello. {@link #get} and {@link #all} on a client reflect only that side's own registrations.
 *
 * <p>An id names one thing: an effect's id can't also be a second effect or a {@link BarkTag}.
 */
public final class BarkEffects {
    private static final Map<Identifier, BarkEffect> REGISTRY = new ConcurrentHashMap<>();

    private BarkEffects() {}

    /**
     * Registers an effect, so lines can use a tag effect as {@code <namespace:path>} and emotions can use the others as
     * custom moves.
     *
     * @param effect the effect to add
     * @return {@code effect}, for assigning to a constant
     * @throws NullPointerException     if {@code effect} is null
     * @throws IllegalArgumentException if the effect's path is empty or has a {@code /}, its namespace is a name Barks
     *                                  reserves ({@code barks} or the name of one of its 1.0 tags), its id is already
     *                                  registered as an effect or as a {@link BarkTag}, its name is over 64 characters, it
     *                                  is a tag effect that would take the list of tag names a server sends past 1024
     *                                  (Barks's own, the {@link BarkTags} and the tag effects included), or 1024 effects
     *                                  are registered already
     */
    public static BarkEffect register(BarkEffect effect) {
        Objects.requireNonNull(effect, "effect");
        synchronized (BarkTags.class) { // both registries count against the hello's tag names
            Set<Identifier> tags = BarkTags.all().stream().map(BarkTag::id).collect(Collectors.toUnmodifiableSet());
            Optional<String> refusal = refusal(effect.id(), effect.kind(), REGISTRY.keySet(), tagEffects(), tags);
            if (refusal.isPresent()) {
                throw new IllegalArgumentException(refusal.get());
            }
            REGISTRY.put(effect.id(), effect);
        }
        return effect;
    }

    /**
     * Looks up a registered effect.
     *
     * @param id the effect's id
     * @return the effect, or empty if none is registered under {@code id}
     * @throws NullPointerException if {@code id} is null
     */
    public static Optional<BarkEffect> get(Identifier id) {
        return Optional.ofNullable(REGISTRY.get(id));
    }

    /**
     * Returns every registered effect.
     *
     * @return a snapshot of the effects
     */
    public static Set<BarkEffect> all() {
        return Set.copyOf(REGISTRY.values());
    }

    /** The ids of the registered effects, of every kind, as a live view. */
    static Set<Identifier> ids() {
        return Collections.unmodifiableSet(REGISTRY.keySet());
    }

    /** How many registered effects are tags, each of which joins the hello's tag names. */
    static int tagEffects() {
        int count = 0;
        for (BarkEffect effect : REGISTRY.values()) {
            if (effect.kind() == BarkEffect.Kind.TAG) {
                count++;
            }
        }
        return count;
    }

    /**
     * Why an effect with this id and kind can't be registered next to those effects ({@code tagEffects} of them tags)
     * and those {@link BarkTag}s, or empty if it can.
     */
    static Optional<String> refusal(Identifier id, BarkEffect.Kind kind, Set<Identifier> effects, int tagEffects,
            Set<Identifier> tags) {
        String name = id.toString();
        if (id.getPath().isEmpty() || id.getPath().contains("/")) {
            return Optional.of("A bark effect's path must be non-empty with no '/': " + name);
        }
        if (BarkMarkup.isReservedNamespace(id.getNamespace())) {
            return Optional.of("A bark effect's namespace can't be a name Barks reserves, 'barks' or one of its 1.0 tag names: "
                    + name);
        }
        if (effects.contains(id)) {
            return Optional.of("Bark effect already registered: " + name);
        }
        if (tags.contains(id)) {
            return Optional.of("A bark tag is already registered as " + name + ", and an id names one thing");
        }
        if (name.length() > BarksProtocol.MAX_NAME_LENGTH) {
            return Optional.of("A bark effect's name is at most " + BarksProtocol.MAX_NAME_LENGTH + " characters: " + name);
        }
        if (kind == BarkEffect.Kind.TAG
                && BarkMarkup.TAG_NAMES.size() + tags.size() + tagEffects + 1 > ServerHelloPayload.MAX_TAGS) {
            return Optional.of("Too many bark tags: a server lists at most " + ServerHelloPayload.MAX_TAGS
                    + " names, Barks's own, the bark tags and the tag effects included");
        }
        if (effects.size() + 1 > ServerHelloPayload.MAX_EFFECTS) {
            return Optional.of("Too many bark effects: a server lists at most " + ServerHelloPayload.MAX_EFFECTS);
        }
        return Optional.empty();
    }
}
