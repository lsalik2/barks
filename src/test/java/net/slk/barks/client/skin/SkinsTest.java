package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

/**
 * The loaded skins and rules: which skins load and which are problems, which skins join the player's list, and which rule
 * an entity gets.
 */
class SkinsTest {
    /** A skin for a 14x9 picture. */
    private static final String PLAIN = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}%s}""";
    private static final Identifier VILLAGER = Identifier.withDefaultNamespace("villager");
    private static final Identifier PILLAGER = Identifier.withDefaultNamespace("pillager");
    private static final TagKey<EntityType<?>> RAIDERS =
            TagKey.create(Registries.ENTITY_TYPE, Identifier.withDefaultNamespace("raiders"));
    private static final Predicate<TagKey<EntityType<?>>> NO_TAGS = tag -> false;

    @Test
    void theHighestPacksRuleWins() {
        // the lower pack's rule comes first in the list and by id, but the higher pack's wins
        Skins skins = Skins.build(List.of(), List.of(
                rule("a:first", "low", 1, "test:low", "minecraft:villager"),
                rule("z:last", "high", 3, "test:high", "#minecraft:raiders", "minecraft:villager"),
                rule("m:middle", "middle", 2, "test:middle", "minecraft:villager")), failOnProblem());
        assertEquals(Optional.of(id("test:high")), skins.ruleFor(VILLAGER, NO_TAGS));
        // a tag in the higher pack beats a type in the lower one
        Skins tagged = Skins.build(List.of(), List.of(
                rule("test:types", "low", 0, "test:low", "minecraft:pillager"),
                rule("test:tags", "high", 1, "test:high", "#minecraft:raiders")), failOnProblem());
        assertEquals(Optional.of(id("test:high")), tagged.ruleFor(PILLAGER, RAIDERS::equals));
        assertEquals(Optional.of(id("test:low")), tagged.ruleFor(PILLAGER, NO_TAGS));
    }

    @Test
    void withinAPackRulesGoInIdOrder() {
        Skins skins = Skins.build(List.of(), List.of(
                rule("test:b", "pack", 0, "test:from_b", "minecraft:villager"),
                rule("test:a", "pack", 0, "test:from_a", "minecraft:villager")), failOnProblem());
        assertEquals(Optional.of(id("test:from_a")), skins.ruleFor(VILLAGER, NO_TAGS));
        // by namespace, then path
        Skins namespaces = Skins.build(List.of(), List.of(
                rule("beta:a", "pack", 0, "test:beta", "minecraft:villager"),
                rule("alpha:z", "pack", 0, "test:alpha", "minecraft:villager")), failOnProblem());
        assertEquals(Optional.of(id("test:alpha")), namespaces.ruleFor(VILLAGER, NO_TAGS));
    }

    @Test
    void anEmptyRuleMatchesNothing() {
        Skins skins = Skins.build(List.of(), List.of(
                rule("test:off", "high", 1, "test:off"),
                rule("test:on", "low", 0, "test:on", "minecraft:villager")), failOnProblem());
        assertEquals(Optional.of(id("test:on")), skins.ruleFor(VILLAGER, tag -> true));
        assertEquals(Optional.empty(), skins.ruleFor(PILLAGER, tag -> true));
    }

    @Test
    void aRuleCanNameABuiltInStyle() {
        Skins skins = Skins.build(List.of(), List.of(rule("test:raiders", "pack", 0, "barks:parchment", "#minecraft:raiders")),
                failOnProblem());
        // no skin of that id is loaded, and the rule still gives it
        assertEquals(Optional.empty(), skins.skin(id("barks:parchment")));
        assertEquals(Optional.of(id("barks:parchment")), skins.ruleFor(PILLAGER, RAIDERS::equals));
        assertEquals(Optional.empty(), skins.ruleFor(VILLAGER, NO_TAGS));
    }

    @Test
    void pickableSkipsPlayerChoiceFalseAndIsSortedById() {
        Skins skins = Skins.build(List.of(
                loaded("test:zeta", PLAIN.formatted("")),
                loaded("test:hidden", PLAIN.formatted(", \"player_choice\": false")),
                loaded("other:alpha", PLAIN.formatted(", \"player_choice\": true")),
                loaded("test:alpha", PLAIN.formatted(""))), List.of(), failOnProblem());
        assertEquals(List.of(id("other:alpha"), id("test:alpha"), id("test:zeta")),
                skins.pickable().stream().map(Skin::id).toList());
        // left out of the list, but loaded
        assertEquals(id("test:hidden"), skins.skin(id("test:hidden")).orElseThrow().id());
    }

    @Test
    void aRedrawOfAStyleIsNotPickable() {
        Skins skins = Skins.build(List.of(
                loaded("barks:default", PLAIN.formatted(", \"player_choice\": true")),
                loaded("test:sign", PLAIN.formatted(""))), List.of(), failOnProblem());
        // it is picked as Default, which it redraws, and not again as a skin
        assertEquals(id("barks:default"), skins.skin(id("barks:default")).orElseThrow().id());
        assertEquals(List.of(id("test:sign")), skins.pickable().stream().map(Skin::id).toList());
    }

    @Test
    void theStyleIdsRoundTrip() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            Identifier id = Skins.styleId(kind);
            assertEquals("barks", id.getNamespace());
            assertEquals(kind.name().toLowerCase(Locale.ROOT), id.getPath());
            assertEquals(Optional.of(kind), Skins.style(id));
        }
        assertEquals(Optional.of(BubbleStyleKind.PARCHMENT), Skins.style(id("barks:parchment")));
        assertEquals(Optional.empty(), Skins.style(id("barks:fancy")));
        assertEquals(Optional.empty(), Skins.style(id("test:parchment")), "only Barks's namespace names a style");
    }

    @Test
    void aBarksIdThatIsNoStyleIsAProblem() {
        List<String> problems = new ArrayList<>();
        Skins skins = Skins.build(List.of(loaded("barks:fancy", PLAIN.formatted("")), loaded("barks:parchment", PLAIN.formatted(""))),
                List.of(), problems::add);
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.getFirst().startsWith("assets/barks/barks/skins/fancy.json (pack \"pack\"): "), problems::toString);
        assertTrue(problems.getFirst().contains("parchment"), "it names the styles a skin in barks can redraw");
        assertEquals(Optional.empty(), skins.skin(id("barks:fancy")));
        // a skin named after a style redraws it
        assertEquals(id("barks:parchment"), skins.skin(id("barks:parchment")).orElseThrow().id());
    }

    @Test
    void aSkinWithAPieceOffItsSheetIsAProblemAndSkipped() {
        List<String> problems = new ArrayList<>();
        SkinSpec spec = spec(PLAIN.formatted(""));
        Skins skins = Skins.build(List.of(
                new Skins.Loaded(id("test:narrow"), "file/narrow", spec, 12, 9, new int[12 * 9]),
                loaded("test:fits", PLAIN.formatted(""))), List.of(), problems::add);
        assertEquals(List.of("assets/test/barks/skins/narrow.json (pack \"file/narrow\"): " + spec.problems(12, 9).getFirst()), problems);
        assertTrue(problems.getFirst().contains(": tail.piece: "), problems::toString);
        assertEquals(Optional.empty(), skins.skin(id("test:narrow")));
        assertEquals(List.of(id("test:fits")), skins.pickable().stream().map(Skin::id).toList());
    }

    @Test
    void aMissingTextureSkipsTheSkin() {
        List<String> problems = new ArrayList<>();
        Skins skins = Skins.build(List.of(new Skins.Loaded(id("test:bare"), "pack", spec(PLAIN.formatted("")), 0, 0, new int[0])),
                List.of(), problems::add);
        assertEquals(List.of("assets/test/barks/skins/bare.json (pack \"pack\"): texture: no picture at assets/test/textures/sheet.png"),
                problems);
        assertEquals(Optional.empty(), skins.skin(id("test:bare")));
        assertEquals(List.of(), skins.pickable());
    }

    @Test
    void generationGoesUpOnEverySet() {
        Skins first = Skins.build(List.of(loaded("test:one", PLAIN.formatted(""))), List.of(), failOnProblem());
        Skins second = Skins.build(List.of(), List.of(), failOnProblem());
        assertEquals(0, first.generation(), "a snapshot never set");
        long before = Skins.current().generation();
        try {
            Skins.set(first);
            assertEquals(before + 1, Skins.current().generation());
            assertEquals(id("test:one"), Skins.current().skin(id("test:one")).orElseThrow().id());
            Skins.set(second);
            assertEquals(before + 2, Skins.current().generation());
            assertEquals(Optional.empty(), Skins.current().skin(id("test:one")));
            Skins.set(first);
            assertEquals(before + 3, Skins.current().generation(), "setting the same skins again is a reload too");
        } finally {
            Skins.set(second);
        }
    }

    private static Skins.Loaded loaded(String id, String json) {
        return new Skins.Loaded(id(id), "pack", spec(json), 14, 9, new int[14 * 9]);
    }

    private static Skins.LoadedRule rule(String id, String pack, int packOrder, String look, String... entities) {
        String list = String.join(", ", Arrays.stream(entities).map(entity -> "\"" + entity + "\"").toList());
        SkinRule rule = SkinRule.parse(JsonParser.parseString("{\"skin\": \"" + look + "\", \"entities\": [" + list + "]}")).getOrThrow();
        return new Skins.LoadedRule(id(id), pack, packOrder, rule);
    }

    private static SkinSpec spec(String json) {
        return SkinSpec.parse(JsonParser.parseString(json)).getOrThrow();
    }

    private static Identifier id(String id) {
        return Identifier.parse(id);
    }

    private static Consumer<String> failOnProblem() {
        return problem -> {
            throw new AssertionError("unexpected problem: " + problem);
        };
    }
}
