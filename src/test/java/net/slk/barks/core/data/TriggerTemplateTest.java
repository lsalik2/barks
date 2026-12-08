package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A trigger file's codec: what one file can say alone. */
class TriggerTemplateTest {
    private static final String WHO = "\"who\": {\"tag\": \"smith\"}";
    private static final String TALK = "\"conversation\": \"a:b\"";
    private static final String LINES = "\"lines\": [{\"text\": \"Hm.\"}]";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static DataResult<TriggerTemplate> decode(String json) {
        return TriggerTemplate.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    private static TriggerTemplate loads(String json) {
        DataResult<TriggerTemplate> result = decode(json);
        assertTrue(result.error().isEmpty(), () -> result.error().get().message());
        return result.getOrThrow();
    }

    /** Decodes a file that is wrong, and gives the error. */
    private static String problem(String json) {
        return decode(json).error().orElseThrow(() -> new AssertionError("no problem: " + json)).message();
    }

    @Test
    void theDefaultEventIsRightClick() {
        TriggerTemplate trigger = loads("{" + WHO + ", " + TALK + "}");
        assertEquals(TriggerOn.RIGHT_CLICK, trigger.on());
        assertEquals(Optional.of("smith"), trigger.who().orElseThrow().tag());
        assertEquals(Optional.of(Identifier.parse("a:b")), trigger.conversation());
        assertEquals(0, trigger.priority());
        assertTrue(trigger.sneakSkips() && !trigger.once() && !trigger.shared() && !trigger.handOff() && trigger.enabled());
    }

    @Test
    void everyFieldReads() {
        TriggerTemplate trigger = loads("""
                {"on": "idle", "who": {"tag": "chatty", "type": "minecraft:villager"}, "lines": [
                   {"text": "Nice day.", "shape": "thought"}, {"text": "Hm."}],
                 "priority": 3, "wait": "30s", "shared": true, "distance": 8, "every": "2m"}""");
        assertEquals(TriggerOn.IDLE, trigger.on());
        assertEquals(2, trigger.lines().orElseThrow().size());
        assertEquals(1, loads("{" + WHO + ", \"lines\": [{\"text\": \"Hm.\", \"checks\": [{\"met\": true}]}]}").lines().orElseThrow()
                .getFirst().checks().size(), "a line's checks read");
        assertEquals(Optional.of(600L), trigger.waitTicks());
        assertEquals(Optional.of(2400L), trigger.every());
        assertEquals(3, trigger.priority());
        assertEquals(8, trigger.distance());
        assertTrue(trigger.shared());
    }

    @Test
    void theDistanceDefaultsToTheEventsOwn() {
        assertEquals(5, loads("{\"on\": \"near\", " + WHO + ", " + TALK + "}").distance());
        assertEquals(16, loads("{" + WHO + ", " + TALK + "}").distance());
        assertEquals(16, loads("{\"on\": \"nightfall\", " + WHO + ", " + LINES + "}").distance());
        assertEquals(12, loads("{\"on\": \"near\", \"distance\": 12, " + WHO + ", " + TALK + "}").distance());
    }

    @Test
    void exactlyOnePlay() {
        String none = problem("{" + WHO + "}");
        assertTrue(none.contains("conversation") && none.contains("scene") && none.contains("lines"), none);
        String both = problem("{" + WHO + ", " + TALK + ", " + LINES + "}");
        assertTrue(both.contains("exactly one"), both);
        assertTrue(problem("{" + WHO + ", " + TALK + ", \"scene\": \"a:c\"}").contains("exactly one"));
        loads("{" + WHO + ", \"scene\": \"a:c\"}");
        loads("{" + WHO + ", " + LINES + "}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"on\": \"near\", \"every\": \"30s\", \"who\": {\"tag\": \"a\"}, \"lines\": [{\"text\": \"x\"}]} | every",
            "{\"on\": \"place\", \"place\": {}, \"hand_off\": true, \"lines\": [{\"text\": \"x\"}]} | hand_off",
            "{\"on\": \"place\", \"place\": {}, \"sneak_skips\": false, \"lines\": [{\"text\": \"x\"}]} | sneak_skips",
            "{\"on\": \"idle\", \"every\": \"30s\", \"place\": {}, \"who\": {\"tag\": \"a\"}, \"lines\": [{\"text\": \"x\"}]} | place",
            "{\"on\": \"idle\", \"who\": {\"tag\": \"a\"}, \"lines\": [{\"text\": \"x\"}]} | every",
            "{\"on\": \"place\", \"lines\": [{\"text\": \"x\"}], \"speaker\": \"player\"} | place",
            "{\"on\": \"advancement\", \"lines\": [{\"text\": \"x\"}]} | advancement",
            "{\"on\": \"event\", \"lines\": [{\"text\": \"x\"}]} | event",
            "{\"on\": \"event\", \"event\": \"a:b\", \"advancement\": \"a:b\", \"lines\": [{\"text\": \"x\"}]} | advancement"})
    void fieldsBelongToTheirEvent(String json, String field) {
        String problem = problem(json);
        assertTrue(problem.startsWith(field + ": "), problem);
    }

    @Test
    void playerlessEventsRefusePlayerThings() {
        String base = "\"on\": \"idle\", \"every\": \"30s\", " + WHO;
        assertTrue(problem("{" + base + ", " + LINES + ", \"checks\": [{\"met\": true}]}").startsWith("checks: "));
        assertTrue(problem("{" + base + ", " + LINES + ", \"once\": true}").startsWith("once: "));
        assertTrue(problem("{" + base + ", " + TALK + "}").startsWith("conversation: "));
        loads("{" + base + ", \"scene\": \"a:c\", \"wait\": \"1m\"}");
        loads("{" + base + ", " + LINES + "}");
    }

    /** A line's checks could never hold on an event with no player, so the line could never be picked: they are refused too. */
    @Test
    void playerlessEventsRefuseChecksOnTheirLines() {
        for (String on : List.of("\"on\": \"idle\", \"every\": \"30s\"", "\"on\": \"nightfall\"", "\"on\": \"daybreak\"",
                "\"on\": \"rain_starts\"", "\"on\": \"rain_stops\"")) {
            String problem = problem("{" + on + ", " + WHO + ", \"lines\": [{\"text\": \"Hm.\"}, {\"text\": \"Ah.\", \"checks\": "
                    + "[{\"met\": true}]}]}");
            assertTrue(problem.startsWith("lines[1].checks: ") && problem.contains("never has a player"), problem);
            loads("{" + on + ", " + WHO + ", \"lines\": [{\"text\": \"Hm.\"}, {\"text\": \"Ah.\", \"checks\": []}]}");
        }
        loads("{\"on\": \"hurt\", " + WHO + ", \"lines\": [{\"text\": \"Ow.\", \"checks\": [{\"met\": true}]}]}");
    }

    /** The messages name an event with the article English gives it: "an idle trigger", "a near trigger". */
    @Test
    void anEventIsNamedWithItsArticle() {
        assertEquals("an idle", TriggerOn.IDLE.withArticle());
        assertEquals("an advancement", TriggerOn.ADVANCEMENT.withArticle());
        assertEquals("an event", TriggerOn.EVENT.withArticle());
        assertEquals("a near", TriggerOn.NEAR.withArticle());
        assertEquals("a right_click", TriggerOn.RIGHT_CLICK.withArticle());
        String every = problem("{\"on\": \"near\", \"every\": \"30s\", " + WHO + ", " + LINES + "}");
        assertEquals("every: only an idle trigger has every, not near", every);
        String advancement = problem("{\"on\": \"near\", \"advancement\": \"a:b\", " + WHO + ", " + LINES + "}");
        assertEquals("advancement: only an advancement trigger has advancement, not near", advancement);
        String event = problem("{\"on\": \"hurt\", \"event\": \"a:b\", " + WHO + ", " + LINES + "}");
        assertEquals("event: only an event trigger has event, not hurt", event);
        String place = problem("{" + WHO + ", \"place\": {}, " + LINES + "}");
        assertEquals("place: only a place trigger has place, not right_click", place);
        String who = problem("{\"on\": \"idle\", \"every\": \"5s\", " + LINES + "}");
        assertTrue(who.startsWith("who: an idle trigger is about an NPC"), who);
        String near = problem("{\"on\": \"near\", " + LINES + "}");
        assertTrue(near.startsWith("who: a near trigger is about an NPC"), near);
    }

    @Test
    void deathPlaysOnlyLines() {
        String death = "\"on\": \"death\", " + WHO;
        assertTrue(problem("{" + death + ", " + TALK + "}").startsWith("conversation: "));
        assertTrue(problem("{" + death + ", \"scene\": \"a:c\"}").startsWith("scene: "));
        loads("{" + death + ", " + LINES + ", \"checks\": [{\"holding\": \"minecraft:stick\"}]}");
    }

    @Test
    void aPlaceIsALocationPredicate() {
        TriggerTemplate trigger = loads("""
                {"on": "place", "lines": [{"text": "The ruins."}], "speaker": {"screen": [0.5, 0.2]},
                 "place": {"position": {"x": {"min": 0, "max": 10}}, "dimension": "minecraft:overworld"}}""");
        assertTrue(trigger.place().isPresent());
        assertTrue(problem("{\"on\": \"place\", \"lines\": [{\"text\": \"x\"}], \"place\": {\"dimension\": 4}}").startsWith("place: "));
    }

    @Test
    void speakerOnlyWithoutWho() {
        String place = "\"on\": \"place\", \"place\": {}, " + LINES;
        assertTrue(problem("{" + place + ", \"speaker\": \"player\", " + WHO + "}").startsWith("speaker: "));
        assertTrue(problem("{" + WHO + ", " + LINES + ", \"speaker\": \"player\"}").startsWith("speaker: "));
        assertTrue(problem("{\"on\": \"place\", \"place\": {}, \"scene\": \"a:c\", \"speaker\": \"player\"}").startsWith("speaker: "));
        assertInstanceOf(SpeakerSpec.ThePlayer.class, loads("{" + place + ", \"speaker\": \"player\"}").speaker().orElseThrow());
        SpeakerSpec screen = loads("{" + place + ", \"speaker\": {\"screen\": [0.5, 0.2]}}").speaker().orElseThrow();
        assertEquals(new RoleSpec.Screen(0.5f, 0.2f), assertInstanceOf(SpeakerSpec.Fixed.class, screen).role());
        loads("{\"on\": \"event\", \"event\": \"a:b\", " + LINES + ", \"speaker\": {\"point\": [1, 2, 3]}}");
        assertTrue(problem("{" + place + ", \"speaker\": {\"tag\": \"smith\"}}").startsWith("speaker: "));
        assertTrue(problem("{" + place + ", \"speaker\": \"nobody\"}").startsWith("speaker: "));
    }

    @Test
    void aPlacesLinesNeedASpeakerButAnEventsDoNot() {
        assertTrue(problem("{\"on\": \"place\", \"place\": {}, " + LINES + "}").startsWith("speaker: "));
        loads("{\"on\": \"place\", \"place\": {}, " + LINES + ", \"speaker\": \"player\"}");
        loads("{\"on\": \"place\", \"place\": {}, " + LINES + ", " + WHO + "}");
        loads("{\"on\": \"event\", \"event\": \"a:b\", " + LINES + "}");
    }

    /** An advancement has no speaker, so its lines need who: nothing else could say them. */
    @Test
    void anAdvancementsLinesNeedWho() {
        String advancement = "\"on\": \"advancement\", \"advancement\": \"minecraft:story/mine_stone\", ";
        String problem = problem("{" + advancement + LINES + "}");
        assertTrue(problem.startsWith("who: "), problem);
        loads("{" + advancement + LINES + ", " + WHO + "}");
        loads("{" + advancement + "\"scene\": \"a:c\"}");
    }

    @Test
    void anIdleIntervalIsAboveZero() {
        String idle = "{\"on\": \"idle\", " + WHO + ", " + LINES + ", \"every\": ";
        assertTrue(problem(idle + "\"0s\"}").startsWith("every: "));
        assertTrue(problem(idle + "\"0t\"}").startsWith("every: "));
        loads(idle + "\"1t\"}");
        loads("{" + WHO + ", " + TALK + ", \"wait\": \"0s\"}");
    }

    @Test
    void whoNeverMatchesAPlayer() {
        assertTrue(problem("{\"who\": {\"type\": \"minecraft:player\"}, " + TALK + "}").startsWith("who.type: "));
        assertTrue(problem("{\"who\": {\"block\": [1, 2, 3]}, " + TALK + "}").startsWith("who: "));
    }

    @Test
    void anNpcEventNeedsAWhoOrARole() {
        assertTrue(problem("{" + TALK + "}").startsWith("who: "));
        loads("{" + TALK + ", \"role\": \"smith\"}");
        assertTrue(problem("{" + WHO + ", " + LINES + ", \"role\": \"smith\"}").startsWith("role: "), "lines have no roles");
        loads("{\"on\": \"place\", \"place\": {}, " + TALK + "}");
    }

    @Test
    void aFileSwitchingATriggerOffIsReadForNothingElse() {
        TriggerTemplate off = loads("{\"enabled\": false}");
        assertTrue(!off.enabled());
        assertTrue(!loads("{\"enabled\": false, \"on\": \"nonsense\"}").enabled());
        assertTrue(problem("{\"enabled\": 3}").startsWith("enabled: "));
    }

    @Test
    void unknownKeysAndEventsNameThemselves() {
        assertTrue(problem("{" + WHO + ", " + TALK + ", \"wiat\": \"3s\"}").startsWith("wiat: "));
        String event = problem("{\"on\": \"clap\", " + WHO + ", " + TALK + "}");
        assertTrue(event.startsWith("on: ") && event.contains("right_click") && event.contains("clap"), event);
        assertTrue(problem("{" + WHO + ", " + TALK + ", \"wait\": \"3\"}").startsWith("wait: "));
        assertTrue(problem("{" + WHO + ", \"lines\": []}").startsWith("lines: "));
        assertTrue(problem("[]").contains("a trigger is an object"));
    }

    @Test
    void theEventsKnowWhoHasAPlayer() {
        assertTrue(TriggerOn.RIGHT_CLICK.alwaysHasPlayer() && TriggerOn.EVENT.alwaysHasPlayer());
        assertTrue(!TriggerOn.HURT.alwaysHasPlayer() && TriggerOn.HURT.mayHavePlayer() && TriggerOn.DEATH.mayHavePlayer());
        assertTrue(!TriggerOn.IDLE.mayHavePlayer() && !TriggerOn.RAIN_STOPS.mayHavePlayer());
        assertEquals(12, TriggerOn.values().length);
        assertEquals(List.of("right_click", "near", "place", "hurt", "death", "idle", "nightfall", "daybreak", "rain_starts",
                "rain_stops", "advancement", "event"), java.util.Arrays.stream(TriggerOn.values()).map(TriggerOn::jsonName).toList());
    }
}
