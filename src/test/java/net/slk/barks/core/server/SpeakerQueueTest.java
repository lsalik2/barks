package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.core.server.SpeakerQueue.Ended;
import net.slk.barks.core.server.SpeakerQueue.Entry;
import org.junit.jupiter.api.Test;

class SpeakerQueueTest {
    private final SpeakerQueue<String> queue = new SpeakerQueue<>();
    private final List<Ended<String>> ended = new ArrayList<>();

    private Optional<String> tick(long now) {
        ended.clear();
        return queue.tick(now, ended);
    }

    private static Entry<String> line(String s, int turn) { return new Entry<>(s, turn, false); }

    @Test void firstLineStartsOnTheNextTick() {
        queue.add(line("A", 10));
        assertEquals(Optional.of("A"), tick(0));
        assertEquals(Optional.of("A"), queue.current());
    }

    @Test void lineFinishesWhenItsTurnEnds() {
        queue.add(line("A", 10));
        tick(0);
        tick(9);
        assertTrue(ended.isEmpty());
        tick(10);
        assertEquals(List.of(new Ended<>("A", BarkOutcome.FINISHED)), ended);
        assertTrue(queue.isEmpty());
    }

    @Test void nextLineWaitsForTheGap() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        for (long t = 10; t <= 14; t++) {
            assertEquals(Optional.empty(), tick(t));
        }
        assertEquals(Optional.of("B"), tick(15));
    }

    @Test void interruptEndsCurrentAndDropsQueued() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        List<Ended<String>> result = queue.add(new Entry<>("C", 10, true));
        assertEquals(List.of(new Ended<>("A", BarkOutcome.INTERRUPTED), new Ended<>("B", BarkOutcome.INTERRUPTED)), result);
        assertEquals(Optional.of("C"), tick(1));
    }

    @Test void cancelQueuedLeavesCurrentPlaying() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        assertEquals(Optional.of(new Ended<>("B", BarkOutcome.CANCELLED)), queue.cancel("B"));
        assertEquals(Optional.of("A"), queue.current());
    }

    @Test void cancelCurrentStartsNextWithoutGap() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        assertEquals(Optional.of(new Ended<>("A", BarkOutcome.CANCELLED)), queue.cancel("A"));
        assertEquals(Optional.of("B"), tick(3));
    }

    @Test void cancelUnknownLineDoesNothing() {
        assertEquals(Optional.empty(), queue.cancel("Z"));
    }

    @Test void retimeChangesTheCurrentLinesTurn() {
        queue.add(line("A", 100));
        tick(0);
        assertTrue(queue.retime("A", 150));
        tick(120);
        assertTrue(ended.isEmpty());
        tick(149);
        assertTrue(ended.isEmpty());
        tick(150);
        assertEquals(List.of(new Ended<>("A", BarkOutcome.FINISHED)), ended);
    }

    @Test void retimeOfALineThatIsNotCurrentDoesNothing() {
        assertFalse(queue.retime("A", 150), "nothing is current");
        queue.add(line("A", 100));
        queue.add(line("B", 50));
        tick(0);
        assertFalse(queue.retime("B", 10), "a queued line is not current");
        assertFalse(queue.retime("Z", 10), "an unknown line is not current");
        assertFalse(queue.retime(twin(), 10), "an equal line is not the current one");
        tick(99);
        assertTrue(ended.isEmpty());
        tick(100);
        assertEquals(List.of(new Ended<>("A", BarkOutcome.FINISHED)), ended);
        assertEquals(Optional.of("B"), tick(105));
        tick(154);
        assertTrue(ended.isEmpty());
        tick(155);
        assertEquals(List.of(new Ended<>("B", BarkOutcome.FINISHED)), ended);
    }

    @Test void clearEndsEverythingWithTheGivenOutcome() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        assertEquals(List.of(new Ended<>("A", BarkOutcome.SPEAKER_GONE), new Ended<>("B", BarkOutcome.SPEAKER_GONE)),
                queue.clear(BarkOutcome.SPEAKER_GONE));
        assertTrue(queue.isEmpty());
    }

    @SuppressWarnings("StringOperationCanBeSimplified")
    private static String twin() { return new String("A"); }

    @Test void cancelQueuedTwinLeavesEqualCurrentPlaying() {
        String first = twin(), second = twin();
        queue.add(line(first, 10));
        queue.add(line(second, 10));
        tick(0);
        Optional<Ended<String>> result = queue.cancel(second);
        assertTrue(result.isPresent());
        assertTrue(result.get().line() == second);
        assertEquals(BarkOutcome.CANCELLED, result.get().outcome());
        assertTrue(queue.current().get() == first);
    }

    @Test void cancelCurrentTwinKeepsEqualQueuedLine() {
        String first = twin(), second = twin();
        queue.add(line(first, 10));
        queue.add(line(second, 10));
        tick(0);
        assertTrue(queue.cancel(first).get().line() == first);
        assertTrue(tick(1).get() == second);
    }

    @Test void cancellingSecondQueuedTwinLeavesTheFirstQueued() {
        String current = "X", first = twin(), second = twin();
        queue.add(line(current, 10));
        queue.add(line(first, 10));
        queue.add(line(second, 10));
        tick(0);
        assertTrue(queue.cancel(second).get().line() == second);
        queue.cancel(current);
        assertTrue(tick(1).get() == first);
    }

    /** A scene holds its speakers' queues: the line playing finishes, and the next waits until the queue is let go. */
    @Test void aHeldQueueStartsNothingNew() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        queue.hold(true);
        tick(10);
        assertEquals(List.of(new Ended<>("A", BarkOutcome.FINISHED)), ended, "the current line still finishes");
        for (long t = 11; t <= 30; t++) {
            assertEquals(Optional.empty(), tick(t), "but nothing new starts, at tick " + t);
        }
        queue.hold(false);
        assertEquals(Optional.of("B"), tick(31), "once let go, the next line starts on that tick");
    }

    @Test void aLineAddedToAHeldQueueWaits() {
        queue.hold(true);
        queue.add(line("A", 10));
        assertEquals(Optional.empty(), tick(0));
        assertFalse(queue.isEmpty(), "the line is queued");
        assertFalse(queue.busy(), "but the queue isn't busy with it: it hasn't started");
        queue.hold(false);
        assertEquals(Optional.of("A"), tick(1));
    }

    /** A part of a line cut by {@code <next>} after its first: it continues the line before it. */
    private static Entry<String> part(String s, int turn) { return new Entry<>(s, turn, false, true); }

    /**
     * A scene holds the queue of a speaker part-way through a line in parts: the line plays to its end, its next part starting
     * the gap after the one before as ever, and the queue is busy with it all along, the gap included. Then nothing new starts
     * until the queue is let go.
     */
    @Test void aHeldQueuePlaysTheRestOfALineInParts() {
        queue.add(line("A0", 10));
        queue.add(part("A1", 10));
        queue.add(line("B", 10));
        assertFalse(queue.busy(), "an idle queue isn't busy");
        tick(0);
        queue.hold(true);
        assertTrue(queue.busy(), "busy with the line's first part");
        tick(10);
        assertEquals(List.of(new Ended<>("A0", BarkOutcome.FINISHED)), ended, "the first part finishes");
        for (long t = 11; t <= 14; t++) {
            assertEquals(Optional.empty(), tick(t), "the gap after it, at tick " + t);
            assertTrue(queue.busy(), "where the queue is still busy with the line, at tick " + t);
        }
        assertEquals(Optional.of("A1"), tick(15), "the next part starts after the gap, though the queue is held");
        tick(25);
        assertEquals(List.of(new Ended<>("A1", BarkOutcome.FINISHED)), ended, "and finishes");
        assertFalse(queue.busy(), "once the line's last part is over, the queue is no longer busy");
        for (long t = 26; t <= 40; t++) {
            assertEquals(Optional.empty(), tick(t), "and nothing new starts, at tick " + t);
        }
        queue.hold(false);
        assertEquals(Optional.of("B"), tick(41), "until the queue is let go");
    }

    /** A held queue starts no line that hasn't started, even one in parts: only the rest of the line already playing. */
    @Test void aHeldQueueStartsNoLineInPartsThatHasNotStarted() {
        queue.hold(true);
        queue.add(line("A0", 10));
        queue.add(part("A1", 10));
        for (long t = 0; t <= 20; t++) {
            assertEquals(Optional.empty(), tick(t), "nothing starts, at tick " + t);
        }
        assertFalse(queue.busy(), "and the queue isn't busy");
    }

    /** The engine ends a block's line as SPEAKER_GONE when its block is broken: the next line then starts at once, with no gap. */
    @Test void endingALineGivesItsOutcomeAndTheNextStartsAtOnce() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        tick(0);
        assertEquals(Optional.of(new Ended<>("A", BarkOutcome.SPEAKER_GONE)), queue.end("A", BarkOutcome.SPEAKER_GONE));
        assertEquals(Optional.of("B"), tick(1));
        assertEquals(Optional.of(new Ended<>("B", BarkOutcome.SPEAKER_GONE)), queue.end("B", BarkOutcome.SPEAKER_GONE),
                "a line just started can be ended as well");
        assertEquals(Optional.empty(), queue.end("B", BarkOutcome.SPEAKER_GONE), "a line that already ended can't be ended again");
        assertTrue(queue.isEmpty());
    }

    /** Lines the engine says wait aside, as players in private copies would be their only readers. */
    private final java.util.Set<String> aside = new java.util.HashSet<>();
    /** The lines the engine was asked about, in order. */
    private final List<String> asked = new ArrayList<>();

    private Optional<String> tickAside(long now) {
        ended.clear();
        return queue.tick(now, ended, line -> {
            asked.add(line);
            return aside.contains(line);
        });
    }

    /** A line that waits aside keeps its place, the line after it plays meanwhile, and it plays once it no longer waits. */
    @Test void aLineThatWaitsAsideLetsTheNextPlay() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        aside.add("A");
        assertEquals(Optional.of("B"), tickAside(0), "B plays, though queued after A");
        tickAside(10);
        assertEquals(List.of(new Ended<>("B", BarkOutcome.FINISHED)), ended);
        assertEquals(Optional.empty(), tickAside(15), "A still waits");
        assertFalse(queue.isEmpty(), "the queue isn't empty");
        aside.clear();
        assertEquals(Optional.of("A"), tickAside(16), "A plays as soon as it no longer waits");
    }

    /**
     * A line in parts picked past one waiting aside plays its parts in order, the queue busy in its gap, even held; and a line
     * waiting aside waits with its parts, whose own test is never asked.
     */
    @Test void aLinePickedPastOneWaitingAsidePlaysItsPartsInOrder() {
        queue.add(line("A0", 10));
        queue.add(part("A1", 10));
        queue.add(line("B0", 10));
        queue.add(part("B1", 10));
        queue.add(line("C", 10));
        aside.add("A0");
        assertEquals(Optional.of("B0"), tickAside(0), "B's first part plays past A");
        queue.hold(true);
        tickAside(10);
        for (long t = 11; t <= 14; t++) {
            assertEquals(Optional.empty(), tickAside(t), "the gap after B's first part, at tick " + t);
            assertTrue(queue.busy(), "where the queue is busy with B, at tick " + t);
        }
        assertEquals(Optional.of("B1"), tickAside(15), "B's next part follows it, though the queue is held");
        tickAside(25);
        for (long t = 26; t <= 40; t++) {
            assertEquals(Optional.empty(), tickAside(t), "the held queue starts nothing new, at tick " + t);
        }
        queue.hold(false);
        asked.clear();
        assertEquals(Optional.of("C"), tickAside(41), "let go, C plays, as A still waits");
        assertEquals(List.of("A0", "C"), asked, "the engine is asked of each line's first part, never of a later part");
        tickAside(51);
        aside.clear();
        assertEquals(Optional.of("A0"), tickAside(56), "then A, once it no longer waits");
        tickAside(66);
        assertEquals(Optional.of("A1"), tickAside(71), "and its next part");
        assertTrue(queue.current().isPresent() && !queue.isEmpty());
    }

    /** Queues an interrupt entry, asking which queued lines wait aside as {@link #tickAside} does. */
    private List<Ended<String>> interruptAside(String line) {
        return queue.add(new Entry<>(line, 10, true), queued -> {
            asked.add(queued);
            return aside.contains(queued);
        });
    }

    /**
     * An interrupt ends the current line and the queued lines that don't wait aside, and leaves a line waiting aside be, every
     * part of it: the interrupting line plays at once, past it, and the line that waited plays once it no longer waits.
     */
    @Test void anInterruptLeavesALineWaitingAsideBe() {
        queue.add(line("A", 10));
        queue.add(line("B0", 10));
        queue.add(part("B1", 10));
        queue.add(line("C", 10));
        aside.add("B0");
        assertEquals(Optional.of("A"), tickAside(0));
        List<Ended<String>> result = interruptAside("I");
        assertEquals(List.of(new Ended<>("A", BarkOutcome.INTERRUPTED), new Ended<>("C", BarkOutcome.INTERRUPTED)), result,
                "A and C end, and B waits on");
        assertEquals(Optional.of("I"), tickAside(1), "the interrupting line plays at once, past B");
        tickAside(11);
        assertEquals(Optional.empty(), tickAside(16), "B still waits");
        aside.clear();
        assertEquals(Optional.of("B0"), tickAside(17), "then B plays, once it no longer waits");
        tickAside(27);
        assertEquals(Optional.of("B1"), tickAside(32), "every part of it");
    }

    /**
     * An interrupt asks the test of each queued line's first part only. The later parts at the front of the queue carry on the
     * current line, and end with it.
     */
    @Test void anInterruptAsksOnlyFirstPartsAndEndsTheCurrentLinesLaterParts() {
        queue.add(line("A0", 10));
        queue.add(part("A1", 10));
        queue.add(line("B0", 10));
        queue.add(part("B1", 10));
        aside.add("B0");
        assertEquals(Optional.of("A0"), tickAside(0));
        asked.clear();
        List<Ended<String>> result = interruptAside("I");
        assertEquals(List.of("B0"), asked, "only B's first part is asked");
        assertEquals(List.of(new Ended<>("A0", BarkOutcome.INTERRUPTED), new Ended<>("A1", BarkOutcome.INTERRUPTED)), result,
                "A ends, every part of it");
        assertEquals(Optional.of("I"), tickAside(1));
        tickAside(11);
        aside.clear();
        assertEquals(Optional.of("B0"), tickAside(16));
        tickAside(26);
        assertEquals(Optional.of("B1"), tickAside(31));
    }

    /** With no line waiting aside, an interrupt ends every line, as {@link SpeakerQueue#add(Entry)} does. */
    @Test void anInterruptWithNoLineWaitingAsideEndsThemAll() {
        queue.add(line("A", 10));
        queue.add(line("B", 10));
        queue.add(part("B1", 10));
        assertEquals(Optional.of("A"), tickAside(0));
        assertEquals(List.of(new Ended<>("A", BarkOutcome.INTERRUPTED), new Ended<>("B", BarkOutcome.INTERRUPTED),
                new Ended<>("B1", BarkOutcome.INTERRUPTED)), interruptAside("I"));
        assertEquals(Optional.of("I"), tickAside(1));
        assertTrue(queue.current().isPresent());
        tickAside(11);
        assertTrue(queue.isEmpty(), "nothing else was left");
    }

    /** A held queue picks no new line, so it asks nothing of its lines. */
    @Test void aHeldQueueAsksNothing() {
        queue.hold(true);
        queue.add(line("A", 10));
        aside.add("A");
        assertEquals(Optional.empty(), tickAside(0));
        assertEquals(List.of(), asked);
    }
}
