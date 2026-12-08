package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.look.ChatText;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Filled;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.markup.ValueTags;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;

/**
 * Writes a reader's values for readers on an older Barks. A reader on Barks 0.7 or 0.6, which doesn't know the value tags,
 * gets them written into a line's text: the text that comes out has no value tags left in it, except one with a broken
 * argument or one split across two runs, so an older client shows what a current one shows, though a countdown stands still
 * and a task mark is written as colour tags. A reader on Barks 0.8 to 0.14, which knows the value tags but not markup values,
 * gets each markup value as a text value of its words ({@link #forProtocol}).
 */
public final class FilledText {
    /** Zero-width non-joiner (U+200C), put after a value that ends in a backslash so that it can't escape the tag that follows it. */
    private static final String ZERO_WIDTH_NON_JOINER = "\u200C";

    private FilledText() {
    }

    /**
     * Fills the values into a text's value tags. It walks the text's runs in the server's language and replaces each
     * complete value tag in a run with what it shows: letters as they are, a text value as its plain text, a markup value as
     * its words ({@link #words}) in the server's language, a countdown as the time left, a missing value as {@code ?}, a task
     * as a {@code <green>}, {@code <yellow>} or {@code <gray>} mark, and a title between {@code <achievement>} tags, as its
     * text, its {@code ?} or, for an advancement that doesn't exist or has no title, its id. A value tag that a current
     * reader shows as text is escaped as {@code \<tag>}, so an older reader shows it as text too rather than dropping it. A
     * tag split across two runs stays as it is.
     *
     * <p>No value can change the line around it: a {@code <} in a value is escaped as {@code \<}, a value that ends in a
     * backslash gets a zero-width non-joiner after it, and a {@code <} of the line's own that is never a tag, because
     * another {@code <} comes before any {@code >}, is escaped, so a value's {@code >} can't close it. Every run keeps its
     * style.
     *
     * @param text   the line's text
     * @param values the reader's values
     * @return the text with the values written in, as literal components with the runs' styles
     */
    public static Component fill(Component text, ReaderValues values) {
        MarkupContext.Values<Style> filled = FilledValues.of(values, ComponentLines::runs);
        List<StyledRun<Style>> runs = ComponentLines.runs(text);
        List<StyledRun<Style>> pieces = new ArrayList<>();
        for (int r = 0; r < runs.size(); r++) {
            StringBuilder after = new StringBuilder();
            runs.subList(r + 1, runs.size()).forEach(run -> after.append(run.text()));
            fillRun(runs.get(r), after, filled, pieces);
        }
        MutableComponent result = Component.empty();
        for (StyledRun<Style> piece : pieces) {
            result.append(Component.literal(piece.text()).setStyle(piece.style()));
        }
        return result;
    }

