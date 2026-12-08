package net.slk.barks.core.server;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.StartedLine;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the {@link BarkEvents.Started} listeners and runs them.
 *
 * <p>{@link StartedLine}'s constructor is package-private, so only the api package can build one. {@link BarkEvents} hands
 * over its factory with each listener it registers. The first factory is kept and any different one is refused, so other code
 * can't swap in its own. Only the engine, in this package, can fire the event.
 */
public final class StartedListeners {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final List<Entry> LISTENERS = new CopyOnWriteArrayList<>();
    /** Builds the lines the listeners get: set once, before the first listener is added, so a listener is never without it. */
    private static volatile @Nullable LineFactory lines;

    private StartedListeners() {}

    /** One registration. It has no {@code equals}, so removing it from the list matches this very entry and no other. */
    private static final class Entry implements BarkEvents.Registration {
        final BarkEvents.Started listener;

        Entry(BarkEvents.Started listener) {
            this.listener = listener;
        }

        @Override
        public void unregister() {
            LISTENERS.remove(this);
        }
    }

    /** Builds a {@link StartedLine}: {@link BarkEvents} holds the one that can, as its constructor is package-private. */
    @FunctionalInterface
    public interface LineFactory {
        /**
         * Builds a started line.
         *
         * @param speaker       who or what speaks
         * @param bark          the bark that started
         * @param handle        its handle
         * @param bubbleViewers the players sent the bubble
         * @param chatViewers   the players sent the chat line
         * @param scene         the scene the line is a turn of, or null for a line that isn't in one
         * @return the line, for the listeners
         */
        StartedLine create(BarkSpeaker speaker, Bark bark, BarkHandle handle, List<ServerPlayer> bubbleViewers, List<ServerPlayer> chatViewers,
                @Nullable BarkSceneHandle scene);
    }

    /**
     * Adds a listener after the existing ones. The first call sets the factory; later calls must pass the same one.
     *
     * @param listener the listener
     * @param factory  builds the lines the listeners get
     * @return the registration, to remove this listener again
     * @throws NullPointerException  if {@code listener} or {@code factory} is null
     * @throws IllegalStateException if another factory was set first; the listener is not added
     */
    public static synchronized BarkEvents.Registration register(BarkEvents.Started listener, LineFactory factory) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(factory, "factory");
        LineFactory current = lines;
        if (current == null) {
            lines = factory;
        } else if (current != factory) {
            throw new IllegalStateException("Started lines are built by BarkEvents' factory: register Started listeners with BarkEvents.registerStarted");
        }
        Entry entry = new Entry(listener);
        LISTENERS.add(entry);
        return entry;
    }

    /**
     * Runs the listeners in registration order, all with the same line, which is built only if a listener is registered. A
     * listener that throws anything but a fatal error (see {@link Callbacks}) is logged and skipped: the next one still runs. A
     * listener that ends the line or starts another runs a nested engine pass, whose event reaches every listener before the
     * later listeners here get this one.
     *
     * @param speaker       who or what speaks
     * @param bark          the bark that started, as the BeforeSay listeners left it
     * @param handle        its handle
     * @param bubbleViewers the players sent the bubble
     * @param chatViewers   the players sent the chat line
     * @param scene         the scene the line is a turn of, or null for a line that isn't in one
     */
    static void fire(BarkSpeaker speaker, Bark bark, BarkHandle handle, List<ServerPlayer> bubbleViewers, List<ServerPlayer> chatViewers,
            @Nullable BarkSceneHandle scene) {
        LineFactory factory = lines;
        if (factory == null) {
            return; // no listener
        }
        StartedLine line = factory.create(speaker, bark, handle, bubbleViewers, chatViewers, scene);
        for (Entry entry : LISTENERS) {
            BarkEvents.Started listener = entry.listener;
            try {
                listener.started(line);
            } catch (Throwable e) {
                // As in BeforeSayListeners: only a fatal error goes on.
                Callbacks.rethrowIfFatal(e);
                LOGGER.error("A bark Started listener ({}) failed for {}, line \"{}\": the other listeners still run",
                        listener.getClass().getName(), speaker, bark.text().getString(), e);
            }
        }
    }
}
