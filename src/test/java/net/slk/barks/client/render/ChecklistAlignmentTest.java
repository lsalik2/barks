package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.Paint;
import org.junit.jupiter.api.Test;

class ChecklistAlignmentTest {
    /** The styles that centre their rows. */
    private static final BubbleStyleKind[] CENTRING = {BubbleStyleKind.DEFAULT, BubbleStyleKind.SILVER,
        BubbleStyleKind.PARCHMENT, BubbleStyleKind.MARBLE, BubbleStyleKind.GILDED};
    /** The styles that start their rows at the left. */
    private static final BubbleStyleKind[] LEFT = {BubbleStyleKind.TOOLTIP, BubbleStyleKind.PIXEL,
        BubbleStyleKind.PANEL};

    private static Glyph<String> letter() {
        return new Glyph<>('a', "s", Set.of(), 0, 1f);
    }

    private static Glyph<String> label(Label label) {
        return new Glyph<>(Glyph.OBJECT, "s", Set.of(), 0, 1f, new Look(Paint.PLAIN, null, null, label), List.of());
    }

    private static boolean centres(BubbleStyleKind kind, List<Glyph<String>> line) {
        return BubbleRenderer.centresRows(Styles.of(kind), line);
    }

    @Test
    void aTaskMarkStartsEveryRowAtTheLeftOnTheCentringStyles() {
        for (BubbleStyleKind kind : CENTRING) {
            assertEquals(false, centres(kind, List.of(letter(), label(new Label.Fixed("✔")))), kind.name());
            assertEquals(false, centres(kind, List.of(label(new Label.Fixed("2/5")))), kind.name());
        }
    }

    @Test
    void aCountdownAloneOrNoLabelKeepsTheStylesAlignment() {
        for (BubbleStyleKind kind : CENTRING) {
            assertEquals(true, centres(kind, List.of(letter(), label(new Label.Countdown(100)))), kind.name());
            assertEquals(true, centres(kind, List.of(letter(), letter())), kind.name());
        }
        for (BubbleStyleKind kind : LEFT) {
            assertEquals(false, centres(kind, List.of(letter())), kind.name());
        }
    }

    @Test
    void aLeftStyleStaysLeftWithATaskMark() {
        for (BubbleStyleKind kind : LEFT) {
            assertEquals(false, centres(kind, List.of(label(new Label.Fixed("○")))), kind.name());
        }
    }
}
