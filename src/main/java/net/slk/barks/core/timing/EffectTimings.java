package net.slk.barks.core.timing;

import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffects;

/**
 * Finds effects' timing by id. A line is timed by a custom move only when the move's effect is found here with the move's
 * kind; otherwise it is timed by the move's fallback.
 */
@FunctionalInterface
public interface EffectTimings {
    /** Finds no effect, so every custom move is timed by its fallback. */
    EffectTimings NONE = id -> Optional.empty();

    /**
     * Finds an effect's timing.
     *
     * @param id the effect's id
     * @return the effect's timing, or empty if no effect is known under {@code id}
     */
    Optional<EffectTiming> of(Identifier id);

    /**
     * Gives the timing of the effects registered on this side, which {@link BarkEffects#get} finds. Each lookup reads the
     * registry, so an effect registered later is found too.
     *
     * @return the registered effects' timing
     */
    static EffectTimings registered() {
        return id -> BarkEffects.get(id).map(EffectTiming::of);
    }
}
