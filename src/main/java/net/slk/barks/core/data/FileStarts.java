package net.slk.barks.core.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.core.data.SceneTemplate.Audience;
import net.slk.barks.core.data.SceneTemplate.Step;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.ConversationFlow;
import net.slk.barks.core.server.Scenes;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Starts a data file's scene or conversation: fills its roles ({@link RoleFilling}), builds an ordinary {@link BarkConversation}
 * or {@link BarkScene} from its template with the API's builders, starting at the first of its start choices whose checks
 * hold, its replies' predicates, conditions and checks as their {@code showIf} ({@link Predicates}, {@link Checks}), and plays
 * it through the engine with the file's {@link FileHooks}, which apply its marks, run its actions and work out its lines'
 * checks. The checks are about the player, "this NPC" and the roles' speakers. "This NPC", whose memory a check or a mark
 * with no role and not shared reads, is the NPC the {@link StartContext start} names, the one a trigger fired on. With none,
 * as for a start by command or Java or a trigger with no NPC, it is the one NPC among the roles' speakers, once they are
 * filled: the one entity that isn't a player. With no such entity, or two or more, there is no NPC, and those checks and
 * marks read and write the player's shared memory. The template is the one loaded as it starts, and never changes, so a
 * reload while it plays changes the next start, not this one: only a predicate held by id, and a condition, are looked up
 * each time the checks run.
 *
 * <p>A file whose {@code audience} is {@code player} is per player: it plays as a private copy for the player it is
 * started with or near ({@link BarkConversation.Builder#perPlayer()}, {@link BarkScene.Builder#perPlayer()}), so one NPC
 * can be in several players' copies at once.
 *
 * <p>Nothing starts, and the start says why, for an id no file has, a conversation's player already in a conversation, or
 * still starting this one (its {@code on_end} starting it again as it ends at once, say), a
 * shared conversation's player in a private copy with one of its speakers (which would hide the conversation from them), a
 * scene for one player started at a place, or roles that can't be filled. The caller is told every time, and the log once:
 * each distinct refusal of a start by command or Java ({@link StartContext#NONE}), by file and problem, is logged once until
 * that file next starts or the data reloads, so a command block that runs a broken start every tick doesn't fill the log. A
 * trigger's start, with a context of its own, isn't logged here: the trigger logs its refusals, once for each trigger and
 * reason. A role's speaker is never busy, for a shared start or for that player's private copy (see {@link RoleFilling}), so
 * the engine never queues a file's scene or conversation behind another, as it does one built in Java, but for a switch's in
 * one case (see below). Everything here runs on the server thread, as filling roles reads the world.
 *
 * <p>A right-click's trigger whose start was refused tries again with a context that switches (see
 * {@link StartContext#switching()}). That start counts its player's own conversations and private copies as ended: it isn't
 * refused for the player being in a conversation or in a private copy with one of its speakers, and fills its roles as if
 * they had ended, though a match takes one free anyway first. Every other reason is decided as before, and the conversation or
 * scene is built, before anything ends. Only then are the player's own that keep it from them ended as PLAYER_LEFT, and it
 * starts in their place, ahead of the scenes waiting for their speakers (see {@link Scenes#switchTo}): so a start that ends
 * them always starts. It is the one file's start that may still wait for a speaker: when an {@code on_end} or a
 * ConversationEnded listener of one of those ends plays a scene or starts a conversation, that scene or conversation, or a
 * scene waiting that starts beside it, may take one of its speakers first, and it waits until that one lets the speaker go.
 */
public final class FileStarts {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The problems logged for each file since it last started, under the definitions {@link #loggedUnder} holds. */
    private static final Map<Identifier, Set<String>> LOGGED = new HashMap<>();
    /** The definitions the logged problems were logged under: a reload swaps them, and every problem is logged afresh. */
    private static @Nullable BarksData loggedUnder;
    /**
     * The conversations whose start is under way, each for its player. A start plays at once, and one that ends as it starts
     * runs its {@code on_end} inside the start: a start of the same conversation for the same player from there is refused,
     * so an {@code on_end} that starts its own conversation again can't nest start inside start until the stack overflows.
     */
    private static final Set<Starting> STARTING = new HashSet<>();

    /** A conversation's start under way for a player. */
    private record Starting(Identifier conversation, UUID player) {}

    private FileStarts() {}

    /**
     * Starts the conversation a file defines with this id, as loaded now, as a command or Java does: with
     * {@link StartContext#NONE}.
     *
     * @param engine the engine it plays on
     * @param id the conversation's id
     * @param player the player it is with
     * @param named the speaker for each role the caller names
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkConversationHandle> talk(BarkEngine engine, Identifier id, ServerPlayer player, Map<String, BarkSpeaker> named) {
        return talk(engine, id, player, named, StartContext.NONE);
    }

    /**
     * Starts the conversation a file defines with this id, as loaded now.
     *
     * @param engine the engine it plays on
     * @param id the conversation's id
     * @param player the player it is with
     * @param named the speaker for each role the caller names
     * @param start what started it: the NPC "this NPC" is in its checks and marks, if it names one, and who hears its
     *              hand-offs
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkConversationHandle> talk(BarkEngine engine, Identifier id, ServerPlayer player, Map<String, BarkSpeaker> named,
            StartContext start) {
        onServerThread(player.level().getServer(), "talk");
        Optional<ConversationTemplate> template = Definitions.current().conversation(Objects.requireNonNull(id, "id"));
        if (template.isEmpty()) {
            return refuse(id, start, Component.translatableWithFallback("barks.start.no_conversation", "There's no conversation %s.", id.toString()));
        }
        return talk(engine, id, template.get(), player, named, start);
    }

    /**
     * Starts a conversation from a template in hand: {@link #talk(BarkEngine, Identifier, ServerPlayer, Map)} once the id's
     * template is found.
     *
     * @param engine the engine it plays on
     * @param id the conversation's id, which a problem names
     * @param template the conversation's template, which the loader has checked
     * @param player the player it is with
     * @param named the speaker for each role the caller names
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkConversationHandle> talk(BarkEngine engine, Identifier id, ConversationTemplate template, ServerPlayer player,
            Map<String, BarkSpeaker> named) {
        return talk(engine, id, template, player, named, StartContext.NONE);
    }

    /**
     * Starts a conversation from a template in hand: {@link #talk(BarkEngine, Identifier, ServerPlayer, Map, StartContext)}
     * once the id's template is found.
     *
     * @param engine the engine it plays on
     * @param id the conversation's id, which a problem names
     * @param template the conversation's template, which the loader has checked
     * @param player the player it is with
     * @param named the speaker for each role the caller names
     * @param start what started it
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkConversationHandle> talk(BarkEngine engine, Identifier id, ConversationTemplate template, ServerPlayer player,
            Map<String, BarkSpeaker> named, StartContext start) {
        onServerThread(player.level().getServer(), "talk");
        Objects.requireNonNull(start, "start");
        Starting starting = new Starting(id, player.getUUID());
        Scenes scenes = engine.scenes();
        // A start that switches counts the player's own conversations and private copies as ended, until nothing else refuses it.
        boolean switches = start.switches();
        if (!switches && scenes.isTalking(player.getUUID())) {
            return refuse(id, start, Component.translatableWithFallback("barks.start.player_busy", "%s is already in a conversation.",
                    player.getName().getString()));
        }
        if (STARTING.contains(starting)) {
            // Its player is in no conversation, so it has ended inside its start: this start comes from inside its end.
            return refuse(id, start, Component.translatableWithFallback("barks.start.still_starting",
                    "%s is still starting for %s, and was started again from inside its own end.", id.toString(),
                    player.getName().getString()));
        }
        RoleFilling.Filled filled = RoleFilling.fill(id, template.roles(), player.level(), player.position(), player,
                template.audience() == Audience.PLAYER ? RoleFilling.Start.PRIVATE_COPY : RoleFilling.Start.SHARED_CONVERSATION,
                Map.copyOf(named), template.searchDistance(), scenes, switches);
        if (filled.problem().isPresent()) {
            return refuse(id, start, filled.problem().get());
        }
        if (!switches && template.audience() != Audience.PLAYER && scenes.hasPrivateRunWith(player.getUUID(), filled.speakers().values())) {
            return refuse(id, start, inPrivateCopy(player));
        }
        String file = file(DataFile.CONVERSATION, id);
        Entity npc = thisNpc(start, filled.speakers());
        BarkConversation conversation;
        try {
            conversation = new Build(filled.speakers(), file, npc).conversation(id, template, player);
        } catch (IllegalArgumentException e) {
            return cantPlay(id, start, e);
        }
        STARTING.add(starting);
        try {
            FileHooks hooks = FileHooks.conversation(file, template, player, filled.speakers(), npc, start);
            Supplier<BarkConversationHandle> talk = () -> engine.talk(conversation, player, hooks, start.replyLimitTicks());
            // Nothing else refuses it: a switch ends the player's own that keep it from them, and starts it in their place.
            return started(id, switches ? scenes.switchTo(player.getUUID(), true, filled.speakers().values(), true, talk) : talk.get());
        } finally {
            STARTING.remove(starting);
        }
    }

    /**
     * Why a shared conversation doesn't start for a player in a private copy, of a scene or a conversation, with one of its
     * speakers: the copy would hide the conversation from them, so they count as busy, as a player already in a conversation
     * does. It names no speaker, so a trigger logs it once, whichever speaker it is. A trigger refuses a shared conversation
     * a Java function built with it too.
     *
     * @param player the player
     * @return the reason
     */
    public static Component inPrivateCopy(ServerPlayer player) {
        return Component.translatableWithFallback("barks.start.player_in_private", "%s is in a private scene or conversation with "
                + "one of its speakers.", player.getName().getString());
    }

    /**
     * Plays the scene a file defines with this id, as loaded now, at a place or near a player, as a command or Java does:
     * with {@link StartContext#NONE}.
     *
     * @param engine the engine it plays on
     * @param id the scene's id
     * @param level the level it plays in
     * @param at where its roles are filled from
     * @param near the player it plays near, whose screen its screen spots are on, or null for a place
     * @param named the speaker for each role the caller names
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkSceneHandle> play(BarkEngine engine, Identifier id, ServerLevel level, Vec3 at, @Nullable ServerPlayer near,
            Map<String, BarkSpeaker> named) {
        return play(engine, id, level, at, near, named, StartContext.NONE);
    }

    /**
     * Plays the scene a file defines with this id, as loaded now, at a place or near a player.
     *
     * @param engine the engine it plays on
     * @param id the scene's id
     * @param level the level it plays in
     * @param at where its roles are filled from
     * @param near the player it plays near, whose screen its screen spots are on, or null for a place
     * @param named the speaker for each role the caller names
     * @param start what started it: the NPC "this NPC" is in its replies' marks, if it names one
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkSceneHandle> play(BarkEngine engine, Identifier id, ServerLevel level, Vec3 at, @Nullable ServerPlayer near,
            Map<String, BarkSpeaker> named, StartContext start) {
        onServerThread(level.getServer(), "play");
        Optional<SceneTemplate> template = Definitions.current().scene(Objects.requireNonNull(id, "id"));
        if (template.isEmpty()) {
            return refuse(id, start, Component.translatableWithFallback("barks.start.no_scene", "There's no scene %s.", id.toString()));
        }
        return play(engine, id, template.get(), level, at, near, named, start);
    }

    /**
     * Plays a scene from a template in hand: {@link #play(BarkEngine, Identifier, ServerLevel, Vec3, ServerPlayer, Map)} once
     * the id's template is found.
     *
     * @param engine the engine it plays on
     * @param id the scene's id, which a problem names
     * @param template the scene's template, which the loader has checked
     * @param level the level it plays in
     * @param at where its roles are filled from
     * @param near the player it plays near, or null for a place
     * @param named the speaker for each role the caller names
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkSceneHandle> play(BarkEngine engine, Identifier id, SceneTemplate template, ServerLevel level, Vec3 at,
            @Nullable ServerPlayer near, Map<String, BarkSpeaker> named) {
        return play(engine, id, template, level, at, near, named, StartContext.NONE);
    }

    /**
     * Plays a scene from a template in hand:
     * {@link #play(BarkEngine, Identifier, ServerLevel, Vec3, ServerPlayer, Map, StartContext)} once the id's template is found.
     *
     * @param engine the engine it plays on
     * @param id the scene's id, which a problem names
     * @param template the scene's template, which the loader has checked
     * @param level the level it plays in
     * @param at where its roles are filled from
     * @param near the player it plays near, or null for a place
     * @param named the speaker for each role the caller names
     * @param start what started it
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkStart<BarkSceneHandle> play(BarkEngine engine, Identifier id, SceneTemplate template, ServerLevel level, Vec3 at,
            @Nullable ServerPlayer near, Map<String, BarkSpeaker> named, StartContext start) {
        onServerThread(level.getServer(), "play");
        Objects.requireNonNull(start, "start");
        if (near == null && template.audience() == Audience.PLAYER) {
            return refuse(id, start, Component.translatableWithFallback("barks.start.audience_needs_player",
                    "%s is for one player, so it needs one: start it near a player.", id.toString()));
        }
        // A start that switches counts the player's own conversations and private copies as ended, until nothing else refuses it.
        boolean switches = start.switches() && near != null;
        RoleFilling.Filled filled = RoleFilling.fill(id, template.roles(), level, Objects.requireNonNull(at, "at"), near,
                template.audience() == Audience.PLAYER ? RoleFilling.Start.PRIVATE_COPY : RoleFilling.Start.SHARED_SCENE,
                Map.copyOf(named), template.searchDistance(), engine.scenes(), switches);
        if (filled.problem().isPresent()) {
            return refuse(id, start, filled.problem().get());
        }
        String file = file(DataFile.SCENE, id);
        Entity npc = thisNpc(start, filled.speakers());
        BarkScene scene;
        try {
            scene = new Build(filled.speakers(), file, npc).scene(template, near);
        } catch (NoPlayer e) {
            return refuse(id, start, Component.translatableWithFallback("barks.start.player_needed", "%s has lines for the player, so it needs a player.",
                    id.toString()));
        } catch (IllegalArgumentException e) {
            return cantPlay(id, start, e);
        }
        FileHooks hooks = FileHooks.scene(file, id, template, filled.speakers(), npc, start);
        Supplier<BarkSceneHandle> play = () -> engine.play(scene, near, hooks, start.replyLimitTicks());
        // Nothing else refuses it: a switch ends the player's own that keep it from them, and plays it in their place.
        return started(id, switches ? engine.scenes().switchTo(near.getUUID(), false, filled.speakers().values(),
                template.audience() == Audience.PLAYER, play) : play.get());
    }

    /**
     * "This NPC" of a start: the NPC it names, else the one entity that isn't a player among the roles' speakers, or null
     * for none or two or more. Only the checks and marks read it: the start itself still tells a trigger's start from one by
     * command or Java, for its refusals, its hand-offs and its minute.
     */
    private static @Nullable Entity thisNpc(StartContext start, Map<String, BarkSpeaker> speakers) {
        if (start.npc() != null) {
            return start.npc();
        }
        List<Entity> npcs = speakers.values().stream().flatMap(speaker -> speaker.entity().stream())
                .filter(entity -> !(entity instanceof Player)).distinct().toList();
        return npcs.size() == 1 ? npcs.getFirst() : null;
    }

    /**
     * The file a scene or conversation came from, as its problems name it, for what is logged as it plays: the path and pack
     * the current definitions hold for its id (see {@link DataProblems#file}), or the id for a template that came from no pack.
     */
    private static String file(String kind, Identifier id) {
        return Definitions.current().provenance(kind, id).map(from -> DataProblems.file(from.path(), from.packId())).orElse(id.toString());
    }

    /** A start by id reads the world, as roles are filled, so it runs on the server thread alone. */
    private static void onServerThread(MinecraftServer server, String what) {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Barks." + what + " with a data file's id is called on the server thread, as filling its roles "
                    + "reads the world");
        }
    }

    /** A start that started: its file's refusals are logged afresh from now. */
    private static <H> BarkStart<H> started(Identifier id, H handle) {
        LOGGED.remove(id);
        return BarkStart.of(handle);
    }

    /**
     * Refuses a start, and logs why once (see {@link #logOnce}) for a start by command or Java: a trigger logs its own. The
     * caller hears it every time.
     */
    private static <H> BarkStart<H> refuse(Identifier id, StartContext start, Component problem) {
        if (StartContext.NONE.equals(start)) {
            logOnce(id, problem, false);
        }
        return BarkStart.refused(problem);
    }

    /**
     * Refuses a start the builders refused, as a warning: the loader's checks pass every file the builders take, so only
     * speakers a caller names can do this, such as a spot on a screen for a role that replies hang under.
     */
    private static <H> BarkStart<H> cantPlay(Identifier id, StartContext start, IllegalArgumentException e) {
        Component problem = Component.translatableWithFallback("barks.start.cant_play", "%s can't play with these speakers: %s", id.toString(),
                e.getMessage());
        if (StartContext.NONE.equals(start)) {
            logOnce(id, problem, true);
        }
        return BarkStart.refused(problem);
    }

    /** Logs a refusal unless this file was refused for it already since it last started, under the current definitions. */
    private static void logOnce(Identifier id, Component problem, boolean warn) {
        BarksData now = Definitions.current();
        if (now != loggedUnder) {
            LOGGED.clear();
            loggedUnder = now;
        }
        String why = problem.getString();
        if (!LOGGED.computeIfAbsent(id, file -> new HashSet<>()).add(why)) {
            return;
        }
        String line = "Barks didn't start {}: {} (logged once, until it starts or the data reloads)";
        if (warn) {
            LOGGER.warn(line, id, why);
        } else {
            LOGGER.info(line, id, why);
        }
    }

    /** A line for the role {@code player} in a scene played at a place, with no player to say it. */
    private static final class NoPlayer extends RuntimeException {
        NoPlayer() {
            super(null, null, false, false);
        }
    }

    /**
     * Builds a template into the API's scene or conversation, with its roles' speakers. A conversation's reply with a
     * predicate, a condition or checks is shown only if they all hold ({@link Predicates}, {@link Checks}).
     */
    private static final class Build {
        private final Map<String, BarkSpeaker> speakers;
        /** The file, which a missing predicate or condition is logged with. */
        private final String file;
        /** The NPC "this NPC" is in the checks, or null. */
        private final @Nullable Entity npc;

        Build(Map<String, BarkSpeaker> speakers, String file, @Nullable Entity npc) {
            this.speakers = speakers;
            this.file = file;
            this.npc = npc;
        }

        /**
         * A conversation, with the file's id, which its picks and its finish are remembered by, starting at the first start
         * choice whose checks hold for the player, now, before the conversation is met: so a first meeting's {@code met} is
         * false. One for one player is per player, the player's private copy.
         */
        BarkConversation conversation(Identifier id, ConversationTemplate template, ServerPlayer player) {
            BarkConversation.Builder conversation = BarkConversation.builder(start(template.start(), player))
                    .id(id)
                    .talkingDistance(template.talkingDistance())
                    .interruptWhenHurt(template.interruptWhenHurt());
            template.moments().forEach((name, moment) -> conversation.moment(moment(name, moment)));
            template.range().ifPresent(conversation::range);
            if (template.audience() == Audience.PLAYER) {
                conversation.perPlayer();
            }
            template.interruption().ifPresent(interruption -> conversation.interruption(interruption(interruption)));
            // The other start choices are where it starts other times, so they aren't moments nothing leads to.
            return ConversationFlow.alsoStartingAt(template.start().stream().map(ConversationTemplate.StartChoice::moment).toList(),
                    conversation::build);
        }

        /** The moment of the first start choice whose checks hold; the last has none, which the loader checks. */
        private String start(List<ConversationTemplate.StartChoice> choices, ServerPlayer player) {
            for (int i = 0; i < choices.size() - 1; i++) {
                ConversationTemplate.StartChoice choice = choices.get(i);
                if (Checks.all(choice.checks(), context(player, "start[" + i + "].checks"))) {
                    return choice.moment();
                }
            }
            return choices.getLast().moment();
        }

        /** What a check at a field of the file is about: the player, "this NPC" and the roles' speakers. */
        private CheckContext context(ServerPlayer player, String field) {
            return new CheckContext(player, npc, speakers, file + ": " + field);
        }

        /**
         * A scene, near a player or, for null, at a place: then its audience isn't {@code player}. One for one player is per
         * player, played as the player's private copy.
         */
        BarkScene scene(SceneTemplate template, @Nullable ServerPlayer near) {
            BarkScene.Builder scene = BarkScene.builder().interruptWhenHurt(template.interruptWhenHurt());
            List<Step> steps = template.steps();
            for (int i = 0; i < steps.size(); i++) {
                switch (steps.get(i)) {
                    case Step.Line line -> scene.then(turn(line.turn()));
                    case Step.Wait wait -> waitHere(scene, wait, "steps[" + i + "]");
                }
            }
            template.range().ifPresent(scene::range);
            if (template.audience() == Audience.PLAYER) {
                Objects.requireNonNull(near, "a scene for one player is refused with no player");
                scene.perPlayer();
            }
            template.interruption().ifPresent(interruption -> scene.interruption(interruption(interruption)));
            return scene.build();
        }

        private void waitHere(BarkScene.Builder scene, Step.Wait wait, String field) {
            if (wait.replies().isEmpty()) {
                scene.waitHere(wait.name(), wait.timeout().orElseThrow()); // the loader gives a step with no replies a timeout
            } else if (wait.timeout().isPresent()) {
                scene.waitHere(wait.name(), replies(wait.replies(), wait.repliesUnder(), field), wait.timeout().getAsInt());
            } else {
                scene.waitHere(wait.name(), replies(wait.replies(), wait.repliesUnder(), field));
            }
        }

        private BarkMoment moment(String name, MomentSpec spec) {
            BarkMoment.Builder moment = BarkMoment.builder(name);
            spec.lines().forEach(line -> moment.then(turn(line)));
            if (!spec.replies().isEmpty()) {
                moment.replies(replies(spec.replies(), spec.repliesUnder(), "moments." + name));
            } else if (spec.next().isPresent()) {
                moment.next(spec.next().get());
            } else if (spec.end()) {
                moment.end();
            }
            spec.timeLimit().ifPresent(limit -> moment.timeLimit(limit.ticks(), limit.goTo()));
            return moment.build();
        }

        /**
         * The replies of a waiting step or moment.
         *
         * @param field the step's or moment's field in the file, which a missing check is logged with
         */
        private BarkReplies replies(List<ReplySpec> specs, Optional<String> under, String field) {
            List<BarkReply> replies = new ArrayList<>();
            for (int i = 0; i < specs.size(); i++) {
                replies.add(reply(specs.get(i), field + ".replies[" + i + "]"));
            }
            BarkReplies built = BarkReplies.of(replies);
            return under.map(role -> built.under(speaker(role))).orElse(built);
        }

        private BarkReply reply(ReplySpec spec, String field) {
            BarkReply reply = BarkReply.of(spec.id(), spec.text());
            if (spec.checked()) {
                Predicate<ServerPlayer> test = Predicates.of(spec, file + ": " + field);
                if (!spec.checks().isEmpty()) {
                    test = test.and(player -> Checks.all(spec.checks(), context(player, field + ".checks")));
                }
                reply = reply.showIf(test);
            }
            if (spec.byAnyone()) {
                reply = reply.byAnyone();
            }
            if (!spec.lines().isEmpty()) {
                reply = reply.then(spec.lines().stream().map(this::turn).toList());
            }
            if (spec.goTo().isPresent()) {
                reply = reply.goTo(spec.goTo().get());
            } else if (spec.end()) {
                reply = reply.end();
            }
            return reply;
        }

        /** A turn, or a one-of of its lines' turns, each with its own role, options, pause and reaction. */
        private BarkTurn turn(TurnSpec spec) {
            if (!spec.alternatives().isEmpty()) {
                return Scenes.oneOf(spec.alternatives().stream().map(this::turn).toList());
            }
            BarkTurn turn = BarkTurn.of(speaker(spec.role()), bark(spec.text(), spec.options())).pauseBefore(spec.pauseBefore());
            return spec.reaction().map(turn::reaction).orElse(turn);
        }

        private BarkInterruption interruption(InterruptionSpec spec) {
            BarkInterruption setting = spec.line();
            if (spec.say().isPresent()) {
                InterruptionSpec.Say say = spec.say().get();
                Bark line = bark(say.text(), say.options());
                setting = say.role().isPresent() ? setting.thenSay(speaker(say.role().get()), line) : setting.thenSay(line);
            }
            return spec.ends() ? setting.thenEnd() : setting;
        }

        private static Bark bark(Component text, LineOptions options) {
            Bark.Builder bark = Bark.of(text);
            options.applyTo(bark);
            return bark.build();
        }

        /** A role's speaker. Every role the file defines is filled, so only {@code player} may be missing, at a place. */
        private BarkSpeaker speaker(String role) {
            BarkSpeaker speaker = speakers.get(role);
            if (speaker == null) {
                throw new NoPlayer();
            }
            return speaker;
        }
    }
}
