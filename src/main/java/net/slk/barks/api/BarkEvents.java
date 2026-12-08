package net.slk.barks.api;

import java.util.Optional;
import net.slk.barks.core.server.BeforeSayListeners;
import net.slk.barks.core.server.ConversationEndedListeners;
import net.slk.barks.core.server.PickListeners;
import net.slk.barks.core.server.StartedListeners;
import org.jspecify.annotations.Nullable;

/** Events other mods can listen to. They fire on the server thread. */
public final class BarkEvents {
    /** The only way to build a {@link StartedLine}, whose constructor is package-private: Barks' engine gets it with each listener. */
    private static final StartedListeners.LineFactory STARTED_LINES = StartedLine::new;
    /**
     * The only way to build an {@link EndedConversation}, whose constructor is package-private: Barks' engine gets it with each
     * listener.
     */
    private static final ConversationEndedListeners.EventFactory ENDED_CONVERSATIONS = EndedConversation::new;

    private BarkEvents() {}

    /**
     * Called before a line is queued, so a mod can change or cancel it.
     *
     * <p>It is told the line's speaker, of any kind: a listener that cares only about mobs, say, asks
     * {@link BarkSpeaker#entity()}, which is empty for a block, a point or a screen spot.
     *
     * <p>A {@link BarkScene}'s line is handed to the listeners as its turn comes, with the scene's audience and range. A
     * listener learns the line's scene from {@link #scene()}, which names the very scene or private copy the line will be
     * said in, as a speaker may be in several at once. Returning null skips the turn, and the scene carries on. The scene
     * decides its lines' audience, range and {@link Bark.Builder#interrupt() interrupt()}: a listener's changes to those are
     * undone, with one warning per listener class, and its other changes stay.
     */
    @FunctionalInterface
    public interface BeforeSay {
        /**
         * Inspects a bark that is about to be said.
         *
         * @param speaker who or what will speak
         * @param bark    the bark, as changed by earlier listeners
         * @return the bark to continue with (the same one or a changed one), or null to cancel it
         */
        @Nullable Bark beforeSay(BarkSpeaker speaker, Bark bark);

        /**
         * Gives the scene the line a listener is called for will be said in, while the listener runs: the scene, the private
         * copy or the conversation's scene whose turn it is (see {@link BarkSceneHandle}). A line said with
         * {@link Barks#say(BarkSpeaker, Bark) Barks.say} is in none, even when its speaker is in a scene. It is meant for a
         * listener to call on the server thread, during its own call.
         *
         * @return the line's scene, or empty for a line said outside one, and outside a listener's call
         */
        static Optional<BarkSceneHandle> scene() {
            return BeforeSayListeners.scene();
        }
    }

    /**
     * A listener's registration, to remove the listener again.
     *
     * <p>Not intended to be implemented outside Barks.
     */
    public interface Registration {
        /**
         * Removes the listener this registration added. If the same listener object was registered twice, the other
         * registration stays, in its own place in the order.
         *
         * <p>After this returns, the listener gets no event that starts firing later. An event that is already firing, the one
         * that called this included, may still reach it. Calling this again does nothing. It may be called from any thread.
         */
        void unregister();
    }

    /**
     * Registers a listener. Listeners run in registration order. To remove it again, call
     * {@link Registration#unregister() unregister} on the result: after that the listener gets no event that starts firing
     * later, though one already firing may still reach it.
     *
     * @param listener the listener to add
     * @return the registration, to remove the listener again
     * @throws NullPointerException if {@code listener} is null
     */
    public static Registration registerBeforeSay(BeforeSay listener) {
        return BeforeSayListeners.register(listener);
    }

