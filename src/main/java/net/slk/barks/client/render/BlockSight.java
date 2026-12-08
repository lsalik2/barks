package net.slk.barks.client.render;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * Whether a block stands between the camera and a speaker's bubbles, so part of them is hidden: a ray is cast from the
 * camera to five points, the speaker's anchor first and then the four corners of the rectangle that covers its bubbles and
 * its replies, in the plane across the view through the anchor, where they are drawn ({@link #points}). Any one blocked
 * blocks the speaker, so a bubble poking into a wall beside its speaker counts while its anchor is in plain view, and a
 * hidden anchor costs one ray.
 *
 * <p>While a speaker is blocked, and its faint pass may draw, a ray is also cast to the middle of each of its item pictures
 * that shows, at most {@link #MAX_PICTURE_RAYS} of them, placed as the five points are, so its faint pass draws a
 * picture's sprite only where a block hides that picture.
 *
 * <p>Each speaker keeps what it last saw ({@link Sight}): whether it was blocked and which of its pictures were, cast again
 * at most once a tick, and how faint the part behind a block is drawn, eased towards that.
 *
 * <p>No ray walks the blocks past the chunks the client may hold, however far off a server places a speaker ({@link #of}).
 */
final class BlockSight {
    /**
     * How much nearer the camera than a point a block's surface must be to hide it, in blocks: a point resting on a face, as a
     * block speaker's anchor may, isn't hidden by that face.
     */
    static final double SLACK = 0.05;
    /**
     * The most rays a speaker casts to its pictures' middles in one cast ({@link Sight#castPictures}): a blocked speaker
     * whose lines hold many pictures casts no more than this each tick, in the frame the tick turns. Pictures past these
     * count as not hidden.
     */
    static final int MAX_PICTURE_RAYS = 32;

    private BlockSight() {}

    /** Whether something stands between two points, such as the game's blocks ({@link #of}). */
    @FunctionalInterface
    interface Clip {
        /**
         * Returns whether something stands between two points.
         *
         * @param from where the ray starts: the camera
         * @param to   where it ends
         * @return true if the ray is blocked before it gets there
         */
        boolean blocked(Vec3 from, Vec3 to);
    }

    /**
     * Returns whether a ray from the camera to any of the points is blocked, casting them in order and stopping at the first
     * that is.
     *
     * @param camera where the rays start
     * @param points where they end: the anchor first ({@link #points}), so a hidden anchor costs one ray
     * @param clip   what may block them
     * @return true if one is blocked
     */
    static boolean anyBlocked(Vec3 camera, List<Vec3> points, Clip clip) {
        for (Vec3 point : points) {
            if (clip.blocked(camera, point)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the game's clip in a level: a ray is blocked by a block's visual shape, as the camera sees it, or by lava, or
     * a mod's fluid in the lava tag, which is opaque, though not the one in the block the ray starts in, as with the eyes in
     * lava; never by water, which is see-through, an entity or a block that {@link #drawsNothing draws nothing}; when what
     * it hits is nearer the camera than the ray's end by more than {@link #SLACK} ({@link #hides}). Casting runs on the
     * client thread.
     *
     * <p>A ray walks the blocks no further than the chunks the client may hold, {@code (renderDistance + 1) × 16} blocks from
     * where it starts ({@link #within}), as past them the client's level is air. A block it hits there is still judged
     * against the ray's true end, so a wall near the camera hides a speaker far behind it. So a speaker a server places
     * millions of blocks off costs no more than one at the edge of the loaded area, and one with no place in the level, as at
     * an infinite or NaN point, casts nothing and isn't blocked.
     *
     * @param level          the level, the client's
     * @param renderDistance the effective render distance, in chunks ({@code Options.getEffectiveRenderDistance()})
     * @return the clip
     */
    static Clip of(BlockGetter level, int renderDistance) {
        double reach = (renderDistance + 1) * (double) SectionPos.SECTION_SIZE;
        return (from, to) -> {
            Vec3 end = within(from, to, reach);
            if (end == null) {
                return false;
            }
            BlockHitResult hit = level.clip(new Sightline(from, end));
            return hit.getType() == HitResult.Type.BLOCK && hides(from, to, hit.getLocation());
        };
    }

    /**
     * Returns where a ray stops walking the blocks: its end, or the point along it {@code reach} blocks from its start if the
     * end is further.
     *
     * @param from  where the ray starts
     * @param to    where it ends
     * @param reach the furthest it walks, in blocks
     * @return where it stops; null if the end, or the way to it, isn't a finite point in the level
     */
    static @Nullable Vec3 within(Vec3 from, Vec3 to, double reach) {
        double x = to.x - from.x;
        double y = to.y - from.y;
        double z = to.z - from.z;
        if (Math.sqrt(x * x + y * y + z * z) <= reach) {
            return to;
        }
        double largest = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
        if (!Double.isFinite(largest)) {
            return null; // NaN or infinite
        }
        // Scaled down by the largest first, so a way too long for its length to fit a double still has a direction.
        x /= largest;
        y /= largest;
        z /= largest;
        double scale = reach / Math.sqrt(x * x + y * y + z * z);
        return new Vec3(from.x + x * scale, from.y + y * scale, from.z + z * scale);
    }

    /**
     * Returns whether a block draws nothing the camera could see, so it hides no bubble: it has no model and no block entity
     * to draw it, as a barrier, a light block or a structure void. A barrier's visual shape is a full block though it shows
     * nothing, so a speaker caged in barriers would be seen behind a block all the time. A block with no model that a block
     * entity draws, as a piston's moving block, still hides what is behind it.
     *
     * @param state the block
     * @return true if it draws nothing
     */
    static boolean drawsNothing(BlockState state) {
        return state.getRenderShape() == RenderShape.INVISIBLE && !state.hasBlockEntity();
    }

    /**
     * A ray from the camera through blocks' visual shapes, but not through those that {@link #drawsNothing draw nothing}, and
     * through lava, or a mod's fluid in the lava tag, still or flowing, which is opaque, but not water, which is
     * see-through. The game's own lava is told by its fluid as well as by the tag, so it hides while tags aren't bound. The
     * fluid in the block the ray starts in hides nothing: a ray that starts inside lava would hit it at once, so with the
     * eyes in lava, every bubble would be hidden and no reply could be aimed at.
     */
    private static final class Sightline extends ClipContext {
        /** The block the ray starts in, whose fluid it passes through. */
        private final BlockPos start;

        Sightline(Vec3 from, Vec3 to) {
            super(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.ANY, CollisionContext.empty());
            start = BlockPos.containing(from);
        }

        @Override
        public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
            return drawsNothing(state) ? Shapes.empty() : super.getBlockShape(state, level, pos);
        }

        @Override
        public VoxelShape getFluidShape(FluidState fluid, BlockGetter level, BlockPos pos) {
            boolean lava = fluid.getType().isSame(Fluids.LAVA) || (!fluid.isEmpty() && fluid.is(FluidTags.LAVA));
            return lava && !pos.equals(start) ? super.getFluidShape(fluid, level, pos) : Shapes.empty();
        }
    }

    /**
     * Returns whether a block a ray hit hides the ray's end: it is nearer the start by more than {@link #SLACK}.
     *
     * @param from where the ray starts
     * @param to   where it ends
     * @param hit  where it hit the block
     * @return true if the block hides the end
     */
    static boolean hides(Vec3 from, Vec3 to, Vec3 hit) {
        return from.distanceTo(hit) < from.distanceTo(to) - SLACK;
    }

    /**
     * Puts a speaker's points into a list, after what it holds: its anchor, then the four corners of a rectangle in the plane
     * across the view through the anchor, where the bubbles are drawn, so at the anchor's depth.
     *
     * @param anchor the anchor, in the level
     * @param x0     the rectangle's left edge, in blocks to the right of the anchor across the view
     * @param y0     its bottom edge, in blocks above the anchor up the view
     * @param x1     its right edge
     * @param y1     its top edge
     * @param left   the camera's left axis
     * @param up     the camera's up axis
     * @param into   the list the points are added to
     */
    static void points(Vec3 anchor, double x0, double y0, double x1, double y1, Vector3fc left, Vector3fc up,
                       List<Vec3> into) {
        into.add(anchor);
        into.add(corner(anchor, x0, y0, left, up));
        into.add(corner(anchor, x1, y0, left, up));
        into.add(corner(anchor, x0, y1, left, up));
        into.add(corner(anchor, x1, y1, left, up));
    }

    /**
     * Returns the point {@code across} blocks to the right of the anchor and {@code rise} up, in the plane across the view
     * through the anchor, as a corner of the speaker's points is placed ({@link #points}).
     *
     * @param anchor the anchor, in the level
     * @param across how far to the right of the anchor across the view, in blocks
     * @param rise   how far up the view, in blocks
     * @param left   the camera's left axis
     * @param up     the camera's up axis
     * @return the point, in the level
     */
    static Vec3 corner(Vec3 anchor, double across, double rise, Vector3fc left, Vector3fc up) {
        return anchor.add(-left.x() * across + up.x() * rise, -left.y() * across + up.y() * rise,
                -left.z() * across + up.z() * rise);
    }

    /**
     * What a speaker keeps of its sight from frame to frame: whether it was {@link #blocked()} when its points were last cast,
     * which of its pictures a block {@link #hides}, and how {@link #faint()} the part of its bubbles behind a block is drawn,
     * eased towards 1 while it is blocked and 0 otherwise, at the overlap fade's rate ({@link Occlusion#ease}). Each frame,
     * the renderer eases it first, then casts the points again if they are {@link #due}, and while they are blocked its
     * pictures' middles too, so a new result is eased towards from the next frame on. While no faint pass can show, nothing
     * is cast, and it is {@link #forget forgotten}.
     */
    static final class Sight {
        /** {@link #castAt} before the first cast. */
        private static final long NEVER = Long.MIN_VALUE;

        private boolean blocked;
        private float faint;
        /** When {@link #faint} was last eased, on the bubbles' clock, in ticks with the partial tick; NaN before. */
        private double faintTime = Double.NaN;
        /** The bubbles' tick the points were last cast at; {@link #NEVER} before. */
        private long castAt = NEVER;
        /** The renderer's walk through the speakers it was last in, so a speaker that is gone is dropped. */
        long walked;
        /**
         * The pictures, by their models, whose middles a block hid when last cast; null until one first is. Emptied at every
         * cast, so it holds none while the speaker isn't blocked.
         */
        private @Nullable Set<Object> hidden;

        /**
         * Returns whether a block hid the anchor or a corner when the points were last cast; false before the first cast.
         *
         * @return true if blocked
         */
        boolean blocked() {
            return blocked;
        }

        /**
         * Returns how faint the part of the speaker's bubbles behind a block is drawn, from 0 to 1.
         *
         * @return the factor
         */
        float faint() {
            return faint;
        }

        /**
         * Returns whether the points are due to be cast again: on a tick of the bubbles' clock they weren't cast on.
         *
         * @param tick the bubbles' tick now
         * @return true if not cast this tick
         */
        boolean due(long tick) {
            return castAt != tick;
        }

        /**
         * Eases {@link #faint()} towards 1 if the last cast was blocked, or 0, by the time passed since it was last eased: so
         * a speaker that casts nothing for a while, as one out of view, comes back as faint as it would have been. It snaps
         * the first time and under reduced motion.
         *
         * @param time          the bubbles' clock now, in ticks with the partial tick
         * @param reducedMotion whether the player turned motion down
         */
        void ease(double time, boolean reducedMotion) {
            faint = Occlusion.ease(faint, blocked ? 1f : 0f, faintTime, time, reducedMotion);
            faintTime = time;
        }

        /**
         * Keeps what the points' rays found this tick. The first time, with nothing to ease from, {@link #faint()} snaps to
         * it; after that it eases towards it from the next {@link #ease} on.
         *
         * @param blocked whether a ray was blocked
         * @param tick    the bubbles' tick they were cast on
         */
        void cast(boolean blocked, long tick) {
            if (castAt == NEVER) {
                faint = blocked ? 1f : 0f;
            }
            this.blocked = blocked;
            castAt = tick;
            if (hidden != null) {
                hidden.clear();
            }
        }

        /**
         * Forgets what the points' rays found, as though they had never been cast, while no faint pass can show and none are
         * ({@link BubbleRenderer}): it is then not {@link #blocked()}, not {@link #faint()} and {@link #hides} no picture, and
         * once a faint pass can show again, the first cast snaps {@link #faint()} to what it finds, as the first one ever
         * does, rather than easing from what was found before.
         */
        void forget() {
            if (castAt == NEVER) {
                return; // forgotten already, as on every frame while no faint pass can show
            }
            blocked = false;
            faint = 0f;
            faintTime = Double.NaN;
            castAt = NEVER;
            if (hidden != null) {
                hidden.clear();
            }
        }

        /**
         * Casts a ray to each picture's middle, in order, at most {@link #MAX_PICTURE_RAYS} of them, and keeps those a block
         * hides ({@link #hide}), after this tick's cast of the points ({@link #cast}). Pictures past the most count as not
         * hidden.
         *
         * @param camera   where the rays start
         * @param pictures the pictures, by their models, in the order they are drawn
         * @param middles  each one's middle, in the level, in the same order
         * @param clip     what may block the rays
         * @return the rays cast
         */
        int castPictures(Vec3 camera, List<?> pictures, List<Vec3> middles, Clip clip) {
            int rays = Math.min(Math.min(pictures.size(), middles.size()), MAX_PICTURE_RAYS);
            for (int i = 0; i < rays; i++) {
                if (clip.blocked(camera, middles.get(i))) {
                    hide(pictures.get(i));
                }
            }
            return rays;
        }

        /**
         * Keeps that a block hid a picture's middle in this tick's cast, made just before ({@link #cast}).
         *
         * @param picture the picture, by its model, told apart by identity
         */
        void hide(Object picture) {
            if (hidden == null) {
                hidden = Collections.newSetFromMap(new IdentityHashMap<>());
            }
            hidden.add(picture);
        }

        /**
         * Returns whether a block hid a picture's middle when the points were last cast: never while the speaker wasn't
         * blocked, nor for a picture not cast, as one that showed only after.
         *
         * @param picture the picture, by its model
         * @return true if hidden
         */
        boolean hides(Object picture) {
            return hidden != null && hidden.contains(picture);
        }
    }
}
