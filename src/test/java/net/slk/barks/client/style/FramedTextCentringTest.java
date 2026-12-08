package net.slk.barks.client.style;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.Placement;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Where a one-row line lands in a box wider than its text: a short line under a speaker's name tab wider than it, whose
 * box widens to hold the tab ({@link BubbleBox#tabWiden}). In every style the row should have as much room on its left as
 * on its right, give or take a pixel.
 */
class FramedTextCentringTest {
    /** A short line, as "Hmm." is in the game font. */
    private static final int TEXT_WIDTH = 20;
    /** A speaker's name wider than the line, as "Villager" is. */
    private static final int NAME_WIDTH = 40;

    @ParameterizedTest
    @EnumSource(BubbleStyleKind.class)
    void aOneRowLineSitsInTheMiddleOfABoxWidenedForItsTab(BubbleStyleKind kind) {
        BubbleStyle style = Styles.of(kind);
        BubbleBox plain = BubbleBox.of(TEXT_WIDTH, 8, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
        BubbleBox tabbed = plain.withTab(NAME_WIDTH);
        BubbleMetrics own = style.paint(plain, (x0, y0, x1, y1, argb) -> {});
        BubbleMetrics m = style.paint(tabbed, (x0, y0, x1, y1, argb) -> {});
        assertTrue(m.width() > own.width(), kind + ": the box widens for the tab, " + own.width() + " -> " + m.width());
        // where the renderer starts the row (BubbleRenderer.look -> TextLayout.place, as Placement.rowX)
        int rowX = Placement.rowX(m.textX(), TEXT_WIDTH, TEXT_WIDTH, style.centredText());
        int leftGap = rowX;
        int rightGap = m.width() - (rowX + TEXT_WIDTH);
        assertTrue(Math.abs(leftGap - rightGap) <= 1, kind + ": the row starts at x " + rowX + " in a box " + m.width()
                + " wide, " + leftGap + " px from its left and " + rightGap + " px from its right");
    }
}
