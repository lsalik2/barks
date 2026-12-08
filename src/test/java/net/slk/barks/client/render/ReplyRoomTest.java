package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.core.timing.BarkTiming;
import org.junit.jupiter.api.Test;

/**
 * The room under a speaker's bubbles between sets of replies ({@link ReplyRoom}), frame by frame, four frames a tick unless a
 * test says otherwise: a set whose rows are {@link #ROWS} font pixels high goes at tick 0, and what follows it, or nothing,
 * decides whether the room holds or eases down.
 */
class ReplyRoomTest {
    /** The rows' height of each set, in font pixels. */
    private static final int ROWS = 30;
    /** The ticks between two frames. */
    private static final double FRAME = 0.25;

    /** A room under a set that has stood long enough for its room to be made, at tick 0, as the set goes. */
    private static ReplyRoom madeUnderASet(boolean reducedMotion) {
        ReplyRoom room = new ReplyRoom();
        for (double t = -20; t < 0; t += FRAME) {
            room.update(ROWS, true, 0, false, t, reducedMotion);
        }
        assertEquals(ROWS, room.update(ROWS, true, 0, false, -FRAME, reducedMotion), 1e-4, "the room is made");
        return room;
    }

    @Test
    void nextSetWithinHoldKeepsTheRoom() {
        nextSetWithinHold(false);
    }

    private static void nextSetWithinHold(boolean reducedMotion) {
        ReplyRoom room = madeUnderASet(reducedMotion);
        for (double t = 0; t < 8; t += FRAME) {
            assertEquals(ROWS, room.update(0, false, 0, false, t, reducedMotion), 1e-4, "held with no set, at " + t);
        }
        for (double t = 8; t <= 30; t += FRAME) {
            assertEquals(ROWS, room.update(ROWS, true, 0, false, t, reducedMotion), 1e-4, "kept by the next set, at " + t);
        }
    }

    /** An answer that types from tick 2 to 25 keeps the room until its set comes a beat after it, inside 2 seconds. */
    @Test
    void answerTypingKeepsTheRoom() {
        ReplyRoom room = madeUnderASet(false);
        for (double t = 0; t < 35; t += FRAME) {
            boolean typing = t >= 2 && t <= 25;
            assertEquals(ROWS, room.update(0, false, 0, typing, t, false), 1e-4,
                    "held while the answer types and just after, at " + t);
        }
        for (double t = 35; t <= 60; t += FRAME) {
            assertEquals(ROWS, room.update(ROWS, true, 0, false, t, false), 1e-4, "kept by the next set, at " + t);
        }
    }

    /**
     * With no set after it, an answer done typing at 16, and first seen done in the frame at 16, holds the room 12 ticks,
     * 0.6 seconds, from that frame: held through the frame at 28, easing down after, and gone 5 ticks later.
     */
    @Test
    void holdEndsTwelveTicksAfterTyping() {
        double done = 16;
        double ends = done + 12;
        ReplyRoom room = madeUnderASet(false);
        for (double t = 0; t <= 39; t += FRAME) {
            float now = room.update(0, false, 0, t >= 2 && t < done, t, false);
            if (t <= ends) {
                assertEquals(ROWS, now, 1e-4, "held while the answer types and 12 ticks after it is seen done, at " + t);
            } else if (t < ends + ReplyRoom.ROOM_EASE_TICKS) {
                assertTrue(now > 0 && now < ROWS, "going down from " + ends + ", at " + t + ": " + now);
            } else if (t >= ends + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(0, now, 1e-4, "gone, at " + t);
            }
        }
    }

    /**
     * The hold after typing outlasts the beat the server waits after an answer types before it shows the next set
     * ({@link BarkTiming#BEAT_TICKS}), and the tick that set lands on: it shows a beat after the tick typing ends in, so up
     * to a beat and a tick after typing ends, and lands inside the hold.
     */
    @Test
    void theTypedHoldOutlastsTheServersBeat() {
        assertTrue(ReplyRoom.TYPED_HOLD_TICKS > BarkTiming.BEAT_TICKS + 1,
                "held " + ReplyRoom.TYPED_HOLD_TICKS + " ticks after typing, the beat " + BarkTiming.BEAT_TICKS);
    }

