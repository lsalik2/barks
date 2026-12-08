package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.EndedConversation;
import org.junit.jupiter.api.Test;

/**
 * The ConversationEnded registry hands every listener of one end the same {@link EndedConversation}, whose getters give the
 * handle and the outcome the end fired with; and it keeps BarkEvents' factory for those events and refuses a different one,
 * with its listener. The registry is global to the JVM, and no other unit test registers ConversationEnded listeners: each
 * test here registers through BarkEvents before anything else, so either may run first.
 */
class ConversationEndedListenersTest {
    private static final UUID PLAYER = UUID.fromString("0000002a-0000-0000-0000-000000000001");

    /** A handle, with no server, for a conversation of PLAYER that ended as it says. */
    private static ConversationHandle conversation(Optional<Identifier> id, BarkOutcome outcome) {
        return ConversationHandle.completed("a conversation", PLAYER, id, new LinkedHashSet<>(), new LinkedHashMap<>(), false, outcome);
    }

    @Test
    void everyListenerGetsOneEventWithTheHandleAndTheOutcome() {
        List<EndedConversation> heard = new ArrayList<>();
        BarkEvents.Registration first = BarkEvents.registerConversationEnded(heard::add);
        BarkEvents.Registration second = BarkEvents.registerConversationEnded(heard::add);
        ConversationHandle smith = conversation(Optional.of(Identifier.fromNamespaceAndPath("mypack", "smith")), BarkOutcome.PLAYER_LEFT);
        ConversationHandle unnamed = conversation(Optional.empty(), BarkOutcome.FINISHED);
        try {
            ConversationEndedListeners.fire(smith, BarkOutcome.PLAYER_LEFT, () -> false);
            assertEquals(2, heard.size(), "each listener heard the end once, got " + heard);
            EndedConversation event = heard.getFirst();
            assertSame(event, heard.get(1), "both listeners get the very same event");
            assertSame(smith, event.conversation(), "the event gives the very handle the end fired with");
            assertEquals(BarkOutcome.PLAYER_LEFT, event.outcome(), "and the outcome it ended with");
            assertEquals("EndedConversation[id=mypack:smith, player=0000002a-0000-0000-0000-000000000001, outcome=PLAYER_LEFT]",
                    event.toString());

            ConversationEndedListeners.fire(unnamed, BarkOutcome.FINISHED, () -> false);
            EndedConversation next = heard.get(2);
            assertSame(unnamed, next.conversation(), "the next end's event gives its own handle");
            assertEquals(BarkOutcome.FINISHED, next.outcome(), "and its own outcome");
            assertEquals("EndedConversation[id=none, player=0000002a-0000-0000-0000-000000000001, outcome=FINISHED]", next.toString());

            ConversationEndedListeners.fire(smith, BarkOutcome.CANCELLED, () -> true);
            assertEquals(4, heard.size(), "an end while the server shuts down reaches no listener, got " + heard);
        } finally {
            first.unregister();
            second.unregister();
        }
    }

    @Test
    void keepsBarkEventsFactoryAndRefusesADifferentOne() {
        List<String> heard = new ArrayList<>();
        BarkEvents.Registration kept = BarkEvents.registerConversationEnded(event -> heard.add("through BarkEvents"));
        ConversationEndedListeners.EventFactory other = (conversation, outcome) -> null;
        try {
            assertThrows(IllegalStateException.class, () -> ConversationEndedListeners.register(event -> heard.add("refused"), other));
            ConversationEndedListeners.fire(conversation(Optional.empty(), BarkOutcome.CANCELLED), BarkOutcome.CANCELLED, () -> false);
            assertEquals(List.of("through BarkEvents"), heard, "the listener with the refused factory was not added");
        } finally {
            kept.unregister();
        }
    }
}
