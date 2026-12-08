package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.slk.barks.client.motion.SceneMotion;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.StyledRun;
import org.junit.jupiter.api.Test;

class BubbleTimelineTest {
    /** Shown at 100 with 5 thinking, 14 opening, 10 typing, 40 hold and a 16-tick leaving. */
    private static BubbleTimeline timeline() {
        return new BubbleTimeline(100, 5, 14, 10, 40, 16);
    }

    @Test
    void openingDelaysTyping() {
        BubbleTimeline timeline = timeline();
        assertEquals(119, timeline.typingStart());
        assertEquals(169, timeline.turnEnd());
        assertEquals(249, timeline.lifeEnd());
    }

    @Test
    void reducedMotionShowsTheTextWhenThinkingEnds() {
        BubbleTimeline timeline = timeline();
        assertEquals(119, timeline.textStart(false));
        // the whole line shows at once, without waiting for the opening
        assertEquals(105, timeline.textStart(true));
    }

    @Test
    void naturalLeaving() {
        BubbleTimeline timeline = timeline();
        assertEquals(0f, timeline.leaveProgress(233, 0f));
        assertEquals(0.5f, timeline.leaveProgress(241, 0f));
        assertFalse(timeline.expired(248));
        assertTrue(timeline.expired(249));
    }

    @Test
    void cancelLeavesWithTheEmotionsLength() {
        BubbleTimeline timeline = timeline();
        timeline.endEarly(150, false);
        assertEquals(0.5f, timeline.leaveProgress(158, 0f));
        assertFalse(timeline.expired(165));
        assertTrue(timeline.expired(166));
        assertFalse(timeline.quickLeave());
    }

    @Test
    void interruptLeavesQuickly() {
        BubbleTimeline timeline = timeline();
        timeline.endEarly(150, true);
        assertTrue(timeline.quickLeave());
        assertEquals(0.5f, timeline.leaveProgress(152, 0f));
        assertFalse(timeline.expired(153));
        assertTrue(timeline.expired(154));
    }

    @Test
    void onlyTheFirstEarlyEndCounts() {
        BubbleTimeline timeline = timeline();
        timeline.endEarly(150, false);
        timeline.endEarly(151, true);
        assertFalse(timeline.quickLeave());
        assertTrue(timeline.expired(166));
    }

    @Test
    void earlyEndNeverPassesLifeEnd() {
        BubbleTimeline timeline = timeline();
        timeline.endEarly(245, false);
        assertTrue(timeline.expired(249));
        float progress = timeline.leaveProgress(247, 0f);
        assertTrue(progress >= 0f && progress <= 1f);
    }

    @Test
    void oneTickLeaving() {
        BubbleTimeline timeline = new BubbleTimeline(100, 5, 14, 10, 40, 1);
        assertEquals(0f, timeline.leaveProgress(timeline.lifeEnd() - 1, 0f));
        assertEquals(1f, timeline.leaveProgress(timeline.lifeEnd(), 0f));
        timeline.endEarly(150, false);
        float progress = timeline.leaveProgress(150, 0f);
        assertFalse(Float.isNaN(progress));
        assertEquals(0f, progress);
        assertEquals(1f, timeline.leaveProgress(151, 0f));
        assertTrue(timeline.expired(151));
    }

    @Test
    void cancelDuringArrivalLeavesFromNow() {
        BubbleTimeline timeline = timeline();
        timeline.endEarly(101, false);
        assertEquals(0f, timeline.leaveProgress(101, 0f));
        assertEquals(1f, timeline.leaveProgress(117, 0f));
        assertTrue(timeline.expired(117));
    }

    /** Typing from tick 10 to 30, holding 40: shown at 0 with 10 thinking, no opening, 20 typing, 40 hold and a 10-tick leaving. */
    private static BubbleTimeline scene() {
        return new BubbleTimeline(0, 10, 0, 20, 40, 10);
    }

    /** Twenty letters over 20 ticks of typing: letter i shows from tick i + 1 into the typing. */
    private static TypingSchedule twenty() {
        return TypingSchedule.of(BarkMarkup.parse(List.of(new StyledRun<>("abcdefghijklmnopqrst", "s"))).glyphs(), 20);
    }

