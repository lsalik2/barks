package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The scene and conversation templates decode from files: the dojo, reactions, actions, roles and the rest. */
class TemplatesTest {
    /** The guide's example, which the test data pack copies. */
    static final Path DOJO = Path.of("docs/examples/data/mypack/barks/conversations/dojo.json");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static <T> T parse(Codec<T> codec, String json) {
        return codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
    }

    private static <T> String error(Codec<T> codec, String json) {
        DataResult<T> result = codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
        assertTrue(result.isError(), "expected an error, got " + result);
        return TemplateCodecs.readable(result.error().orElseThrow().message());
    }

    @Test
    void theDojoDecodes() throws IOException {
        ConversationTemplate dojo = parse(ConversationTemplate.CODEC, Files.readString(DOJO));
        assertEquals(List.of(new ConversationTemplate.StartChoice("greet", List.of())), dojo.start());
        assertEquals(List.of("sensei", "student"), dojo.roles().stream().map(RoleSpec.Named::name).toList());
        assertEquals(List.of("test", "explain", "goodbye"),
                dojo.moments().get("greet").replies().stream().map(reply -> reply.goTo().orElseThrow()).toList());
        assertEquals(new RoleSpec.Match(Optional.of("dojo_student"), Optional.of(Identifier.withDefaultNamespace("villager"))),
                dojo.roles().get(1).spec());
        TurnSpec heh = dojo.moments().get("explain").lines().get(1);
        assertEquals(Optional.of(BarkReaction.aside()), heh.reaction());
        assertEquals(Optional.of(BarkShape.WHISPER), heh.options().shape());
        assertEquals(List.of("function mypack:dojo/give_gear"),
                dojo.moments().get("greet").replies().getFirst().run().orElseThrow().commands());
        assertEquals(List.of("ready", "explain", "not_yet"), dojo.moments().get("greet").replies().stream().map(ReplySpec::id).toList(),
                "a reply's id is the one it names");
        assertEquals(RoleSpec.DEFAULT_SEARCH_DISTANCE, dojo.searchDistance());
    }

    private static TurnSpec line(String reaction) {
        return parse(TurnSpec.CODEC, "{\"role\": \"a\", \"text\": \"Hi\", \"reaction\": " + reaction + "}");
    }

    @Test
    void aReactionAsStringOrObject() {
        assertEquals(Optional.of(BarkReaction.aside()), line("\"aside\"").reaction());
        assertEquals(Optional.of(BarkReaction.cutIn(10)), line("{\"kind\": \"cut_in\", \"delay\": 10}").reaction());
        assertEquals(Optional.of(BarkReaction.shoutOver()), line("{\"kind\": \"shout_over\"}").reaction());
        assertEquals(Optional.of(BarkReaction.atSameTime()), line("\"at_same_time\"").reaction());
        String flinch = error(TurnSpec.CODEC, "{\"role\": \"a\", \"text\": \"Hi\", \"reaction\": {\"kind\": \"flinch\", \"delay\": 3}}");
        assertTrue(flinch.startsWith("reaction.delay: ") && flinch.contains("flinch"), flinch);
        String unknown = error(TurnSpec.CODEC, "{\"role\": \"a\", \"text\": \"Hi\", \"reaction\": \"cutin\"}");
        assertTrue(unknown.contains("cutin") && unknown.contains("cut_in"), unknown);
    }

    @Test
    void anActionAsStringOrList() {
        assertEquals(List.of("say hi"), parse(ActionSpec.CODEC, "\"say hi\"").commands());
        assertEquals(List.of("say a", "function x:y"), parse(ActionSpec.CODEC, "[\"/say a\", \"function x:y\"]").commands());
        assertTrue(error(ActionSpec.CODEC, "[]").contains("command"));
        assertTrue(error(ActionSpec.CODEC, "[\"say a\", \" \"]").startsWith("[1]: "));
    }

    @Test
    void eachKindOfRoleDecodes() {
        assertEquals(new RoleSpec.Match(Optional.of("t"), Optional.empty()), parse(RoleSpec.CODEC, "{\"tag\": \"t\"}"));
        assertEquals(new RoleSpec.Block(new net.minecraft.core.BlockPos(1, 2, 3)), parse(RoleSpec.CODEC, "{\"block\": [1, 2, 3]}"));
        assertEquals(new RoleSpec.Point(new net.minecraft.world.phys.Vec3(1.5, 2, 3)), parse(RoleSpec.CODEC, "{\"point\": [1.5, 2, 3]}"));
        assertEquals(new RoleSpec.Screen(0.25f, 0.75f), parse(RoleSpec.CODEC, "{\"screen\": [0.25, 0.75]}"));
        assertTrue(error(RoleSpec.CODEC, "{}").contains("tag"));
        assertTrue(error(RoleSpec.CODEC, "{\"tag\": \"t\", \"block\": [1, 2, 3]}").contains("block"));
        assertTrue(error(RoleSpec.CODEC, "{\"screen\": [0.5, 2]}").startsWith("screen: "));
        assertTrue(error(RoleSpec.CODEC, "{\"tagg\": \"t\"}").startsWith("tagg: unknown key"));
    }