    /**
     * Called when a line starts showing: once per line, as soon as its bubbles and chat lines have been sent, with the players
     * they were sent to. Unlike {@link BeforeSay}, which runs as a line is queued, it counts only the lines that really show.
     *
     * <p>It does not fire for a line that never starts: one cancelled or interrupted while still queued, an empty or blank one
     * (which finishes at once), one a {@link BeforeSay} listener cancelled, one said to a speaker that is gone, or one said
     * while the server is shutting down. Each line of a {@link Barks#sayAll sayAll} fires when that line starts, not when it
     * is queued. A line sent to nobody (no player in range, say) still starts, and fires with empty viewer lists. During
     * shutdown, a line that was already queued can still start and fire, when a mod cancels the line before it, say, while
     * lines said then are {@link BarkOutcome#CANCELLED} at once.
     *
     * <p>Listeners run on the server thread, in registration order, all with the same {@link StartedLine}. A listener that
     * throws an {@link Exception} (a checked one included, thrown undeclared) or an {@link Error}, such as a
     * {@link LinkageError} or an {@link AssertionError}, is logged at ERROR, with the speaker and the listener's class, and the
     * other listeners still run. Only a {@link VirtualMachineError}, such as running out of memory or a stack overflow, isn't
     * caught.
     *
     * <p>Order: no mod code runs between a line's start and its event, so a listener gets a line's event before the line ends,
     * and gets events in the order lines start. That holds for each listener only while no earlier-registered listener ends
     * that line or starts another one. Such a call delivers the next line's event to every listener at once, so a later
     * listener may get this line's event after the line has ended (its handle already done), and after a later line's event.
     * When a line starts because another one ended at once (an interrupt, or a playing line cancelled with more queued), the
     * ended line's {@link BarkHandle#onFinish onFinish} callbacks run after the started line's listeners have returned; until
     * then that ended line's handle is not yet done.
     *
     * <p>A listener may say, stop or cancel lines, on the same speaker too, the started line included. A line said to the same
     * speaker is queued behind the one that started, and fires when it starts in turn. Cancelling the started line ends it as
     * {@link BarkOutcome#CANCELLED} at once; the speaker's next queued line then starts at once, and fires before
     * {@code cancel()} returns.
     *
     * <p>So a listener that always interrupts or replaces lines overflows the stack, as each new line starts and fires inside
     * the call that said it. That happens on one speaker (each start says an interrupting line), across speakers (A's start
     * makes B interrupt, whose start makes A interrupt), and when a listener cancels each started line and says it again. The
     * {@link StackOverflowError} is not caught, the handles of the lines interrupted on the way stay pending, and the server
     * most likely crashes. Guard such a listener, by marker text or a flag of your own.
     */
    @FunctionalInterface
    public interface Started {
        /**
         * Called on the server thread when a line starts showing.
         *
         * @param line the line that started: its speaker, its bark, its handle and the players it was sent to
         */
        void started(StartedLine line);
    }

    /**
     * Registers a {@link Started} listener. Listeners run in registration order. To remove it again, call
     * {@link Registration#unregister() unregister} on the result: after that the listener gets no event that starts firing
     * later, though one already firing may still reach it. A listener may unregister itself from inside its own event.
     *
     * @param listener the listener to add
     * @return the registration, to remove the listener again
     * @throws NullPointerException if {@code listener} is null
     */
    public static Registration registerStarted(Started listener) {
        return StartedListeners.register(listener, STARTED_LINES);
    }

    /**
     * Called when a player's pick of a reply is accepted, in any conversation or scene: one from a data file or built in Java,
     * started by a trigger, a command or a mod. So a mod hears every reply picked without adding an
     * {@link BarkConversationHandle#onPick onPick} callback to each conversation or scene.
     *
     * <p>It fires on the server thread, once for each accepted pick, after the handle's pick callbacks have run, so a listener
     * sees what they did. A data file's reply's {@code run}, {@code set_marks} and {@code clear_marks} are among them, as is
     * the memory of the pick. It fires before the conversation or scene goes on with the reply, and even when a callback has
     * ended it. On the tick the server stops, those callbacks may be dropped, as every handle's are while it shuts down, and
     * the event still fires: the file's {@code run} and marks and the memory of the pick may then be missing. The pick's
     * {@link BarkPick#source() source} is the conversation's or scene's id where it has one, and its
     * {@link BarkPick#speaker() speaker} is the speaker the replies hung under.
     *
     * <p>A reply's {@code hand_off} stays a right-click's: in a conversation a right-click started, it hands that click on to
     * the NPC's usual action, and in any other it does nothing. Listening here changes neither.
     *
     * <p>Listeners run in registration order, all with the same pick. A listener that throws an {@link Exception} (a checked
     * one included, thrown undeclared) or an {@link Error}, such as a {@link LinkageError} or an {@link AssertionError}, is
     * logged at ERROR, with the pick and the listener's class, and the other listeners still run. Only a
     * {@link VirtualMachineError}, such as running out of memory or a stack overflow, isn't caught.
     */
    @FunctionalInterface
    public interface Picked {
        /**
         * Called on the server thread when a player's pick of a reply is accepted.
         *
         * @param pick the pick: the step or moment, the reply, the player, the conversation's or scene's id, and the speaker
         */
        void picked(BarkPick pick);
    }

