package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.ToIntFunction;
import net.slk.barks.core.markup.ValueTags.Shown;
import net.slk.barks.core.markup.ValueTags.Use;
import net.slk.barks.core.markup.ValueTags.ValueTag;
import org.junit.jupiter.api.Test;

class ValueTagsTest {
    private static final ValueRef DIAMONDS = new ValueRef.Count("minecraft:diamond");
    private static final ValueRef ZOMBIE_KILLS = new ValueRef.Stat("minecraft:killed", "minecraft:zombie");
    private static final ValueRef IRON_MINED = new ValueRef.Stat("minecraft:mined", "minecraft:iron_ore");
    private static final ValueRef PROGRESS = new ValueRef.Score("quest_progress");
    private static final String NETHER = "minecraft:story/enter_the_nether";

    private static Optional<ValueTag> tag(ValueRef ref, Use use) {
        return Optional.of(new ValueTag(ref, use, OptionalLong.empty()));
    }

    private static Optional<ValueTag> tag(ValueRef ref, Use use, long goal) {
        return Optional.of(new ValueTag(ref, use, OptionalLong.of(goal)));
    }

    private static ValueTag inline() {
        return new ValueTag(DIAMONDS, Use.INLINE, OptionalLong.empty());
    }

    private static ValueTag inline(long goal) {
        return new ValueTag(DIAMONDS, Use.INLINE, OptionalLong.of(goal));
    }

    private static ValueTag task(long goal) {
        return new ValueTag(DIAMONDS, Use.TASK, OptionalLong.of(goal));
    }

    private static ValueTag modTask() {
        return new ValueTag(new ValueRef.Mod("synergy:rift_boss"), Use.TASK, OptionalLong.empty());
    }

    private static ValueTag title() {
        return new ValueTag(new ValueRef.Title(NETHER), Use.TITLE, OptionalLong.empty());
    }

    @Test
    void eachTagReadsToItsRef() {
        assertEquals(tag(new ValueRef.Player(), Use.INLINE), ValueTags.read("player", false));
        assertEquals(tag(DIAMONDS, Use.INLINE), ValueTags.read("count:minecraft:diamond", false));
        assertEquals(tag(DIAMONDS, Use.INLINE, 3), ValueTags.read("count:minecraft:diamond:3", false));
        assertEquals(tag(ZOMBIE_KILLS, Use.INLINE), ValueTags.read("kills:minecraft:zombie", false));
        assertEquals(tag(ZOMBIE_KILLS, Use.INLINE, 10), ValueTags.read("kills:minecraft:zombie:10", false));
        assertEquals(tag(IRON_MINED, Use.INLINE), ValueTags.read("stat:minecraft:mined:minecraft:iron_ore", false));
        assertEquals(tag(IRON_MINED, Use.INLINE, 20), ValueTags.read("stat:minecraft:mined:minecraft:iron_ore:20", false));
        assertEquals(tag(PROGRESS, Use.INLINE), ValueTags.read("score:quest_progress", false));
        assertEquals(tag(PROGRESS, Use.INLINE, 5), ValueTags.read("score:quest_progress:5", false));
        assertEquals(tag(new ValueRef.Level(), Use.INLINE), ValueTags.read("level", false));
        assertEquals(tag(new ValueRef.Level(), Use.INLINE, 30), ValueTags.read("level:30", false));
        assertEquals(tag(new ValueRef.Mod("synergy:fruit_restock"), Use.INLINE), ValueTags.read("value:synergy:fruit_restock", false));
        assertEquals(tag(new ValueRef.Title(NETHER), Use.TITLE), ValueTags.read("achievement:" + NETHER, true));
        assertEquals(tag(new ValueRef.Count("synergy:rift_stone"), Use.TASK, 5), ValueTags.read("task:count:synergy:rift_stone:5", false));
        assertEquals(tag(ZOMBIE_KILLS, Use.TASK, 10), ValueTags.read("task:kills:minecraft:zombie:10", false));
        assertEquals(tag(IRON_MINED, Use.TASK, 20), ValueTags.read("task:stat:minecraft:mined:minecraft:iron_ore:20", false));
        assertEquals(tag(PROGRESS, Use.TASK, 5), ValueTags.read("task:score:quest_progress:5", false));
        assertEquals(tag(new ValueRef.Level(), Use.TASK, 30), ValueTags.read("task:level:30", false));
        assertEquals(tag(new ValueRef.Advancement(NETHER), Use.TASK), ValueTags.read("task:achievement:" + NETHER, false));
        assertEquals(tag(new ValueRef.Mod("synergy:rift_boss"), Use.TASK), ValueTags.read("task:synergy:rift_boss", false));
    }

