package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalInt;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.render.BubbleRenderState.Rect;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.ShapeTraits;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

class StackStepTest {
    /** A name 60 font pixels wide, wider than a short line's box. */
    private static final int NAME = 60;

    @Test
    void theNewestIsWhole() {
        assertEquals(1f, StackStep.size(0));
        assertEquals(1f, StackStep.strength(0));
    }

    @Test
    void eachOlderOneStepsBack() {
        assertEquals(0.9f, StackStep.size(1), 1e-6);
        assertEquals(0.72f, StackStep.strength(1), 1e-6);
        assertEquals(0.81f, StackStep.size(2), 1e-6);
        assertEquals(0.5184f, StackStep.strength(2), 1e-6);
    }

    @Test
    void theSteppingStopsAtTheSecond() {
        assertEquals(StackStep.size(2), StackStep.size(9));
        assertEquals(StackStep.strength(2), StackStep.strength(9));
    }

    @Test
    void aStepEasesOverTheArrival() {
        assertEquals(1f, StackStep.ease(1f, 0.9f, 0, 10, false));
        assertEquals(0.9f, StackStep.ease(1f, 0.9f, 10, 10, false));
        float midway = StackStep.ease(1f, 0.9f, 5, 10, false);
        assertTrue(midway < 1f && midway > 0.9f, "strictly between: " + midway);
    }

    @Test
    void reducedMotionSnaps() {
        assertEquals(0.9f, StackStep.ease(1f, 0.9f, 0, 10, true));
    }

    @Test
    void olderPicturesStayAboveTheCutOff() {
        assertTrue(StackStep.strength(9) >= ItemPictures.MIN_ALPHA);
    }

    @Test
    void anArrivalOfNoTicksSnaps() {
        assertEquals(0.9f, StackStep.ease(1f, 0.9f, 0, 0, false));
    }

    @Test
    void aBubbleFirstDrawnStandsAtItsStepAtOnce() {
        StackStep.Eased size = new StackStep.Eased();
        assertEquals(0.81f, size.towards(0.81f, 100, 100, 10, false));
    }

    @Test
    void aNewStepEasesFromWhereTheBubbleWasOverTheTicksItStartedWith() {
        StackStep.Eased size = new StackStep.Eased();
        size.towards(1f, 100, 100, 10, false);
        assertEquals(1f, size.towards(0.9f, 104, 104, 10, false), "the step changes now, and starts where it was");
        float midway = size.towards(0.9f, 109, 109, 2, false);
        assertTrue(midway < 1f && midway > 0.9f, "still easing over the ticks it started with: " + midway);
        assertEquals(0.9f, size.towards(0.9f, 114, 114, 10, false));
        assertEquals(0.9f, size.value());
    }

    @Test
    void aStepThatComesWithAnArrivalRunsFromItsShowingSoItHangsOnTheClockAlone() {
        // Seen 3 ticks into a new line's arrival, which began at 100: it is as far on as the arrival, even when a frozen
        // clock is taken back.
        StackStep.Eased size = new StackStep.Eased();
        size.towards(1f, 90, 90, 10, false);
        assertEquals(StackStep.ease(1f, 0.9f, 3, 10, false), size.towards(0.9f, 103, 100, 10, false));
        assertEquals(StackStep.ease(1f, 0.9f, 2, 10, false), size.towards(0.9f, 102, 102, 10, false));
        assertEquals(StackStep.ease(1f, 0.9f, 6, 10, false), size.towards(0.9f, 106, 106, 10, false));
    }

    @Test
    void aStepThatChangesMidwayStartsFromThere() {
        StackStep.Eased size = new StackStep.Eased();
        size.towards(1f, 0, 0, 10, false);
        size.towards(0.9f, 0, 0, 10, false);
        float midway = size.towards(0.9f, 5, 5, 10, false);
        assertEquals(midway, size.towards(0.81f, 5, 5, 10, false));
        assertEquals(0.81f, size.towards(0.81f, 15, 15, 10, false));
    }

    @Test
    void reducedMotionSnapsEveryStep() {
        StackStep.Eased strength = new StackStep.Eased();
        strength.towards(1f, 0, 0, 10, true);
        assertEquals(0.72f, strength.towards(0.72f, 0, 0, 10, true));
    }

    @Test
    void anEasedValueIsWholeBeforeItsFirstTarget() {
        // Read before it is first eased, a bubble is never drawn at no size or no strength.
        assertEquals(1f, new StackStep.Eased().value());
    }

    @Test
    void aNewLineStillArrivingSetsTheStepsClock() {
        assertEquals(100, StackStep.changedAt(106, true, 6, 12));
    }

    @Test
    void aStepThatComesAsALowerBubbleDropsOutEasesFromNow() {
        // 6 ticks into the newest's 12-tick arrival, a bubble between drops out: the newest is the one seen before.
        assertEquals(106, StackStep.changedAt(106, false, 6, 12));
    }

    @Test
    void onlyANewerLineIsANewNewest() {
        assertTrue(StackStep.newestIsNew(5, -1), "the first newest a bubble sees");
        assertTrue(StackStep.newestIsNew(6, 5), "a line that came after it");
        assertFalse(StackStep.newestIsNew(5, 5), "the same one");
        // The newest left while the one below it was still arriving: that one is the newest again, and is not new, so the
        // bubbles above it don't jump ahead by how far it has arrived.
        assertFalse(StackStep.newestIsNew(5, 6), "an older line, newest again once a newer one left");
    }

    @Test
    void aNewestLongPastItsArrivalEasesFromNow() {
        assertEquals(130, StackStep.changedAt(130, true, 30, 12));
        assertEquals(130, StackStep.changedAt(130, true, 12, 12));
        assertEquals(130, StackStep.changedAt(130, true, -1, 12));
    }

