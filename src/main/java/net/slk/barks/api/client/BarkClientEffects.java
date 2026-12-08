package net.slk.barks.api.client;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;

/**
 * The registry of the code that draws mods' effects on the client. Register in a client initializer, once the effect's
 * common half is registered with {@link BarkEffects#register} in the common initializer: the common half gives the effect
 * its kind, and the kind says which code it takes.
 *
 * <p>A client draws an effect only when the server it joined names the effect with the same kind and this registry has
 * code for it; anywhere else it draws the fallback. Registering code here changes nothing on the server.
 */
public final class BarkClientEffects {
    private static final Map<Identifier, BarkLetterEffect> LETTERS = new ConcurrentHashMap<>();
    private static final Map<Identifier, BarkBubbleEffect> BUBBLES = new ConcurrentHashMap<>();
    private static final Map<Identifier, BarkEdgeEffect> EDGES = new ConcurrentHashMap<>();
    private static final Set<BarkEffect.Kind> LETTER_KINDS = EnumSet.of(BarkEffect.Kind.TAG, BarkEffect.Kind.TEXT_MOTION,
            BarkEffect.Kind.LETTERS, BarkEffect.Kind.EMPHASIS);
    private static final Set<BarkEffect.Kind> BUBBLE_KINDS = EnumSet.of(BarkEffect.Kind.BUBBLE_MOTION,
            BarkEffect.Kind.TYPING_REACTION, BarkEffect.Kind.ARRIVAL, BarkEffect.Kind.LEAVING);
    private static final Set<BarkEffect.Kind> EDGE_KINDS = EnumSet.of(BarkEffect.Kind.EDGE);

    private BarkClientEffects() {}

    /**
     * Registers the code that draws an effect on letters: a tag around words, or a custom text motion, letters or emphasis
     * in an emotion. Barks calls it for each letter the effect is on, each frame.
     *
     * @param id     the effect's id, as registered with {@link BarkEffects#register}
     * @param effect the code that draws it
     * @throws NullPointerException     if {@code id} or {@code effect} is null
     * @throws IllegalArgumentException if no effect is registered with {@link BarkEffects} under {@code id}; it is
     *                                  registered as a kind other than {@link BarkEffect.Kind#TAG},
     *                                  {@link BarkEffect.Kind#TEXT_MOTION}, {@link BarkEffect.Kind#LETTERS} or
     *                                  {@link BarkEffect.Kind#EMPHASIS}; or code is registered for {@code id} already
     */
    public static synchronized void registerLetterEffect(Identifier id, BarkLetterEffect effect) {
        register(id, effect, LETTERS, LETTER_KINDS, "a letter effect draws a tag, a text motion, letters or emphasis");
    }

    /**
     * Looks up the code registered for a letter effect.
     *
     * @param id the effect's id
     * @return the code, or empty if none is registered for {@code id}
     * @throws NullPointerException if {@code id} is null
     */
    public static Optional<BarkLetterEffect> letterEffect(Identifier id) {
        return Optional.ofNullable(LETTERS.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Registers the code that draws an effect on the whole bubble: a custom bubble motion, typing reaction, arrival or
     * leaving in an emotion. Barks calls it for each bubble the effect is on, each frame it runs.
     *
     * @param id     the effect's id, as registered with {@link BarkEffects#register}
     * @param effect the code that draws it
     * @throws NullPointerException     if {@code id} or {@code effect} is null
     * @throws IllegalArgumentException if no effect is registered with {@link BarkEffects} under {@code id}; it is
     *                                  registered as a kind other than {@link BarkEffect.Kind#BUBBLE_MOTION},
     *                                  {@link BarkEffect.Kind#TYPING_REACTION}, {@link BarkEffect.Kind#ARRIVAL} or
     *                                  {@link BarkEffect.Kind#LEAVING}; or code is registered for {@code id} already
     */
    public static synchronized void registerBubbleEffect(Identifier id, BarkBubbleEffect effect) {
        register(id, effect, BUBBLES, BUBBLE_KINDS,
                "a bubble effect draws a bubble motion, a typing reaction, an arrival or a leaving");
    }

    /**
     * Looks up the code registered for a bubble effect.
     *
     * @param id the effect's id
     * @return the code, or empty if none is registered for {@code id}
     * @throws NullPointerException if {@code id} is null
     */
    public static Optional<BarkBubbleEffect> bubbleEffect(Identifier id) {
        return Optional.ofNullable(BUBBLES.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Registers the code that draws an effect on the bubble's outline: a custom edge in an emotion. Barks calls it when it
     * paints a bubble with the edge: once while the bubble's box stays the same, or each tick for an animated edge.
     *
     * @param id     the effect's id, as registered with {@link BarkEffects#register}
     * @param effect the code that draws it
     * @throws NullPointerException     if {@code id} or {@code effect} is null
     * @throws IllegalArgumentException if no effect is registered with {@link BarkEffects} under {@code id}; it is
     *                                  registered as a kind other than {@link BarkEffect.Kind#EDGE}; or code is registered
     *                                  for {@code id} already
     */
    public static synchronized void registerEdgeEffect(Identifier id, BarkEdgeEffect effect) {
        register(id, effect, EDGES, EDGE_KINDS, "an edge effect draws an edge");
    }

    /**
     * Looks up the code registered for an edge effect.
     *
     * @param id the effect's id
     * @return the code, or empty if none is registered for {@code id}
     * @throws NullPointerException if {@code id} is null
     */
    public static Optional<BarkEdgeEffect> edgeEffect(Identifier id) {
        return Optional.ofNullable(EDGES.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Registers code in one of the registries, refusing a null, an id with no common half, one whose common half is of a
     * kind the code doesn't draw, and a second registration. {@code draws} ends the refusal of a wrong kind.
     */
    private static <E> void register(Identifier id, E effect, Map<Identifier, E> registry, Set<BarkEffect.Kind> kinds,
            String draws) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(effect, "effect");
        BarkEffect.Kind kind = commonKind(id);
        if (!kinds.contains(kind)) {
            throw new IllegalArgumentException("The bark effect " + id + " is of the kind "
                    + kind.name().toLowerCase(Locale.ROOT) + ", and " + draws);
        }
        if (registry.containsKey(id)) {
            throw new IllegalArgumentException("Code for the bark effect " + id + " is already registered");
        }
        registry.put(id, effect);
    }

    /** The kind the effect's common half is registered as, refusing an id with no common half. */
    private static BarkEffect.Kind commonKind(Identifier id) {
        return BarkEffects.get(id).orElseThrow(() -> new IllegalArgumentException("No bark effect is registered as " + id
                + ": register it with BarkEffects.register in the common initializer first")).kind();
    }
}