    @Test
    void anInterruptionDecodes() {
        InterruptionSpec spec = parse(InterruptionSpec.CODEC,
                "{\"line\": {\"pause\": 30}, \"say\": {\"text\": \"Ow!\", \"shape\": \"shout\"}, \"then\": \"end\"}");
        assertEquals(net.slk.barks.api.BarkInterruption.pause(30), spec.line());
        assertEquals(Optional.empty(), spec.say().orElseThrow().role());
        assertEquals(Optional.of(BarkShape.SHOUT), spec.say().orElseThrow().options().shape());
        assertTrue(spec.ends());
        assertEquals(net.slk.barks.api.BarkInterruption.cutOff(), parse(InterruptionSpec.CODEC, "{\"line\": \"cut_off\"}").line());
        assertTrue(error(InterruptionSpec.CODEC, "{\"say\": {\"text\": \"Ow!\", \"pause_before\": 3}}").startsWith("say.pause_before: "));
    }

    @Test
    void aSceneDecodes() {
        SceneTemplate scene = parse(SceneTemplate.CODEC, """
                {"roles": {"a": {"tag": "a"}, "b": {"point": [0, 64, 0]}},
                 "steps": [{"role": "a", "text": "Well?"},
                           {"wait": "answer", "timeout": 60, "replies": [{"text": "Fine.", "id": "fine"}], "replies_under": "b"},
                           {"role": "b", "text": "Good.", "pause_before": 10}],
                 "audience": "player", "interrupt_when_hurt": true}""");
        assertEquals(3, scene.steps().size());
        SceneTemplate.Step.Wait wait = (SceneTemplate.Step.Wait) scene.steps().get(1);
        assertEquals("answer", wait.name());
        assertEquals(java.util.OptionalInt.of(60), wait.timeout());
        assertEquals("fine", wait.replies().getFirst().id());
        assertEquals(Optional.of("b"), wait.repliesUnder());
        assertEquals(10, ((SceneTemplate.Step.Line) scene.steps().get(2)).turn().pauseBefore());
        assertEquals(SceneTemplate.Audience.PLAYER, scene.audience());
        assertTrue(scene.interruptWhenHurt());
    }

    /** No emotion or voice defined, which the files here don't name. */
    private static final BarksDataLoader.Known NOTHING_DEFINED = new BarksDataLoader.Known(Set.of(), Set.of());

    /** What the loader's checks find wrong with a conversation once it decodes, as {@code <field path>: <message>}. */
    private static Optional<String> conversationProblem(String json) {
        return TemplateChecks.conversation(parse(ConversationTemplate.CODEC, json), NOTHING_DEFINED);
    }

    @Test
    void startIsANameOrChoices() {
        String moments = "\"moments\": {\"again\": {}, \"greet\": {}}";
        ConversationTemplate one = parse(ConversationTemplate.CODEC, "{\"start\": \"greet\", " + moments + "}");
        assertEquals(List.of(new ConversationTemplate.StartChoice("greet", List.of())), one.start());
        ConversationTemplate two = parse(ConversationTemplate.CODEC,
                "{\"start\": [{\"moment\": \"again\", \"checks\": [{\"met\": true}]}, \"greet\"], " + moments + "}");
        assertEquals(List.of(new ConversationTemplate.StartChoice("again", List.of(new CheckSpec.Met(true, Optional.empty()))),
                new ConversationTemplate.StartChoice("greet", List.of())), two.start());
        assertEquals(Optional.empty(), TemplateChecks.conversation(two, NOTHING_DEFINED));
        assertTrue(error(ConversationTemplate.CODEC, "{\"start\": [], " + moments + "}").startsWith("start: "));
        assertTrue(error(ConversationTemplate.CODEC, "{\"start\": [{\"checks\": []}], " + moments + "}").startsWith("start[0].moment: "));
        assertEquals(Optional.of("start[0].moment: there's no moment \"agian\"; the moments are again, greet"), conversationProblem(
                "{\"start\": [{\"moment\": \"agian\", \"checks\": [{\"met\": true}]}, \"greet\"], " + moments + "}"));
    }

    @Test
    void theLastStartChoiceIsUnchecked() {
        Optional<String> problem = conversationProblem("{\"start\": [{\"moment\": \"again\", \"checks\": [{\"met\": true}]}], "
                + "\"moments\": {\"again\": {}}}");
        assertTrue(problem.orElse("").startsWith("start[0].checks: ") && problem.get().contains("last"), problem.toString());
        assertEquals(Optional.empty(), conversationProblem("{\"start\": [{\"moment\": \"again\"}], \"moments\": {\"again\": {}}}"),
                "a last choice written as an object, without checks, is fine");
    }

