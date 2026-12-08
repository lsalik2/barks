package net.slk.barks.api;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * A scene that was handed to Barks with {@link Barks#play(BarkScene)}, or with
 * {@link Barks#play(BarkScene, net.minecraft.server.level.ServerPlayer)} for a player's private copy. Use it to interrupt or
 * stop the scene, to continue it from a waiting step, and to learn how it ended. Its methods may be called from any thread,
 * as {@link BarkHandle}'s may.
 *
 * <p>How a scene ends:
 * <ul>
 * <li>{@link BarkOutcome#FINISHED}: every turn played, and every line it started reached the end of its turn;</li>
 * <li>{@link BarkOutcome#INTERRUPTED}: an interruption ended it, or, for a shared scene, a line with
 * {@link Bark.Builder#interrupt() interrupt()} was said to one of its speakers;</li>
 * <li>{@link BarkOutcome#CANCELLED}: {@link #cancel()}, {@link Barks#stop(BarkSpeaker) Barks.stop} on one of its speakers or
 * {@code /bark stop} stopped it, or it was played on the client or while the server shut down;</li>
 * <li>{@link BarkOutcome#SPEAKER_GONE}: one of its speakers is gone, by the rules a line's speaker is, and the scene ended at
 * once;</li>
 * <li>{@link BarkOutcome#PLAYER_LEFT}: for a private copy of a {@link BarkScene#perPlayer() per-player scene}, its player left
 * the server, or switched: right-clicked another NPC whose {@code right_click} trigger started a conversation, or a scene
 * for them alone, with one of the copy's speakers (see {@link BarkOutcome#PLAYER_LEFT}).</li>
 * </ul>
 * When a scene ends early, its lines that haven't started never show, and its bubbles already showing linger and leave as
 * usual, those of a speaker {@link Barks#stop(BarkSpeaker) Barks.stop} or a line with
 * {@link Bark.Builder#interrupt() interrupt()} was aimed at included. A scene line's own handle,
 * which {@link StartedLine#handle()} gives, ends with its line's turn, or with the scene's outcome if the scene ends first.
 * Ending releases the scene's speakers: the lines they were said meanwhile start at once.
 *
 * <p>A {@link BarkConversation} plays as a scene. The handle {@link StartedLine#scene()} gives for its lines is that scene's,
 * as is the one {@link Barks#sceneOf(BarkSpeaker)} gives for a shared conversation and
 * {@link Barks#sceneOf(BarkSpeaker, net.minecraft.server.level.ServerPlayer)} for a player's private copy. Its
 * {@link #cancel()}, {@link #interrupt()}, {@link #onFinish onFinish}, {@link #onPick onPick}, {@link #isDone()} and
 * {@link #outcome()} act on the conversation, as its {@link BarkConversationHandle} does. Its moments aren't waiting steps:
 * its {@code continueFrom} always returns false, even inside a pick callback, {@link #waitingAt()} is empty, and
 * {@link #onWaiting onWaiting} and {@link #onTimeout onTimeout} never run their callbacks.
 *
 * <p>A handle keeps its server, and its scene's speakers: for an entity speaker, the entity and with it its level. It keeps
 * them for as long as the mod keeps the handle, after the scene has ended too; a conversation's scene handle may keep its
 * player as well, as its {@link BarkConversationHandle} may. So a mod drops a handle once its scene ends, and never keeps one
 * past a server's stop.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkSceneHandle {
    /**
     * Runs a callback when the scene ends. Callbacks run on the server thread, as {@link BarkHandle#onFinish}'s do: at once,
     * inline, if the scene has already ended and this is called there, and they are dropped while the server shuts down.
     *
     * @param callback receives how the scene ended
     * @return this handle, for chaining
     */
    BarkSceneHandle onFinish(Consumer<BarkOutcome> callback);

    /**
     * Runs a callback each time the scene reaches a waiting step, with the step's name, so the mod knows when to ask the
     * player. Callbacks run on the server thread. One added while the scene waits at a step runs at once for that step, inline
     * when this is called on the server thread. They are dropped while the server shuts down.
     *
     * @param callback receives the name of the waiting step reached
     * @return this handle, for chaining
     */
    BarkSceneHandle onWaiting(Consumer<String> callback);

    /**
     * Runs a callback each time a player's pick of a reply is accepted, on the server thread, while the step is still open,
     * before the picked reply's own turns play. Callbacks are dropped while the server shuts down. The
     * {@link BarkEvents.Picked} listeners, which hear every scene's picks, hear each pick after these callbacks.
     *
     * <p>Inside a pick callback, {@link #continueFrom(String, List) continueFrom(step, turns)} with the pick's step returns
     * true and queues those turns to play first, before the picked reply's own turns, and the pick stands. Further calls
     * queue theirs after them. {@link #continueFrom(String) continueFrom(step)} returns true and changes nothing more.
     *
     * @param callback receives the pick: the step, the reply, the player, the scene's id if it has one, and the speaker
     * @return this handle, for chaining
     * @throws NullPointerException if {@code callback} is null
     */
    BarkSceneHandle onPick(Consumer<BarkPick> callback);

    /**
     * Runs a callback when any waiting step's timeout runs out, with or without replies, with the step's name. Callbacks run
     * on the server thread, and are dropped while the server shuts down.
     *
     * @param callback receives the name of the waiting step whose timeout ran out
     * @return this handle, for chaining
     * @throws NullPointerException if {@code callback} is null
     */
    BarkSceneHandle onTimeout(Consumer<String> callback);

    /**
     * Interrupts the scene with its own setting, {@link BarkScene#interruption()}, as {@link #interrupt(BarkInterruption)}
     * describes.
     */
    void interrupt();

    /**
     * Interrupts the scene with this setting, for this one interruption. The current lines are the scene's lines still
     * thinking, opening or typing; the setting says what they do, which reaction plays, by default from the speaker of the
     * first current line, or of the scene's most recent line, and whether the scene ends or carries on. An interruption is
     * ignored before the scene starts, after it ends, and while an earlier interruption's response runs: until its pause is
     * over, its reaction has finished typing and any resumed line has finished typing.
     *
     * @param setting what the interruption does
     * @throws NullPointerException if {@code setting} is null
     */
    void interrupt(BarkInterruption setting);

    /**
     * Stops the scene, as {@link BarkOutcome#CANCELLED}, or takes it out of the queue if it waits for another scene's
     * speakers. Does nothing if it is already done.
     */
    void cancel();

    /**
     * Continues the scene from a waiting step, with the steps that follow it.
     *
     * @param step the waiting step's name
     * @return true if the scene was waiting at that step, and now carries on; false, changing nothing, if it wasn't: before
     *         it got there, at another step, after a timeout or another continue, or once it ended
     * @throws NullPointerException if {@code step} is null
     */
    boolean continueFrom(String step);

    /**
     * Continues the scene from a waiting step, with these turns first, right after the step, before the turns that already
     * follow it. So branches can share an ending. The next of them starts at once, plus its pause.
     *
     * <p>The turns are checked as {@link BarkScene.Builder#build()} checks a scene's, coming right after a waiting step: the
     * first can't react to a line, and none can react to its own speaker's line. A speaker named only in them joins the
     * scene as it first speaks; if another scene holds it then, its turn is skipped.
     *
     * @param step  the waiting step's name
     * @param turns the turns to play next, in order; the list is copied
     * @return true if the scene was waiting at that step, and now carries on with the turns; false, changing nothing, if it
     *         wasn't
     * @throws NullPointerException     if {@code step}, {@code turns} or any turn in it is null
     * @throws IllegalArgumentException if the turns break the rules {@code build()} checks, whether or not the scene waits
     */
    boolean continueFrom(String step, List<BarkTurn> turns);

    /**
     * Gives the waiting step the scene waits at now.
     *
     * @return the step's name, or empty if the scene isn't waiting
     */
    Optional<String> waitingAt();

    /**
     * Tells whether the scene has ended.
     *
     * @return true once the scene has an outcome
     */
    boolean isDone();

    /**
     * Gives the outcome of the scene.
     *
     * @return how the scene ended, or empty while it is queued or playing
     */
    Optional<BarkOutcome> outcome();

    /**
     * Tells whether the scene is a private copy for one player, played from a {@link BarkScene#perPlayer() per-player scene},
     * or for a conversation's scene, from a {@link BarkConversation#perPlayer() per-player conversation}. It answers the same
     * before, during and after the scene.
     *
     * @return true for a private copy; false for a shared scene
     */
    boolean perPlayer();
}
