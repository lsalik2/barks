package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.mojang.serialization.DataResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.server.packs.resources.Resource;
import org.junit.jupiter.api.Test;

/** The reloader reading a file: a {@code $schema} at its top, and its problem lines, such as why a file couldn't be read. */
class SkinReloaderTest {
    @Test
    void aFailureWithNoMessageIsNamedByItsClass() {
        assertEquals("Bad PNG Signature", SkinReloader.reason(new IOException("Bad PNG Signature")));
        assertEquals("java.lang.NullPointerException", SkinReloader.reason(new NullPointerException()));
        assertEquals("java.lang.IllegalStateException", SkinReloader.reason(new IllegalStateException(" ")));
    }

    /** The file every read here names in its problems. */
    private static final String FILE = "assets/mypack/barks/skins/plain.json (pack \"a\")";

    /** Only what a skin needs. */
    private static final String SKIN = """
            {"texture": "mypack:plain",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}}""";

    private static final String RULE = "{\"skin\": \"mypack:plain\", \"entities\": [\"minecraft:villager\"]}";

    /** A schema's address, as a file names it for an editor. */
    private static final String SCHEMA = "\"https://example.invalid/x.json\"";

    /** A file's JSON, an object, with a {@code $schema} of this value first at its top. */
    private static String schemaFirst(String value, String json) {
        return "{\"$schema\": " + value + ", " + json.strip().substring(1);
    }

    /** Reads a file of this text as the reloader reads a pack's, with its problems going to the list. */
    private static <T> Optional<T> read(String json, Function<JsonElement, DataResult<T>> parse, List<String> problems) {
        Resource resource = new Resource(null, () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        return SkinReloader.read(resource, FILE, problems::add, parse);
    }

    @Test
    void aSkinAndASkinRuleAcceptADollarSchema() {
        List<String> problems = new ArrayList<>();
        Optional<SkinSpec> skin = read(schemaFirst(SCHEMA, SKIN), SkinSpec::parse, problems);
        Optional<SkinRule> rule = read(schemaFirst(SCHEMA, RULE), SkinRule::parse, problems);
        assertEquals(List.of(), problems);
        assertEquals(read(SKIN, SkinSpec::parse, problems), skin, "the skin reads as it does without one");
        assertEquals(read(RULE, SkinRule::parse, problems), rule, "and the rule");
        assertTrue(skin.isPresent() && rule.isPresent());
    }

    @Test
    void aDollarSchemaThatIsNotAStringIsAProblem() {
        for (String value : List.of("1", "true", "null", "{}", "[" + SCHEMA + "]")) {
            List<String> problems = new ArrayList<>();
            assertEquals(Optional.empty(), read(schemaFirst(value, SKIN), SkinSpec::parse, problems), value);
            assertEquals(Optional.empty(), read(schemaFirst(value, RULE), SkinRule::parse, problems), value);
            assertEquals(List.of(FILE + ": $schema: is a string", FILE + ": $schema: is a string"), problems, value);
        }
    }

    @Test
    void aNestedDollarSchemaIsStillAnUnknownKey() {
        // A skin rule has no object inside it to hold one.
        List<String> problems = new ArrayList<>();
        String nested = schemaFirst(SCHEMA, SKIN.replace("\"box\": {", "\"box\": {\"$schema\": " + SCHEMA + ", "));
        assertEquals(Optional.empty(), read(nested, SkinSpec::parse, problems));
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.getFirst().startsWith(FILE + ": box.$schema: unknown key; the keys are "), problems.getFirst());
    }
}
