package net.slk.barks.core.server;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.EndedConversation;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the {@link BarkEvents.ConversationEnded} listeners and runs them. Only a conversation's scene handle, in this
 * package, fires the event, as the conversation's outcome is set (see {@link SceneHandle#complete}).
 *
 * <p>{@link EndedConversation}'s constructor is package-private, so only the api package can build one. {@link BarkEvents}
 * hands over its factory with each listener it registers, as for {@link StartedListeners}. The first factory is kept and any
 * different one is refused, so other code can't swap in its own.
 */
public final class ConversationEndedListeners {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final List<Entry> LISTENERS = new CopyOnWriteArrayList<>();
    /** Builds the events the listeners get: set once, before the first listener is added, so a listener is never without it. */
    private static volatile @Nullable EventFactory events;

    private ConversationEndedListeners() {}

    /** One registration. It has no {@code equals}, so removing it from the list matches this very entry and no other. */
    private static final class Entry implements BarkEvents.Registration {
        final BarkEvents.ConversationEnded listener;

        Entry(BarkEvents.ConversationEnded listener) {
            this.listener = listener;
        }

        @Override
        public void unregister() {
            LISTENERS.remove(this);
        }
    }

    /** Builds an {@link EndedConversation}: {@link BarkEvents} holds the one that can, as its constructor is package-private. */
    @FunctionalInterface
    public interface EventFactory {
        /**
         * Builds the event of a conversation's end.
         *
         * @param conversation the conversation that ended
         * @param outcome      how it ended
         * @return the event, for the listeners
         */
        EndedConversation create(BarkConversationHandle conversation, BarkOutcome outcome);
    }

    /**
     * Adds a listener after the existing ones. The first call sets the factory; later calls must pass the same one.
     *
     * @param listener the listener
     * @param factory  builds the events the listeners get
     * @return the registration, to remove this listener again
     * @throws NullPointerException  if {@code listener} or {@code factory} is null
     * @throws IllegalStateException if another factory was set first; the listener is not added
     */
    public static synchronized BarkEvents.Registration register(BarkEvents.ConversationEnded listener, EventFactory factory) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(factory, "factory");
        EventFactory current = events;
        if (current == null) {
            events = factory;
        } else if (current != factory) {
            throw new IllegalStateException("Ended conversations are built by BarkEvents' factory: register ConversationEnded "
                    + "listeners with BarkEvents.registerConversationEnded");
        }
        Entry entry = new Entry(listener);
        LISTENERS.add(entry);
        return entry;
    }

    /**
     * Runs the listeners in registration order, all with the same {@link EndedConversation}, which is built only if a listener
     * is registered, on the server thread, unless the server is shutting down: then none runs, as the handle's finish callbacks
     * are dropped then. A listener that throws anything but a fatal error (see {@link Callbacks}) is logged and skipped: the
     * next one still runs.
     *
     * @param conversation   the conversation that ended
     * @param outcome        how it ended
     * @param dropsCallbacks the handle's own: true while the server shuts down
     */
    static void fire(ConversationHandle conversation, BarkOutcome outcome, BooleanSupplier dropsCallbacks) {
        EventFactory factory = events;
        if (factory == null || LISTENERS.isEmpty() || dropsCallbacks.getAsBoolean()) {
            return; // no listener, as in most worlds, or the server is shutting down
        }
        EndedConversation event = factory.create(conversation, outcome);
        for (Entry entry : LISTENERS) {
            BarkEvents.ConversationEnded listener = entry.listener;
            try {
                listener.ended(event);
            } catch (Throwable e) {
                // As in BeforeSayListeners: only a fatal error goes on.
                Callbacks.rethrowIfFatal(e);
                LOGGER.error("A bark ConversationEnded listener ({}) failed for {}, which ended {}: the other listeners still run",
                        listener.getClass().getName(), conversation.describe(), outcome, e);
            }
        }
    }
}
