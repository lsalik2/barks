package net.slk.barks.core.data;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.core.data.BarksDataLoader.Known;
import net.slk.barks.core.data.SceneTemplate.Audience;
import net.slk.barks.core.data.SceneTemplate.Step;
import net.slk.barks.core.server.ConversationFlow;
import net.slk.barks.core.server.Scenes;
import net.slk.barks.core.server.Scenes.BadReaction;
import net.slk.barks.core.server.Scenes.Reacting;
import org.jspecify.annotations.Nullable;

/**
 * The checks a scene or conversation file must pass once it decodes, for what its codec can't see one key at a time: the
 * moments and roles it names, the emotions, voices and entity types it refers to, and each rule of
 * {@code BarkScene.Builder.build()} and {@code BarkConversation.Builder.build()} that doesn't need the speakers, which are
 * found only as it starts. The rules on reactions and on loops of moments are the builders' own, through
 * {@link Scenes#badReaction} and {@link ConversationFlow#loop}, with one more for loops: a line with checks may be skipped, so
 * it doesn't count as said. The roles a check or a mark names must be the file's too. Each line of a one-of is checked as if
 * it stood in the one-of's place, at {@code <path>.one_of[i]}, and so is what may come after it: a reaction after a one-of
 * must hold whichever line was said, and replies after one that name no role with {@code replies_under} hang under its
 * lines' role, which they must all have, none of them an aside, as {@link Scenes.Hang} says. A file for one player
 * ({@code "audience": "player"}) has no reply with {@code by_anyone}, as the builders refuse {@code byAnyone()} on a
 * per-player one. Each problem is {@code <field path>: <message>}.
 *
 * <p>{@link #trigger} checks a trigger file against the conversations and scenes already loaded: that what it plays is there,
 * that its NPC's role is one of that file's that matches entities, the roles in its checks, and that a trigger that never
 * has a player plays no scene for one player.
 *
 * <p>{@link #references} is apart from the rest: it finds the predicates and conditions a loaded conversation or trigger names
 * by id that nothing holds, in its replies and its checks, which are problems that don't stop the file loading.
 */
final class TemplateChecks {
    /** What's wrong with checks on a line that isn't a moment's. */
    private static final String ONLY_MOMENT_LINES = "only a conversation moment's lines can have checks, as a line is skipped as its "
            + "moment begins";

    private final Map<String, RoleSpec> roles = new LinkedHashMap<>();
    private final Known known;
    private final List<String> found = new ArrayList<>();
    /** Why no check here may name a role, for a trigger that plays lines, or null if the file's roles may be named. */
    private @Nullable String noRoles;
    /** Whether the file is for one player ({@code "audience": "player"}), whose private copy it plays as. */
    private boolean forOnePlayer;

    private TemplateChecks(List<RoleSpec.Named> roles, Known known) {
        roles.forEach(role -> this.roles.put(role.name(), role.spec()));
        this.known = known;
    }

    /**
     * Checks a conversation file.
     *
     * @param known the emotions and voices that are defined
     * @return its first problem, or empty if it can play
     */
    static Optional<String> conversation(ConversationTemplate conversation, Known known) {
        TemplateChecks check = new TemplateChecks(conversation.roles(), known);
        check.forOnePlayer = conversation.audience() == Audience.PLAYER;
        check.roles(conversation.roles());
        SequencedMap<String, MomentSpec> moments = conversation.moments();
        if (moments.isEmpty()) {
            check.problem("moments", "a conversation needs a moment");
        } else {
            check.start(conversation.start(), moments.keySet());
        }
        moments.forEach((name, moment) -> check.moment(name, moment, moments.keySet()));
        conversation.interruption().ifPresent(check::interruption);
        for (BarkOutcome outcome : BarkOutcome.values()) {
            EndSpec end = conversation.onEnd().get(outcome);
            if (end != null) {
                String path = "on_end." + outcome.name().toLowerCase(Locale.ROOT);
                check.marks(path + ".set_marks", end.setMarks());
                check.marks(path + ".clear_marks", end.clearMarks());
            }
        }
        if (check.found.isEmpty()) {
            check.loops(moments);
        }
        return check.first();
    }

