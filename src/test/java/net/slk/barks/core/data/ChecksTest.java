package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.core.data.CheckSpec.Condition;
import net.slk.barks.core.data.CheckSpec.Not;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A file's checks as they run: a mod's condition that throws, an exception or an error that fails to link as one touching a
 * missing optional mod does, doesn't hold, and is logged once for each check until the data reloads.
 */
class ChecksTest {
    private static final Identifier LINKAGE = Identifier.fromNamespaceAndPath("checkstest", "linkage");
    private static final Identifier THROWS = Identifier.fromNamespaceAndPath("checkstest", "throws");

    /** A linkage error with no stack trace, as a condition touching a mod that isn't there throws. */
    private static final class Missing extends NoClassDefFoundError {
        Missing() {
            super("a deliberately missing class (ChecksTest)");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** An exception with no stack trace, as a broken condition throws. */
    private static final class Broken extends IllegalStateException {
        Broken() {
            super("a deliberately failing condition (ChecksTest)");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** Collects the barks logger's warnings while attached, and keeps them from the console. */
    private static final class Log extends AbstractAppender {
        final List<String> warnings = new CopyOnWriteArrayList<>();
        private final Logger barks = (Logger) LogManager.getLogger("barks");
        private final boolean additive = barks.isAdditive();

        Log() {
            super("ChecksTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            barks.addAppender(this);
            barks.setAdditive(false);
        }

        void detach() {
            barks.setAdditive(additive);
            barks.removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BarkConditions.register(LINKAGE, player -> {
            throw new Missing();
        });
        BarkConditions.register(THROWS, player -> {
            throw new Broken();
        });
    }

    /** The checks of a field, about no player or NPC: the conditions here ask nothing of either before they throw. */
    private static CheckContext at(String where) {
        return new CheckContext(null, null, Map.of(), where);
    }

    @Test
    void aConditionThatThrowsDoesNotHoldAndIsLoggedOnce() {
        BarksData before = Definitions.current();
        Log log = new Log();
        try {
            List<CheckSpec> linkage = List.of(new Condition(LINKAGE));
            CheckContext trigger = at("checkstest:near (pack \"file/checkstest\"): checks");
            assertFalse(Checks.all(linkage, trigger), "a condition that fails to link doesn't hold, and doesn't get out");
            assertFalse(Checks.all(linkage, trigger), "nor the next time");
            assertEquals(1, log.warnings.size(), "it is logged once, got " + log.warnings);
            assertTrue(log.warnings.getFirst().contains("checkstest:near (pack \"file/checkstest\"): checks[0]")
                    && log.warnings.getFirst().contains("condition " + LINKAGE), "naming where it was written and what, got "
                    + log.warnings.getFirst());

            assertFalse(Checks.all(List.of(new Not(new Condition(THROWS))), trigger), "one that throws an exception doesn't hold, "
                    + "and nor does the not of it");
            assertFalse(Checks.all(linkage, at("checkstest:other: checks")), "in another file");
            assertFalse(Checks.all(linkage, at("checkstest:other: lines[0].checks")), "in another field");
            assertEquals(4, log.warnings.size(), "another check, or one written elsewhere, is logged once of its own, got "
                    + log.warnings);
            assertTrue(log.warnings.get(1).contains("condition " + THROWS), "the one inside the not is named, got " + log.warnings.get(1));

            Definitions.set(new BarksData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                    List.of(), List.of()));
            assertFalse(Checks.all(linkage, trigger));
            assertEquals(5, log.warnings.size(), "and once more after the data reloads, got " + log.warnings);
        } finally {
            log.detach();
            Definitions.set(before);
        }
    }
}
