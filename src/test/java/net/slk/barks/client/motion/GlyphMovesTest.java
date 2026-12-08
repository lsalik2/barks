package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.core.markup.BarkMarkup;
import org.junit.jupiter.api.Test;

class GlyphMovesTest {
    private static final float EPS = 1e-4f;

    private static GlyphPose text(BarkTextMotion m, Set<String> tags, int i, float t, float typedAt) {
        GlyphPose g = new GlyphPose();
        GlyphMoves.text(g, m, tags, i, 10, t, typedAt, 1);
        return g;
    }

    private static GlyphPose appear(BarkLetters l, float since) {
        GlyphPose g = new GlyphPose();
        GlyphMoves.appear(g, l, since);
        return g;
    }

    private static GlyphPose emph(BarkEmphasis e, float since, float t, boolean reduced) {
        GlyphPose g = new GlyphPose();
        GlyphMoves.emphasise(g, e, since, t, 4, reduced);
        return g;
    }

    @Test
    void textMotions() {
        Set<String> none = Set.of();
        GlyphPose wave = text(BarkTextMotion.wave(), none, 2, 10, 0);
        assertEquals(0f, wave.dx, EPS);
        assertEquals(1.46587f, wave.dy, EPS);
        assertEquals(-0.39109f, text(BarkTextMotion.hop(), none, 3, 10, 0).dy, EPS);
        assertEquals(0f, text(BarkTextMotion.hop(), none, 3, 5, 0).dy, EPS);
        GlyphPose shake = text(BarkTextMotion.shake(), none, 0, 3, 0);
        assertEquals(0.07711f, shake.dx, EPS);
        assertEquals(0.74867f, shake.dy, EPS);
        GlyphPose shiver = text(BarkTextMotion.shiver(), none, 4, 12, 0);
        assertEquals(-0.27638f, shiver.dx, EPS);
        assertEquals(-0.04917f, shiver.dy, EPS);
        assertEquals(1.23532f, text(BarkTextMotion.droop(), none, 3, 20, 5).dy, EPS);
        GlyphPose wobble = text(BarkTextMotion.wobble(), none, 2, 10, 0);
        assertEquals(-0.5155f, wobble.dx, EPS);
        assertEquals(-0.59982f, wobble.dy, EPS);
        assertEquals(1.22592f, text(BarkTextMotion.pulse(), none, 1, 10, 0).scale, EPS);
    }

    @Test
    void aTagMovesAGlyphOfAStillLine() {
        assertEquals(1.46587f, text(BarkTextMotion.still(), Set.of(BarkMarkup.WAVE), 2, 10, 0).dy, EPS);
    }

    @Test
    void eachTagMovesAGlyphAsItsMoveDoesByDefault() {
        BarkTextMotion[] moves = {BarkTextMotion.wave(), BarkTextMotion.hop(), BarkTextMotion.shake(), BarkTextMotion.shiver(),
            BarkTextMotion.droop(), BarkTextMotion.wobble(), BarkTextMotion.pulse()};
        String[] tags = {BarkMarkup.WAVE, BarkMarkup.HOP, BarkMarkup.SHAKE, BarkMarkup.SHIVER, BarkMarkup.DROOP,
            BarkMarkup.WOBBLE, BarkMarkup.PULSE};
        for (int k = 0; k < moves.length; k++) {
            for (float t : new float[] {3, 10, 20}) {
                GlyphPose own = text(moves[k], Set.of(), 3, t, 1);
                GlyphPose tagged = text(BarkTextMotion.still(), Set.of(tags[k]), 3, t, 1);
                assertEquals(own.dx, tagged.dx, EPS, tags[k]);
                assertEquals(own.dy, tagged.dy, EPS, tags[k]);
                assertEquals(own.scale, tagged.scale, EPS, tags[k]);
            }
        }
    }

    @Test
    void lettersAppear() {
        assertEquals(0.5f, appear(BarkLetters.fade(), 2).alpha, EPS);
        assertEquals(-0.75f, appear(BarkLetters.drop(), 2.5f).dy, EPS);
        assertEquals(0.5f, appear(BarkLetters.rise(), 2.5f).dy, EPS);
        assertEquals(0.8f, appear(BarkLetters.pop(), 1).scale, EPS);
        assertEquals(1.2f, appear(BarkLetters.pop(), 3).scale, EPS);
        GlyphPose slam = appear(BarkLetters.slam(), 2);
        assertEquals(2.125f, slam.scale, EPS);
        assertEquals(1f, slam.alpha, EPS);
        assertEquals(0.75f, appear(BarkLetters.slide(), 2.5f).dx, EPS);
    }

