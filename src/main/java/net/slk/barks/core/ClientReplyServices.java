package net.slk.barks.core;

import org.jspecify.annotations.Nullable;

/** Holds the client's {@link ClientReplyService}, which Barks's client side sets when it starts. */
public final class ClientReplyServices {
    private static volatile @Nullable ClientReplyService service;

    private ClientReplyServices() {}

    /**
     * Sets the client's service.
     *
     * @param service the service that {@code BarkClientReplies} goes through
     */
    public static void set(ClientReplyService service) {
        ClientReplyServices.service = service;
    }

    /**
     * Gives the client's service.
     *
     * @return the service
     * @throws IllegalStateException if none has been set: Barks's client side isn't loaded, as on a dedicated server, or
     *                               hasn't started yet
     */
    public static ClientReplyService get() {
        ClientReplyService s = service;
        if (s == null) {
            throw new IllegalStateException(
                    "Barks's client side is not loaded: BarkClientReplies works in a client with Barks, after mod initialization");
        }
        return s;
    }
}
