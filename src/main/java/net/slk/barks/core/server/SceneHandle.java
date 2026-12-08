package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The engine's handle for one played scene. Its outcome and its finish callbacks are a {@link Handle}'s, so they behave as a
 * line's do: completed once, on the server thread, each callback in its own try/catch, and dropped once the server shuts
 * down. Its waiting, pick and timeout callbacks run the same way.
 *
 * <p>Which waiting step the scene is at is kept here, under this handle's lock, so a continue is decided on the calling
 * thread: of two continues, or of a continue and the step's timeout or a pick of its replies, only the first carries the
 * scene on. The turns a continue adds wait here until the scene's run takes them, on the server thread. Everything else is
 * asked of the run there.
 *
 * <p>A conversation's run has one too, which the conversation's handle wraps. Its moments' replies are waiting steps to the
 * run, kept here as any is, so that a pick and a time limit are decided as at a scene's; but they aren't waiting steps to a
 * mod: such a handle never runs its waiting or timeout callbacks, waits at no step, and refuses every continue.
 */
final class SceneHandle implements BarkSceneHandle {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    private final String description;
    private final Handle outcome;
    private final @Nullable MinecraftServer server;
    private final BooleanSupplier dropsCallbacks;
    /** The scene's run, which the handle's calls go to; null for a scene that never played. */
    private final @Nullable SceneRun run;
    /** Whether the run is a conversation's, whose moments aren't waiting steps to a mod. */
    private final boolean conversation;
    /** Whether the run is a player's private copy of a per-player scene or conversation. */
    private final boolean perPlayer;
    private final List<Consumer<String>> waitingCallbacks = new ArrayList<>();
    private final List<Consumer<BarkPick>> pickCallbacks = new ArrayList<>();
    private final List<Consumer<String>> timeoutCallbacks = new ArrayList<>();
    /** Set as the scene ends: a waiting callback added from then on would never run, so it isn't kept. */
    private boolean ended;
    /** The waiting step the scene is at, or null. */
    private @Nullable String waitingAt;
    /** Whether the pick callbacks are running: a continue then queues its turns, and the pick stands. */
    private boolean picking;
    /** The turns continues inside the pick callbacks queued, in order, for the run to take after them. */
    private final List<BarkTurn> pickTurns = new ArrayList<>();
    /** The turns a continue left for the run to take, or null if none is pending. */
    private @Nullable List<BarkTurn> continuing;
    /**
     * Set as {@link #cancel()} is called, on any thread, before the run is told on the server thread: a scene played and then
     * cancelled at once from another thread doesn't start, though its play reaches the server thread first.
     */
    private volatile boolean cancelled;

    /**
     * @param description    names the scene, for the error log of a failing callback
     * @param server         the server whose thread runs the callbacks and the scene, or null for a scene that never played
     * @param dropsCallbacks asked just before each callback would run: true drops it, as the server is shutting down
     * @param run            the scene's run, or null for a scene that never played
     * @param conversation   whether the run is a conversation's, whose moments aren't waiting steps to a mod
     * @param perPlayer      whether the run is a player's private copy
     */
    SceneHandle(String description, @Nullable MinecraftServer server, BooleanSupplier dropsCallbacks, @Nullable SceneRun run,
            boolean conversation, boolean perPlayer) {
        this.description = description;
        this.outcome = new Handle(description, server, dropsCallbacks, h -> {});
        this.server = server;
        this.dropsCallbacks = dropsCallbacks;
        this.run = run;
        this.conversation = conversation;
        this.perPlayer = perPlayer;
    }

    /** Returns a handle, with no server, for a shared scene that never played and has already ended with the given outcome. */
    static SceneHandle completed(String description, BarkOutcome outcome) {
        return completed(description, false, outcome);
    }

    /**
     * Returns a handle, with no server, for a scene that never played and has already ended with the given outcome.
     *
     * @param perPlayer whether it would have been a player's private copy
     */
    static SceneHandle completed(String description, boolean perPlayer, BarkOutcome outcome) {
        SceneHandle handle = new SceneHandle(description, null, () -> false, null, false, perPlayer);
        handle.complete(outcome);
        return handle;
    }

