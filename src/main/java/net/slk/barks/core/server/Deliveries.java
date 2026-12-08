package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Decides which players near a speaker get a bubble and which get a chat message. */
public final class Deliveries {
    private Deliveries() {
    }

    /**
     * A player who could hear a bark.
     *
     * @param id            the player's UUID
     * @param position      where the player is
     * @param protocol      the player's protocol from the handshake, {@code BarksProtocol.NONE} for a client without Barks
     * @param tracksSpeaker whether the player's client has the speaker loaded, so a bubble has an entity to stand on; true for
     *                      a speaker that isn't an entity, which needs nothing loaded
     */
    public record Listener(UUID id, Vec3 position, int protocol, boolean tracksSpeaker) {
    }

    /** How a bark reaches one player. */
    public enum Kind { BUBBLE, CHAT }

    /** One player's delivery. */
    public record Delivery(UUID player, Kind kind) {
    }

    /**
     * Plans the deliveries of a bark: every listener within {@code range} of the speaker (inclusive) and in the audience, if one
     * is set. Listeners whose protocol is at least {@code lineProtocol}, the lowest that can show the line, and whose client
     * has the speaker loaded get a bubble; the others get a chat message, which a Barks client shows like a vanilla one. Either
     * way each listener gets exactly one form.
     *
     * <p>A speaker with no place in the world, a spot on a player's screen, has no range: every listener given is reached, and
     * the engine gives only that player.
     *
     * <p>The listener {@code always}, if it is among those given, is reached whatever the range and the audience: a
     * conversation's player within talking distance, who gets its lines and replies even beyond their range.
     *
     * @param speaker where the speaker is, or empty for one with no place in the world
     * @param always  the UUID of a listener reached whatever the range and the audience, or null for none
     */
    public static List<Delivery> plan(Optional<Vec3> speaker, double range, Optional<Set<UUID>> audience, int lineProtocol,
            List<Listener> listeners, @Nullable UUID always) {
        return plan(speaker, range, audience, lineProtocol, listeners, always, Set.of());
    }

    /**
     * Plans the deliveries of a bark as {@link #plan(Optional, double, Optional, int, List, UUID)} does, leaving out the
     * listeners it is held back from, whatever else would reach them, {@code always} included: the players in a private copy
     * with the speaker, other than the one the bark is a line of, for whom that copy wins.
     *
     * @param speaker  where the speaker is, or empty for one with no place in the world
     * @param always   the UUID of a listener reached whatever the range and the audience, or null for none
     * @param heldBack the UUIDs of the listeners left out
     */
    public static List<Delivery> plan(Optional<Vec3> speaker, double range, Optional<Set<UUID>> audience, int lineProtocol,
            List<Listener> listeners, @Nullable UUID always, Set<UUID> heldBack) {
        double rangeSquared = range * range;
        List<Delivery> deliveries = new ArrayList<>();
        for (Listener listener : listeners) {
            if (heldBack.contains(listener.id())) {
                continue;
            }
            boolean reached = listener.id().equals(always);
            if (!reached && audience.isPresent() && !audience.get().contains(listener.id())) {
                continue;
            }
            if (reached || speaker.isEmpty() || listener.position().distanceToSqr(speaker.get()) <= rangeSquared) {
                boolean bubble = listener.protocol() >= lineProtocol && listener.tracksSpeaker();
                deliveries.add(new Delivery(listener.id(), bubble ? Kind.BUBBLE : Kind.CHAT));
            }
        }
        return deliveries;
    }
}
