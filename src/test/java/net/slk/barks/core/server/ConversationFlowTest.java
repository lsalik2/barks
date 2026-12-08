package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkMoment;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

/** A data file's start choices: each is where the conversation starts some time, so none is a moment nothing leads to. */
class ConversationFlowTest {
    /** Collects the warnings the barks logger logs while it is attached. */
    private static final class Log extends AbstractAppender {
        final List<String> warnings = new CopyOnWriteArrayList<>();

        Log() {
            super("ConversationFlowTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            ((Logger) LogManager.getLogger("barks")).addAppender(this);
        }

        void detach() {
            ((Logger) LogManager.getLogger("barks")).removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    /** A conversation of two moments that lead nowhere, starting at one of them. */
    private static BarkConversation.Builder twoStarts(String start) {
        return BarkConversation.builder(start)
                .moment(BarkMoment.builder("again").end().build())
                .moment(BarkMoment.builder("greet").end().build());
    }

    @Test
    void theOtherStartChoicesAreReached() {
        Log log = new Log();
        try {
            twoStarts("again").build();
            assertEquals(1, log.warnings.size(), "built in Java, greet is a moment nothing leads to: " + log.warnings);
            log.warnings.clear();
            ConversationFlow.alsoStartingAt(List.of("again", "greet"), twoStarts("again")::build);
            assertEquals(List.of(), log.warnings, "as a file's start choices, greet is where it starts other times");
            ConversationFlow.alsoStartingAt(List.of("again", "greet"), twoStarts("greet").moment(BarkMoment.builder("lost").end().build())::build);
            assertEquals(1, log.warnings.size(), log.warnings.toString());
            assertTrue(log.warnings.getFirst().contains("[lost]"), "a moment no choice reaches is still warned of, alone: " + log.warnings);
        } finally {
            log.detach();
        }
    }
}
