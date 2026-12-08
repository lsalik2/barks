package net.slk.barks.core.trigger;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTrigger;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.CheckContext;
import net.slk.barks.core.data.Checks;
import net.slk.barks.core.data.ConversationTemplate;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.RoleFilling;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.SceneTemplate;
import net.slk.barks.core.data.SceneTemplate.Audience;
import net.slk.barks.core.data.SpeakerSpec;
import net.slk.barks.core.data.StartContext;
import net.slk.barks.core.data.TriggerLine;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.memory.MemoryScope;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.Scenes;
import net.slk.barks.core.trigger.TriggerRule.Play;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fires an engine's triggers. Its {@link TriggerIndex} is built from the definitions as they are when it is first needed, and
 * again whenever they reload.
 *
 * <p>An event tries the triggers about its NPC in the index's order, and the first that may fire and starts what it plays
 * wins. An NPC busy for a trigger skips it (see {@link #skipsAsBusy}): one a shared scene or conversation holds skips every
 * trigger whose start would be shared, and one the trigger's player has a private copy with skips every trigger, so a
 * {@code once} or a {@code wait} is never spent on a line or a start held back from them. Another player's private copy leaves
 * it free, and a {@code death} trigger is never skipped as busy, as its line is said from a point where the NPC died. One that
 * is speaking apart from private copies ({@link BarkEngine#isSpeakingApartFromPrivate}) skips the triggers of {@code idle} and
 * the world's events. A trigger may not fire when, for a right-click, the player is sneaking and it has
 * {@code sneak_skips}; when its {@code once} is used; when its {@code wait} hasn't passed; or when its checks don't hold,
 * which they never do with no player. The firing of a trigger with {@code once} or a {@code wait} is remembered, in game time
 * (the overworld's), as the trigger starts what it plays: in the NPC's memory of the player, or in the player's shared memory
 * for a {@code shared} trigger or one with no NPC. {@code once} and {@code wait} read it there. A trigger with neither leaves
 * nothing, as nothing would read it. With no player, as for idle chatter, the world's events and a hurt or a death no player
 * dealt (a mod's fake player is none: the loader glue leaves it out), a firing with {@code once} or a {@code wait} is kept
 * here instead, for the trigger and its NPC: a wait until it has passed, and a once for good. Either goes as the NPC dies or
 * is gone from the world for good (see {@link #removed}), or the server stops, and neither is saved.
 *
 * <p>A conversation or scene starts through {@link FileStarts}, the NPC playing the trigger's role, and a refusal (a role
 * unfilled, the player already talking) passes the event on to the next trigger. A file for one player
 * ({@code "audience": "player"}) starts as the player's private copy, and one with no player is refused. One a Java trigger
 * builds plays through the engine as one built in Java does, a per-player one as the trigger's player's private copy, refused
 * as a file's would be: when its player is in a conversation already, or one of its speakers is busy for it (it never waits
 * for them), or it is per player and the trigger has no player. A right-click's start refused only for its player's own
 * conversation or private copy ends those and starts instead, so the click switches the player to the clicked NPC (see
 * {@link #rightClick}). Each refusal is logged once for each trigger and reason until the index is built again, and so is
 * why a right-click's trigger stepped aside before it played anything (see {@link #steppedAside}). A Java trigger's check,
 * place or function that throws counts as not holding, or as building nothing, so the event passes on too; that is logged
 * once for each trigger until the index is built again, as the data reloads or a mod registers another trigger. A shared scene
 * or conversation that starts ends the line a trigger gave its NPC, if one shows still, so it needn't wait for it; a private
 * copy leaves it to the others who see it. One of a trigger's lines whose checks hold is said by the NPC, or by the trigger's
 * speaker when it has none, and a death trigger's from a point at the NPC's eyes, where it died; so is the line a Java trigger
 * builds. It replaces what its speaker is saying, unless that is this trigger's line, which is left to finish, and then nothing
 * new is said; a line said with {@code interrupt()} ends no private copy, nor a line waiting for a copy's player. The scenes
 * and conversations triggers started are kept by their NPC, and a private copy by its player too, until they end: each holds
 * its NPC against a plain right-click, a shared one every player's and a copy its player's, and against a sneaking one only
 * when its trigger's {@code sneak_skips} is false (see {@link #holdOn}); a click a shared one takes tries only the triggers
 * that would start the player's private copy (see {@link #rightClickForOnePlayer}). Only these hold clicks: a scene or
 * conversation a command or Java started, shared or a private copy, holds none. Each waits a minute at most for a reply at a
 * step with no time limit of its own, then ends CANCELLED (see {@link StartContext#replyLimitTicks}). One a right-click started
 * hands off as it ends {@code FINISHED} (see {@link #rightClick}).
 *
 * <p>Its {@link TriggerTicker} notices players coming near NPCs, walking into places and earning advancements, and NPCs due
 * idle chatter, and its {@link WorldEvents} night falling, day breaking and the rain, as the engine ticks; they fire those
 * triggers here. The engine fires those of hurt and death as an NPC is hurt or dies, and a mod or {@code /bark fire} those of
 * an event ({@link #fireEvent}).
 *
 * <p>Everything here runs on the server thread.
 */
public final class Triggers {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The events whose lines wait for an NPC to be quiet; the others replace what it is saying. */
    private static final Set<TriggerOn> QUIET_ONLY = EnumSet.of(TriggerOn.IDLE, TriggerOn.NIGHTFALL, TriggerOn.DAYBREAK,
            TriggerOn.RAIN_STARTS, TriggerOn.RAIN_STOPS);
    /**
     * The reason a trigger that plays lines steps aside when none of its lines' checks hold: one, made once, so a click it
     * steps aside for builds no text before the log's once-check ({@link #steppedAside}). Shared by every call, it is a
     * {@code MutableComponent} underneath, whose style and siblings a cast could change for all of them, so nothing here
     * changes it: the log reads its key and text, and {@link #whyNot} hands it to {@code /bark triggers}, which only puts it
     * in a line of its own as an argument.
     */
    private static final Component NO_LINE = reason("no_line", "none of its lines' checks hold");

    private final BarkEngine engine;
    private @Nullable TriggerIndex index;
    /** The definitions the index was built from: once they are swapped, it is built again. */
    private @Nullable BarksData indexedFrom;
    /** The triggers registered in Java the index was built with: once a mod registers another, it is built again. */
    private Map<Identifier, TriggerRule> indexedJava = Map.of();
    /** The refusals logged for each trigger since the index was built. */
    private final Map<Identifier, Set<String>> logged = new HashMap<>();
    /**
     * The reasons logged for each {@code right_click} trigger that stepped aside since the index was built, by their
     * translation keys (see {@link #steppedAside}). Its keys are the index's {@code right_click} triggers, and each set holds
     * at most the six reasons a right-click's trigger steps aside for (busy, sneaking, once, wait, checks and no line), so it
     * stays as small as the index until it is emptied as the index is built again.
     */
    private final Map<Identifier, Set<String>> loggedAside = new HashMap<>();
    /** The Java triggers whose callback threw, logged since the index was built. */
    private final Set<Identifier> failed = new HashSet<>();
    /**
     * The scenes and conversations triggers started, by their NPC and, for a private copy, its player, until they end: an NPC
     * has one shared at most, and one copy at most for each player.
     */
    private final Map<Held, Running> running = new HashMap<>();
    /** The line a trigger said, by its speaker, until it ends. */
    private final Map<BarkSpeaker, Said> saying = new HashMap<>();
    /**
     * When each trigger that fired with no player and has {@code once} or a {@code wait} may fire again for its NPC, in game
     * time, by NPC and trigger: never ({@link Long#MAX_VALUE}) for a once. No player's memory can keep them.
     */
    private final Map<UUID, Map<Identifier, Long>> waiting = new HashMap<>();
    /** Notices players coming near NPCs, walking into places and earning advancements, and NPCs due chatter. */
    private final TriggerTicker ticker;
    /** Notices night, day and the rain. */
    private final WorldEvents worldEvents;

    /**
     * Creates the triggers of an engine.
     *
     * @param engine the engine they play on
     */
    public Triggers(BarkEngine engine) {
        this.engine = engine;
        ticker = new TriggerTicker(this);
        worldEvents = new WorldEvents(this, engine);
    }

    /** What firing an event did. */
    public sealed interface Fired {
        /** No trigger fired. */
        record None() implements Fired {}

        /**
         * A trigger's line is said, or its line was showing already and is left to finish.
         *
         * @param handOff whether the trigger has {@code hand_off}
         */
        record Line(boolean handOff) implements Fired {}

        /** A trigger started a scene or conversation. */
        record Run() implements Fired {}
    }

    /**
     * Fires an event: the first of its triggers about the NPC, or of those with no NPC when there is none, that may fire and
     * starts what it plays.
     *
     * @param on the event
     * @param player the player it is for, or null if it has none
     * @param npc the NPC it is about, or null if it has none
     * @param named speakers for roles of the conversation or scene played, besides the NPC's role
     * @return what fired
     */
    public Fired fire(TriggerOn on, @Nullable ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> named) {
        return fire(on, player, npc, named, null, false);
    }

    /**
     * Fires the {@code death} triggers of an NPC that died, as {@link #fire} does, then forgets the once and the waits of
     * its triggers that fired with no player: they go with it.
     *
     * @param npc the NPC
     * @param by the player who dealt the blow, or null if none did
     * @return what fired
     */
    public Fired died(Entity npc, @Nullable ServerPlayer by) {
        Fired fired = fire(TriggerOn.DEATH, by, npc, Map.of());
        waiting.remove(npc.getUUID());
        return fired;
    }

    /**
     * Fires the {@code right_click} triggers about the NPC a player clicked, as {@link #fire} does. A scene or conversation
     * this starts hands off if the trigger has {@code hand_off}, or a reply picked or a moment begun in it has: as it ends
     * {@code FINISHED}, the click goes on to its usual action, with the same hand, if the player is still online and within
     * the reach vanilla allows a click on an entity.
     *
     * <p>A click switches the player to the clicked NPC's conversation or scene. A trigger whose start is refused only because
     * the player is in a conversation already, or in a private copy that holds one of its speakers, ends those as
     * PLAYER_LEFT, as walking away ends a conversation, its end event and {@code on_end} running, and then starts. Every other
     * reason it may be refused is decided first, and while one refuses it, nothing of the player's ends and the next trigger
     * is tried, as before. A click on the NPC the player is talking with never gets so far: that NPC is busy for the player,
     * or held by their own copy (see {@link #holdOn}). The triggers of other events don't switch: their start is still
     * refused for a player in a conversation.
     *
     * @param player the player who clicked
     * @param npc the NPC clicked
     * @param hand the hand the click was with
     * @return what fired
     */
    public Fired rightClick(ServerPlayer player, Entity npc, InteractionHand hand) {
        return fire(TriggerOn.RIGHT_CLICK, player, npc, Map.of(), hand, false);
    }

    /**
     * Fires the {@code right_click} triggers about an NPC that a shared scene or conversation a trigger started holds, as
     * {@link #rightClick} does, for one player's private copy alone. That run may not hold the NPC in the engine's scenes (a
     * role that says nothing, say), so only what can't start beside it as shared is tried: a trigger that would say lines or
     * start a shared conversation or scene is passed over, and a conversation or scene a Java trigger's function builds is
     * refused, nothing said or started, unless it is per player. So the shared run a trigger keeps by the NPC is never
     * replaced by another.
     *
     * @param player the player who clicked
     * @param npc the NPC clicked
     * @param hand the hand the click was with
     * @return what fired
     */
    public Fired rightClickForOnePlayer(ServerPlayer player, Entity npc, InteractionHand hand) {
        return fire(TriggerOn.RIGHT_CLICK, player, npc, Map.of(), hand, true);
    }

    /**
     * Fires an event: {@code hand} is the hand of the right-click it is, which what it starts hands off with, or null; and
     * {@code forOnePlayer} whether only a private copy for the player may start (see {@link #rightClickForOnePlayer}).
     */
    private Fired fire(TriggerOn on, @Nullable ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> named,
            @Nullable InteractionHand hand, boolean forOnePlayer) {
        TriggerIndex triggers = currentIndex();
        List<TriggerRule> rules = npc != null ? triggers.forNpc(on, npc) : withoutNpc(triggers.ofKind(on));
        ServerLevel level = levelOf(player, npc);
        if (rules.isEmpty() || level == null) {
            if (rules.isEmpty() && on == TriggerOn.RIGHT_CLICK && npc != null && LOGGER.isDebugEnabled()) {
                LOGGER.debug("No Barks right_click trigger is about {}", npc.getName().getString());
            }
            return new Fired.None();
        }
        long now = level.getServer().overworld().getGameTime();
        for (TriggerRule rule : rules) {
            Fired fired = attempt(rule, player, npc, named, level, now, hand, forOnePlayer);
            if (!(fired instanceof Fired.None)) {
                return fired;
            }
        }
        return new Fired.None();
    }

    /**
     * Fires an {@code event} trigger's event for a player, as a mod or {@code /bark fire} does: the first of the triggers on
     * that event, in the index's order, that may fire and starts what it plays. One with {@code who} plays through the NPC
     * named, if it matches that, whatever its distance; with none named, through the nearest free match within its distance of
     * the player, as a place's NPC is found (see {@link TriggerTicker}). Lines with no {@code who} and no speaker are said by
     * the NPC named, any entity but a player. An NPC named that is gone is none, and a trigger that finds no NPC this way is
     * passed over. Any other trigger with no {@code who} plays as it would with no NPC, its lines said by its speaker. Nothing
     * is kept for later: an event that nothing played is gone.
     *
     * @param event the event's id
     * @param player the player it is for
     * @param npc the NPC it is about, or null for the nearest of each trigger's
     * @return true if a trigger played, or its line showed already and is left to finish
     */
    public boolean fireEvent(Identifier event, ServerPlayer player, @Nullable Entity npc) {
        Entity named = npc == null || npc.isRemoved() || npc instanceof Player ? null : npc; // a player is never an NPC
        for (TriggerRule rule : currentIndex().ofKind(TriggerOn.EVENT)) {
            if (!rule.event().equals(Optional.of(event))) {
                continue;
            }
            // Lines with neither who nor a speaker have only the NPC named to say them, as has a Java trigger's line with no who.
            boolean needsNpc = rule.who().isPresent() || rule.play() instanceof Play.Lines lines && lines.speaker().isEmpty()
                    || rule.play() instanceof Play.JavaLine;
            Entity about = !needsNpc ? null
                    : rule.who().isEmpty() ? named
                    : npc == null ? ticker.nearestFree(player, rule)
                    : named != null && TriggerTicker.isNpc(rule, named) ? named : null;
            if (needsNpc && about == null) {
                continue;
            }
            if (!(fireOne(rule, player, about) instanceof Fired.None)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fires one trigger, as {@link #fire} tries each of an event's: for an event the ticker or the world's events noticed,
     * which know which of the event's triggers it was for.
     *
     * @param rule the trigger
     * @param player the player it is for, or null if it has none
     * @param npc the NPC it is about, or null if it has none
     * @return what fired
     */
    Fired fireOne(TriggerRule rule, @Nullable ServerPlayer player, @Nullable Entity npc) {
        ServerLevel level = levelOf(player, npc);
        return level == null ? new Fired.None()
                : attempt(rule, player, npc, Map.of(), level, level.getServer().overworld().getGameTime(), null, false);
    }

    /**
     * Plays what a trigger plays if it may fire: what fired, or none if it may not or what it plays didn't start. For one
     * player's private copy alone, a trigger whose start would be shared is passed over first. A right-click's trigger that
     * may not fire logs why (see {@link #steppedAside}).
     */
    private Fired attempt(TriggerRule rule, @Nullable ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> named,
            ServerLevel level, long now, @Nullable InteractionHand hand, boolean forOnePlayer) {
        if (forOnePlayer && starts(rule) == Starts.SHARED) {
            return new Fired.None();
        }
        Map<String, BarkSpeaker> roles = roles(rule, npc, named);
        Optional<Component> why = mayNotFire(rule, player, npc, roles, now);
        if (why.isPresent()) {
            if (hand != null && player != null && npc != null) {
                steppedAside(rule, player, npc, why.get());
            }
            return new Fired.None();
        }
        return play(rule, player, npc, level, roles, now, hand, forOnePlayer);
    }

    /**
     * Tells whether a scene or conversation a trigger started is playing with this NPC: a shared one, or any player's private
     * copy.
     *
     * @param npc the NPC
     * @return true until they all end
     */
    public boolean runningOn(Entity npc) {
        BarkSpeaker speaker = BarkSpeaker.of(npc);
        for (Held held : running.keySet()) {
            if (held.npc().equals(speaker)) {
                return true;
            }
        }
        return false;
    }

    /** How the scenes and conversations triggers started hold an NPC against a player's right-click. */
    public enum Hold {
        /** None holds it for the player: the click is the NPC's own, as if it were free of private copies. */
        NONE,
        /** One holds it for the player, and lets this sneaking click by to its usual action, firing no trigger. */
        PASSES,
        /** The player's own private copy holds it: the click is taken, and fires no trigger. */
        OWN,
        /**
         * A shared one holds it: the click is taken, after the NPC's triggers that may still start the player's private copy
         * have had their chance (see {@link #rightClickForOnePlayer}).
         */
        SHARED
    }

    /**
     * Tells how a scene or conversation a trigger started holds this NPC against a player's right-click. The player's own
     * private copy decides for them, else the shared one; other players' copies don't. While it plays, it takes the click,
     * unless the player is sneaking and its trigger has {@code sneak_skips}, as every trigger has but a {@code right_click} one
     * that turns it off.
     *
     * @param npc the NPC clicked
     * @param player the player who clicked
     * @return how it holds the NPC for them
     */
    public Hold holdOn(Entity npc, ServerPlayer player) {
        if (running.isEmpty()) {
            return Hold.NONE;
        }
        BarkSpeaker speaker = BarkSpeaker.of(npc);
        boolean sneaking = player.isShiftKeyDown();
        Running own = running.get(new Held(speaker, player.getUUID()));
        if (own != null) {
            return own.holds(sneaking) ? Hold.OWN : Hold.PASSES;
        }
        Running shared = running.get(new Held(speaker, null));
        if (shared != null) {
            return shared.holds(sneaking) ? Hold.SHARED : Hold.PASSES;
        }
        return Hold.NONE;
    }

    /**
     * Fires these triggers instead of the definitions', until they reload. The refusals are logged afresh.
     *
     * @param index the triggers
     */
    public void index(TriggerIndex index) {
        use(index, Definitions.current(), TriggerIndex.registered());
    }

    /**
     * Tells the first reason a trigger about this NPC wouldn't fire now, as an event of its kind would try it. A Java
     * trigger's function, which may build a shared conversation or scene or a private copy, is said to be busy while a shared
     * one holds the NPC: only a per-player result would start, which can't be known before the function runs.
     *
     * @param rule the trigger
     * @param player the player it would be for, or null for none
     * @param npc the NPC
     * @return why not, or empty if it would fire
     * @throws IllegalArgumentException if the NPC is on the client
     */
    public Optional<Component> whyNot(TriggerRule rule, @Nullable ServerPlayer player, Entity npc) {
        ServerLevel level = levelOf(player, npc);
        if (level == null) {
            throw new IllegalArgumentException("triggers fire on the server, so the NPC is the server's: " + npc);
        }
        if (starts(rule) == Starts.EITHER && engine.scenes().isClaimedShared(BarkSpeaker.of(npc))) {
            return Optional.of(busyReason());
        }
        Map<String, BarkSpeaker> roles = roles(rule, npc, Map.of());
        Optional<Component> why = mayNotFire(rule, player, npc, roles, level.getServer().overworld().getGameTime());
        if (why.isEmpty() && rule.play() instanceof Play.Lines lines && pickable(rule, lines, player, npc, roles).isEmpty()) {
            return Optional.of(NO_LINE);
        }
        return why;
    }

    /**
     * Checks the players due a check on this tick, and the chatter due (see {@link TriggerTicker}), and every
     * {@value WorldEvents#EVERY} ticks each level (see {@link WorldEvents}). The engine calls it on the server thread at the
     * end of each server tick.
     *
     * @param server the server
     */
    public void tick(MinecraftServer server) {
        ticker.tick(server);
        if (Math.floorMod(server.getTickCount(), WorldEvents.EVERY) == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                worldEvents.tick(level);
            }
            long now = server.overworld().getGameTime();
            waiting.values().removeIf(byTrigger -> {
                byTrigger.values().removeIf(until -> until <= now);
                return byTrigger.isEmpty();
            });
        }
    }

    /**
     * Forgets where a player was, as they join, respawn or change dimension: their next check only records where they are,
     * so being put next to an NPC or inside a place isn't coming near or walking in. The loader glue calls it on the server
     * thread.
     *
     * @param player the player
     */
    public void arrived(ServerPlayer player) {
        ticker.forget(player);
    }

    /**
     * Forgets the once and the waits an NPC's triggers kept with no player, as the NPC is gone from the world for good: killed,
     * or discarded, as a mob that despawns is. One saved with its chunk, or changing dimension, keeps them. The loader glue
     * calls it on the server thread as any entity leaves a level.
     *
     * @param entity the entity
     */
    public void removed(Entity entity) {
        Entity.RemovalReason reason = entity.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) {
            waiting.remove(entity.getUUID());
        }
    }

    /**
     * Forgets a player who left the game, and the advancements they had done: as they join again, their first check only
     * records those. The loader glue calls it on the server thread.
     *
     * @param player the player
     */
    public void left(ServerPlayer player) {
        ticker.left(player);
    }

    /**
     * Forgets everything, as the server stops: the scenes, conversations and lines have ended with it, and the once and the
     * waits kept here and the world's events start afresh.
     */
    public void clear() {
        index = null;
        indexedFrom = null;
        indexedJava = Map.of();
        logged.clear();
        loggedAside.clear();
        failed.clear();
        running.clear();
        saying.clear();
        waiting.clear();
        ticker.clear();
        worldEvents.clear();
    }

    /**
     * Gives the triggers that fire now, as {@code /bark triggers} lists them: the index, built again first if the definitions
     * were swapped, or a mod registered a trigger in Java, since it was built.
     *
     * @return the index
     */
    public TriggerIndex currentIndex() {
        BarksData now = Definitions.current();
        Map<Identifier, TriggerRule> java = TriggerIndex.registered();
        TriggerIndex built = index;
        if (built == null || now != indexedFrom || java != indexedJava) {
            built = TriggerIndex.of(now, java);
            use(built, now, java);
        }
        return built;
    }

    private void use(TriggerIndex index, BarksData from, Map<Identifier, TriggerRule> java) {
        this.index = index;
        indexedFrom = from;
        indexedJava = java;
        logged.clear();
        loggedAside.clear();
        failed.clear();
    }

    private static List<TriggerRule> withoutNpc(List<TriggerRule> rules) {
        return rules.stream().filter(rule -> rule.who().isEmpty()).toList();
    }

    /** The level an event happens in: the NPC's, else the player's; null for an NPC on the client, or neither. */
    private static @Nullable ServerLevel levelOf(@Nullable ServerPlayer player, @Nullable Entity npc) {
        if (npc != null) {
            return npc.level() instanceof ServerLevel level ? level : null;
        }
        return player == null ? null : player.level();
    }

    /** The first reason a trigger may not fire, before what it plays is tried. */
    private Optional<Component> mayNotFire(TriggerRule rule, @Nullable ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> roles,
            long now) {
        if (npc != null) {
            BarkSpeaker speaker = BarkSpeaker.of(npc);
            if (skipsAsBusy(rule, player, speaker)) {
                return Optional.of(busyReason());
            }
            if (QUIET_ONLY.contains(rule.on()) && engine.isSpeakingApartFromPrivate(speaker)) {
                return Optional.of(reason("speaking", "it's speaking"));
            }
        }
        if (player == null) {
            Long until = npc == null ? null : waiting.getOrDefault(npc.getUUID(), Map.of()).get(rule.id());
            if (until != null && until > now) {
                return Optional.of(rule.once() ? reason("once", "used once already") : reason("wait", "waiting %s more ticks", until - now));
            }
            return rule.checks().isEmpty() && rule.javaChecks().isEmpty() ? Optional.empty()
                    : Optional.of(reason("checks", "its checks don't hold"));
        }
        if (rule.on() == TriggerOn.RIGHT_CLICK && rule.sneakSkips() && player.isShiftKeyDown()) {
            return Optional.of(reason("sneaking", "the player is sneaking"));
        }
        if (rule.once() || rule.waitTicks().isPresent()) {
            Long last = memory(rule, player, npc).read().fired().get(rule.id());
            if (last != null && rule.once()) {
                return Optional.of(reason("once", "used once already"));
            }
            long left = last == null ? 0 : last + rule.waitTicks().orElse(0) - now;
            if (left > 0) {
                return Optional.of(reason("wait", "waiting %s more ticks", left));
            }
        }
        if (!Checks.all(rule.checks(), context(rule, player, npc, roles, "checks")) || !javaChecksHold(rule, player)) {
            return Optional.of(reason("checks", "its checks don't hold"));
        }
        return Optional.empty();
    }

    /**
     * Tells whether a trigger skips an NPC as busy, for the player it fires for. Whatever it plays, it skips an NPC the player
     * has a private copy with, as their copy would hold back from them what it says or starts. Then, while a shared scene or
     * conversation holds the NPC, it skips it if what it plays would start shared: lines, and a shared scene or conversation.
     * A file for one player ({@code "audience": "player"}) would start as the player's private copy, so it skips the NPC only
     * when the shared conversation that holds it is the player's own, which a copy would hide from them; with no player, it
     * goes on to be refused for that. What a Java trigger's function builds may be either, so it skips the NPC only when no
     * private copy could start: with no player, or with the player in that shared conversation. Otherwise the function runs,
     * and a shared result is refused as busy as it starts. Other players' private copies never make the NPC busy. A
     * {@code death} trigger never skips its NPC: its line is said from a point where the NPC died, which neither a scene nor a
     * copy holds. The ticker asks it to find a trigger's nearest free NPC.
     *
     * @param rule the trigger
     * @param player the player it fires for, or null for none
     * @param npc the NPC
     * @return true if the NPC is busy for it
     */
    boolean skipsAsBusy(TriggerRule rule, @Nullable ServerPlayer player, BarkSpeaker npc) {
        return skipsAsBusy(rule, player, npc, heldShared(npc));
    }

    /**
     * Tells whether a trigger skips an NPC as busy, as {@link #skipsAsBusy(TriggerRule, ServerPlayer, BarkSpeaker)} does,
     * for a caller that has already asked {@link #heldShared} of the NPC.
     *
     * @param rule the trigger
     * @param player the player it fires for, or null for none
     * @param npc the NPC
     * @param heldShared whether a shared scene or conversation holds the NPC, as {@link #heldShared} answered
     * @return true if the NPC is busy for it
     */
    boolean skipsAsBusy(TriggerRule rule, @Nullable ServerPlayer player, BarkSpeaker npc, boolean heldShared) {
        if (rule.on() == TriggerOn.DEATH) {
            return false; // its line is said from a point where the NPC died, which no scene holds
        }
        Scenes scenes = engine.scenes();
        if (player != null && scenes.privateRunOf(npc, player.getUUID()) != null) {
            return true;
        }
        if (!heldShared) {
            return false;
        }
        return switch (starts(rule)) {
            case SHARED -> true;
            case PER_PLAYER -> player != null && scenes.isClaimedFor(npc, player.getUUID());
            case EITHER -> player == null || scenes.isClaimedFor(npc, player.getUUID());
        };
    }

    /**
     * Tells whether a shared scene or conversation holds an NPC, as {@link #skipsAsBusy} reads it: the ticker prefers an NPC
     * none holds.
     *
     * @param npc the NPC
     * @return true if a shared one holds it
     */
    boolean heldShared(BarkSpeaker npc) {
        return engine.scenes().isClaimedShared(npc);
    }

    /** How what a trigger plays would hold its NPC, as {@link #skipsAsBusy} needs to know. */
    private enum Starts {
        /** As lines, or a shared scene or conversation. */
        SHARED,
        /** As a private copy for the trigger's player: a file for one player. */
        PER_PLAYER,
        /** Either: what a Java trigger's function builds, which is known only once it runs. */
        EITHER
    }

    /**
     * How what a trigger plays would hold its NPC: a file's audience, as the definitions hold it now, which a start reads too.
     * A file that isn't there plays nothing, which counts as shared.
     */
    private static Starts starts(TriggerRule rule) {
        return switch (rule.play()) {
            case Play.FileConversation talk -> forOnePlayer(Definitions.current().conversation(talk.conversation())
                    .map(ConversationTemplate::audience));
            case Play.FileScene scene -> forOnePlayer(Definitions.current().scene(scene.scene()).map(SceneTemplate::audience));
            case Play.Lines lines -> Starts.SHARED;
            case Play.JavaLine line -> Starts.SHARED;
            case Play.JavaConversation talk -> Starts.EITHER;
            case Play.JavaScene scene -> Starts.EITHER;
        };
    }

    private static Starts forOnePlayer(Optional<Audience> audience) {
        return audience.filter(Audience.PLAYER::equals).isPresent() ? Starts.PER_PLAYER : Starts.SHARED;
    }

    /** Whether a Java trigger's checks all hold: one that throws doesn't (see {@link #threw}). */
    private boolean javaChecksHold(TriggerRule rule, ServerPlayer player) {
        for (Predicate<ServerPlayer> check : rule.javaChecks()) {
            try {
                if (!check.test(player)) {
                    return false;
                }
            } catch (Throwable e) {
                Callbacks.rethrowIfFatal(e);
                threw(rule, "check", "doesn't hold", e);
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether a player's feet are in a {@code place} trigger's place, as the ticker asks each check: a place a mod's Java
     * gives that throws counts as not holding (see {@link #threw}), so the player's other places are still checked.
     *
     * @param rule the trigger
     * @param player the player
     * @return true if they are inside
     */
    boolean inside(TriggerRule rule, ServerPlayer player) {
        Optional<Predicate<ServerPlayer>> place = rule.place();
        if (place.isEmpty()) {
            return false;
        }
        try {
            return place.get().test(player);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatal(e);
            threw(rule, "place", "doesn't hold", e);
            return false;
        }
    }

    /**
     * Builds what a Java trigger plays for a firing, with what it is told of it: null if its function gives null, or throws
     * (see {@link #threw}).
     */
    private <T> @Nullable T built(TriggerRule rule, Function<BarkTrigger.Context, @Nullable T> build, ServerLevel level,
            @Nullable ServerPlayer player, @Nullable Entity npc) {
        try {
            return build.apply(new Firing(rule.id(), level, Optional.ofNullable(player), Optional.ofNullable(npc)));
        } catch (Throwable e) {
            Callbacks.rethrowIfFatal(e);
            threw(rule, "function", "plays nothing", e);
            return null;
        }
    }

    /**
     * Logs a Java trigger's callback that threw, with its error, once for each trigger until the index is built again. Like a
     * mod's other callbacks, anything but a fatal error counts (see {@link Callbacks}): an exception of any kind, even one a
     * lambda throws sneakily; a linkage error, as a check that touches a mod that isn't there throws; or another error.
     */
    private void threw(TriggerRule rule, String what, String so, Throwable e) {
        if (failed.add(rule.id())) {
            LOGGER.warn("Barks trigger {}'s {} failed with an error, so it {} (logged once for this trigger, until the data reloads)",
                    rule.id(), what, so, e);
        }
    }

    /** The reason a trigger skips an NPC that is busy for it. */
    private static Component busyReason() {
        return reason("busy", "it's in a scene or conversation");
    }


    private static Component reason(String key, String fallback, Object... args) {
        return Component.translatableWithFallback("barks.triggers.why." + key, fallback, args);
    }

    /** Where a trigger's firings are remembered: the NPC's memory of the player, or the player's shared memory. */
    private static MemoryScope memory(TriggerRule rule, ServerPlayer player, @Nullable Entity npc) {
        return rule.shared() || npc == null ? MemoryScope.shared(player) : MemoryScope.of(BarkSpeaker.of(npc), player);
    }

    private static CheckContext context(TriggerRule rule, ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> roles,
            String field) {
        return new CheckContext(player, npc, roles, rule.file() + ": " + field);
    }

    /** The speakers named for the conversation or scene a trigger plays: the NPC plays the trigger's role. */
    private static Map<String, BarkSpeaker> roles(TriggerRule rule, @Nullable Entity npc, Map<String, BarkSpeaker> named) {
        Optional<String> role = rule.role();
        if (npc == null || role.isEmpty()) {
            return named;
        }
        Map<String, BarkSpeaker> roles = new HashMap<>(named);
        roles.put(role.get(), BarkSpeaker.of(npc));
        return roles;
    }

    /**
     * Plays what a trigger that may fire plays: {@code hand} is the right-click's that fired it, or null; with
     * {@code forOnePlayer}, a Java trigger's shared result is refused.
     */
    private Fired play(TriggerRule rule, @Nullable ServerPlayer player, @Nullable Entity npc, ServerLevel level,
            Map<String, BarkSpeaker> roles, long now, @Nullable InteractionHand hand, boolean forOnePlayer) {
        return switch (rule.play()) {
            case Play.FileConversation talk -> player == null ? new Fired.None() : run(rule, talk.conversation().toString(), player, npc,
                    now, hand, start -> FileStarts.talk(engine, talk.conversation(), player, roles, start),
                    BarkConversationHandle::onFinish, BarkConversationHandle::perPlayer);
            case Play.FileScene scene -> {
                // Its roles are filled around the player, as a scene played near one is; with none, around the NPC.
                Vec3 at = player != null ? player.position() : Objects.requireNonNull(npc, "an event in a level has a player or an NPC").position();
                yield run(rule, scene.scene().toString(), player, npc, now, hand,
                        start -> FileStarts.play(engine, scene.scene(), level, at, player, roles, start), BarkSceneHandle::onFinish,
                        BarkSceneHandle::perPlayer);
            }
            case Play.Lines lines -> say(rule, lines.speaker(), player, npc, level, now, () -> {
                Bark picked = pick(rule, lines, player, npc, roles);
                if (picked == null && hand != null && player != null && npc != null) {
                    steppedAside(rule, player, npc, NO_LINE);
                }
                return picked;
            });
            case Play.JavaConversation talk -> {
                BarkConversation conversation = player == null ? null : built(rule, talk.talks(), level, player, npc);
                yield conversation == null ? new Fired.None() : run(rule, conversation.id().map(Identifier::toString)
                        .orElse("a conversation built in Java"), player, npc, now, hand,
                        start -> javaTalk(conversation, player, forOnePlayer, start.switches()), BarkConversationHandle::onFinish,
                        BarkConversationHandle::perPlayer);
            }
            case Play.JavaScene scene -> {
                BarkScene built = built(rule, scene.plays(), level, player, npc);
                yield built == null ? new Fired.None() : run(rule, "a scene built in Java", player, npc, now, hand,
                        start -> javaPlay(built, player, forOnePlayer, start.switches()), BarkSceneHandle::onFinish,
                        BarkSceneHandle::perPlayer);
            }
            case Play.JavaLine line -> say(rule, Optional.empty(), player, npc, level, now, () -> built(rule, line.says(), level, player, npc));
        };
    }

    /**
     * Starts a conversation a Java trigger built, through the engine, as a file's would start, a per-player one as the
     * player's private copy: refused, not waiting, if its player is in a conversation already, or, for a shared one, in a
     * private copy with one of its speakers, which would hide it from them, or if one of its speakers is busy for it (see
     * {@link #busy}), or if it is shared and only a private copy may start ({@link #rightClickForOnePlayer}); and once
     * started, waiting a minute at most for a reply at a moment with no time limit (see {@link StartContext#REPLY_LIMIT_TICKS}).
     * One that switches counts the player's own conversations and private copies as ended, as a file's does (see
     * {@link FileStarts}): once nothing else refuses it, those that keep it from them end as PLAYER_LEFT, and it starts.
     */
    private BarkStart<BarkConversationHandle> javaTalk(BarkConversation conversation, ServerPlayer player, boolean forOnePlayer,
            boolean switches) {
        if (forOnePlayer && !conversation.perPlayer()) {
            return BarkStart.refused(heldForOnePlayer());
        }
        Scenes scenes = engine.scenes();
        if (!switches && scenes.isTalking(player.getUUID())) {
            return BarkStart.refused(Component.translatableWithFallback("barks.start.player_busy", "%s is already in a conversation.",
                    player.getName().getString()));
        }
        Set<BarkSpeaker> speakers = Scenes.speakersOf(conversation);
        if (!switches && !conversation.perPlayer() && scenes.hasPrivateRunWith(player.getUUID(), speakers)) {
            return BarkStart.refused(FileStarts.inPrivateCopy(player));
        }
        Optional<Component> busy = busy(speakers, conversation.perPlayer() ? player : null, switches ? player : null);
        if (busy.isPresent()) {
            return BarkStart.refused(busy.get());
        }
        Supplier<BarkConversationHandle> talk = () -> engine.talk(conversation, player, null, OptionalInt.of(StartContext.REPLY_LIMIT_TICKS));
        return BarkStart.of(switches ? scenes.switchTo(player.getUUID(), true, speakers, true, talk) : talk.get());
    }

    /**
     * Plays a scene a Java trigger built, as {@link #javaTalk} starts a conversation, a per-player one as the trigger's
     * player's private copy: refused if a speaker is busy for it, if it is per player and the trigger has no player, or if it
     * is shared and only a private copy may start ({@link #rightClickForOnePlayer}); and waiting a minute at most for a reply
     * at a step with no timeout. One that switches counts the player's own conversations and private copies as ended, and once
     * nothing else refuses it, those that keep it from them end as PLAYER_LEFT, and it plays.
     */
    private BarkStart<BarkSceneHandle> javaPlay(BarkScene scene, @Nullable ServerPlayer player, boolean forOnePlayer, boolean switches) {
        if (forOnePlayer && !scene.perPlayer()) {
            return BarkStart.refused(heldForOnePlayer());
        }
        if (scene.perPlayer() && player == null) {
            return BarkStart.refused(Component.translatableWithFallback("barks.start.java_needs_player",
                    "It is per player, so it needs a player."));
        }
        Set<BarkSpeaker> speakers = Scenes.speakersOf(scene);
        ServerPlayer switching = switches ? player : null;
        Optional<Component> busy = busy(speakers, scene.perPlayer() ? player : null, switching);
        if (busy.isPresent()) {
            return BarkStart.refused(busy.get());
        }
        Supplier<BarkSceneHandle> play = () -> engine.play(scene, player, null, OptionalInt.of(StartContext.REPLY_LIMIT_TICKS));
        return BarkStart.of(switching != null ? engine.scenes().switchTo(switching.getUUID(), false, speakers, scene.perPlayer(), play)
                : play.get());
    }

    /**
     * Why a Java trigger's shared conversation or scene doesn't start through a shared run a trigger started with its NPC,
     * where only a player's private copy may start (see {@link #rightClickForOnePlayer}).
     */
    private static Component heldForOnePlayer() {
        return Component.translatableWithFallback("barks.start.java_held", "Its NPC is in a scene or conversation a trigger started, "
                + "so only a per-player one can start beside it.");
    }

    /**
     * Why these speakers can't start, if one is busy, as {@link RoleFilling} finds a file's ({@link Scenes#busyFor}): for a
     * shared start, one a shared scene or conversation holds; for a player's private copy, one they already have a scene or
     * conversation with. A start that switches counts its player's own conversations and private copies as ended: for it, a
     * shared start's speaker is busy only in another shared scene or conversation, and a private copy's never is. It is a
     * reason that names none of them, so it is logged once for the trigger, whichever speaker is busy.
     *
     * @param privatePlayer the player whose private copy it would be, or null for a shared start
     * @param switching the player of a start that switches, or null for one that doesn't
     */
    private Optional<Component> busy(Set<BarkSpeaker> speakers, @Nullable ServerPlayer privatePlayer, @Nullable ServerPlayer switching) {
        Predicate<BarkSpeaker> held = engine.scenes().busyFor(privatePlayer == null ? null : privatePlayer.getUUID(),
                switching == null ? null : switching.getUUID());
        for (BarkSpeaker speaker : speakers) {
            if (held.test(speaker)) {
                return Optional.of(Component.translatableWithFallback("barks.start.java_speaker_busy",
                        "One of its speakers is already in a scene or conversation."));
            }
        }
        return Optional.empty();
    }

    /**
     * Starts a trigger's conversation or scene, and keeps it by its NPC, and a private copy by its player too, until it ends;
     * or logs why it couldn't. A right-click's start that is refused while its player has a conversation or private copy of
     * their own is tried again as one that switches (see {@link StartContext#switching()}): counting those as ended, it
     * decides every other reason it may be refused, and only if none does, ends those that keep it from the player as
     * PLAYER_LEFT and starts. The refusal logged is that try's, the reason other than the player's own. A shared one ends the
     * line a trigger gave its NPC, if one shows still; a private copy leaves it be, for the others who see it. One a
     * right-click started hands off as it ends {@code FINISHED}, if it was asked to.
     *
     * @param played the conversation or scene, as its refusal is logged: its id, or what it is
     * @param hand the hand of the right-click that fired the trigger, or null for another event
     * @param start starts it, with what started it
     * @param whenEnded gives the handle a callback for its end
     * @param perPlayer tells whether the handle's is a player's private copy
     */
    private <H> Fired run(TriggerRule rule, String played, @Nullable ServerPlayer player, @Nullable Entity npc, long now,
            @Nullable InteractionHand hand, Function<StartContext, BarkStart<H>> start, BiConsumer<H, Consumer<BarkOutcome>> whenEnded,
            Predicate<H> perPlayer) {
        Running run = new Running(rule.handOff(), rule.sneakSkips());
        StartContext context = new StartContext(npc, run::handOff);
        BarkStart<H> started = start.apply(context);
        if (started.handle().isEmpty() && hand != null && player != null && !engine.scenes().isSwitching(player.getUUID())
                && engine.scenes().hasOwnRuns(player.getUUID())) {
            // A right-click's start the player's own conversations or private copies may have refused: tried again counting them
            // as ended, it ends those that keep it from the player and starts only if nothing else refuses it. A click made
            // from inside a switch's ends, while the player is mid-switch, isn't tried again.
            started = start.apply(context.switching());
        }
        Optional<H> handle = started.handle();
        if (handle.isEmpty()) {
            refused(rule, played, started.problem().orElseThrow());
            return new Fired.None();
        }
        fired(rule, player, npc, now);
        if (npc != null) {
            BarkSpeaker speaker = BarkSpeaker.of(npc);
            // A per-player start always has its player: one with none is refused.
            Held held = new Held(speaker, perPlayer.test(handle.get()) ? Objects.requireNonNull(player, "a private copy's player").getUUID()
                    : null);
            if (held.player() == null) {
                Said said = saying.remove(speaker);
                if (said != null) {
                    said.handle().cancel(); // a chatter or hurt line: the scene or conversation needn't wait for it
                }
            }
            running.put(held, run);
            whenEnded.accept(handle.get(), outcome -> {
                running.remove(held, run);
                if (outcome == BarkOutcome.FINISHED && run.willHandOff() && player != null && hand != null) {
                    handOff(player, npc, hand);
                }
            });
        }
        return new Fired.Run();
    }

    /**
     * Says a trigger's line, unless its speaker is saying one of this trigger's already: the NPC, from where its eyes are for a
     * death, or the trigger's speaker when it has no NPC. The line is asked for only then, and is said replacing what its
     * speaker is saying, except for idle chatter and the world's events, whose NPC is quiet.
     *
     * @param spec who says it when the trigger has no NPC, or empty for no one
     * @param line gives the line, or null for none: one of a file's lines whose checks hold, or what a Java trigger builds
     */
    private Fired say(TriggerRule rule, Optional<SpeakerSpec> spec, @Nullable ServerPlayer player, @Nullable Entity npc, ServerLevel level,
            long now, Supplier<@Nullable Bark> line) {
        BarkSpeaker speaker;
        if (npc == null) {
            speaker = spec.map(given -> speaker(given, player, level)).orElse(null);
        } else {
            speaker = rule.on() == TriggerOn.DEATH ? BarkSpeaker.at(level, npc.getEyePosition()) : BarkSpeaker.of(npc);
        }
        if (speaker == null) {
            return new Fired.None();
        }
        Said showing = saying.get(speaker);
        if (showing != null && showing.trigger().equals(rule.id()) && !showing.handle().isDone()) {
            return new Fired.Line(rule.handOff()); // its own line is left to finish
        }
        Bark bark = line.get();
        if (bark == null) {
            return new Fired.None();
        }
        BarkHandle handle = engine.say(speaker, bark.toBuilder().interrupt(!QUIET_ONLY.contains(rule.on())).build());
        fired(rule, player, npc, now);
        Said said = new Said(rule.id(), handle);
        saying.put(speaker, said);
        handle.onFinish(outcome -> saying.remove(speaker, said));
        return new Fired.Line(rule.handOff());
    }

    /** One of a trigger's lines whose checks hold, picked at random, or null if none's hold. */
    private static @Nullable Bark pick(TriggerRule rule, Play.Lines lines, @Nullable ServerPlayer player, @Nullable Entity npc,
            Map<String, BarkSpeaker> roles) {
        List<TriggerLine> pickable = pickable(rule, lines, player, npc, roles);
        if (pickable.isEmpty()) {
            return null;
        }
        TriggerLine line = pickable.get(ThreadLocalRandom.current().nextInt(pickable.size()));
        Bark.Builder bark = Bark.of(line.text());
        line.options().applyTo(bark);
        return bark.build();
    }

    /** A trigger's lines whose checks hold: with no player, only those with no checks. */
    private static List<TriggerLine> pickable(TriggerRule rule, Play.Lines lines, @Nullable ServerPlayer player, @Nullable Entity npc,
            Map<String, BarkSpeaker> roles) {
        List<TriggerLine> pickable = new ArrayList<>(lines.lines().size());
        for (int i = 0; i < lines.lines().size(); i++) {
            TriggerLine line = lines.lines().get(i);
            if (line.checks().isEmpty()
                    || (player != null && Checks.all(line.checks(), context(rule, player, npc, roles, "lines[" + i + "].checks")))) {
                pickable.add(line);
            }
        }
        return pickable;
    }

    /** The speaker of a trigger with no NPC: null for one on the player or their screen, with no player. */
    private static @Nullable BarkSpeaker speaker(SpeakerSpec spec, @Nullable ServerPlayer player, ServerLevel level) {
        return switch (spec) {
            case SpeakerSpec.ThePlayer self -> player == null ? null : BarkSpeaker.of(player);
            case SpeakerSpec.Fixed fixed -> switch (fixed.role()) {
                case RoleSpec.Block block -> BarkSpeaker.atBlock(level, block.pos());
                case RoleSpec.Point point -> BarkSpeaker.at(level, point.point());
                case RoleSpec.Screen screen -> player == null ? null : BarkSpeaker.onScreen(player, screen.x(), screen.y());
                case RoleSpec.Match match -> throw new IllegalArgumentException("a fixed speaker is never a match: " + match);
            };
        };
    }

    /**
     * Remembers a trigger's firing, now that it started what it plays, if it has {@code once} or a {@code wait}, which are all
     * that read it: for its player, or with none, for its NPC, for good with {@code once} and until its {@code wait} has
     * passed with one. A trigger with neither leaves nothing, so saved memory doesn't grow with every firing.
     */
    private void fired(TriggerRule rule, @Nullable ServerPlayer player, @Nullable Entity npc, long now) {
        if (!rule.once() && rule.waitTicks().isEmpty()) {
            return;
        }
        if (player != null) {
            memory(rule, player, npc).update(memory -> memory.withFired(rule.id(), now));
        } else if (npc != null) {
            long until = rule.once() ? Long.MAX_VALUE : now + rule.waitTicks().getAsLong();
            waiting.computeIfAbsent(npc.getUUID(), uuid -> new HashMap<>()).put(rule.id(), until);
        }
    }

    /**
     * Logs why a {@code right_click} trigger about the NPC a player clicked stepped aside before it played anything, once for
     * each trigger and reason until the index is built again, as a refusal is: a reason {@link #mayNotFire} gives, or none of
     * a lines trigger's lines' checks holding. A reason is told apart by its translation key, so the ticks a {@code wait} has
     * left don't make it another; every reason given here has one, and one that hadn't would go by its text. A reason logged
     * already costs a set lookup, and builds no text.
     */
    private void steppedAside(TriggerRule rule, ServerPlayer player, Entity npc, Component why) {
        String key = why.getContents() instanceof TranslatableContents translatable ? translatable.getKey() : why.getString();
        if (loggedAside.computeIfAbsent(rule.id(), id -> new HashSet<>()).add(key)) {
            LOGGER.info("Barks trigger {} stepped aside for {}'s right-click on {}: {} (logged once for each reason, until the data "
                    + "reloads)", rule.id(), player.getName().getString(), npc.getName().getString(), why.getString());
        }
    }

    /** Logs why a trigger couldn't start what it plays, once for each trigger and reason until the index is built again. */
    private void refused(TriggerRule rule, String played, Component problem) {
        String why = problem.getString();
        if (logged.computeIfAbsent(rule.id(), id -> new HashSet<>()).add(why)) {
            LOGGER.info("Barks trigger {} didn't start {}: {} (logged once for each reason, until the data reloads)", rule.id(), played, why);
        }
    }

    /**
     * Does what the right-click that started a scene or conversation would have done, now that it has finished: the player
     * interacts with the NPC with the click's hand, at the middle of the NPC, through {@code interactOn}, as vanilla's handler
     * of the interaction packet does once it has found the NPC within reach. Nothing is done if the player has left the game
     * or the NPC's level, or isn't within that reach now. Fabric's use-entity event hooks the handler, not
     * {@code interactOn}, so this fires no trigger again.
     */
    private static void handOff(ServerPlayer player, Entity npc, InteractionHand hand) {
        boolean online = player.level().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
        if (online && player.level() == npc.level()
                && player.isWithinEntityInteractionRange(npc.getBoundingBox(), ServerPlayer.ENTITY_INTERACTION_DISTANCE_VERIFICATION_BUFFER)) {
            player.interactOn(npc, hand, npc.getBoundingBox().getCenter().subtract(npc.position()));
        }
    }

    /** A scene or conversation a trigger started, while it plays. */
    private static final class Running {
        /**
         * Whether it hands off as it ends: set by the trigger's {@code hand_off}, or by a picked reply or a begun moment that
         * has {@code hand_off}.
         */
        private boolean handsOff;
        /** Whether a sneaking right-click on its NPC goes by: the trigger's {@code sneak_skips}. */
        private final boolean sneakSkips;

        Running(boolean handsOff, boolean sneakSkips) {
            this.handsOff = handsOff;
            this.sneakSkips = sneakSkips;
        }

        void handOff() {
            handsOff = true;
        }

        /** Whether it takes a right-click: every plain one, and a sneaking one unless its trigger has {@code sneak_skips}. */
        boolean holds(boolean sneaking) {
            return !(sneaking && sneakSkips);
        }

        boolean willHandOff() {
            return handsOff;
        }
    }

    /**
     * What holds a scene or conversation a trigger started: its NPC, and for a private copy its player.
     *
     * @param npc the NPC
     * @param player the player whose private copy it is, or null for a shared one
     */
    private record Held(BarkSpeaker npc, @Nullable UUID player) {}

    /**
     * A line a trigger said.
     *
     * @param trigger the trigger
     * @param handle the line's handle
     */
    private record Said(Identifier trigger, BarkHandle handle) {}

    /**
     * What a Java trigger's function is told of a firing.
     *
     * @param trigger the trigger's id
     * @param level the level it fires in
     * @param player the player it fires for, or empty
     * @param npc the NPC it is about, or empty
     */
    private record Firing(Identifier trigger, ServerLevel level, Optional<ServerPlayer> player, Optional<Entity> npc)
            implements BarkTrigger.Context {}

}
