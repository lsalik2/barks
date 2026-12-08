package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.Picture;
import net.slk.barks.core.markup.StyledRun;
import org.junit.jupiter.api.Test;

class TypingScheduleTest {
    private static List<Glyph<String>> glyphs(String markup) {
        return BarkMarkup.parse(List.of(new StyledRun<>(markup, "s"))).glyphs();
    }

    @Test
    void evenRevealWithoutPauses() {
        TypingSchedule schedule = TypingSchedule.of(glyphs("abcd"), 8);
        assertEquals(2, schedule.revealTick(0));
        assertEquals(4, schedule.revealTick(1));
        assertEquals(6, schedule.revealTick(2));
        assertEquals(8, schedule.revealTick(3));
        assertEquals(0, schedule.visibleCount(1.5f));
        assertEquals(1, schedule.visibleCount(2f));
        assertEquals(1, schedule.visibleCount(3.9f));
        assertEquals(4, schedule.visibleCount(8f));
    }

    @Test
    void emphasisedLettersTakeLonger() {
        TypingSchedule schedule = TypingSchedule.of(glyphs("ab<em>cd</em>"), 7, 0.4f);
        assertEquals(1, schedule.time(0), 1e-6);
        assertEquals(2, schedule.time(1), 1e-6);
        assertEquals(4.5, schedule.time(2), 1e-6);
        assertEquals(7, schedule.time(3), 1e-6);
        assertEquals(1, schedule.revealTick(0));
        assertEquals(2, schedule.revealTick(1));
        assertEquals(5, schedule.revealTick(2));
        assertEquals(7, schedule.revealTick(3));
    }

    @Test
    void pausesShiftLaterGlyphs() {
        TypingSchedule schedule = TypingSchedule.of(glyphs("ab<pause:4>c"), 10);
        assertEquals(2, schedule.revealTick(0));
        assertEquals(4, schedule.revealTick(1));
        assertEquals(10, schedule.revealTick(2));
        assertEquals(2, schedule.visibleCount(9.5f));
    }

    @Test
    void pausesLongerThanTypingAreScaled() {
        TypingSchedule schedule = TypingSchedule.of(glyphs("<pause:20>a"), 10);
        assertEquals(10, schedule.revealTick(0));
    }

    @Test
    void zeroTypingRevealsEverythingAtOnce() {
        List<Glyph<String>> glyphs = glyphs("He<pause:5>llo");
        TypingSchedule schedule = TypingSchedule.of(glyphs, 0);
        assertEquals(glyphs.size(), schedule.visibleCount(0f));
    }

    @Test
    void aPictureTakesALettersSlot() {
        List<Glyph<String>> glyphs = new ArrayList<>(glyphs("ab"));
        glyphs.add(new Glyph<>(Glyph.OBJECT, "s", Set.of(), 0, 1f,
                new Look(Paint.PLAIN, null, new Picture("minecraft:diamond", false)), List.of()));
        TypingSchedule schedule = TypingSchedule.of(glyphs, 9);
        assertEquals(3, schedule.revealTick(0));
        assertEquals(6, schedule.revealTick(1));
        assertEquals(9, schedule.revealTick(2));
    }

    @Test
    void aCutScheduleKeepsItsTimesAndAddsTheDash() {
        TypingSchedule schedule = TypingSchedule.of(glyphs("abcd"), 8).cut(2, 5.5);
        assertEquals(2, schedule.time(0), 1e-6);
        assertEquals(4, schedule.time(1), 1e-6);
        assertEquals(5.5, schedule.time(2), 1e-6);
        assertEquals(3, schedule.visibleCount(100f));
        // Glyphs kept that were due after the cut, as a marked cut lands at its marker before typing gets there, show at it.
        TypingSchedule early = TypingSchedule.of(glyphs("abcd"), 8).cut(3, 3);
        assertEquals(2, early.time(0), 1e-6);
        assertEquals(3, early.time(1), 1e-6);
        assertEquals(3, early.time(2), 1e-6);
        assertEquals(3, early.time(3), 1e-6);
        assertEquals(4, early.visibleCount(3f));
        assertEquals(-3, TypingSchedule.of(glyphs("abcd"), 8).cut(0, -3).time(0), 1e-6);
    }
}