    /**
     * Checks a scene file.
     *
     * @param known the emotions and voices that are defined
     * @return its first problem, or empty if it can play
     */
    static Optional<String> scene(SceneTemplate scene, Known known) {
        TemplateChecks check = new TemplateChecks(scene.roles(), known);
        check.forOnePlayer = scene.audience() == Audience.PLAYER;
        check.roles(scene.roles());
        if (scene.steps().stream().noneMatch(step -> step instanceof Step.Line)) {
            check.problem("steps", "a scene needs a line");
        }
        Set<String> waits = new HashSet<>();
        List<@Nullable List<Reacting<String>>> reacting = new ArrayList<>();
        Talkers talkers = Talkers.NONE;
        for (int i = 0; i < scene.steps().size(); i++) {
            String path = "steps[" + i + "]";
            switch (scene.steps().get(i)) {
                case Step.Line line -> {
                    reacting.add(check.turn(path, line.turn(), false));
                    talkers = talkers.after(line.turn());
                }
                case Step.Wait wait -> {
                    reacting.add(null);
                    if (!waits.add(wait.name())) {
                        check.problem(path + ".wait", "two waiting steps are named \"" + wait.name() + "\": a continue names the one it means");
                    }
                    if (wait.replies().isEmpty() && wait.timeout().isEmpty()) {
                        check.problem(path + ".timeout", "a waiting step without replies needs a timeout, as a scene started by a command "
                                + "has no mod to carry it on");
                    }
                    wait.repliesUnder().ifPresent(role -> check.role(path + ".replies_under", role));
                    if (!wait.replies().isEmpty()) {
                        check.hangs(path, wait.repliesUnder(), talkers,
                                i == 0 ? "it is the scene's first step" : "a waiting step comes right before it");
                        check.replies(path + ".replies", wait.replies(), null);
                    }
                    talkers = Talkers.NONE;
                }
            }
        }
        check.reactions(reacting,
                bad -> pathOf("steps[" + bad.index() + "]", ((Step.Line) scene.steps().get(bad.index())).turn(), bad.alternative()),
                index -> index == 0 ? "it is the scene's first step" : "a waiting step comes right before it");
        scene.interruption().ifPresent(check::interruption);
        return check.first();
    }

    /**
     * Checks a trigger file against the conversations and scenes that loaded.
     *
     * @param known the emotions and voices that are defined
     * @return its first problem, or empty if it can fire; always empty for a trigger a pack switched off
     */
    static Optional<String> trigger(TriggerTemplate trigger, Map<Identifier, ConversationTemplate> conversations,
            Map<Identifier, SceneTemplate> scenes, Known known) {
        if (!trigger.enabled()) {
            return Optional.empty();
        }
        Optional<List<RoleSpec.Named>> played = rolesPlayed(trigger, conversations, scenes);
        TemplateChecks check = new TemplateChecks(played.orElse(List.of()), known);
        trigger.who().flatMap(RoleSpec.Match::type).filter(type -> !BuiltInRegistries.ENTITY_TYPE.containsKey(type))
                .ifPresent(type -> check.problem("who.type", "unknown entity type " + type));
        trigger.conversation().filter(id -> !conversations.containsKey(id)).ifPresent(id -> check.problem("conversation",
                "there's no conversation " + id + "; a conversation file is data/<namespace>/barks/conversations/<name>.json"));
        trigger.scene().filter(id -> !scenes.containsKey(id)).ifPresent(id -> check.problem("scene",
                "there's no scene " + id + "; a scene file is data/<namespace>/barks/scenes/<name>.json"));
        trigger.scene().filter(id -> !trigger.on().mayHavePlayer() && scenes.containsKey(id) && scenes.get(id).audience() == Audience.PLAYER)
                .ifPresent(id -> check.problem("scene", id + " is for one player (\"audience\": \"player\"), which it plays for, and "
                        + trigger.on().jsonName() + " never has a player, so it would never start"));
        if (trigger.lines().isPresent()) {
            check.noRoles = "lines have no roles, so a check on one can't name one";
            List<TriggerLine> lines = trigger.lines().get();
            for (int i = 0; i < lines.size(); i++) {
                check.definedIn("lines[" + i + "]", lines.get(i).options());
                check.checks("lines[" + i + "].checks", lines.get(i).checks());
            }
        }
        check.checks("checks", trigger.checks());
        if (played.isPresent()) {
            check.npcRole(trigger, trigger.conversation().isPresent() ? "conversation" : "scene");
        }
        return check.first();
    }

