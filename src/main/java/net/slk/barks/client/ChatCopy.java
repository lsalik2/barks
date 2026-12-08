package net.slk.barks.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.look.ChatText;
import net.slk.barks.core.markup.ParsedLine;

/**
 * Copies bubbles into the chat, as {@code Name: line}, or the line alone for a speaker with no name, without their tags, and
 * with the player's own values.
 */
public final class ChatCopy {
    private ChatCopy() {}

    /**
     * Adds a line to the chat box: for a line cut by {@code <next>}, the whole line, its parts joined with spaces.
     *
     * @param speakerName  the name shown before the line, or {@link Component#empty()} for a speaker with none
     * @param parts        the line, parsed on the client: one part, or a line cut by {@code <next>}, each part parsed alone
     * @param elapsedTicks the ticks since its bubble arrived, so a countdown in it reads as the bubble's does at the copy,
     *                     and then stands still
     */
    public static void post(Component speakerName, List<ParsedLine<Style>> parts, int elapsedTicks) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(message(speakerName, parts, elapsedTicks));
    }

    /** The chat message for a line in one part, as {@link #message(Component, List, int)} makes it. */
    static Component message(Component speakerName, ParsedLine<Style> line, int elapsedTicks) {
        return message(speakerName, List.of(line), elapsedTicks);
    }

    /**
     * The chat message for a line: {@code barks.chat.line} with the name and the rebuilt line, or the rebuilt line alone for a
     * speaker with no name, such as a point or a screen spot. A line in parts is its parts rebuilt, joined with spaces.
     */
    static Component message(Component speakerName, List<ParsedLine<Style>> parts, int elapsedTicks) {
        Component body;
        if (parts.size() == 1) {
            body = rebuild(parts.getFirst(), elapsedTicks);
        } else {
            MutableComponent joined = Component.empty();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    joined.append(" ");
                }
                joined.append(rebuild(parts.get(i), elapsedTicks));
            }
            body = joined;
        }
        return ChatText.isNameless(speakerName) ? body : Component.translatable("barks.chat.line", speakerName, body);
    }

    /**
     * The line's glyphs as components again, in the player's own kind colours, and a countdown as it reads after the ticks
     * given.
     */
    static Component rebuild(ParsedLine<Style> line, int elapsedTicks) {
        return ChatText.rebuild(line, BarksConfig.client().kindColors, elapsedTicks);
    }
}
