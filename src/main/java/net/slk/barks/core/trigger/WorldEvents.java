package net.slk.barks.core.trigger;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.trigger.TriggerTicker.Search;
import org.jspecify.annotations.Nullable;

/**
 * Notices night falling, day breaking and rain starting and stopping in each level, and fires their {@code nightfall},
 * {@code daybreak}, {@code rain_starts} and {@code rain_stops} triggers. A level is checked every {@value #EVERY} ticks:
 * night falls as its own dark-outside test ({@link Level#isDarkOutside()}) turns true, and day breaks as it turns false;
 * rain starts as {@link Level#isRaining()} turns true, and stops as it turns false. The first check of a level, as the
 * server starts or as it is first seen, only records how it is.
 *
 * <p>Such an event has no player. It plays through the nearest free NPC that a trigger of the event is about, within that
 * trigger's distance, of each player in the level: one no shared scene or conversation holds, its private copies left out,
 * as triggers with no player leave them out (see {@link Triggers#skipsAsBusy}). An NPC nearest to two players plays
 * once, and tries those of the event's triggers it was found for, in the index's order, until one plays; one that is
 * speaking skips them (see {@link Triggers}). A spectator brings on nothing, as a spectator fires no trigger.
 *
 * <p>Everything here runs on the server thread.
 */
public final class WorldEvents {
    /** How often each level is checked, in ticks. */
    static final int EVERY = 20;

    private final Triggers triggers;
    private final BarkEngine engine;
    /** How each level was at its last check. */
    private final Map<ResourceKey<Level>, Sky> seen = new HashMap<>();
    /** The index the searches below are from: when it changes, they are found again. */
    private @Nullable TriggerIndex foundIn;
    /** The searches for the NPCs of each event's triggers. */
    private Map<TriggerOn, List<Search>> searches = Map.of();

    /**
     * Creates the world's events of an engine's triggers. Its first check of each level only records how it is, as after the
     * server starts.
     *
     * @param triggers the triggers it fires
     * @param engine the engine, which says which NPCs are busy
     */
    public WorldEvents(Triggers triggers, BarkEngine engine) {
        this.triggers = triggers;
        this.engine = engine;
    }

    /**
     * Checks a level: records whether it is dark outside and raining, and fires what changed since its last check. The
     * triggers call it on the server thread every {@value #EVERY} ticks for each level.
     *
     * @param level the level
     */
    public void tick(ServerLevel level) {
        Sky now = new Sky(level.isDarkOutside(), level.isRaining());
        Sky before = seen.put(level.dimension(), now);
        if (before == null) {
            return; // the first check only records
        }
        if (now.dark() != before.dark()) {
            happen(level, now.dark() ? TriggerOn.NIGHTFALL : TriggerOn.DAYBREAK);
        }
        if (now.raining() != before.raining()) {
            happen(level, now.raining() ? TriggerOn.RAIN_STARTS : TriggerOn.RAIN_STOPS);
        }
    }

    /** Forgets every level, as the server stops: the first check of each after it starts again only records. */
    void clear() {
        seen.clear();
        foundIn = null;
        searches = Map.of();
    }

    /** Plays an event through the nearest free NPC of its triggers to each player in the level, each NPC once. */
    private void happen(ServerLevel level, TriggerOn on) {
        TriggerIndex index = triggers.currentIndex();
        if (index != foundIn) {
            find(index);
        }
        List<Search> forEvent = searches.getOrDefault(on, List.of());
        if (forEvent.isEmpty()) {
            return;
        }
        // The triggers each chosen NPC was found for, by NPC, in the order the players chose them.
        Map<Entity, Set<Identifier>> chosen = new LinkedHashMap<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                choose(player, forEvent, chosen);
            }
        }
        List<TriggerRule> rules = index.ofKind(on);
        chosen.forEach((npc, found) -> {
            if (npc.isRemoved()) {
                return; // gone as an earlier NPC played
            }
            for (TriggerRule rule : rules) {
                if (found.contains(rule.id()) && !(triggers.fireOne(rule, null, npc) instanceof Triggers.Fired.None)) {
                    return;
                }
            }
        });
    }

    /**
     * Finds the nearest free NPC that one of an event's triggers is about, within that trigger's distance of a player, and
     * adds the triggers it was found for there to what the chosen NPC was found for. An NPC is free when no shared scene or
     * conversation holds it: the world's events have no player, so its private copies don't count (see
     * {@link Triggers#skipsAsBusy}).
     */
    private void choose(ServerPlayer player, List<Search> forEvent, Map<Entity, Set<Identifier>> chosen) {
        Entity nearest = null;
        Set<Identifier> nearestFor = null;
        double nearestDistance = Double.MAX_VALUE;
        for (Search search : forEvent) {
            for (Entity npc : search.around(player)) {
                double distance = player.distanceToSqr(npc);
                if (distance > nearestDistance || engine.scenes().isClaimedShared(BarkSpeaker.of(npc))) {
                    continue;
                }
                Set<Identifier> found = null;
                for (TriggerRule rule : search.rules()) {
                    if (distance <= rule.distance() * rule.distance() && TriggerTicker.isNpc(rule, npc)) {
                        if (found == null) {
                            found = new HashSet<>();
                        }
                        found.add(rule.id());
                    }
                }
                if (found == null) {
                    continue;
                }
                if (npc == nearest) {
                    nearestFor.addAll(found); // the same NPC, found again by the search for the triggers that name no type
                } else {
                    nearest = npc;
                    nearestFor = found;
                    nearestDistance = distance;
                }
            }
        }
        if (nearest != null) {
            chosen.computeIfAbsent(nearest, npc -> new HashSet<>()).addAll(nearestFor);
        }
    }

    /** Finds the searches for the NPCs of each world event's triggers. */
    private void find(TriggerIndex index) {
        foundIn = index;
        Map<TriggerOn, List<Search>> byEvent = new EnumMap<>(TriggerOn.class);
        for (TriggerOn on : List.of(TriggerOn.NIGHTFALL, TriggerOn.DAYBREAK, TriggerOn.RAIN_STARTS, TriggerOn.RAIN_STOPS)) {
            byEvent.put(on, TriggerTicker.searches(index.ofKind(on), 0));
        }
        searches = byEvent;
    }

    /**
     * How a level was at a check.
     *
     * @param dark whether it was dark outside
     * @param raining whether it was raining
     */
    private record Sky(boolean dark, boolean raining) {}
}
