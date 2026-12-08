package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A mod's text is tried as it will be sent, on the server thread: one vanilla can't encode, such as a translation with a
 * {@code Duration} argument, would otherwise fail on the netty thread and disconnect the player it goes to.
 */
class SendableTest {
    private static RegistryAccess registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    /** Collects the errors the barks logger logs while it is attached, and what was thrown with each, or null. */
    private static final class Log extends AbstractAppender {
        final List<String> errors = new CopyOnWriteArrayList<>();
        final List<Throwable> thrown = new CopyOnWriteArrayList<>();

        Log() {
            super("SendableTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            ((Logger) LogManager.getLogger("barks")).addAppender(this);
        }

        void detach() {
            ((Logger) LogManager.getLogger("barks")).removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                errors.add(event.getMessage().getFormattedMessage());
                thrown.add(event.getThrown() == null ? new AssertionError("nothing thrown") : event.getThrown());
            }
        }
    }

    @Test
    void aDurationArgumentDoesNotEncode() {
        assertFalse(Sendable.encodes(Component.translatable("x.y", Duration.ofMinutes(5)), registries),
                "a translation's argument must be a text, a string, a number or a boolean");
        assertTrue(Sendable.encodes(Component.literal("hi"), registries), "plain text encodes");
    }

    @Test
    void aTranslationWithAllowedArgumentsIsSentAsItIs() {
        Component allowed = Component.translatable("x.y", "a", 3, true);
        assertSame(allowed, Sendable.orPlain(allowed, registries, "a test's translation"), "a string, a number and a boolean are allowed");
        Component literal = Component.literal("hi");
        assertSame(literal, Sendable.orPlain(literal, registries, "a test's literal"));
    }

    @Test
    void aBadTextFallsBackToItsPlainString() {
        Component bad = Component.translatable("x.y", Duration.ofMinutes(5));
        assertEquals(Component.literal(bad.getString()), Sendable.orPlain(bad, registries, "a test's bad text"));
        Component worded = Component.translatableWithFallback("x.y", "Back in %s", Duration.ofMinutes(5));
        Component sent = Sendable.orPlain(worded, registries, "a test's bad text");
        assertEquals(Component.literal("Back in PT5M"), sent, "the words keep the argument, as the server writes it");
        assertTrue(Sendable.encodes(sent, registries), "and they can be sent");
    }

    @Test
    void aBadTextIsLoggedOnceForEachWhat() {
        Log log = new Log();
        try {
            String what = "a test's line " + UUID.randomUUID();
            String other = "a test's name " + UUID.randomUUID();
            Component bad = Component.translatableWithFallback("x.y", "%s " + "a".repeat(100), Duration.ofMinutes(5));
            Sendable.orPlain(bad, registries, what);
            Sendable.orPlain(bad, registries, what);
            Sendable.orPlain(bad, registries, other);
            assertEquals(2, log.errors.size(), "one error for each what, got " + log.errors);
            String first = log.errors.getFirst();
            String words = bad.getString();
            assertTrue(first.contains(what), "it names what can't be sent: " + first);
            assertTrue(first.contains(words.substring(0, 80)) && !first.contains(words.substring(0, 81)),
                    "with the text's first 80 characters: " + first);
            assertTrue(first.contains("text, strings, numbers or booleans"), "and says what a translation's arguments must be: " + first);
            assertTrue(log.errors.get(1).contains(other), "another what is logged too: " + log.errors.get(1));
        } finally {
            log.detach();
        }
    }

    /**
     * Each text that can't be sent is logged once, with what its encode threw: a second mod's bad line gets its own error,
     * and the same line again gets none.
     */
    @Test
    void aBadTextIsLoggedOnceForEachText() {
        Log log = new Log();
        try {
            String what = "a test's line " + UUID.randomUUID();
            Component first = Component.translatable("barks_test.first." + UUID.randomUUID(), Duration.ofMinutes(5));
            Component second = Component.translatable("barks_test.second." + UUID.randomUUID(), Duration.ofMinutes(5));
            Sendable.orPlain(first, registries, what);
            Sendable.orPlain(second, registries, what);
            assertEquals(2, log.errors.size(), "two different texts are logged once each, got " + log.errors);
            Sendable.orPlain(first, registries, what);
            Sendable.orPlain(Component.translatable(((TranslatableContents) first.getContents()).getKey(), Duration.ofHours(2)),
                    registries, what);
            assertEquals(2, log.errors.size(), "the same translation again, whatever its argument, isn't, got " + log.errors);
            assertTrue(log.thrown.stream().allMatch(RuntimeException.class::isInstance),
                    "each error carries what the encode threw, got " + log.thrown);
        } finally {
            log.detach();
        }
    }

