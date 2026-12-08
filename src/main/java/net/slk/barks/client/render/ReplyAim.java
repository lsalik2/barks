package net.slk.barks.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.ClientSpeaker;
import org.jspecify.annotations.Nullable;

/**
 * The reply under the crosshair, as the last frame drew it, which the attack key goes to ({@link ClientReplies#attack}).
 * Each frame, {@link BubbleRenderer#extract} hands it every reply drawn whose box, at rest, holds the crosshair, in the
 * perspective-divided camera space of the overlap test, where the crosshair is the point (0, 0). The reply of the nearest
 * speaker is the one aimed at.
 *
 * <p>A reply is within reach when the player could hit its speaker: an entity within the player's entity reach, a block or
 * the block a point is in within their block reach, as the server measures a pick, but with none of its slack. Both reaches
 * are the player's own, their {@code entity_interaction_range} and {@code block_interaction_range} attributes, which the
 * game mode and any attribute modifier change. The answer is worked out on the render thread and read on the client thread,
 * which in Minecraft are one.
 *
 * <p>The attack key goes along the line of sight vanilla's pick casts at the tick, from the camera entity's eyes along its
 * look, which finds the block or entity it would hit. Where that line meets the plane of the reply aimed at ({@link #depth}),
 * and whether the player sees the reply there ({@link #seen}), are read along the same line at the same tick, so the attack
 * key decides at one moment.
 *
 * <p>No reply is aimed at in the third-person front view, whose screen middle isn't the player's line of sight, nor by a
 * spectator, whose attack spectates what is under the crosshair.
 */
public final class ReplyAim {
    private static volatile @Nullable Aimed last;

    // This frame's best so far:
    private static ClientReplies.@Nullable ReplySet set;
    private static int index;
    private static double speakerDistance;
    private static Vec3 anchor = Vec3.ZERO;
    private static BubbleRenderer.@Nullable Kept kept;

    private ReplyAim() {}

    /**
     * The reply under the crosshair in a frame.
     *
     * @param setId       its set's id
     * @param index       its index in the set
     * @param mine        whether it is the player's to pick
     * @param withinReach whether the player could hit its speaker
     * @param anchor      its speaker's anchor, in the level: a point of the plane its replies are drawn in, which faces the
     *                    camera
     */
    public record Aimed(int setId, int index, boolean mine, boolean withinReach, Vec3 anchor) {}

    /**
     * Returns the reply under the crosshair in the last frame drawn.
     *
     * @return the reply, or null if the crosshair was on none
     */
    public static @Nullable Aimed last() {
        return last;
    }

    /**
     * Offers a reply whose box holds the crosshair this frame: it is aimed at unless one of a nearer speaker is.
     *
     * @param offered   its set
     * @param at        its index in the set
     * @param ofSpeaker its speaker's anchor's distance from the camera, in blocks
     * @param relative  its speaker's anchor, relative to the camera
     * @param drawn     what the renderer keeps of it this frame
     */
    static void offer(ClientReplies.ReplySet offered, int at, double ofSpeaker, Vec3 relative, BubbleRenderer.Kept drawn) {
        if (set != null && ofSpeaker >= speakerDistance) {
            return;
        }
        set = offered;
        index = at;
        speakerDistance = ofSpeaker;
        anchor = relative;
        kept = drawn;
    }

    /**
     * Settles this frame's aim, keeps it for the attack key, and starts the next frame afresh.
     *
     * @param minecraft the client
     * @param camera    the camera's place in the level this frame
     * @return what the renderer keeps of the reply to draw lit: the one aimed at, if it is the player's to pick, its set is
     *         open, and it is within reach; else null
     */
    static BubbleRenderer.@Nullable Kept settle(Minecraft minecraft, Vec3 camera) {
        ClientReplies.ReplySet aimedSet = set;
        BubbleRenderer.Kept aimedKept = kept;
        set = null;
        kept = null;
        if (aimedSet == null || aimedKept == null || !aims(minecraft)) {
            last = null;
            return null;
        }
        boolean mine = aimedSet.replies().get(index).mine();
        boolean withinReach = withinReach(minecraft, aimedSet.speaker());
        last = new Aimed(aimedSet.id(), index, mine, withinReach, camera.add(anchor));
        return mine && withinReach && aimedSet.state() == ClientReplies.State.OPEN ? aimedKept : null;
    }

