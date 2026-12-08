package net.slk.barks.core.look;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.markup.Filled;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class FilledValuesTest {
    private static MarkupContext.Values<Style> of(Map<ValueRef, Resolved> map) {
        return FilledValues.of(new ReaderValues(map), ComponentLines::runs);
    }

    /** Parses a line as {@code ClientBubbles.parse(text, values)} does, without a running client's other knowledge. */
    private static ParsedLine<Style> parse(Component text, Map<ValueRef, Resolved> map) {
        return ComponentLines.parse(text, MarkupContext.<Style>plain().withValues(FilledValues.of(new ReaderValues(map),
                ComponentLines::runs)));
    }

    @Test
    void eachResolvedBecomesItsFilled() {
        Component text = Component.literal("Ann");
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(new ValueRef.Player(), new Resolved.Of(BarkValue.text(text)));
        map.put(new ValueRef.Level(), new Resolved.Of(BarkValue.number(3)));
        map.put(new ValueRef.Score("t"), new Resolved.Seconds(61));
        map.put(new ValueRef.Mod("a:b"), new Resolved.Of(BarkValue.countdown(Duration.ofMillis(1000))));
        map.put(new ValueRef.Mod("a:c"), new Resolved.Of(BarkValue.progress(2, 5)));
        map.put(new ValueRef.Mod("a:d"), new Resolved.Of(BarkValue.done(true)));
        map.put(new ValueRef.Mod("a:e"), new Resolved.Missing());
        map.put(new ValueRef.Mod("a:f"), new Resolved.Unknown());
        Component grade = Component.literal("<gold>A</gold>");
        map.put(new ValueRef.Mod("a:g"), new Resolved.Of(BarkValue.markup(grade)));
        MarkupContext.Values<Style> values = of(map);
        assertEquals(new Filled.Markup<Style>(ComponentLines.runs(grade)), values.value(new ValueRef.Mod("a:g")));
        assertEquals(new Filled.Text<Style>(ComponentLines.runs(text)), values.value(new ValueRef.Player()));
        assertEquals(new Filled.Number<Style>(3, false), values.value(new ValueRef.Level()));
        assertEquals(new Filled.Number<Style>(61, true), values.value(new ValueRef.Score("t")));
        assertEquals(new Filled.Countdown<Style>(20), values.value(new ValueRef.Mod("a:b")));
        assertEquals(new Filled.Progress<Style>(2, 5), values.value(new ValueRef.Mod("a:c")));
        assertEquals(new Filled.Done<Style>(true), values.value(new ValueRef.Mod("a:d")));
        assertEquals(new Filled.Missing<Style>(), values.value(new ValueRef.Mod("a:e")));
        assertEquals(new Filled.Broken<Style>(), values.value(new ValueRef.Mod("a:f")));
    }

    @Test
    void aRefNotInTheMapIsMissing() {
        assertEquals(new Filled.Missing<Style>(), of(Map.of()).value(new ValueRef.Player()));
    }

    @Test
    void aLineParsesWithItsReadersValues() {
        ParsedLine<Style> line = parse(Component.literal("You are level <level>"),
                Map.of(new ValueRef.Level(), new Resolved.Of(BarkValue.number(9))));
        assertEquals("You are level 9", line.plainText());
    }

    @Test
    void aTranslatableTextValueIsResolvedWhereItIsParsed() {
        Component greeting = Component.translatableWithFallback("barks_test.greeting", "Hello");
        ParsedLine<Style> line = parse(Component.literal("<value:barks_test:greeting>, friend"),
                Map.of(new ValueRef.Mod("barks_test:greeting"), new Resolved.Of(BarkValue.text(greeting))));
        assertEquals("Hello, friend", line.plainText());
    }

    @Test
    void aTranslatableMarkupValueIsReadInTheReadersLanguage() {
        Component grade = Component.translatableWithFallback("barks_test.grade", "<gold>A</gold>");
        ParsedLine<Style> line = parse(Component.literal("Grade: <value:barks_test:grade>"),
                Map.of(new ValueRef.Mod("barks_test:grade"), new Resolved.Of(BarkValue.markup(grade))));
        assertEquals("Grade: A", line.plainText());
        assertEquals(new Paint.Named(NamedColor.GOLD), line.glyphs().getLast().look().paint());
    }

    @Test
    void aTagOnlyInTheTranslationShowsAQuestionMark() {
        // The server found only the level in its own translation; this one also names the player.
        ParsedLine<Style> line = parse(Component.literal("<player>, you are level <level>"),
                Map.of(new ValueRef.Level(), new Resolved.Of(BarkValue.number(9))));
        assertEquals("?, you are level 9", line.plainText());
        assertEquals(Set.of(new ValueRef.Player()), line.missingValues());
    }

    /**
     * A value made of many empty parts shows nothing and costs a walk of every part to make into runs. A line that names it
     * many times makes it once, for all its tags, so the walk isn't repeated for each.
     */
    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aValueIsMadeOnceForAllTheTagsOfALine() {
        MutableComponent empty = Component.empty();
        for (int i = 0; i < 200_000; i++) {
            empty.append(Component.empty());
        }
        AtomicInteger made = new AtomicInteger();
        Function<Component, List<StyledRun<Style>>> runs = text -> {
            made.incrementAndGet();
            return ComponentLines.runs(text);
        };
        Map<ValueRef, Resolved> values = Map.of(new ValueRef.Mod("a:b"), new Resolved.Of(BarkValue.markup(empty)));
        ParsedLine<Style> line = ComponentLines.parse(Component.literal("<value:a:b>".repeat(1_000) + "end"),
                MarkupContext.<Style>plain().withValues(FilledValues.of(new ReaderValues(values), runs)));
        assertEquals("end", line.plainText(), "a value of empty parts shows nothing");
        assertEquals(1, made.get(), "made into runs once, for all 1,000 tags");
    }
}
