package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.slk.barks.core.network.BarksProtocol;
import org.junit.jupiter.api.Test;

/** The protocol each connection's client gave in the handshake. */
class PlayerProtocolsTest {
    /** A server-side connection, as a player's client opens one. */
    private static Connection connection() {
        return new Connection(PacketFlow.SERVERBOUND);
    }

    @Test
    void aConnectionThatNeverAnsweredHasNoBarks() {
        assertEquals(BarksProtocol.NONE, new PlayerProtocols().protocol(connection()));
    }

    @Test
    void anAnswerIsKeptForThatConnectionOnly() {
        PlayerProtocols protocols = new PlayerProtocols();
        Connection a = connection();
        protocols.answered(a, 1);
        assertEquals(1, protocols.protocol(a));
        assertEquals(BarksProtocol.NONE, protocols.protocol(connection()));
    }

    @Test
    void forgetGoesBackToNone() {
        PlayerProtocols protocols = new PlayerProtocols();
        Connection a = connection();
        protocols.answered(a, 1);
        protocols.forget(a);
        assertEquals(BarksProtocol.NONE, protocols.protocol(a));
    }

    @Test
    void aNegativeAnswerIsNoBarks() {
        PlayerProtocols protocols = new PlayerProtocols();
        Connection a = connection();
        protocols.answered(a, -3);
        assertEquals(BarksProtocol.NONE, protocols.protocol(a));
    }

    /**
     * One account can have two connections in configuration at once, as when a player reconnects while their dropped
     * connection waits out its timeout. The one that loses is forgotten when it closes, and that must not touch the other.
     */
    @Test
    void forgettingAnotherConnectionOfThePlayerKeepsTheAnswer() {
        PlayerProtocols protocols = new PlayerProtocols();
        Connection withBarks = connection();
        Connection other = connection();
        protocols.answered(withBarks, 1);
        protocols.forget(other);
        assertEquals(1, protocols.protocol(withBarks));
    }

    /** The other way round: a second connection of the same account never reads the first one's answer. */
    @Test
    void anotherConnectionOfThePlayerNeverReadsTheAnswer() {
        PlayerProtocols protocols = new PlayerProtocols();
        Connection withBarks = connection();
        Connection other = connection();
        protocols.answered(withBarks, 1);
        assertEquals(BarksProtocol.NONE, protocols.protocol(other));
        protocols.forget(withBarks);
        assertEquals(BarksProtocol.NONE, protocols.protocol(other));
    }

    @Test
    void noConnectionHasNoBarks() {
        PlayerProtocols protocols = new PlayerProtocols();
        protocols.answered(null, 1);
        protocols.forget(null);
        assertEquals(BarksProtocol.NONE, protocols.protocol(null));
    }
}
