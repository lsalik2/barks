package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ValueField;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Minecraft is bootstrapped first, as a markup value's words name items from the item registry. */
class FilledTextTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ReaderValues values(ValueRef ref, Resolved resolved) {
        return new ReaderValues(Map.of(ref, resolved));
    }

    private static Resolved of(BarkValue value) {
        return new Resolved.Of(value);
    }

    private static String fill(String text, ValueRef ref, Resolved resolved) {
        return FilledText.fill(Component.literal(text), values(ref, resolved)).getString();
    }

    /** A text's runs as literal parts, each in its style, with the empty runs left out. */
    private static List<Component> flat(Component text) {
        List<Component> parts = new ArrayList<>();
        text.visitUnbounded((style, run) -> {
            if (!run.isEmpty()) {
                parts.add(Component.literal(run).withStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return parts;
    }

    @Test
    void valuesAreWrittenIn() {
        assertEquals("You have 2/3",
                fill("You have <count:minecraft:diamond:3>", new ValueRef.Count("minecraft:diamond"), of(BarkValue.number(2))));
    }

    @Test
    void marksBecomeColourTags() {
        ValueRef level = new ValueRef.Level();
        assertEquals("<green>✔</green> Reach 30", fill("<task:level:30> Reach 30", level, of(BarkValue.number(30))));
        assertEquals("<yellow>12/30</yellow> Reach 30", fill("<task:level:30> Reach 30", level, of(BarkValue.number(12))));
        assertEquals("<gray>○</gray>", fill("<task:a:b>", new ValueRef.Mod("a:b"), of(BarkValue.done(false))));
    }

    @Test
    void aCountdownIsFrozen() {
        assertEquals("4:32", fill("<value:a:b>", new ValueRef.Mod("a:b"), of(BarkValue.countdown(Duration.ofSeconds(272)))));
    }

    @Test
    void aTitleKeepsItsKind() {
        assertEquals("<achievement>We Need to Go Deeper</achievement>",
                fill("<achievement:minecraft:story/enter_the_nether/>", new ValueRef.Title("minecraft:story/enter_the_nether"),
                        of(BarkValue.text(Component.literal("We Need to Go Deeper")))));
    }

    @Test
    void aTagCharacterInAValueIsEscaped() {
        assertEquals("\\<b>Ann", fill("<player>", new ValueRef.Player(), of(BarkValue.text(Component.literal("<b>Ann")))));
    }

    @Test
    void aValueEndingInABackslashDoesNotEscapeTheNextTag() {
        Component filled = FilledText.fill(Component.literal("<player><b>hi</b>"),
                values(new ValueRef.Player(), of(BarkValue.text(Component.literal("Ann\\")))));
        assertEquals("Ann\\\u200C<b>hi</b>", filled.getString());
        ParsedLine<Style> parsed = ComponentLines.parse(filled, MarkupContext.plain());
        assertEquals("hi", parsed.glyphs().stream().skip(parsed.glyphs().size() - 2)
                .map(g -> new String(Character.toChars(g.codePoint()))).reduce("", String::concat));
        assertTrue(parsed.glyphs().getLast().style().isBold(), "hi is bold");
    }

    @Test
    void unknownIsTheTagAsTextAndMissingIsAQuestionMark() {
        assertEquals("\\<value:a:b>", fill("<value:a:b>", new ValueRef.Mod("a:b"), new Resolved.Unknown()));
        assertEquals("?", fill("<value:a:b>", new ValueRef.Mod("a:b"), new Resolved.Missing()));
        assertEquals("?", FilledText.fill(Component.literal("<player>"), ReaderValues.EMPTY).getString());
    }

    /**
     * A value tag 0.8 shows as text is escaped, so a 0.7 or 0.6 reader shows it as text too: their parser doesn't know the
     * value tags, and would drop it quietly, as the 0.8 server's hello lists the names.
     */
    @Test
    void aValueTagShownAsTextIsEscaped() {
        ValueRef ab = new ValueRef.Mod("a:b");
        assertEquals("You have \\<value:a:b> left", fill("You have <value:a:b> left", ab, new Resolved.Unknown()));
        assertEquals("\\<value:a:b>", fill("<value:a:b>", ab, of(BarkValue.done(true))), "a value of the wrong kind");
        assertEquals("\\<task:a:b>", fill("<task:a:b>", ab, of(BarkValue.number(3))), "a number needs the tag's goal");
        Component filled = FilledText.fill(Component.literal("<value:a:b>"), values(ab, new Resolved.Unknown()));
        assertEquals("<value:a:b>", ComponentLines.parse(filled, MarkupContext.plain()).plainText(), "it reads back as the text");
    }

    /**
     * A {@code <} that is never a tag, because another {@code <} comes before any {@code >}, is escaped, so a value with a
     * {@code >} written in after it can't close it into a tag on an older reader.
     */
    @Test
    void aValueCannotCloseAnEarlierBracket() {
        Resolved closes = of(BarkValue.text(Component.literal(">x")));
        ValueRef player = new ValueRef.Player();
        Component filled = FilledText.fill(Component.literal("a <b<player>"), values(player, closes));
        assertEquals("a \\<b>x", filled.getString());
        ParsedLine<Style> parsed = ComponentLines.parse(filled, MarkupContext.plain());
        assertEquals("a <b>x", parsed.plainText());
        assertTrue(parsed.glyphs().stream().noneMatch(g -> g.style().isBold()), "no <b> was made");
        // The same across runs: the scan for the > goes on into the next run.
        Component split = Component.empty().append(Component.literal("a <b")).append(Component.literal("<player>").withStyle(ChatFormatting.GOLD));
        assertEquals("a \\<b>x", FilledText.fill(split, values(player, closes)).getString());
        // A < with nothing after it that could close it, and one that opens a tag in the next run, stay as they are.
        assertEquals("Ann < 3", fill("<player> < 3", player, of(BarkValue.text(Component.literal("Ann")))));
        Component wave = Component.empty().append(Component.literal("<wa")).append(Component.literal("ve><player></wave> <"));
        assertEquals("<wave>Ann</wave> <", FilledText.fill(wave, values(player, of(BarkValue.text(Component.literal("Ann"))))).getString());
    }

    @Test
    void aTitleWithNoAdvancementShowsItsId() {
        String charcoal = "minecraft:recipes/misc/charcoal";
        Component line = Component.literal("Unlock <achievement:" + charcoal + "/>!").withStyle(ChatFormatting.ITALIC);
        ReaderValues values = values(new ValueRef.Title(charcoal), new Resolved.Unknown());
        Component filled = FilledText.fill(line, values);
        assertEquals("Unlock <achievement>" + charcoal + "</achievement>!", filled.getString());
        // As a current reader parses it with the value, in the achievement kind.
        ParsedLine<Style> parsed = ComponentLines.parse(line,
                MarkupContext.<Style>plain().withValues(FilledValues.of(values, ComponentLines::runs)));
        assertEquals(ComponentLines.parse(filled, MarkupContext.plain()).glyphs(), parsed.glyphs());
    }

    @Test
    void stylesOfRunsAreKept() {
        Component value = Component.empty().append(Component.literal("Ann").withStyle(ChatFormatting.YELLOW)).append(Component.literal(" Lee"));
        Component filled = FilledText.fill(Component.literal("<player>"), values(new ValueRef.Player(), of(BarkValue.text(value))));
        List<Component> parts = flat(filled);
        Component yellow = parts.stream().filter(c -> c.getString().equals("Ann")).findFirst().orElseThrow();
        assertEquals(Style.EMPTY.withColor(ChatFormatting.YELLOW).getColor(), yellow.getStyle().getColor());
        assertEquals("Ann Lee", filled.getString());
    }

    /**
     * A 0.8 reader parses the line with their values, and a 0.7 reader parses the line with the values written in: both
     * see the same letters, each in the same style and colour, so a value takes the look around its tag on both.
     */
    @Test
    void valuesLookTheSameFilledInOrParsed() {
        Component name = Component.empty().append(Component.literal("An").withStyle(ChatFormatting.YELLOW)).append(Component.literal("n"));
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(new ValueRef.Player(), of(BarkValue.text(name)));
        map.put(new ValueRef.Title("minecraft:story/enter_the_nether"),
                of(BarkValue.text(Component.literal("We Need to Go Deeper").withStyle(ChatFormatting.UNDERLINE))));
        ReaderValues values = new ReaderValues(map); // the root's title is missing
        Component line = Component.literal("Hi <player>, <b><player></b> found <achievement:minecraft:story/enter_the_nether/>"
                + " and <achievement:minecraft:story/root/>").withStyle(ChatFormatting.ITALIC, ChatFormatting.GOLD);

        ParsedLine<Style> parsed = ComponentLines.parse(line,
                MarkupContext.<Style>plain().withValues(FilledValues.of(values, ComponentLines::runs)));
        ParsedLine<Style> filled = ComponentLines.parse(FilledText.fill(line, values), MarkupContext.plain());
        assertEquals("Hi Ann, Ann found We Need to Go Deeper and ?", parsed.plainText());
        assertEquals(filled.plainText(), parsed.plainText());
        assertEquals(filled.glyphs().stream().map(Glyph::style).toList(), parsed.glyphs().stream().map(Glyph::style).toList());
        assertEquals(filled.glyphs().stream().map(g -> g.look().paint()).toList(),
                parsed.glyphs().stream().map(g -> g.look().paint()).toList());
        assertEquals(filled.glyphs(), parsed.glyphs());
    }

    @Test
    void aMissingTitleIsAQuestionMarkInTheAchievementKind() {
        assertEquals("<achievement>?</achievement>",
                fill("<achievement:minecraft:story/root/>", new ValueRef.Title("minecraft:story/root"), new Resolved.Missing()));
    }

    @Test
    void otherTagsAreLeftAlone() {
        assertEquals("<wave>Ann</wave>",
                fill("<wave><player></wave>", new ValueRef.Player(), of(BarkValue.text(Component.literal("Ann")))));
    }

    private static final ValueRef GRADE = new ValueRef.Mod("synergy:grade");

    /** The text a protocol 7 reader is sent for a markup value, which must be a text value. */
    private static Component words(Component markup) {
        Resolved sent = FilledText.forProtocol(values(GRADE, of(BarkValue.markup(markup))), BarksProtocol.SEVENTH).values().get(GRADE);
        if (sent instanceof Resolved.Of(BarkValue.Text(Component text))) {
            return text;
        }
        throw new AssertionError("a protocol 7 reader is sent a text value, got " + sent);
    }

    /**
     * A reader on protocol 7 or older can't read a markup value as tags: they are sent a text value, kind 0, of its words, with
     * the tags taken out and the styles the mod gave the text kept. A reader on protocol 8 is sent it as it is.
     */
    @Test
    void aProtocol7ReaderGetsPlainText() {
        Component markup = Component.literal("<b><rainbow>S+</rainbow></b>").withStyle(ChatFormatting.ITALIC);
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(GRADE, of(BarkValue.markup(markup)));
        map.put(new ValueRef.Level(), of(BarkValue.number(3)));
        ReaderValues values = new ReaderValues(map);
        assertEquals(values, FilledText.forProtocol(values, BarksProtocol.EIGHTH), "protocol 8 reads it as tags");
        ReaderValues older = FilledText.forProtocol(values, BarksProtocol.SEVENTH);
        assertEquals(of(BarkValue.number(3)), older.values().get(new ValueRef.Level()), "every other value is as it was");
        Component words = words(markup);
        assertEquals("S+", words.getString());
        assertTrue(flat(words).stream().allMatch(part -> part.getStyle().isItalic() && !part.getStyle().isBold()
                && part.getStyle().getColor() == null), "the mod's italic is kept, and the tags' bold and rainbow are gone");
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        ValueField.write(buf, older);
        assertEquals(2, buf.readVarInt());
        assertEquals(GRADE.key(), buf.readUtf());
        assertEquals(0, buf.readVarInt(), "it is written as kind 0, a text value");
    }

    /**
     * A markup value with no tags, in the server's language, goes as the mod gave it, so the reader translates it; and in one
     * with tags, a key's name and an item's are still the reader's own. A tag a value can't hold stays as text, as a current
     * reader shows it.
     */
    @Test
    void aMarkupValuesWordsAreTranslatedOnTheReadersSide() {
        Component plain = Component.translatableWithFallback("synergy.grade.a", "A");
        assertEquals(plain, words(plain), "with no tags, the text as given");
        Component named = words(Component.literal("<gold>Press</gold> <key:key.inventory> for <item:minecraft:diamond/>"));
        assertTrue(named.getSiblings().stream().anyMatch(part -> part.getContents() instanceof KeybindContents key
                && key.getName().equals("key.inventory")), "the key is the reader's own, got " + named.getSiblings());
        assertTrue(named.getSiblings().stream().anyMatch(part -> part.getContents() instanceof TranslatableContents name
                && name.getKey().equals("item.minecraft.diamond")), "the item's name is translatable, got " + named.getSiblings());
        assertEquals("A<pause:5>", words(Component.literal("<gold>A</gold><pause:5>")).getString());
    }

    /** A reader on protocol 2 or older gets a markup value's words written into the line, escaped as any value is. */
    @Test
    void aMarkupValueIsFilledInAsItsWords() {
        assertEquals("Grade: <b>S+</b>", fill("Grade: <b><value:synergy:grade></b>", GRADE,
                of(BarkValue.markup(Component.literal("<rainbow>S+</rainbow>")))));
        assertEquals("A\\<pause:5>", fill("<value:synergy:grade>", GRADE, of(BarkValue.markup(Component.literal("<gold>A</gold><pause:5>")))));
    }

    /** A reader that can't read a markup value as tags gets a tag effect in it as its words, with the tags taken out. */
    @Test
    void aTagEffectInAMarkupValueReachesAnOldReaderAsItsWords() {
        BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "words_glow")).setting("speed", 1f));
        assertEquals("S+", words(Component.literal("<test:words_glow:2>S+</test:words_glow>")).getString());
        assertEquals("Grade: S+", fill("Grade: <value:synergy:grade>", GRADE,
                of(BarkValue.markup(Component.literal("<test:words_glow>S+</test:words_glow>")))));
    }
}
