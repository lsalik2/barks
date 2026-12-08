package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.slk.barks.api.BarkOutcome;
import org.junit.jupiter.api.Test;

class SpeakerBubblesTest {
    /** A bubble with no thinking, 10 ticks of typing and a 40-tick hold, shown at {@code start}. */
    private static SpeakerBubbles.Entry<String> entry(int lineId, long start) {
        return new SpeakerBubbles.Entry<>(lineId, "line " + lineId, new BubbleTimeline(start, 0, 0, 10, 40, 10));
    }

    private static List<Integer> lineIds(SpeakerBubbles<String> bubbles) {
        return bubbles.entries().stream().map(SpeakerBubbles.Entry::lineId).toList();
    }

    @Test
    void bubbleExpiresAfterItsLife() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.add(entry(1, 0));
        assertEquals(130, bubbles.entries().getFirst().timeline().lifeEnd());
        bubbles.tick(129, 3);
        assertEquals(List.of(1), lineIds(bubbles));
        bubbles.tick(130, 3);
        assertEquals(List.of(), lineIds(bubbles));
    }

    @Test
    void fourthBubbleFadesTheOldest() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        for (int i = 1; i <= 4; i++) {
            bubbles.add(entry(i, i));
        }
        bubbles.tick(20, 3);
        List<SpeakerBubbles.Entry<String>> entries = bubbles.entries();
        BubbleTimeline oldest = entries.getFirst().timeline();
        assertTrue(oldest.endedEarly(), "the oldest bubble fades");
        assertTrue(oldest.quickLeave(), "it leaves by the quick fade");
        assertTrue(oldest.leaveProgress(22, 0f) > oldest.leaveProgress(20, 0f), "its leaving advances");
        for (SpeakerBubbles.Entry<String> e : entries.subList(1, 4)) {
            assertFalse(e.timeline().endedEarly(), "line " + e.lineId() + " does not fade");
        }
        bubbles.tick(23, 3);
        assertEquals(List.of(1, 2, 3, 4), lineIds(bubbles));
        bubbles.tick(24, 3);
        assertEquals(List.of(2, 3, 4), lineIds(bubbles));
    }

    @Test
    void interruptedBubbleFadesFast() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.add(entry(1, 0));
        bubbles.endEarly(1, BarkOutcome.INTERRUPTED, 20);
        BubbleTimeline timeline = bubbles.entries().getFirst().timeline();
        assertTrue(timeline.quickLeave());
        assertEquals(0.5f, timeline.leaveProgress(22, 0f));
        assertEquals(1f, timeline.leaveProgress(24, 0f));
        bubbles.tick(24, 3);
        assertEquals(List.of(), lineIds(bubbles));
    }

    @Test
    void cancelledBubbleFadesNormally() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.add(entry(1, 0));
        bubbles.endEarly(1, BarkOutcome.CANCELLED, 20);
        BubbleTimeline timeline = bubbles.entries().getFirst().timeline();
        assertFalse(timeline.quickLeave());
        assertEquals(0.5f, timeline.leaveProgress(25, 0f));
        assertEquals(1f, timeline.leaveProgress(30, 0f));
        assertTrue(timeline.expired(30));
    }

    @Test
    void endFindsItsLineWhateverTheOrder() {
        // On an interrupt the server sends the next line's show before the old line's end.
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.add(entry(1, 0));
        bubbles.add(entry(2, 5));
        bubbles.endEarly(1, BarkOutcome.INTERRUPTED, 5);
        assertTrue(bubbles.entries().get(0).timeline().endedEarly());
        assertFalse(bubbles.entries().get(1).timeline().endedEarly());
    }

    @Test
    void endForAnUnknownLineIsIgnored() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.endEarly(7, BarkOutcome.CANCELLED, 0);
        bubbles.add(entry(1, 0));
        bubbles.endEarly(7, BarkOutcome.CANCELLED, 0);
        assertEquals(List.of(1), lineIds(bubbles));
        assertFalse(bubbles.entries().getFirst().timeline().endedEarly());
    }

    @Test
    void aBubbleIsFoundAndReplacedByItsLine() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        bubbles.add(entry(1, 0));
        bubbles.add(entry(2, 5));
        BubbleTimeline timeline = bubbles.entry(2).timeline();
        bubbles.replace(2, "line 2, cut");
        assertEquals("line 2, cut", bubbles.entry(2).bubble());
        assertSame(timeline, bubbles.entry(2).timeline(), "it keeps its timeline");
        assertEquals(List.of(1, 2), lineIds(bubbles), "and its place");
        assertNull(bubbles.entry(3));
        bubbles.replace(3, "nothing");
        assertEquals(List.of(1, 2), lineIds(bubbles), "a line it doesn't show is ignored");
    }

    /**
     * A line the speaker already shows isn't shown twice: the server sends the asking line again to a player who comes late
     * to its replies, and that player may still show it.
     */
    @Test
    void aLineItAlreadyShowsIsNotAddedAgain() {
        SpeakerBubbles<String> bubbles = new SpeakerBubbles<>();
        assertTrue(bubbles.add(entry(7, 0)));
        assertFalse(bubbles.add(new SpeakerBubbles.Entry<>(7, "line 7, again", new BubbleTimeline(50, 0, 0, 0, 40, 10))));
        assertEquals(List.of(7), lineIds(bubbles));
        assertEquals("line 7", bubbles.entries().getFirst().bubble(), "it keeps the bubble it has");
        assertTrue(bubbles.add(entry(8, 60)), "another line is added as usual");
        assertEquals(List.of(7, 8), lineIds(bubbles));
    }
}