    /**
     * Gives a trigger its NPC's role and match, where the file doesn't name them: a trigger that has an NPC and plays a file
     * with exactly one role that matches entities takes that role, and a trigger with a role and no {@code who} takes the
     * role's match. Run on a trigger that {@link #trigger} found nothing wrong with.
     */
    static TriggerTemplate withNpc(TriggerTemplate trigger, Map<Identifier, ConversationTemplate> conversations,
            Map<Identifier, SceneTemplate> scenes) {
        Optional<List<RoleSpec.Named>> played = trigger.enabled() ? rolesPlayed(trigger, conversations, scenes) : Optional.empty();
        if (played.isEmpty() || (trigger.who().isEmpty() && trigger.role().isEmpty())) {
            return trigger;
        }
        List<RoleSpec.Named> matching = played.get().stream().filter(role -> role.spec() instanceof RoleSpec.Match).toList();
        Optional<RoleSpec.Named> role = trigger.role().isPresent()
                ? matching.stream().filter(named -> named.name().equals(trigger.role().get())).findFirst()
                : matching.size() == 1 ? Optional.of(matching.getFirst()) : Optional.empty();
        return role.isEmpty() ? trigger : trigger.withNpc(
                trigger.who().or(() -> Optional.of((RoleSpec.Match) role.get().spec())), Optional.of(role.get().name()));
    }

    /** The roles of the conversation or scene a trigger plays, if it plays one that loaded. */
    private static Optional<List<RoleSpec.Named>> rolesPlayed(TriggerTemplate trigger, Map<Identifier, ConversationTemplate> conversations,
            Map<Identifier, SceneTemplate> scenes) {
        return trigger.conversation().map(conversations::get).map(ConversationTemplate::roles)
                .or(() -> trigger.scene().map(scenes::get).map(SceneTemplate::roles));
    }

    /**
     * A trigger with an NPC, which has {@code who} or a {@code role}, names the role the NPC plays unless the file has just one
     * that matches entities, and the role is a match.
     *
     * @param what whether the file is a conversation or a scene
     */
    private void npcRole(TriggerTemplate trigger, String what) {
        if (trigger.who().isEmpty() && trigger.role().isEmpty()) {
            return;
        }
        List<String> matching = roles.entrySet().stream().filter(role -> role.getValue() instanceof RoleSpec.Match)
                .map(Map.Entry::getKey).toList();
        if (trigger.role().isEmpty()) {
            if (matching.size() != 1) {
                problem("role", "the " + what + " has " + (matching.isEmpty() ? "no role" : "roles") + " that match"
                        + (matching.size() == 1 ? "es" : "") + " entities" + (matching.isEmpty() ? "" : " (" + String.join(", ", matching) + ")")
                        + ", so the NPC's role can't be told: " + (matching.isEmpty() ? "give the " + what + " a role with a tag or type"
                        : "name the one the NPC plays with role"));
            }
            return;
        }
        String role = trigger.role().get();
        if (!roles.containsKey(role)) {
            problem("role", "there's no role \"" + role + "\" in the " + what + "; the roles are " + String.join(", ", roles.keySet()));
        } else if (!matching.contains(role)) {
            problem("role", "the role " + role + " is not an entity, so no NPC plays it; the roles that match entities are "
                    + String.join(", ", matching));
        }
    }

