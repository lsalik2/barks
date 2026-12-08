package net.slk.barks.api.client;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * A reply bubble this client shows, as {@link BarkClientReplies#shown()} lists it: its id, its text, whether this player may
 * pick it now, and where it hangs. It is a snapshot, taken when it was listed, and immutable. Only Barks makes these.
 *
 * <p>Where it hangs: a reply hangs under an entity, a block or a point in the world, so exactly one of {@link #entity()},
 * {@link #block()} and {@link #point()} is present. A later 1.x release may hang replies under a new kind of speaker, as the
 * kinds of {@link net.slk.barks.api.BarkSpeaker} may grow, and such a reply answers none of the three. So code that asks
 * them in turn needs a fallback for when all three are empty.
 */
public final class BarkShownReply {
    private final String id;
    private final String text;
    private final boolean pickable;
    private final OptionalInt entity;
    private final Optional<BlockPos> block;
    private final Optional<Vec3> point;

    /**
     * Not public: {@link BarkClientReplies} makes these from the replies the client keeps. Refuses a null with a
     * {@link NullPointerException}, and anything but exactly one of {@code entity}, {@code block} and {@code point} present
     * with an {@link IllegalArgumentException}.
     */
    BarkShownReply(String id, String text, boolean pickable, OptionalInt entity, Optional<BlockPos> block, Optional<Vec3> point) {
        this.id = Objects.requireNonNull(id, "id");
        this.text = Objects.requireNonNull(text, "text");
        this.pickable = pickable;
        this.entity = Objects.requireNonNull(entity, "entity");
        this.block = Objects.requireNonNull(block, "block");
        this.point = Objects.requireNonNull(point, "point");
        int present = (entity.isPresent() ? 1 : 0) + (block.isPresent() ? 1 : 0) + (point.isPresent() ? 1 : 0);
        if (present != 1) {
            throw new IllegalArgumentException("a shown reply hangs under exactly one entity, block or point, got " + present);
        }
    }

    /**
     * Gives the reply's id, as its conversation or scene names it, such as {@code wares}.
     *
     * @return the id; empty for an id longer than the 32,767 characters a packet's string may hold
     */
    public String id() {
        return id;
    }

    /**
     * Gives the reply's text as shown.
     *
     * @return the text, plain, with no styling
     */
    public String text() {
        return text;
    }

    /**
     * Tells whether this player may pick the reply now: it is theirs to pick, and its set is open, not waiting for the server's
     * answer to a pick or closed. A spectator may pick none, as their attack key picks none.
     *
     * @return true if the player may pick it now
     */
    public boolean pickable() {
        return pickable;
    }

    /**
     * Gives the entity the reply hangs under, if it hangs under one.
     *
     * @return the entity's id on this client, or empty
     */
    public OptionalInt entity() {
        return entity;
    }

    /**
     * Gives the block the reply hangs at, if it hangs at one.
     *
     * @return the block's position, or empty
     */
    public Optional<BlockPos> block() {
        return block;
    }

    /**
     * Gives the point the reply hangs at, if it hangs at one.
     *
     * @return the point, or empty
     */
    public Optional<Vec3> point() {
        return point;
    }

    /**
     * Compares this reply with another.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a shown reply with the same id, text, pickability and place
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkShownReply other && id.equals(other.id) && text.equals(other.text) && pickable == other.pickable
                && entity.equals(other.entity) && block.equals(other.block) && point.equals(other.point);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the id, the text, the pickability and the place
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, text, pickable, entity, block, point);
    }

    /**
     * Describes this reply for logs: its id, its text, whether it may be picked, and where it hangs.
     *
     * @return a string such as {@code BarkShownReply[id=wares, text=Show me your wares, pickable=true, entity=42]}, with
     *         {@code block=(3, 64, -9)} or {@code point=(1.5, 64.0, -3.25)} in place of {@code entity=42} for a reply that
     *         hangs at a block or a point
     */
    @Override
    public String toString() {
        String place;
        if (entity.isPresent()) {
            place = "entity=" + entity.getAsInt();
        } else if (block.isPresent()) {
            place = "block=(" + block.get().toShortString() + ")";
        } else {
            place = "point=" + point.orElseThrow();
        }
        return "BarkShownReply[id=" + id + ", text=" + text + ", pickable=" + pickable + ", " + place + "]";
    }
}
