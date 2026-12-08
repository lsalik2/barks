package net.slk.barks.api;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * A line that was handed to Barks. Use it to cancel the line or to learn how it ended. Its methods may be called from any
 * thread.
 *
 * <p>A handle keeps its server, and its line's speaker: for an entity speaker, the entity and with it its level. It keeps them
 * for as long as the mod keeps the handle, after the line has ended too. So a mod drops a handle once its line ends, and never
 * keeps one past a server's stop: handles kept in a static field after leaving a singleplayer world keep that world in memory.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkHandle {
    /**
     * Runs a callback when the line ends. Callbacks run on the server thread.
     *
     * <p>If the line has already ended, the callback runs inline, before this method returns, when it is called on the
     * server thread. Callbacks nested that way (a callback that adds a callback to a finished handle, and so on) run
     * inline until they reach a depth of 16; from there on a callback is deferred to the next server task. Called from
     * another thread, the callback is queued to the server thread.
     *
     * <p>Callbacks of lines that end while the server shuts down are dropped, with one warning in the log.
     *
     * <p>A line said on the client is cancelled at once, and its callbacks run at once on the calling thread.
     *
     * @param callback receives how the line ended
     * @return this handle, for chaining
     */
    BarkHandle onFinish(Consumer<BarkOutcome> callback);

    /** Stops the line, or removes it from the queue. Does nothing if it is already done. */
    void cancel();

    /**
     * Tells whether the line has ended.
     *
     * @return true once the line has an outcome
     */
    boolean isDone();

    /**
     * Gives the outcome of the line.
     *
     * @return how the line ended, or empty while it is still queued or playing
     */
    Optional<BarkOutcome> outcome();
}