    /**
     * Finds the predicates and conditions a trigger's checks name by id that nothing holds now; like those of a conversation,
     * such a miss doesn't stop the file loading.
     *
     * @return a problem for each miss, as {@code <field path>: <message>}, in the file's order
     */
    static List<String> references(TriggerTemplate trigger, Predicate<Identifier> predicateHeld, Predicate<Identifier> conditionHeld) {
        List<String> missing = new ArrayList<>();
        if (!trigger.enabled()) {
            return missing;
        }
        missingIn("checks", trigger.checks(), predicateHeld, conditionHeld, missing);
        List<TriggerLine> lines = trigger.lines().orElse(List.of());
        for (int i = 0; i < lines.size(); i++) {
            missingIn("lines[" + i + "].checks", lines.get(i).checks(), predicateHeld, conditionHeld, missing);
        }
        return missing;
    }

    /**
     * Finds the predicates and conditions a conversation names by id that nothing holds now, in a reply or a check. Unlike the
     * other checks, such a miss doesn't stop the file loading: a reply that names it is hidden, and a check that names it fails,
     * while it's missing, as each would if a reload removed it later; both count once a pack adds the predicate or a mod
     * registers the condition.
     *
     * @param predicateHeld whether a data pack holds a predicate id
     * @param conditionHeld whether a mod registered a condition id
     * @return a problem for each miss, as {@code <field path>: <message>}, in the file's order
     */
    static List<String> references(ConversationTemplate conversation, Predicate<Identifier> predicateHeld, Predicate<Identifier> conditionHeld) {
        List<String> missing = new ArrayList<>();
        List<ConversationTemplate.StartChoice> start = conversation.start();
        for (int i = 0; i < start.size(); i++) {
            missingIn(startPath(start, i) + ".checks", start.get(i).checks(), predicateHeld, conditionHeld, missing);
        }
        conversation.moments().forEach((name, moment) -> {
            for (int i = 0; i < moment.lines().size(); i++) {
                TurnSpec line = moment.lines().get(i);
                for (int j = 0; j < line.choices().size(); j++) {
                    String at = pathOf("moments." + name + ".lines[" + i + "]", line, j);
                    missingIn(at + ".checks", line.choices().get(j).checks(), predicateHeld, conditionHeld, missing);
                }
            }
            for (int i = 0; i < moment.replies().size(); i++) {
                ReplySpec reply = moment.replies().get(i);
                String at = "moments." + name + ".replies[" + i + "]";
                if (reply.predicate().orElse(null) instanceof ReplySpec.PredicateRef.ById byId && !predicateHeld.test(byId.id())) {
                    missing.add(TemplateCodecs.clean(at + ".predicate: " + Predicates.noPredicate(byId.id()) + ", so the reply isn't offered"));
                }
                reply.condition().filter(condition -> !conditionHeld.test(condition)).ifPresent(condition -> missing.add(
                        TemplateCodecs.clean(at + ".condition: " + Predicates.noCondition(condition) + ", so the reply isn't offered")));
                missingIn(at + ".checks", reply.checks(), predicateHeld, conditionHeld, missing);
            }
        });
        return missing;
    }

    /** Adds a problem for each predicate and condition in a list of checks, inside a {@code not} too, that nothing holds. */
    private static void missingIn(String path, List<CheckSpec> checks, Predicate<Identifier> predicateHeld, Predicate<Identifier> conditionHeld,
            List<String> missing) {
        for (int i = 0; i < checks.size(); i++) {
            missingIn(path + "[" + i + "]", checks.get(i), predicateHeld, conditionHeld, missing);
        }
    }

    private static void missingIn(String path, CheckSpec check, Predicate<Identifier> predicateHeld, Predicate<Identifier> conditionHeld,
            List<String> missing) {
        switch (check) {
            case CheckSpec.Predicate p when p.predicate() instanceof ReplySpec.PredicateRef.ById byId && !predicateHeld.test(byId.id()) ->
                    missing.add(TemplateCodecs.clean(path + ".predicate: " + Predicates.noPredicate(byId.id()) + ", so " + Checks.EFFECT));
            case CheckSpec.Condition c when !conditionHeld.test(c.condition()) ->
                    missing.add(TemplateCodecs.clean(path + ".condition: " + Predicates.noCondition(c.condition()) + ", so " + Checks.EFFECT));
            case CheckSpec.Not not -> missingIn(path + ".not", not.check(), predicateHeld, conditionHeld, missing);
            default -> {}
        }
    }

