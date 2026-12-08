package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.slk.barks.core.timing.BarkTiming;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class BarkMarkupValuesTest {
    /** Marks which text styles reached a glyph, and writes a value's own style laid over the style around its tag. */
    private static final TextStyler<String> FLAGS = new TextStyler<>() {
        @Override
        public String apply(String style, int flags) {
            return style + "+" + flags;
        }

        @Override
        public String over(String value, String around) {
            return value + " over " + around;
        }
    };
    private static final ValueRef LEVEL = new ValueRef.Level();
    private static final ValueRef AB = new ValueRef.Mod("a:b");

    /** Parses with the given values, every other ref missing, and a styler that marks which styles reached a glyph. */
    private static ParsedLine<String> parse(String s, Map<ValueRef, Filled<String>> values) {
        return BarkMarkup.parse(List.of(new StyledRun<>(s, "s")), MarkupContext.<String>plain().withStyler(FLAGS)
                .withValues(ref -> values.getOrDefault(ref, new Filled.Missing<>())));
    }

    private static Glyph<String> only(ParsedLine<String> line) {
        assertEquals(1, line.glyphs().size(), line.plainText());
        return line.glyphs().getFirst();
    }

    @Test
    void aValueShowsAsLetters() {
        ParsedLine<String> line = parse("You have <count:minecraft:diamond:3>",
                Map.of(new ValueRef.Count("minecraft:diamond"), new Filled.Number<>(2, false)));
        assertEquals("You have 2/3", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
    }

    @Test
    void aTextValueIsNeverATag() {
        ParsedLine<String> line = parse("<player>", Map.of(new ValueRef.Player(), new Filled.Text<>(List.of(new StyledRun<>("<b>x", "s")))));
        assertEquals(List.of((int) '<', (int) 'b', (int) '>', (int) 'x'), line.glyphs().stream().map(Glyph::codePoint).toList());
        assertTrue(line.glyphs().stream().allMatch(g -> g.style().equals("s over s")), "none bold");
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aTextValueKeepsItsRunsStylesOverTheStyleAroundIt() {
        Map<ValueRef, Filled<String>> ann = Map.of(new ValueRef.Player(),
                new Filled.Text<>(List.of(new StyledRun<>("An", "red"), new StyledRun<>("n", "blue"))));
        ParsedLine<String> line = parse("<player>", ann);
        assertEquals("Ann", line.plainText());
        assertEquals(List.of("red over s", "red over s", "blue over s"), line.glyphs().stream().map(Glyph::style).toList());
        // The open spans' text styles still go on top.
        ParsedLine<String> bold = parse("<b><player></b>", ann);
        assertEquals(List.of("red over s+1", "red over s+1", "blue over s+1"), bold.glyphs().stream().map(Glyph::style).toList());
    }

    @Test
    void aTitleKeepsItsRunsStylesOverTheStyleAroundIt() {
        ParsedLine<String> line = parse("<achievement:minecraft:story/root/>", Map.of(new ValueRef.Title("minecraft:story/root"),
                new Filled.Text<>(List.of(new StyledRun<>("Minecraft", "green")))));
        assertTrue(line.glyphs().stream().allMatch(g -> g.style().equals("green over s")), line.glyphs().toString());
    }

    @Test
    void aValueTakesTheLookAroundIt() {
        Map<ValueRef, Filled<String>> level = Map.of(LEVEL, new Filled.Number<>(12, false));
        ParsedLine<String> danger = parse("<danger><level></danger>", level);
        assertEquals("12", danger.plainText());
        assertTrue(danger.glyphs().stream().allMatch(g -> g.look().paint().equals(new Paint.Kind(TagKind.DANGER))));
        ParsedLine<String> wave = parse("<wave><level></wave>", level);
        assertTrue(wave.glyphs().stream().allMatch(g -> g.effects().equals(Set.of(BarkMarkup.WAVE))));
        ParsedLine<String> bold = parse("<b><level></b>", level);
        assertTrue(bold.glyphs().stream().allMatch(g -> g.style().equals("s+1")));
    }

    @Test
    void aTaskMarkIsOneLabelGlyph() {
        Map<ValueRef, Filled<String>> level = Map.of(LEVEL, new Filled.Number<>(12, false));
        for (String s : List.of("<task:level:30>", "<danger><task:level:30></danger>")) {
            Glyph<String> mark = only(parse(s, level));
            assertEquals(Glyph.OBJECT, mark.codePoint(), s);
            assertEquals(new Label.Fixed("12/30"), mark.look().label(), s);
            assertEquals(new Paint.Named(NamedColor.YELLOW), mark.look().paint(), s);
        }
    }

    @Test
    void aDoneTaskIsAGreenTick() {
        Glyph<String> mark = only(parse("<task:a:b>", Map.of(AB, new Filled.Done<>(true))));
        assertEquals(new Label.Fixed("✔"), mark.look().label());
        assertEquals(new Paint.Named(NamedColor.GREEN), mark.look().paint());
    }

    @Test
    void aPendingTaskIsAGreyCircle() {
        Glyph<String> mark = only(parse("<task:a:b>", Map.of(AB, new Filled.Done<>(false))));
        assertEquals(new Label.Fixed("○"), mark.look().label());
        assertEquals(new Paint.Named(NamedColor.GRAY), mark.look().paint());
    }

    @Test
    void aCountdownIsOneLabelGlyph() {
        Map<ValueRef, Filled<String>> restock = Map.of(new ValueRef.Mod("barks_test:restock"), new Filled.Countdown<>(5440));
        Glyph<String> countdown = only(parse("<value:barks_test:restock>", restock));
        assertEquals(Glyph.OBJECT, countdown.codePoint());
        assertEquals(new Label.Countdown(5440), countdown.look().label());
        Glyph<String> gold = only(parse("<gold><value:barks_test:restock></gold>", restock));
        assertEquals(new Label.Countdown(5440), gold.look().label());
        assertEquals(new Paint.Named(NamedColor.GOLD), gold.look().paint());
    }

    @Test
    void aCountdownInAGradientKeepsItsLabel() {
        ParsedLine<String> line = parse("<gradient:red:blue>a<value:a:b></gradient>", Map.of(AB, new Filled.Countdown<>(5440)));
        Glyph<String> countdown = line.glyphs().get(1);
        assertEquals(new Label.Countdown(5440), countdown.look().label());
        assertEquals(new Paint.Gradient(new Paint.Named(NamedColor.RED), new Paint.Named(NamedColor.BLUE), 1f), countdown.look().paint());
    }

    @Test
    void aTitleIsPaintedTheAchievementKind() {
        ParsedLine<String> line = parse("<achievement:minecraft:story/enter_the_nether/>", Map.of(
                new ValueRef.Title("minecraft:story/enter_the_nether"),
                new Filled.Text<>(List.of(new StyledRun<>("We Need to Go Deeper", "s")))));
        assertEquals("We Need to Go Deeper", line.plainText());
        assertTrue(line.glyphs().stream().allMatch(g -> g.look().paint().equals(new Paint.Kind(TagKind.ACHIEVEMENT))));
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aTitleWithNoAdvancementShowsItsIdAndIsReported() {
        String charcoal = "minecraft:recipes/misc/charcoal";
        ParsedLine<String> line = parse("<achievement:" + charcoal + "/>", Map.of(new ValueRef.Title(charcoal), new Filled.Broken<>()));
        assertEquals(charcoal, line.plainText());
        assertTrue(line.glyphs().stream().allMatch(g -> g.look().paint().equals(new Paint.Kind(TagKind.ACHIEVEMENT))));
        assertTrue(line.glyphs().stream().allMatch(g -> g.style().equals("s")), "the id takes the look around it");
        assertEquals(Set.of("achievement"), line.unknownTags());
        assertEquals(Set.of(), line.valueRefs(), "it shows as text, not a value");
    }

    @Test
    void aMissingValueShowsAQuestionMarkAndIsReported() {
        ParsedLine<String> line = parse("<value:a:b>", Map.of());
        assertEquals("?", line.plainText());
        assertEquals(Set.of(AB), line.missingValues());
        assertEquals(Set.of(AB), line.valueRefs());
    }

    @Test
    void aTaskWithAMissingValueIsPendingAndReported() {
        ParsedLine<String> line = parse("<task:a:b>", Map.of());
        Glyph<String> mark = only(line);
        assertEquals(new Label.Fixed("○"), mark.look().label());
        assertEquals(new Paint.Named(NamedColor.GRAY), mark.look().paint());
        assertEquals(Set.of(AB), line.missingValues());
    }

    @Test
    void aBrokenValueShowsAsText() {
        ParsedLine<String> line = parse("<count:minecraft:nope>", Map.of(new ValueRef.Count("minecraft:nope"), new Filled.Broken<>()));
        assertEquals("<count:minecraft:nope>", line.plainText());
        assertEquals(Set.of("count"), line.unknownTags());
    }

    @Test
    void aWrongKindShowsAsText() {
        ParsedLine<String> done = parse("<value:a:b>", Map.of(AB, new Filled.Done<>(true)));
        assertEquals("<value:a:b>", done.plainText());
        assertEquals(Set.of("value"), done.unknownTags());
        ParsedLine<String> text = parse("<task:a:b>", Map.of(AB, new Filled.Text<>(List.of(new StyledRun<>("x", "s")))));
        assertEquals("<task:a:b>", text.plainText());
        assertEquals(Set.of("task"), text.unknownTags());
    }

    @Test
    void theSameRefTwiceIsReportedOnce() {
        ParsedLine<String> line = parse("<value:a:b> and <task:a:b>", Map.of(AB, new Filled.Progress<>(2, 5)));
        assertEquals(Set.of(AB), line.valueRefs());
        assertEquals("2/5 and " + Character.toString(Glyph.OBJECT), line.plainText());
    }

    @Test
    void theRefsAreInTheLinesOrder() {
        ParsedLine<String> line = parse("<level> <player> <count:minecraft:diamond>", Map.of());
        assertEquals(List.of(LEVEL, new ValueRef.Player(), new ValueRef.Count("minecraft:diamond")), List.copyOf(line.valueRefs()));
    }

    @Test
    void thePlainContextTimesAValueAsOneLetter() {
        assertEquals("Hi ?", BarkMarkup.parse(List.of(new StyledRun<>("Hi <player>", "s"))).plainText());
    }

    /** Lines that together use every tag that isn't a value tag. */
    private static final List<String> WITHOUT_VALUES = List.of(
            "I am <shake>not</shake> <em>amused</em>, <tremble>truly</shiver> <wave><hop>x</hop></wave>",
            "a <b>big</b> <i>a<u>b</u></i><st><obf>c</obf></st> <synergy:technique>Wind</synergy:technique>",
            "<danger>beware the <gold>gold</gold> golem</danger> in <achievement>the Nether</achievement>",
            "<#FF8800>a</#ff8800>b <rainbow>ab <aqua>c</aqua></rainbow>",
            "<gradient:red:#0000ff>abc</gradient> <gradient:red>x",
            "Press <key:key.inventory> or <key:key.nope>",
            "Find <item:minecraft:diamond>gems</item> and <item:minecraft:grass_block:large/>",
            "<item:mymod:nothing/> <item>plain</item> <wave><item:minecraft:diamond>x</item></wave> <item:diamond>",
            "ab<pause:10>c<speed:2>d<speed:0.5>e <pause:x>",
            "\\<shake>x <glow>y</glow> a</shake> <b/> <achievement:minecraft:story/root>");

    @Test
    void aLineWithoutValueTagsIsUnchanged() {
        MarkupContext<String> context = MarkupContext.<String>plain().withStyler(FLAGS)
                .withModTags(Map.of("synergy:technique", new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)))
                .withItems(id -> id.equals("minecraft:diamond") || id.equals("minecraft:grass_block")
                        ? Optional.of(new MarkupContext.ItemName("Thing", "item.thing")) : Optional.empty())
                .withKeys(mapping -> mapping.equals("key.inventory") ? Optional.of("E") : Optional.empty());
        MarkupContext<String> withValues = context.withValues(ref -> new Filled.Number<>(7, false));
        for (String s : WITHOUT_VALUES) {
            List<StyledRun<String>> runs = List.of(new StyledRun<>(s, "s"));
            ParsedLine<String> line = BarkMarkup.parse(runs, withValues);
            assertEquals(BarkMarkup.parse(runs, context), line, s);
            assertEquals(Set.of(), line.valueRefs(), s);
        }
    }

    @Test
    void theNewNamesAreListed() {
        assertTrue(BarkMarkup.TAG_NAMES.containsAll(Set.of("player", "count", "kills", "stat", "score", "level", "value", "task")));
    }

    /** A markup value of one run, in the style "m", so its letters show "m over" the style around its tag. */
    private static Filled<String> markup(String markup) {
        return new Filled.Markup<>(List.of(new StyledRun<>(markup, "m")));
    }

    /** What the markup tests parse with: the styler that marks styles, and an item, a key and a mod tag to show. */
    private static final MarkupContext<String> KNOWING = MarkupContext.<String>plain().withStyler(FLAGS)
            .withModTags(Map.of("synergy:technique", new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)))
            .withItems(id -> id.equals("minecraft:diamond") || id.equals("minecraft:grass_block")
                    ? Optional.of(new MarkupContext.ItemName("Thing", "item.thing")) : Optional.empty())
            .withKeys(mapping -> mapping.equals("key.inventory") ? Optional.of("E") : Optional.empty());

    @Test
    void aMarkupValueIsReadAsTags() {
        ParsedLine<String> line = parse("Grade: <value:a:b>", Map.of(AB, markup("<gold>A</gold>")));
        assertEquals("Grade: A", line.plainText());
        Glyph<String> a = line.glyphs().getLast();
        assertEquals(new Paint.Named(NamedColor.GOLD), a.look().paint(), "gold, the named colour, shaded as a tag's is");
        assertEquals(parse("Grade: <gold>A</gold>", Map.of()).glyphs().getLast().look(), a.look(), "the look a <gold> tag gives");
        assertEquals("m over s", a.style(), "its run's own style laid over the style around the tag");
        assertEquals(Set.of(), line.unknownTags());
        assertEquals(Set.of(AB), line.valueRefs());
        assertEquals(Set.of(), line.missingValues());
    }

    /** Markup values that together use every tag a markup value may hold. */
    private static final List<String> MARKUP = List.of(
            "<gold>A</gold> <danger>x</danger> <#FF8800>e</#ff8800> <rainbow>S+</rainbow> <gradient:red:#0000ff>abc</gradient>",
            "<b>b</b> <i>i<u>u</u></i><st><obf>o</obf></st> <enchanted>e</enchanted> <synergy:technique>Wind</synergy:technique>",
            "<shake>s</shake> <em>e</em> <tremble>t</shiver> <wave><hop>w</hop></wave> <pulse>p</pulse> <droop>d</droop>",
            "Press <key:key.inventory>, find <item:minecraft:diamond>gems</item> and <item:minecraft:grass_block:large/>",
            "\\<b> <glow>y</glow> <item>plain</item> <rainbow>a<aqua>b</aqua>c</rainbow>");

    @Test
    void aMarkupValueReadsEveryTagAsTheLineWould() {
        for (String m : MARKUP) {
            ParsedLine<String> value = BarkMarkup.parse(List.of(new StyledRun<>("<value:a:b>", "s")),
                    KNOWING.withValues(ref -> ref.equals(AB) ? markup(m) : new Filled.Missing<>()));
            ParsedLine<String> line = BarkMarkup.parse(List.of(new StyledRun<>(m, "m over s")), KNOWING);
            assertEquals(line.glyphs(), value.glyphs(), m);
            assertEquals(line.unknownTags(), value.unknownTags(), m);
            assertEquals(line.unknownItems(), value.unknownItems(), m);
            assertEquals(Set.of(AB), value.valueRefs(), m);
        }
    }

    @Test
    void aMarkupValueSitsInsideTheSpansAroundIt() {
        ParsedLine<String> line = parse("<b><value:a:b></b>!", Map.of(AB, markup("<rainbow>S+</rainbow>")));
        assertEquals("S+!", line.plainText());
        assertEquals(List.of("m over s+1", "m over s+1", "s"), line.glyphs().stream().map(Glyph::style).toList(), "a bold S+");
        assertEquals(List.of(new Paint.Rainbow(0), new Paint.Rainbow(1), Paint.PLAIN), line.glyphs().stream()
                .map(g -> g.look().paint()).toList(), "a rainbow S+");
        // The colour and moves around it reach the letters the value doesn't colour itself.
        ParsedLine<String> danger = parse("<danger><wave><value:a:b></wave></danger>", Map.of(AB, markup("x<gold>A</gold>")));
        assertEquals(List.of(new Paint.Kind(TagKind.DANGER), new Paint.Named(NamedColor.GOLD)), danger.glyphs().stream()
                .map(g -> g.look().paint()).toList());
        assertTrue(danger.glyphs().stream().allMatch(g -> g.effects().equals(Set.of(BarkMarkup.WAVE))));
        // A rainbow around it counts every glyph, the value's included.
        ParsedLine<String> rainbow = parse("<rainbow>a<value:a:b>c</rainbow>", Map.of(AB, markup("<b>b</b>")));
        assertEquals(List.of(new Paint.Rainbow(0), new Paint.Rainbow(1), new Paint.Rainbow(2)), rainbow.glyphs().stream()
                .map(g -> g.look().paint()).toList());
    }

    @Test
    void aMarkupValuesSpansCloseAtItsEnd() {
        ParsedLine<String> line = parse("<value:a:b>!", Map.of(AB, markup("<gold><wave><b>A")));
        Glyph<String> a = line.glyphs().getFirst();
        assertEquals(new Paint.Named(NamedColor.GOLD), a.look().paint());
        assertEquals(Set.of(BarkMarkup.WAVE), a.effects());
        assertEquals("m over s+1", a.style());
        Glyph<String> bang = line.glyphs().get(1);
        assertEquals(Look.PLAIN, bang.look(), "the gold ends with the value");
        assertEquals(Set.of(), bang.effects(), "and the wave");
        assertEquals("s", bang.style(), "and the bold");
        // A gradient left open spreads over the value's glyphs alone.
        ParsedLine<String> gradient = parse("<value:a:b>yz", Map.of(AB, markup("<gradient:red:blue>ab")));
        Paint.Named red = new Paint.Named(NamedColor.RED);
        Paint.Named blue = new Paint.Named(NamedColor.BLUE);
        assertEquals(List.of(new Paint.Gradient(red, blue, 0f), new Paint.Gradient(red, blue, 1f), Paint.PLAIN, Paint.PLAIN),
                gradient.glyphs().stream().map(g -> g.look().paint()).toList());
        // An item span left open adds its picture where the value ends, before the line goes on.
        ParsedLine<String> item = BarkMarkup.parse(List.of(new StyledRun<>("<value:a:b>!", "s")),
                KNOWING.withValues(ref -> markup("<item:minecraft:diamond>gems")));
        assertEquals("gems" + Character.toString(Glyph.OBJECT) + "!", item.plainText());
        assertEquals(new Picture("minecraft:diamond", false), item.glyphs().get(4).look().picture());
    }

    @Test
    void aClosingTagInAMarkupValueClosesOnlyItsOwnSpans() {
        ParsedLine<String> line = parse("<gold><value:a:b>x</gold>y", Map.of(AB, markup("A</gold>B")));
        assertEquals("A</gold>Bxy", line.plainText(), "a </gold> with no gold open in the value shows as text");
        assertTrue(line.glyphs().subList(0, 10).stream().allMatch(g -> g.look().paint().equals(new Paint.Named(NamedColor.GOLD))),
                "the line's gold goes on to its own </gold>");
        assertEquals(Paint.PLAIN, line.glyphs().getLast().look().paint());
        assertEquals(Set.of("gold"), line.unknownTags(), "reported as a stray closing tag is");
    }

    @Test
    void valueTagsInsideAMarkupValueShowAsText() {
        ValueRef cd = new ValueRef.Mod("c:d");
        for (String tag : List.of("<value:c:d>", "<player>", "<level>", "<count:minecraft:diamond:3>", "<task:c:d>",
                "<achievement:minecraft:story/root/>", "<next>", "<cut>", "<pause:10>", "<speed:2>")) {
            Map<ValueRef, Filled<String>> values = Map.of(AB, markup("a" + tag + "b"), cd, new Filled.Number<>(7, false),
                    LEVEL, new Filled.Number<>(3, false), new ValueRef.Player(), new Filled.Text<>(List.of(new StyledRun<>("Ann", "s"))));
            ParsedLine<String> line = parse("<value:a:b>", values);
            assertEquals("a" + tag + "b", line.plainText(), tag);
            assertEquals(Set.of(AB), line.valueRefs(), tag + ": only the markup value itself is shown");
            assertEquals(Set.of(), line.unknownTags(), tag + " is refused, not unknown");
            assertEquals(OptionalInt.empty(), line.cutAt(), tag);
            assertTrue(line.glyphs().stream().allMatch(g -> g.pauseTicksBefore() == 0 && g.typingWeight() == 1f), tag);
            String name = tag.substring(1, tag.contains(":") ? tag.indexOf(':') : tag.length() - 1);
            assertEquals(Set.of(name), BarkMarkup.refusedInValue("a" + tag + "b"), tag);
        }
        assertEquals(Set.of(), BarkMarkup.refusedInValue("<gold>A</gold> <achievement>x</achievement> <b/>"),
                "the achievement kind's colour and other tags are no value's tags");
    }

    @Test
    void aModsTagInAMarkupValueIsFoundByItsWholeNameBeforeTheValueRefusesIt() {
        // As if a later Barks added names a value can't hold outside the reserved ones, here pause and next, and two mods
        // had them as namespaces: their tag and tag effect still work in a value.
        MarkupContext<String> context = MarkupContext.<String>plain().withStyler(FLAGS)
                .withModTags(Map.of("pause:grade", new TagLook(new Paint.Named(NamedColor.GOLD), 0)))
                .withEffectTags(Map.of("next:glow", List.of()))
                .withValues(ref -> ref.equals(AB) ? markup("<pause:grade>A</pause:grade><next:glow>!</next:glow>")
                        : new Filled.Missing<>());
        ParsedLine<String> line = BarkMarkup.parse(List.of(new StyledRun<>("Grade: <value:a:b>", "s")), context);
        assertEquals("Grade: A!", line.plainText());
        assertEquals(new Paint.Named(NamedColor.GOLD), line.glyphs().get(7).look().paint());
        assertEquals(List.of(new TagEffect("next:glow", Map.of())), line.glyphs().get(8).tagEffects());
        assertEquals("A", BarkMarkup.parseValue(List.of(new StyledRun<>("<pause:grade>A</pause:grade>", "m")), context)
                .plainText(), "and in a value parsed alone");
    }

    @Test
    void aMarkupValueInATaskIsTheWrongKind() {
        ParsedLine<String> line = parse("<task:a:b>", Map.of(AB, markup("<gold>A</gold>")));
        assertEquals("<task:a:b>", line.plainText());
        assertEquals(Set.of("task"), line.unknownTags());
        assertEquals(parse("<task:a:b>", Map.of(AB, new Filled.Text<>(List.of(new StyledRun<>("<gold>A</gold>", "m"))))), line,
                "as a text value is");
    }

    @Test
    void aMarkupValuesTagsAreNotLetters() {
        ParsedLine<String> line = parse("Grade: <value:a:b>", Map.of(AB, markup("<rainbow><b>S+</b></rainbow>")));
        ParsedLine<String> words = parse("Grade: S+", Map.of());
        assertEquals(words.visibleCharacters(), line.visibleCharacters());
        assertEquals(BarkTiming.typingTicks(words, BarkTiming.DEFAULT_TYPING_CPS),
                BarkTiming.typingTicks(line, BarkTiming.DEFAULT_TYPING_CPS));
    }

    /**
     * A server's line that repeats a long value thousands of times stops at {@link BarkMarkup#MAX_GLYPHS} glyphs: the parser
     * adds no more and reads no further, so the line can't make it build millions of glyphs.
     */
    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aValueRepeatedManyTimesIsBounded() {
        Map<ValueRef, Filled<String>> name = Map.of(new ValueRef.Player(),
                new Filled.Text<>(List.of(new StyledRun<>("n".repeat(10_000), "s"))));
        ParsedLine<String> line = parse("<player>".repeat(5_000), name);
        assertEquals(BarkMarkup.MAX_GLYPHS, line.glyphs().size());
        assertEquals("n".repeat(BarkMarkup.MAX_GLYPHS), line.plainText());
        assertEquals(Set.of(new ValueRef.Player()), line.valueRefs());
    }

    /**
     * A markup value whose tags show no glyphs never fills a line, so a server's line that repeats one is bounded another way:
     * the parse reads only so much of a line's markup values in all, then stops, as it does at {@link BarkMarkup#MAX_GLYPHS}.
     * A stock server's line, whose values are cut to 256 characters, is far from that.
     */
    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aMarkupValueOfNoGlyphsRepeatedManyTimesIsBounded() {
        ParsedLine<String> line = parse("<value:a:b>".repeat(20_000) + "end", Map.of(AB, markup("<b></b>".repeat(20_000))));
        assertEquals("", line.plainText(), "the parse stopped before the line's end");
        assertEquals(Set.of(AB), line.valueRefs());
        String value = "<b>x</b>".repeat(32);
        assertEquals("x".repeat(64 * 32), parse("<value:a:b>".repeat(64), Map.of(AB, markup(value))).plainText(),
                "64 tags of a 256-character value are read whole");
        // Where it sits: 262,144, each run and each character counting one. A value of 1,023 characters in one run costs
        // 1,024, so exactly 256 of them are read; in two runs it costs 1,025, so 255 are.
        String filler = "<b></b>".repeat(146);
        Filled<String> oneRun = new Filled.Markup<>(List.of(new StyledRun<>("x" + filler, "m")));
        Filled<String> twoRuns = new Filled.Markup<>(List.of(new StyledRun<>("x", "m"), new StyledRun<>(filler, "m")));
        assertEquals("x".repeat(256), parse("<value:a:b>".repeat(300), Map.of(AB, oneRun)).plainText());
        assertEquals("x".repeat(255), parse("<value:a:b>".repeat(300), Map.of(AB, twoRuns)).plainText());
    }

    /**
     * A tag a markup value would open past the open spans' cap is the value's own: its close is looked for only in the value,
     * and a closing tag of the line's after the value closes the line's span as usual.
     */
    @Test
    void aSpanAValueCantOpenEndsWithTheValue() {
        ParsedLine<String> line = parse("<b>".repeat(64) + "<value:a:b>" + "</b>".repeat(64) + "z", Map.of(AB, markup("<b>v")));
        assertEquals("<b>vz", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
        assertEquals("s", line.glyphs().getLast().style(), "the line's 64 spans are closed");
    }
}
