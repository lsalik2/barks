package net.slk.barks.core.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.Filled;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.TagKind;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.junit.jupiter.api.Test;

class ChatTextTest {
    private static final MarkupContext<Style> CONTEXT = MarkupContext.<Style>plain()
            .withStyler(ComponentLines.STYLER)
            .withItems(id -> id.equals("minecraft:diamond")
                    ? Optional.of(new MarkupContext.ItemName("Diamond", "item.minecraft.diamond")) : Optional.empty())
            .withKeys(mapping -> Optional.of("E"));

    private static Component chat(String text, KindColors kinds) {
        return ChatText.rebuild(ComponentLines.parse(Component.literal(text), CONTEXT), kinds);
    }

    private static ParsedLine<Style> parse(String text, MarkupContext.Values<Style> values) {
        return ComponentLines.parse(Component.literal(text), CONTEXT.withValues(values));
    }

    private static MarkupContext.Values<Style> values(Map<ValueRef, Resolved> values) {
        return FilledValues.of(new ReaderValues(values), ComponentLines::runs);
    }

    private static Component part(Component c, int i) {
        return c.getSiblings().get(i);
    }

    @Test
    void kindsAndNamedColoursTakeTheirDarkShadeAndExactOnesStay() {
        Component c = chat("<item>a</item><black>b</black><#123456>c</#123456>", KindColors.DEFAULTS);
        assertEquals(TextColor.fromRgb(0x55FFFF), part(c, 0).getStyle().getColor());
        assertEquals(TextColor.fromRgb(0x8A8A8A), part(c, 1).getStyle().getColor());
        assertEquals(TextColor.fromRgb(0x123456), part(c, 2).getStyle().getColor());
    }

    @Test
    void aKeyIsAKeybindAndAWordlessItemItsTranslatableName() {
        Component c = chat("Press <key:key.inventory> for <item:minecraft:diamond/>", KindColors.DEFAULTS);
        assertEquals("key.inventory", ((KeybindContents) part(c, 1).getContents()).getName());
        TranslatableContents item = (TranslatableContents) part(c, 3).getContents();
        assertEquals("item.minecraft.diamond", item.getKey());
        assertEquals("Diamond", item.getFallback());
        assertFalse(c.getString().contains("￼"), "no picture in chat");
    }

    @Test
    void rainbowAndGradientStandStillLetterByLetter() {
        Component c = chat("<rainbow>ab</rainbow>", KindColors.DEFAULTS);
        assertEquals(TextColor.fromRgb(Shades.rainbow(1, 0, false)), part(c, 1).getStyle().getColor());
    }

    @Test
    void stylesSurviveAndThePlayersKindColoursApply() {
        Component c = chat("<i><u><item>x</item></u></i>", KindColors.DEFAULTS.with(TagKind.ITEM, NamedColor.RED));
        Style style = part(c, 0).getStyle();
        assertTrue(style.isItalic() && style.isUnderlined());
        assertEquals(TextColor.fromRgb(0xFF5555), style.getColor());
    }

    @Test
    void aMultiLetterKeyStaysOneKeybindInsideARainbow() {
        MarkupContext<Style> context = CONTEXT.withKeys(mapping -> Optional.of("Left Shift"));
        Component c = ChatText.rebuild(ComponentLines.parse(Component.literal("<rainbow>a<key:key.sneak></rainbow>"), context),
                KindColors.DEFAULTS);
        assertEquals(2, c.getSiblings().size());
        assertEquals(TextColor.fromRgb(Shades.rainbow(0, 0, false)), part(c, 0).getStyle().getColor());
        assertEquals("key.sneak", ((KeybindContents) part(c, 1).getContents()).getName());
        assertEquals(TextColor.fromRgb(Shades.rainbow(1, 0, false)), part(c, 1).getStyle().getColor());
    }

    @Test
    void aWordlessItemNameStaysOneTextInsideAGradient() {
        Component c = chat("<gradient:red:blue><item:minecraft:diamond/></gradient>", KindColors.DEFAULTS);
        assertEquals(1, c.getSiblings().size());
        assertEquals("item.minecraft.diamond", ((TranslatableContents) part(c, 0).getContents()).getKey());
    }

    @Test
    void aMarkIsItsTextInItsColour() {
        ParsedLine<Style> line = parse("<task:level:30> go",
                values(Map.of(new ValueRef.Level(), new Resolved.Of(BarkValue.number(30)))));
        Component c = ChatText.rebuild(line, KindColors.DEFAULTS, 0);
        assertEquals("✔ go", c.getString());
        assertEquals("✔", part(c, 0).getString());
        assertEquals(TextColor.fromRgb(NamedColor.GREEN.dark()), part(c, 0).getStyle().getColor());
        assertEquals(" go", part(c, 1).getString());
        assertNull(part(c, 1).getStyle().getColor());
    }

    @Test
    void aCountdownIsFrozenAtTheElapsedTicks() {
        MarkupContext.Values<Style> values = ref -> ref.equals(new ValueRef.Mod("a:b"))
                ? new Filled.Countdown<>(5440) : new Filled.Missing<>();
        ParsedLine<Style> line = parse("<value:a:b>", values);
        assertEquals("4:32", ChatText.rebuild(line, KindColors.DEFAULTS, 0).getString());
        assertEquals("4:22", ChatText.rebuild(line, KindColors.DEFAULTS, 200).getString());
        assertEquals("4:32", ChatText.rebuild(line, KindColors.DEFAULTS).getString(), "without the ticks, as it started");
        Component c = ChatText.rebuild(parse("Next in <value:a:b>!", values), KindColors.DEFAULTS, 200);
        assertEquals(List.of("Next in ", "4:22", "!"), c.getSiblings().stream().map(Component::getString).toList(),
                "the countdown is its own part");
    }

    @Test
    void aValuesLettersKeepTheirStyles() {
        Component ann = Component.literal("Ann").withStyle(ChatFormatting.BOLD);
        ParsedLine<Style> line = parse("<i><level></i> <player>", values(Map.of(
                new ValueRef.Level(), new Resolved.Of(BarkValue.number(9)),
                new ValueRef.Player(), new Resolved.Of(BarkValue.text(ann)))));
        Component c = ChatText.rebuild(line, KindColors.DEFAULTS, 0);
        assertEquals("9 Ann", c.getString());
        assertEquals("9", part(c, 0).getString());
        assertTrue(part(c, 0).getStyle().isItalic(), "a number takes the styles around it");
        assertEquals("Ann", part(c, 2).getString());
        assertTrue(part(c, 2).getStyle().isBold(), "a text value keeps its own styles");
        assertFalse(part(c, 2).getStyle().isItalic());
    }
}