    /**
     * Whether the player aims at replies: not as a spectator, and not in the third-person front view, which looks back at them,
     * so the screen's middle isn't their line of sight.
     */
    private static boolean aims(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        return player != null && !player.isSpectator() && !minecraft.options.getCameraType().isMirrored();
    }

    /**
     * Returns how far along the line of sight at this tick the plane of a reply aimed at is: the line vanilla's pick casts,
     * from the camera entity's eyes along its look. The replies face the camera, so the line meets their plane that far
     * along it. Called on the client thread.
     *
     * @param minecraft the client
     * @param aimed     the reply
     * @return the distance, in blocks; 0 with no camera entity
     */
    public static double depth(Minecraft minecraft, Aimed aimed) {
        Entity viewer = minecraft.getCameraEntity();
        return viewer == null ? 0 : aimed.anchor().subtract(viewer.getEyePosition(1f)).dot(viewer.getViewVector(1f));
    }

    /**
     * Returns how far a point, such as what vanilla's pick hit, is from where the line of sight starts at this tick: the
     * camera entity's eyes ({@link #depth}). Called on the client thread.
     *
     * @param minecraft the client
     * @param point     the point, in the level
     * @return the distance, in blocks; infinite with no camera entity
     */
    public static double distance(Minecraft minecraft, Vec3 point) {
        Entity viewer = minecraft.getCameraEntity();
        return viewer == null ? Double.POSITIVE_INFINITY : point.distanceTo(viewer.getEyePosition(1f));
    }

    /**
     * Returns whether the player sees a reply aimed at where the line of sight at this tick meets it ({@link #depth}).
     * Where the server allows see-through it always does, as a reply behind a block shows faint, or whole with the
     * player's "See through walls" on. Where it forbids see-through, nothing shows through blocks, and the reply is
     * seen unless a block, or lava or a mod's fluid in the lava tag, stands in front of it on that line: a ray of its
     * own, cast from the eyes to the reply's plane, finds it through blocks' visual shapes and lava, but not the lava
     * the eyes are in, as a bubble's rays do ({@link BlockSight#of}). So no entity or water hides a reply, nor a block
     * that draws nothing, as a barrier, nor one with no visual shape, as glass, a glass pane, a torch, grass, a
     * standing, wall or ceiling-hanging sign or a banner, though the bracket a wall-hanging sign hangs from, its visual
     * shape, does; and a block past the player's reach still does. The ray is cast at each call, and only where the
     * server forbids see-through, and walks no further than the chunks the client may hold. Called on the client
     * thread.
     *
     * @param minecraft the client
     * @param aimed     the reply
     * @return true if seen
     */
    public static boolean seen(Minecraft minecraft, Aimed aimed) {
        Entity viewer = minecraft.getCameraEntity();
        if (ClientRules.allowSeeThrough() || viewer == null || minecraft.level == null) {
            return true;
        }
        Vec3 eyes = viewer.getEyePosition(1f);
        Vec3 look = viewer.getViewVector(1f);
        double depth = depth(minecraft, aimed);
        if (!(depth > 0)) {
            return true;
        }
        BlockSight.Clip clip = BlockSight.of(minecraft.level, minecraft.options.getEffectiveRenderDistance());
        return !clip.blocked(eyes, eyes.add(look.scale(depth)));
    }

    /** Whether the player could hit a speaker, with no slack. */
    private static boolean withinReach(Minecraft minecraft, ClientSpeaker speaker) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return false;
        }
        return switch (speaker) {
            case ClientSpeaker.OfEntity(int id) -> {
                Entity entity = minecraft.level.getEntity(id);
                yield entity != null && player.isWithinEntityInteractionRange(entity, 0);
            }
            case ClientSpeaker.AtBlock(BlockPos pos) -> player.isWithinBlockInteractionRange(pos, 0);
            case ClientSpeaker.AtPoint(Vec3 point) -> player.isWithinBlockInteractionRange(BlockPos.containing(point), 0);
            case ClientSpeaker.OnScreen _ -> false;
        };
    }
}