    @Test
    void aWhisperedPictureShowsAtEveryStep() {
        float whisper = ShapeTraits.of(BarkShape.WHISPER).alpha();
        for (int age = 1; age <= 2; age++) {
            float alpha = whisper * StackStep.strength(age);
            assertTrue(alpha < ItemPictures.MIN_ALPHA, "the bubble itself is under the cut-off at age " + age);
            assertTrue(ItemPictures.shows(alpha, StackStep.strength(age), 1f, 1f), "at age " + age);
        }
    }

    @Test
    void aPictureTheDistanceFadesShowsAtTheSecondStepAsInTheNewest() {
        assertTrue(ItemPictures.shows(0.6f * StackStep.strength(2), StackStep.strength(2), 1f, 1f));
        assertTrue(ItemPictures.shows(0.6f, 1f, 1f, 1f));
        assertFalse(ItemPictures.shows(0.45f * StackStep.strength(2), StackStep.strength(2), 1f, 1f));
        assertFalse(ItemPictures.shows(0.45f, 1f, 1f, 1f));
    }

    @Test
    void aPictureStillHidesBehindANearerSpeakersBubble() {
        assertFalse(ItemPictures.shows(StackStep.strength(1), StackStep.strength(1), 1f, Occlusion.FADED));
    }

    @Test
    void aBubbleTakingTheTabCarriesItWholeFromItsFirstFrameAndWidensAsItEases() {
        // "Hi!" under a long name: drawn without the tab, then the tab moves to it.
        StackStep.Eased widen = new StackStep.Eased();
        widen.towards(0f, 100, 100, 10, false);
        BubbleBox hi = BubbleBox.of(12, 9, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            boolean centred = style.centredText();
            Painted own = BubbleRenderer.paint(style, hi, centred, false, 0, null);
            Painted rest = BubbleRenderer.paint(style, hi.withTab(NAME), centred, false, 0, "Wandering Trader");
            assertTrue(rest.width() > own.width(), kind + ": at rest the box widens to hold its tab");
            Painted first = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(1f, 110, 110, 10, false)),
                    centred, false, 0, "Wandering Trader");
            assertNotNull(first.tabText(), kind + ": its name shows from the first frame");
            assertEquals(rest.top(), first.top(), kind + ": its tab's room is all there");
            assertEquals(tabSpan(rest), tabSpan(first), kind + ": its tab is whole");
            assertEquals(own.width(), first.width(), kind + ": its box is still its own width");
            Painted midway = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(1f, 115, 115, 10, false)),
                    centred, false, 0, "Wandering Trader");
            assertTrue(midway.width() > own.width() && midway.width() < rest.width(), kind + ": widening");
            Painted last = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(1f, 120, 120, 10, false)),
                    centred, false, 0, "Wandering Trader");
            assertEquals(rest.width(), last.width(), kind + ": it holds its tab and its inset either side");
        }
        widen.towards(0f, 130, 130, 10, true);
        assertEquals(0f, widen.value(), "under reduced motion it snaps");
    }

    @Test
    void aBubbleTheTabLeftLosesItsNameAndRoomAtOnceAndNarrowsAsItEases() {
        // "Hi!" under a long name carried the tab, then a newer line took it.
        StackStep.Eased widen = new StackStep.Eased();
        widen.towards(1f, 100, 100, 10, false);
        BubbleBox hi = BubbleBox.of(12, 9, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            boolean centred = style.centredText();
            Painted own = BubbleRenderer.paint(style, hi, centred, false, 0, null);
            Painted rest = BubbleRenderer.paint(style, hi.withTab(NAME), centred, false, 0, "Wandering Trader");
            Painted first = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(0f, 110, 110, 10, false))
                    .withTabGone(true), centred, false, 0, null);
            assertNull(first.tabText(), kind + ": its name leaves at once");
            assertEquals(0, first.top(), kind + ": and so does its room");
            assertEquals(List.of(Integer.MAX_VALUE, Integer.MIN_VALUE), tabSpan(first), kind + ": and its tab");
            assertEquals(rest.width(), first.width(), kind + ": its box is still as wide as it was");
            Painted midway = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(0f, 115, 115, 10, false))
                    .withTabGone(true), centred, false, 0, null);
            assertTrue(midway.width() > own.width() && midway.width() < rest.width(), kind + ": narrowing");
            Painted last = BubbleRenderer.paint(style, hi.withTab(NAME).widened(widen.towards(0f, 120, 120, 10, false))
                    .withTabGone(true), centred, false, 0, null);
            assertEquals(own.width(), last.width(), kind + ": back to its own width");
            assertEquals(own.textX(), last.textX(), kind + ": its text where its own box has it");
        }
    }

    @Test
    void aTabsRoomHoldsWhileItsBoxWidens() {
        // The stack's room for a tab is its height at rest, which the box's widening doesn't change.
        BubbleBox box = BubbleBox.of(4, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            boolean centred = style.centredText();
            int top = BubbleRenderer.paint(style, box.withTab(NAME), centred, false, 0, null).top();
            for (float widen : new float[] {0f, 0.3f, 1f}) {
                assertEquals(top, BubbleRenderer.paint(style, box.withTab(NAME).widened(widen), centred, false, 0, null).top(),
                        kind + " at " + widen);
            }
        }
    }

    /** The columns a look's tab covers, from the rows well above its box, where only the tab and its shadow are painted. */
    private static List<Integer> tabSpan(Painted look) {
        int left = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        for (Rect rect : look.rects()) {
            if (rect.y0() < -4) {
                left = Math.min(left, rect.x0());
                right = Math.max(right, rect.x1());
            }
        }
        return List.of(left, right);
    }
}
