package net.slk.barks.core.server;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the {@link BarkEvents.BeforeSay} listeners and runs them, telling them which scene the line is for while they run (see
 * {@link #scene()}).
 */
public final class BeforeSayListeners {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final List<Entry> LISTENERS = new CopyOnWriteArrayList<>();
    /**
     * The scene of the line the listeners run for, bound by {@link #fire} for the listeners' calls: empty for a line said
     * outside one, so a line said from inside a listener, whose own listeners run nested, isn't taken for the outer line's.
     */
    private static final ScopedValue<Optional<BarkSceneHandle>> SCENE = ScopedValue.newInstance();
    /** The listener classes already warned about changing a scene line's audience, range or interrupt: one warning each. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private BeforeSayListeners() {}

    /** One registration. It has no {@code equals}, so removing it from the list matches this very entry and no other. */
    private static final class Entry implements BarkEvents.Registration {
        final BarkEvents.BeforeSay listener;

        Entry(BarkEvents.BeforeSay listener) {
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
    public static BarkEvents.Registration register(BarkEvents.BeforeSay listener) {
        Entry entry = new Entry(Objects.requireNonNull(listener, "listener"));
        LISTENERS.add(entry);
        return entry;
    }

    /**
     * Gives the scene of the line the listeners are running for, as {@link BarkEvents.BeforeSay#scene()} tells a listener.
     *
     * @return the scene, or empty for a line said outside one, and outside {@link #fire}
     */
    public static Optional<BarkSceneHandle> scene() {
        return SCENE.orElse(Optional.empty());
    }

    /**
     * Runs the listeners in registration order. Each one sees the bark the previous one returned. A listener that throws
     * anything but a fatal error (see {@link Callbacks}) is logged and skipped: the next one sees the bark it was given.
     *
     * <p>A scene decides its lines' audience, range and {@code interrupt()}: on a scene's line, a listener's changes to those
     * are undone at once, with one warning per listener class, and its other changes stay. So a listener that sets a range on
     * every line doesn't break scenes.
     *
     * <p>While they run, {@link #scene()} gives the scene, for {@link BarkEvents.BeforeSay#scene()}.
     *
     * @param speaker who or what speaks
     * @param bark    the bark about to be said; a scene's line has the scene's audience and range
     * @param scene   the handle of the scene the bark is a line of, or null for a line said outside one
     * @return the final bark, or null if a listener cancelled it
     */
    public static @Nullable Bark fire(BarkSpeaker speaker, Bark bark, @Nullable BarkSceneHandle scene) {
        return ScopedValue.where(SCENE, Optional.ofNullable(scene)).call(() -> runListeners(speaker, bark, scene != null));
    }

    /** Runs the listeners, as {@link #fire} describes: {@code inScene} tells whether the bark is a scene's line. */
    private static @Nullable Bark runListeners(BarkSpeaker speaker, Bark bark, boolean inScene) {
        Bark current = bark;
        for (Entry entry : LISTENERS) {
            BarkEvents.BeforeSay listener = entry.listener;
            Bark next;
            try {
                next = listener.beforeSay(speaker, current);
            } catch (Throwable e) {
                // Any exception or error a listener throws is logged, as Callbacks says: only a fatal error goes on.
                Callbacks.rethrowIfFatal(e);
                LOGGER.error("A bark BeforeSay listener ({}) failed for {}, line \"{}\": the line goes on without it",
                        listener == null ? "null" : listener.getClass().getName(), speaker, current.text().getString(), e);
                continue;
            }
            if (next == null) {
                return null;
            }
            if (inScene && changesWhatTheSceneDecides(current, next)) {
                if (WARNED.add(listener.getClass().getName())) {
                    LOGGER.warn("A bark BeforeSay listener ({}) changed the audience, range or interrupt of a scene's line, for {}, line \"{}\": "
                            + "the scene decides those, so the changes are undone, here and from now on", listener.getClass().getName(), speaker,
                            current.text().getString());
                }
                next = keepWhatTheSceneDecides(next, current);
            }
            current = next;
        }
        return current;
    }

    private static boolean changesWhatTheSceneDecides(Bark before, Bark after) {
        return !before.audience().equals(after.audience()) || !before.range().equals(after.range()) || before.interrupt() != after.interrupt();
    }

    /**
     * The changed bark with the scene's audience, range and interrupt back: built anew, as a builder can't take an audience or
     * a range away, with every other option of the changed bark. An option added to {@link Bark} must be copied here too
     * (BeforeSayListenersTest sets every one).
     */
    private static Bark keepWhatTheSceneDecides(Bark changed, Bark scene) {
        Bark.Builder kept = Bark.of(changed.text()).shape(changed.shape()).emotion(changed.emotion()).thinking(changed.thinkingTicks())
                .alsoInChat(changed.alsoInChat()).interrupt(scene.interrupt());
        changed.voice().ifPresent(kept::voice);
        changed.typingSpeed().ifPresent(kept::typingSpeed);
        changed.durationTicks().ifPresent(kept::duration);
        changed.speakerName().ifPresent(kept::speakerName);
        changed.tint().ifPresent(kept::tint);
        changed.skin().ifPresent(kept::skin);
        scene.range().ifPresent(kept::range);
        scene.audience().ifPresent(kept::audience);
        return kept.build();
    }
}
