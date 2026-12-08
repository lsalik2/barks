package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.client.skin.SkinRule;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The JSON Schemas in {@code docs/schemas} and the examples in {@code docs/examples}: every example matches its schema, and
 * decodes through the loader without a problem, so a schema can't drift from the codecs. The schemas of a resource pack's
 * skin and skin rule files are held to their codecs key by key. The guide's example skin and rule, and the client checks'
 * test skins, rule and redraw pack, are held to the schemas, the codecs and their pictures, and the example skin is the
 * test pack's wood sign, whose screenshots the guide shows.
 */
class SchemasTest {
    private static final Path EXAMPLES = Path.of("docs", "examples");
    private static final Path SCHEMAS = Path.of("docs", "schemas");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonSchemaFactory FACTORY = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    /** The schema file of each kind. */
    private static final Map<String, String> SCHEMA_FILES = Map.of(
            DataFile.EMOTION, "emotion.schema.json",
            DataFile.VOICE, "voice.schema.json",
            DataFile.LINE, "lines.schema.json",
            DataFile.SCENE, "scene.schema.json",
            DataFile.CONVERSATION, "conversation.schema.json",
            DataFile.TRIGGER, "trigger.schema.json");

    /** The schema files of a resource pack's skin files and skin rule files, which are not data files. */
    private static final String SKIN = "skin.schema.json";
    private static final String SKIN_RULE = "skin_rule.schema.json";

    /** The key at a file's top that names its schema, for an editor; Barks takes it out before a codec reads the file. */
    private static final String DOLLAR_SCHEMA = "$schema";

    /** The game tests' pack, whose trigger files and smith conversation the guide's examples are. */
    private static final Path TEST_PACK = Path.of("src", "gametest", "resources", "data", "barks_test", "barks");
    /** The client checks' resource pack, whose skins are drawn in their screenshots. */
    private static final Path TEST_ASSETS = Path.of("src", "gametest", "resources", "assets");
    /** The test mod's built-in resource packs, each in a folder of its own, such as the one that redraws Default. */
    private static final Path TEST_PACKS = Path.of("src", "gametest", "resources", "resourcepacks");
    /** The guide's example resource pack's assets: a skin, its picture and a rule. */
    private static final Path EXAMPLE_ASSETS = EXAMPLES.resolve("assets");

