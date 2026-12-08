package net.slk.barks.core.look;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.TextStyler;

/** Parses a line given as Minecraft text: its style runs, with the tags' text styles made Minecraft's own. */
public final class ComponentLines {
    private static final FontDescription ALT_FONT = new FontDescription.Resource(Identifier.withDefaultNamespace("alt"));

    /**
     * Applies the tags' text styles as Minecraft's: every style tag is Minecraft's own. A value's style goes over the style
     * around its tag as Minecraft's {@link Style#applyTo} lays a child's style over its parent's, as the text an older
     * reader is sent with the value written in has it.
     */
    public static final TextStyler<Style> STYLER = new TextStyler<>() {
        @Override
        public Style apply(Style style, int styles) {
            Style styled = Objects.requireNonNullElse(style, Style.EMPTY);
            if ((styles & TextStyler.BOLD) != 0) {
                styled = styled.withBold(true);
            }
            if ((styles & TextStyler.ITALIC) != 0) {
                styled = styled.withItalic(true);
            }
            if ((styles & TextStyler.UNDERLINED) != 0) {
                styled = styled.withUnderlined(true);
            }
            if ((styles & TextStyler.STRIKETHROUGH) != 0) {
                styled = styled.withStrikethrough(true);
            }
            if ((styles & TextStyler.OBFUSCATED) != 0) {
                styled = styled.withObfuscated(true);
            }
            if ((styles & TextStyler.ENCHANTED) != 0) {
                styled = styled.withFont(ALT_FONT);
            }
            return styled;
        }

        @Override
        public Style over(Style value, Style around) {
            return Objects.requireNonNullElse(value, Style.EMPTY).applyTo(Objects.requireNonNullElse(around, Style.EMPTY));
        }
    };

    private ComponentLines() {}

    /**
     * Returns a text's runs of one style each, in order.
     *
     * @param text the text
     * @return its runs, as {@link Component#visitUnbounded} gives them: all of them, however many
     */
    public static List<StyledRun<Style>> runs(Component text) {
        List<StyledRun<Style>> runs = new ArrayList<>();
        text.visitUnbounded((style, s) -> {
            runs.add(new StyledRun<>(s, style));
            return Optional.empty();
        }, Style.EMPTY);
        return runs;
    }

    /**
     * Parses a text's tags across its style runs, with the tags' text styles made Minecraft's ({@link #STYLER}), whatever
     * styler the context has.
     *
     * @param text    the text
     * @param context what else the parser is told: the dropped names, the large items and the item names
     * @return the parsed line
     */
    public static ParsedLine<Style> parse(Component text, MarkupContext<Style> context) {
        return parse(runs(text), context);
    }

    /**
     * Parses styled runs' tags across the runs, as {@link #parse(Component, MarkupContext)} parses a text's: a part of a line
     * cut by {@code <next>}, say.
     *
     * @param runs    the runs, as {@link #runs} gives them
     * @param context what else the parser is told
     * @return the parsed line
     */
    public static ParsedLine<Style> parse(List<StyledRun<Style>> runs, MarkupContext<Style> context) {
        return BarkMarkup.parse(runs, context.withStyler(STYLER));
    }
}
