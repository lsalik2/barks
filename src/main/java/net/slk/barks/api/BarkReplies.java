package net.slk.barks.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * The replies a waiting step offers together, and the speaker they hang under. Make them with {@link #of(BarkReply...)}, and
 * get a copy that hangs under a speaker of your choice from {@link #under(BarkSpeaker)}. They are immutable.
 *
 * <p>With no speaker named, a {@link BarkScene.Builder#build() built} scene hangs them under the turn before their step, the
 * closest one that isn't an aside, so {@link BarkScene.Step#replies()} always has one. When that turn is a one-of, all its
 * turns must have one speaker and none be an aside; otherwise the scene can't know which speaker they hang under, and the
 * replies must name theirs.
 */
public final class BarkReplies {
    private final List<BarkReply> replies;
    private final @Nullable BarkSpeaker under;

    private BarkReplies(List<BarkReply> replies, @Nullable BarkSpeaker under) {
        this.replies = replies;
        this.under = under;
    }

    /**
     * Makes replies that hang under the speaker of the turn before their step.
     *
     * @param replies the replies, in the order they are shown
     * @return the replies
     * @throws NullPointerException     if the array or any reply in it is null
     * @throws IllegalArgumentException if there are none, or two share an id
     */
    public static BarkReplies of(BarkReply... replies) {
        return of(List.of(replies));
    }

    /**
     * Makes replies that hang under the speaker of the turn before their step.
     *
     * @param replies the replies, in the order they are shown; the list is copied
     * @return the replies
     * @throws NullPointerException     if the list or any reply in it is null
     * @throws IllegalArgumentException if there are none, or two share an id
     */
    public static BarkReplies of(List<BarkReply> replies) {
        List<BarkReply> copy = List.copyOf(replies);
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("replies need at least one reply");
        }
        Set<String> ids = new HashSet<>();
        for (BarkReply reply : copy) {
            if (!ids.add(reply.id())) {
                throw new IllegalArgumentException("two replies have the id \"" + reply.id() + "\": a pick names the one it means");
            }
        }
        return new BarkReplies(copy, null);
    }

    /**
     * Gives a copy that hangs under this speaker.
     *
     * @param speaker the speaker the replies hang under; not a screen spot
     * @return a copy under the speaker
     * @throws NullPointerException     if {@code speaker} is null
     * @throws IllegalArgumentException if {@code speaker} is a spot on a player's screen
     */
    public BarkReplies under(BarkSpeaker speaker) {
        Objects.requireNonNull(speaker, "speaker");
        if (speaker.screen().isPresent()) {
            throw new IllegalArgumentException("replies can't hang under a spot on a screen: " + speaker);
        }
        return new BarkReplies(replies, speaker);
    }

    /**
     * Gives a copy that hangs under this entity: {@link #under(BarkSpeaker)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity the replies hang under
     * @return a copy under the entity
     * @throws NullPointerException if {@code speaker} is null
     */
    public BarkReplies under(Entity speaker) {
        return under(BarkSpeaker.of(speaker));
    }

    /**
     * Gives the replies, in the order they are shown.
     *
     * @return an unmodifiable, non-empty list
     */
    public List<BarkReply> replies() {
        return replies;
    }

    /**
     * Gives the speaker the replies hang under.
     *
     * @return the speaker, or empty if none was named; present on a built scene's steps
     */
    public Optional<BarkSpeaker> under() {
        return Optional.ofNullable(under);
    }

    /** Gives a copy under this speaker, even a screen spot, for a scene filling in the speaker of the turn before. */
    BarkReplies filledUnder(BarkSpeaker speaker) {
        return new BarkReplies(replies, speaker);
    }

    /**
     * Compares these replies with others by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has equal replies, in the same order, under the same speaker
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkReplies other && replies.equals(other.replies) && Objects.equals(under, other.under);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the replies and the speaker
     */
    @Override
    public int hashCode() {
        return Objects.hash(replies, under);
    }

    /**
     * Describes these replies for logs: the replies, then the speaker if there is one.
     *
     * @return a string such as {@code BarkReplies[[BarkReply[...]], under=BarkSpeaker[...]]}
     */
    @Override
    public String toString() {
        return "BarkReplies[" + replies + (under == null ? "" : ", under=" + under) + "]";
    }
}