    /** An example file: its kind, and where it is. */
    private record Example(String kind, Path file, Identifier id, String path) {
        @Override
        public String toString() {
            return path;
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Every file under {@code docs/examples/data/<namespace>/barks/<folder>/}, with its kind and id. */
    static List<Example> examples() throws IOException {
        List<Example> examples = new ArrayList<>();
        Path data = EXAMPLES.resolve("data");
        try (Stream<Path> files = Files.walk(data)) {
            for (Path file : files.filter(Files::isRegularFile).filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                Path relative = data.relativize(file);
                String namespace = relative.getName(0).toString();
                assertEquals("barks", relative.getName(1).toString(), file + " is not under data/<namespace>/barks");
                String folder = relative.getName(2).toString();
                String kind = DataFile.FOLDERS.entrySet().stream().filter(e -> e.getValue().equals(folder)).map(Map.Entry::getKey)
                        .findFirst().orElseThrow(() -> new AssertionError(file + " is in a folder no kind has: " + folder));
                String inside = relative.subpath(3, relative.getNameCount()).toString().replace('\\', '/');
                String path = inside.substring(0, inside.length() - ".json".length());
                examples.add(new Example(kind, file, Identifier.fromNamespaceAndPath(namespace, path),
                        file.toString().replace('\\', '/')));
            }
        }
        return examples;
    }

    private static JsonSchema schema(String file) throws IOException {
        try (InputStream in = Files.newInputStream(SCHEMAS.resolve(file))) {
            return FACTORY.getSchema(in);
        }
    }

    private static List<String> errors(String kind, JsonNode json) throws IOException {
        return errorsIn(SCHEMA_FILES.get(kind), json);
    }

    /** The errors of a schema, by its file, on some JSON. */
    private static List<String> errorsIn(String file, JsonNode json) throws IOException {
        return schema(file).validate(json).stream().map(ValidationMessage::getMessage).sorted().toList();
    }

    @Test
    void everyKindHasAnExample() throws IOException {
        Set<String> kinds = examples().stream().map(Example::kind).collect(Collectors.toSet());
        assertEquals(DataFile.FOLDERS.keySet(), kinds);
    }

    @ParameterizedTest
    @MethodSource("examples")
    void everyExampleMatchesItsSchema(Example example) throws IOException {
        assertEquals(List.of(), errors(example.kind(), MAPPER.readTree(example.file().toFile())));
    }

    @ParameterizedTest
    @MethodSource("examples")
    void everySchemaIsAValidSchema(Example example) throws IOException {
        JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(example.kind())).toFile());
        JsonSchema meta = FACTORY.getSchema(SchemaLocation.of(schema.path("$schema").asText()));
        assertEquals(List.of(), meta.validate(schema).stream().map(ValidationMessage::getMessage).toList());
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema.path("$schema").asText());
        assertFalse(schema.path("title").asText().isBlank());
        assertFalse(schema.path("description").asText().isBlank());
    }

    /**
     * Every schema's {@code $id} is the public address the release workflow (.github/workflows/schemas.yml) publishes it at,
     * so a file's {@code $schema} can name it. The address is per major version: a 1.x release only adds to a schema.
     */
    @Test
    void everySchemaIsIdentifiedByItsPublicAddress() throws IOException {
        try (Stream<Path> files = Files.list(SCHEMAS)) {
            List<Path> schemas = files.filter(file -> file.getFileName().toString().endsWith(".schema.json")).sorted().toList();
            assertFalse(schemas.isEmpty());
            for (Path file : schemas) {
                assertEquals("https://lsalik2.github.io/barks/schemas/v1/" + file.getFileName(),
                        MAPPER.readTree(file.toFile()).path("$id").asText(), file.getFileName() + "'s $id");
            }
        }
    }

    @Test
    void everyExampleDecodes() throws IOException {
        List<DataFile> files = new ArrayList<>();
        for (Example example : examples()) {
            String namespace = example.id().getNamespace();
            files.add(new DataFile(example.kind(), example.id(), "examples",
                    "data/" + namespace + "/barks/" + DataFile.FOLDERS.get(example.kind()) + "/" + example.id().getPath() + ".json",
                    JsonParser.parseString(Files.readString(example.file()))));
        }
        BarksData data = BarksDataLoader.load(files, JavaRegistrations.NONE);
        // The examples load as written, but the predicates, conditions and functions they name are a pack's or a mod's own to
        // write: without the registries no predicate id is checked, and no mod here registered the shrine's condition.
        assertEquals(List.of("data/mypack/barks/conversations/shrine.json (pack \"examples\"): moments.approach.replies[2].condition: no mod "
                + "registered the condition mypack:is_vip, so the reply isn't offered"), data.problems());
        assertEquals(List.of(), data.overrides());
        assertFalse(data.emotions().isEmpty(), "no emotion loaded");
        assertFalse(data.voices().isEmpty(), "no voice loaded");
        assertFalse(data.lines().isEmpty(), "no lines loaded");
        assertFalse(data.scenes().isEmpty(), "no scene loaded");
        assertFalse(data.conversations().isEmpty(), "no conversation loaded");
        assertFalse(data.triggers().isEmpty(), "no trigger loaded");
        assertTrue(data.conversations().containsKey(Identifier.fromNamespaceAndPath("mypack", "dojo")));
        assertTrue(data.triggers().containsKey(Identifier.fromNamespaceAndPath("mypack", "smith_talk")));
    }

    /** The examples that are the test pack's files: every trigger example, and the smith conversation its smith_talk plays. */
    static List<Example> testPackTwins() throws IOException {
        return examples().stream().filter(example -> example.kind().equals(DataFile.TRIGGER)
                || example.path().endsWith("/conversations/smith.json")).toList();
    }

    @ParameterizedTest
    @MethodSource("testPackTwins")
    void examplesMatchTheTestPack(Example example) throws IOException {
        // The guide shows exactly what the game tests prove: each of these is the test pack's file of the same name, with the
        // namespace barks_test read as mypack.
        Path twin = TEST_PACK.resolve(DataFile.FOLDERS.get(example.kind())).resolve(example.id().getPath() + ".json");
        assertTrue(Files.isRegularFile(twin), example + " has no twin in the test pack: " + twin);
        assertEquals(asTheGuides(MAPPER.readTree(twin.toFile())), MAPPER.readTree(example.file().toFile()), example + " and " + twin);
    }

    /**
     * A test pack file as the guide writes it: the namespace barks_test is mypack, and a {@code run} of the game tests' own
     * commands ({@code /barks_test_...}, which watch what a test can't see from outside) is left out, as no pack has them.
     */
    private static JsonNode asTheGuides(JsonNode node) {
        if (node.isTextual()) {
            return TextNode.valueOf(node.asText().replaceAll("(?<![a-z0-9_.-])barks_test:", "mypack:"));
        }
        if (node.isArray()) {
            ArrayNode copy = MAPPER.createArrayNode();
            node.forEach(element -> copy.add(asTheGuides(element)));
            return copy;
        }
        if (node.isObject()) {
            ObjectNode copy = MAPPER.createObjectNode();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                if (!(field.getKey().equals("run") && runsOnlyTestCommands(field.getValue()))) {
                    copy.set(field.getKey(), asTheGuides(field.getValue()));
                }
            }
            return copy;
        }
        return node;
    }

    /** A {@code run} (a command or a list of them) all of whose commands are the game tests' own. */
    private static boolean runsOnlyTestCommands(JsonNode run) {
        List<JsonNode> commands = new ArrayList<>();
        if (run.isArray()) {
            run.forEach(commands::add);
        } else {
            commands.add(run);
        }
        return commands.stream().allMatch(command -> command.isTextual() && command.asText().replaceFirst("^/", "").startsWith("barks_test_"));
    }

    @Test
    void aSchemaCatchesAMisspelledKey() throws IOException {
        String dojo = Files.readString(EXAMPLES.resolve("data/mypack/barks/conversations/dojo.json"));
        assertTrue(dojo.contains("\"go_to\""));
        assertEquals(List.of(), errors(DataFile.CONVERSATION, MAPPER.readTree(dojo)));
        List<String> errors = errors(DataFile.CONVERSATION, MAPPER.readTree(dojo.replace("\"go_to\"", "\"go_too\"")));
        assertFalse(errors.isEmpty(), "go_too passed the schema");
        assertTrue(errors.stream().anyMatch(e -> e.contains("go_too")), errors.toString());
    }

    @ParameterizedTest
    @MethodSource("examples")
    void everySchemaRefusesAnUnknownKeyAtTheTop(Example example) throws IOException {
        if (example.kind().equals(DataFile.LINE)) {
            return; // a lines file's keys are translation keys: any key is fine, its value is what is checked
        }
        ObjectNode json = (ObjectNode) MAPPER.readTree(example.file().toFile());
        json.put("zzz_not_a_key", 1);
        assertTrue(errors(example.kind(), json).stream().anyMatch(e -> e.contains("zzz_not_a_key")));
    }

    @ParameterizedTest
    @MethodSource("examples")
    void everySchemaTakesAStringDollarSchemaAtTheTop(Example example) throws IOException {
        assertTakesDollarSchema(SCHEMA_FILES.get(example.kind()), example.file());
    }

    @Test
    void theSkinSchemasTakeAStringDollarSchemaAtTheTop() throws IOException {
        assertTakesDollarSchema(SKIN, EXAMPLE_ASSETS.resolve(Path.of("mypack", "barks", "skins", "wood_sign.json")));
        assertTakesDollarSchema(SKIN_RULE, EXAMPLE_ASSETS.resolve(Path.of("mypack", "barks", "skin_rules", "traders.json")));
    }

    /**
     * Checks that a schema names {@code $schema} at its top, as a string with a description, and so takes a file that has
     * one, as the loader and the skin reloader do, and refuses one whose {@code $schema} isn't a string, as they do too.
     *
     * @param file the schema's file
     * @param example a file the schema takes
     */
    private static void assertTakesDollarSchema(String file, Path example) throws IOException {
        JsonNode property = MAPPER.readTree(SCHEMAS.resolve(file).toFile()).path("properties").path(DOLLAR_SCHEMA);
        assertEquals("string", property.path("type").asText(), file);
        assertFalse(property.path("description").asText().isBlank(), file + ": $schema has no description");
        ObjectNode json = (ObjectNode) MAPPER.readTree(example.toFile());
        json.put(DOLLAR_SCHEMA, "https://example.invalid/x.json");
        assertEquals(List.of(), errorsIn(file, json), file + " on " + example);
        json.put(DOLLAR_SCHEMA, 1);
        assertTrue(errorsIn(file, json).stream().anyMatch(e -> e.contains(DOLLAR_SCHEMA)), file + " takes a $schema that is a number");
    }

    @Test
    void aLinesFileRefusesAMisspelledOption() throws IOException {
        JsonNode json = MAPPER.readTree("{\"a.b\": {\"emotoin\": \"mypack:stern\"}}");
        assertTrue(errors(DataFile.LINE, json).stream().anyMatch(e -> e.contains("emotoin")));
    }

    @Test
    void anEmotionRefusesUntilItGoesOnAStamp() throws IOException {
        JsonNode stamp = MAPPER.readTree("{\"emphasis\": {\"kind\": \"stamp\", \"until_it_goes\": true}}");
        assertFalse(errors(DataFile.EMOTION, stamp).isEmpty());
        JsonNode stretch = MAPPER.readTree("{\"emphasis\": {\"kind\": \"stretch\", \"until_it_goes\": true}}");
        assertEquals(List.of(), errors(DataFile.EMOTION, stretch));
        JsonNode swell = MAPPER.readTree("{\"emphasis\": {\"kind\": \"swell\", \"until_it_goes\": true}}");
        assertEquals(List.of(), errors(DataFile.EMOTION, swell));
    }

    @Test
    void anEmotionRefusesANumberTheKindDoesNotHave() throws IOException {
        // the codec refuses these, as a pop has no distance and a stamp no width
        assertFalse(errors(DataFile.EMOTION, MAPPER.readTree("{\"arrival\": {\"kind\": \"pop\", \"distance\": 3}}")).isEmpty());
        assertFalse(errors(DataFile.EMOTION, MAPPER.readTree("{\"emphasis\": {\"kind\": \"stamp\", \"width\": 2}}")).isEmpty());
        assertEquals(List.of(), errors(DataFile.EMOTION, MAPPER.readTree("{\"arrival\": {\"kind\": \"pop\", \"overshoot\": 0.15}}")));
    }

    @Test
    void aSchemaMatchesTheCodecsOnTheRulesItCanExpress() throws IOException {
        // each pair is a conversation the loader refuses; the schema must refuse it too
        for (String broken : List.of(
                // a reply with no id
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"x\"}], "
                        + "\"replies\": [{\"text\": \"y\", \"end\": true}]}}}",
                // a reply with no way on
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"x\"}], "
                        + "\"replies\": [{\"id\": \"y\", \"text\": \"y\"}]}}}",
                // a reply that goes to a moment and ends
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"x\"}], "
                        + "\"replies\": [{\"id\": \"y\", \"text\": \"y\", \"go_to\": \"a\", \"end\": true}]}}}",
                // a moment that ends two ways
                "{\"start\": \"a\", \"moments\": {\"a\": {\"next\": \"a\", \"end\": true}}}",
                // a line with no role
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"text\": \"x\"}]}}}",
                // the reserved role
                "{\"start\": \"a\", \"roles\": {\"player\": {\"tag\": \"t\"}}, \"moments\": {\"a\": {}}}",
                // a role with nothing in it
                "{\"start\": \"a\", \"roles\": {\"r\": {}}, \"moments\": {\"a\": {}}}",
                // a time limit with no replies
                "{\"start\": \"a\", \"moments\": {\"a\": {\"time_limit\": {\"ticks\": 20, \"go_to\": \"a\"}}}}",
                // checks on a reply's line, which only a moment's lines take
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"x\"}], \"replies\": [{\"id\": \"y\", \"text\": \"y\", "
                        + "\"end\": true, \"lines\": [{\"role\": \"player\", \"text\": \"z\", \"checks\": [{\"met\": true}]}]}]}}}",
                // a check of two kinds
                "{\"start\": [{\"moment\": \"a\", \"checks\": [{\"met\": true, \"mark\": \"x:y\"}]}, \"a\"], \"moments\": {\"a\": {}}}",
                // met reads no shared memory
                "{\"start\": [{\"moment\": \"a\", \"checks\": [{\"met\": true, \"shared\": true}]}, \"a\"], \"moments\": {\"a\": {}}}",
                // a start choice with no moment
                "{\"start\": [{\"checks\": []}], \"moments\": {\"a\": {}}}",
                // an ending with a misspelled key
                "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"on_end\": {\"finished\": {\"set_mark\": [\"x:y\"]}}}")) {
            assertFalse(errors(DataFile.CONVERSATION, MAPPER.readTree(broken)).isEmpty(), broken);
        }
        // and each such conversation, with its mistake mended, the schema takes
        for (String fine : List.of(
                "{\"start\": [{\"moment\": \"a\", \"checks\": [{\"met\": true}, {\"not\": {\"mark\": \"x:y\", \"shared\": true}},"
                        + " {\"picked\": {\"scene\": \"x:s\", \"step\": \"w\", \"reply\": \"y\"}, \"role\": \"player\"}, {\"holding\": \"#minecraft:swords\"}]},"
                        + " \"a\"], \"moments\": {\"a\": {\"set_marks\": [\"x:y\"], \"hand_off\": true, \"lines\": [{\"role\": \"player\", \"text\": \"z\","
                        + " \"checks\": [{\"finished\": \"x:c\"}]}]}}, \"on_end\": {\"finished\": {\"run\": \"say hi\", \"clear_marks\": [{\"mark\": \"x:y\"}]},"
                        + " \"cancelled\": \"say bye\"}}",
                "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", \"text\": \"x\"}], \"replies\": [{\"id\": \"y\", \"text\": \"y\", "
                        + "\"end\": true, \"checks\": [{\"condition\": \"x:c\"}], \"set_marks\": [\"x:y\"], \"clear_marks\": [\"x:z\"], \"hand_off\": true}]}}}")) {
            assertEquals(List.of(), errors(DataFile.CONVERSATION, MAPPER.readTree(fine)), fine);
            assertTrue(ConversationTemplate.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(fine)).isSuccess(), fine);
        }
        for (String broken : List.of(
                // a scene's reply with no id
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\", \"replies\": [{\"text\": \"y\"}]}]}",
                // a scene's reply can't go anywhere
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"y\", \"text\": \"y\", \"go_to\": \"a\"}]}]}",
                // a waiting step with neither replies nor a timeout
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\"}]}",
                // a scene with no line
                "{\"steps\": [{\"wait\": \"w\", \"timeout\": 20}]}",
                // a scene's line takes no checks
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\", \"checks\": [{\"met\": true}]}]}",
                // nor its reply checks or a hand-off, which only a conversation's reply has
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"y\", \"text\": \"y\", \"checks\": []}]}]}",
                "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"y\", \"text\": \"y\", "
                        + "\"hand_off\": true}]}]}")) {
            assertFalse(errors(DataFile.SCENE, MAPPER.readTree(broken)).isEmpty(), broken);
        }
        String marked = "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}, {\"wait\": \"w\", \"replies\": [{\"id\": \"y\", \"text\": \"y\", "
                + "\"set_marks\": [\"x:y\", {\"mark\": \"x:z\", \"shared\": true, \"role\": \"player\"}], \"clear_marks\": [\"x:w\"]}]}]}";
        assertEquals(List.of(), errors(DataFile.SCENE, MAPPER.readTree(marked)), "a scene's reply takes marks");
    }

    /** Whether the loader takes a scene or conversation file, with no problem. */
    private static boolean loads(String kind, String json) {
        Identifier id = Identifier.fromNamespaceAndPath("mypack", "one_of");
        DataFile file = new DataFile(kind, id, "test", "data/mypack/barks/" + DataFile.FOLDERS.get(kind) + "/one_of.json",
                JsonParser.parseString(json));
        return BarksDataLoader.load(List.of(file), JavaRegistrations.NONE).problems().isEmpty();
    }

    @Test
    void theSchemasTakeAOneOfWhereTheLoaderDoes() throws IOException {
        String hi = "{\"role\": \"player\", \"text\": \"Hi\"}";
        String checked = "{\"role\": \"player\", \"text\": \"Hm\", \"checks\": [{\"met\": true}]}";
        String moment = "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [%s]}}}";
        String replyLine = "{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [" + hi + "], \"replies\": [{\"id\": \"go\", \"text\": \"Go\", \"end\": true, "
                + "\"lines\": [%s]}]}}}";
        String step = "{\"steps\": [%s]}";
        String sceneReplyLine = "{\"steps\": [" + hi + ", {\"wait\": \"w\", \"replies\": [{\"id\": \"ok\", \"text\": \"Ok\", \"lines\": [%s]}]}]}";
        // Each the loader and the schema take: a one-of wherever a line goes, its lines with checks on a moment's.
        for (String fine : List.of(
                moment.formatted("{\"one_of\": [" + hi + ", " + checked + "]}"),
                moment.formatted(hi + ", {\"one_of\": [" + hi + "]}"),
                replyLine.formatted("{\"one_of\": [" + hi + ", " + hi + "]}"))) {
            assertTrue(loads(DataFile.CONVERSATION, fine), fine);
            assertEquals(List.of(), errors(DataFile.CONVERSATION, MAPPER.readTree(fine)), fine);
        }
        for (String fine : List.of(step.formatted("{\"one_of\": [" + hi + ", " + hi + "]}"),
                sceneReplyLine.formatted("{\"one_of\": [" + hi + "]}"))) {
            assertTrue(loads(DataFile.SCENE, fine), fine);
            assertEquals(List.of(), errors(DataFile.SCENE, MAPPER.readTree(fine)), fine);
        }
        // Each the loader refuses, and the schema too.
        for (String broken : List.of(
                // a key beside one_of, no line in it, another one-of in it, and a line of it with no text
                moment.formatted("{\"one_of\": [" + hi + "], \"pause_before\": 5}"),
                moment.formatted("{\"one_of\": []}"),
                moment.formatted("{\"one_of\": [{\"one_of\": [" + hi + "]}]}"),
                moment.formatted("{\"one_of\": [{\"role\": \"player\"}]}"),
                // checks on a reply's line, in a one-of too
                replyLine.formatted("{\"one_of\": [" + hi + ", " + checked + "]}"))) {
            assertFalse(loads(DataFile.CONVERSATION, broken), broken);
            assertFalse(errors(DataFile.CONVERSATION, MAPPER.readTree(broken)).isEmpty(), broken);
        }
        for (String broken : List.of(
                step.formatted("{\"one_of\": [" + checked + "]}"),
                step.formatted("{\"one_of\": [" + hi + "], \"role\": \"player\"}"),
                step.formatted("{\"one_of\": [{\"one_of\": [" + hi + "]}]}"),
                sceneReplyLine.formatted("{\"one_of\": [" + checked + "]}"),
                sceneReplyLine.formatted("{\"one_of\": []}"))) {
            assertFalse(loads(DataFile.SCENE, broken), broken);
            assertFalse(errors(DataFile.SCENE, MAPPER.readTree(broken)).isEmpty(), broken);
        }
    }

    @Test
    void everyTriggerKeyIsInTheSchema() throws IOException {
        JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.TRIGGER)).toFile());
        Set<String> properties = new TreeSet<>();
        schema.path("properties").fieldNames().forEachRemaining(properties::add);
        Set<String> keys = new TreeSet<>(TriggerTemplate.KEYS);
        keys.add(DOLLAR_SCHEMA);
        assertEquals(keys, properties, "the schema's keys are the codec's, and $schema, which the loader takes out first");
        assertTrue(schema.path("additionalProperties").isBoolean() && !schema.path("additionalProperties").asBoolean(),
                "the schema refuses a key it doesn't name");
        for (String key : properties) {
            assertFalse(schema.at("/properties/" + key + "/description").asText().isBlank(), key + " has no description");
        }
    }

    @Test
    void aTriggerChecksAsAConversationDoes() throws IOException {
        // A trigger's checks and a conversation's are the same codec, so their schemas are the same but for what they say.
        JsonNode trigger = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.TRIGGER)).toFile());
        JsonNode conversation = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.CONVERSATION)).toFile());
        for (String def : List.of("check", "checks", "identifier", "name", "text")) {
            assertEquals(withoutDescriptions(conversation.at("/$defs/" + def)), withoutDescriptions(trigger.at("/$defs/" + def)), def);
        }
    }

    /** A schema with every description taken out. */
    private static JsonNode withoutDescriptions(JsonNode node) {
        JsonNode copy = node.deepCopy();
        if (copy instanceof ObjectNode object) {
            object.remove("description");
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                if (object.has(field.getKey())) {
                    object.set(field.getKey(), withoutDescriptions(field.getValue()));
                }
            }
        } else if (copy instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                array.set(i, withoutDescriptions(node.get(i)));
            }
        }
        return copy;
    }

    @Test
    void theTriggerSchemaMatchesTheCodecOnItsRules() throws IOException {
        String line = "\"lines\": [{\"text\": \"x\"}]";
        // each is a trigger the codec refuses; the schema must refuse it too
        for (String broken : List.of(
                // an idle trigger needs every, which no other has, and it is above zero
                "{\"on\": \"idle\", \"who\": {\"tag\": \"t\"}, " + line + "}",
                "{\"on\": \"near\", \"who\": {\"tag\": \"t\"}, \"every\": \"5s\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"every\": \"5s\", " + line + "}",
                "{\"on\": \"idle\", \"who\": {\"tag\": \"t\"}, \"every\": \"0.0s\", " + line + "}",
                // a time is a number and a unit of t, s, m or d
                "{\"who\": {\"tag\": \"t\"}, \"wait\": \"30\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"wait\": \"2h\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"wait\": \"-5s\", " + line + "}",
                // place, advancement and event each go with their own event, and it needs them
                "{\"on\": \"place\", \"speaker\": \"player\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"place\": {}, " + line + "}",
                "{\"on\": \"advancement\", \"who\": {\"tag\": \"t\"}, " + line + "}",
                "{\"on\": \"near\", \"who\": {\"tag\": \"t\"}, \"advancement\": \"x:a\", " + line + "}",
                "{\"on\": \"event\", \"who\": {\"tag\": \"t\"}, " + line + "}",
                "{\"on\": \"hurt\", \"who\": {\"tag\": \"t\"}, \"event\": \"x:e\", " + line + "}",
                // exactly one of conversation, scene and lines, and lines have one at least
                "{\"who\": {\"tag\": \"t\"}}",
                "{\"who\": {\"tag\": \"t\"}, \"conversation\": \"x:c\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"conversation\": \"x:c\", \"scene\": \"x:s\"}",
                "{\"who\": {\"tag\": \"t\"}, \"lines\": []}",
                // a death plays lines only
                "{\"on\": \"death\", \"who\": {\"tag\": \"t\"}, \"conversation\": \"x:c\"}",
                "{\"on\": \"death\", \"who\": {\"tag\": \"t\"}, \"scene\": \"x:s\"}",
                // a trigger that never has a player asks nothing of one
                "{\"on\": \"idle\", \"who\": {\"tag\": \"t\"}, \"every\": \"5s\", \"checks\": [{\"met\": true}], " + line + "}",
                "{\"on\": \"nightfall\", \"who\": {\"tag\": \"t\"}, \"once\": true, " + line + "}",
                "{\"on\": \"rain_starts\", \"who\": {\"tag\": \"t\"}, \"conversation\": \"x:c\"}",
                // nor on its lines, which could never be picked
                "{\"on\": \"idle\", \"who\": {\"tag\": \"t\"}, \"every\": \"5s\", \"lines\": [{\"text\": \"x\", \"checks\": [{\"met\": true}]}]}",
                "{\"on\": \"rain_stops\", \"who\": {\"tag\": \"t\"}, \"lines\": [{\"text\": \"x\"}, {\"text\": \"y\", \"checks\": "
                        + "[{\"mark\": \"x:m\"}]}]}",
                // a speaker is for the lines of a place or event trigger with no who
                "{\"on\": \"advancement\", \"advancement\": \"x:a\", \"speaker\": \"player\", " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"speaker\": \"player\", " + line + "}",
                "{\"on\": \"event\", \"event\": \"x:e\", \"speaker\": \"player\", \"conversation\": \"x:c\"}",
                "{\"on\": \"place\", \"place\": {}, \"who\": {\"tag\": \"t\"}, \"speaker\": \"player\", " + line + "}",
                "{\"on\": \"event\", \"event\": \"x:e\", \"speaker\": \"npc\", " + line + "}",
                "{\"on\": \"event\", \"event\": \"x:e\", \"speaker\": {\"tag\": \"t\"}, " + line + "}",
                // a place's lines need who or a speaker, and an advancement's need who
                "{\"on\": \"place\", \"place\": {}, " + line + "}",
                "{\"on\": \"advancement\", \"advancement\": \"x:a\", " + line + "}",
                // sneak_skips and hand_off are a right-click's
                "{\"on\": \"near\", \"who\": {\"tag\": \"t\"}, \"hand_off\": true, " + line + "}",
                "{\"on\": \"hurt\", \"who\": {\"tag\": \"t\"}, \"sneak_skips\": false, " + line + "}",
                // lines have no role, and a trigger about an NPC needs who or a role
                "{\"who\": {\"tag\": \"t\"}, \"role\": \"r\", " + line + "}",
                "{\"conversation\": \"x:c\"}",
                "{\"on\": \"idle\", \"every\": \"5s\", " + line + "}",
                // who is an entity that isn't a player
                "{\"who\": {\"type\": \"minecraft:player\"}, " + line + "}",
                "{\"who\": {\"type\": \"player\", \"tag\": \"t\"}, " + line + "}",
                "{\"who\": {\"block\": [0, 64, 0]}, " + line + "}",
                "{\"who\": {}, " + line + "}",
                // an event Barks doesn't have, a line with no text or a misspelled option, and a distance that isn't positive
                "{\"on\": \"click\", \"who\": {\"tag\": \"t\"}, " + line + "}",
                "{\"who\": {\"tag\": \"t\"}, \"lines\": [{\"duration\": 20}]}",
                "{\"who\": {\"tag\": \"t\"}, \"lines\": [{\"text\": \"x\", \"emotoin\": \"x:e\"}]}",
                "{\"who\": {\"tag\": \"t\"}, \"distance\": 0, " + line + "}")) {
            assertTrue(TriggerTemplate.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(broken)).isError(),
                    "the codec reads " + broken);
            assertFalse(errors(DataFile.TRIGGER, MAPPER.readTree(broken)).isEmpty(), broken);
        }
        // and each of these both take
        for (String fine : List.of(
                // a file that switches a trigger off is read for nothing else
                "{\"enabled\": false}",
                "{\"enabled\": false, \"on\": \"idle\"}",
                // an event's lines with neither who nor a speaker are said by the NPC the command or Java names
                "{\"on\": \"event\", \"event\": \"x:e\", " + line + "}",
                "{\"on\": \"event\", \"event\": \"x:e\", \"speaker\": \"player\", " + line + "}",
                "{\"on\": \"place\", \"place\": {\"position\": {\"x\": {\"min\": 0, \"max\": 10}, \"y\": 64}}, \"speaker\": {\"block\": [0, 64, 0]}, "
                        + line + "}",
                "{\"on\": \"place\", \"place\": {\"dimension\": \"minecraft:the_nether\"}, \"who\": {\"tag\": \"t\"}, \"distance\": 8, " + line + "}",
                // what is a default anywhere
                "{\"on\": \"idle\", \"who\": {\"tag\": \"t\"}, \"every\": \"1.5d\", \"checks\": [], \"once\": false, \"sneak_skips\": true, "
                        + "\"hand_off\": false, " + line + "}",
                "{\"conversation\": \"x:c\", \"role\": \"r\", \"hand_off\": true, \"sneak_skips\": false, \"once\": true, \"wait\": \"10m\", "
                        + "\"shared\": true, \"priority\": -5, \"distance\": 3.5, \"checks\": [{\"not\": {\"finished\": \"x:c\", \"role\": \"r\"}}]}",
                "{\"on\": \"near\", \"who\": {\"type\": \"minecraft:villager\"}, \"scene\": \"x:s\", \"wait\": \"200t\"}",
                "{\"on\": \"hurt\", \"who\": {\"tag\": \"t\"}, \"checks\": [{\"holding\": \"#minecraft:swords\"}], " + line + "}",
                "{\"on\": \"death\", \"who\": {\"tag\": \"t\"}, \"lines\": [{\"text\": \"x\", \"shape\": \"shout\", \"duration\": 40, "
                        + "\"checks\": [{\"mark\": \"x:y\", \"shared\": true}]}, {\"text\": {\"translate\": \"a.b\"}}]}",
                "{\"on\": \"nightfall\", \"who\": {\"type\": \"minecraft:villager\", \"tag\": \"t\"}, \"scene\": \"x:s\", \"role\": \"r\"}",
                "{\"on\": \"rain_stops\", \"role\": \"r\", \"scene\": \"x:s\"}",
                "{\"on\": \"daybreak\", \"who\": {\"tag\": \"t\"}, \"lines\": [{\"text\": \"x\", \"checks\": []}]}",
                "{\"on\": \"advancement\", \"advancement\": \"minecraft:story/mine_diamond\", \"who\": {\"tag\": \"t\"}, \"conversation\": \"x:c\"}")) {
            assertTrue(TriggerTemplate.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(fine)).isSuccess(),
                    "the codec refuses " + fine);
            assertEquals(List.of(), errors(DataFile.TRIGGER, MAPPER.readTree(fine)), fine);
        }
        // A place is a location predicate, which Minecraft reads leniently: a misspelled key in it would make the place
        // everywhere, so the schema names the keys it has.
        assertFalse(errors(DataFile.TRIGGER, MAPPER.readTree("{\"on\": \"place\", \"place\": {\"postion\": {\"y\": 64}}, "
                + "\"speaker\": \"player\", " + line + "}")).isEmpty());
    }

    /** A file of a kind, as JSON, and the codec that reads it. */
    private record Read(String kind, com.mojang.serialization.Codec<?> codec, String json) {
        boolean reads() {
            return codec.parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(json)).isSuccess();
        }
    }

    @Test
    void theSchemasCapDistancesAsTheCodecsDo() throws IOException {
        // A trigger's distance and roles' search distance are at most 128 blocks, in the schema as in the codec.
        for (String distance : List.of("0.5", "1", "128", "128.5", "129", "1000000")) {
            boolean fine = Double.parseDouble(distance) <= 128;
            for (Read file : List.of(
                    new Read(DataFile.TRIGGER, TriggerTemplate.CODEC,
                            "{\"who\": {\"tag\": \"t\"}, \"lines\": [{\"text\": \"x\"}], \"distance\": " + distance + "}"),
                    new Read(DataFile.SCENE, SceneTemplate.CODEC,
                            "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}], \"search_distance\": " + distance + "}"),
                    new Read(DataFile.CONVERSATION, ConversationTemplate.CODEC,
                            "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"search_distance\": " + distance + "}"))) {
                assertEquals(fine, errors(file.kind(), MAPPER.readTree(file.json())).isEmpty(), "the schema on " + file.json());
                assertEquals(fine, file.reads(), "the codec on " + file.json());
            }
        }
        // A talking distance and a range aren't searched for entities, so neither is capped.
        for (Read file : List.of(
                new Read(DataFile.CONVERSATION, ConversationTemplate.CODEC,
                        "{\"start\": \"a\", \"moments\": {\"a\": {}}, \"talking_distance\": 200, \"range\": 300}"),
                new Read(DataFile.SCENE, SceneTemplate.CODEC, "{\"steps\": [{\"role\": \"player\", \"text\": \"x\"}], \"range\": 300}"))) {
            assertEquals(List.of(), errors(file.kind(), MAPPER.readTree(file.json())), file.json());
            assertTrue(file.reads(), file.json());
        }
    }

    @Test
    void theSchemasNameEveryLineOption() throws IOException {
        Set<String> options = LineOptions.KEYS;
        for (String kind : List.of(DataFile.SCENE, DataFile.CONVERSATION)) {
            JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(kind)).toFile());
            Set<String> turn = new TreeSet<>();
            schema.at("/$defs/line/properties").fieldNames().forEachRemaining(turn::add);
            assertTrue(turn.containsAll(options), kind + " line misses " + options.stream().filter(o -> !turn.contains(o)).toList());
            // A moment's lines take checks, so a conversation's line has them; a scene's never does.
            Set<String> own = kind.equals(DataFile.CONVERSATION) ? Set.of("role", "text", "pause_before", "reaction", "checks")
                    : Set.of("role", "text", "pause_before", "reaction");
            assertEquals(own, turn.stream().filter(k -> !options.contains(k)).collect(Collectors.toSet()), kind);
            // An interruption's say is a line too, with an optional role and no pause, reaction or checks.
            Set<String> say = new TreeSet<>();
            schema.at("/$defs/interruption/properties/say/properties").fieldNames().forEachRemaining(say::add);
            Set<String> sayLine = new TreeSet<>(options);
            sayLine.addAll(Set.of("role", "text"));
            assertEquals(sayLine, say, kind + " interruption's say");
        }
        // A trigger's line is a text, the options and its checks, and has no role.
        JsonNode trigger = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.TRIGGER)).toFile());
        Set<String> said = new TreeSet<>();
        trigger.at("/$defs/line/properties").fieldNames().forEachRemaining(said::add);
        Set<String> triggerLine = new TreeSet<>(options);
        triggerLine.addAll(Set.of("text", "checks"));
        assertEquals(triggerLine, said, "a trigger's line");
        JsonNode lines = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.LINE)).toFile());
        Set<String> entry = new TreeSet<>();
        lines.at("/$defs/options/properties").fieldNames().forEachRemaining(entry::add);
        assertEquals(new TreeSet<>(options), entry);
    }

    @Test
    void theEmotionSchemaAgreesWithTheMoveCodecsOnEveryKindAndNumber() throws IOException {
        Map<String, com.mojang.serialization.Codec<?>> codecs = Map.of(
                "arrival", MoveCodecs.ARRIVAL, "leaving", MoveCodecs.LEAVING, "text_motion", MoveCodecs.TEXT_MOTION,
                "letters", MoveCodecs.LETTERS, "bubble_motion", MoveCodecs.BUBBLE_MOTION, "on_typing", MoveCodecs.TYPING_REACTION,
                "emphasis", MoveCodecs.EMPHASIS, "edge", MoveCodecs.EDGE);
        JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.EMOTION)).toFile());
        int checked = 0;
        for (Map.Entry<String, com.mojang.serialization.Codec<?>> move : codecs.entrySet()) {
            JsonNode object = schema.at("/$defs/" + move.getKey() + "/oneOf/1");
            List<String> kinds = new ArrayList<>();
            object.at("/properties/kind/enum").forEach(kind -> kinds.add(kind.asText()));
            assertFalse(kinds.isEmpty(), move.getKey());
            List<String> keys = new ArrayList<>();
            object.get("properties").fieldNames().forEachRemaining(keys::add);
            keys.remove("kind");
            for (String kind : kinds) {
                // a kind alone
                assertAgree(move, "\"" + kind + "\"");
                for (String key : keys) {
                    for (String value : List.of("2", "1.5", "1", "0", "-1", "true", "false", "\"x\"")) {
                        assertAgree(move, "{\"kind\": \"" + kind + "\", \"" + key + "\": " + value + "}");
                        checked++;
                    }
                }
            }
            assertAgree(move, "\"not_a_kind\"");
            assertAgree(move, "{\"kind\": \"" + kinds.getFirst() + "\", \"not_a_number\": 1}");
        }
        assertTrue(checked > 1000, "checked " + checked);
    }

    @Test
    void theEmotionSchemaTakesCustomMoves() throws IOException {
        JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(SCHEMA_FILES.get(DataFile.EMOTION)).toFile());
        List<String> parts = List.of("arrival", "leaving", "text_motion", "letters", "bubble_motion", "on_typing", "emphasis", "edge");
        for (String part : parts) {
            String kind = schema.at("/$defs/" + part + "/oneOf/0/enum/0").asText();
            assertFalse(kind.isEmpty(), part);
            // Each the codec reads and the schema takes: the id alone, settings with a fallback, and a fallback with numbers.
            for (String fine : List.of(
                    "\"synergy:static\"",
                    "{\"kind\": \"synergy:flicker\", \"speed\": 2, \"fallback\": \"" + kind + "\"}",
                    "{\"kind\": \"synergy:flicker\", \"fallback\": {\"kind\": \"" + kind + "\"}}")) {
                assertCustomMove(part, fine, true);
            }
            // Each the codec refuses and the schema too: a namespaced fallback, and a setting that isn't a number.
            for (String broken : List.of(
                    "{\"kind\": \"synergy:flicker\", \"fallback\": \"synergy:other\"}",
                    "{\"kind\": \"synergy:flicker\", \"fallback\": {\"kind\": \"synergy:other\"}}",
                    "{\"kind\": \"synergy:flicker\", \"speed\": \"fast\"}",
                    "{\"kind\": \"synergy:flicker\", \"speed\": true}",
                    "{\"kind\": \"synergy:flicker\", \"fallback\": \"not_a_kind\"}")) {
                assertCustomMove(part, broken, false);
            }
            // Barks has no effects of its own, so the schema refuses its namespace; the codec reads it, and the loader then
            // finds no effect registered under it.
            for (String barks : List.of("\"barks:x\"", "{\"kind\": \"barks:x\"}")) {
                assertFalse(errors(DataFile.EMOTION, MAPPER.readTree("{\"" + part + "\": " + barks + "}")).isEmpty(), part + " " + barks);
            }
        }
        assertCustomMove("text_motion", "{\"kind\": \"synergy:static\", \"fallback\": {\"kind\": \"shake\", \"amount\": 2}}", true);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:static\", \"fallback\": {\"kind\": \"shake\", \"height\": 2}}", false);
    }

    /**
     * A custom move's keys and built-in settings, which the schema checks as the codec does: a setting's name is a
     * lowercase letter then up to 31 lowercase letters, digits and underscores; only an arrival or a leaving takes
     * {@code ticks}, which must round to at least 1, and only an emphasis {@code typing_speed}, above 0; and a move sets
     * at most 17 settings.
     */
    @Test
    void theEmotionSchemaChecksACustomMovesSettingsAsTheCodecDoes() throws IOException {
        assertCustomMove("bubble_motion", "{\"kind\": \"synergy:flicker\", \"Speed\": 2}", false);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:static\", \"ticks\": 12}", false);
        assertCustomMove("arrival", "{\"kind\": \"synergy:static\", \"ticks\": 0.2}", false);
        assertCustomMove("arrival", "{\"kind\": \"synergy:static\", \"ticks\": 0.5}", true);
        assertCustomMove("leaving", "{\"kind\": \"synergy:fold\", \"ticks\": 8, \"fallback\": \"fade\"}", true);
        assertCustomMove("arrival", "{\"kind\": \"synergy:static\", \"typing_speed\": 0.5}", false);
        assertCustomMove("emphasis", "{\"kind\": \"synergy:thump\", \"typing_speed\": 0.5}", true);
        assertCustomMove("emphasis", "{\"kind\": \"synergy:thump\", \"typing_speed\": 0}", false);
        assertCustomMove("emphasis", "{\"kind\": \"synergy:thump\", \"ticks\": 12}", false);
        for (String part : List.of("text_motion", "letters", "bubble_motion", "on_typing", "edge")) {
            assertCustomMove(part, "{\"kind\": \"synergy:x\", \"typing_speed\": 0.5}", false);
        }
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", \"a" + "b".repeat(31) + "\": 1}", true);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", \"a" + "b".repeat(32) + "\": 1}", false);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", \"2nd\": 1}", false);
        // Seventeen settings at most, with or without a fallback.
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", " + settings(17) + ", \"fallback\": \"wave\"}", true);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", " + settings(17) + "}", true);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", " + settings(18) + "}", false);
        assertCustomMove("text_motion", "{\"kind\": \"synergy:x\", " + settings(18) + ", \"fallback\": \"wave\"}", false);
    }

    /** As many settings as asked for, as JSON members: {@code "s0": 1, "s1": 1} and so on. */
    private static String settings(int count) {
        List<String> members = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            members.add("\"s" + i + "\": 1");
        }
        return String.join(", ", members);
    }

    /** Checks that the emotion codec and the schema both read, or both refuse, a part holding this JSON. */
    private static void assertCustomMove(String part, String json, boolean reads) throws IOException {
        String emotion = "{\"" + part + "\": " + json + "}";
        boolean codec = EmotionFiles.codec(Identifier.fromNamespaceAndPath("mypack", "custom"))
                .parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(emotion)).result().isPresent();
        List<String> schema = errors(DataFile.EMOTION, MAPPER.readTree(emotion));
        assertEquals(reads, codec, emotion + ": the codec " + (codec ? "reads" : "refuses") + " it");
        assertEquals(reads, schema.isEmpty(), emotion + ": the schema " + (schema.isEmpty() ? "accepts" : "refuses") + " it " + schema);
    }

    private static void assertAgree(Map.Entry<String, com.mojang.serialization.Codec<?>> move, String json) throws IOException {
        boolean codec = move.getValue().parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(json)).result().isPresent();
        String emotion = "{\"" + move.getKey() + "\": " + json + "}";
        boolean schema = errors(DataFile.EMOTION, MAPPER.readTree(emotion)).isEmpty();
        assertEquals(codec, schema, move.getKey() + " " + json + ": the codec " + (codec ? "reads" : "refuses") + " it, the schema "
                + (schema ? "accepts" : "refuses") + " it");
    }

    @Test
    void theJarHoldsTheSchemas() throws IOException {
        for (String file : Stream.concat(SCHEMA_FILES.values().stream(), Stream.of(SKIN, SKIN_RULE)).toList()) {
            try (InputStream in = SchemasTest.class.getResourceAsStream("/barks/schemas/" + file)) {
                assertNotNull(in, "barks/schemas/" + file + " is not in the built resources");
                assertEquals(Files.readString(SCHEMAS.resolve(file)), new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    /** A skin with every key at every level, each object in the form with its keys written out. */
    private static final String FULL_SKIN = """
            {"texture": "mypack:barks/wood_sign",
             "box": {"x": 0, "y": 0, "width": 13, "height": 13, "corner": {"left": 4, "top": 4, "right": 4, "bottom": 5}},
             "outline": {"left": 0, "top": 0, "right": 1, "bottom": 1},
             "tail": {"x": 15, "y": 0, "width": 7, "height": 4, "overlap": 1},
             "tab": {"x": 0, "y": 15, "width": 12, "height": 9, "corner": 3, "inset": 6, "overlap": 4, "text": "#FFFFFF"},
             "text": {"color": "#3B2410", "shadow": false, "light": true, "centered": true},
             "padding": 4,
             "shapes": {"thought": {"box": {"x": 24, "y": 0, "width": 13, "height": 13, "corner": 5},
                                    "tail": {"x": 40, "y": 0, "width": 7, "height": 4}},
                        "shout": {"box": {"x": 24, "y": 0, "width": 13, "height": 13, "corner": 5}},
                        "whisper": {"tail": {"x": 40, "y": 0, "width": 7, "height": 4}}},
             "edges": {"spiky": {"box": {"x": 24, "y": 0, "width": 13, "height": 13, "corner": 5},
                                 "tail": {"x": 40, "y": 0, "width": 7, "height": 4}},
                       "puffy": {"box": {"x": 24, "y": 0, "width": 13, "height": 13, "corner": 5}},
                       "wobbly": {"tail": {"x": 40, "y": 0, "width": 7, "height": 4}},
                       "droopy": {"box": {"x": 24, "y": 0, "width": 13, "height": 13, "corner": 5}}},
             "reply": {"box": {"x": 0, "y": 0, "width": 13, "height": 13, "corner": 4}, "band": 1},
             "animation": {"frames": 2, "frame_time": 3},
             "player_choice": false,
             "name": "skin.mypack.wood_sign"}""";

    /** Each object in {@link #FULL_SKIN}, by its JSON pointer, and where the skin schema names the keys it may have. */
    private static final Map<String, String> SKIN_OBJECTS = Map.ofEntries(
            Map.entry("", "/properties"),
            Map.entry("/box", "/$defs/box/properties"),
            Map.entry("/box/corner", "/$defs/sides/oneOf/1/properties"),
            Map.entry("/outline", "/$defs/insets/oneOf/1/properties"),
            Map.entry("/tail", "/$defs/tail/properties"),
            Map.entry("/tab", "/$defs/tab/properties"),
            Map.entry("/text", "/$defs/text/properties"),
            Map.entry("/shapes", "/properties/shapes/properties"),
            Map.entry("/shapes/thought", "/$defs/part/properties"),
            Map.entry("/edges", "/properties/edges/properties"),
            Map.entry("/edges/spiky", "/$defs/part/properties"),
            Map.entry("/reply", "/$defs/reply/properties"),
            Map.entry("/animation", "/$defs/animation/properties"));

    @Test
    void theSkinSchemasAreValidSchemas() throws IOException {
        for (String file : List.of(SKIN, SKIN_RULE)) {
            JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(file).toFile());
            JsonSchema meta = FACTORY.getSchema(SchemaLocation.of(schema.path("$schema").asText()));
            assertEquals(List.of(), meta.validate(schema).stream().map(ValidationMessage::getMessage).toList(), file);
            assertEquals("https://json-schema.org/draft/2020-12/schema", schema.path("$schema").asText(), file);
            assertFalse(schema.path("title").asText().isBlank(), file);
            assertFalse(schema.path("description").asText().isBlank(), file);
            schema.path("properties").fieldNames().forEachRemaining(key ->
                    assertFalse(schema.at("/properties/" + key + "/description").asText().isBlank(), file + ": " + key + " has no description"));
        }
    }

    @Test
    void theTestPacksSkinsMatchTheSchemaAndFitTheirPictures() throws IOException {
        assertSkinsFit(TEST_ASSETS);
        List<Path> packs;
        try (Stream<Path> list = Files.list(TEST_PACKS)) {
            packs = list.filter(Files::isDirectory).sorted().toList();
        }
        assertFalse(packs.isEmpty(), "the test mod has built-in packs");
        for (Path pack : packs) {
            assertSkinsFit(pack.resolve("assets"));
        }
    }

    @Test
    void theTestPacksRulesMatchTheSchemaAndRead() throws IOException {
        assertRulesRead(TEST_ASSETS);
    }

    @Test
    void theExampleSkinAndRuleMatchTheSchemasAndFitTheirPicture() throws IOException {
        assertSkinsFit(EXAMPLE_ASSETS);
        assertRulesRead(EXAMPLE_ASSETS);
    }

    @Test
    void theExampleSkinIsTheTestPacksWoodSign() throws IOException {
        // The guide shows the skin the client checks' screenshots wear: the test pack's, with the namespace barks_test read
        // as mypack, in its ids and its name's translation key, and the same picture.
        Path example = EXAMPLE_ASSETS.resolve(Path.of("mypack", "barks", "skins", "wood_sign.json"));
        Path twin = TEST_ASSETS.resolve(Path.of("barks_test", "barks", "skins", "wood_sign.json"));
        ObjectNode expected = (ObjectNode) asTheGuides(MAPPER.readTree(twin.toFile()));
        expected.put("name", expected.path("name").asText().replace(".barks_test.", ".mypack."));
        assertEquals(expected, MAPPER.readTree(example.toFile()), example + " and " + twin);
        Path picture = EXAMPLE_ASSETS.resolve(Path.of("mypack", "textures", "skins", "wood_sign.png"));
        Path twinPicture = TEST_ASSETS.resolve(Path.of("barks_test", "textures", "skins", "wood_sign.png"));
        assertEquals(-1L, Files.mismatch(picture, twinPicture), picture + " and " + twinPicture);
    }

    /** Every JSON file under {@code <assets>/<namespace>/barks/<folder>/}, as a resource pack holds skins and skin rules. */
    private static List<Path> assetFiles(Path assets, String folder) throws IOException {
        try (Stream<Path> walk = Files.walk(assets)) {
            return walk.filter(Files::isRegularFile).filter(file -> file.toString().endsWith(".json")).filter(file -> {
                Path relative = assets.relativize(file);
                return relative.getNameCount() > 3 && relative.getName(1).toString().equals("barks")
                        && relative.getName(2).toString().equals(folder);
            }).sorted().toList();
        }
    }

    /**
     * Checks every skin under an assets folder: it matches the skin schema, decodes, and fits its picture, which the same
     * folder holds.
     */
    private static void assertSkinsFit(Path assets) throws IOException {
        List<Path> files = assetFiles(assets, "skins");
        assertFalse(files.isEmpty(), assets + " has skins");
        for (Path file : files) {
            assertEquals(List.of(), errorsIn(SKIN, MAPPER.readTree(file.toFile())), file.toString());
            DataResult<SkinSpec> parsed = SkinSpec.parse(JsonParser.parseString(Files.readString(file)));
            assertTrue(parsed.isSuccess(), () -> file + ": " + parsed.error().orElseThrow().message());
            Identifier texture = parsed.getOrThrow().texture();
            Path picture = assets.resolve(Path.of(texture.getNamespace(), "textures", texture.getPath() + ".png"));
            BufferedImage image = ImageIO.read(picture.toFile());
            assertNotNull(image, file + ": its picture, " + picture);
            assertEquals(List.of(), parsed.getOrThrow().problems(image.getWidth(), image.getHeight()), file.toString());
        }
    }

    /** Checks every skin rule under an assets folder: it matches the skin rule schema, and decodes. */
    private static void assertRulesRead(Path assets) throws IOException {
        List<Path> files = assetFiles(assets, "skin_rules");
        assertFalse(files.isEmpty(), assets + " has skin rules");
        for (Path file : files) {
            assertEquals(List.of(), errorsIn(SKIN_RULE, MAPPER.readTree(file.toFile())), file.toString());
            DataResult<SkinRule> parsed = SkinRule.parse(JsonParser.parseString(Files.readString(file)));
            assertTrue(parsed.isSuccess(), () -> file + ": " + parsed.error().orElseThrow().message());
        }
    }

    @Test
    void theSkinSchemaNamesTheCodecsKeys() throws IOException {
        assertSameKeys(SKIN, FULL_SKIN, SKIN_OBJECTS, SkinSpec::parse);
        assertSameKeys(SKIN_RULE, "{\"skin\": \"barks:parchment\", \"entities\": [\"minecraft:villager\", \"#minecraft:raiders\"]}",
                Map.of("", "/properties"), SkinRule::parse);
    }

    /**
     * Checks that a schema and a codec have the same keys in each object of a file that has them all, but for the
     * {@code $schema} the schema names at the file's top. The file must match the schema and decode, and use every other key
     * the schema names in each object. Then a key put in that object that neither knows must be refused by both, and the
     * codec's error, which lists its keys, must list the schema's.
     *
     * @param objects each object in the file, by its JSON pointer, and where the schema names its keys
     */
    private static void assertSameKeys(String file, String full, Map<String, String> objects, Function<JsonElement, DataResult<?>> parse)
            throws IOException {
        JsonNode schema = MAPPER.readTree(SCHEMAS.resolve(file).toFile());
        JsonNode json = MAPPER.readTree(full);
        assertEquals(List.of(), errorsIn(file, json), file);
        DataResult<?> decoded = parse.apply(JsonParser.parseString(full));
        assertTrue(decoded.isSuccess(), () -> decoded.error().orElseThrow().message());
        for (Map.Entry<String, String> object : objects.entrySet()) {
            Set<String> named = new TreeSet<>();
            schema.at(object.getValue()).fieldNames().forEachRemaining(named::add);
            if (object.getKey().isEmpty()) {
                // The one key the schema has and the codec doesn't: the reloader takes $schema out of a file's top first.
                assertTrue(named.remove(DOLLAR_SCHEMA), file + " names $schema at its top");
            }
            assertFalse(named.isEmpty(), file + " names no keys at " + object.getValue());
            Set<String> used = new TreeSet<>();
            json.at(object.getKey()).fieldNames().forEachRemaining(used::add);
            assertEquals(named, used, "the file uses every key the schema names at '" + object.getKey() + "'");

            JsonNode wrong = json.deepCopy();
            ((ObjectNode) wrong.at(object.getKey())).put("zzz_not_a_key", 1);
            String path = object.getKey().isEmpty() ? "" : object.getKey().substring(1).replace('/', '.') + ".";
            assertEquals(path + "zzz_not_a_key: unknown key; the keys are " + String.join(", ", named),
                    parse.apply(JsonParser.parseString(wrong.toString())).error().orElseThrow().message(), file + " at '" + object.getKey() + "'");
            assertTrue(errorsIn(file, wrong).stream().anyMatch(e -> e.contains("zzz_not_a_key")),
                    file + " takes an unknown key at '" + object.getKey() + "'");
        }
    }

    @Test
    void theSkinSchemasAgreeWithTheCodecs() throws IOException {
        String box = "\"box\": {\"x\": 0, \"y\": 0, \"width\": 9, \"height\": 9, \"corner\": 3}";
        String tail = "\"tail\": {\"x\": 9, \"y\": 0, \"width\": 5, \"height\": 3}";
        String text = "\"text\": {\"color\": \"#202020\"}";
        String minimal = "{\"texture\": \"mypack:plain\", " + box + ", " + tail + ", " + text;
        List<String> skins = new ArrayList<>();
        skins.add(minimal + "}");
        // what is missing
        skins.add("{" + box + ", " + tail + ", " + text + "}");
        skins.add("{\"texture\": \"mypack:plain\", " + tail + ", " + text + "}");
        skins.add("{\"texture\": \"mypack:plain\", " + box + ", " + text + "}");
        skins.add("{\"texture\": \"mypack:plain\", " + box + ", " + tail + "}");
        skins.add(minimal.replace("\"color\": \"#202020\"", "\"light\": true") + "}");
        skins.add(minimal.replace(", \"corner\": 3", "") + "}");
        skins.add(minimal.replace("\"x\": 9, ", "") + "}");
        // numbers, which are whole and neither below their least nor above their most: 64 for the padding, the outline and
        // the tab's inset, 256 for a piece's width and height, and what an int holds for the rest. (Not null: Minecraft's
        // JSON reading takes a key whose value is null as left out, for the data files too, so the codec reads an optional
        // key's null as its default.)
        for (String number : List.of("-1", "0", "1", "4.5", "4.0", "\"4\"", "true", "64", "65", "256", "257", "2147483647", "2147483648",
                "3.0E10", "-3.0E10")) {
            skins.add(minimal.replace("\"x\": 0", "\"x\": " + number) + "}");
            skins.add(minimal.replace("\"width\": 5", "\"width\": " + number) + "}");
            skins.add(minimal.replace("\"height\": 9", "\"height\": " + number) + "}");
            skins.add(minimal.replace("\"corner\": 3", "\"corner\": " + number) + "}");
            skins.add(minimal + ", \"outline\": {\"left\": " + number + ", \"top\": 0, \"right\": 0, \"bottom\": 0}}");
            skins.add(minimal + ", \"outline\": " + number + "}");
            skins.add(minimal + ", \"padding\": " + number + "}");
            skins.add(minimal + ", \"padding\": {\"left\": 0, \"top\": 0, \"right\": 0, \"bottom\": " + number + "}}");
            skins.add(minimal.replace("\"height\": 3", "\"height\": 3, \"overlap\": " + number) + "}");
            skins.add(minimal + ", \"animation\": {\"frames\": " + number + "}}");
            skins.add(minimal + ", \"animation\": {\"frames\": 2, \"frame_time\": " + number + "}}");
            skins.add(minimal + ", \"reply\": {\"band\": " + number + "}}");
            skins.add(minimal + ", \"tab\": {\"x\": 0, \"y\": 0, \"width\": 5, \"height\": 5, \"corner\": 1, \"inset\": " + number + "}}");
        }
        // sides: a number, or all four sides
        skins.add(minimal + ", \"padding\": {\"left\": 1, \"top\": 2, \"right\": 3, \"bottom\": 4}}");
        skins.add(minimal + ", \"padding\": {\"left\": 1, \"top\": 2, \"right\": 3}}");
        skins.add(minimal + ", \"padding\": {}}");
        skins.add(minimal + ", \"padding\": [1, 2, 3, 4]}");
        // colours
        for (String color : List.of("\"#202020\"", "\"#80202020\"", "\"#aBcDeF\"", "\"202020\"", "\"#20202\"", "\"#2020202\"", "\"#GG2020\"",
                "\"#FF202020FF\"", "2105376", "\"\"")) {
            skins.add(minimal.replace("\"#202020\"", color) + "}");
            skins.add(minimal + ", \"tab\": {\"x\": 0, \"y\": 0, \"width\": 5, \"height\": 5, \"corner\": 1, \"text\": " + color + "}}");
        }
        // ids and names
        for (String id : List.of("\"mypack:barks/plain\"", "\"plain\"", "\"MyPack:plain\"", "\"mypack:\"", "\"\"", "\"my pack:plain\"", "1")) {
            skins.add(minimal.replace("\"mypack:plain\"", id) + "}");
        }
        for (String name : List.of("\"skin.mypack.plain\"", "\"\"", "\" \"", "1")) {
            skins.add(minimal + ", \"name\": " + name + "}");
        }
        // the shapes and the edges that have keys, and the parts in them
        for (String key : List.of("thought", "shout", "whisper", "speech", "spiky", "puffy", "wobbly", "droopy", "plain")) {
            skins.add(minimal + ", \"shapes\": {\"" + key + "\": {" + box + "}}}");
            skins.add(minimal + ", \"edges\": {\"" + key + "\": {" + tail + "}}}");
        }
        // a shape or an edge that draws nothing
        skins.add(minimal + ", \"shapes\": {\"whisper\": {}}}");
        skins.add(minimal + ", \"edges\": {\"wobbly\": {}}}");
        skins.add(minimal + ", \"shapes\": {\"thought\": {\"box\": {\"x\": 0}}}}");
        skins.add(minimal + ", \"edges\": {\"spiky\": {\"text\": {\"color\": \"#FFFFFF\"}}}}");
        skins.add(minimal + ", \"shapes\": []}");
        skins.add(minimal + ", \"reply\": {\"tail\": {\"x\": 9, \"y\": 0, \"width\": 5, \"height\": 3}}}");
        skins.add(minimal + ", \"player_choice\": 1}");
        skins.add(minimal + ", \"player_choice\": false}");
        skins.add("[]");
        for (String skin : skins) {
            assertAgree(SKIN, skin, SkinSpec::parse);
        }

        List<String> rules = new ArrayList<>();
        for (String entity : List.of("\"minecraft:villager\"", "\"villager\"", "\"#minecraft:raiders\"", "\"#raiders\"", "\"#\"", "\"\"",
                "\"##minecraft:raiders\"", "\"Minecraft:Villager\"", "\"minecraft:\"", "1")) {
            rules.add("{\"skin\": \"mypack:wood_sign\", \"entities\": [" + entity + "]}");
        }
        rules.add("{\"skin\": \"barks:parchment\", \"entities\": []}");
        rules.add("{\"skin\": \"mypack:wood_sign\"}");
        rules.add("{\"entities\": []}");
        rules.add("{\"skin\": \"MyPack:wood_sign\", \"entities\": []}");
        rules.add("{\"skin\": \"mypack:wood_sign\", \"entities\": \"minecraft:villager\"}");
        rules.add("{\"skin\": \"mypack:wood_sign\", \"entities\": [], \"enabled\": false}");
        for (String rule : rules) {
            assertAgree(SKIN_RULE, rule, SkinRule::parse);
        }
    }

    /** Checks that a schema and a codec agree on whether a file is right. */
    private static void assertAgree(String file, String json, Function<JsonElement, DataResult<?>> parse) throws IOException {
        DataResult<?> decoded = parse.apply(JsonParser.parseString(json));
        boolean schema = errorsIn(file, MAPPER.readTree(json)).isEmpty();
        assertEquals(decoded.isSuccess(), schema, () -> file + " " + json + ": the codec " + decoded.error().map(e -> "refuses it, " + e.message())
                .orElse("reads it") + "; the schema " + (schema ? "accepts" : "refuses") + " it");
    }
}