    /**
     * Fills one run, adding its pieces, merged where their styles agree. {@code after} is the text of the runs after it,
     * which a {@code <} near its end may need to look into to tell whether it is a tag.
     */
    private static void fillRun(StyledRun<Style> run, CharSequence after, MarkupContext.Values<Style> values,
            List<StyledRun<Style>> out) {
        String s = run.text();
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && s.charAt(i + 1) == '<') {
                plain.append("\\<");
                i += 2;
                continue;
            }
            if (c != '<') {
                plain.append(c);
                i++;
                continue;
            }
            int end = closer(s, i + 1);
            if (end == NEVER || (end == LATER && closer(after, 0) == NEVER)) {
                // Another < comes before any >, as the parser reads the whole line, so this < is never a tag: escaped, so a
                // > in a value written in after it can't make it one on an older reader.
                plain.append("\\<");
                i++;
                continue;
            }
            if (end == LATER) {
                plain.append(c); // a tag that may go on in the next run, or a < nothing after it can close
                i++;
                continue;
            }
            List<StyledRun<Style>> replacement = replacement(s.substring(i + 1, end), run.style(), values);
            if (replacement == null) {
                plain.append(s, i, end + 1);
            } else {
                add(out, plain.toString(), run.style());
                plain.setLength(0);
                replacement.forEach(piece -> add(out, piece.text(), piece.style()));
            }
            i = end + 1;
        }
        add(out, plain.toString(), run.style());
    }

    /** {@link #closer}'s answer when a {@code <} comes first: the {@code <} before is never a tag. */
    private static final int NEVER = -1;
    /** {@link #closer}'s answer when the text ends first: what follows it decides. */
    private static final int LATER = -2;

    /** Finds the {@code >} that closes a tag from {@code from} on: its index, {@link #NEVER} or {@link #LATER}. */
    private static int closer(CharSequence s, int from) {
        for (int j = from; j < s.length(); j++) {
            char d = s.charAt(j);
            if (d == '<') {
                return NEVER;
            }
            if (d == '>') {
                return j;
            }
        }
        return LATER;
    }

    /** What a tag's body is replaced with, or null if it is no value tag. */
    private static List<StyledRun<Style>> replacement(String body, Style style, MarkupContext.Values<Style> values) {
        if (body.startsWith("/")) {
            return null;
        }
        boolean selfClosing = body.endsWith("/");
        Optional<ValueTags.ValueTag> tag = ValueTags.read(selfClosing ? body.substring(0, body.length() - 1) : body, selfClosing);
        if (tag.isEmpty()) {
            return null;
        }
        Filled<Style> value = values.value(tag.get().ref());
        ValueTags.Shown<Style> what = ValueTags.shown(tag.get(), value);
        List<StyledRun<Style>> shown = switch (what) {
            // A current reader shows the tag as text. An older one would drop it quietly, as a tag the server's hello names,
            // so it is escaped, and shows as text there too.
            case ValueTags.Shown.AsText<Style> _ -> List.of(new StyledRun<>("\\<" + body + ">", style));
            case ValueTags.Shown.Letters<Style> letters -> escaped(List.of(new StyledRun<>(letters.text(), style)));
            // Each run's own style goes over the style the tag sits in, as a current reader's parser lays it.
            case ValueTags.Shown.Runs<Style> runs -> escaped(over(runs.runs(), style));
            // An older reader can't read a markup value as tags: it gets its words, as a protocol 7 reader is sent them.
            case ValueTags.Shown.Markup<Style> markup ->
                    escaped(over(ComponentLines.runs(ChatText.words(parseWords(markup.runs()))), style));
            case ValueTags.Shown.Ticking<Style> ticking ->
                    List.of(new StyledRun<>(new Label.Countdown(ticking.ticksLeft()).text(0), style));
            case ValueTags.Shown.Unknown<Style> _ -> List.of(new StyledRun<>("?", style));
            case ValueTags.Shown.Mark<Style> mark -> {
                String name = mark.color().tagName();
                yield List.of(new StyledRun<>("<" + name + ">" + mark.text() + "</" + name + ">", style));
            }
        };
        if (tag.get().use() != ValueTags.Use.TITLE || what instanceof ValueTags.Shown.AsText) {
            return shown;
        }
        // A title is in the achievement kind whatever it shows, its ? included, as a current reader's parser paints it.
        List<StyledRun<Style>> title = new ArrayList<>();
        title.add(new StyledRun<>("<achievement>", style));
        title.addAll(shown);
        title.add(new StyledRun<>("</achievement>", style));
        return title;
    }

    /** Lays each of a value's runs' own style over the style its tag sits in. */
    private static List<StyledRun<Style>> over(List<StyledRun<Style>> runs, Style around) {
        return runs.stream().map(run -> new StyledRun<>(run.text(), ComponentLines.STYLER.over(run.style(), around))).toList();
    }

    /**
     * Returns the values a bubble reader on this protocol is sent: as they are on protocol 8 or later, which reads a markup
     * value as tags; on an older one, each markup value made a text value of its words ({@link #words}), which that Barks shows
     * as it shows any text. Every other value is as it was.
     *
     * @param values   the reader's values
     * @param protocol the reader's protocol
     * @return the values to send them
     */
    public static ReaderValues forProtocol(ReaderValues values, int protocol) {
        if (protocol >= BarksProtocol.EIGHTH) {
            return values;
        }
        Map<ValueRef, Resolved> sent = new LinkedHashMap<>();
        values.values().forEach((ref, value) -> sent.put(ref, value instanceof Resolved.Of(BarkValue.Markup(Component markup))
                ? new Resolved.Of(BarkValue.text(words(markup))) : value));
        return new ReaderValues(sent);
    }

    /**
     * Returns a markup value's words, for a reader whose Barks can't read it as tags: what a current reader shows of it, with
     * the tags taken out and the looks they give gone, so a rainbow S+ is a plain S+. A value whose translation on the server
     * has no tags is returned as the mod gave it, so the reader translates it. One with tags is the server's translation, its
     * runs in the styles the mod gave them, but a key and a word-less item's name are still translated on the reader's side.
     * A tag a value can't hold shows as text, as it does to a current reader.
     */
    static Component words(Component markup) {
        ParsedLine<Style> parsed = parseWords(ComponentLines.runs(markup));
        return parsed.hasMarkup() ? ChatText.words(parsed) : markup;
    }

    /** Parses a markup value as a current reader reads it, but leaving its runs' styles as they are, for its words. */
    private static ParsedLine<Style> parseWords(List<StyledRun<Style>> runs) {
        return BarkMarkup.parseValue(runs, ServerMarkup.context());
    }

    /** Escapes the {@code <} of a value's runs, and guards a trailing backslash of the whole value. */
    private static List<StyledRun<Style>> escaped(List<StyledRun<Style>> runs) {
        List<StyledRun<Style>> out = new ArrayList<>();
        for (StyledRun<Style> run : runs) {
            out.add(new StyledRun<>(run.text().replace("<", "\\<"), run.style()));
        }
        for (int i = out.size() - 1; i >= 0; i--) {
            StyledRun<Style> last = out.get(i);
            if (!last.text().isEmpty()) {
                if (last.text().endsWith("\\")) {
                    out.set(i, new StyledRun<>(last.text() + ZERO_WIDTH_NON_JOINER, last.style()));
                }
                break;
            }
        }
        return out;
    }

    /** Adds a piece, joining it to the one before when they share a style, and dropping an empty one. */
    private static void add(List<StyledRun<Style>> out, String text, Style style) {
        if (text.isEmpty()) {
            return;
        }
        if (!out.isEmpty() && out.getLast().style().equals(style)) {
            StyledRun<Style> last = out.removeLast();
            out.add(new StyledRun<>(last.text() + text, style));
        } else {
            out.add(new StyledRun<>(text, style));
        }
    }
}