    private Optional<String> first() {
        return found.stream().findFirst();
    }

    /** Adds a problem; a moment's or role's name may hold the codecs' marker characters, which are written as text. */
    private void problem(String path, String message) {
        found.add(TemplateCodecs.clean(path + ": " + message));
    }

    /** The reserved player isn't defined, and a role's entity type is one the game has. */
    private void roles(List<RoleSpec.Named> named) {
        for (RoleSpec.Named role : named) {
            String path = "roles." + role.name();
            if (role.name().equals(RoleSpec.PLAYER)) {
                problem(path, "the role player is reserved: it is always the player, so a file can't define it");
            }
            if (role.spec() instanceof RoleSpec.Match match && match.type().isPresent()
                    && !BuiltInRegistries.ENTITY_TYPE.containsKey(match.type().get())) {
                problem(path + ".type", "unknown entity type " + match.type().get());
            }
        }
    }

    /** A role a line or replies name is the file's, or the player. */
    private void role(String path, String role) {
        if (noRoles != null) {
            problem(path, noRoles);
        } else if (!role.equals(RoleSpec.PLAYER) && !roles.containsKey(role)) {
            List<String> names = new ArrayList<>(roles.keySet());
            names.add(RoleSpec.PLAYER);
            problem(path, "there's no role \"" + role + "\"; the roles are " + String.join(", ", names));
        }
    }

    /**
     * Each start choice names a moment of the conversation and the file's roles, and the last has no checks, as it is where
     * the conversation starts when no other's hold.
     */
    private void start(List<ConversationTemplate.StartChoice> choices, Set<String> moments) {
        for (int i = 0; i < choices.size(); i++) {
            ConversationTemplate.StartChoice choice = choices.get(i);
            String path = startPath(choices, i);
            leadsTo(choice.checks().isEmpty() ? path : path + ".moment", choice.moment(), moments);
            checks(path + ".checks", choice.checks());
        }
        if (!choices.getLast().checks().isEmpty()) {
            problem(startPath(choices, choices.size() - 1) + ".checks", "the last start choice is where the conversation starts when no "
                    + "other's checks hold, so it can't have checks: add a choice after it, the moment's name alone");
        }
    }

    /** A start choice's path: {@code start} for a start of one name, as a 0.12 file writes it, else {@code start[i]}. */
    private static String startPath(List<ConversationTemplate.StartChoice> choices, int index) {
        return choices.size() == 1 && choices.getFirst().checks().isEmpty() ? "start" : "start[" + index + "]";
    }

    /** The roles a list of checks names, inside a {@code not} too, are the file's, or the player. */
    private void checks(String path, List<CheckSpec> checks) {
        for (int i = 0; i < checks.size(); i++) {
            checkRoles(path + "[" + i + "]", checks.get(i));
        }
    }

    private void checkRoles(String path, CheckSpec check) {
        Optional<String> named = switch (check) {
            case CheckSpec.Met met -> met.role();
            case CheckSpec.Finished finished -> finished.role();
            case CheckSpec.Picked picked -> picked.role();
            case CheckSpec.Mark mark -> mark.role();
            case CheckSpec.Not not -> {
                checkRoles(path + ".not", not.check());
                yield Optional.empty();
            }
            case CheckSpec.Predicate predicate -> Optional.empty();
            case CheckSpec.Condition condition -> Optional.empty();
            case CheckSpec.Holding holding -> Optional.empty();
        };
        named.ifPresent(role -> role(path + ".role", role));
    }

    /** The roles a list of marks names are the file's, or the player. */
    private void marks(String path, List<MarkRef> marks) {
        for (int i = 0; i < marks.size(); i++) {
            String at = path + "[" + i + "].role";
            marks.get(i).role().ifPresent(role -> role(at, role));
        }
    }

