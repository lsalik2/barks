package net.slk.barks.client.render;

/**
 * Where bubbles go and how far they show: the distance fade at the edge of the range, the player's far fade over it, the
 * near fade and the stack above a speaker.
 */
public final class Placement {
    /** The share of the range a bubble shows fully over; it fades out over the rest. */
    private static final double FULL_SHARE = 0.8;
    /**
     * How near the camera the middle of a line's bubble over a speaker comes while it still shows fully, in blocks
     * ({@link #nearAlpha}). Nearer, it fades out. It is the same at any bubble size.
     */
    public static final double LINE_NEAR_FULL = 2.0;
    /** How near the camera the middle of a line's bubble comes once it has faded out, in blocks ({@link #nearAlpha}). */
    public static final double LINE_NEAR_GONE = 1.0;
    /**
     * How near the camera the middle of a reply's box comes while it still shows fully, in blocks ({@link #nearAlpha}):
     * nearer than a line's, so a reply within the player's reach can still be aimed at.
     */
    public static final double REPLY_NEAR_FULL = 1.25;
    /** How near the camera the middle of a reply's box comes once it has faded out, in blocks ({@link #nearAlpha}). */
    public static final double REPLY_NEAR_GONE = 0.75;
    /**
     * The least a reply aimed at in the last frame may be left of its opacity by the near fade and still be aimed at
     * ({@link #aimable}): a fifth, which it comes to about 0.89 blocks from the camera. Nearer, it shows too little of
     * itself to take the attack key, which goes on as usual.
     */
    public static final float REPLY_AIM_DOWN = 0.2f;
    /**
     * How much of its opacity a reply not aimable in the last frame must be left by the near fade to be aimed at again
     * ({@link #aimable}): more than {@link #REPLY_AIM_DOWN}, which it comes to about 0.93 blocks from the camera, so a
     * camera bobbing about the floor as the player walks can't make the aim, its gold band and the block's outline blink.
     */
    public static final float REPLY_AIM_UP = 0.3f;
    /**
     * The least a bubble or reply that fades a farther speaker's bubble it overlaps on screen ({@link Occlusion}) may be
     * left of its opacity by the near fade and go on fading it ({@link #nearOccludes}). Fainter than that, it covers most of
     * the view, as near the camera as it is, but shows little of itself, so it fades nothing behind it.
     */
    public static final float NEAR_OCCLUDES_DOWN = 0.45f;
    /**
     * How much of its opacity a bubble or reply that fades nothing behind it must be left by the near fade to fade a farther
     * speaker's bubble again ({@link #nearOccludes}): more than {@link #NEAR_OCCLUDES_DOWN}, so a camera bobbing about one
     * of them can't make the bubble behind pulse.
     */
    public static final float NEAR_OCCLUDES_UP = 0.55f;

    private Placement() {}

    /**
     * Returns a bubble's opacity for its distance from the camera: 1 up to 80% of the range, falling linearly to 0 at the
     * range, and 0 beyond it.
     *
     * @param distance the distance from the camera, in blocks
     * @param range    the range the bubble shows at, in blocks
     * @return the opacity, from 0 to 1
     */
    public static float distanceAlpha(double distance, double range) {
        if (!(range > 0) || distance >= range) {
            return 0f;
        }
        double fadeStart = range * FULL_SHARE;
        if (distance <= fadeStart) {
            return 1f;
        }
        return (float) ((range - distance) / (range - fadeStart));
    }

    /**
     * Returns a bubble's opacity for how far it is, the player's distance fade: 1 up to {@code start}, falling to
     * {@code farOpacity} at the range by a smoothstep, which leaves either end gently, and {@code farOpacity} beyond it; 1
     * at any distance when it would start at or past the range, as a whisper's 8 blocks are from the default start. It
     * multiplies {@link #distanceAlpha}, so a bubble still fades out over the last 20% of its range, from where this has
     * left it.
     *
     * @param distance   the distance from the camera, in blocks
     * @param range      the range the bubble shows at, in blocks, which {@link #distanceAlpha} fades it out by
     * @param start      the distance it starts to fade at, in blocks
     * @param farOpacity the opacity it has faded to at the range, from 0 to 1
     * @return the opacity, from {@code farOpacity} to 1
     */
    public static float farAlpha(double distance, double range, double start, double farOpacity) {
        if (!(start < range) || distance <= start) {
            return 1f;
        }
        if (distance >= range) {
            return (float) farOpacity;
        }
        double t = (distance - start) / (range - start);
        return (float) (1 - (1 - farOpacity) * t * t * (3 - 2 * t));
    }