    /** A text too long to send even as its plain words is cut to its first 4096 code points and an ellipsis. */
    @Test
    void aTextTooLongEvenAsPlainWordsIsCut() {
        Log log = new Log();
        try {
            Component huge = Component.literal("a".repeat(70_000));
            assertFalse(Sendable.encodes(huge, registries), "70,000 letters are too long to send");
            Component sent = Sendable.orPlain(huge, registries, "a test's huge line " + UUID.randomUUID());
            assertTrue(Sendable.encodes(sent, registries), "what is sent instead can be sent");
            String words = sent.getString();
            assertEquals(Sendable.MAX_PLAIN_LENGTH + 1, words.codePointCount(0, words.length()), "4096 letters and an ellipsis");
            assertEquals("a".repeat(Sendable.MAX_PLAIN_LENGTH) + "…", words);
            assertEquals(1, log.errors.size(), "it is logged as any text that can't be sent, got " + log.errors);
            assertTrue(log.errors.getFirst().contains("cut to its first 4096 characters"), "saying it is cut: " + log.errors);
        } finally {
            log.detach();
        }
    }

    /**
     * A text is told from another by the first translation in it, depth first, so words around a translation, and a countdown's
     * value in it, don't make each value a text of its own: a mod's "Back in " and a translation with a Duration logs once.
     */
    @Test
    void aTranslationInsideALiteralIsLoggedOnceWhateverItsArgument() {
        Log log = new Log();
        try {
            String what = "a test's countdown " + UUID.randomUUID();
            String key = "barks_test.countdown." + UUID.randomUUID();
            // With a fallback of "%s", as the mod's translation would have, the words show each value.
            Component one = Component.literal("Back in ").append(Component.translatableWithFallback(key, "%s", Duration.ofMinutes(1)));
            Component two = Component.literal("Back in ").append(Component.translatableWithFallback(key, "%s", Duration.ofMinutes(2)));
            assertEquals("Back in PT1M", one.getString());
            assertEquals("Back in PT2M", two.getString());
            assertEquals(Component.literal(one.getString()), Sendable.orPlain(one, registries, what));
            assertEquals(Component.literal(two.getString()), Sendable.orPlain(two, registries, what));
            assertEquals(1, log.errors.size(), "the two values log once between them, got " + log.errors);
            Component deeper = Component.literal("Back ").append(Component.literal("in ").append(Component.translatableWithFallback(key,
                    "%s", Duration.ofMinutes(3))));
            Sendable.orPlain(deeper, registries, what);
            assertEquals(1, log.errors.size(), "and so does the translation a sibling deeper, got " + log.errors);
        } finally {
            log.detach();
        }
    }

    /**
     * The log of texts that can't be sent stops at 256 of them, saying so once; every later text still falls back. The test
     * fills the set from empty, and empties it again as it ends, so the other tests are still logged.
     */
    @Test
    void theLogStopsAt256TextsAndSaysSoOnce() {
        Sendable.forgetWarnings();
        Log log = new Log();
        try {
            String what = "a test's flood " + UUID.randomUUID();
            for (int i = 0; i < 300; i++) {
                Component bad = Component.translatable("barks_test.flood." + i, Duration.ofMinutes(i));
                assertEquals(Component.literal(bad.getString()), Sendable.orPlain(bad, registries, what), "text " + i + " falls back");
            }
            String closing = "Barks has logged 256 texts it can't send and logs no more of them this session";
            assertEquals(257, log.errors.size(), "256 texts and the closing line, got " + log.errors.size());
            assertEquals(1, log.errors.stream().filter(closing::equals).count(), "the closing line is logged once");
            assertEquals(closing, log.errors.getLast(), "after the 256th text");
            Component later = Component.literal("x").append(Component.translatable("barks_test.flood.later", Duration.ofMinutes(1)));
            assertEquals(Component.literal("xbarks_test.flood.later"), Sendable.orPlain(later, registries, "a test's later text"),
                    "a later text still falls back");
            assertEquals(257, log.errors.size(), "unlogged, got " + log.errors.size());
        } finally {
            log.detach();
            Sendable.forgetWarnings();
        }
    }
}
