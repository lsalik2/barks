package net.slk.barks.core;

import org.jspecify.annotations.Nullable;

/** Holds the active {@link BarkService}. */
public final class BarkServices {
    private static volatile @Nullable BarkService service;

    private BarkServices() {}

    /**
     * Sets the active service.
     *
     * @param service the service that {@code Barks} delegates to
     */
    public static void set(BarkService service) {
        BarkServices.service = service;
    }

    /**
     * Gives the active service.
     *
     * @return the service
     * @throws IllegalStateException if no service has been set yet
     */
    public static BarkService get() {
        BarkService s = service;
        if (s == null) {
            throw new IllegalStateException("Barks is not loaded yet: call it after mod initialization");
        }
        return s;
    }
}
