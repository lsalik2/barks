package net.slk.barks.core.look;

import java.util.Objects;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.Atom;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.ParsedLine;
import org.jspecify.annotations.Nullable;

/**
 * Turns a parsed line back into Minecraft text for the chat, keeping its colours, styles and labels but not its pictures or
 * motion.
 */
public final class ChatText {
    private ChatText() {}

    /**
     * Tells whether a line's speaker has no name: a point or a screen spot, unless the line names it. Such a speaker's name
     * travels as {@link Component#empty()}, and its chat line is just its words, with no name before them.
     *
     * @param speakerName the name a line was sent with
     * @return true if the name reads as nothing
     */
    public static boolean isNameless(Component speakerName) {
        return speakerName.getString().isEmpty();
    }

    /**
     * Rebuilds a line as text, as {@link #rebuild(ParsedLine, KindColors, int)} does, with each countdown as it started.
     *
     * @param line  the line
     * @param kinds the colour of each kind: the defaults for a player without Barks, the player's own for Copy Lines to Chat
     * @return the text
     */
    public static MutableComponent rebuild(ParsedLine<Style> line, KindColors kinds) {
        return rebuild(line, kinds, 0);
    }

    /**
     * Rebuilds a line as text, one part per run of glyphs that share a style, or all of one item name or key, in its first
     * glyph's style. Paints take their dark shade, as at the start of a bubble, so a rainbow or gradient stands still letter
     * by letter; a word-less item's name becomes a translatable text, a key a keybind text, and pictures are left out. A
     * label is its text, a part of its own in its glyph's style: a task's mark in its colour, and a countdown as it reads
     * the ticks given after its bubble was shown, which then stands still, as chat text can't tick.
     *
     * @param line         the line
     * @param kinds        the colour of each kind: the defaults for a player without Barks, the player's own for Copy Lines
     *                     to Chat
     * @param elapsedTicks the ticks since the line's bubble was shown, which a countdown reads less by; 0 for a line that
     *                     shows no bubble
     * @return the text
     */
    public static MutableComponent rebuild(ParsedLine<Style> line, KindColors kinds, int elapsedTicks) {
        return rebuild(line, glyph -> styleOf(glyph, kinds), elapsedTicks);
    }

    /**
     * Rebuilds a line's words alone, as {@link #rebuild(ParsedLine, KindColors)} does but without the looks its tags give:
     * each part keeps its run's own style, with no colour from a tag. A reader on an older Barks gets a markup value as these
     * words, so the parse it takes must not apply the tags' text styles either.
     *
     * @param line the line, parsed with a styler that leaves its runs' styles as they are
     * @return the text
     */
    public static MutableComponent words(ParsedLine<Style> line) {
        return rebuild(line, glyph -> Objects.requireNonNullElse(glyph.style(), Style.EMPTY), 0);
    }

    /** Rebuilds a line as text, as the methods above describe, each glyph in the style {@code styleOf} gives it. */
    private static MutableComponent rebuild(ParsedLine<Style> line, Function<Glyph<Style>, Style> styleOf, int elapsedTicks) {
        MutableComponent out = Component.empty();
        StringBuilder text = new StringBuilder();
        Style style = null;
        Atom atom = null;
        for (Glyph<Style> glyph : line.glyphs()) {
            if (glyph.look().picture() != null) {
                continue;
            }
            Style glyphStyle = styleOf.apply(glyph);
            Label label = glyph.look().label();
            if (label != null) {
                // A part of its own: the text before it ends here, and the text after it starts a new part.
                if (style != null) {
                    out.append(part(text, atom).setStyle(style));
                    text.setLength(0);
                }
                out.append(Component.literal(label.text(elapsedTicks)).setStyle(glyphStyle));
                style = null;
                atom = null;
                continue;
            }
            Atom glyphAtom = glyph.look().atom();
            boolean sameAtom = glyphAtom != null && glyphAtom == atom; // an atom stays whole, in its first glyph's style
            if (style != null && !sameAtom && (!style.equals(glyphStyle) || atom != glyphAtom)) {
                out.append(part(text, atom).setStyle(style));
                text.setLength(0);
            }
            if (!sameAtom) {
                style = glyphStyle;
            }
            atom = glyphAtom;
            text.appendCodePoint(glyph.codePoint());
        }
        if (style != null) {
            out.append(part(text, atom).setStyle(style));
        }
        return out;
    }

    private static Style styleOf(Glyph<Style> glyph, KindColors kinds) {
        Style style = Objects.requireNonNullElse(glyph.style(), Style.EMPTY);
        Paint paint = glyph.look().paint();
        return paint instanceof Paint.Plain ? style : style.withColor(TextColor.fromRgb(Shades.rgb(paint, false, kinds, 0)));
    }

    private static MutableComponent part(StringBuilder text, @Nullable Atom atom) {
        return switch (atom) {
            case null -> Component.literal(text.toString());
            case Atom.ItemName item -> Component.translatableWithFallback(item.translationKey(), item.fallback());
            case Atom.Key key -> Component.keybind(key.mapping());
        };
    }
}