    @Override
    public BarkSceneHandle onFinish(Consumer<BarkOutcome> callback) {
        outcome.onFinish(callback);
        return this;
    }

    @Override
    public BarkSceneHandle onWaiting(Consumer<String> callback) {
        Objects.requireNonNull(callback, "callback");
        String at;
        synchronized (this) {
            if (ended || conversation) {
                return this; // a conversation never waits at a step a mod is told of
            }
            waitingCallbacks.add(callback);
            at = waitingAt;
        }
        if (at != null) {
            // It waits at a step already, which the run told the callbacks of before this one came: this one hears it now.
            if (server == null || server.isSameThread()) {
                deliver(callback, at, "waiting");
            } else {
                // By the time the server thread runs it, the scene may have left the step: then it hears nothing of it.
                server.execute(() -> {
                    if (at.equals(waitingAt().orElse(null))) {
                        deliver(callback, at, "waiting");
                    }
                });
            }
        }
        return this;
    }

    @Override
    public BarkSceneHandle onPick(Consumer<BarkPick> callback) {
        Objects.requireNonNull(callback, "callback");
        synchronized (this) {
            if (!ended) {
                pickCallbacks.add(callback);
            }
        }
        return this;
    }

    @Override
    public BarkSceneHandle onTimeout(Consumer<String> callback) {
        Objects.requireNonNull(callback, "callback");
        synchronized (this) {
            if (!ended) {
                timeoutCallbacks.add(callback);
            }
        }
        return this;
    }

    @Override
    public void interrupt() {
        if (run != null) {
            interrupt(run.settings.interruption());
        }
    }

    @Override
    public void interrupt(BarkInterruption setting) {
        Objects.requireNonNull(setting, "setting");
        SceneRun scene = run;
        if (scene != null && server != null && !isDone()) {
            BarkEngine.onServerThread(server, () -> scene.interrupt(setting, null));
        }
    }

    @Override
    public void cancel() {
        SceneRun scene = run;
        if (scene != null && server != null && !isDone()) {
            cancelled = true;
            BarkEngine.onServerThread(server, () -> scene.end(BarkOutcome.CANCELLED));
        }
    }

    /** Whether {@link #cancel()} was called: a scene not yet started then never starts. */
    boolean isCancelled() {
        return cancelled;
    }

    @Override
    public boolean continueFrom(String step) {
        return continueFrom(step, List.of());
    }

    @Override
    public boolean continueFrom(String step, List<BarkTurn> turns) {
        Objects.requireNonNull(step, "step");
        List<BarkTurn> added = List.copyOf(turns);
        Scenes.checkAdded(added);
        SceneRun scene = run;
        synchronized (this) {
            if (scene == null || conversation || !step.equals(waitingAt)) {
                return false;
            }
            if (picking) {
                // Inside a pick callback the step stays open: the turns wait for the run, which plays them before the reply's own.
                pickTurns.addAll(added);
                return true;
            }
            waitingAt = null;
            continuing = added;
        }
        BarkEngine.onServerThread(Objects.requireNonNull(server), scene::advance);
        return true;
    }

    @Override
    public synchronized Optional<String> waitingAt() {
        return conversation ? Optional.empty() : Optional.ofNullable(waitingAt);
    }

    @Override
    public boolean isDone() {
        return outcome.isDone();
    }

    @Override
    public Optional<BarkOutcome> outcome() {
        return outcome.outcome();
    }

    @Override
    public boolean perPlayer() {
        return perPlayer;
    }

    /** Names the scene, as its callbacks' error log does. */
    String description() {
        return description;
    }

    /**
     * Marks the scene as waiting at a step, and runs the waiting callbacks with its name, on the server thread; a
     * conversation's has none.
     *
     * @param step the waiting step reached
     */
    void reached(String step) {
        List<Consumer<String>> toRun;
        synchronized (this) {
            waitingAt = step;
            toRun = conversation ? List.of() : List.copyOf(waitingCallbacks);
        }
        for (Consumer<String> callback : toRun) {
            deliver(callback, step, "waiting");
        }
    }