    @Test
    void taskFormsReadInOrder() {
        assertEquals(tag(DIAMONDS, Use.TASK, 5), ValueTags.read("task:count:minecraft:diamond:5", false));
        assertEquals(tag(new ValueRef.Mod("barks_test:rift_boss"), Use.TASK), ValueTags.read("task:barks_test:rift_boss", false));
    }

    @Test
    void aModValueWinsOverABuiltInCountedFormOfTheSameName() {
        // As if a later Barks counted a fact named mymod, outside the reserved names, with one part after it, as score has.
        ToIntFunction<String> facts = fact -> switch (fact) {
            case "mymod" -> 1;
            case "level" -> 0;
            default -> -1;
        };
        assertEquals(tag(new ValueRef.Mod("mymod:things"), Use.TASK), ValueTags.readTask("task:mymod:things".split(":", -1), facts));
        assertEquals(tag(new ValueRef.Level(), Use.TASK, 30), ValueTags.readTask("task:level:30".split(":", -1), facts),
                "a reserved name keeps its counted form");
    }

    @Test
    void aCountedTaskNeedsAGoal() {
        assertEquals(Optional.empty(), ValueTags.read("task:count:minecraft:diamond", false));
        assertEquals(Optional.empty(), ValueTags.read("task:level", false));
    }

    @Test
    void aGoalMustBeAWholeNumberFromOne() {
        for (String goal : List.of("0", "-3", "5x", "9999999999999999999")) {
            assertEquals(Optional.empty(), ValueTags.read("count:minecraft:diamond:" + goal, false), goal);
        }
    }

    @Test
    void anItemWithoutANamespaceIsBroken() {
        assertEquals(Optional.empty(), ValueTags.read("count:diamond", false));
    }

    @Test
    void anObjectiveNameMayHoldDotsPlusesAndMinuses() {
        assertEquals(tag(new ValueRef.Score("quest.stage-2+"), Use.INLINE, 5), ValueTags.read("score:quest.stage-2+:5", false));
    }

    @Test
    void onlyTheTitleClosesItself() {
        assertEquals(tag(new ValueRef.Title(NETHER), Use.TITLE), ValueTags.read("achievement:" + NETHER, true));
        assertEquals(Optional.empty(), ValueTags.read("player", true));
        assertEquals(Optional.empty(), ValueTags.read("achievement:" + NETHER, false));
    }

    @Test
    void keysRoundTrip() {
        List<ValueRef> refs = List.of(new ValueRef.Player(), DIAMONDS, IRON_MINED, new ValueRef.Score("quest.stage-2+"),
                new ValueRef.Level(), new ValueRef.Advancement(NETHER), new ValueRef.Title(NETHER),
                new ValueRef.Mod("synergy:fruit_restock"));
        for (ValueRef ref : refs) {
            assertEquals(Optional.of(ref), ValueRef.fromKey(ref.key()), ref.key());
        }
        assertEquals(Optional.empty(), ValueRef.fromKey("nonsense"));
    }

