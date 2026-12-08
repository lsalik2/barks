package net.slk.barks.core.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.MarkupContext;
import org.junit.jupiter.api.Test;

class ComponentLinesTest {
    @Test
    void everyStyleIsMinecraftsOwn() {
        Style style = ComponentLines.parse(Component.literal("<b><i><u><st><obf>x"), MarkupContext.plain())
                .glyphs().stream().map(Glyph::style).findFirst().orElseThrow();
        assertTrue(style.isBold() && style.isItalic() && style.isUnderlined() && style.isStrikethrough()
                && style.isObfuscated());
    }

    @Test
    void enchantedLettersUseTheAltFont() {
        List<Glyph<Style>> glyphs = ComponentLines.parse(Component.literal("a<enchanted>b</enchanted>c"), MarkupContext.plain()).glyphs();
        assertEquals(new FontDescription.Resource(Identifier.withDefaultNamespace("alt")), glyphs.get(1).style().getFont());
        assertNotEquals(glyphs.get(1).style().getFont(), glyphs.get(0).style().getFont());
        assertNotEquals(glyphs.get(1).style().getFont(), glyphs.get(2).style().getFont());
    }
}
