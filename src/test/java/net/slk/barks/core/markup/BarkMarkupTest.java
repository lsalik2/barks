package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.slk.barks.core.network.BarksProtocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class BarkMarkupTest {
    private static ParsedLine<String> parse(String s) {
        return BarkMarkup.parse(List.of(new StyledRun<>(s, "s")));
    }

    private static ParsedLine<String> parseDropping(String s, Set<String> dropped) {
        return BarkMarkup.parse(List.of(new StyledRun<>(s, "s")), UnaryOperator.identity(), dropped);
    }

    private static final MarkupContext.ItemNames ITEMS = id -> Optional.ofNullable(switch (id) {
        case "minecraft:diamond" -> new MarkupContext.ItemName("Diamond", "item.minecraft.diamond");
        case "minecraft:grass_block" -> new MarkupContext.ItemName("Grass Block", "block.minecraft.grass_block");
        default -> null;
    });

    private static ParsedLine<String> parse(String s, MarkupContext<String> context) {
        return BarkMarkup.parse(List.of(new StyledRun<>(s, "s")), context);
    }

    private static final TextStyler<String> FLAGS = (style, flags) -> style + "+" + flags;

    private static final MarkupContext.KeyNames KEYS = mapping ->
            mapping.equals("key.inventory") ? Optional.of("E") : Optional.empty();

    private static ParsedLine<String> parseItems(String s) {
        return parse(s, MarkupContext.<String>plain().withItems(ITEMS));
    }

    private static Picture picture(ParsedLine<String> line, int index) {
        return line.glyphs().get(index).look().picture();
    }

    private static Paint paint(ParsedLine<String> line, int index) {
        return line.glyphs().get(index).look().paint();
    }

    private static List<Paint> paints(ParsedLine<String> line) {
        return line.glyphs().stream().map(g -> g.look().paint()).toList();
    }

    @Test
    void plainTextHasNoEffects() {
        ParsedLine<String> line = parse("Hello");
        assertEquals(5, line.glyphs().size());
        for (Glyph<String> g : line.glyphs()) {
            assertEquals(Set.of(), g.effects());
            assertEquals("s", g.style());
            assertEquals(0, g.pauseTicksBefore());
            assertEquals(1f, g.typingWeight());
        }
        assertEquals(Set.of(), line.unknownTags());
        assertFalse(line.hasMarkup());
    }

    @Test
    void shakeAppliesToItsSpan() {
        ParsedLine<String> line = parse("I am <shake>not</shake> amused.");
        assertEquals("I am not amused.", line.plainText());
        assertEquals(16, line.visibleCharacters());
        for (int i = 5; i <= 7; i++) {
            assertEquals(Set.of(BarkMarkup.SHAKE), line.glyphs().get(i).effects());
        }
        assertEquals(Set.of(), line.glyphs().get(9).effects());
        assertTrue(line.hasMarkup());
    }

    @Test
    void tagsNest() {
        ParsedLine<String> line = parse("<wave>a<shake>b</shake>c</wave>");
        assertEquals(Set.of(BarkMarkup.WAVE), line.glyphs().get(0).effects());
        assertEquals(Set.of(BarkMarkup.WAVE, BarkMarkup.SHAKE), line.glyphs().get(1).effects());
        assertEquals(Set.of(BarkMarkup.WAVE), line.glyphs().get(2).effects());
    }

    @Test
    void tagsCrossStyleRuns() {
        ParsedLine<String> line = BarkMarkup.parse(List.of(
                new StyledRun<>("<shake>ab", "s1"), new StyledRun<>("cd</shake>e", "s2")));
        assertEquals("abcde", line.plainText());
        List<Glyph<String>> g = line.glyphs();
        assertEquals("s1", g.get(0).style());
        assertEquals("s1", g.get(1).style());
        assertEquals("s2", g.get(2).style());
        assertEquals("s2", g.get(3).style());
        assertEquals("s2", g.get(4).style());
        for (int i = 0; i < 4; i++) {
            assertEquals(Set.of(BarkMarkup.SHAKE), g.get(i).effects());
        }
        assertEquals(Set.of(), g.get(4).effects());
    }

    @Test
    void escapedBracketIsLiteral() {
        ParsedLine<String> line = parse("\\<shake>x");
        assertEquals("<shake>x", line.plainText());
        assertTrue(line.glyphs().stream().allMatch(g -> g.effects().isEmpty()));
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
    }

    @Test
    void unknownTagIsLiteralAndReported() {
        ParsedLine<String> line = parse("<glow>x</glow>");
        assertEquals("<glow>x</glow>", line.plainText());
        assertEquals(Set.of("glow"), line.unknownTags());
    }

    @Test
    void strayClosingTagIsLiteral() {
        ParsedLine<String> line = parse("a</shake>");
        assertEquals("a</shake>", line.plainText());
        assertEquals(Set.of("shake"), line.unknownTags());
    }

    /** Parses with a bold function that marks a style as bold, so a test can see which glyphs it reached. */
    private static ParsedLine<String> parseBold(String s) {
        return BarkMarkup.parse(List.of(new StyledRun<>(s, "s")), style -> style + "+b");
    }

    private static List<String> styles(ParsedLine<String> line) {
        return line.glyphs().stream().map(Glyph::style).toList();
    }

    @Test
    void boldMakesItsSpanBold() {
        ParsedLine<String> line = parseBold("a <b>big</b> deal");
        assertEquals("a big deal", line.plainText());
        assertEquals(List.of("s", "s", "s+b", "s+b", "s+b", "s", "s", "s", "s", "s"), styles(line));
        assertTrue(line.glyphs().stream().allMatch(g -> g.effects().isEmpty() && g.typingWeight() == 1f),
                "bold is a look, not a move, and types at the line's speed");
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
    }

    @Test
    void boldNestsWithMoves() {
        ParsedLine<String> line = parseBold("<wave>a<b>b</wave>c</b>d");
        assertEquals("abcd", line.plainText());
        assertEquals(List.of("s", "s+b", "s+b", "s"), styles(line));
        assertEquals(Set.of(BarkMarkup.WAVE), line.glyphs().get(1).effects());
        assertEquals(Set.of(), line.glyphs().get(2).effects());
    }

    @Test
    void boldInsideBoldEndsAtTheOuterClose() {
        ParsedLine<String> line = parseBold("<b>a<b>b</b>c</b>d");
        assertEquals(List.of("s+b", "s+b", "s+b", "s"), styles(line));
    }

    @Test
    void boldCrossesStyleRuns() {
        ParsedLine<String> line = BarkMarkup.parse(List.of(
                new StyledRun<>("a<b>b", "s1"), new StyledRun<>("c</b>d", "s2")), style -> style + "+b");
        assertEquals(List.of("s1", "s1+b", "s2+b", "s2"), styles(line));
    }

    @Test
    void strayBoldCloseAndBoldWithAnArgumentAreLiteral() {
        ParsedLine<String> line = parseBold("a</b><b:2>c");
        assertEquals("a</b><b:2>c", line.plainText());
        assertTrue(line.glyphs().stream().allMatch(g -> g.style().equals("s")));
        assertEquals(Set.of("b"), line.unknownTags());
    }

    @Test
    void boldTagIsConsumedWithoutABoldFunction() {
        ParsedLine<String> line = parse("<b>Halt!</b>");
        assertEquals("Halt!", line.plainText(), "the server counts and strips it like any tag");
        assertEquals(List.of("s", "s", "s", "s", "s"), styles(line));
        assertTrue(line.hasMarkup());
    }

    @Test
    void pauseDelaysTheNextGlyph() {
        ParsedLine<String> line = parse("ab<pause:10>c");
        assertEquals(List.of(0, 0, 10),
                line.glyphs().stream().map(Glyph::pauseTicksBefore).toList());
    }

    @Test
    void speedChangesTypingWeight() {
        ParsedLine<String> line = parse("a<speed:2>b<speed:0.5>c");
        assertEquals(List.of(1f, 0.5f, 2f),
                line.glyphs().stream().map(Glyph::typingWeight).toList());
    }

    @Test
    void badArgumentIsLiteral() {
        ParsedLine<String> line = parse("<pause:x>");
        assertEquals("<pause:x>", line.plainText());
        assertEquals(Set.of("pause"), line.unknownTags());
    }

    @Test
    void unclosedSpanRunsToTheEnd() {
        ParsedLine<String> line = parse("<shake>ab");
        assertEquals(2, line.glyphs().size());
        assertTrue(line.glyphs().stream().allMatch(g -> g.effects().equals(Set.of(BarkMarkup.SHAKE))));
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void supplementaryCharactersAreOneGlyph() {
        ParsedLine<String> line = parse("a😀b");
        assertEquals(3, line.glyphs().size());
        assertEquals(0x1F600, line.glyphs().get(1).codePoint());
    }

    @Test
    void speedOutOfRangeIsLiteralAndReported() {
        for (String arg : List.of("1e-40", "0.001", "101")) {
            ParsedLine<String> line = parse("<speed:" + arg + ">");
            assertEquals("<speed:" + arg + ">", line.plainText());
            assertEquals(Set.of("speed"), line.unknownTags());
            assertFalse(line.hasMarkup());
        }
    }

    @Test
    void speedBoundsAreAccepted() {
        assertEquals(100f, parse("<speed:0.01>a").glyphs().get(0).typingWeight());
        assertEquals(0.01f, parse("<speed:100>a").glyphs().get(0).typingWeight());
    }

    @Test
    void pauseSaturates() {
        ParsedLine<String> line = parse("<pause:2147483647><pause:1>c");
        assertEquals(Integer.MAX_VALUE, line.glyphs().get(0).pauseTicksBefore());
    }

    @Test
    void emMarksItsSpan() {
        ParsedLine<String> line = parse("a <em>big</em> one");
        assertEquals("a big one", line.plainText());
        for (int i = 0; i < line.glyphs().size(); i++) {
            Set<String> expected = i >= 2 && i <= 4 ? Set.of(BarkMarkup.EM) : Set.of();
            assertEquals(expected, line.glyphs().get(i).effects());
        }
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void everyMoveTagIsKnown() {
        String[][] moves = {{"wave", BarkMarkup.WAVE}, {"hop", BarkMarkup.HOP}, {"shake", BarkMarkup.SHAKE},
                {"shiver", BarkMarkup.SHIVER}, {"droop", BarkMarkup.DROOP}, {"wobble", BarkMarkup.WOBBLE},
                {"pulse", BarkMarkup.PULSE}};
        for (String[] move : moves) {
            ParsedLine<String> line = parse("<" + move[0] + ">x</" + move[0] + ">");
            assertEquals("x", line.plainText());
            assertEquals(Set.of(), line.unknownTags());
            assertEquals(Set.of(move[1]), line.glyphs().get(0).effects());
        }
    }

    @Test
    void trembleIsShiver() {
        assertEquals(Set.of(BarkMarkup.SHIVER), parse("<tremble>x</tremble>").glyphs().get(0).effects());
        ParsedLine<String> line = parse("<tremble>x</shiver>y");
        assertEquals(Set.of(BarkMarkup.SHIVER), line.glyphs().get(0).effects());
        assertEquals(Set.of(), line.glyphs().get(1).effects());
        assertEquals(Set.of(), line.unknownTags());
        ParsedLine<String> other = parse("<shiver>x</tremble>y");
        assertEquals(Set.of(), other.glyphs().get(1).effects());
        assertEquals(Set.of(), other.unknownTags());
    }

    @Test
    void emNestsWithMoves() {
        ParsedLine<String> line = parse("<wave><em>x</em></wave>");
        assertEquals(Set.of(BarkMarkup.WAVE, BarkMarkup.EM), line.glyphs().get(0).effects());
    }

    @Test
    void emptyEmIsHarmless() {
        ParsedLine<String> line = parse("<em></em>hi");
        assertEquals(2, line.glyphs().size());
        assertTrue(line.glyphs().stream().allMatch(g -> g.effects().isEmpty()));
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void tagNamesAreEveryTagTheParserKnows() {
        assertEquals(Set.of("em", "b", "i", "u", "st", "obf", "key", "wave", "hop", "shake", "shiver", "tremble", "droop", "wobble", "pulse", "pause", "speed",
                "item", "achievement", "quest", "character", "danger", "place",
                "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "dark_gray", "blue",
                "green", "aqua", "red", "light_purple", "yellow", "white", "rainbow", "gradient", "next", "cut", "enchanted",
                "player", "count", "kills", "stat", "score", "level", "value", "task"), BarkMarkup.TAG_NAMES);
        for (String name : BarkMarkup.TAG_NAMES) {
            String tag = switch (name) {
                case "pause", "speed" -> "<" + name + ":1>";
                case "gradient" -> "<gradient:red:blue>";
                case "key" -> "<key:k>";
                case "count", "kills" -> "<" + name + ":minecraft:x>";
                case "stat" -> "<stat:minecraft:custom:minecraft:jump>";
                case "score" -> "<score:x>";
                case "value", "task" -> "<" + name + ":a:b>";
                default -> "<" + name + ">";
            };
            assertEquals(Set.of(), parse(tag + "x").unknownTags(), tag);
        }
    }

    /** The namespaces Barks reserves, as 1.0 has them: {@code barks} and the 52 tag names. */
    private static final Set<String> RESERVED_AT_ONE_POINT_ZERO = Set.of("barks", "em", "b", "i", "u", "st", "obf", "key", "wave", "hop",
            "shake", "shiver", "tremble", "droop", "wobble", "pulse", "pause", "speed", "item", "achievement", "quest", "character",
            "danger", "place", "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "dark_gray",
            "blue", "green", "aqua", "red", "light_purple", "yellow", "white", "rainbow", "gradient", "next", "cut", "enchanted",
            "player", "count", "kills", "stat", "score", "level", "value", "task");

    @Test
    void reservedNamespacesAreFrozenAtTheOnePointZeroNames() {
        assertEquals(RESERVED_AT_ONE_POINT_ZERO, BarkMarkup.RESERVED_NAMESPACES);
    }

    @Test
    void aTagNameAddedAfterOnePointZeroIsFree() {
        // None today: this starts checking when a later Barks adds a tag.
        for (String name : BarkMarkup.TAG_NAMES) {
            if (!RESERVED_AT_ONE_POINT_ZERO.contains(name)) {
                assertFalse(BarkMarkup.isReservedNamespace(name), name);
            }
        }
    }

    @Test
    void aNamespaceOnlyALaterTagWouldUseIsFree() {
        assertTrue(BarkMarkup.isReservedNamespace("quest"), "a 1.0 tag's name");
        assertTrue(BarkMarkup.isReservedNamespace("barks"));
        assertFalse(BarkMarkup.isReservedNamespace("sparkle"), "a name only a later tag could take");
    }

    @Test
    void stylesAddUp() {
        ParsedLine<String> line = parse("<i>a<u>b</u></i><st><obf>c", MarkupContext.<String>plain().withStyler(FLAGS));
        assertEquals(List.of("s+2", "s+6", "s+24"), line.glyphs().stream().map(Glyph::style).toList());
    }

    @Test
    void aModTagColoursAndStylesItsSpan() {
        MarkupContext<String> context = MarkupContext.<String>plain().withStyler(FLAGS)
                .withModTags(Map.of("synergy:technique", new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)));
        ParsedLine<String> line = parse("<synergy:technique>Wind</synergy:technique> x", context);
        assertEquals("Wind x", line.plainText());
        assertEquals(new Paint.Named(NamedColor.DARK_AQUA), paint(line, 0));
        assertEquals("s+1", line.glyphs().get(0).style());
        assertEquals(Paint.PLAIN, paint(line, 5));
        assertEquals("s", line.glyphs().get(5).style());
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aModTagsWholeNameIsLookedUpBeforeBarksOwnTags() {
        MarkupContext<String> context = MarkupContext.<String>plain().withStyler(FLAGS)
                .withModTags(Map.of("b:big", new TagLook(new Paint.Exact(0x88CC00), TextStyler.ITALIC)));
        ParsedLine<String> line = parse("<b:big>x</b:big>y", context);
        assertEquals(new Paint.Exact(0x88CC00), paint(line, 0));
        assertEquals("s+2", line.glyphs().get(0).style());
        assertEquals(Paint.PLAIN, paint(line, 1));
        assertEquals(Set.of(), line.unknownTags());
    }

    /** Knows two tag effects: {@code test:glow}, with no settings, and {@code test:static}, with speed then size. */
    private static final MarkupContext<String> EFFECTS = MarkupContext.<String>plain()
            .withEffectTags(Map.of("test:glow", List.of(), "test:static", List.of("speed", "size")));

    private static final TagEffect GLOW = new TagEffect("test:glow", Map.of());

    private static List<TagEffect> tagEffects(ParsedLine<String> line, int index) {
        return line.glyphs().get(index).tagEffects();
    }

    @Test
    void anEffectTagMarksItsGlyphs() {
        ParsedLine<String> line = parse("a <test:glow>bc</test:glow> d",
                MarkupContext.<String>plain().withEffectTags(Map.of("test:glow", List.of())));
        assertEquals("a bc d", line.plainText());
        assertEquals(List.of(), tagEffects(line, 0));
        assertEquals(List.of(GLOW), tagEffects(line, 2));
        assertEquals(List.of(GLOW), tagEffects(line, 3));
        assertEquals(List.of(), tagEffects(line, 5));
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
    }

    @Test
    void argumentsSetSettingsInOrder() {
        assertEquals(List.of(new TagEffect("test:static", Map.of("speed", 2f, "size", 0.5f))),
                tagEffects(parse("<test:static:2:0.5>x</test:static>", EFFECTS), 0));
        assertEquals(List.of("speed", "size"),
                List.copyOf(tagEffects(parse("<test:static:2:0.5>x", EFFECTS), 0).getFirst().settings().keySet()));
        assertEquals(List.of(new TagEffect("test:static", Map.of("speed", 3f))),
                tagEffects(parse("<test:static:3>x", EFFECTS), 0));
    }

    @Test
    void extraArgumentsAreIgnored() {
        assertEquals(List.of(new TagEffect("test:static", Map.of("speed", 1f, "size", 2f))),
                tagEffects(parse("<test:static:1:2:3>x", EFFECTS), 0));
    }

    @Test
    void aNonNumberArgumentKeepsTheTagAsText() {
        ParsedLine<String> line = parse("<test:static:fast>x</test:static>", EFFECTS);
        assertTrue(line.plainText().contains("<test:static:fast>"), line.plainText());
        int x = line.plainText().indexOf('x');
        assertEquals(List.of(), tagEffects(line, x));
        assertTrue(line.unknownTags().contains("test"), line.unknownTags().toString());
    }

    @Test
    void nestedEffectTagsStackOutermostFirst() {
        ParsedLine<String> line = parse("<test:static:2><test:glow>a</test:glow>b</test:static>c", EFFECTS);
        TagEffect stat = new TagEffect("test:static", Map.of("speed", 2f));
        assertEquals("abc", line.plainText());
        assertEquals(List.of(stat, GLOW), tagEffects(line, 0));
        assertEquals(List.of(stat), tagEffects(line, 1));
        assertEquals(List.of(), tagEffects(line, 2));
    }

    @Test
    void effectTagsCloseByIdAcrossBarksTags() {
        ParsedLine<String> line = parse("<wave><test:glow>a</wave>b</test:glow>", EFFECTS);
        assertEquals("ab", line.plainText());
        assertEquals(Set.of(BarkMarkup.WAVE), line.glyphs().get(0).effects());
        assertEquals(List.of(GLOW), tagEffects(line, 0));
        assertEquals(Set.of(), line.glyphs().get(1).effects());
        assertEquals(List.of(GLOW), tagEffects(line, 1));
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aClosingEffectTagWithArgumentsCloses() {
        ParsedLine<String> line = parse("<test:glow>a</test:glow:3>b", EFFECTS);
        assertEquals("ab", line.plainText());
        assertEquals(List.of(GLOW), tagEffects(line, 0));
        assertEquals(List.of(), tagEffects(line, 1));
        assertEquals(Set.of(), line.unknownTags());
    }

    /** The same tag effect nested in itself is two uses, each with its own arguments, as two different tags are. */
    @Test
    void anEffectTagInsideItselfIsTwoUses() {
        ParsedLine<String> line = parse("<test:glow><test:glow>a</test:glow></test:glow>", EFFECTS);
        assertEquals("a", line.plainText());
        assertEquals(List.of(GLOW, GLOW), tagEffects(line, 0));
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aStrayClosingEffectTagStaysAsText() {
        ParsedLine<String> line = parse("a</test:glow>b", EFFECTS);
        assertEquals("a</test:glow>b", line.plainText());
        assertEquals(Set.of("test"), line.unknownTags());
        assertTrue(line.glyphs().stream().allMatch(g -> g.tagEffects().isEmpty()));
    }

    @Test
    void anEffectTagIsUnknownWithoutTheContext() {
        ParsedLine<String> line = parse("<test:glow>a</test:glow>", MarkupContext.plain());
        assertEquals("<test:glow>a</test:glow>", line.plainText());
        assertEquals(Set.of("test"), line.unknownTags());
        assertTrue(line.glyphs().stream().allMatch(g -> g.tagEffects().isEmpty()));
    }

    @Test
    void aSelfClosingEffectTagShowsAsText() {
        ParsedLine<String> line = parse("a<test:glow/>b", EFFECTS);
        assertEquals("a<test:glow/>b", line.plainText());
        assertEquals(Set.of("test"), line.unknownTags());
        assertTrue(line.glyphs().stream().allMatch(g -> g.tagEffects().isEmpty()));
    }

    @Test
    void aKeyShowsTheKeysNameInThePlayersGame() {
        ParsedLine<String> line = parse("Press <key:key.inventory> to open", MarkupContext.<String>plain().withKeys(KEYS));
        assertEquals("Press E to open", line.plainText());
        assertEquals(new Atom.Key("key.inventory"), line.glyphs().get(6).look().atom());
        assertTrue(line.undegradable());
    }

    @Test
    void aKeyIsOneLetterOnTheServer() {
        assertEquals("Press ? to open", parse("Press <key:key.inventory> to open", MarkupContext.plain()).plainText());
    }

    @Test
    void anUnknownOrBrokenKeyIsText() {
        ParsedLine<String> line = parse("<key:key.nope> <key:> </key>", MarkupContext.<String>plain().withKeys(KEYS));
        assertEquals("<key:key.nope> <key:> </key>", line.plainText());
        assertEquals(Set.of("key"), line.unknownTags());
        assertFalse(line.undegradable());
    }

    @Test
    void listedTagIsDroppedAndItsTextShowsPlain() {
        ParsedLine<String> line = parseDropping("a <glow>rich</glow> b", Set.of("glow"));
        assertEquals("a rich b", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
        assertTrue(line.glyphs().stream().allMatch(g -> g.style().equals("s") && g.effects().isEmpty()));
    }

    @Test
    void listedTagWithAnArgumentIsDropped() {
        assertEquals("x", parseDropping("<icon:sword>x", Set.of("icon")).plainText());
    }

    @Test
    void listedModTagIsDropped() {
        ParsedLine<String> line = parseDropping("<mymod:quest>Find it</mymod:quest>", Set.of("mymod:quest"));
        assertEquals("Find it", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
    }

    /** As a client from before 0.16 sees a tag effect the server's hello lists: dropped, arguments and all. */
    @Test
    void aListedNamespacedTagWithArgumentsIsDropped() {
        ParsedLine<String> line = parse("a <test:static:3>b</test:static> c",
                MarkupContext.<String>plain().withDropped(Set.of("test:static")));
        assertEquals("a b c", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void unlistedUnknownTagStaysTextAndIsReported() {
        ParsedLine<String> line = parseDropping("<glod>x</glod>", Set.of("gold"));
        assertEquals("<glod>x</glod>", line.plainText());
        assertEquals(Set.of("glod"), line.unknownTags());
    }

    @Test
    void ownTagIsNeverDropped() {
        ParsedLine<String> line = parseDropping("<pause:x>a", Set.of("pause"));
        assertEquals("<pause:x>a", line.plainText());
        assertEquals(Set.of("pause"), line.unknownTags());
    }

    @Test
    void escapedListedTagStaysText() {
        assertEquals("<glow>x", parseDropping("\\<glow>x", Set.of("glow")).plainText());
    }

    @Test
    void aPictureFollowsTheWordsOfItsTag() {
        ParsedLine<String> line = parseItems("Find <item:minecraft:diamond>gems</item>!");
        assertEquals("Find gems￼!", line.plainText());
        assertEquals(Glyph.OBJECT, line.glyphs().get(9).codePoint());
        assertEquals(new Picture("minecraft:diamond", false), picture(line, 9));
        assertNull(picture(line, 8));
        assertFalse(line.undegradable());
        assertEquals(Set.of(), line.unknownItems());
    }

    @Test
    void aWordlessItemShowsItsNameThenItsPicture() {
        ParsedLine<String> line = parseItems("<item:minecraft:diamond/>");
        assertEquals("Diamond￼", line.plainText());
        Atom name = line.glyphs().getFirst().look().atom();
        assertEquals(new Atom.ItemName("item.minecraft.diamond", "Diamond"), name);
        assertTrue(line.glyphs().subList(0, 7).stream().allMatch(g -> g.look().atom() == name), "one atom for the whole name");
        assertEquals(new Picture("minecraft:diamond", false), picture(line, 7));
        assertTrue(line.undegradable(), "a 0.6 client would show nothing");
    }

    @Test
    void picturesAreSmallUnlessTheModOrTheLineSaysOtherwise() {
        MarkupContext<String> context = MarkupContext.<String>plain().withItems(ITEMS).withLargeItems(Set.of("minecraft:diamond"));
        assertTrue(picture(parse("<item:minecraft:diamond/>", context), 7).large(), "the mod's default");
        assertFalse(picture(parse("<item:minecraft:diamond:small/>", context), 7).large(), "the line overrides it");
        assertTrue(picture(parse("<item:minecraft:grass_block:large>x</item>", context), 1).large(), "the line overrides it");
        assertFalse(picture(parse("<item:minecraft:grass_block>x</item>", context), 1).large(), "small by default");
    }

    @Test
    void anUnknownItemShowsItsWordsWithoutAPictureAndIsReported() {
        ParsedLine<String> line = parseItems("<item:mymod:nothing>a thing</item>");
        assertEquals("a thing", line.plainText());
        assertEquals(Set.of("mymod:nothing"), line.unknownItems());
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void anUnknownWordlessItemShowsItsId() {
        ParsedLine<String> line = parseItems("<item:mymod:nothing/>");
        assertEquals("mymod:nothing", line.plainText());
        assertEquals(Set.of("mymod:nothing"), line.unknownItems());
    }

    @Test
    void aWordlessItemNeedsANewerClientEvenWhenTheParserDoesntKnowIt() {
        assertTrue(parse("<item:minecraft:diamond/>", MarkupContext.plain()).undegradable(), "plain() knows no items");
    }

    @Test
    void aPlainItemTagHasNoPicture() {
        ParsedLine<String> line = parseItems("<item>gems</item>");
        assertEquals("gems", line.plainText());
        assertTrue(line.hasMarkup());
    }

    @Test
    void anItemWithoutANamespaceIsABrokenArgument() {
        ParsedLine<String> line = parseItems("<item:diamond>x</item>");
        assertEquals("<item:diamond>x</item>", line.plainText());
        assertEquals(Set.of("item"), line.unknownTags());
    }

    @Test
    void aBrokenSizeIsABrokenArgument() {
        assertEquals("<item:minecraft:diamond:huge/>", parseItems("<item:minecraft:diamond:huge/>").plainText());
    }

    @Test
    void onlyAnItemTagClosesItself() {
        ParsedLine<String> line = parseItems("<b/>x<item/>");
        assertEquals("<b/>x<item/>", line.plainText());
        assertEquals(Set.of("b", "item"), line.unknownTags());
    }

    @Test
    void anUnclosedPictureTagShowsItsPictureAtTheEnd() {
        assertEquals("gems￼", parseItems("<item:minecraft:diamond>gems").plainText());
    }

    @Test
    void aPictureTakesTheMovesAroundItsCloseTag() {
        ParsedLine<String> line = parseItems("<wave><item:minecraft:diamond>gems</item></wave>");
        assertEquals(Set.of(BarkMarkup.WAVE), line.glyphs().get(4).effects());
    }

    @Test
    void innermostColourWins() {
        ParsedLine<String> line = parse("<danger>beware the <gold>gold</gold> golem</danger>", MarkupContext.plain());
        assertEquals(new Paint.Kind(TagKind.DANGER), paint(line, 0));
        assertEquals(new Paint.Named(NamedColor.GOLD), paint(line, 11));
        assertEquals(new Paint.Kind(TagKind.DANGER), paint(line, 16));
    }

    @Test
    void anExactColourClosesWithItsOwnNameAndNeedsANewerClient() {
        ParsedLine<String> line = parse("<#FF8800>a</#ff8800>b", MarkupContext.plain());
        assertEquals(new Paint.Exact(0xFF8800), paint(line, 0));
        assertEquals(Paint.PLAIN, paint(line, 1));
        assertTrue(line.undegradable());
    }

    @Test
    void itemWordsAreTheItemKind() {
        assertEquals(new Paint.Kind(TagKind.ITEM), paint(parseItems("<item:minecraft:diamond>gems</item>"), 0));
        assertEquals(new Paint.Kind(TagKind.ITEM), paint(parseItems("<item:minecraft:diamond/>"), 0));
    }

    @Test
    void rainbowCountsItsGlyphs() {
        ParsedLine<String> line = parse("<rainbow>ab c</rainbow>", MarkupContext.plain());
        assertEquals(List.of(new Paint.Rainbow(0), new Paint.Rainbow(1), new Paint.Rainbow(2), new Paint.Rainbow(3)),
                line.glyphs().stream().map(g -> g.look().paint()).toList());
    }

    @Test
    void aGradientSpreadsAcrossItsSpan() {
        ParsedLine<String> line = parse("<gradient:red:#0000ff>abc</gradient>", MarkupContext.plain());
        Paint red = new Paint.Named(NamedColor.RED);
        Paint blue = new Paint.Exact(0x0000FF);
        assertEquals(List.of(new Paint.Gradient(red, blue, 0f), new Paint.Gradient(red, blue, 0.5f), new Paint.Gradient(red, blue, 1f)),
                line.glyphs().stream().map(g -> g.look().paint()).toList());
        assertFalse(line.undegradable(), "a 0.6 client drops <gradient> by its name");
    }

    @Test
    void anUnclosedGradientRunsToTheEnd() {
        ParsedLine<String> line = parse("x<gradient:red:blue>ab", MarkupContext.plain());
        assertEquals(1f, ((Paint.Gradient) paint(line, 2)).t());
    }

    @Test
    void anInnerColourStillCountsInItsRainbowOrGradient() {
        Paint gold = new Paint.Named(NamedColor.GOLD);
        assertEquals(List.of(new Paint.Rainbow(0), gold, new Paint.Rainbow(2)),
                paints(parse("<rainbow>a<gold>b</gold>c</rainbow>", MarkupContext.plain())));
        Paint red = new Paint.Named(NamedColor.RED);
        Paint blue = new Paint.Named(NamedColor.BLUE);
        assertEquals(List.of(new Paint.Gradient(red, blue, 0f), gold, new Paint.Gradient(red, blue, 1f)),
                paints(parse("<gradient:red:blue>a<gold>b</gold>c</gradient>", MarkupContext.plain())));
    }

    @Test
    void everyKindAndColourNameColoursItsSpan() {
        for (TagKind kind : TagKind.values()) {
            ParsedLine<String> line = parse("<" + kind.tagName() + ">x</" + kind.tagName() + ">", MarkupContext.plain());
            assertEquals("x", line.plainText(), kind.tagName());
            assertEquals(new Paint.Kind(kind), paint(line, 0), kind.tagName());
        }
        for (NamedColor color : NamedColor.values()) {
            ParsedLine<String> line = parse("<" + color.tagName() + ">x</" + color.tagName() + ">", MarkupContext.plain());
            assertEquals("x", line.plainText(), color.tagName());
            assertEquals(new Paint.Named(color), paint(line, 0), color.tagName());
        }
    }

    @Test
    void aMisspelledColourOrABrokenGradientIsText() {
        String[][] broken = {{"<glod>x</glod>", "glod"}, {"<gradient:red>x</gradient>", "gradient"},
                {"<gradient:red:nope>x", "gradient"}, {"<#ff88>x", "#ff88"}};
        for (String[] tag : broken) {
            ParsedLine<String> line = parse(tag[0], MarkupContext.plain());
            assertEquals(tag[0], line.plainText());
            assertEquals(Set.of(tag[1]), line.unknownTags(), tag[0]);
            assertTrue(line.glyphs().stream().allMatch(g -> Paint.PLAIN.equals(g.look().paint())), tag[0]);
        }
    }

    @Test
    void coloursSpanStyleRuns() {
        ParsedLine<String> line = BarkMarkup.parse(List.of(
                new StyledRun<>("<gold>ab", "s1"), new StyledRun<>("cd</gold>e", "s2")));
        assertEquals("abcde", line.plainText());
        assertEquals(List.of("s1", "s1", "s2", "s2", "s2"), styles(line));
        Paint gold = new Paint.Named(NamedColor.GOLD);
        assertEquals(List.of(gold, gold, gold, gold, Paint.PLAIN), paints(line));
    }

    @Test
    void cutMarksAGlyphIndex() {
        ParsedLine<String> line = parse("Wait, I wa<cut>nted");
        assertEquals(java.util.OptionalInt.of(10), line.cutAt());
        assertEquals("Wait, I wanted", line.plainText());
        assertEquals(java.util.OptionalInt.of(10), parse("Wait, I wa<cut>nt<cut>ed").cutAt());
        assertEquals("Wait, I wanted", parse("Wait, I wa<cut>nt<cut>ed").plainText());
        assertEquals(java.util.OptionalInt.empty(), parse("No cut").cutAt());
    }

    @Test
    void enchantedIsAStyle() {
        ParsedLine<String> line = BarkMarkup.parse(List.of(new StyledRun<>("a<enchanted>b</enchanted>c", "s")),
                MarkupContext.<String>plain().withStyler(FLAGS));
        assertEquals("abc", line.plainText());
        assertEquals(List.of("s", "s+32", "s"), styles(line));
        assertEquals(32, TextStyler.ENCHANTED);
    }

    @Test
    void theNewTagsAreKnown() {
        assertTrue(BarkMarkup.TAG_NAMES.containsAll(Set.of("next", "cut", "enchanted")));
    }

    /** A {@code <next>} that reaches the parser, one the server's line doesn't have, is a space, so no words run together. */
    @Test
    void aStrayNextIsASpace() {
        ParsedLine<String> line = parse("why.<next>And then");
        assertEquals("why. And then", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
        assertTrue(line.hasMarkup());
    }

    /**
     * A server's line of 300,000 unclosed tags opens at most {@link BarkMarkup#MAX_OPEN_SPANS} spans, shows the rest as text,
     * and stops at {@link BarkMarkup#MAX_GLYPHS} glyphs, without walking every open span for each tag.
     */
    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void manyUnclosedTagsParseBoundedAndFast() {
        ParsedLine<String> bold = parseBold("<b>".repeat(300_000));
        assertEquals(BarkMarkup.MAX_GLYPHS, bold.glyphs().size(), "the tags past the open spans' cap are text, up to the cap");
        assertEquals("<b>".repeat(BarkMarkup.MAX_GLYPHS / 3) + "<", bold.plainText());
        assertTrue(bold.glyphs().stream().allMatch(g -> g.style().equals("s+b")), "every glyph is inside the open spans");
        assertEquals(Set.of(), bold.unknownTags(), "a known tag past the cap isn't reported as unknown");
        ParsedLine<String> wave = parse("<wave>".repeat(300_000));
        assertEquals(BarkMarkup.MAX_GLYPHS, wave.glyphs().size());
        assertTrue(wave.glyphs().stream().allMatch(g -> g.effects().equals(Set.of(BarkMarkup.WAVE))));
    }

    /** A tag that would open a 65th span shows as text, as an unknown tag does, inside the 64 spans open. */
    @Test
    void aSixtyFifthOpenSpanShowsAsText() {
        ParsedLine<String> open = parseBold("<b>".repeat(65) + "x");
        assertEquals("<b>x", open.plainText(), "the 65th <b> is three glyphs of text");
        assertEquals(List.of("s+b", "s+b", "s+b", "s+b"), styles(open));
        assertEquals(Set.of(), open.unknownTags());
        // A balanced line: the 65th span's close shows as text, as its open did, isn't reported, and closes no outer span.
        ParsedLine<String> closed = parseBold("<b>".repeat(65) + "x" + "</b>".repeat(65) + "y");
        assertEquals("<b>x</b>y", closed.plainText());
        assertEquals(Set.of(), closed.unknownTags());
        assertEquals(List.of("s+b", "s+b", "s+b", "s+b", "s+b", "s+b", "s+b", "s+b", "s"), styles(closed),
                "the 65th span's </b> is inside the 64 open spans, which the other 64 close");
        // A close past the refused ones is a stray, as before.
        ParsedLine<String> stray = parseBold("<b>".repeat(65) + "x" + "</b>".repeat(66));
        assertEquals("<b>x</b></b>", stray.plainText());
        assertEquals(Set.of("b"), stray.unknownTags());
        // A refused span's close is matched as its open would have been: either name of a move closes it.
        ParsedLine<String> move = parseBold("<b>".repeat(64) + "<shiver>x</tremble></b>");
        assertEquals("<shiver>x</tremble>", move.plainText());
        assertEquals(Set.of(), move.unknownTags());
        // Every kind of span counts: a mod's tag effect is one of 64 on the letter after the 65th.
        ParsedLine<String> effects = parse("<test:glow>".repeat(65) + "x", EFFECTS);
        assertEquals("<test:glow>x", effects.plainText());
        assertEquals(64, tagEffects(effects, effects.glyphs().size() - 1).size());
        // A span opened and closed again frees its place.
        assertEquals("xy", parseBold("<b>".repeat(64) + "x</b><i>y").plainText());
    }

    /**
     * A tag full of colons is looked up as a dropped name by its prefixes only as long as a hello's names can be, so a 40,000
     * character one costs no more than a short one. It shows as text, up to the glyph cap.
     */
    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aTagFullOfColonsIsBounded() {
        String colons = "a" + ":".repeat(39_999);
        ParsedLine<String> line = parseDropping("<" + colons + ">", Set.of("z"));
        assertEquals(Set.of("a"), line.unknownTags());
        assertEquals(BarkMarkup.MAX_GLYPHS, line.glyphs().size());
        // The bound: a prefix as long as a hello's names is looked up, and a longer one isn't, as no hello can list it.
        String longest = "n".repeat(BarksProtocol.MAX_NAME_LENGTH);
        assertEquals("", parseDropping("<" + longest + ":x>", Set.of(longest)).plainText());
        String tooLong = longest + "n";
        assertEquals("<" + tooLong + ":x>", parseDropping("<" + tooLong + ":x>", Set.of(tooLong)).plainText());
    }
}
