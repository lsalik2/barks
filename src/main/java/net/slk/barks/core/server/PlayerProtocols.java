package net.slk.barks.core.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.Connection;
import net.slk.barks.core.network.BarksProtocol;
import org.jspecify.annotations.Nullable;

/**
 * The protocol each player's client gave in the handshake, by the player's network connection. A connection whose client
 * never answered has {@link BarksProtocol#NONE}: no Barks, or a Barks older than 0.6.0. The loader glue records each answer
 * during the connection's configuration phase and forgets the connection when it configures again or closes.
 *
 * <p>It is keyed by connection, not by player UUID, because one connection lasts from configuration through play while one
 * account can have two connections in configuration at once: a dropped one waiting out its timeout and the player's new one,
 * or the same account joining twice. Forgetting the one that loses must leave the other's answer alone. A connection is told
 * apart from another by identity. A {@code null} connection, for a player without one, has no answer: it reads as
 * {@link BarksProtocol#NONE}, and recording or forgetting it does nothing. Concurrent, so any thread may read or change it.
 */
public final class PlayerProtocols {
    private final Map<Connection, Integer> protocols = new ConcurrentHashMap<>();

    /**
     * Keeps the protocol a connection's client answered with. A negative answer is no protocol at all, so it is kept as
     * {@link BarksProtocol#NONE}.
     *
     * @param connection the player's connection
     * @param protocol   the protocol their client gave
     */
    public void answered(@Nullable Connection connection, int protocol) {
        if (connection != null) {
            protocols.put(connection, Math.max(protocol, BarksProtocol.NONE));
        }
    }

    /**
     * Tells which protocol a connection's client gave.
     *
     * @param connection the player's connection
     * @return their protocol, or {@link BarksProtocol#NONE} if their client never answered
     */
    public int protocol(@Nullable Connection connection) {
        return connection == null ? BarksProtocol.NONE : protocols.getOrDefault(connection, BarksProtocol.NONE);
    }

    /**
     * Forgets a connection's protocol, so it has none until its client answers again.
     *
     * @param connection the player's connection
     */
    public void forget(@Nullable Connection connection) {
        if (connection != null) {
            protocols.remove(connection);
        }
    }
}
