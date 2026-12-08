package net.slk.barks.fabric;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.server.BarkTransport;
import net.slk.barks.core.server.PlayerProtocols;

import java.util.Collection;
import java.util.function.Predicate;

/**
 * Sends the engine's payloads and chat lines through Fabric's networking. A player's protocol is the one their client gave in
 * the configuration handshake, as {@link BarksFabric} records it for their connection, and a player tracks a speaker if
 * Fabric's {@link PlayerLookup#tracking(Entity)} lists them.
 */
public final class FabricBarkTransport implements BarkTransport {
    private final PlayerProtocols protocols;

    /**
     * Creates a transport that reads players' protocols from the handshake's record.
     *
     * @param protocols the protocol each player's client gave
     */
    public FabricBarkTransport(PlayerProtocols protocols) {
        this.protocols = protocols;
    }

    /** {@inheritDoc} A player the server holds without a network handler has no connection, so they have no Barks. */
    @Override
    public int protocol(ServerPlayer player) {
        return player.connection == null ? BarksProtocol.NONE : protocols.protocol(BarksFabric.connection(player.connection));
    }

    /** {@inheritDoc} Vanilla never lists an entity as tracking itself, so a speaking player is checked for apart. */
    @Override
    public Predicate<ServerPlayer> trackers(Entity speaker) {
        Collection<ServerPlayer> seen = PlayerLookup.tracking(speaker);
        return player -> player == speaker || seen.contains(player);
    }

    @Override
    public void send(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }

    @Override
    public void sendChat(ServerPlayer player, Component line) {
        player.sendSystemMessage(line);
    }
}
