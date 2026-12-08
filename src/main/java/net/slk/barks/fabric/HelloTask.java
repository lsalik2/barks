package net.slk.barks.fabric;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ConfigurationTask;
import net.slk.barks.core.network.ServerHelloPayload;

/**
 * The configuration task that sends a Barks client the server's hello. Configuration waits on it until the client's hello
 * comes back, so the player's protocol is known before they join the world.
 */
record HelloTask(ServerHelloPayload hello) implements ConfigurationTask {
    static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type("barks:hello");

    @Override
    public void start(Consumer<Packet<?>> sender) {
        sender.accept(ServerConfigurationNetworking.createClientboundPacket(hello));
    }

    @Override
    public Type type() {
        return TYPE;
    }
}
