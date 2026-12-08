package net.slk.barks.core.trigger;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.advancements.predicates.LocationPredicate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkTrigger;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.CheckSpec;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.DataProblems;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.SpeakerSpec;
import net.slk.barks.core.data.TriggerLine;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.data.TriggerTemplate;
import org.jspecify.annotations.Nullable;

/**
 * A trigger as the runtime fires it, from a file ({@link #of}) or from Java ({@link BarkTrigger}): what it fires on, the NPC it
 * is about, what must hold, how often it may fire, and what it plays.
 *
 * @param id the trigger's id
 * @param on the event it fires on
 * @param who what its NPC must match, or empty if it has none: then it is about a player alone
 * @param checks a file's checks, which must all hold
 * @param javaChecks a Java trigger's checks of the player, which must all hold too, each counted as a check in the order
 * @param priority the higher fires first
 * @param once whether it fires once only
 * @param waitTicks how long after it fires before it may again, in ticks, or empty
 * @param shared whether {@code once} and {@code wait} are counted in the player's shared memory, not per NPC
 * @param sneakSkips whether a sneaking player's right-click doesn't fire it
 * @param handOff whether the right-click goes on to its usual action
 * @param distance how far from the player the NPC may be, in blocks
 * @param everyTicks the interval of an {@code idle} trigger, in ticks, or empty
 * @param place whether a player's feet are where a {@code place} trigger fires, or empty
 * @param advancement the advancement an {@code advancement} trigger fires on, or empty
 * @param event the event an {@code event} trigger fires on, or empty
 * @param play what it plays
 * @param file where it came from, as problems name it, which its checks are logged with: the file and pack, or its id
 */
public record TriggerRule(
        Identifier id, TriggerOn on, Optional<RoleSpec.Match> who, List<CheckSpec> checks, List<Predicate<ServerPlayer>> javaChecks,
        int priority, boolean once, OptionalLong waitTicks, boolean shared, boolean sneakSkips, boolean handOff, double distance,
        OptionalLong everyTicks, Optional<Predicate<ServerPlayer>> place, Optional<Identifier> advancement, Optional<Identifier> event,
        Play play, String file) {
    public TriggerRule {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(play, "play");
        checks = List.copyOf(checks);
        javaChecks = List.copyOf(javaChecks);
    }

    /** What a trigger plays. */
    public sealed interface Play {
        /**
         * A conversation file.
         *
         * @param conversation the conversation's id
         * @param role the role the NPC plays, or empty for a trigger with no NPC
         */
        record FileConversation(Identifier conversation, Optional<String> role) implements Play {}

        /**
         * A scene file.
         *
         * @param scene the scene's id
         * @param role the role the NPC plays, or empty for a trigger with no NPC
         */
        record FileScene(Identifier scene, Optional<String> role) implements Play {}

        /**
         * One of some lines, picked at random from those whose checks hold.
         *
         * @param lines the lines
         * @param speaker who says them when the trigger has no NPC, or empty: then the NPC does
         */
        record Lines(List<TriggerLine> lines, Optional<SpeakerSpec> speaker) implements Play {
            public Lines {
                lines = List.copyOf(lines);
            }
        }

        /**
         * A conversation a Java trigger builds for each firing, with the firing's player.
         *
         * @param talks builds it, or gives null for none
         */
        record JavaConversation(Function<BarkTrigger.Context, @Nullable BarkConversation> talks) implements Play {}

        /**
         * A scene a Java trigger builds for each firing.
         *
         * @param plays builds it, or gives null for none
         */
        record JavaScene(Function<BarkTrigger.Context, @Nullable BarkScene> plays) implements Play {}

        /**
         * A line a Java trigger builds for each firing, said as a file's lines are.
         *
         * @param says builds it, or gives null for none
         */
        record JavaLine(Function<BarkTrigger.Context, @Nullable Bark> says) implements Play {}
    }

    /**
     * Makes the rule of a trigger file as it loaded: the loader has settled its NPC's {@code who} and {@code role}.
     *
     * @param id the trigger's id
     * @param template the file, switched on
     * @param data the definitions it loaded with, which say where it came from
     * @return the rule
     */
    public static TriggerRule of(Identifier id, TriggerTemplate template, BarksData data) {
        Play play = template.conversation().<Play>map(conversation -> new Play.FileConversation(conversation, template.role()))
                .or(() -> template.scene().map(scene -> new Play.FileScene(scene, template.role())))
                .orElseGet(() -> new Play.Lines(template.lines().orElseThrow(), template.speaker()));
        String file = data.provenance(DataFile.TRIGGER, id).map(from -> DataProblems.file(from.path(), from.packId())).orElse(id.toString());
        return new TriggerRule(id, template.on(), template.who(), template.checks(), List.of(), template.priority(), template.once(),
                ticks(template.waitTicks()), template.shared(), template.sneakSkips(), template.handOff(), template.distance(),
                ticks(template.every()), template.place().map(TriggerRule::atTheFeet), template.advancement(), template.event(), play, file);
    }

    /**
     * Gives this trigger about another NPC, as the index gives a Java trigger the match of the file role it plays.
     *
     * @param who what its NPC must match
     * @return a copy with it
     */
    public TriggerRule withWho(Optional<RoleSpec.Match> who) {
        return new TriggerRule(id, on, who, checks, javaChecks, priority, once, waitTicks, shared, sneakSkips, handOff, distance, everyTicks,
                place, advancement, event, play, file);
    }

    /**
     * Tells the role its NPC plays in the file it plays, if it plays one.
     *
     * @return the role, or empty for lines, a Java play, or a file played with no NPC
     */
    public Optional<String> role() {
        return switch (play) {
            case Play.FileConversation conversation -> conversation.role();
            case Play.FileScene scene -> scene.role();
            case Play.Lines lines -> Optional.empty();
            case Play.JavaConversation conversation -> Optional.empty();
            case Play.JavaScene scene -> Optional.empty();
            case Play.JavaLine line -> Optional.empty();
        };
    }

    /**
     * Tells how closely the trigger names its NPC, which orders triggers of equal priority.
     *
     * @return 2 for a {@code who} with a tag and a type, 1 with one of them, 0 with no {@code who}
     */
    public int specificity() {
        return who.map(match -> (match.tag().isPresent() ? 1 : 0) + (match.type().isPresent() ? 1 : 0)).orElse(0);
    }

    private static OptionalLong ticks(Optional<Long> ticks) {
        return ticks.map(OptionalLong::of).orElse(OptionalLong.empty());
    }

    /** A location predicate, tested at a player's feet. */
    private static Predicate<ServerPlayer> atTheFeet(LocationPredicate place) {
        return player -> place.matches(player.level(), player.getX(), player.getY(), player.getZ());
    }
}
