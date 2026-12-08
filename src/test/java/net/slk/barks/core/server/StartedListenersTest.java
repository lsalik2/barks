package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEvents;
import org.junit.jupiter.api.Test;

/**
 * The Started registry keeps the first line factory and refuses a different one, with its listener, so no code but
 * BarkEvents decides how lines are built; and a listener that throws an error stops none after it. The registry is global to
 * the JVM, and no other unit test registers Started listeners: both tests here register with the one factory, so either may
 * run first.
 */
class StartedListenersTest {
    /** The factory both tests register with, as the first one registered is kept for the JVM. */
    private static final StartedListeners.LineFactory FIRST = (speaker, bark, handle, bubbleViewers, chatViewers, scene) -> null;

    @Test
    void keepsTheFirstFactoryAndRefusesADifferentOne() {
        List<String> heard = new ArrayList<>();
        StartedListeners.LineFactory other = (speaker, bark, handle, bubbleViewers, chatViewers, scene) -> null;
        StartedListeners.register(line -> heard.add("first"), FIRST);
        StartedListeners.register(line -> heard.add("same factory"), FIRST);
        assertThrows(IllegalStateException.class, () -> StartedListeners.register(line -> heard.add("refused"), other));

        StartedListeners.fire(null, null, null, List.of(), List.of(), null);
        assertEquals(List.of("first", "same factory"), heard, "the listener with the refused factory was not added");
    }

    @Test
    void aListenerThrowingAnErrorDoesNotStopTheNext() {
        List<String> heard = new ArrayList<>();
        BarkEvents.Registration throwing = StartedListeners.register(line -> {
            throw new AssertionError("boom");
        }, FIRST);
        BarkEvents.Registration next = StartedListeners.register(line -> heard.add("next"), FIRST);
        Bark bark = Bark.of(Component.literal("x")).build();
        try {
            assertDoesNotThrow(() -> StartedListeners.fire(null, bark, null, List.of(), List.of(), null));
            assertEquals(List.of("next"), heard, "the listener after the one that threw still ran");
        } finally {
            throwing.unregister();
            next.unregister();
        }
    }
}
