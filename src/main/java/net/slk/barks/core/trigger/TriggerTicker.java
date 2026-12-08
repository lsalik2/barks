package net.slk.barks.core.trigger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.data.TriggerOn;
import org.jspecify.annotations.Nullable;

/**
 * Notices players coming near NPCs, walking into places and earning advancements, and NPCs due a line of idle chatter, and
 * fires their {@code near}, {@code place}, {@code advancement} and {@code idle} triggers. Each online player is checked every
 * {@value #EVERY} ticks, on a tick of their own, staggered by their entity id.
 *
 * <ul>
 *   <li>A {@code near} trigger fires as an NPC that matches its {@code who} comes within its distance of a player, for that
 *       player and that NPC. It may fire for them again once the player has been farther than its distance and
 *       {@value #MARGIN} blocks more.</li>
 *   <li>A {@code place} trigger fires as a player's feet go from outside its place to inside.</li>
 *   <li>An {@code advancement} trigger fires as a player's check finds its advancement done, where the last check found it
 *       not done.</li>
 *   <li>The NPC of a {@code place} or {@code advancement} trigger, when it has {@code who}, is the nearest free match within
 *       its distance of the player: one that isn't busy for that trigger and player (see {@link Triggers#skipsAsBusy}). With
 *       none, it plays nothing.</li>
 *   <li>A {@code near} or {@code place} trigger counts when nothing could start, the NPC busy or the trigger not allowed to
 *       fire: it doesn't fire later while the player stays.</li>
 *   <li>One check's arrivals near one NPC are one event, its entries into places are one, and each advancement it finds
 *       earned is one: the first of their triggers, in the index's order, that may fire and starts what it plays wins.</li>
 * </ul>
 *
 * <p>Idle chatter isn't one player's: every {@value #EVERY} ticks, the NPCs each {@code idle} trigger is about within its
 * distance of any player are found, all players at once, and each such trigger and NPC has its next line due at a game
 * time of its own. The first is due within one interval of the NPC first being found, at a uniformly random point of it,
 * and each next one between half and one and a half intervals after the last was due, at a uniformly random point, so a
 * village doesn't speak in unison. A line due is tried on its very tick, and the next is due anyway, whether it played or
 * not: an NPC that is speaking or busy skips it (see {@link Triggers}). An NPC no longer within the distance of any player
 * is forgotten, and found afresh when one comes back. None of this is saved.
 *
 * <p>What is kept of each player is what their last check found: for each trigger, whether they were inside its place, and
 * the NPCs they were near; and for each advancement the triggers name, whether it was done. Where the last check found
 * nothing for a trigger or an advancement, as the trigger or the player has just come, the check only records it. The
 * places and NPCs are forgotten as a player joins, respawns or changes dimension ({@link #forget}), and the advancements only
 * as they leave ({@link #left}) or no trigger names them any more, so one earned by changing dimension, or just before the
 * triggers change, still fires. A spectator's check only records, as a
 * spectator fires no trigger, and a spectator brings on no chatter.
 *
 * <p>A check searches the entities around the player once for each type of entity the {@code near} triggers name, and for
 * each type the {@code who} of the entered places and earned advancements name; finding the chatter does so for each type
 * the {@code idle} triggers name.
 *
 * <p>A place a mod gives in Java that throws counts as the player not being inside it (see {@link Triggers#inside}), so one
 * bad mod stops neither the other places nor the other players' checks.
 *
 * <p>Everything here runs on the server thread.
 */
public final class TriggerTicker {
    /** How often each player is checked, and the NPCs due chatter found, in ticks. */
    private static final int EVERY = 10;
    /** How much farther than a {@code near} trigger's distance a player goes before it may fire for them and that NPC again. */
    private static final double MARGIN = 2;

