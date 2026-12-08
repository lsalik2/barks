package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BlockSightTest {
    /** A player's eyes, at a block's middle. */
    private static final Vec3 CAMERA = new Vec3(0.5, 65.62, 0.5);
    /** Looking south, along +z, the camera's left is east, +x. */
    private static final Vector3fc FORWARD = new Vector3f(0, 0, 1);
    private static final Vector3fc LEFT = new Vector3f(1, 0, 0);
    private static final Vector3fc UP = new Vector3f(0, 1, 0);
    /** Over a villager's head, 4 blocks south. */
    private static final Vec3 ANCHOR = new Vec3(0.5, 66.05, 4.5);
    /** The rectangle over the anchor: 1 block to either side of it, and half a block up from it. */
    private static final double X0 = -1;
    private static final double Y0 = 0;
    private static final double X1 = 1;
    private static final double Y1 = 0.5;
    /** The rectangle's corners, as the camera sees them: its left is east, so its left edge is at x 1.5. */
    private static final Vec3 BOTTOM_LEFT = new Vec3(1.5, 66.05, 4.5);
    private static final Vec3 BOTTOM_RIGHT = new Vec3(-0.5, 66.05, 4.5);
    private static final Vec3 TOP_LEFT = new Vec3(1.5, 66.55, 4.5);
    private static final Vec3 TOP_RIGHT = new Vec3(-0.5, 66.55, 4.5);
    private static final double EPSILON = 1e-9;
    /** The render distance the game's clip is given, in chunks: the game's least, so a ray reaches 48 blocks. */
    private static final int RENDER_DISTANCE = 2;
    /** How far a ray reaches at that render distance: to the edge of the chunks the client may hold. */
    private static final double REACH = (RENDER_DISTANCE + 1) * 16;

    /** A clip that blocks the rays to the points it is given and no others, and keeps every ray cast. */
    private static final class Blocking implements BlockSight.Clip {
        private final List<Vec3> blocked;
        final List<Vec3[]> cast = new ArrayList<>();

        Blocking(Vec3... blocked) {
            this.blocked = List.of(blocked);
        }

        @Override
        public boolean blocked(Vec3 from, Vec3 to) {
            cast.add(new Vec3[] {from, to});
            return blocked.stream().anyMatch(point -> point.distanceTo(to) < EPSILON);
        }
    }

    /**
     * Air, but for a wall of one block 5 wide and 3 high across the view, 2 blocks south between the camera and the anchor
     * unless placed further, and it keeps how far from the camera the furthest block looked at is.
     */
    private static final class Walled implements BlockGetter {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        /** The distance from the camera to the middle of the furthest block looked at, in blocks. */
        double furthest;

        Walled(BlockState wall) {
            this(wall, 2);
        }

        /** A wall in the blocks at z {@code z}, its near face {@code z - 0.5} blocks south of the camera. */
        Walled(BlockState wall, int z) {
            for (int x = -2; x <= 2; x++) {
                for (int y = 64; y <= 66; y++) {
                    blocks.put(new BlockPos(x, y, z), wall);
                }
            }
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            furthest = Math.max(furthest, CAMERA.distanceTo(Vec3.atCenterOf(pos)));
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** The anchor and its rectangle's corners, as the renderer places them. */
    private static List<Vec3> points() {
        List<Vec3> points = new ArrayList<>();
        BlockSight.points(ANCHOR, X0, Y0, X1, Y1, LEFT, UP, points);
        return points;
    }

    @Test
    void clearWhenNothingBlocked() {
        Blocking clip = new Blocking();
        assertFalse(BlockSight.anyBlocked(CAMERA, points(), clip));
        assertEquals(5, clip.cast.size(), "a ray to the anchor and to each corner");
        for (Vec3[] ray : clip.cast) {
            assertEquals(CAMERA, ray[0], "every ray is cast from the camera");
        }
    }

    @Test
    void blockedWhenOnlyACornerIs() {
        // A bubble poking into a wall beside its speaker: the anchor is in plain view, one corner isn't.
        for (Vec3 corner : List.of(BOTTOM_LEFT, BOTTOM_RIGHT, TOP_LEFT, TOP_RIGHT)) {
            Blocking clip = new Blocking(corner);
            assertTrue(BlockSight.anyBlocked(CAMERA, points(), clip), "blocked when only " + corner + " is");
        }
    }

    @Test
    void anchorBlocked() {
        Blocking clip = new Blocking(ANCHOR);
        assertTrue(BlockSight.anyBlocked(CAMERA, points(), clip));
        assertEquals(1, clip.cast.size(), "the anchor is cast first, so a hidden anchor costs one ray");
    }

    @Test
    void theGamesClipIsBlockedByAWall() {
        assertTrue(BlockSight.anyBlocked(CAMERA, points(), BlockSight.of(new Walled(Blocks.STONE.defaultBlockState()), RENDER_DISTANCE)),
                "a stone wall");
        assertTrue(BlockSight.anyBlocked(CAMERA, points(), BlockSight.of(new Walled(Blocks.CHEST.defaultBlockState()), RENDER_DISTANCE)),
                "a wall of chests, drawn with a block entity");
    }

    @Test
    void theGamesClipSeesThroughABarrier() {
        // A barrier's visual shape is a full block, though it draws nothing: a speaker caged in barriers isn't behind a block.
        for (BlockState wall : List.of(Blocks.BARRIER.defaultBlockState(), Blocks.LIGHT.defaultBlockState(),
                Blocks.STRUCTURE_VOID.defaultBlockState(), Blocks.AIR.defaultBlockState())) {
            assertFalse(BlockSight.anyBlocked(CAMERA, points(), BlockSight.of(new Walled(wall), RENDER_DISTANCE)), "a wall of " + wall);
        }
    }

    @Test
    void theGamesClipIsBlockedByLavaButNotByWater() {
        // Lava is opaque, so a lavafall in front of a speaker hides it, and the part behind shows faint; water is see-through.
        Walled lava = new Walled(Blocks.LAVA.defaultBlockState());
        assertTrue(BlockSight.anyBlocked(CAMERA, points(), BlockSight.of(lava, RENDER_DISTANCE)), "a wall of lava");
        assertTrue(BlockSight.of(lava, RENDER_DISTANCE).blocked(CAMERA, ANCHOR), "the anchor behind lava");
        assertFalse(BlockSight.of(lava, RENDER_DISTANCE).blocked(CAMERA, new Vec3(0.5, 65.62, 1.5)), "a point before the lava");
        Walled water = new Walled(Blocks.WATER.defaultBlockState());
        assertFalse(BlockSight.anyBlocked(CAMERA, points(), BlockSight.of(water, RENDER_DISTANCE)), "a wall of water");
    }

    @Test
    void withTheEyesInLavaTheLavaTheyAreInHidesNothing() {
        // A ray that starts inside lava hits it at once: with the eyes in lava, every bubble would be hidden, and no reply
        // could be aimed at. The fluid in the block that holds the camera is let through; lava beyond it still hides.
        BlockState lava = Blocks.LAVA.defaultBlockState();
        Walled eyesInLava = new Walled(lava, 0);
        assertEquals(lava, eyesInLava.getBlockState(BlockPos.containing(CAMERA)), "the eyes are in lava");
        BlockSight.Clip clip = BlockSight.of(eyesInLava, RENDER_DISTANCE);
        assertFalse(BlockSight.anyBlocked(CAMERA, points(), clip), "the lava they are in hides nothing");
        assertFalse(clip.blocked(CAMERA, ANCHOR), "nor the anchor in open air");
        Walled lavafall = new Walled(lava, 2);
        for (int x = -2; x <= 2; x++) {
            for (int y = 64; y <= 66; y++) {
                lavafall.blocks.put(new BlockPos(x, y, 0), lava);
            }
        }
        assertTrue(BlockSight.of(lavafall, RENDER_DISTANCE).blocked(CAMERA, ANCHOR), "but a wall of lava beyond still hides it");
    }

    @Test
    void aRayToASpeakerFarOffStopsAtTheChunksTheClientMayHold() {
        // A server may place a speaker anywhere: the rays to one 10 million blocks off walk no further than the loaded area,
        // and a wall near the camera still hides it.
        Walled walled = new Walled(Blocks.STONE.defaultBlockState());
        BlockSight.Clip clip = BlockSight.of(walled, RENDER_DISTANCE);
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertTrue(clip.blocked(CAMERA, new Vec3(0.5, 65.62, 1e7)), "behind the wall, 10 million blocks south");
            assertFalse(clip.blocked(CAMERA, new Vec3(0.5, 65.62, -1e7)), "in open air, 10 million blocks north");
            assertFalse(clip.blocked(CAMERA, new Vec3(3e6, 1e6, -1e7)), "in open air, far off up and to the side");
            assertTrue(clip.blocked(CAMERA, new Vec3(0.5, 65.62, 1e300)), "so far off its distance overflows");
        });
        assertTrue(walled.furthest <= REACH + 1, "no block looked at past the loaded area: " + walled.furthest + " blocks");
    }

    @Test
    void aPointNowhereIsNotBlocked() {
        BlockSight.Clip clip = BlockSight.of(new Walled(Blocks.STONE.defaultBlockState()), RENDER_DISTANCE);
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            for (Vec3 nowhere : List.of(new Vec3(0.5, 65.62, Double.POSITIVE_INFINITY), new Vec3(Double.NaN, 65.62, 4.5),
                    new Vec3(Double.NEGATIVE_INFINITY, Double.NaN, Double.POSITIVE_INFINITY))) {
                assertFalse(clip.blocked(CAMERA, nowhere), nowhere.toString());
            }
        });
    }

    @Test
    void aWallAtTheEdgeOfTheLoadedAreaIsJudgedAgainstTheSpeakersTruePlace() {
        // The ray stops 48 blocks out, a hair past the wall's near face: within the slack of where it stops, but the speaker
        // is far past it, so the wall hides it.
        Vec3 camera = new Vec3(0.5, 65.62, 48 - REACH + 0.03);
        Walled walled = new Walled(Blocks.STONE.defaultBlockState(), 48);
        BlockSight.Clip clip = BlockSight.of(walled, RENDER_DISTANCE);
        assertTrue(clip.blocked(camera, new Vec3(0.5, 65.62, 1e7)), "a speaker far behind the wall");
        assertFalse(clip.blocked(camera, new Vec3(0.5, 65.62, 48.02)), "a speaker resting on the wall's near face");
    }

    @Test
    void theLimitChangesNoResultWithinTheLoadedArea() {
        // Whatever the render distance, a ray within the loaded area finds what it always did.
        Vec3 onTheFace = new Vec3(0.5, 65.62, 2.02); // within the slack of the wall's near face
        Vec3 beforeTheWall = new Vec3(0.5, 65.62, 1.5);
        Vec3 farBehind = new Vec3(0.5, 65.62, REACH - 1); // 47 blocks south, just within the least render distance's reach
        for (int renderDistance : List.of(RENDER_DISTANCE, 12, 32)) {
            for (BlockState wall : List.of(Blocks.STONE.defaultBlockState(), Blocks.CHEST.defaultBlockState())) {
                BlockSight.Clip clip = BlockSight.of(new Walled(wall), renderDistance);
                String at = wall + " at render distance " + renderDistance;
                assertTrue(BlockSight.anyBlocked(CAMERA, points(), clip), "the speaker behind " + at);
                assertTrue(clip.blocked(CAMERA, farBehind), "a speaker far behind " + at);
                assertFalse(clip.blocked(CAMERA, onTheFace), "a speaker resting on " + at);
                assertFalse(clip.blocked(CAMERA, beforeTheWall), "a speaker before " + at);
            }
            for (BlockState wall : List.of(Blocks.BARRIER.defaultBlockState(), Blocks.AIR.defaultBlockState())) {
                BlockSight.Clip clip = BlockSight.of(new Walled(wall), renderDistance);
                assertFalse(BlockSight.anyBlocked(CAMERA, points(), clip), "behind " + wall + " at " + renderDistance);
                assertFalse(clip.blocked(CAMERA, farBehind), "far behind " + wall + " at " + renderDistance);
            }
            BlockSight.Clip far = BlockSight.of(new Walled(Blocks.STONE.defaultBlockState(), 40), renderDistance);
            assertTrue(far.blocked(CAMERA, new Vec3(0.5, 65.62, 45.5)), "behind a wall 40 blocks off at " + renderDistance);
            assertFalse(far.blocked(CAMERA, new Vec3(0.5, 65.62, 39.5)), "before it at " + renderDistance);
        }
    }

    @Test
    void aBlockDrawsNothingWithNoModelAndNoBlockEntity() {
        assertTrue(BlockSight.drawsNothing(Blocks.BARRIER.defaultBlockState()));
        assertTrue(BlockSight.drawsNothing(Blocks.LIGHT.defaultBlockState()));
        assertTrue(BlockSight.drawsNothing(Blocks.STRUCTURE_VOID.defaultBlockState()));
        assertFalse(BlockSight.drawsNothing(Blocks.STONE.defaultBlockState()), "a model");
        assertFalse(BlockSight.drawsNothing(Blocks.CHEST.defaultBlockState()), "a model and a block entity");
        assertFalse(BlockSight.drawsNothing(Blocks.MOVING_PISTON.defaultBlockState()),
                "no model, but a block entity draws the block it moves");
    }

    @Test
    void thePointsAreTheAnchorThenTheCorners() {
        List<Vec3> points = points();
        assertEquals(5, points.size());
        assertNear(ANCHOR, points.getFirst());
        List<Vec3> corners = points.subList(1, 5);
        for (Vec3 corner : List.of(BOTTOM_LEFT, BOTTOM_RIGHT, TOP_LEFT, TOP_RIGHT)) {
            assertTrue(corners.stream().anyMatch(point -> point.distanceTo(corner) < EPSILON), corner + " in " + corners);
        }
    }

    @Test
    void theCornersLieAtTheAnchorsDepth() {
        // Turned 45 degrees and looking 30 degrees down, the corners still lie in the plane across the view through the anchor.
        Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(45)).rotateX((float) Math.toRadians(30));
        Vector3f forward = turn.transform(new Vector3f(FORWARD));
        Vector3f left = turn.transform(new Vector3f(LEFT));
        Vector3f up = turn.transform(new Vector3f(UP));
        List<Vec3> points = new ArrayList<>();
        BlockSight.points(ANCHOR, X0, Y0, X1, Y1, left, up, points);
        double depth = depth(ANCHOR, forward);
        for (Vec3 point : points) {
            assertEquals(depth, depth(point, forward), 1e-6, point + " at the anchor's depth");
        }
    }

    @Test
    void aBlockMoreThanTheSlackNearerHidesThePoint() {
        Vec3 to = new Vec3(0.5, 65.62, 4.5); // 4 blocks off
        assertTrue(BlockSight.hides(CAMERA, to, new Vec3(0.5, 65.62, 2.0)), "a wall halfway");
        assertTrue(BlockSight.hides(CAMERA, to, new Vec3(0.5, 65.62, 4.5 - BlockSight.SLACK - 0.01)), "just past the slack");
    }

    @Test
    void aBlockWithinTheSlackOfThePointDoesNotHideIt() {
        Vec3 to = new Vec3(0.5, 65.62, 4.5);
        assertFalse(BlockSight.hides(CAMERA, to, new Vec3(0.5, 65.62, 4.5 - BlockSight.SLACK + 0.01)), "the face the point rests on");
        assertFalse(BlockSight.hides(CAMERA, to, to), "at the point itself");
    }

    @Test
    void theFirstCastSnaps() {
        BlockSight.Sight sight = new BlockSight.Sight();
        sight.ease(100, false);
        assertEquals(0f, sight.faint());
        sight.cast(true, 100);
        assertTrue(sight.blocked());
        assertEquals(1f, sight.faint(), "nothing to ease from yet: a speaker first seen behind a block is faint at once");
    }

    @Test
    void faintEasesTowardTheLastCastFromTheNextFrame() {
        BlockSight.Sight sight = new BlockSight.Sight();
        sight.ease(100, false);
        sight.cast(false, 100);
        sight.ease(101, false);
        sight.cast(true, 101);
        assertEquals(0f, sight.faint(), "a new target eases from the next frame on");
        sight.ease(102, false);
        assertEquals((1 - Occlusion.FADED) / Occlusion.EASE_TICKS, sight.faint(), 1e-6, "at the overlap fade's rate, a tick on");
        sight.ease(110, false);
        assertEquals(1f, sight.faint(), "all the way, and no further");
        sight.cast(false, 110);
        sight.ease(111, false);
        assertEquals(1f - (1 - Occlusion.FADED) / Occlusion.EASE_TICKS, sight.faint(), 1e-6, "and back as the block goes");
    }

    @Test
    void aHiddenPictureIsKeptOnlyUntilTheNextCast() {
        BlockSight.Sight sight = new BlockSight.Sight();
        Object stone = new Object();
        Object chest = new Object();
        assertFalse(sight.hides(stone), "nothing is hidden before the first cast");
        sight.cast(true, 100);
        sight.hide(stone);
        assertTrue(sight.hides(stone));
        assertFalse(sight.hides(chest), "a picture its ray found in plain view");
        assertFalse(sight.hides(new Object()), "told apart by identity");
        sight.cast(true, 101);
        assertFalse(sight.hides(stone), "each cast starts afresh");
        sight.hide(chest);
        sight.cast(false, 102);
        assertFalse(sight.hides(chest), "a speaker not blocked has no picture hidden");
    }

    @Test
    void aSpeakerWithManyPicturesCastsAtMost32Rays() {
        List<Object> pictures = new ArrayList<>();
        List<Vec3> middles = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            pictures.add(new Object());
            middles.add(new Vec3(-1 + i * 0.05, 66.3, 4.5));
        }
        Blocking clip = new Blocking(middles.toArray(Vec3[]::new));
        BlockSight.Sight sight = new BlockSight.Sight();
        sight.cast(true, 100);
        assertEquals(BlockSight.MAX_PICTURE_RAYS, sight.castPictures(CAMERA, pictures, middles, clip));
        assertEquals(32, clip.cast.size(), "a ray to each of the first 32, and none past them");
        for (int i = 0; i < 40; i++) {
            assertEquals(i < 32, sight.hides(pictures.get(i)), "picture " + i + ": hidden only if a ray was cast to it");
        }
    }

    @Test
    void aPictureIsPlacedAsACornerIs() {
        assertEquals(0, TOP_RIGHT.distanceTo(BlockSight.corner(ANCHOR, X1, Y1, LEFT, UP)), EPSILON);
        assertEquals(0, ANCHOR.distanceTo(BlockSight.corner(ANCHOR, 0, 0, LEFT, UP)), EPSILON);
    }

    @Test
    void reducedMotionSnaps() {
        BlockSight.Sight sight = new BlockSight.Sight();
        sight.ease(100, true);
        sight.cast(false, 100);
        sight.ease(100.5, true);
        sight.cast(true, 101);
        sight.ease(101.1, true);
        assertEquals(1f, sight.faint());
        sight.cast(false, 102);
        sight.ease(102.1, true);
        assertEquals(0f, sight.faint());
    }

    @Test
    void aForgottenSightHoldsNothingAndItsNextCastSnaps() {
        BlockSight.Sight sight = new BlockSight.Sight();
        Object stone = new Object();
        sight.ease(100, false);
        sight.cast(true, 100);
        sight.hide(stone);
        sight.forget();
        assertFalse(sight.blocked(), "while no faint pass can show, nothing is blocked");
        assertEquals(0f, sight.faint(), "nor faint");
        assertFalse(sight.hides(stone), "nor a picture hidden");
        assertTrue(sight.due(100), "and a cast is due again, on the same tick too");
        sight.ease(105, false);
        assertEquals(0f, sight.faint(), "it stays clear while forgotten");
        sight.cast(true, 105);
        assertEquals(1f, sight.faint(), "the first cast once the faint pass can show snaps, as the first one ever does");
    }

    @Test
    void castAtMostOnceATick() {
        BlockSight.Sight sight = new BlockSight.Sight();
        assertTrue(sight.due(100), "never cast yet");
        sight.ease(100, false);
        sight.cast(false, 100);
        assertFalse(sight.due(100), "the frames of the same tick reuse it");
        assertTrue(sight.due(101), "the next tick casts again");
    }

    @Test
    void heldWhileNotCast() {
        // A speaker out of view casts no rays: the last cast holds, and its faint eases on toward it, so it comes back into
        // view as faint as it would have been.
        BlockSight.Sight sight = new BlockSight.Sight();
        sight.ease(100, false);
        sight.cast(false, 100);
        sight.ease(101, false);
        sight.cast(true, 101);
        sight.ease(102, false);
        float faint = sight.faint();
        sight.ease(103, false);
        assertTrue(sight.blocked());
        assertTrue(sight.faint() > faint, "still easing toward the last cast: " + faint + " then " + sight.faint());
    }

    private static double depth(Vec3 point, Vector3fc forward) {
        Vec3 relative = point.subtract(CAMERA);
        return relative.x * forward.x() + relative.y * forward.y() + relative.z * forward.z();
    }

    private static void assertNear(Vec3 expected, Vec3 actual) {
        assertTrue(expected.distanceTo(actual) < EPSILON, actual + " is " + expected);
    }
}
