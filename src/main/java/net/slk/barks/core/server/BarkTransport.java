package net.slk.barks.core.server;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.network.BarksProtocol;

import java.util.function.Predicate;

/** How the engine reaches players' clients. The loader glue implements it. */
public interface BarkTransport {
    /**
     * Tells which protocol the player's client gave in the handshake, so the engine sends bubbles only to a client that can
     * show them.
     *
     * @param player the player
     * @return the client's protocol, or {@link BarksProtocol#NONE} for a client without Barks, or with a Barks older than
     *         0.6.0, which gets chat lines instead
     */
    int protocol(ServerPlayer player);

    /**
     * Tells which players' clients have the speaker loaded, so a bubble sent to them has an entity to stand on. Vanilla sends
     * an entity only within the player's view distance and the entity type's tracking range (a marker's is 0), and a player's
     * client always has the player. The engine asks once as a line starts and uses the result only during that call.
     *
     * @param speaker the speaking entity
     * @return a test that is true for a player whose client knows the speaker
     */
    Predicate<ServerPlayer> trackers(Entity speaker);

    /**
     * Sends a Barks payload to the player.
     *
     * @param player  a player whose protocol is {@link BarksProtocol#FIRST} or later
     * @param payload the payload
     */
    void send(ServerPlayer player, CustomPacketPayload payload);

    /**
     * Sends a line to the player's chat, as a system message.
     *
     * @param player the player
     * @param line   the chat line
     */
    void sendChat(ServerPlayer player, Component line);
}
