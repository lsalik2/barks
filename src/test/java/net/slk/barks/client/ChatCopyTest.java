package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import org.junit.jupiter.api.Test;

class ChatCopyTest {
    private static final Style RED = Style.EMPTY.withColor(ChatFormatting.RED);

    private static ParsedLine<Style> line() {
        return BarkMarkup.parse(List.of(new StyledRun<>("I am <shake>very", Style.EMPTY), new StyledRun<>(" angry</shake>!", RED)));
    }

    @Test
    void rebuiltLineGroupsGlyphsByStyleWithoutTags() {
        Component rebuilt = ChatCopy.rebuild(line(), 0);
        assertEquals("I am very angry!", rebuilt.getString());
        List<Component> parts = rebuilt.getSiblings();
        assertEquals(2, parts.size());
        assertEquals("I am very", parts.get(0).getString());
        assertEquals(Style.EMPTY, parts.get(0).getStyle());
        assertEquals(" angry!", parts.get(1).getString());
        assertEquals(RED, parts.get(1).getStyle());
    }

    @Test
    void messageIsNameThenLine() {
        Component name = Component.literal("Researcher");
        Component message = ChatCopy.message(name, line(), 0);
        TranslatableContents contents = (TranslatableContents) message.getContents();
        assertEquals("barks.chat.line", contents.getKey());
        assertEquals(2, contents.getArgs().length);
        assertEquals(name, contents.getArgs()[0]);
        assertArrayEquals(new String[] {"I am very", " angry!"},
                ((Component) contents.getArgs()[1]).getSiblings().stream().map(Component::getString).toArray());
    }

    /** A speaker with no name, such as a point or a screen spot, sends Component.empty(): the copy is just the line's words. */
    @Test
    void aNamelessMessageIsJustTheLine() {
        Component message = ChatCopy.message(Component.empty(), line(), 0);
        assertEquals("I am very angry!", message.getString());
        assertEquals(List.of("I am very", " angry!"), message.getSiblings().stream().map(Component::getString).toList(),
                "the rebuilt line itself, not barks.chat.line around it");
    }

    /** A line cut by {@code <next>} is copied whole: its parts, each rebuilt, joined with spaces. */
    @Test
    void aLineInPartsIsCopiedWholeWithSpaces() {
        List<ParsedLine<Style>> parts = List.of(BarkMarkup.parse(List.of(new StyledRun<>("One", Style.EMPTY))),
                BarkMarkup.parse(List.of(new StyledRun<>("Two", RED))), BarkMarkup.parse(List.of(new StyledRun<>("Three", Style.EMPTY))));
        Component message = ChatCopy.message(Component.empty(), parts, 0);
        assertEquals("One Two Three", message.getString());
        assertEquals(RED, message.getSiblings().get(2).getSiblings().getFirst().getStyle(), "each part keeps its styles");
    }
}