    @Test
    void stretchEmphasis() {
        float[] at = {1.5f, 5, 30, 33};
        float[] lx = {1.6125f, 1.7f, 0.79421f, 1f};
        for (int i = 0; i < at.length; i++) {
            GlyphPose g = emph(BarkEmphasis.stretch(), at[i], at[i], false);
            assertEquals(lx[i], g.layoutX, EPS, "layoutX at " + at[i]);
            assertEquals(1f, g.layoutY, EPS);
        }
    }

    @Test
    void swellEmphasis() {
        GlyphPose g = emph(BarkEmphasis.swell(), 1.5f, 1.5f, false);
        assertEquals(1.7f, g.layoutX, EPS);
        assertEquals(1.7f, g.layoutY, EPS);
        GlyphPose held = emph(BarkEmphasis.swell().untilItGoes(), 100, 100, false);
        assertEquals(1.8f, held.layoutX, EPS);
        assertEquals(1.8f, held.layoutY, EPS);
    }

    @Test
    void stretchAndSwellHoldALettersRoomAtFour() {
        GlyphPose wide = emph(BarkEmphasis.stretch().width(1000).untilItGoes(), 100, 100, false);
        assertEquals(GlyphPose.MAX_ROOM, wide.layoutX, EPS, "a data file can't make the box as wide as it likes");
        assertEquals(1f, wide.layoutY, EPS);
        GlyphPose big = emph(BarkEmphasis.swell().size(1000).untilItGoes(), 100, 100, false);
        assertEquals(GlyphPose.MAX_ROOM, big.layoutX, EPS);
        assertEquals(GlyphPose.MAX_ROOM, big.layoutY, EPS);
        assertEquals(3f, emph(BarkEmphasis.stretch().width(3).untilItGoes(), 100, 100, false).layoutX, EPS);
        assertEquals(4f, emph(BarkEmphasis.stretch().width(1000), 0, 200, true).layoutX, EPS, "reduced motion too");
    }

    @Test
    void theRoomIsHeldBeforeTheEasing() {
        // Mid snap back: the run ends at 4, so the word settles from 4 + 3 + 20 ticks, and half a tick on it is part way.
        float settling = 27.5f;
        GlyphPose four = emph(BarkEmphasis.stretch().width(4), settling, settling, false);
        assertTrue(four.layoutX > 1 && four.layoutX < 4, "part way back, got " + four.layoutX);
        assertEquals(four.layoutX, emph(BarkEmphasis.stretch().width(1000), settling, settling, false).layoutX, EPS,
                "a huge width settles back as 4 does");
    }

    @Test
    void theSnapBackNeverTakesTheRoomBelowZeroOrPastFour() {
        // The overshoot is deepest 0.6 of the way through the 6 ticks of settling, which start at 4 + 3 + 20.
        float deepest = 30.6f;
        GlyphPose stretch = emph(BarkEmphasis.stretch().width(3).snapBack(0.8f), deepest, deepest, false);
        assertEquals(0f, stretch.layoutX, EPS, "1 + 2 x -0.8 is held at 0, a room a mod can set back");
        for (float bounce : new float[] {0.8f, 5}) {
            GlyphPose swell = emph(BarkEmphasis.swell().size(3).bounceBack(bounce), deepest, deepest, false);
            assertEquals(0f, swell.layoutX, EPS, "bounceBack " + bounce);
            assertEquals(0f, swell.layoutY, EPS, "bounceBack " + bounce);
        }
        GlyphPose narrow = emph(BarkEmphasis.stretch().width(0.1f).snapBack(10), deepest, deepest, false);
        assertEquals(GlyphPose.MAX_ROOM, narrow.layoutX, EPS, "1 + -0.9 x -10 is held at 4");
    }

    @Test
    void stampEmphasis() {
        GlyphPose g = new GlyphPose();
        float jolt = GlyphMoves.emphasise(g, BarkEmphasis.stamp(), 1, 1, 4, false);
        assertEquals(2.875f, g.scale, EPS);
        assertEquals(0f, jolt, EPS);
        GlyphPose h = new GlyphPose();
        assertEquals(2f, GlyphMoves.emphasise(h, BarkEmphasis.stamp(), 6, 6, 4, false), EPS);
        assertEquals(1f, h.scale, EPS);
    }

    @Test
    void reducedMotionHoldsStretchAndSkipsStamp() {
        assertEquals(1.7f, emph(BarkEmphasis.stretch(), 0, 200, true).layoutX, EPS);
        GlyphPose g = new GlyphPose();
        assertEquals(0f, GlyphMoves.emphasise(g, BarkEmphasis.stamp(), 1, 1, 4, true), EPS);
        assertEquals(1f, g.scale, EPS);
    }
}
