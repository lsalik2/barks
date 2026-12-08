package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The engine's handle for one line. It completes once, on the server thread, and runs each callback in its own try/catch, so a
 * callback that throws anything but a fatal error (see {@link Callbacks}) stops nothing else.
 *
 * <p>A callback added after the end runs at once on the server thread, and is posted to it from any other thread. Inline runs
 * nest, as a callback that says a line done at once (an empty one, say) and adds a callback to it runs that one inline too: past
 * {@link #MAX_INLINE_DEPTH} the next one is posted to the server's task queue instead, so a loop that says again from every
 * callback never overflows the stack. Once the server shuts down, callbacks are dropped.
 */
final class Handle implements BarkHandle {
    /** How many already-done callbacks may run nested inline on one thread before the next one is posted. */
    static final int MAX_INLINE_DEPTH = 16;

    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final ThreadLocal<int[]> INLINE_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private final String description;
    private final @Nullable MinecraftServer server;
    private final BooleanSupplier dropsCallbacks;
    private final Consumer<Handle> canceller;
    private @Nullable BarkOutcome outcome;
    private List<Consumer<BarkOutcome>> callbacks = new ArrayList<>();
    /**
     * The engine's line for this handle, once it is queued, or its first part, for a line cut by {@code <next>}; touched only
     * on the server thread.
     */
    BarkEngine.@Nullable Line line;

    /**
     * @param description    names the speaker and the line, for the error log of a failing callback
     * @param server         the server whose thread runs the callbacks, or null for a line said on the client, whose
     *                       callbacks run at once on the calling thread
     * @param dropsCallbacks asked just before each callback would run: true drops it, as the server is shutting down
     * @param canceller      asks the engine to cancel this handle's line
     */
    Handle(String description, @Nullable MinecraftServer server, BooleanSupplier dropsCallbacks, Consumer<Handle> canceller) {
        this.description = description;
        this.server = server;
        this.dropsCallbacks = dropsCallbacks;
        this.canceller = canceller;
    }

    /** Returns a handle, with no server, that has already ended with the given outcome. */
    static Handle completed(String description, BarkOutcome outcome) {
        Handle handle = new Handle(description, null, () -> false, h -> {});
        handle.complete(outcome);
        return handle;
    }

    @Override
    public BarkHandle onFinish(Consumer<BarkOutcome> callback) {
        Objects.requireNonNull(callback, "callback");
        BarkOutcome done;
        synchronized (this) {
            done = outcome;
            if (done == null) {
                callbacks.add(callback);
                return this;
            }
        }
        if (server == null) {
            deliver(callback, done);
        } else if (!server.isSameThread()) {
            server.execute(() -> deliver(callback, done));
        } else {
            int[] depth = INLINE_DEPTH.get();
            if (depth[0] >= MAX_INLINE_DEPTH && server.isRunning()) {
                // Not execute(): on the server thread, outside a task, it would run the callback inline after all.
                server.schedule(server.wrapRunnable(() -> deliver(callback, done)));
            } else {
                depth[0]++;
                try {
                    deliver(callback, done);
                } finally {
                    depth[0]--;
                }
            }
        }
        return this;
    }

    @Override
    public void cancel() {
        if (!isDone()) {
            canceller.accept(this);
        }
    }

    @Override
    public synchronized boolean isDone() {
        return outcome != null;
    }

    @Override
    public synchronized Optional<BarkOutcome> outcome() {
        return Optional.ofNullable(outcome);
    }

    /**
     * Ends the line and runs its callbacks, in the order they were added. Does nothing if it already ended.
     *
     * @return false if the line had already ended
     */
    boolean complete(BarkOutcome result) {
        List<Consumer<BarkOutcome>> toRun;
        synchronized (this) {
            if (outcome != null) {
                return false;
            }
            outcome = result;
            toRun = callbacks;
            callbacks = List.of();
        }
        for (Consumer<BarkOutcome> callback : toRun) {
            deliver(callback, result);
        }
        return true;
    }

    /** Runs a callback, unless the server is shutting down. */
    private void deliver(Consumer<BarkOutcome> callback, BarkOutcome result) {
        if (dropsCallbacks.getAsBoolean()) {
            return;
        }
        try {
            callback.accept(result);
        } catch (Throwable e) {
            // Any exception or error a callback throws is logged, as Callbacks says: only a fatal error goes on.
            Callbacks.rethrowIfFatal(e);
            LOGGER.error("A bark callback failed for {} (outcome {})", description, result, e);
        }
    }
}