    /** A moment a start, a next, a reply or a time limit names is the conversation's. */
    private void leadsTo(String path, String moment, Set<String> moments) {
        if (!moments.contains(moment)) {
            problem(path, "there's no moment \"" + moment + "\"; the moments are " + String.join(", ", moments));
        }
    }

    /**
     * The path of a line a turn may say: the turn's own, or for a one-of, its line's, {@code <path>.one_of[i]}.
     *
     * @param choice the line's index among the turn's {@link TurnSpec#choices()}
     */
    private static String pathOf(String path, TurnSpec turn, int choice) {
        return turn.alternatives().isEmpty() ? path : path + ".one_of[" + choice + "]";
    }

    /**
     * Checks a turn, each line it may say as if it stood in its place: its role, the emotion and voice its options name, and
     * its checks, which only a moment's line may have.
     *
     * @param checked whether the lines may have checks
     * @return each line as the reaction rules see it, in order
     */
    private List<Reacting<String>> turn(String path, TurnSpec turn, boolean checked) {
        List<Reacting<String>> reacting = new ArrayList<>(turn.choices().size());
        for (int j = 0; j < turn.choices().size(); j++) {
            TurnSpec line = turn.choices().get(j);
            String at = pathOf(path, turn, j);
            role(at + ".role", line.role());
            definedIn(at, line.options());
            if (checked) {
                checks(at + ".checks", line.checks());
            } else if (!line.checks().isEmpty()) {
                problem(at + ".checks", ONLY_MOMENT_LINES);
            }
            reacting.add(reacting(line));
        }
        return reacting;
    }

    /** The emotion and voice line options name are defined, by a file or in Java. */
    private void definedIn(String path, LineOptions options) {
        known.unknownIn(options).ifPresent(unknown -> found.add(TemplateCodecs.clean(path + "." + unknown)));
    }

    /**
     * Lines said one after another, after something that isn't a line: a moment beginning, or a reply being picked. Only a
     * moment's lines may have checks, which are worked out as it begins.
     *
     * @param first what the first line is, for a reaction there, which has no line to react to
     * @param checked whether the lines may have checks
     */
    private void lines(String path, List<TurnSpec> lines, String first, boolean checked) {
        List<@Nullable List<Reacting<String>>> reacting = new ArrayList<>();
        reacting.add(null);
        for (int i = 0; i < lines.size(); i++) {
            reacting.add(turn(path + "[" + i + "]", lines.get(i), checked));
        }
        reactions(reacting, bad -> pathOf(path + "[" + (bad.index() - 1) + "]", lines.get(bad.index() - 1), bad.alternative()),
                index -> "it is " + first);
    }

    /**
     * Each reaction has a line to react to, from another role: the builders' rule.
     *
     * @param path the path of the line whose reaction can't play
     * @param noLine why the turn at an index has no line right before it
     */
    private void reactions(List<@Nullable List<Reacting<String>>> turns, Function<BadReaction, String> path, IntFunction<String> noLine) {
        Scenes.badReaction(turns).ifPresent(bad -> {
            Reacting<String> turn = Objects.requireNonNull(turns.get(bad.index())).get(bad.alternative());
            String kind = TurnSpec.Reactions.nameOf(turn.reaction().orElseThrow());
            problem(path.apply(bad) + ".reaction", bad.noLineBefore()
                    ? kind + " needs a line right before it to react to, but " + noLine.apply(bad.index())
                    : kind + " must come from another role than the line it reacts to, which " + turn.speaker() + " says too");
        });
    }

