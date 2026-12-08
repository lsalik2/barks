package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.ChatFormatting;
import org.junit.jupiter.api.Test;

/** The hello sends a named colour by its ordinal, and the server converts a ChatFormatting by name. */
class NamedColorWireTest {
    @Test
    void theSixteenColoursMatchChatFormattingByNameAndOrdinal() {
        assertEquals(16, NamedColor.values().length);
        for (int i = 0; i < 16; i++) {
            assertEquals(ChatFormatting.values()[i].name(), NamedColor.values()[i].name());
            assertEquals(ChatFormatting.values()[i].ordinal(), NamedColor.values()[i].ordinal());
        }
    }

    @Test
    void whiteIsTheLastColourInChatFormatting() {
        assertEquals(15, ChatFormatting.WHITE.ordinal());
    }
}