    @Test
    void lineChecksOnlyOnMomentLines() {
        String checked = "{\"role\": \"player\", \"text\": \"Hm\", \"checks\": [{\"met\": true}]}";
        assertEquals(Optional.empty(), conversationProblem("{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [" + checked + "]}}}"));
        Optional<String> reply = conversationProblem("{\"start\": \"a\", \"moments\": {\"a\": {\"lines\": [{\"role\": \"player\", "
                + "\"text\": \"Hi\"}], \"replies\": [{\"id\": \"go\", \"text\": \"Go\", \"end\": true, \"lines\": [" + checked + "]}]}}}");
        assertTrue(reply.orElse("").startsWith("moments.a.replies[0].lines[0].checks: "), reply.toString());
        SceneTemplate scene = parse(SceneTemplate.CODEC, "{\"steps\": [" + checked + "]}");
        Optional<String> step = TemplateChecks.scene(scene, NOTHING_DEFINED);
        assertTrue(step.orElse("").startsWith("steps[0].checks: "), step.toString());
    }

    @Test
    void onEndTakesAnActionOrAnObject() {
        assertEquals(new EndSpec(Optional.of(new ActionSpec(List.of("say hi"))), List.of(), List.of()),
                parse(EndSpec.CODEC, "\"say hi\""));
        assertEquals(new EndSpec(Optional.of(new ActionSpec(List.of("say hi"))),
                        List.of(new MarkRef(Identifier.fromNamespaceAndPath("a", "b"), false, Optional.empty())), List.of()),
                parse(EndSpec.CODEC, "{\"run\": \"say hi\", \"set_marks\": [\"a:b\"]}"));
        ConversationTemplate ends = parse(ConversationTemplate.CODEC, """
                {"start": "a", "moments": {"a": {}},
                 "on_end": {"finished": "say hi", "player_left": {"clear_marks": [{"mark": "a:b", "shared": true}]}}}""");
        assertEquals(new EndSpec(Optional.empty(), List.of(), List.of(new MarkRef(Identifier.fromNamespaceAndPath("a", "b"), true,
                Optional.empty()))), ends.onEnd().get(net.slk.barks.api.BarkOutcome.PLAYER_LEFT));
        assertTrue(error(EndSpec.CODEC, "{\"rn\": \"say hi\"}").startsWith("rn: unknown key"));
    }

    /** Every conversation and scene file of the test pack and the guide's examples. */
    private static List<Path> templateFiles() throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path root : List.of(Path.of("src/gametest/resources/data"), Path.of("docs/examples/data"))) {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(file -> file.toString().endsWith(".json"))
                        .filter(file -> file.getParent().endsWith("conversations") || file.getParent().endsWith("scenes"))
                        .sorted()
                        .forEach(files::add);
            }
        }
        return files;
    }

    @Test
    void oldFilesStillDecode() throws IOException {
        List<Path> files = templateFiles();
        assertTrue(files.size() >= 4, "the test pack's and the guide's dojo and banter, got " + files);
        for (Path file : files) {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (file.getParent().endsWith("scenes")) {
                parse(SceneTemplate.CODEC, json.toString());
                continue;
            }
            ConversationTemplate conversation = parse(ConversationTemplate.CODEC, json.toString());
            if (!json.get("start").isJsonPrimitive()) {
                continue; // a 0.13 file, with start choices
            }
            assertEquals(List.of(new ConversationTemplate.StartChoice(json.get("start").getAsString(), List.of())), conversation.start(),
                    file + ": a start of one name is one choice, with no checks");
            JsonObject onEnd = json.has("on_end") ? json.getAsJsonObject("on_end") : new JsonObject();
            assertEquals(onEnd.size(), conversation.onEnd().size(), file.toString());
            conversation.onEnd().forEach((outcome, end) -> assertEquals(new EndSpec(Optional.of(parse(ActionSpec.CODEC,
                    onEnd.get(outcome.name().toLowerCase(java.util.Locale.ROOT)).toString())), List.of(), List.of()), end,
                    file + ": an ending's action is its run, with no marks"));
        }
    }

    @Test
    void anUnknownKeyInALineNamesItsPath() {
        String problem = error(ConversationTemplate.CODEC, """
                {"start": "a", "moments": {"a": {"lines": [{"role": "x", "text": "Hi"}, {"role": "x", "text": "Hi", "emotoin": "barks:sad"}]}}}""");
        assertTrue(problem.startsWith("moments.a.lines[1].emotoin: unknown key"), problem);
        assertTrue(problem.contains("emotion"), "it lists the keys a line has: " + problem);
    }
}
