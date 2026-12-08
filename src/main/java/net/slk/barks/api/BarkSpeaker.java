package net.slk.barks.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Who or what a line comes from: an entity, a block, a point in the world, or a spot on one player's screen.
 *
 * <p>Make one with {@link #of(Entity)}, {@link #atBlock(ServerLevel, BlockPos)}, {@link #at(ServerLevel, Vec3)} or
 * {@link #onScreen(ServerPlayer, float, float)}. A speaker is immutable. Two speakers are equal when they are the same
 * entity (by UUID), the same block or exact point in the same dimension, or the same screen spot for the same player.
 *
 * <p>New kinds of speaker may come in 1.x, and a speaker may then answer none of {@link #entity()}, {@link #block()},
 * {@link #point()} and {@link #screen()}, so code that asks them in turn needs a fallback.
 */
public final class BarkSpeaker {
    /**
     * A spot on one player's screen.
     *
     * @param player the player whose screen it is
     * @param x how far across the screen, from 0 (left) to 1 (right)
     * @param y how far down the screen, from 0 (top) to 1 (bottom)
     */
    public record Screen(UUID player, float x, float y) {
        /**
         * Checks the player and the spot, and makes negative zero plain zero so equal spots are equal.
         *
         * @throws NullPointerException if {@code player} is null
         * @throws IllegalArgumentException if {@code x} or {@code y} is outside 0 to 1, or not a number
         */
        public Screen {
            Objects.requireNonNull(player, "player");
            checkSpot(x, y);
            x = x + 0.0f;
            y = y + 0.0f;
        }
    }

    private final @Nullable Entity entity;
    private final @Nullable ServerLevel level;
    private final @Nullable BlockPos block;
    private final @Nullable Vec3 point;
    private final @Nullable Screen screen;

    private BarkSpeaker(@Nullable Entity entity, @Nullable ServerLevel level, @Nullable BlockPos block, @Nullable Vec3 point,
                        @Nullable Screen screen) {
        this.entity = entity;
        this.level = level;
        this.block = block;
        this.point = point;
        this.screen = screen;
    }

    /**
     * A speaker that is an entity.
     *
     * @param entity the entity that speaks
     * @return the speaker
     * @throws NullPointerException if {@code entity} is null
     */
    public static BarkSpeaker of(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        return new BarkSpeaker(entity, null, null, null, null);
    }

    /**
     * A speaker that is an exact point in a level. Its bubble stands on that point, and players within the line's range
     * see it. The line never moves; it ends early, as {@code SPEAKER_GONE}, when the point's chunk unloads. Negative zero
     * in a coordinate is made plain zero, so equal points are equal.
     *
     * @param level the level the point is in
     * @param point the point
     * @return the speaker
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if a coordinate of {@code point} is not a finite number
     */
    public static BarkSpeaker at(ServerLevel level, Vec3 point) {
        Vec3 clean = cleanPoint(point);
        return new BarkSpeaker(null, Objects.requireNonNull(level, "level"), null, clean, null);
    }

    static Vec3 cleanPoint(Vec3 point) {
        Objects.requireNonNull(point, "point");
        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)) {
            throw new IllegalArgumentException("a point must have finite coordinates, got " + point);
        }
        return new Vec3(point.x + 0.0, point.y + 0.0, point.z + 0.0);
    }

    /**
     * A speaker that is a block in a level. Its bubble stands just above the top of the block, and players within the
     * line's range see it. The line ends early, as {@code SPEAKER_GONE}, if the block is broken or becomes a different
     * block, or its chunk unloads; a door opening or a crop growing doesn't end it. If the block is already gone when the
     * line would start, the line ends without showing.
     *
     * @param level the level the block is in
     * @param pos the block's position
     * @return the speaker
     * @throws NullPointerException if an argument is null
     */
    public static BarkSpeaker atBlock(ServerLevel level, BlockPos pos) {
        return new BarkSpeaker(null, Objects.requireNonNull(level, "level"), Objects.requireNonNull(pos, "pos").immutable(), null, null);
    }

    /**
     * A speaker that is a spot on one player's screen. Only that player sees its lines, whatever their range, and the
     * bubble is drawn on their screen at that spot. The line ends early, as {@code SPEAKER_GONE}, when the player leaves
     * the game; changing dimension, or dying and respawning, doesn't end it.
     *
     * @param player the player whose screen it is
     * @param x how far across the screen, from 0 (left) to 1 (right)
     * @param y how far down the screen, from 0 (top) to 1 (bottom)
     * @return the speaker
     * @throws NullPointerException if {@code player} is null
     * @throws IllegalArgumentException if {@code x} or {@code y} is outside 0 to 1, or not a number
     */
    public static BarkSpeaker onScreen(ServerPlayer player, float x, float y) {
        Objects.requireNonNull(player, "player");
        return new BarkSpeaker(null, null, null, null, new Screen(player.getUUID(), x, y));
    }

    static void checkSpot(float x, float y) {
        if (!(x >= 0f && x <= 1f) || !(y >= 0f && y <= 1f)) {
            throw new IllegalArgumentException("a screen spot must be from 0 to 1 in each direction, got (" + x + ", " + y + ")");
        }
    }

    /**
     * The entity, for an entity speaker.
     *
     * @return the entity, or empty for any other kind
     */
    public Optional<Entity> entity() {
        return Optional.ofNullable(entity);
    }

    /**
     * The block's position, for a block speaker.
     *
     * @return the position, or empty for any other kind
     */
    public Optional<BlockPos> block() {
        return Optional.ofNullable(block);
    }

    /**
     * The point, for a point speaker.
     *
     * @return the point, or empty for any other kind
     */
    public Optional<Vec3> point() {
        return Optional.ofNullable(point);
    }

    /**
     * The screen spot, for a screen speaker.
     *
     * @return the spot, or empty for any other kind
     */
    public Optional<Screen> screen() {
        return Optional.ofNullable(screen);
    }

    /**
     * The level the speaker is in: the entity's, the point's or the block's.
     *
     * @return the level, or empty for a screen speaker, or an entity that isn't in a server level; an entity's is read from
     *         the entity each time, so it follows the entity when it changes level
     */
    public Optional<ServerLevel> level() {
        if (entity != null) {
            return entity.level() instanceof ServerLevel server ? Optional.of(server) : Optional.empty();
        }
        return Optional.ofNullable(level);
    }

    private @Nullable Identifier dimension() {
        return level == null ? null : level.dimension().identifier();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BarkSpeaker other)) {
            return false;
        }
        if (entity != null) {
            return other.entity != null && entity.getUUID().equals(other.entity.getUUID());
        }
        if (block != null) {
            return block.equals(other.block) && Objects.equals(dimension(), other.dimension());
        }
        if (point != null) {
            return point.equals(other.point) && Objects.equals(dimension(), other.dimension());
        }
        return Objects.equals(screen, other.screen);
    }

    @Override
    public int hashCode() {
        if (entity != null) {
            return entity.getUUID().hashCode();
        }
        if (block != null) {
            return Objects.hash(1, dimension(), block);
        }
        if (point != null) {
            return Objects.hash(2, dimension(), point);
        }
        return Objects.hash(3, screen);
    }

    @Override
    public String toString() {
        if (entity != null) {
            return "BarkSpeaker[entity " + entity.getName().getString() + ", " + entity.getUUID() + "]";
        }
        if (block != null) {
            return "BarkSpeaker[block " + block.toShortString() + " in " + dimension() + "]";
        }
        if (point != null) {
            return "BarkSpeaker[point " + point + " in " + dimension() + "]";
        }
        Screen s = Objects.requireNonNull(screen);
        return "BarkSpeaker[screen " + s.x() + ", " + s.y() + " of " + s.player() + "]";
    }
}
