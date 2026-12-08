package net.slk.barks.core.server;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.look.ChatText;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.markup.LineParts;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.values.ReaderValues;

/** Builds the chat line for players who do not have Barks installed, or an older Barks than the line needs. */
public final class ChatFallback {
    private ChatFallback() {
    }

    /**
     * One reply of a set, as one reader is sent it in chat.
     *
     * @param text   the reply's text, with its tags
     * @param values the reader's values for the text's value tags, empty if it has none
     * @param mine   whether the reader may pick it
     */
    public record Reply(Component text, ReaderValues values, boolean mine) {
    }

    /**
     * The chat line "speaker: text", or the text alone for a speaker with no name, for a line without value tags. As
     * {@link #line(Component, Component, ReaderValues)} with no values, so a value tag shows {@code ?}.
     */
    public static Component line(Component speakerName, Component text) {
        return line(speakerName, text, ReaderValues.EMPTY);
    }

    /**
     * The chat line "speaker: text", for one reader. The line keeps its colours and styles: its tags become Minecraft's own
     * colours and styles, kinds take their default colours, a key shows as the player's own key, a word-less item as its
     * name, and a value tag as the reader's value, as it was when the line started; a markup value's tags look as the same
     * tags in the line would. A line without any markup stays as given, so it remains translatable. The line carries its
     * English fallback, as players without Barks lack its language file.
     *
     * <p>A line cut by {@code <next>} is one chat line, whole: its parts, each parsed alone as its bubble is, joined with
     * spaces.
     *
     * <p>A speaker with no name, a point or a screen spot that the line doesn't name, gets just its words, with no name and no
     * {@code ": "} before them.
     *
     * @param speakerName the speaker's name, or {@link Component#empty()} for none (see {@link ChatText#isNameless})
     * @param text        the line's text, with its tags
     * @param values      the reader's values for the line's value tags; a tag with none shows {@code ?}
     * @return the chat line
     */
    public static Component line(Component speakerName, Component text, ReaderValues values) {
        MarkupContext<Style> context = ServerMarkup.<Style>context().withValues(FilledValues.of(values, ComponentLines::runs));
        List<List<StyledRun<Style>>> parts = LineParts.split(ComponentLines.runs(text));
        Component body;
        if (parts.size() > 1) {
            MutableComponent joined = Component.empty();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    joined.append(" ");
                }
                joined.append(ChatText.rebuild(ComponentLines.parse(parts.get(i), context), KindColors.DEFAULTS));
            }
            body = joined;
        } else {
            ParsedLine<Style> parsed = ComponentLines.parse(text, context);
            body = parsed.hasMarkup() ? ChatText.rebuild(parsed, KindColors.DEFAULTS) : text;
        }
        if (ChatText.isNameless(speakerName)) {
            return body;
        }
        return Component.translatableWithFallback("barks.chat.line", "%s: %s", speakerName, body);
    }

    /**
     * The one chat message of a set of replies: each as {@code [text]}, in order, with a space between. A reply the reader may
     * pick is aqua, and runs {@code /bark reply <set> <index>} when clicked, with "Click to answer" over it; another's is gray,
     * with no click.
     *
     * <p>Each reply's text is written as a chat line's is ({@link #line(Component, Component, ReaderValues)}), with the
     * reader's values in its value tags: one without any tags goes as the mod gave it, so it stays translatable.
     *
     * @param replies the replies, in order, each with the reader's values and whether it is theirs to pick
     * @param setId   the set's id, which the click names
     * @return the message
     */
    public static Component replies(List<Reply> replies, int setId) {
        MutableComponent message = Component.empty();
        for (int index = 0; index < replies.size(); index++) {
            if (index > 0) {
                message.append(" ");
            }
            Reply reply = replies.get(index);
            MutableComponent part = Component.literal("[").append(line(Component.empty(), reply.text(), reply.values())).append("]");
            if (reply.mine()) {
                String command = "/bark reply " + setId + " " + index;
                part.withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent.RunCommand(command))
                        .withHoverEvent(new HoverEvent.ShowText(Component.translatableWithFallback("barks.reply.hint", "Click to answer"))));
            } else {
                part.withStyle(ChatFormatting.GRAY);
            }
            message.append(part);
        }
        return message;
    }
}