    private void moment(String name, MomentSpec moment, Set<String> moments) {
        String path = "moments." + name;
        if (name.isBlank()) {
            problem("moments", "a moment's name can't be blank");
        }
        List<String> endings = new ArrayList<>();
        if (!moment.replies().isEmpty()) {
            endings.add("replies");
        }
        moment.next().ifPresent(next -> endings.add("next"));
        if (moment.end()) {
            endings.add("end");
        }
        if (endings.size() > 1) {
            problem(path, "a moment ends one way, with replies, next or end, but this has " + String.join(" and ", endings));
        }
        moment.next().ifPresent(next -> leadsTo(path + ".next", next, moments));
        moment.timeLimit().ifPresent(limit -> {
            if (moment.replies().isEmpty()) {
                problem(path + ".time_limit", "a time limit needs replies to wait for");
            }
            leadsTo(path + ".time_limit.go_to", limit.goTo(), moments);
        });
        marks(path + ".set_marks", moment.setMarks());
        marks(path + ".clear_marks", moment.clearMarks());
        lines(path + ".lines", moment.lines(), "a moment's first line", true);
        moment.repliesUnder().ifPresent(role -> role(path + ".replies_under", role));
        if (moment.replies().isEmpty()) {
            return;
        }
        Talkers talkers = Talkers.NONE;
        for (TurnSpec line : moment.lines()) {
            talkers = talkers.after(line);
        }
        hangs(path, moment.repliesUnder(), talkers, "the moment has no line");
        replies(path + ".replies", moment.replies(), moments);
        if (moment.replies().stream().allMatch(ReplySpec::checked) && moment.timeLimit().isEmpty()) {
            problem(path + ".time_limit", "every reply has a predicate, a condition or checks, so none may show: give the moment a "
                    + "time limit, which it goes to then");
        }
    }

    /**
     * Replies hang under the role named, or else the last line's that isn't an aside, which can't be a spot on a screen. A
     * one-of there decides the role only when all its lines have one role and none is an aside; otherwise the role would
     * depend on the line picked, so the replies must name theirs with {@code replies_under}.
     *
     * @param path the moment's or waiting step's path
     * @param talkers the role that said the last line that isn't an aside, if one is decided, and whether a one-of said it
     * @param noLine why there is no last line, for the problem when none is named either
     */
    private void hangs(String path, Optional<String> named, Talkers talkers, String noLine) {
        if (named.isPresent()) {
            if (roles.get(named.get()) instanceof RoleSpec.Screen) {
                problem(path + ".replies_under", "the replies can't hang under " + named.get() + ", which is a spot on a screen");
            }
            return;
        }
        if (talkers.hang().undecided()) {
            problem(path + ".replies", "the replies come after a one_of whose lines have different roles, or an aside among them, so "
                    + "the role they hang under depends on the line picked: name it with replies_under");
            return;
        }
        String role = talkers.hang().speaker();
        if (role == null) {
            problem(path + ".replies", "the replies have no line before them to hang under, as " + noLine + ": name a role with "
                    + "replies_under");
        } else if (roles.get(role) instanceof RoleSpec.Screen) {
            problem(path + ".replies", "the replies can't hang under " + role + ", which is a spot on a screen"
                    + (talkers.picked() ? ": the lines of the one_of before them leave them under it" : ""));
        }
    }

    /**
     * The role replies with none named hang under, at a point among a moment's lines or a scene's steps, as
     * {@link Scenes.Hang} works it out, and whether a one-of said that line: then a problem with the replies hung there names
     * the one-of, as its lines are what hang them under the role.
     *
     * @param hang the role, or none, or undecided after a one-of that can't say
     * @param picked whether the last turn that may say a line that isn't an aside is a one-of
     */
    private record Talkers(Scenes.Hang<String> hang, boolean picked) {
        static final Talkers NONE = new Talkers(Scenes.Hang.none(), false);

        /** Where replies hang after this turn: a turn of asides alone leaves it as it was. */
        Talkers after(TurnSpec turn) {
            boolean saysALine = turn.choices().stream().anyMatch(line -> !isAside(line));
            return new Talkers(hang.after(turn.choices().stream().map(TemplateChecks::reacting).toList()),
                    saysALine ? !turn.alternatives().isEmpty() : picked);
        }
    }