    /**
     * A room holds for its speaker's set while the set shows, and once it has gone until the hold ends, as the room starts
     * down; a new set holds it again. For as long, the renderer keeps the speaker clear of the far fade, as the speaker the
     * player is talking with ({@link BubbleRenderer#talkingWith}).
     */
    @Test
    void aRoomHoldsForItsSetUntilItsHoldEnds() {
        ReplyRoom room = madeUnderASet(false);
        assertTrue(room.holds(), "under its set");
        for (double t = 0; t <= 20; t += FRAME) {
            room.update(0, false, 0, false, t, false);
            assertEquals(t < ReplyRoom.HOLD_TICKS, room.holds(), "held 10 ticks after the set went, then not, at " + t);
        }
        room.update(ROWS, true, 0, false, 21, false);
        assertTrue(room.holds(), "the next set holds it again");
        assertTrue(BubbleRenderer.talkingWith(false, room), "a speaker whose room holds is talked with");
        assertTrue(BubbleRenderer.talkingWith(true, null), "and so is one that shows a set");
        assertFalse(BubbleRenderer.talkingWith(false, null), "but not one with neither");
        ReplyRoom released = madeUnderASet(false);
        for (double t = 0; t <= 20; t += FRAME) {
            released.update(0, false, 0, false, t, false);
        }
        assertFalse(BubbleRenderer.talkingWith(false, released), "nor one whose room's hold has ended");
    }

    @Test
    void nothingFollowsEasesDown() {
        ReplyRoom room = madeUnderASet(false);
        float last = ROWS;
        for (double t = 0; t <= 20; t += FRAME) {
            float now = room.update(0, false, 0, false, t, false);
            if (t < ReplyRoom.HOLD_TICKS) {
                assertEquals(ROWS, now, 1e-4, "held at " + t);
            } else if (t >= ReplyRoom.HOLD_TICKS + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(0, now, 1e-4, "gone by " + t);
            } else {
                assertTrue(now <= last, "easing down, never back up, at " + t + ": " + now + " after " + last);
            }
            last = now;
        }
        ReplyRoom again = madeUnderASet(false);
        for (double t = 0; t < 12.5; t += FRAME) {
            again.update(0, false, 0, false, t, false);
        }
        float easing = again.update(0, false, 0, false, 12.5, false);
        assertTrue(easing > 0 && easing < ROWS, "strictly between, partway down: " + easing);
    }

