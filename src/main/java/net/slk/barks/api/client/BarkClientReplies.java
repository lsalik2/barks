package net.slk.barks.api.client;

import java.util.List;
import java.util.Objects;
import net.slk.barks.core.ClientReplyService;
import net.slk.barks.core.ClientReplyServices;

/**
 * A helper for a mod's client game tests: it lists the reply bubbles this client shows, and picks one by its id the way a
 * player does by aiming at it and hitting it, without the test reaching into Barks's own classes. It works in any client.
 *
 * <p>A pick goes to the server as the attack key's does, and the server decides it as it decides a hit, by who may pick,
 * reach and every other rule. So {@link Result#PICKED} means only that the pick was sent; the set closing with the reply
 * picked says it was accepted. The helper gives a client nothing a player can't already do: any client can send that pick.
 * Like the attack key, it sends nothing for a spectator.
 *
 * <p>Threads: both methods are called on the client thread, where the client keeps its replies, as a client game test's
 * {@code computeOnClient} and {@code waitFor} run their code. Anywhere else they throw {@link IllegalStateException}, as
 * they do in a game without Barks's client side, such as a dedicated server.
 */
public final class BarkClientReplies {
    private BarkClientReplies() {}

    /**
     * What a pick by id came to.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Result {
        /**
         * A reply with the id was the player's to pick, in an open set, and its pick was sent: the set waits for the server's
         * answer, as after a hit.
         */
        PICKED,
        /**
         * Replies with the id are shown, but none is the player's to pick now: each is someone else's, or its set waits for the
         * server's answer to a pick, or has closed, or the player is a spectator. Or one is, and no pick can be sent, as the
         * server doesn't take Barks's picks; its set stays open. Nothing was sent.
         */
        NOT_PICKABLE,
        /** No reply shown has the id. Nothing was sent. */
        NOT_SHOWN
    }

    /**
     * Lists every reply this client shows now, set by set, the oldest set first (the server's sets in ascending order of id),
     * each set's replies in order. A set that has closed is listed until its replies have left, with none pickable.
     *
     * @return the replies shown, a list that can't be changed; empty when none are
     * @throws IllegalStateException if called off the client thread, or in a game without Barks's client side
     */
    public static List<BarkShownReply> shown() {
        return List.copyOf(onClientThread().shown(BarkShownReply::new));
    }

    /**
     * Picks the shown reply with an id, as the attack key on it would, with no aiming and no swing of the hand. The newest set
     * with a reply of that id that is the player's to pick, and open, is picked: the same pick a hit sends goes to the server,
     * and the set waits for its answer, as after a hit. When none is, nothing is sent, and a spectator sends nothing.
     *
     * @param id the reply's id, as its conversation or scene names it
     * @return {@link Result#PICKED} if the pick was sent, {@link Result#NOT_PICKABLE} if replies with the id are shown but
     *         none could be picked, and {@link Result#NOT_SHOWN} if none is shown
     * @throws NullPointerException     if {@code id} is null
     * @throws IllegalArgumentException if {@code id} is empty
     * @throws IllegalStateException    if called off the client thread, or in a game without Barks's client side
     */
    public static Result pick(String id) {
        Objects.requireNonNull(id, "id");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("pick needs a reply's id, got \"\"");
        }
        return switch (onClientThread().pick(id)) {
            case PICKED -> Result.PICKED;
            case NOT_PICKABLE -> Result.NOT_PICKABLE;
            case NOT_SHOWN -> Result.NOT_SHOWN;
        };
    }

    /** The client's replies, once the caller is known to be on the client thread. */
    private static ClientReplyService onClientThread() {
        ClientReplyService replies = ClientReplyServices.get();
        if (!replies.onClientThread()) {
            throw new IllegalStateException("BarkClientReplies is called on the client thread, where the client keeps its replies");
        }
        return replies;
    }
}