    @Test
    void anOrdinaryLineTypesByTheClock() {
        BubbleTimeline timeline = scene();
        assertTrue(timeline.plain());
        assertEquals(-10f, timeline.ticksIntoTyping(0, 0f));
        assertEquals(5.5f, timeline.ticksIntoTyping(15, 0.5f));
        assertEquals(20f, timeline.ticksIntoTyping(45, 0f), "never past the typing time");
        assertEquals(15.5f, timeline.lineTicks(15, 0.5f));
        assertEquals(30, timeline.typingEnd());
        assertFalse(timeline.paused(15));
    }

    @Test
    void aPauseMovesEverythingAfterIt() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        assertFalse(timeline.plain());
        assertEquals(10, timeline.typingStart());
        assertEquals(50, timeline.typingEnd());
        assertEquals(90, timeline.turnEnd());
        assertEquals(170, timeline.lifeEnd());
        assertFalse(timeline.paused(14));
        assertTrue(timeline.paused(15));
        assertTrue(timeline.paused(35), "to the tick it ends, so a still on that tick finds it paused");
        assertFalse(timeline.paused(36));
        assertEquals(15, timeline.pausedSince());
        assertEquals(21f, timeline.untilResume(15, 0f), "to the tick after the last of the dots");
        assertEquals(0.5f, timeline.untilResume(35, 0.5f));
        // Typing stands still for the pause, then carries on from where it was.
        assertEquals(5f, timeline.ticksIntoTyping(15, 0f));
        assertEquals(5f, timeline.ticksIntoTyping(30, 0.5f));
        assertEquals(5f, timeline.ticksIntoTyping(35, 0f));
        assertEquals(6f, timeline.ticksIntoTyping(36, 0f));
        assertEquals(20f, timeline.ticksIntoTyping(50, 0f));
        assertEquals(15f, timeline.lineTicks(30, 0f), "the line's own clock stands still too");
    }

    @Test
    void aPauseWhileThinkingDelaysTheTyping() {
        BubbleTimeline timeline = scene();
        timeline.pause(5, 10);
        assertEquals(20, timeline.typingStart());
        assertEquals(20, timeline.textStart(true));
        assertEquals(40, timeline.typingEnd());
        assertEquals(0f, timeline.ticksIntoTyping(20, 0f));
    }

    @Test
    void aPauseThatComesDuringOneLengthensIt() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        timeline.pause(20, 10);
        assertEquals(15, timeline.pausedSince());
        assertEquals(26f, timeline.untilResume(20, 0f));
        assertTrue(timeline.paused(45));
        assertFalse(timeline.paused(46));
    }

    @Test
    void aSecondPauseAddsToTheFirst() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        timeline.pause(40, 10);
        assertEquals(60, timeline.typingEnd());
        assertEquals(40, timeline.pausedSince());
        assertEquals(11f, timeline.untilResume(40, 0f));
        assertEquals(10f, timeline.ticksIntoTyping(40, 0f));
        assertEquals(10f, timeline.ticksIntoTyping(50, 0f));
        assertEquals(11f, timeline.ticksIntoTyping(51, 0f));
    }

    @Test
    void aCutStopsTypingAndHoldsFromThere() {
        BubbleTimeline timeline = scene();
        TypingSchedule schedule = twenty();
        timeline.cut(20);
        assertTrue(timeline.wasCut());
        assertEquals(10, schedule.visibleCount(timeline.ticksIntoTyping(20, 0f)));
        assertEquals(10, schedule.visibleCount(timeline.ticksIntoTyping(45, 0.5f)), "the count stays where it was at 20");
        assertEquals(20, timeline.typingEnd());
        assertEquals(60, timeline.turnEnd());
        assertEquals(140, timeline.lifeEnd());
        assertFalse(timeline.endedEarly(), "it holds, and leaves as usual");
        assertEquals(0f, timeline.leaveProgress(130, 0f));
        assertEquals(0.5f, timeline.leaveProgress(135, 0f));
        timeline.cut(25);
        assertEquals(60, timeline.turnEnd(), "only the first cut counts");
    }

    @Test
    void aCutDuringAPauseShowsTheTextAgain() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        timeline.cut(20);
        assertFalse(timeline.paused(20));
        assertEquals(5f, timeline.ticksIntoTyping(60, 0f));
        assertEquals(60, timeline.turnEnd());
    }

    @Test
    void aMarkedCutWaitsAtTheMarker() {
        BubbleTimeline timeline = scene();
        TypingSchedule schedule = twenty();
        // The marker is at glyph 5: typing gets there as glyph 4 shows.
        timeline.waitAt(schedule.revealTick(4));
        assertEquals(4, schedule.visibleCount(timeline.ticksIntoTyping(14, 0f)));
        for (long now = 15; now < 25; now++) {
            assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(now, 0.5f)), "at " + now);
            assertTrue(timeline.holdsAtMarker(now, 0.5f));
        }
        timeline.cut(25);
        assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(25, 0f)));
        assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(60, 0f)), "until the cut, and from it on");
        assertTrue(timeline.holdsAtMarker(60, 0f));
        assertEquals(65, timeline.turnEnd());
    }

    @Test
    void aMarkedLineWhoseCutNeverComesTypesOnAtItsTypingEnd() {
        BubbleTimeline timeline = scene();
        TypingSchedule schedule = twenty();
        timeline.waitAt(schedule.revealTick(4));
        // It waits until its own typing end as sent, 30, then types the rest at its pace: every later time moves by the wait.
        assertEquals(45, timeline.typingEnd());
        assertEquals(85, timeline.turnEnd());
        assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(29, 0.5f)));
        assertTrue(timeline.holdsAtMarker(29, 0.5f));
        assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(30, 0f)));
        assertFalse(timeline.holdsAtMarker(30, 0f));
        assertEquals(6, schedule.visibleCount(timeline.ticksIntoTyping(31, 0f)));
        assertEquals(20, schedule.visibleCount(timeline.ticksIntoTyping(45, 0f)));
    }

    @Test
    void aMarkedCutBeforeTheMarkerLandsAtIt() {
        TypingSchedule schedule = twenty();
        for (long cutAt : new long[] {14, 11}) {
            BubbleTimeline timeline = scene();
            timeline.waitAt(schedule.revealTick(4));
            // One tick before typing gets to the marker at glyph 5, and four: the glyphs left before it show at once.
            assertTrue(schedule.visibleCount(timeline.ticksIntoTyping(cutAt, 0f)) < 5);
            timeline.cut(cutAt);
            assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(cutAt, 0f)), "cut at " + cutAt);
            assertEquals(5, schedule.visibleCount(timeline.ticksIntoTyping(60, 0f)), "cut at " + cutAt);
            assertTrue(timeline.holdsAtMarker(60, 0f));
            assertEquals(cutAt + 40, timeline.turnEnd(), "it holds from the cut");
        }
    }

    @Test
    void aMarkedCutAfterTheWaitGaveUpStopsWhereTypingIs() {
        BubbleTimeline timeline = scene();
        TypingSchedule schedule = twenty();
        timeline.waitAt(schedule.revealTick(4));
        timeline.cut(32);
        assertEquals(7, schedule.visibleCount(timeline.ticksIntoTyping(60, 0f)));
        assertFalse(timeline.holdsAtMarker(60, 0f));
    }

    @Test
    void aStillBeforeTheMarkerStopsWhereTypingIs() {
        BubbleTimeline timeline = scene();
        TypingSchedule schedule = twenty();
        timeline.waitAt(schedule.revealTick(4));
        timeline.still(13);
        assertEquals(3, schedule.visibleCount(timeline.ticksIntoTyping(60, 0f)));
    }

    @Test
    void aMarkerPastTheTypingIsNoWait() {
        BubbleTimeline timeline = scene();
        timeline.waitAt(25);
        assertEquals(30, timeline.typingEnd());
        assertEquals(20f, timeline.ticksIntoTyping(30, 0f));
    }

    @Test
    void stillFreezesAPause() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        timeline.still(25);
        assertFalse(timeline.wasCut());
        assertTrue(timeline.paused(25));
        assertTrue(timeline.paused(36), "the dots stay");
        assertTrue(timeline.paused(140));
        assertEquals(Float.POSITIVE_INFINITY, timeline.untilResume(140, 0f), "it never types on");
        assertEquals(5f, timeline.ticksIntoTyping(100, 0f), "and typing doesn't resume");
        assertEquals(65, timeline.turnEnd());
        assertEquals(145, timeline.lifeEnd());
    }

    @Test
    void aStillOnTheTickAPauseEndsKeepsTheDots() {
        BubbleTimeline timeline = scene();
        timeline.pause(15, 20);
        timeline.still(35);
        assertTrue(timeline.paused(36));
        assertEquals(5f, timeline.ticksIntoTyping(36, 0f));
    }

    @Test
    void aStillWithoutAPauseStopsTyping() {
        BubbleTimeline timeline = scene();
        timeline.still(20);
        assertFalse(timeline.paused(20));
        assertEquals(10f, timeline.ticksIntoTyping(50, 0f));
        assertEquals(60, timeline.turnEnd());
    }

    @Test
    void anAsideLingersLess() {
        BubbleTimeline timeline = new BubbleTimeline(0, 10, 0, 20, 40, 10, BubbleTimeline.ASIDE_LINGER_TICKS);
        assertEquals(70, timeline.turnEnd());
        assertEquals(90, timeline.lifeEnd());
        assertFalse(timeline.expired(89));
        assertTrue(timeline.expired(90));
    }

    @Test
    void aKnockedBubbleIsGoneWhenItsKnockIsOver() {
        BubbleTimeline timeline = scene();
        timeline.knock(20, -1f);
        assertTrue(timeline.wasCut());
        assertTrue(timeline.knocked());
        assertEquals(20, timeline.knockedAt());
        assertEquals(-1f, timeline.away());
        assertEquals(0f, timeline.leaveProgress(30, 0f), "the knock fades it, not its leaving");
        assertFalse(timeline.expired(20 + SceneMotion.KNOCK_TICKS - 1));
        assertTrue(timeline.expired(20 + SceneMotion.KNOCK_TICKS));
        assertEquals(10f, timeline.ticksIntoTyping(30, 0f));
    }

    @Test
    void aFlinchIsTimedAndAimed() {
        BubbleTimeline timeline = scene();
        assertFalse(timeline.flinched());
        timeline.flinch(20, 1f);
        assertTrue(timeline.flinched());
        assertEquals(20, timeline.flinchedAt());
        assertEquals(1f, timeline.away());
        assertTrue(timeline.plain(), "a flinch moves the bubble, and changes nothing of its timing");
        assertEquals(70, timeline.turnEnd());
    }

    /**
     * A bubble kept as its replies show (shown at 0 with 10 ticks of typing and a 20-tick hold, so its turn ends at 30) stays,
     * holding, long past its own life, until it is released: then it leaves quickly.
     */
    @Test
    void aKeptBubbleStaysUntilReleased() {
        BubbleTimeline timeline = new BubbleTimeline(0, 0, 0, 10, 20, 16);
        assertEquals(30, timeline.turnEnd());
        timeline.keep(30);
        assertFalse(timeline.expired(500), "still showing at 500");
        assertEquals(0f, timeline.leaveProgress(500, 0f), "and not leaving");
        assertFalse(timeline.endedEarly());
        timeline.release(500);
        assertTrue(timeline.endedEarly());
        assertTrue(timeline.quickLeave(), "released, it leaves quickly");
        assertEquals(0f, timeline.leaveProgress(500, 0f));
        assertTrue(timeline.leaveProgress(502, 0f) > 0f, "from the release");
        assertFalse(timeline.expired(500));
        assertTrue(timeline.expired(500 + BubbleTimeline.FADE_OUT_TICKS), "gone within FADE_OUT_TICKS");
    }

    @Test
    void aBubbleNeverKeptEndsAsUsualAndAReleaseWithoutAKeepChangesNothing() {
        BubbleTimeline timeline = new BubbleTimeline(0, 0, 0, 10, 20, 16);
        timeline.release(40);
        assertFalse(timeline.endedEarly(), "a release of a bubble that isn't kept does nothing");
        assertEquals(110, timeline.lifeEnd());
        assertTrue(timeline.expired(110));
    }
}