    /**
     * A moment's or a waiting step's replies: their ids are their own, their lines can play, and a conversation's lead on,
     * while a scene's can't, as only a conversation has moments.
     *
     * @param moments the conversation's moments, or null for a scene's replies
     */
    private void replies(String path, List<ReplySpec> replies, @Nullable Set<String> moments) {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < replies.size(); i++) {
            ReplySpec reply = replies.get(i);
            String at = path + "[" + i + "]";
            if (!ids.add(reply.id())) {
                problem(at + ".id", "two replies have the id \"" + reply.id() + "\": a pick names the one it means");
            }
            if (forOnePlayer && reply.byAnyone()) {
                problem(at + ".by_anyone", "the file is for one player (\"audience\": \"player\"), so it plays as their private copy, and "
                        + "they alone see and pick its replies: by_anyone can't open one to others");
            }
            lines(at + ".lines", reply.lines(), "a reply's first line", false);
            marks(at + ".set_marks", reply.setMarks());
            marks(at + ".clear_marks", reply.clearMarks());
            if (moments == null) {
                refuseConversationKeys(at, reply);
            } else if (reply.goTo().isPresent() && reply.end()) {
                problem(at, "a reply goes to a moment or ends the conversation, not both: give it go_to or end");
            } else if (reply.goTo().isEmpty() && !reply.end()) {
                problem(at, "a reply needs a way on: give it go_to, a moment, or end: true");
            }
            if (moments != null) {
                reply.goTo().ifPresent(moment -> leadsTo(at + ".go_to", moment, moments));
                checks(at + ".checks", reply.checks());
            }
        }
    }

    /** A scene's reply has none of what only a conversation's reply has. */
    private void refuseConversationKeys(String path, ReplySpec reply) {
        Map<String, Boolean> has = new LinkedHashMap<>();
        has.put("go_to", reply.goTo().isPresent());
        has.put("end", reply.end());
        has.put("predicate", reply.predicate().isPresent());
        has.put("condition", reply.condition().isPresent());
        has.put("checks", !reply.checks().isEmpty());
        has.put("hand_off", reply.handOff());
        has.forEach((key, present) -> {
            if (present) {
                problem(path + "." + key, "a scene's reply can't have " + key + "; only a conversation's reply can");
            }
        });
    }

    private void interruption(InterruptionSpec interruption) {
        interruption.say().ifPresent(say -> {
            say.role().ifPresent(role -> role("interruption.say.role", role));
            definedIn("interruption.say", say.options());
        });
    }

    /** No run of moments leads round forever with nothing said or offered: the builder's rule. */
    private void loops(SequencedMap<String, MomentSpec> moments) {
        List<String> loop = ConversationFlow.loop(moments.keySet(), name -> leadsOnAtOnce(moments.get(name)));
        if (loop.isEmpty()) {
            return;
        }
        String which = loop.size() == 1
                ? "the moment " + loop.getFirst() + " can lead to itself forever with nothing said or offered: give it"
                : "the moments " + String.join(", ", loop) + " can lead to each other forever with nothing said or offered: give one of them";
        problem("moments." + loop.getFirst(), which + " a line with no checks, or a reply with no predicate, condition or checks");
    }

    /**
     * The moment this one may lead to with nothing said or offered, or null if it can't: as the builder sees it, except that
     * a moment whose every line has checks may say nothing, as each may be skipped. A one-of says something if one of its
     * lines has no checks.
     */
    private static @Nullable String leadsOnAtOnce(@Nullable MomentSpec moment) {
        if (moment == null || moment.lines().stream().anyMatch(line -> line.choices().stream().anyMatch(said -> said.checks().isEmpty()))) {
            return null;
        }
        if (moment.replies().isEmpty()) {
            return moment.next().orElse(null);
        }
        return moment.replies().stream().allMatch(ReplySpec::checked) ? moment.timeLimit().map(MomentSpec.TimeLimit::goTo).orElse(null) : null;
    }

    /** A line as the reaction rules see it: its reaction and its role. */
    private static Reacting<String> reacting(TurnSpec line) {
        return new Reacting<>(line.reaction(), line.role());
    }

    private static boolean isAside(TurnSpec line) {
        return line.reaction().map(BarkReaction::isAside).orElse(false);
    }
}