    /**
     * Runs the pick callbacks with a pick the server accepted, on the server thread, while the step is still open. A continue
     * inside them queues its turns for {@link #takePickTurns()}. Once they have run, the scene waits at no step: the pick
     * carries it on, and a continue from then on returns false. The step is checked and taken under the handle's lock, so of a
     * pick and a continue from another thread, only the first carries the scene on.
     *
     * @param pick the accepted pick
     * @return false if the scene no longer waits at the pick's step, as a continue or its end came first: then nothing runs
     */
    boolean picked(BarkPick pick) {
        List<Consumer<BarkPick>> toRun;
        synchronized (this) {
            if (!pick.step().equals(waitingAt)) {
                return false;
            }
            pickTurns.clear();
            picking = true;
            toRun = List.copyOf(pickCallbacks);
        }
        try {
            for (Consumer<BarkPick> callback : toRun) {
                deliver(callback, pick, "pick");
            }
        } finally {
            synchronized (this) {
                picking = false;
                waitingAt = null;
            }
        }
        return true;
    }

    /** Whether the pick callbacks are running now: a continue then queues its turns instead of carrying the scene on. */
    synchronized boolean picking() {
        return picking;
    }

    /**
     * Takes the turns that continues inside the pick callbacks queued, on the server thread, once they have run.
     *
     * @return the turns, in the order they were queued; empty if none
     */
    synchronized List<BarkTurn> takePickTurns() {
        List<BarkTurn> turns = List.copyOf(pickTurns);
        pickTurns.clear();
        return turns;
    }

    /**
     * Runs the timeout callbacks for a waiting step whose timeout ran out, on the server thread.
     *
     * @param step the waiting step's name
     */
    void timedOut(String step) {
        List<Consumer<String>> toRun;
        synchronized (this) {
            toRun = List.copyOf(timeoutCallbacks);
        }
        for (Consumer<String> callback : toRun) {
            deliver(callback, step, "timeout");
        }
    }

    /**
     * Takes the turns a continue left, on the server thread: the run carries on with them.
     *
     * @return the turns, or null if no continue came
     */
    synchronized @Nullable List<BarkTurn> takeContinue() {
        List<BarkTurn> turns = continuing;
        continuing = null;
        return turns;
    }

    /**
     * Leaves a waiting step as its timeout or its reply limit runs out, on the server thread, unless a continue came first.
     * It only takes the step: the timeout callbacks run apart, in {@link #timedOut}, which a reply limit doesn't run.
     *
     * @param step the waiting step whose timeout or reply limit ran out
     * @return true if the step is left by itself; false if a continue took it first
     */
    synchronized boolean timeOut(String step) {
        if (!step.equals(waitingAt)) {
            return false;
        }
        waitingAt = null;
        return true;
    }

    /**
     * Ends the scene and runs its finish callbacks, in the order they were added. A scene that ends waits at no step, and a
     * continue then does nothing. Does nothing if it already ended.
     *
     * <p>A conversation's run then fires the ConversationEnded event, once, after those callbacks, on the server thread, with
     * the handle its start gave, unless the server is shutting down (see {@link ConversationEndedListeners#fire}). Its run has
     * let its speakers go by then, so the conversation is no longer its player's or theirs. A handle that never played has no
     * run, and fires nothing: a conversation started on the client or with no server running.
     *
     * @return false if the scene had already ended
     */
    boolean complete(BarkOutcome result) {
        synchronized (this) {
            ended = true;
            waitingAt = null;
            continuing = null;
            waitingCallbacks.clear();
            pickCallbacks.clear();
            timeoutCallbacks.clear();
        }
        if (!outcome.complete(result)) {
            return false;
        }
        ConversationHandle conversation = run == null ? null : run.conversation();
        if (conversation != null) {
            ConversationEndedListeners.fire(conversation, result, dropsCallbacks);
        }
        return true;
    }

    /** Runs a waiting, pick or timeout callback, unless the server is shutting down, as {@link Handle} runs a finish callback. */
    private <T> void deliver(Consumer<T> callback, T value, String kind) {
        if (dropsCallbacks.getAsBoolean()) {
            return;
        }
        try {
            callback.accept(value);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatal(e);
            LOGGER.error("A bark scene's {} callback failed for {} ({})", kind, description, value, e);
        }
    }
}