    private final Triggers triggers;
    /** Spreads each NPC's chatter over its interval. */
    private final RandomSource random = RandomSource.create();
    /** What each player's last check found of places and NPCs, by their UUID. */
    private final Map<UUID, Seen> seen = new HashMap<>();
    /** Whether each advancement the triggers name was done at each player's last check, by their UUID. */
    private final Map<UUID, Map<Identifier, Boolean>> done = new HashMap<>();
    /** The next line of each {@code idle} trigger for each NPC it is about within its distance of a player. */
    private Map<Chatter, Due> chatter = new HashMap<>();
    /** The index the triggers below are from: when it changes, they are found again. */
    private @Nullable TriggerIndex foundIn;
    private List<TriggerRule> near = List.of();
    private List<Search> nearSearches = List.of();
    private List<TriggerRule> places = List.of();
    /** The {@code advancement} triggers, by the advancement they name, each list in the index's order. */
    private Map<Identifier, List<TriggerRule>> advancements = Map.of();
    /** The search for each {@code place} and {@code advancement} trigger with {@code who}, by its id. */
    private Map<Identifier, Search> searchOf = Map.of();
    private List<Search> idleSearches = List.of();

    /**
     * Creates the ticker of an engine's triggers.
     *
     * @param triggers the triggers it fires, which say which NPCs are busy for each
     */
    TriggerTicker(Triggers triggers) {
        this.triggers = triggers;
    }

