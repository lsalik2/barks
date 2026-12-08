package net.slk.barks.api;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.network.ServerHelloPayload;

/**
 * Which items' pictures in a bark are large unless the line says {@code :small}. Call it from a mod's initializer, on both
 * the server and the client side; the server sends its list to every client that joins.
 */
public final class BarkPictures {
    private static final Set<Identifier> LARGE = ConcurrentHashMap.newKeySet();

    private BarkPictures() {}

    /**
     * Makes an item's picture large by default. Asking again for the same item does nothing.
     *
     * @param item the item's id
     * @throws IllegalArgumentException if the id is over 128 characters, or the item would be the 1025th
     */
    public static synchronized void useLargePicture(Identifier item) {
        Optional<String> refusal = refusal(item, LARGE);
        if (refusal.isPresent()) {
            throw new IllegalArgumentException(refusal.get());
        }
        LARGE.add(item);
    }

    /**
     * Returns whether an item's picture is large by default.
     *
     * @param item the item's id
     * @return {@code true} if it was made large
     */
    public static boolean usesLargePicture(Identifier item) {
        return LARGE.contains(item);
    }

    /**
     * Returns every item whose picture is large by default.
     *
     * @return a snapshot of the items' ids
     */
    public static Set<Identifier> largePictures() {
        return Set.copyOf(LARGE);
    }

    /** Why this item can't be added to those, or empty if it can. */
    static Optional<String> refusal(Identifier item, Set<Identifier> held) {
        if (held.contains(item)) {
            return Optional.empty();
        }
        if (item.toString().length() > ServerHelloPayload.MAX_ITEM_ID_LENGTH) {
            return Optional.of("An item id is at most " + ServerHelloPayload.MAX_ITEM_ID_LENGTH + " characters: " + item);
        }
        if (held.size() >= ServerHelloPayload.MAX_LARGE_ITEMS) {
            return Optional.of("At most " + ServerHelloPayload.MAX_LARGE_ITEMS + " items can have large pictures");
        }
        return Optional.empty();
    }
}