    @Test
    void shownFollowsTheTable() {
        List<StyledRun<String>> runs = List.of(new StyledRun<>("Ann", "s"));
        Shown<String> tick = new Shown.Mark<>("✔", NamedColor.GREEN);
        Shown<String> circle = new Shown.Mark<>("○", NamedColor.GRAY);
        Shown<String> asText = new Shown.AsText<>();
        Shown<String> unknown = new Shown.Unknown<>();

        // inline
        assertEquals(new Shown.Runs<>(runs), ValueTags.shown(inline(), new Filled.Text<>(runs)));
        assertEquals(new Shown.Letters<String>("12345"), ValueTags.shown(inline(), new Filled.Number<String>(12345, false)));
        assertEquals(new Shown.Letters<String>("1:04:32"), ValueTags.shown(inline(), new Filled.Number<String>(3872, true)));
        assertEquals(new Shown.Letters<String>("2/3"), ValueTags.shown(inline(3), new Filled.Number<String>(2, false)));
        assertEquals(new Shown.Letters<String>("3/3"), ValueTags.shown(inline(3), new Filled.Number<String>(7, false)));
        assertEquals(new Shown.Letters<String>("0:30/1:00"), ValueTags.shown(inline(60), new Filled.Number<String>(30, true)));
        assertEquals(new Shown.Letters<String>("2/5"), ValueTags.shown(inline(), new Filled.Progress<String>(2, 5)));
        assertEquals(new Shown.Letters<String>("5/5"), ValueTags.shown(inline(), new Filled.Progress<String>(7, 5)));
        assertEquals(new Shown.Ticking<String>(5440), ValueTags.shown(inline(), new Filled.Countdown<String>(5440)));
        assertEquals(asText, ValueTags.shown(inline(), new Filled.Done<String>(true)));

        // task
        assertEquals(tick, ValueTags.shown(task(5), new Filled.Number<String>(5, false)));
        assertEquals(new Shown.Mark<String>("2/5", NamedColor.YELLOW), ValueTags.shown(task(5), new Filled.Number<String>(2, false)));
        assertEquals(new Shown.Mark<String>("0/5", NamedColor.YELLOW), ValueTags.shown(modTask(), new Filled.Progress<String>(0, 5)));
        assertEquals(tick, ValueTags.shown(modTask(), new Filled.Progress<String>(5, 5)));
        assertEquals(tick, ValueTags.shown(modTask(), new Filled.Done<String>(true)));
        assertEquals(circle, ValueTags.shown(modTask(), new Filled.Done<String>(false)));
        assertEquals(circle, ValueTags.shown(modTask(), new Filled.Missing<String>()));
        assertEquals(asText, ValueTags.shown(modTask(), new Filled.Text<>(runs)));
        assertEquals(asText, ValueTags.shown(modTask(), new Filled.Countdown<String>(5440)));
        assertEquals(asText, ValueTags.shown(modTask(), new Filled.Number<String>(3, false)), "a number needs the tag's goal");

        // title
        assertEquals(new Shown.Runs<>(runs), ValueTags.shown(title(), new Filled.Text<>(runs)));
        assertEquals(asText, ValueTags.shown(title(), new Filled.Number<String>(3, false)));
        assertEquals(asText, ValueTags.shown(title(), new Filled.Done<String>(true)));
        assertEquals(unknown, ValueTags.shown(title(), new Filled.Missing<String>()));

        // any
        assertEquals(unknown, ValueTags.shown(inline(), new Filled.Missing<String>()));
        assertEquals(asText, ValueTags.shown(inline(), new Filled.Broken<String>()));
        assertEquals(asText, ValueTags.shown(task(5), new Filled.Broken<String>()));
        assertEquals(new Shown.Letters<String>(NETHER), ValueTags.shown(title(), new Filled.Broken<String>()),
                "a title with no titled advancement shows the advancement's id");
    }

    @Test
    void aCountPastItsGoalShowsTheGoal() {
        ValueTag count = ValueTags.read("count:minecraft:diamond:3", false).orElseThrow();
        assertEquals(new Shown.Letters<String>("3/3"), ValueTags.shown(count, new Filled.Number<String>(7, false)));
        ValueTag task = ValueTags.read("task:count:minecraft:diamond:3", false).orElseThrow();
        assertEquals(new Shown.Mark<String>("✔", NamedColor.GREEN), ValueTags.shown(task, new Filled.Number<String>(7, false)));
    }
}
