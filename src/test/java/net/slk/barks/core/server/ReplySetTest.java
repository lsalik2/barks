package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkReply;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.network.ShowRepliesPayload;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A set shows at most {@link ShowRepliesPayload#MAX_REPLIES} replies, as a reader keeps no more: of a longer set, the first
 * 64, and leaving the rest out is logged once for each conversation until the data reloads.
 */
class ReplySetTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Collects the barks logger's warnings while attached, and keeps them from the console. */
    private static final class Log extends AbstractAppender {
        final List<String> warnings = new CopyOnWriteArrayList<>();
        private final Logger barks = (Logger) LogManager.getLogger("barks");
        private final boolean additive = barks.isAdditive();

        Log() {
            super("ReplySetTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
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

    /** That many replies, r0, r1, … in order. */
    private static List<BarkReply> replies(int count) {
        List<BarkReply> replies = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            replies.add(BarkReply.of("r" + i, Component.literal("Reply " + i)));
        }
        return replies;
    }

    @Test
    void aSetShowsItsFirst64RepliesAndSaysSoOnceForEachConversationUntilTheDataReloads() {
        BarksData before = Definitions.current();
        Log log = new Log();
        try {
            Definitions.set(new BarksData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                    List.of(), List.of()));
            List<BarkReply> sixtyFour = replies(64);
            assertSame(sixtyFour, ReplySet.firstShown(sixtyFour, null, "The conversation replysettest:full"),
                    "64 show, all of them");
            assertEquals(List.of(), log.warnings, "and nothing is logged");

            List<BarkReply> seventy = replies(70);
            assertEquals(seventy.subList(0, 64), ReplySet.firstShown(seventy, null, "The conversation replysettest:long"),
                    "the first 64");
            assertEquals(List.of("The conversation replysettest:long offers 70 replies at once, and Barks shows at most 64: the "
                    + "last 6 are left out (logged once until the data reloads)"), log.warnings);
            assertEquals(64, ReplySet.firstShown(replies(80), null, "The conversation replysettest:long").size());
            assertEquals(1, log.warnings.size(), "logged once for the conversation, got " + log.warnings);
            ReplySet.firstShown(seventy, null, "The conversation replysettest:other");
            assertEquals(2, log.warnings.size(), "another conversation is logged of its own, got " + log.warnings);

            Definitions.set(new BarksData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                    List.of(), List.of()));
            ReplySet.firstShown(seventy, null, "The conversation replysettest:long");
            assertEquals(3, log.warnings.size(), "and once more after the data reloads, got " + log.warnings);
        } finally {
            log.detach();
            Definitions.set(before);
        }
    }

    /**
     * A conversation built in Java without an id, run for one player, as the engine starts it: named in the log by its
     * description, which names the player.
     */
    private static SceneRun javaRun(BarkConversation conversation, String player) {
        ConversationFlow flow = new ConversationFlow(conversation, UUID.randomUUID(), ConversationFlow.Hooks.NONE);
        return new SceneRun(null, null, flow, conversation.id(), 1, null, "conversation with " + player + " of ", () -> false,
                OptionalInt.empty());
    }

    @Test
    void theOnceLogKeyOfARunWithNoIdStaysShortWhateverItsRepliesIds() {
        // The once-log keeps its keys until the data reloads, so a key holding every offered id could hold megabytes for a
        // mod whose ids are long. It holds the kind, the count and a hash of the ids instead.
        List<BarkReply> long1 = new ArrayList<>();
        List<BarkReply> long2 = new ArrayList<>();
        for (int i = 0; i < 70; i++) {
            long1.add(BarkReply.of("r" + i + "x".repeat(10_000), Component.literal("Reply " + i)));
            long2.add(BarkReply.of("r" + i + "x".repeat(10_000), Component.literal("Reply " + i)));
        }
        String kind = "Conversations built without an id";
        String key = ReplySet.onceKey(long1, kind, "conversation with Alex of ");
        assertTrue(key.length() < 200, "a short key, got " + key.length() + " characters");
        assertTrue(key.startsWith(kind + " offering 70 replies"), "by kind and count: " + key);
        assertEquals(key, ReplySet.onceKey(long2, kind, "conversation with Steve of "), "the same ids, the same key");
        assertTrue(!key.equals(ReplySet.onceKey(replies(70), kind, "conversation with Alex of ")), "other ids, another key");
        List<BarkReply> joined = new ArrayList<>(replies(69));
        joined.add(BarkReply.of("r69r70", Component.literal("Reply")));
        List<BarkReply> split = new ArrayList<>(replies(69));
        split.add(BarkReply.of("r69", Component.literal("Reply")));
        split.add(BarkReply.of("r70", Component.literal("Reply")));
        assertTrue(!ReplySet.onceKey(joined.subList(0, 70), kind, "").equals(ReplySet.onceKey(split.subList(0, 70), kind, "")),
                "ids are kept apart, so r69r70 isn't r69 then r70");
        assertEquals("replysettest:file", ReplySet.onceKey(long1, null, "replysettest:file"), "a run with an id: its name");
    }

    @Test
    void twoPlayersRunsOfAConversationWithNoIdOfferingTheSameRepliesAreLoggedOnceUntilTheDataReloads() {
        // Named for each player, the runs of a conversation built without an id would fill the once-log, which keeps 256
        // keys, and silence a data file's warning until the data reloads. They are known by their kind and the replies they
        // offer, the player left out, and the warning says it covers them all.
        BarkConversation built = BarkConversation.builder("greet").moment(BarkMoment.builder("greet").end().build()).build();
        SceneRun alex = javaRun(built, "Alex");
        SceneRun steve = javaRun(built, "Steve");
        assertTrue(alex.logName().contains("Alex") && steve.logName().contains("Steve"), "each is named with its player: "
                + alex.logName() + ", " + steve.logName());
        assertEquals("Conversations built without an id", alex.logKind());
        assertEquals(alex.logKind(), steve.logKind(), "one kind for both");
        SceneRun fromFile = javaRun(BarkConversation.builder("greet").id(Identifier.parse("replysettest:file"))
                .moment(BarkMoment.builder("greet").end().build()).build(), "Alex");
        assertEquals(null, fromFile.logKind(), "a conversation with an id is known by its name, its id");

        BarksData before = Definitions.current();
        Log log = new Log();
        try {
            Definitions.set(new BarksData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(),
                    List.of(), List.of()));
            List<BarkReply> seventy = replies(70);
            ReplySet.firstShown(seventy, alex.logKind(), alex.logName());
            ReplySet.firstShown(replies(70), steve.logKind(), steve.logName());
            assertEquals(1, log.warnings.size(), "logged once for both players, got " + log.warnings);
            String warning = log.warnings.getFirst();
            assertTrue(warning.startsWith("Conversations built without an id that offer the same 70 replies at once show at most "
                    + "64: the last 6 are left out (logged once for all of them, whatever player they are for, until the data "
                    + "reloads; first: " + alex.logName()), "it says it covers them all: " + warning);
            ReplySet.firstShown(replies(80), steve.logKind(), steve.logName());
            assertEquals(2, log.warnings.size(), "one offering other replies is logged of its own, got " + log.warnings);
            ReplySet.firstShown(seventy, fromFile.logKind(), fromFile.logName());
            assertEquals(3, log.warnings.size(), "and so is a conversation with an id, got " + log.warnings);
            assertTrue(log.warnings.getLast().startsWith(fromFile.logName() + " offers 70 replies"),
                    "by its name: " + log.warnings);
        } finally {
            log.detach();
            Definitions.set(before);
        }
    }
}
