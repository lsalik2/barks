package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlacementTest {
    @Test
    void fullyVisibleInsideEightyPercent() {
        assertEquals(1f, Placement.distanceAlpha(19.2, 24));
        assertEquals(1f, Placement.distanceAlpha(0, 24));
    }

    @Test
    void fadesOverTheLastTwentyPercent() {
        assertEquals(0.5f, Placement.distanceAlpha(21.6, 24), 1e-4);
    }

    @Test
    void hiddenAtAndBeyondRange() {
        assertEquals(0f, Placement.distanceAlpha(24, 24));
        assertEquals(0f, Placement.distanceAlpha(30, 24));
    }

    @Test
    void theFarFadeLeavesABubbleWholeUpToItsStart() {
        assertEquals(1f, Placement.farAlpha(0, 24, 8, 0.35));
        assertEquals(1f, Placement.farAlpha(5, 24, 8, 0.35));
        assertEquals(1f, Placement.farAlpha(8, 24, 8, 0.35), "at the start");
        assertEquals(1f, Placement.farAlpha(4, 64, 4, 0.1), "at the shortest start, with the faintest far opacity");
    }

    @Test
    void theFarFadeComesToTheFarOpacityAtTheRange() {
        assertEquals(0.35f, Placement.farAlpha(24, 24, 8, 0.35), 1e-6);
        assertEquals(0.35f, Placement.farAlpha(30, 24, 8, 0.35), 1e-6, "and stays there past it");
        assertEquals(0.1f, Placement.farAlpha(64, 64, 4, 0.1), 1e-6);
        assertEquals(1f, Placement.farAlpha(24, 24, 8, 1), 1e-6, "a far opacity of 1 is no fade");
    }

    @Test
    void halfwayFromItsStartToTheRangeTheFarFadeIsHalfwayDown() {
        assertEquals(1 - (1 - 0.35f) / 2, Placement.farAlpha(16, 24, 8, 0.35), 1e-6);
        assertEquals(1 - (1 - 0.1f) / 2, Placement.farAlpha(34, 64, 4, 0.1), 1e-6);
        assertEquals(1 - (1 - 0.6f) / 2, Placement.farAlpha(28, 32, 24, 0.6), 1e-6);
    }

    @Test
    void theFarFadeNeverRisesWithDistanceAndLeavesEitherEndGently() {
        double[][] fades = {{24, 8, 0.35}, {64, 4, 0.1}, {8.5, 8, 0.35}, {64, 32, 0.6}, {24, 8, 1}};
        for (double[] fade : fades) {
            double range = fade[0];
            double start = fade[1];
            float far = (float) fade[2];
            float last = 1f;
            for (int i = 0; i <= 1200; i++) {
                double distance = range * 1.2 * i / 1200;
                float alpha = Placement.farAlpha(distance, range, start, far);
                assertTrue(alpha <= last, "range " + range + " from " + start + ", at " + distance + ": " + alpha
                        + " after " + last);
                assertTrue(alpha >= far && alpha <= 1f, "between the far opacity and 1, at " + distance + ": " + alpha);
                last = alpha;
            }
        }
        double step = (24 - 8) / 100.0;
        assertTrue(Placement.farAlpha(8 + step, 24, 8, 0.35) > 0.999f, "it leaves 1 gently");
        assertTrue(Placement.farAlpha(24 - step, 24, 8, 0.35) < 0.351f, "and comes to the far opacity gently");
    }

    @Test
    void noFarFadeWhereItWouldStartAtOrPastTheRange() {
        assertEquals(1f, Placement.farAlpha(7.9, 8, 8, 0.35), "a whisper's 8-block range, from 8");
        assertEquals(1f, Placement.farAlpha(8, 8, 8, 0.35));
        assertEquals(1f, Placement.farAlpha(20, 8, 8, 0.35), "past the range too: the range fade hides it there");
        assertEquals(1f, Placement.farAlpha(16, 12, 32, 0.1), "a start past the range");
    }

    @Test
    void nearTheCameraABubbleFadesOutBetweenItsTwoDistances() {
        assertEquals(1f, Placement.nearAlpha(2.0, 2.0, 1.0));
        assertEquals(1f, Placement.nearAlpha(30, 2.0, 1.0));
        assertEquals(0f, Placement.nearAlpha(1.0, 2.0, 1.0));
        assertEquals(0f, Placement.nearAlpha(0.2, 2.0, 1.0));
        assertEquals(0.5f, Placement.nearAlpha(1.5, 2.0, 1.0), 1e-6);
    }

    @Test
    void theNearFadeRisesSteadilyFromGoneToFull() {
        float last = Placement.nearAlpha(1.0, 2.0, 1.0);
        for (int i = 1; i <= 100; i++) {
            float alpha = Placement.nearAlpha(1.0 + i / 100.0, 2.0, 1.0);
            assertTrue(alpha >= last, "at " + (1.0 + i / 100.0) + ": " + alpha + " after " + last);
            last = alpha;
        }
        assertEquals(1f, last);
        assertTrue(Placement.nearAlpha(1.05, 2.0, 1.0) < 0.05f, "it leaves 0 gently");
        assertTrue(Placement.nearAlpha(1.95, 2.0, 1.0) > 0.95f, "and comes to 1 gently");
    }

    @Test
    void aRepliesNearFadeIsItsOwn() {
        assertEquals(1f, Placement.nearAlpha(Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE));
        assertEquals(0f, Placement.nearAlpha(Placement.REPLY_NEAR_GONE, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE));
        assertEquals(0.5f, Placement.nearAlpha(1.0, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE), 1e-6);
    }

    @Test
    void aReplyFadedUpCloseIsNotAimedAtUnder20PercentAndIsAgainFrom30() {
        // About 0.8 blocks off, a reply is at 2-4% of its opacity, barely there: it isn't aimed at, so the attack goes on.
        float near = Placement.nearAlpha(0.8, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE);
        assertTrue(near >= BubbleRenderer.MIN_ALPHA && near < 0.05f, "drawn, faintly: " + near);
        assertFalse(Placement.aimable(near, true), "0.8 blocks off, at " + near + ", one aimable last frame isn't");
        assertFalse(Placement.aimable(near, false), "nor is one that wasn't");
        assertTrue(Placement.aimable(Placement.REPLY_AIM_DOWN, true), "one that was stays aimable down to 20%");
        assertFalse(Placement.aimable(0.19f, true), "and stops under it");
        assertFalse(Placement.aimable(0.25f, false), "one that wasn't isn't at 25%");
        assertFalse(Placement.aimable(0.29f, false), "nor at 29%");
        assertTrue(Placement.aimable(Placement.REPLY_AIM_UP, false), "but is at 30%");
        assertTrue(Placement.aimable(Placement.nearAlpha(0.95, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE), false),
                "0.95 blocks off, over 30%");
        assertTrue(Placement.aimable(1f, false));
    }

    @Test
    void withFadeUpCloseOffAReplyStaysWholeAndAimableHoweverClose() {
        for (double distance : new double[] {0, 0.5, Placement.REPLY_NEAR_GONE, 0.85, 1.0, Placement.REPLY_NEAR_FULL, 3}) {
            float near = Placement.replyNear(distance, false);
            assertEquals(1f, near, "off, " + distance + " blocks off, a reply has no near fade");
            assertTrue(Placement.aimable(near, false) && Placement.aimable(near, true), "and is aimable, " + distance
                    + " blocks off, whatever it was last frame");
        }
        // On, the default, as before: the reply's own near fade, and under its aim floor 0.5 blocks off.
        for (double distance : new double[] {0, 0.5, 0.85, 1.0, 1.1, 3}) {
            assertEquals(Placement.nearAlpha(distance, Placement.REPLY_NEAR_FULL, Placement.REPLY_NEAR_GONE),
                    Placement.replyNear(distance, true), "on, " + distance + " blocks off");
        }
        assertEquals(0f, Placement.replyNear(0.5, true));
        assertFalse(Placement.aimable(Placement.replyNear(0.5, true), true), "on, 0.5 blocks off, it isn't aimable");
    }

    @Test
    void aReplyBobbingAboutTheAimFloorDoesNotBlink() {
        // The view bobs as the player walks: its near fade going back and forth about a quarter, the reply stays as it was.
        boolean aimable = true;
        for (float near : new float[] {0.3f, 0.24f, 0.27f, 0.21f, 0.26f, 0.22f}) {
            aimable = Placement.aimable(near, aimable);
            assertTrue(aimable, "bobbing about a quarter from over it, at " + near);
        }
        aimable = Placement.aimable(0.15f, aimable);
        assertFalse(aimable, "under 20% it stops");
        for (float near : new float[] {0.24f, 0.28f, 0.22f, 0.29f, 0.25f}) {
            aimable = Placement.aimable(near, aimable);
            assertFalse(aimable, "bobbing about a quarter from under it, at " + near);
        }
    }

    @Test
    void aBubbleFadedUpCloseStopsFadingOthersUnder45PercentAndStartsAgainOver55() {
        assertEquals(0.45f, Placement.NEAR_OCCLUDES_DOWN);
        assertEquals(0.55f, Placement.NEAR_OCCLUDES_UP);
        assertTrue(Placement.nearOccludes(1f, true));
        assertTrue(Placement.nearOccludes(0.5f, true), "at half, one that faded others still does");
        assertTrue(Placement.nearOccludes(0.45f, true), "and at 45%");
        assertFalse(Placement.nearOccludes(0.44f, true), "under 45% it stops");
        assertFalse(Placement.nearOccludes(0f, true));
        assertFalse(Placement.nearOccludes(0.5f, false), "at half, one that didn't still doesn't");
        assertFalse(Placement.nearOccludes(0.55f, false), "nor at 55%");
        assertTrue(Placement.nearOccludes(0.56f, false), "over 55% it starts again");
        assertTrue(Placement.nearOccludes(1f, false));
    }

    @Test
    void aCameraBobbingAboutHalfDoesntMakeTheBubbleBehindPulse() {
        // Kept from frame to frame, as each bubble and reply keeps it: between 45% and 55%, what it did last frame holds.
        boolean occludes = true;
        for (float near : new float[] {0.6f, 0.5f, 0.47f, 0.53f, 0.46f, 0.54f}) {
            occludes = Placement.nearOccludes(near, occludes);
            assertTrue(occludes, "bobbing about half from over it, at " + near);
        }
        occludes = Placement.nearOccludes(0.4f, occludes);
        assertFalse(occludes, "under 45%");
        for (float near : new float[] {0.5f, 0.54f, 0.46f, 0.53f, 0.45f}) {
            occludes = Placement.nearOccludes(near, occludes);
            assertFalse(occludes, "bobbing about half from under it, at " + near);
        }
        assertTrue(Placement.nearOccludes(0.6f, occludes), "over 55%");
    }

    @Test
    void rowsStartAtTheTextEdgeOrCentred() {
        assertEquals(4, Placement.rowX(4, 100, 60, false));
        assertEquals(24, Placement.rowX(4, 100, 60, true));
        assertEquals(23, Placement.rowX(4, 100, 61, true)); // on the pixel grid: half a pixel goes left
        assertEquals(4, Placement.rowX(4, 100, 100, true)); // the widest row fills the text block either way
    }

    @Test
    void stackGoesUpNewestFirst() {
        assertArrayEquals(new int[] {0, 12, 34}, Placement.stackOffsets(new int[] {10, 20, 15}, new int[] {2, 2}));
        assertArrayEquals(new int[] {0}, Placement.stackOffsets(new int[] {10}, new int[0]));
        assertArrayEquals(new int[0], Placement.stackOffsets(new int[0], new int[0]));
    }

    @Test
    void gapsDifferPerPair() {
        assertArrayEquals(new int[] {0, 12, 27}, Placement.stackOffsets(new int[] {10, 10, 10}, new int[] {2, 5}));
    }
}
