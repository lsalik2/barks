package net.slk.barks.client.effect;

import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.client.BarkEdgeEffect;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;

/**
 * A mod's edge as a bubble's box carries it, in place of the emotion's own: worked out once for each line and motion
 * setting ({@link CustomMoves#customEdge}), so a box that hasn't changed is equal to the last one, and isn't painted again.
 * Two are equal when their values are, and their code is the same object: asking a mod's code whether it equals another
 * would call it.
 *
 * @param id            the effect's id
 * @param effect        the code that shapes the outline
 * @param settings      its settings for the line
 * @param reach         how far it may reach past the box, from 0 to {@link StackReach#MAX_EDGE}, as its code said
 * @param animated      whether it moves, so it is shaped again each tick, as its code said
 * @param reducedMotion whether motion is reduced, so it is shaped still
 */
public record CustomEdge(Identifier id, BarkEdgeEffect effect, Settings settings, int reach, boolean animated,
                         boolean reducedMotion) {
    /** Refuses a missing part, and a reach Barks doesn't draw. */
    public CustomEdge {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(settings, "settings");
        if (reach < 0 || reach > StackReach.MAX_EDGE) {
            throw new IllegalArgumentException("A custom edge reaches 0 to " + StackReach.MAX_EDGE + " pixels, not " + reach);
        }
    }

    /**
     * Works out the edge of a use under full motion, asking its code for its reach, held between 0 and
     * {@link StackReach#MAX_EDGE}, and whether it moves. A line asks once, so its code is asked once for the line. A use that
     * is off isn't asked; one whose reach or answer throws is switched off.
     *
     * @param use the use of the effect
     * @return the edge, or null if the effect is off or its reach or answer threw
     */
    static @Nullable CustomEdge of(CustomMoves.Use<BarkEdgeEffect> use) {
        if (!EffectGuard.on(use.id())) {
            return null;
        }
        try {
            int reach = Math.clamp(use.effect().reach(), 0, StackReach.MAX_EDGE);
            boolean animated = use.effect().animated();
            return new CustomEdge(use.id(), use.effect(), use.settings(), reach, animated, false);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatalExceptOverflow(e);
            EffectGuard.failed(use.id(), e);
            return null;
        }
    }

    /**
     * Gives this edge as it is drawn under reduced motion: shaped still.
     *
     * @return the edge, with {@link #reducedMotion} true
     */
    CustomEdge still() {
        return new CustomEdge(id, effect, settings, reach, animated, true);
    }

    /**
     * Compares this edge with another by value, and its code by identity.
     *
     * @param o the object to compare with
     * @return true if {@code o} is an edge of the same id, the very same code, equal settings, reach, animation and motion
     *     setting
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof CustomEdge e && id.equals(e.id) && effect == e.effect && settings.equals(e.settings)
                && reach == e.reach && animated == e.animated && reducedMotion == e.reducedMotion;
    }

    @Override
    public int hashCode() {
        int h = id.hashCode();
        h = 31 * h + System.identityHashCode(effect);
        h = 31 * h + settings.hashCode();
        h = 31 * h + reach;
        h = 31 * h + Boolean.hashCode(animated);
        return 31 * h + Boolean.hashCode(reducedMotion);
    }

    /** Names the edge without its code, whose own {@code toString} is a mod's. */
    @Override
    public String toString() {
        return "CustomEdge[" + id + ", " + settings + ", reach=" + reach + ", animated=" + animated + ", reducedMotion="
                + reducedMotion + "]";
    }
}
