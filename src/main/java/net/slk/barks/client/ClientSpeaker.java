package net.slk.barks.client;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.network.SpeakerPlace;

/**
 * Who a bubble on this client belongs to: the key {@link ClientBubbles} keeps a speaker's bubbles by, made from a show or
 * end payload's entity id and place. Two payloads are from one speaker when their keys are equal, so a point is the same
 * speaker only at the exact same position, and a screen spot only at the exact same fractions, as on the server.
 *
 * <p>A point's or a block's key holds no level: the client keeps those of the level it is in, and drops them when it
 * changes level ({@link ClientBubbles#levelChanged()}).
 */
public sealed interface ClientSpeaker {
    /**
     * An entity, by its id on this client.
     *
     * @param id the entity's id
     */
    record OfEntity(int id) implements ClientSpeaker {}

    /**
     * A point in the client's level.
     *
     * @param point where the bubble stands
     */
    record AtPoint(Vec3 point) implements ClientSpeaker {}

    /**
     * A block in the client's level.
     *
     * @param pos the block's position; the bubble stands above its top face
     */
    record AtBlock(BlockPos pos) implements ClientSpeaker {}

    /**
     * A spot on this player's screen, as fractions of its width and height.
     *
     * @param x from 0 at the left to 1 at the right
     * @param y from 0 at the top to 1 at the bottom
     */
    record OnScreen(float x, float y) implements ClientSpeaker {}

    /**
     * Makes the key for a payload's speaker: its place if it has one, whatever the entity id says, and else the entity.
     * A line with neither (an id of -1 and no place, as a place of a kind this version doesn't know reads) is dropped
     * before it gets here.
     *
     * @param entityId the payload's entity id, -1 for a speaker that isn't an entity
     * @param place    the payload's place, empty for an entity
     * @return the speaker's key
     */
    static ClientSpeaker of(int entityId, Optional<SpeakerPlace> place) {
        return place.<ClientSpeaker>map(p -> switch (p) {
            case SpeakerPlace.Point point -> new AtPoint(point.point());
            case SpeakerPlace.Block block -> new AtBlock(block.pos());
            case SpeakerPlace.Screen screen -> new OnScreen(screen.x(), screen.y());
        }).orElseGet(() -> new OfEntity(entityId));
    }
}
