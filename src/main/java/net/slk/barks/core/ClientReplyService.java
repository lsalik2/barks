package net.slk.barks.core;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The reply bubbles this client shows, as the client API's test helper ({@code BarkClientReplies}) lists and picks them.
 * Common code never reaches client code, so Barks's client side sets one in {@link ClientReplyServices} when it starts,
 * backed by the replies it keeps, and the helper goes through it. Every method but {@link #onClientThread()} is called on the
 * client thread.
 */
public interface ClientReplyService {
    /**
     * Tells whether the caller is on the client thread.
     *
     * @return true on the client thread
     */
    boolean onClientThread();

    /**
     * Makes each reply shown now, set by set, the oldest set first (in ascending order of set id), each set's replies in
     * order. A spectator may pick none.
     *
     * @param factory makes one reply shown from its parts
     * @param <T>     what the factory makes
     * @return the replies made, in that order
     */
    <T> List<T> shown(ShownReplyFactory<T> factory);

    /**
     * Picks a shown reply by its id, as the attack key on it would, with no aim and no swing of the hand: the newest set with
     * a reply of that id that the player may pick sends its pick, and waits for the server's answer.
     *
     * @param id the reply's id, never empty
     * @return what came of it
     */
    PickResult pick(String id);

    /**
     * Makes one reply shown from its parts.
     *
     * @param <T> what it makes
     */
    @FunctionalInterface
    interface ShownReplyFactory<T> {
        /**
         * Makes one reply shown.
         *
         * @param id       the reply's id; empty from a server older than 0.17.0
         * @param text     its text as shown, plain
         * @param pickable whether the player may pick it now
         * @param entity   the entity it hangs under, by its id on this client, if it hangs under one
         * @param block    the block it hangs at, if it hangs at one
         * @param point    the point it hangs at, if it hangs at one
         * @return the reply shown
         */
        T make(String id, String text, boolean pickable, OptionalInt entity, Optional<BlockPos> block, Optional<Vec3> point);
    }

    /** What a pick by id came to. */
    enum PickResult {
        /** The pick was sent, and its set waits for the server's answer. */
        PICKED,
        /** Replies with the id are shown, but none could be picked now, or the pick couldn't be sent. Nothing was sent. */
        NOT_PICKABLE,
        /** No reply shown has the id. */
        NOT_SHOWN
    }
}
