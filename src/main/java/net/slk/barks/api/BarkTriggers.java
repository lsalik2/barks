package net.slk.barks.api;

import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.trigger.TriggerIndex;
import net.slk.barks.core.trigger.Triggers;

/**
 * Registers triggers made in Java ({@link #register}), and fires the events that {@code event} triggers wait for
 * ({@link #fire(Identifier, ServerPlayer)}). A trigger file with {@code "on": "event"}, or a {@link BarkTrigger#onEvent Java
 * trigger}, names an event by its id, like {@code mymod:quest_done}, and a mod fires that event for a player as it happens,
 * such as when a quest is finished; a map does the same with {@code /bark fire}.
 *
 * <p>An event tries the triggers on it in their usual order (priority, then how closely their {@code who} names an NPC, then
 * their number of checks, then their id), and the first that may fire and starts what it plays wins, as with any trigger. A
 * trigger with a {@code who} plays through the nearest NPC within its {@code distance} of the player that matches it and isn't
 * busy in a scene or conversation, unless the NPC is named: then through that NPC alone, however far it is, if it matches
 * and is free. A trigger with no {@code who} plays as a place's does, its lines said by its {@code speaker}; lines with
 * neither are said by the NPC named, and play nothing with none named. An event that nothing plays, because no NPC is near or
 * no trigger may fire, is gone: it isn't kept until one comes.
 *
 * <p>Threads: {@link #register} may be called from any thread, as {@link BarkConditions#register} may, and is best called in
 * a common initializer, before any server exists. The {@code fire} methods are called on the server thread, and throw
 * {@link IllegalStateException} elsewhere.
 */
public final class BarkTriggers {
    private BarkTriggers() {}

    /**
     * Registers a trigger made in Java under an id: it fires as a trigger file of that id would, from the next event on. A
     * pack's trigger file of the same id replaces it, and one with {@code "enabled": false} switches it off; the reload logs
     * either as an override of a Java registration, naming the pack.
     *
     * <p>Register in a common initializer, as {@link BarkConditions} are, so the trigger is there as the server's data first
     * loads. One registered while a server runs fires from the next event on, as a condition registered then counts at
     * once; a file of its id still replaces it at once, but the override is logged only as the data next loads.
     *
     * @param id the trigger's id, like {@code mymod:smith_greet}: as a file names one, so a pack can replace it
     * @param trigger the trigger
     * @throws IllegalArgumentException if a trigger is already registered under {@code id}
     * @throws NullPointerException if an argument is null
     */
    public static void register(Identifier id, BarkTrigger trigger) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(trigger, "trigger");
        TriggerIndex.register(trigger.rule(id));
    }

    /**
     * Fires an event for a player: the triggers on it play through the nearest matching NPC within their distance, or
     * through their {@code speaker}. Lines with neither {@code who} nor a {@code speaker} play nothing, as they need an NPC
     * named.
     *
     * @param event the event's id, as an {@code event} trigger's {@code event} names it
     * @param player the player it happened to
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if called off the server thread, or before Barks has loaded
     */
    public static void fire(Identifier event, ServerPlayer player) {
        Objects.requireNonNull(event, "event");
        triggers(player).fireEvent(event, player, null);
    }

    /**
     * Fires an event for a player, about one NPC: the triggers on it whose {@code who} the NPC matches play through it,
     * whatever its distance from the player, and no other NPC stands in for it. Lines with neither {@code who} nor a
     * {@code speaker} are said by the NPC, unless it is a player, which is never an NPC; a trigger with no {@code who} and a
     * {@code speaker} plays through its speaker, as it would without the NPC. An NPC that is busy in a scene or conversation,
     * or gone from the world, plays nothing.
     *
     * @param event the event's id, as an {@code event} trigger's {@code event} names it
     * @param player the player it happened to
     * @param npc the NPC it is about
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if called off the server thread, or before Barks has loaded
     */
    public static void fire(Identifier event, ServerPlayer player, Entity npc) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(npc, "npc");
        triggers(player).fireEvent(event, player, npc);
    }

    /** Barks' triggers, on the server thread. */
    private static Triggers triggers(ServerPlayer player) {
        Objects.requireNonNull(player, "player");
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("BarkTriggers fires on the server thread, as triggers play there");
        }
        if (!(BarkServices.get() instanceof BarkEngine engine)) {
            throw new IllegalStateException("Barks is not loaded yet: fire events after mod initialization");
        }
        return engine.triggers();
    }
}
