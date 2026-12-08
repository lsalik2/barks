package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OcclusionTest {
    private static final float NO_MARGIN = 0f;

    private final Occlusion occlusion = new Occlusion();

    @Test
    void theFartherSpeakersOverlappedBubbleFadesAndTheNearerStaysFull() {
        int far = occlusion.addSpeaker(2, 6, 6); // added first: the order of adding does not matter
        int near = occlusion.addSpeaker(1, 4, 4);
        int b = occlusion.addBubble(far, 0.5f, 0.5f, 1.5f, 1.5f, NO_MARGIN, false);
        int a = occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.target(a));
        assertEquals(Occlusion.FADED, occlusion.target(b));
        assertEquals(0.25f, Occlusion.FADED);
    }

    @Test
    void bubblesApartBothStayFull() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        int a = occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        int b = occlusion.addBubble(far, 2, 0, 3, 1, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.target(a));
        assertEquals(1f, occlusion.target(b));
    }

    @Test
    void aSpeakersOwnStackedBubblesNeverFadeEachOther() {
        int speaker = occlusion.addSpeaker(1, 4, 4);
        int lower = occlusion.addBubble(speaker, 0, 0, 2, 1, NO_MARGIN, false);
        int upper = occlusion.addBubble(speaker, 0.5f, 0.5f, 1.5f, 2, NO_MARGIN, false); // overlapping, for the test
        occlusion.solve();
        assertEquals(1f, occlusion.target(lower));
        assertEquals(1f, occlusion.target(upper));
    }

    @Test
    void ofThreeSpeakersTheMiddleFadesOnlyUnderTheNearestAndTheFarthestUnderEither() {
        int nearest = occlusion.addSpeaker(10, 3, 3);
        int middle = occlusion.addSpeaker(11, 4, 4);
        int farthest = occlusion.addSpeaker(12, 5, 5);
        int a = occlusion.addBubble(nearest, 0, 0, 2, 1, NO_MARGIN, false);
        int b1 = occlusion.addBubble(middle, 1, 0.5f, 3, 1.5f, NO_MARGIN, false); // over a
        int b2 = occlusion.addBubble(middle, 4, 0, 6, 1, NO_MARGIN, false); // clear of a, over c1
        int c1 = occlusion.addBubble(farthest, 5, 0.5f, 7, 1.5f, NO_MARGIN, false); // over b2 only
        int c2 = occlusion.addBubble(farthest, -1, -0.5f, 0.5f, 0.5f, NO_MARGIN, false); // over a only
        int c3 = occlusion.addBubble(farthest, 10, 10, 11, 11, NO_MARGIN, false); // over nothing
        occlusion.solve();
        assertEquals(1f, occlusion.target(a));
        assertEquals(Occlusion.FADED, occlusion.target(b1));
        assertEquals(1f, occlusion.target(b2), "a farther bubble over it never fades the nearer");
        assertEquals(Occlusion.FADED, occlusion.target(c1));
        assertEquals(Occlusion.FADED, occlusion.target(c2));
        assertEquals(1f, occlusion.target(c3));
        assertEquals(0, occlusion.rank(nearest));
        assertEquals(1, occlusion.rank(middle));
        assertEquals(2, occlusion.rank(farthest));
    }

    @Test
    void touchingEdgesAreNotAnOverlap() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        int a = occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        int right = occlusion.addBubble(far, 1, 0, 2, 1, NO_MARGIN, false);
        int above = occlusion.addBubble(far, 0, 1, 1, 2, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.target(a));
        assertEquals(1f, occlusion.target(right));
        assertEquals(1f, occlusion.target(above));
    }

    @Test
    void aBubbleStartsFadingOnlyOnARealOverlap() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        occlusion.addBubble(near, 0, 0, 1, 1, 0.25f, false);
        int b = occlusion.addBubble(far, 1.125f, 0, 2, 1, 0.25f, false); // a gap of 0.125, under its margin
        occlusion.solve();
        assertEquals(1f, occlusion.target(b));
    }

    @Test
    void aFadedBubbleReturnsOnlyOnceTheGapReachesItsMargin() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        occlusion.addBubble(near, 0, 0, 1, 1, 0.25f, false);
        int close = occlusion.addBubble(far, 1.125f, 0, 2, 1, 0.25f, true); // a gap of 0.125: stays faded
        int clear = occlusion.addBubble(far, 0, 1.25f, 1, 2, 0.25f, true); // a gap of 0.25, its margin: returns
        occlusion.solve();
        assertEquals(Occlusion.FADED, occlusion.target(close));
        assertEquals(1f, occlusion.target(clear));
    }

    @Test
    void atEqualDistancesTheLowerIdCountsAsNearer() {
        int high = occlusion.addSpeaker(7, 5, 5);
        int low = occlusion.addSpeaker(3, 5, 5);
        int h = occlusion.addBubble(high, 0, 0, 1, 1, NO_MARGIN, false);
        int l = occlusion.addBubble(low, 0.5f, 0, 1.5f, 1, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(Occlusion.FADED, occlusion.target(h));
        assertEquals(1f, occlusion.target(l));
        assertEquals(0, occlusion.rank(low));
    }

    @Test
    void aFartherSpeakersBubbleInFrontInDepthIsPushedBehindTheNearer() {
        // Off to the side, the farther speaker can stand nearer the camera plane: its bubble would be in front.
        int near = occlusion.addSpeaker(1, 5.0, 4.9);
        int far = occlusion.addSpeaker(2, 5.2, 4.8);
        int a = occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        int b = occlusion.addBubble(far, 0.5f, 0, 1.5f, 1, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.push(a));
        assertEquals((4.9 + Occlusion.DEPTH_GAP) / 4.8, occlusion.push(b), 1e-6);
        assertTrue(occlusion.push(b) * 4.8 >= 4.9 + Occlusion.DEPTH_GAP - 1e-6, "behind in depth");
        assertTrue(occlusion.push(b) * 5.2 >= 5.0 + Occlusion.DEPTH_GAP - 1e-6, "farther from the camera");
    }

    @Test
    void aBubbleAlreadyBehindOrClearIsNotPushed() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        int a = occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        int behind = occlusion.addBubble(far, 0.5f, 0, 1.5f, 1, NO_MARGIN, false);
        int side = occlusion.addSpeaker(3, 4.5, 3); // in front in depth, but its bubble is clear of a
        int clear = occlusion.addBubble(side, 5, 5, 6, 6, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.push(a));
        assertEquals(1f, occlusion.push(behind));
        assertEquals(1f, occlusion.push(clear));
    }

    @Test
    void aBubbleThatDoesNotOccludeFadesAndPushesNothingBehindIt() {
        // As a bubble faded out close to the camera: it covers the farther speaker's, which stays full and in place.
        int near = occlusion.addSpeaker(1, 1.2, 1.1);
        int far = occlusion.addSpeaker(2, 5.0, 1.0); // off to the side: unpushed, it would be in front in depth
        int a = occlusion.addBubble(near, -2, -1, 2, 1, NO_MARGIN, false, false);
        int b = occlusion.addBubble(far, 0, 0, 0.5f, 0.5f, NO_MARGIN, false);
        occlusion.solve();
        assertEquals(1f, occlusion.target(b));
        assertEquals(1f, occlusion.push(b));
        assertEquals(0, occlusion.rank(near), "its speaker is still the one in front");
    }

    @Test
    void aBubbleThatDoesNotOccludeIsStillFadedBehindOneThatDoes() {
        // Off to the side, each farther speaker stands nearer the camera plane: unpushed, its bubble would be in front.
        int nearest = occlusion.addSpeaker(1, 5.0, 4.9);
        int middle = occlusion.addSpeaker(2, 5.2, 4.8);
        int farthest = occlusion.addSpeaker(3, 5.4, 4.7);
        int a = occlusion.addBubble(nearest, 0, 0, 1, 1, NO_MARGIN, false);
        int b = occlusion.addBubble(middle, 0.5f, 0, 1.5f, 1, NO_MARGIN, false, false); // over a
        int c = occlusion.addBubble(farthest, 1.25f, 0, 2.25f, 1, NO_MARGIN, false); // over b only
        occlusion.solve();
        assertEquals(1f, occlusion.target(a));
        assertEquals(Occlusion.FADED, occlusion.target(b), "it is faded by a nearer bubble that occludes");
        assertTrue(occlusion.push(b) > 1f, "and pushed behind it");
        assertEquals(1f, occlusion.target(c), "but fades nothing behind it");
        assertEquals(1f, occlusion.push(c));
    }

    @Test
    void pushesFollowAChainOfSpeakers() {
        int a = occlusion.addSpeaker(1, 5.0, 5.0);
        int b = occlusion.addSpeaker(2, 5.1, 4.9);
        int c = occlusion.addSpeaker(3, 5.2, 4.8);
        int ab = occlusion.addBubble(a, 0, 0, 1, 1, NO_MARGIN, false);
        int bb = occlusion.addBubble(b, 0.5f, 0, 1.5f, 1, NO_MARGIN, false); // over a's
        int cb = occlusion.addBubble(c, 1.25f, 0, 2.25f, 1, NO_MARGIN, false); // over b's only
        occlusion.solve();
        double aDepth = occlusion.push(ab) * 5.0;
        double bDepth = occlusion.push(bb) * 4.9;
        double cDepth = occlusion.push(cb) * 4.8;
        assertEquals(1f, occlusion.push(ab));
        assertTrue(bDepth >= aDepth + Occlusion.DEPTH_GAP - 1e-6, bDepth + " behind " + aDepth);
        assertTrue(cDepth >= bDepth + Occlusion.DEPTH_GAP - 1e-6, cDepth + " behind " + bDepth);
        assertTrue(occlusion.push(cb) * 5.2 >= occlusion.push(bb) * 5.1 + Occlusion.DEPTH_GAP - 1e-6);
    }

    @Test
    void clearStartsAFreshFrameAndTheArraysGrow() {
        int near = occlusion.addSpeaker(1, 4, 4);
        int far = occlusion.addSpeaker(2, 6, 6);
        occlusion.addBubble(near, 0, 0, 1, 1, NO_MARGIN, false);
        occlusion.addBubble(far, 0, 0, 1, 1, NO_MARGIN, false);
        occlusion.solve();
        occlusion.clear();
        int[] speakers = new int[60];
        int[] bubbles = new int[180];
        for (int s = 0; s < speakers.length; s++) {
            speakers[s] = occlusion.addSpeaker(100 + s, 2 + s, 2 + s);
            for (int k = 0; k < 3; k++) {
                bubbles[s * 3 + k] = occlusion.addBubble(speakers[s], 10 * s, 2 * k, 10 * s + 1, 2 * k + 1, NO_MARGIN, false);
            }
        }
        occlusion.solve();
        for (int bubble : bubbles) {
            assertEquals(1f, occlusion.target(bubble));
            assertEquals(1f, occlusion.push(bubble));
        }
        assertEquals(59, occlusion.rank(speakers[59]));
    }

    @Test
    void theFullFadeTakesFourTicksAndHalfOfItTwo() {
        assertEquals(4f, Occlusion.EASE_TICKS);
        assertEquals(Occlusion.FADED, Occlusion.ease(1f, Occlusion.FADED, 10, 14, false));
        assertEquals(1f, Occlusion.ease(Occlusion.FADED, 1f, 10, 14, false));
        assertEquals(0.625f, Occlusion.ease(1f, Occlusion.FADED, 10, 12, false));
        assertEquals(0.625f, Occlusion.ease(Occlusion.FADED, 1f, 10, 12, false));
        assertEquals(0.90625f, Occlusion.ease(1f, Occlusion.FADED, 10, 10.5, false), 1e-6); // partial ticks count
    }

    @Test
    void easingStopsExactlyAtTheTarget() {
        assertEquals(Occlusion.FADED, Occlusion.ease(1f, Occlusion.FADED, 0, 100, false));
        assertEquals(Occlusion.FADED, Occlusion.ease(0.3f, Occlusion.FADED, 0, 1, false));
        assertEquals(1f, Occlusion.ease(0.9f, 1f, 0, 3, false));
        assertEquals(1f, Occlusion.ease(1f, 1f, 0, 3, false));
        assertEquals(0.5f, Occlusion.ease(0.5f, Occlusion.FADED, 5, 4, false), "time running back moves nothing");
    }

    @Test
    void theFirstFrameSnaps() {
        assertEquals(Occlusion.FADED, Occlusion.ease(1f, Occlusion.FADED, Double.NaN, 5, false));
        assertEquals(1f, Occlusion.ease(Occlusion.FADED, 1f, Double.NaN, 5, false));
    }

    @Test
    void reducedMotionSnaps() {
        assertEquals(Occlusion.FADED, Occlusion.ease(1f, Occlusion.FADED, 10, 10.1, true));
        assertEquals(1f, Occlusion.ease(Occlusion.FADED, 1f, 10, 10.1, true));
    }

    @Test
    void aFadedFillKeepsAboveTheTextShadersCutoff() {
        assertEquals(255, Occlusion.fadedAlpha(255, 1f));
        assertEquals(64, Occlusion.fadedAlpha(255, Occlusion.FADED));
        // The Default style's 35% box: 25% of it would be under the shader's 0.1 cutoff, and vanish.
        assertEquals(Occlusion.MIN_VISIBLE_ALPHA, Occlusion.fadedAlpha(89, Occlusion.FADED));
        assertTrue(Occlusion.MIN_VISIBLE_ALPHA / 255f >= 0.1f);
        assertEquals(60, Occlusion.fadedAlpha(120, 0.5f));
        // Already under the cutoff, it was not drawn anyway, and is not raised.
        assertEquals(5, Occlusion.fadedAlpha(20, Occlusion.FADED));
    }

    private void frame(int firstId, double firstDistance, int secondId, double secondDistance) {
        occlusion.clear();
        int first = occlusion.addSpeaker(firstId, firstDistance, firstDistance);
        int second = occlusion.addSpeaker(secondId, secondDistance, secondDistance);
        occlusion.addBubble(first, 0, 0, 1, 1, NO_MARGIN, false);
        occlusion.addBubble(second, 0.5f, 0.5f, 1.5f, 1.5f, NO_MARGIN, false);
        occlusion.solve();
    }

    @Test
    void aSpeakerInFrontStaysInFrontUntilTheOtherIsClearlyNearer() {
        frame(1, 5.0, 2, 5.05);
        assertEquals(0, occlusion.rank(0));
        assertEquals(Occlusion.FADED, occlusion.target(1));

        frame(2, 5.0, 1, 5.05); // the other order of adding; id 1 is only 0.05 farther
        assertEquals(1, occlusion.rank(0)); // id 2 is speaker 0 here
        assertEquals(0, occlusion.rank(1));
        assertEquals(Occlusion.FADED, occlusion.target(0));

        frame(2, 5.0, 1, 5.11); // id 1 is now 0.11 farther: id 2 takes the front
        assertEquals(0, occlusion.rank(0));
        assertEquals(Occlusion.FADED, occlusion.target(1));
    }

    @Test
    void newSpeakersRankByDistanceAlone() {
        frame(1, 5.0, 2, 5.05);
        frame(1, 5.05, 3, 5.0);
        assertEquals(0, occlusion.rank(1));
        assertEquals(1, occlusion.rank(0));
    }

    @Test
    void aSpeakerGoneForAFrameLosesItsPlace() {
        frame(1, 5.0, 2, 5.05);
        occlusion.clear();
        int only = occlusion.addSpeaker(2, 5.05, 5.05);
        occlusion.addBubble(only, 0, 0, 1, 1, NO_MARGIN, false);
        occlusion.solve();
        frame(1, 5.05, 2, 5.0);
        assertEquals(1, occlusion.rank(0));
        assertEquals(0, occlusion.rank(1));
    }

    @Test
    void aFrameWithNoSpeakersForgetsTheOrder() {
        frame(1, 5.0, 2, 5.05);
        occlusion.clear();
        occlusion.solve();
        frame(1, 5.05, 2, 5.0);
        assertEquals(1, occlusion.rank(0));
        assertEquals(0, occlusion.rank(1));
    }
}