    /**
     * Checks the players due a check on this tick, and tries the chatter due. Called on the server thread at the end of each
     * server tick.
     *
     * @param server the server, whose tick count staggers the checks
     */
    public void tick(MinecraftServer server) {
        TriggerIndex index = triggers.currentIndex();
        if (index != foundIn) {
            find(index);
        }
        int tick = server.getTickCount();
        if (near.isEmpty() && places.isEmpty() && advancements.isEmpty()) {
            seen.clear(); // a trigger that loads later knows nothing of where anyone was
            done.clear();
        } else {
            List<ServerPlayer> due = new ArrayList<>();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (Math.floorMod(tick + player.getId(), EVERY) == 0) {
                    due.add(player);
                }
            }
            // Apart from the list: what a trigger plays may change who is online.
            due.forEach(player -> check(server, player));
        }
        if (idleSearches.isEmpty()) {
            chatter.clear();
        } else {
            long now = server.overworld().getGameTime();
            if (Math.floorMod(tick, EVERY) == 0) {
                listen(server, now);
            }
            chat(now);
        }
    }

    /**
     * Forgets where a player was, so their next check only records where they are: as they join, respawn or change
     * dimension. The advancements they had done are kept.
     *
     * @param player the player
     */
    void forget(ServerPlayer player) {
        seen.remove(player.getUUID());
    }

    /**
     * Forgets a player who left the game: where they were, and the advancements they had done.
     *
     * @param player the player
     */
    void left(ServerPlayer player) {
        seen.remove(player.getUUID());
        done.remove(player.getUUID());
    }

    /** Forgets every player and NPC, as the server stops. */
    void clear() {
        seen.clear();
        done.clear();
        chatter = new HashMap<>();
        foundIn = null;
        near = List.of();
        nearSearches = List.of();
        places = List.of();
        advancements = Map.of();
        searchOf = Map.of();
        idleSearches = List.of();
    }

    /**
     * Finds an index's {@code near}, {@code place}, {@code advancement} and {@code idle} triggers, and how to search for their
     * NPCs. What each player's last check found of the advancements the triggers still name is kept, so one earned just
     * before the index changed fires at the next check; those no trigger names now are forgotten. The chatter due is found
     * afresh.
     */
    private void find(TriggerIndex index) {
        foundIn = index;
        near = index.ofKind(TriggerOn.NEAR);
        places = index.ofKind(TriggerOn.PLACE);
        nearSearches = searches(near, MARGIN);
        Map<Identifier, List<TriggerRule>> byAdvancement = new LinkedHashMap<>();
        List<TriggerRule> earnable = index.ofKind(TriggerOn.ADVANCEMENT);
        for (TriggerRule rule : earnable) {
            rule.advancement().ifPresent(advancement -> byAdvancement.computeIfAbsent(advancement, id -> new ArrayList<>()).add(rule));
        }
        advancements = byAdvancement;
        Map<Identifier, Search> byRule = new HashMap<>();
        for (List<TriggerRule> rules : List.of(places, earnable)) {
            for (Search search : searches(rules, 0)) {
                search.rules().forEach(rule -> byRule.put(rule.id(), search));
            }
        }
        searchOf = byRule;
        idleSearches = searches(index.ofKind(TriggerOn.IDLE).stream().filter(rule -> rule.everyTicks().isPresent()).toList(), 0);
        Set<Identifier> named = byAdvancement.keySet();
        done.values().removeIf(record -> {
            record.keySet().retainAll(named);
            return record.isEmpty();
        });
        chatter = new HashMap<>();
    }

    /**
     * Groups triggers with {@code who} by the type of entity it names, with the farthest any of a group looks, plus a margin.
     * A trigger with no {@code who} is about no NPC, and one naming a type the game doesn't have matches nothing: neither is
     * searched for.
     *
     * @param rules the triggers
     * @param margin how much farther than their distances to look, in blocks
     * @return the searches
     */
    static List<Search> searches(List<TriggerRule> rules, double margin) {
        Map<Optional<Identifier>, List<TriggerRule>> byType = new LinkedHashMap<>();
        for (TriggerRule rule : rules) {
            rule.who().ifPresent(who -> byType.computeIfAbsent(who.type(), type -> new ArrayList<>()).add(rule));
        }
        List<Search> searches = new ArrayList<>();
        byType.forEach((type, members) -> {
            EntityType<?> entityType = type.flatMap(BuiltInRegistries.ENTITY_TYPE::getOptional).orElse(null);
            if (type.isEmpty() || entityType != null) {
                double reach = members.stream().mapToDouble(TriggerRule::distance).max().orElse(0) + margin;
                searches.add(new Search(entityType, reach, List.copyOf(members)));
            }
        });
        return searches;
    }

    /**
     * Checks a player: records what they are near, which places they are in and which advancements they have done, then
     * fires what they came to.
     */
    private void check(MinecraftServer server, ServerPlayer player) {
        if (player.hasDisconnected()) {
            return; // gone as an earlier player's trigger played
        }
        Seen before = seen.getOrDefault(player.getUUID(), Seen.NOTHING);
        Map<Identifier, Set<UUID>> nearNow = new HashMap<>();
        // The triggers each NPC the player has just come near arrived for, by NPC.
        Map<Entity, Set<Identifier>> arrivals = new LinkedHashMap<>();
        for (Search search : nearSearches) {
            List<? extends Entity> found = search.around(player);
            for (TriggerRule rule : search.rules()) {
                Set<UUID> was = before.near().get(rule.id()); // null: the last check didn't know of it
                Set<UUID> is = null;
                double within = rule.distance() * rule.distance();
                double beyond = (rule.distance() + MARGIN) * (rule.distance() + MARGIN);
                for (Entity npc : found) {
                    double distance = player.distanceToSqr(npc);
                    if (distance > beyond || !isNpc(rule, npc)) {
                        continue; // the distance first: it is the cheaper test
                    }
                    boolean wasNear = was != null && was.contains(npc.getUUID());
                    if (distance <= within || wasNear) {
                        if (is == null) {
                            is = new HashSet<>();
                        }
                        is.add(npc.getUUID());
                    }
                    if (distance <= within && was != null && !wasNear) {
                        arrivals.computeIfAbsent(npc, arrived -> new HashSet<>()).add(rule.id());
                    }
                }
                nearNow.put(rule.id(), is == null ? Set.of() : is);
            }
        }
        Map<Identifier, Boolean> insideNow = new HashMap<>();
        List<TriggerRule> entered = new ArrayList<>();
        for (TriggerRule rule : places) {
            boolean inside = triggers.inside(rule, player); // a mod's place that throws is contained there
            insideNow.put(rule.id(), inside);
            if (inside && Boolean.FALSE.equals(before.inside().get(rule.id()))) {
                entered.add(rule);
            }
        }
        List<Identifier> earned = earned(server, player);
        // Recorded before anything plays, so an arrival counts whatever comes of it.
        seen.put(player.getUUID(), new Seen(nearNow, insideNow));
        if (player.isSpectator()) {
            return;
        }
        arrivals.forEach((npc, arrived) -> cameNear(player, npc, arrived));
        Map<Search, List<? extends Entity>> found = new IdentityHashMap<>(); // each search once, however many triggers use it
        if (!entered.isEmpty()) {
            firstToPlay(player, entered, found);
        }
        for (Identifier advancement : earned) {
            firstToPlay(player, advancements.get(advancement), found);
        }
    }

    /**
     * Records whether the player has done each advancement the triggers name, and gives those done now that weren't at their
     * last check. Only the advancements the triggers name are asked.
     */
    private List<Identifier> earned(MinecraftServer server, ServerPlayer player) {
        if (advancements.isEmpty()) {
            return List.of();
        }
        Map<Identifier, Boolean> record = done.computeIfAbsent(player.getUUID(), uuid -> new HashMap<>());
        List<Identifier> earned = new ArrayList<>(0);
        for (Identifier advancement : advancements.keySet()) {
            AdvancementHolder holder = server.getAdvancements().get(advancement);
            boolean isDone = holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
            Boolean was = record.put(advancement, isDone); // null: the last check didn't know of it
            if (isDone && Boolean.FALSE.equals(was)) {
                earned.add(advancement);
            }
        }
        return earned;
    }

    /** Fires the {@code near} triggers a player arrived for near one NPC, in the index's order, until one plays. */
    private void cameNear(ServerPlayer player, Entity npc, Set<Identifier> arrived) {
        if (npc.isRemoved()) {
            return; // gone as an earlier arrival played
        }
        for (TriggerRule rule : near) {
            if (arrived.contains(rule.id()) && !(triggers.fireOne(rule, player, npc) instanceof Triggers.Fired.None)) {
                return;
            }
        }
    }

    /**
     * Fires one event's triggers for a player, in the index's order, until one plays: one with {@code who} plays through the
     * nearest free match within its distance, and with none it is passed over.
     *
     * @param rules the event's triggers, in the index's order
     * @param found the entities each search found around the player in this check, filled as they are needed
     */
    private void firstToPlay(ServerPlayer player, List<TriggerRule> rules, Map<Search, List<? extends Entity>> found) {
        for (TriggerRule rule : rules) {
            Entity npc = null;
            if (rule.who().isPresent()) {
                Search search = searchOf.get(rule.id());
                npc = search == null ? null : nearestFree(player, rule, found.computeIfAbsent(search, s -> s.around(player)));
                if (npc == null) {
                    continue;
                }
            }
            if (!(triggers.fireOne(rule, player, npc) instanceof Triggers.Fired.None)) {
                return;
            }
        }
    }

    /**
     * Finds the NPC a trigger with {@code who} plays through for a player, as a place's is found, searching for it alone: the
     * nearest free match within its distance (see {@link #nearestFree(ServerPlayer, TriggerRule, List)}). An {@code event}
     * trigger's is found so.
     *
     * @param player the player
     * @param rule the trigger
     * @return the NPC, or null if there is none
     */
    @Nullable Entity nearestFree(ServerPlayer player, TriggerRule rule) {
        List<Search> search = searches(List.of(rule), 0);
        return search.isEmpty() ? null : nearestFree(player, rule, search.getFirst().around(player));
    }

    /**
     * The nearest of the entities found that matches a trigger's {@code who} within its distance and is free, or null: the
     * nearest that isn't busy for the trigger and the player (see {@link Triggers#skipsAsBusy}) and that no shared scene or
     * conversation holds. Only when there is no such NPC within its distance is it the nearest a shared one holds that a
     * trigger for one player's private copy may still play through. So a trigger whose function may build a shared
     * conversation or scene finds the free NPC farther off, as it would with no private copies anywhere, rather than one a
     * shared one holds, where its shared result would be refused.
     */
    private @Nullable Entity nearestFree(ServerPlayer player, TriggerRule rule, List<? extends Entity> found) {
        Entity nearest = null;
        Entity nearestHeld = null;
        double most = rule.distance() * rule.distance();
        double nearestDistance = most;
        double heldDistance = most;
        for (Entity npc : found) {
            double distance = player.distanceToSqr(npc);
            // Once a free one is found, only a nearer one counts; until then, any within the distance may be free.
            if (distance > most || nearest != null && distance > nearestDistance || npc.isRemoved() || !isNpc(rule, npc)) {
                continue;
            }
            BarkSpeaker speaker = BarkSpeaker.of(npc);
            boolean held = triggers.heldShared(speaker);
            if (triggers.skipsAsBusy(rule, player, speaker, held)) {
                continue;
            }
            if (!held) {
                if (distance <= nearestDistance) {
                    nearest = npc;
                    nearestDistance = distance;
                }
            } else if (distance <= heldDistance) {
                nearestHeld = npc;
                heldDistance = distance;
            }
        }
        return nearest != null ? nearest : nearestHeld;
    }

    /**
     * Finds the NPCs each {@code idle} trigger is about within its distance of a player, for all players at once. One found
     * for the first time has its first line due within an interval from now; one no longer found is forgotten.
     */
    private void listen(MinecraftServer server, long now) {
        Map<Chatter, Due> found = new HashMap<>(chatter.size());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) {
                continue;
            }
            for (Search search : idleSearches) {
                for (Entity npc : search.around(player)) {
                    double distance = player.distanceToSqr(npc);
                    for (TriggerRule rule : search.rules()) {
                        if (distance > rule.distance() * rule.distance() || !isNpc(rule, npc)) {
                            continue;
                        }
                        Chatter key = new Chatter(rule.id(), npc.getUUID());
                        if (!found.containsKey(key)) {
                            Due due = chatter.get(key);
                            if (due == null) {
                                due = new Due(rule, npc, now + spread(rule, 0, 1));
                            }
                            due.npc = npc; // the entity as loaded now
                            found.put(key, due);
                        }
                    }
                }
            }
        }
        chatter = found;
    }

    /** Tries the lines of chatter due now, each NPC's next one due anyway, whatever comes of it. */
    private void chat(long now) {
        List<Due> due = null;
        for (Due line : chatter.values()) {
            if (line.at <= now) {
                if (due == null) {
                    due = new ArrayList<>();
                }
                due.add(line);
            }
        }
        if (due == null) {
            return;
        }
        for (Due line : due) {
            line.at = now + spread(line.rule, 0.5, 1.5);
            if (!line.npc.isRemoved()) {
                triggers.fireOne(line.rule, null, line.npc);
            }
        }
    }

    /** A uniformly random point between these two multiples of an {@code idle} trigger's interval, in ticks. */
    private long spread(TriggerRule rule, double from, double to) {
        return (long) (rule.everyTicks().orElseThrow() * (from + random.nextDouble() * (to - from)));
    }

    /**
     * Tells whether an entity is an NPC a trigger is about: it matches the trigger's {@code who}, and isn't a player.
     *
     * @param rule the trigger
     * @param entity the entity
     * @return true if the trigger is about it
     */
    static boolean isNpc(TriggerRule rule, Entity entity) {
        return !(entity instanceof Player) && rule.who().isPresent() && TriggerIndex.matches(rule.who().get(), entity);
    }

    /**
     * The entities some triggers look for around a player, searched for together.
     *
     * @param type the type of entity they name, or null for any type
     * @param reach how far they look, in blocks: the farthest of them
     * @param rules the triggers
     */
    record Search(@Nullable EntityType<?> type, double reach, List<TriggerRule> rules) {
        /**
         * Gives the entities of the type within reach of the player, in a box around them: those of any type but players,
         * with none.
         *
         * @param player the player
         * @return the entities
         */
        List<? extends Entity> around(ServerPlayer player) {
            AABB box = new AABB(player.position(), player.position()).inflate(reach);
            return type == null ? player.level().getEntities((Entity) null, box, entity -> !(entity instanceof Player))
                    : player.level().getEntities(type, box, entity -> true);
        }
    }

    /**
     * What a player's check found.
     *
     * @param near by {@code near} trigger, the NPCs the player was near: within its distance, or within the margin beyond it
     *     after being within it
     * @param inside by {@code place} trigger, whether the player was inside its place
     */
    private record Seen(Map<Identifier, Set<UUID>> near, Map<Identifier, Boolean> inside) {
        /** A player not checked yet: no trigger knows where they are. */
        static final Seen NOTHING = new Seen(Map.of(), Map.of());
    }

    /**
     * An {@code idle} trigger and an NPC it is about.
     *
     * @param trigger the trigger's id
     * @param npc the NPC's UUID
     */
    private record Chatter(Identifier trigger, UUID npc) {}

    /** When an {@code idle} trigger's next line for an NPC is due. */
    private static final class Due {
        final TriggerRule rule;
        /** The NPC, as it was last found. */
        Entity npc;
        /** The game time it is due. */
        long at;

        Due(TriggerRule rule, Entity npc, long at) {
            this.rule = rule;
            this.npc = npc;
            this.at = at;
        }
    }
}
