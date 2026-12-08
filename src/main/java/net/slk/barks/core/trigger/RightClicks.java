package net.slk.barks.core.trigger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.server.BarkEngine;

/**
 * Decides what a player's right-click on an entity does: it fires the {@code right_click} triggers about the entity, on
 * Barks' engine, and a trigger that starts something takes the click from its usual action. A spectator's click is always
 * the usual one. The loader glue asks for each interaction a click sends, on the server thread.
 *
 * <p>One click can reach the server as several interactions, one for each hand the client tries. The first for a player and
 * an entity on a tick decides, whatever its hand, and the others on that tick get the same answer and start nothing. The
 * rest of the rules:
 *
 * <ul>
 *   <li>while a shared scene or conversation a trigger started plays with the entity, every player's plain click on it is
 *       taken, so nothing restarts it and no one trades with it by accident. A sneaking click, by its player or anyone else,
 *       goes on to its usual action, such as trading, and fires no trigger, while the scene or conversation plays on; unless
 *       the trigger's {@code sneak_skips} is false, and then that click is taken too (see {@link Triggers#holdOn}). A click
 *       it takes first tries the entity's triggers that would start the player's private copy, and only those (see
 *       {@link Triggers#rightClickForOnePlayer}), so it may start one beside the shared one, but it never reaches the usual
 *       action;</li>
 *   <li>only a private copy a trigger started holds clicks. A player's private copy, of a scene or conversation for one
 *       player that a trigger started, holds the entity for them alone, as a shared one holds it for everyone: their plain
 *       click is taken, firing nothing, and their sneaking click goes on to its usual action unless its trigger's
 *       {@code sneak_skips} is false. Another player's click is decided as if the entity were free of private copies;</li>
 *   <li>a scene or conversation a command or Java started, shared or a private copy, holds no click, as in 0.12: the click
 *       fires the entity's triggers that aren't busy for the player (none, for the player of a private copy with it), and goes
 *       on to its usual action when none plays;</li>
 *   <li>a click on another NPC switches conversations: a trigger whose start is refused only because the player is in a
 *       conversation already, or in a private copy with one of its speakers, ends those as PLAYER_LEFT and starts, and takes
 *       the click, as any trigger that starts something does. Every other reason it may be refused is decided first, and
 *       while one refuses it, the player's conversation goes on and the click is decided as before (see
 *       {@link Triggers#rightClick});</li>
 *   <li>a trigger's line takes the click, unless the trigger has {@code hand_off}: then the line is said and the click goes
 *       on to its usual action;</li>
 *   <li>a sneaking player's click fires only the triggers whose {@code sneak_skips} is false;</li>
 *   <li>a scene or conversation the click started that hands off does the click's usual action as it ends (see
 *       {@link Triggers#rightClick}).</li>
 * </ul>
 */
public final class RightClicks {
    /** The server tick {@link #answered} holds the answers of. */
    private static long tick = Long.MIN_VALUE;
    /** The answers given on that tick, by player and entity. */
    private static final Map<Click, Answer> answered = new HashMap<>();

    private RightClicks() {}

    /** What the click does. */
    public enum Answer {
        /** Its usual action, as if Barks weren't there. */
        USUAL,
        /** Nothing more: a trigger took it. */
        BLOCK
    }

    /**
     * Decides a right-click.
     *
     * @param player the player who clicked
     * @param npc the entity clicked
     * @param hand the hand the interaction is for
     * @param at whether the interaction is at a point on the entity: one click's interactions get one answer either way
     * @return what the click does
     */
    public static Answer decide(ServerPlayer player, Entity npc, InteractionHand hand, boolean at) {
        if (player.isSpectator() || !(BarkServices.get() instanceof BarkEngine engine)) {
            return Answer.USUAL;
        }
        long now = player.level().getServer().getTickCount();
        if (now != tick) {
            answered.clear();
            tick = now;
        }
        Click click = new Click(player.getUUID(), npc.getUUID());
        Answer answer = answered.get(click);
        if (answer == null) {
            answer = answer(engine, player, npc, hand);
            answered.put(click, answer);
        }
        return answer;
    }

    /**
     * Forgets the answers given on this tick, so the next interaction is decided as a click of its own. The loader glue calls
     * it as the server stops, so no answer outlives its server.
     */
    public static void clear() {
        answered.clear();
        tick = Long.MIN_VALUE;
    }

    /** The answer of a click's first interaction. */
    private static Answer answer(BarkEngine engine, ServerPlayer player, Entity npc, InteractionHand hand) {
        Triggers triggers = engine.triggers();
        return switch (triggers.holdOn(npc, player)) {
            case OWN -> Answer.BLOCK;
            case PASSES -> Answer.USUAL; // a held NPC skips every trigger: the sneaking click goes straight on, firing nothing
            case SHARED -> {
                triggers.rightClickForOnePlayer(player, npc, hand); // only the player's private copy may start
                yield Answer.BLOCK;
            }
            case NONE -> switch (triggers.rightClick(player, npc, hand)) {
                case Triggers.Fired.None none -> Answer.USUAL;
                case Triggers.Fired.Line line -> line.handOff() ? Answer.USUAL : Answer.BLOCK;
                case Triggers.Fired.Run run -> Answer.BLOCK;
            };
        };
    }

    /**
     * A player's click on an entity.
     *
     * @param player the player's UUID
     * @param npc the entity's UUID
     */
    private record Click(UUID player, UUID npc) {}
}
