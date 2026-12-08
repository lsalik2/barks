package net.slk.barks.core.config;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** Holds the loaded configs. Getters return defaults until something is set. */
public final class BarksConfig {
    private static volatile ServerConfig server = new ServerConfig();
    private static volatile ClientConfig client = new ClientConfig();
    private static volatile @Nullable Path clientFile;

    private BarksConfig() {}

    public static ServerConfig server() {
        return server;
    }

    public static void setServer(ServerConfig config) {
        server = config;
    }

    public static ClientConfig client() {
        return client;
    }

    public static void setClient(ClientConfig config) {
        client = config;
    }

    /** The client config's file, or null before the client has loaded. */
    public static @Nullable Path clientFile() {
        return clientFile;
    }

    public static void setClientFile(Path file) {
        clientFile = file;
    }
}