    /**
     * The server shows the next set a beat, 10 ticks, after the answer finishes typing, on a whole tick, while the answer's
     * typing ends partway through one: so up to 10.99 ticks after typing ends, as when its last letter types at 20.01 and
     * the set shows at 31. Read at 4, 3 and 1 frames a tick, and at a frame every 1.5 ticks, about 13 frames a second,
     * whatever part of a tick the frames fall at, with motion reduced or not, and with the set 10 and 11 ticks after the
     * tick typing ends in, the room never moves.
     */
    @Test
    void nextSetABeatAfterTypingKeepsTheRoom() {
        // the ticks between frames, as a fraction: a quarter, a third, one, and one and a half
        int[][] spacings = {{1, 4}, {1, 3}, {1, 1}, {3, 2}};
        int phases = 8;
        for (double typedTo : new double[] {20.4, 20.01}) { // the answer's last letter types partway through tick 20
            for (int beat : new int[] {10, 11}) {
                double setAt = Math.ceil(typedTo) + beat;
                for (int[] spacing : spacings) {
                    for (int phase = 0; phase < phases; phase++) {
                        for (boolean reduced : new boolean[] {false, true}) {
                            ReplyRoom room = madeUnderASet(reduced);
                            for (int k = 0; ; k++) {
                                // the frame k, the first a share of the spacing past tick 0
                                double t = (double) ((k * phases + phase) * spacing[0]) / (phases * spacing[1]);
                                if (t > setAt + 10) {
                                    break;
                                }
                                boolean hasSet = t >= setAt;
                                boolean typing = t >= 2 && t < typedTo;
                                assertEquals(ROWS, room.update(hasSet ? ROWS : 0, hasSet, 0, typing, t, reduced), 1e-4,
                                        "typed to " + typedTo + ", the set at " + setAt + ", a frame every " + spacing[0]
                                                + "/" + spacing[1] + " ticks, phase " + phase + "/" + phases
                                                + (reduced ? ", motion reduced" : "") + ", at " + t);
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * An answer that types for 100 ticks, 5 seconds, holds the room only 40 ticks from the set going: the room eases down
     * while it types, and back up as its set comes a beat after it.
     */
    @Test
    void aLongAnswerLetsTheRoomDownUntilItsSet() {
        ReplyRoom room = madeUnderASet(false);
        int cap = 40;
        int setAt = 112;
        for (double t = 0; t <= 130; t += FRAME) {
            boolean hasSet = t >= setAt;
            boolean typing = t >= 2 && t < 102;
            float now = room.update(hasSet ? ROWS : 0, hasSet, 0, typing, t, false);
            if (t < cap) {
                assertEquals(ROWS, now, 1e-4, "held while the long answer types, at " + t);
            } else if (t >= cap + ReplyRoom.ROOM_EASE_TICKS && t < setAt) {
                assertEquals(0, now, 1e-4, "down while it still types, at " + t);
            } else if (t >= setAt + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(ROWS, now, 1e-4, "back up with its set, at " + t);
            }
        }
    }

    /** A line that types on for good holds the room for 40 ticks, 2 seconds, from the set going, and no longer. */
    @Test
    void holdIsCapped() {
        int cap = 40;
        ReplyRoom room = madeUnderASet(false);
        for (double t = 0; t <= 200; t += FRAME) {
            float now = room.update(0, false, 0, true, t, false);
            if (t < cap) {
                assertEquals(ROWS, now, 1e-4, "held while a line types, at " + t);
            } else if (t > cap && t < cap + ReplyRoom.ROOM_EASE_TICKS) {
                assertTrue(now < ROWS && now > 0, "going down from " + cap + " though it types, at " + t + ": " + now);
            } else if (t >= cap + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(0, now, 1e-4, "gone, and not held again while it types, at " + t);
            }
        }
    }

    /**
     * A line of 40 glyphs, a glyph a tick from tick 0, stilled at tick 2, never types further, so it holds the room only
     * as a line that finished typing at 2 would: gone by 2 + 12 + 5, though it shows fewer glyphs than it has. One paused at
     * tick 2 for 50 ticks types on after, so it holds the room as a line typing does, until 40 ticks after the set went.
     */
    @Test
    void aStilledLineHoldsOnlyAsAFinishedOneDoes() {
        int glyphs = 40;
        ReplyRoom stilled = madeUnderASet(false);
        ReplyRoom paused = madeUnderASet(false);
        BubbleTimeline still = new BubbleTimeline(0, 0, 0, glyphs, 60, 10);
        BubbleTimeline pause = new BubbleTimeline(0, 0, 0, glyphs, 60, 10);
        for (double t = 0; t <= 60; t += FRAME) {
            long tick = (long) Math.floor(t);
            float partial = (float) (t - tick);
            if (t == 2) {
                still.still(2);
                pause.pause(2, 50);
            }
            boolean stillTyping = BubbleRenderer.typing(still, typed(still, tick, partial, glyphs), glyphs);
            boolean pauseTyping = BubbleRenderer.typing(pause, typed(pause, tick, partial, glyphs), glyphs);
            float stilledRoom = stilled.update(0, false, 0, stillTyping, t, false);
            float pausedRoom = paused.update(0, false, 0, pauseTyping, t, false);
            if (t >= 2) {
                assertTrue(!stillTyping && typed(still, tick, partial, glyphs) < glyphs, "stilled with fewer glyphs typed, "
                        + "and not typing, at " + t);
            }
            if (t >= 2 + ReplyRoom.TYPED_HOLD_TICKS + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(0, stilledRoom, 1e-4, "the stilled line holds only as a finished one does, from the first frame it is "
                        + "seen stopped, then eases down, at " + t);
            }
            if (t < ReplyRoom.HOLD_MAX_TICKS) {
                assertEquals(ROWS, pausedRoom, 1e-4, "the paused line holds the room, at " + t);
            }
        }
    }

    /** The glyphs a line has typed at a moment, a glyph a tick of its typing. */
    private static int typed(BubbleTimeline timeline, long tick, float partial, int glyphs) {
        return Math.clamp((int) Math.floor(timeline.ticksIntoTyping(tick, partial)), 0, glyphs);
    }

    /**
     * A picked set goes 14 ticks after it closed; the hold counts from the frame the room first finds it gone, so with
     * nothing typing the room holds 10 ticks from there, then eases down.
     */
    @Test
    void theHoldCountsFromTheSetGoing() {
        ReplyRoom room = new ReplyRoom();
        for (double t = -20; t <= 40; t += FRAME) {
            long tick = (long) Math.floor(t);
            boolean hasSet = t < 14;
            float now = room.update(ROWS, true, hasSet, 7, -20, false, tick, t, false);
            if (t >= -10 && t < 14 + ReplyRoom.HOLD_TICKS) {
                assertEquals(ROWS, now, 1e-4, "with the set, then held 10 ticks after it went at 14, at " + t);
            } else if (t >= 14 + ReplyRoom.HOLD_TICKS + ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(0, now, 1e-4, "eased down, at " + t);
            }
        }
    }

    /**
     * A set first shown while its speaker's rows can't be laid out, out of view, stands at its rows at once on the first
     * frame they are, once it has shown for the room's ease: its arrival counts from the tick it showed. One laid out
     * sooner is partway, and eases on. On a frozen clock, where a check holds the time, a set first laid out well after it
     * showed stands at its rows too.
     */
    @Test
    void aSetFirstLaidOutLateCountsFromItsShowing() {
        ReplyRoom late = new ReplyRoom();
        for (double t = 0; t < 8; t += FRAME) {
            assertEquals(0, late.update(0, false, true, 3, 0, false, (long) t, t, false), 1e-4,
                    "out of view, no rows laid out, at " + t);
        }
        assertEquals(ROWS, late.update(ROWS, true, true, 3, 0, false, 8, 8, false), 1e-4, "at its rows at once at 8");

        ReplyRoom soon = new ReplyRoom();
        soon.update(0, false, true, 3, 0, false, 0, 0, false);
        float partway = soon.update(ROWS, true, true, 3, 0, false, 2, 2, false);
        assertTrue(partway > 0 && partway < ROWS, "partway, laid out at 2: " + partway);
        assertEquals(ROWS, soon.update(ROWS, true, true, 3, 0, false, 5, 5, false), 1e-4, "made by 5, from its showing");

        ReplyRoom frozen = new ReplyRoom();
        for (int frame = 0; frame < 3; frame++) {
            assertEquals(ROWS, frozen.update(ROWS, true, true, 3, 0, false, 14, 14, false), 1e-4,
                    "first laid out on a clock frozen at 14, frame " + frame);
        }
    }

    @Test
    void reducedMotionStillHolds() {
        nextSetWithinHold(true);
        ReplyRoom room = madeUnderASet(true);
        for (double t = 0; t <= 20; t += FRAME) {
            float now = room.update(0, false, 0, false, t, true);
            assertEquals(t < ReplyRoom.HOLD_TICKS ? ROWS : 0, now, 1e-4, "held, then gone at once, at " + t);
        }
    }

    @Test
    void firstSetEasesUp() {
        ReplyRoom room = new ReplyRoom();
        float last = 0;
        for (double t = 0; t <= 10; t += FRAME) {
            float now = room.update(ROWS, true, 0, false, t, false);
            if (t == 0) {
                assertEquals(0, now, 1e-4, "made from nothing");
            } else if (t >= ReplyRoom.ROOM_EASE_TICKS) {
                assertEquals(ROWS, now, 1e-4, "made by " + t);
            } else {
                assertTrue(now > last && now < ROWS, "rising, at " + t + ": " + now + " after " + last);
            }
            last = now;
        }
        ReplyRoom reduced = new ReplyRoom();
        assertEquals(ROWS, reduced.update(ROWS, true, 0, false, 0, true), 1e-4, "made at once under reduced motion");
    }
}
