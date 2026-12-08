package net.slk.barks.core.server;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkPick;
import net.slk.barks.core.Callbacks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the {@link BarkEvents.Picked} listeners and runs them. Only a scene's run, in this package, fires the event, as it
 * takes an accepted pick (see {@link SceneRun#picked}).
 */
public final class PickListeners {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final List<Entry> LISTENERS = new CopyOnWriteArrayList<>();

    private PickListeners() {}

    /** One registration. It has no {@code equals}, so removing it from the list matches this very entry and no other. */
    private static final class Entry implements BarkEvents.Registration {
        final BarkEvents.Picked listener;

        Entry(BarkEvents.Picked listener) {
            this.listener = listener;
        }

        @Override
        public void unregister() {
            LISTENERS.remove(this);
        }
    }

    /**
     * Adds a listener after the existing ones.
     *
     * @param listener the listener
     * @return the registration, to remove this listener again
     * @throws NullPointerException if {@code listener} is null
     */
    public static BarkEvents.Registration register(BarkEvents.Picked listener) {
        Entry entry = new Entry(Objects.requireNonNull(listener, "listener"));
        LISTENERS.add(entry);
        return entry;
    }

    /**
     * Runs the listeners in registration order, all with the same pick. A listener that throws anything but a fatal error (see
     * {@link Callbacks}) is logged and skipped: the next one still runs.
     *
     * @param pick the accepted pick
     */
    static void fire(BarkPick pick) {
        for (Entry entry : LISTENERS) {
            BarkEvents.Picked listener = entry.listener;
            try {
                listener.picked(pick);
            } catch (Throwable e) {
                // As in BeforeSayListeners: only a fatal error goes on.
                Callbacks.rethrowIfFatal(e);
                LOGGER.error("A bark Picked listener ({}) failed for {}: the other listeners still run", listener.getClass().getName(), pick, e);
            }
        }
    }
}
