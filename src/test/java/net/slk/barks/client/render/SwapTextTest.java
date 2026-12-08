package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

class SwapTextTest {
    /** One character a sink was handed. */
    private record Seen(int index, Style style, int codePoint) {}

    @Test
    void drawsOneCodePointInItsStyle() {
        SwapText text = new SwapText();
        Style bold = Style.EMPTY.withBold(true);
        text.set(0x1F600, bold); // outside the BMP, so one code point that is two chars
        List<Seen> seen = new ArrayList<>();
        assertTrue(text.accept((index, style, codePoint) -> seen.add(new Seen(index, style, codePoint))));
        assertEquals(List.of(new Seen(0, bold, 0x1F600)), seen);
        assertSame(bold, seen.getFirst().style());

        text.set('x', Style.EMPTY);
        seen.clear();
        text.accept((index, style, codePoint) -> seen.add(new Seen(index, style, codePoint)));
        assertEquals(List.of(new Seen(0, Style.EMPTY, 'x')), seen, "set again, it draws the new one");
    }
}