    /**
     * Registers a {@link Picked} listener. Listeners run in registration order. To remove it again, call
     * {@link Registration#unregister() unregister} on the result: after that the listener gets no event that starts firing
     * later, though one already firing may still reach it. A listener may unregister itself from inside its own event.
     *
     * @param listener the listener to add
     * @return the registration, to remove the listener again
     * @throws NullPointerException if {@code listener} is null
     */
    public static Registration registerPicked(Picked listener) {
        return PickListeners.register(listener);
    }

    /**
     * Called when a conversation ends, whoever started it: one from a data file or built in Java, started by a trigger, a
     * command or a mod, shared or a player's private copy. So a mod hears every conversation's end without an
     * {@link BarkConversationHandle#onFinish onFinish} callback on each: a quest that counts the NPCs a player has talked to,
     * say, or one that opens its own conversation with the player once an NPC's has ended. A scene that isn't a
     * conversation's doesn't fire it.
     *
     * <p>It fires on the server thread, once for each conversation that ends, with an {@link EndedConversation} that gives
     * whichever {@link BarkOutcome} it ends with, and never again for it. The event's {@link EndedConversation#conversation()
     * conversation} is the very handle its start gave, from {@link Barks#talk(BarkConversation,
     * net.minecraft.server.level.ServerPlayer) Barks.talk} or a start by id, and the one
     * {@link Barks#conversationOf(net.minecraft.server.level.ServerPlayer) Barks.conversationOf} gave while it played. It
     * still answers its {@link BarkConversationHandle#id() id}, its {@link BarkConversationHandle#player() player}, its
     * {@link BarkConversationHandle#speakers() speakers} and {@link BarkConversationHandle#roles() roles}, and whether it is
     * {@link BarkConversationHandle#perPlayer() per player}.
     *
     * <p>It fires after the finish callbacks added to the handle before it ended have run, so a listener sees what they did:
     * a data file's {@code on_end} and the memory of a finish are among them. By then the conversation is no longer its
     * player's or its speakers': {@code Barks.conversationOf}, {@code Barks.sceneOf}, {@code Barks.scenesOf} and
     * {@code Barks.isSpeaking} don't count it, and its speakers aren't busy because of it. So a listener may start the
     * player's next conversation, with the same NPC too, by id or built in Java, and the conversation that ended doesn't hold
     * it back, with one exception. When a data file's conversation ends as it starts, the event fires inside that start, and
     * until the start is over, a start by id of the same conversation for the same player is refused (see
     * {@link Barks#talk(net.minecraft.resources.Identifier, net.minecraft.server.level.ServerPlayer, java.util.Map)}).
     *
     * <p>A start that is refused gives no handle, and fires nothing. A conversation that ends as it starts, as one whose
     * speaker is already gone or whose player is already out of talking distance, fires too: started on the server thread,
     * it fires before the call that started it returns, so before the caller holds its handle. A conversation started on the
     * client, or with no server running, never reaches a server: its handle comes back {@link BarkOutcome#CANCELLED}, and it
     * fires nothing, as there is no server thread to fire on. From the tick the server stops, the event is dropped, as every
     * handle's finish callbacks are: a conversation that ends then, one started then, and those the stopping server ends
     * fire nothing.
     *
     * <p>Listeners run in registration order, all with the same {@link EndedConversation}. A listener that throws an
     * {@link Exception} (a checked one included, thrown undeclared) or an {@link Error}, such as a {@link LinkageError} or an
     * {@link AssertionError}, is logged at ERROR, with the conversation and the listener's class, and the other listeners
     * still run. Only a {@link VirtualMachineError}, such as running out of memory or a stack overflow, isn't caught.
     *
     * <p>A listener that starts a conversation after every end can loop: when the new conversation ends as it starts, as one
     * whose speaker is gone does, its event fires inside that start, and the listener starts another, each start nested in
     * the last until the stack overflows. Check the conversation's {@link BarkConversationHandle#id() id} first, say, so a
     * listener never answers the end of a conversation it started itself.
     */
    @FunctionalInterface
    public interface ConversationEnded {
        /**
         * Called on the server thread when a conversation ends.
         *
         * @param event the conversation that ended: its handle, the one its start gave, and how it ended
         */
        void ended(EndedConversation event);
    }

    /**
     * Registers a {@link ConversationEnded} listener. Listeners run in registration order. To remove it again, call
     * {@link Registration#unregister() unregister} on the result: after that the listener gets no event that starts firing
     * later, though one already firing may still reach it. A listener may unregister itself from inside its own event.
     *
     * @param listener the listener to add
     * @return the registration, to remove the listener again
     * @throws NullPointerException if {@code listener} is null
     */
    public static Registration registerConversationEnded(ConversationEnded listener) {
        return ConversationEndedListeners.register(listener, ENDED_CONVERSATIONS);
    }
}