    /**
     * Returns a bubble's opacity for how near the camera its middle is: 1 at {@code full} and farther, 0 at {@code gone}
     * and nearer, and between them a smoothstep, which leaves either end gently.
     *
     * @param distance the distance from the camera to the bubble's middle, in blocks
     * @param full     the distance it shows fully at, and farther, in blocks
     * @param gone     the distance it has faded out at, and nearer, in blocks: less than {@code full}
     * @return the opacity, from 0 to 1
     */
    public static float nearAlpha(double distance, double full, double gone) {
        if (distance >= full) {
            return 1f;
        }
        if (distance <= gone) {
            return 0f;
        }
        double t = (distance - gone) / (full - gone);
        return (float) (t * t * (3 - 2 * t));
    }

    /**
     * Returns a reply's near fade: with the player's Fade Up Close on, its own ({@link #nearAlpha}), from
     * {@link #REPLY_NEAR_FULL} to {@link #REPLY_NEAR_GONE}; with it off, 1 however close, so the reply stays whole and, its
     * aim floor never reached, aimable ({@link #aimable}). A line's bubble fades up close either way.
     *
     * @param distance    the distance from the camera to the middle of the reply's box, in blocks
     * @param fadeUpClose the player's Fade Up Close
     * @return the near fade, from 0 to 1
     */
    public static float replyNear(double distance, boolean fadeUpClose) {
        return fadeUpClose ? nearAlpha(distance, REPLY_NEAR_FULL, REPLY_NEAR_GONE) : 1f;
    }

    /**
     * Returns whether a reply left this much of its opacity by the near fade may be aimed at, given whether it could last
     * frame: one that could goes on while it is left at least {@link #REPLY_AIM_DOWN}, and one that couldn't again once it
     * is left at least {@link #REPLY_AIM_UP}. A reply fainter than that, close to the camera, is still drawn while it
     * shows, but isn't aimed at, so the attack key goes on as usual. Each reply keeps what it could from frame to frame, so
     * the view bobbing as the player walks can't make the aim blink.
     *
     * @param near its near fade ({@link #nearAlpha}), from 0 to 1
     * @param was  whether it could be aimed at last frame; true for one new this frame
     * @return true if it may be aimed at this frame
     */
    public static boolean aimable(float near, boolean was) {
        return was ? near >= REPLY_AIM_DOWN : near >= REPLY_AIM_UP;
    }

    /**
     * Returns whether a bubble or reply left this much of its opacity by the near fade fades a farther speaker's bubble that
     * it overlaps on screen, given whether it did last frame: one that did goes on while it is left at least
     * {@link #NEAR_OCCLUDES_DOWN}, and one that didn't starts again once it is left more than {@link #NEAR_OCCLUDES_UP}.
     * Each bubble and reply keeps what it did from frame to frame, so the view bobbing as the player walks, its nearness
     * going back and forth about half, can't make the bubble behind it pulse.
     *
     * @param near its near fade ({@link #nearAlpha}), from 0 to 1
     * @param did  whether it faded farther bubbles last frame; true for one new this frame
     * @return true if it fades them this frame
     */
    public static boolean nearOccludes(float near, boolean did) {
        return did ? near >= NEAR_OCCLUDES_DOWN : near > NEAR_OCCLUDES_UP;
    }

    /**
     * Returns where a row of text starts: at the text block's left edge, or centred in it on the pixel grid (half a pixel
     * of slack goes to the left).
     *
     * @param textX     x of the text block's left edge
     * @param textWidth width of the text block: its widest row
     * @param rowWidth  width of the row
     * @param centred   whether the style centres its rows
     * @return x of the row's left edge
     */
    public static int rowX(int textX, int textWidth, int rowWidth, boolean centred) {
        return centred ? textX + (textWidth - rowWidth) / 2 : textX;
    }

    /**
     * Stacks bubbles bottom-up: the newest sits at 0, and each older one sits above the one before it, the pair's gap apart.
     *
     * @param heights the bubbles' heights, newest first
     * @param gaps    the space between bubble {@code i} and bubble {@code i + 1} above it, for each pair: one fewer than
     *                there are heights, or none for none
     * @return each bubble's offset up from the bottom, in the order of {@code heights}
     */
    public static int[] stackOffsets(int[] heights, int[] gaps) {
        int[] offsets = new int[heights.length];
        for (int i = 1; i < heights.length; i++) {
            offsets[i] = offsets[i - 1] + heights[i - 1] + gaps[i - 1];
        }
        return offsets;
    }
}
