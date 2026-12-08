package net.slk.barks.client.effect;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.Callbacks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Which mods' effects are switched off on this client. An effect whose code throws is logged once and switched off, and its
 * fallback draws until the player rejoins a server or reloads resources, which {@link #reset()} it. Each call site catches
 * {@link Throwable} around the mod's code, rethrows a VM error other than a stack overflow
 * ({@link Callbacks#rethrowIfFatalExceptOverflow}), and passes anything else to {@link #failed}: an exception of any kind, a
 * linkage or assertion error, a stack overflow, or another error, like the one Kotlin's {@code TODO()} throws. An effect's
 * code never re-enters Barks's engine: the views it calls only give and take this frame's values and draw its extras, and
 * the drawing pops any pose it pushes in a {@code finally}. So its stack overflow has unwound cleanly by the catch, but for
 * one gap: the game's pose stacks raise their depth before they copy the pose into the new level, so an overflow inside a
 * push itself, between the two, leaves that level pushed, with no {@code finally} yet to pop it.
 */
public final class EffectGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final Set<Identifier> OFF = ConcurrentHashMap.newKeySet();
    /** Whether any effect is off, so {@link #on} costs one read while every effect is on. */
    private static volatile boolean anyOff;

    private EffectGuard() {}

    /**
     * Tells whether an effect is on.
     *
     * @param id the effect's id
     * @return false if it threw since the last {@link #reset()}
     */
    public static boolean on(Identifier id) {
        return !anyOff || !OFF.contains(id);
    }

    /**
     * Switches an effect off because it threw. Only the first throw since the last {@link #reset()} is logged, with its
     * stack, so the log doesn't fill.
     *
     * @param id     the effect's id
     * @param thrown what it threw
     * @return true if this was its first throw since the reset, and it was logged
     */
    public static boolean failed(Identifier id, Throwable thrown) {
        // One add, so threads that fail an effect together switch it off once, and only the first logs it.
        if (!OFF.add(id)) {
            return false;
        }
        anyOff = true;
        LOGGER.error("Barks switched off the effect {}: it threw, so it falls back until you rejoin or reload resources", id,
                thrown);
        return true;
    }

    /** Switches every effect back on, when the player joins or leaves a server, or reloads resources. */
    public static void reset() {
        OFF.clear();
        anyOff = false;
    }
}
