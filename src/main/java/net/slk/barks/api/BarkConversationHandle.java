package net.slk.barks.api;

import java.util.Optional;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * A conversation that was started with {@link Barks#talk(BarkConversation, ServerPlayer)}. Use it to hear the player's picks,
 * to interrupt or stop the conversation, to ask which moment it is in and who is in it, and to learn how it ended. Its methods
 * may be called from any thread, as {@link BarkHandle}'s may. {@link Barks#conversationOf(ServerPlayer)} gives this same
 * handle again from its player. From one of its speakers, {@link Barks#conversationOf(BarkSpeaker)} gives it only for a
 * shared conversation; a player's private copy's comes from {@link Barks#conversationOf(BarkSpeaker, ServerPlayer)}.
 *
 * <p>How a conversation ends:
 * <ul>
 * <li>{@link BarkOutcome#FINISHED}: it reached an end, a moment that ends it or a reply that does, and every line it started
 * reached the end of its turn;</li>
 * <li>{@link BarkOutcome#PLAYER_LEFT}: its player walked or was teleported out of talking distance, left the game, died or
 * changed dimension, or the player right-clicked another NPC whose {@code right_click} trigger started a conversation or
 * scene for them, switching to it (see {@link BarkOutcome#PLAYER_LEFT});</li>
 * <li>{@link BarkOutcome#CANCELLED}: {@link #cancel()}, {@link Barks#stop(BarkSpeaker) Barks.stop} on one of its speakers or
 * {@code /bark stop} stopped it, or it was started on the client or while the server shut down;</li>
 * <li>{@link BarkOutcome#INTERRUPTED}: an interruption ended it, or, for a shared conversation, a line with
 * {@link Bark.Builder#interrupt() interrupt()} was said to one of its speakers;</li>
 * <li>{@link BarkOutcome#SPEAKER_GONE}: one of its speakers is gone, by the rules a line's speaker is.</li>
 * </ul>
 * When a conversation ends early, its replies showing leave, unpicked, and its bubbles already showing play out, as a scene's
 * do.
 *
 * <p>A conversation plays as a scene: {@link StartedLine#scene()} gives its lines' {@link BarkSceneHandle}, as
 * {@link Barks#sceneOf(BarkSpeaker)} does for a shared conversation and {@link Barks#sceneOf(BarkSpeaker, ServerPlayer)} for
 * a player's private copy. That handle stops, interrupts and reports on this same conversation. Its moments aren't waiting
 * steps, so its {@code continueFrom} always returns false.
 *
 * <p>A handle keeps its server, and its conversation's speakers: for an entity speaker, the entity and with it its level. It
 * may keep its player too. It keeps them for as long as the mod keeps the handle, after the conversation has ended too:
 * {@link #speakers()} and {@link #roles()} still answer then. So a mod drops a handle once its conversation ends, and never
 * keeps one past a server's stop.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkConversationHandle {
    /**
     * Runs a callback each time the player's pick of a reply is accepted, on the server thread, before the picked reply's own
     * turns play and the conversation goes where it leads. Callbacks are dropped while the server shuts down. A reply's turns
     * are known when the conversation is built: a pick callback can't add turns. The {@link BarkEvents.Picked} listeners,
     * which hear every conversation's picks, hear each pick after these callbacks.
     *
     * @param callback receives the pick: the moment's name, the reply, the player, the conversation's id if it has one, and
     *                 the speaker
     * @return this handle, for chaining
     * @throws NullPointerException if {@code callback} is null
     */
    BarkConversationHandle onPick(Consumer<BarkPick> callback);

    /**
     * Runs a callback when the conversation ends. Callbacks run on the server thread, as {@link BarkHandle#onFinish}'s do: at
     * once, inline, if it has already ended and this is called there, and they are dropped while the server shuts down. The
     * {@link BarkEvents.ConversationEnded} listeners, which hear every conversation's end, hear it after the callbacks added
     * before it ended.
     *
     * @param callback receives how the conversation ended
     * @return this handle, for chaining
     * @throws NullPointerException if {@code callback} is null
     */
    BarkConversationHandle onFinish(Consumer<BarkOutcome> callback);

    /**
     * Interrupts the conversation with its own setting, {@link BarkConversation#interruption()}, as
     * {@link #interrupt(BarkInterruption)} describes.
     */
    void interrupt();

    /**
     * Interrupts the conversation with this setting, for this one interruption, as {@link BarkSceneHandle#interrupt(BarkInterruption)}
     * interrupts a scene. One that comes while replies are showing leaves them showing, unless it ends the conversation.
     *
     * @param setting what the interruption does
     * @throws NullPointerException if {@code setting} is null
     */
    void interrupt(BarkInterruption setting);

    /**
     * Stops the conversation, as {@link BarkOutcome#CANCELLED}, or takes it out of the queue if it waits for another scene's
     * speakers. Does nothing if it is already done.
     */
    void cancel();

    /**
     * Gives the moment the conversation is in: the one whose turns are playing or whose replies are showing. It changes as the
     * next moment begins, as its first turn would start.
     *
     * @return the moment's name, or empty before the conversation starts and once it has ended
     */
    Optional<String> moment();

    /**
     * Gives the player the conversation is with, by UUID, so the handle never holds a player who has left. It answers the same
     * before, during and after the conversation.
     *
     * @return the player's UUID
     */
    UUID player();

    /**
     * Gives the conversation's id, as {@link BarkConversation#id()} gives it: a data file's conversation has its file's id,
     * such as {@code mypack:dojo}. It answers the same before, during and after the conversation.
     *
     * @return the id, or empty for a conversation built in Java without one
     */
    Optional<Identifier> id();

    /**
     * Gives the conversation's speakers: the speaker of each of its moments' turns (not of a reply's own turns), each
     * alternative's of a one-of, then each speaker its replies hang under, in the order the conversation claims them. Its
     * player is never one of them, even when they speak a turn. It answers the same before, during and after the conversation,
     * so a mod can ask whether an NPC is in it with {@code speakers().contains(BarkSpeaker.of(npc))}.
     *
     * @return the speakers, an immutable set in the order the conversation claims them, the first claimed first
     */
    SequencedSet<BarkSpeaker> speakers();

    /**
     * Gives the speakers of a data file's conversation by role name, leaving out the role {@code player}, which is the
     * conversation's player. It answers the same before, during and after the conversation.
     *
     * @return the roles' speakers by name, an immutable map in the order its roles were filled, the first filled first; empty
     *         for a conversation built in Java, which has no roles
     */
    SequencedMap<String, BarkSpeaker> roles();

    /**
     * Tells whether the conversation has ended.
     *
     * @return true once it has an outcome
     */
    boolean isDone();

    /**
     * Gives the outcome of the conversation.
     *
     * @return how it ended, or empty while it is queued or playing
     */
    Optional<BarkOutcome> outcome();

    /**
     * Tells whether the conversation is its player's private copy, started from a {@link BarkConversation#perPlayer()
     * per-player conversation}. It answers the same before, during and after the conversation.
     *
     * @return true for a private copy; false for a shared conversation
     */
    boolean perPlayer();
}
