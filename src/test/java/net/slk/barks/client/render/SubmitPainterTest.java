package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SubmitPainterTest {
    @Test
    void aBubblesOwnPassSubmitsAllButTheClear() {
        assertTrue(SubmitPainter.shows(0xFF123456, false));
        assertTrue(SubmitPainter.shows(0x05123456, false), "even one too faint to draw: its own pass is as before");
        assertFalse(SubmitPainter.shows(0x00123456, false));
    }

    @Test
    void theFaintPassLeavesOutWhatTheTextShaderWouldntDraw() {
        // The text shader discards alpha under 0.1: 26 of 255 and up is drawn.
        assertTrue(SubmitPainter.shows(26 << 24, true));
        assertFalse(SubmitPainter.shows(25 << 24 | 0xFFFFFF, true));
    }

    @Test
    void theFaintPassIsFaintThenFadedForOverlap() {
        float faint = BubbleRenderer.FAINT_ALPHA; // at a speaker's full faint
        assertEquals(102, SubmitPainter.fade(0xFFFFFFFF, faint, 1f) >>> 24, "white text: 255 at 0.4");
        // The Default style's fill at its default darkness, 0.35, is 89 of 255: at 0.4 it is 35, still drawn.
        assertEquals(35, SubmitPainter.fade(0x59000000, faint, 1f) >>> 24);
        // Faded behind a nearer speaker's bubble, to a quarter, it stays at the least the text shader draws, as its own pass
        // does, rather than going under it.
        int text = SubmitPainter.fade(0xFFFFFFFF, faint, Occlusion.FADED);
        int fill = SubmitPainter.fade(0x59000000, faint, Occlusion.FADED);
        assertEquals(Occlusion.MIN_VISIBLE_ALPHA, text >>> 24);
        assertEquals(Occlusion.MIN_VISIBLE_ALPHA, fill >>> 24);
        assertTrue(SubmitPainter.shows(text, true) && SubmitPainter.shows(fill, true));
    }
}
