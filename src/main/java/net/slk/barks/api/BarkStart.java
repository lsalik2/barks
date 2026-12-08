package net.slk.barks.api;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * What starting a data file's scene or conversation by its id gave: its handle, if it started, or why it didn't. The
 * {@code Barks.talk} and {@code Barks.play} that take an id return one, such as
 * {@link Barks#talk(net.minecraft.resources.Identifier, net.minecraft.server.level.ServerPlayer, java.util.Map)}.
 *
 * <p>A start is immutable. Barks makes the starts it hands out, and a mod normally only reads them; {@link #of} and
 * {@link #refused} may be used to make one, for example in a test.
 *
 * @param <H> the handle's type: {@link BarkConversationHandle} for a conversation, {@link BarkSceneHandle} for a scene
 */
public final class BarkStart<H> {
    private final @Nullable H handle;
    private final @Nullable Component problem;

    private BarkStart(@Nullable H handle, @Nullable Component problem) {
        this.handle = handle;
        this.problem = problem;
    }

    /**
     * Makes the start of a scene or conversation that started. Barks makes the starts it hands out; a mod may make one, for
     * example in a test.
     *
     * @param handle its handle
     * @param <H>    the handle's type
     * @return the start
     * @throws NullPointerException if {@code handle} is null
     */
    public static <H> BarkStart<H> of(H handle) {
        return new BarkStart<>(Objects.requireNonNull(handle, "handle"), null);
    }

    /**
     * Makes the start of a scene or conversation that didn't start. Barks makes the starts it hands out; a mod may make one,
     * for example in a test.
     *
     * @param problem why it didn't
     * @param <H>     the handle's type
     * @return the start
     * @throws NullPointerException if {@code problem} is null
     */
    public static <H> BarkStart<H> refused(Component problem) {
        return new BarkStart<>(null, Objects.requireNonNull(problem, "problem"));
    }

    /**
     * Gives the handle of the scene or conversation, which plays as one built in Java does.
     *
     * @return the handle, or empty if it didn't start
     */
    public Optional<H> handle() {
        return Optional.ofNullable(handle);
    }

    /**
     * Gives why the scene or conversation didn't start, in English with a translation key, as a command answers it: a role
     * that couldn't be filled, a speaker or the player already talking, or an id no file has.
     *
     * @return the problem, or empty if it started
     */
    public Optional<Component> problem() {
        return Optional.ofNullable(problem);
    }

    /**
     * Tells whether the scene or conversation started.
     *
     * @return true if it started, so {@link #handle()} is present
     */
    public boolean started() {
        return handle != null;
    }

    @Override
    public String toString() {
        return handle != null ? "BarkStart[started]" : "BarkStart[not started: " + Objects.requireNonNull(problem).getString() + "]";
    }
}
