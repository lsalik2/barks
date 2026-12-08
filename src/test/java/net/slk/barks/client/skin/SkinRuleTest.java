package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import org.junit.jupiter.api.Test;

/** Rule files: a skin or a built-in style, for entity types and entity type tags. */
class SkinRuleTest {
    private static DataResult<SkinRule> parse(String json) {
        return SkinRule.parse(JsonParser.parseString(json));
    }

    private static SkinRule parses(String json) {
        DataResult<SkinRule> result = parse(json);
        assertTrue(result.error().isEmpty(), () -> result.error().get().message());
        return result.getOrThrow();
    }

    /** Parses a file that is wrong, and gives the error. */
    private static String problem(String json) {
        return parse(json).error().orElseThrow(() -> new AssertionError("no problem: " + json)).message();
    }

    @Test
    void typesAndTagsParse() {
        SkinRule rule = parses("{\"skin\": \"test:wood_sign\", \"entities\": [\"minecraft:villager\", \"#minecraft:raiders\", \"wandering_trader\"]}");
        assertEquals(Identifier.fromNamespaceAndPath("test", "wood_sign"), rule.look());
        assertEquals(List.of(
                        Either.left(Identifier.withDefaultNamespace("villager")),
                        Either.right(TagKey.create(Registries.ENTITY_TYPE, Identifier.withDefaultNamespace("raiders"))),
                        Either.left(Identifier.withDefaultNamespace("wandering_trader"))),
                rule.entities());
        assertEquals(rule, parses(SkinRule.CODEC.encodeStart(JsonOps.INSTANCE, rule).getOrThrow().toString()), "it round-trips");
    }

    @Test
    void anEmptyListSwitchesTheRuleOff() {
        assertEquals(List.of(), parses("{\"skin\": \"test:wood_sign\", \"entities\": []}").entities());
        // but a rule with no list at all is a mistake, not a switch
        assertTrue(problem("{\"skin\": \"test:wood_sign\"}").startsWith("entities: missing"));
    }

    @Test
    void aBuiltInStyleIsALook() {
        assertEquals(Identifier.fromNamespaceAndPath("barks", "parchment"),
                parses("{\"skin\": \"barks:parchment\", \"entities\": [\"minecraft:villager\"]}").look());
    }

    @Test
    void aWrongRuleNamesItsField() {
        assertTrue(problem("{\"skin\": \"test:wood_sign\", \"entities\": [], \"enabled\": false}").startsWith("enabled: unknown key"));
        assertTrue(problem("{\"entities\": []}").startsWith("skin: missing"));
        assertTrue(problem("{\"skin\": \"Test:Wood\", \"entities\": []}").startsWith("skin: "));
        assertTrue(problem("{\"skin\": \"test:wood_sign\", \"entities\": \"minecraft:villager\"}").startsWith("entities: "));
        for (String entity : List.of("\"#\"", "\"\"", "\"Minecraft:Villager\"", "\"##minecraft:raiders\"", "1")) {
            assertTrue(problem("{\"skin\": \"test:wood_sign\", \"entities\": [\"minecraft:villager\", " + entity + "]}").startsWith("entities[1]: "),
                    entity);
        }
        assertTrue(problem("[]").startsWith("a skin rule is an object"));
    }
}
