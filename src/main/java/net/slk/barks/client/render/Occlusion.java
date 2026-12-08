package net.slk.barks.client.render;

import java.util.Arrays;

/**
 * Where bubbles of different speakers overlap on screen, the nearest speaker's stays in front and the others give way
 * ("nearest in front"): a bubble that overlaps a bubble of a nearer speaker fades to {@link #FADED}, and is pushed back in
 * depth behind it. A speaker's own bubbles never count against each other, and a bubble added as one that doesn't occlude,
 * as one faded out close to the camera, fades and pushes back no other.
 *
 * <p>Each frame, add the speakers and their bubbles, {@link #solve}, then read each bubble's {@link #target} and
 * {@link #push}. The arrays are kept and grown, so a frame allocates nothing once they are big enough. The rectangles are
 * in perspective-divided camera space (x and y over the depth): bubbles face the camera, so two overlap on screen exactly
 * when these do, whatever the field of view.
 *
 * <p>Speakers that were in the last {@link #solve} keep their order unless a speaker behind is nearer than the one
 * ahead by more than {@link #RANK_HYSTERESIS}, so two at near-equal distances don't swap every frame. The other speakers
 * rank by distance, the lower id first at a tie.
 */
public final class Occlusion {
    /** The opacity factor of a bubble that a nearer speaker's bubble overlaps. */
    public static final float FADED = 0.25f;
    /**
     * How far behind the nearer bubble an overlapped bubble is pushed, in blocks: well beyond the text's lift off its box, and
     * the depth buffer's precision at bubble ranges.
     */
    public static final double DEPTH_GAP = 0.02;
    /**
     * The least alpha, out of 255, that the world text shader draws: it discards fragments under 0.1. A fill or glyph that
     * shows is never faded below it, so it fades rather than vanishes.
     */
    public static final int MIN_VISIBLE_ALPHA = 26;
    /** How long a bubble takes to fade all the way to {@link #FADED}, or back, in ticks. */
    public static final float EASE_TICKS = 4f;
    /**
     * How much nearer a speaker must be than the one in front of it, in blocks, to take its place. Under this, the speaker
     * that was in front stays there.
     */
    public static final double RANK_HYSTERESIS = 0.1;

    private int speakerCount;
    private int[] speakerIds = new int[16];
    private double[] distances = new double[16];
    private double[] depths = new double[16];
    private int[] order = new int[16];
    private int[] ranks = new int[16];
    private int lastCount;
    private int[] lastIds = new int[16]; // the speaker ids of the last solve, in rank order

    private int bubbleCount;
    private int[] speakerOf = new int[64];
    private float[] minX = new float[64];
    private float[] minY = new float[64];
    private float[] maxX = new float[64];
    private float[] maxY = new float[64];
    private float[] margins = new float[64];
    private boolean[] wasFaded = new boolean[64];
    private boolean[] occludes = new boolean[64];
    private float[] targets = new float[64];
    private double[] pushes = new double[64];

    /** Forgets the last frame's speakers and bubbles, keeping the arrays. */
    public void clear() {
        speakerCount = 0;
        bubbleCount = 0;
    }

    /**
     * Adds a speaker.
     *
     * @param id       the speaker's id, unique within a frame and the same from frame to frame (an entity's id, or for a
     *                 speaker that isn't an entity one made from its place), which breaks ties: at equal distances the lower
     *                 id counts as nearer, unless both speakers were in the last {@link #solve}: then their last order stands
     * @param distance the distance from the camera to the speaker's anchor, in blocks; the nearer speaker stays in front
     * @param depth    the anchor's depth along the camera's view, in blocks, above 0: every bubble of the speaker lies in
     *                 the plane across the view at this depth
     * @return the speaker's index, for {@link #addBubble} and {@link #rank}
     */
    public int addSpeaker(int id, double distance, double depth) {
        if (speakerCount == speakerIds.length) {
            int size = speakerCount * 2;
            speakerIds = Arrays.copyOf(speakerIds, size);
            distances = Arrays.copyOf(distances, size);
            depths = Arrays.copyOf(depths, size);
            order = Arrays.copyOf(order, size);
            ranks = Arrays.copyOf(ranks, size);
            lastIds = Arrays.copyOf(lastIds, size);
        }
        speakerIds[speakerCount] = id;
        distances[speakerCount] = distance;
        depths[speakerCount] = depth;
        return speakerCount++;
    }

    /**
     * Adds a bubble: its whole box, tail included, in perspective-divided camera space.
     *
     * @param speaker  the speaker's index from {@link #addSpeaker}
     * @param minX     left edge
     * @param minY     bottom edge
     * @param maxX     right edge
     * @param maxY     top edge
     * @param margin   the gap that ends a fade, in the same units: one font pixel at the bubble's scale
     * @param wasFaded whether the bubble's target was {@link #FADED} last frame; it then stays faded until it is clear of the
     *                 nearer bubbles by its margin, so a bubble at the edge does not flicker
     * @return the bubble's index, for {@link #target} and {@link #push}
     */
    public int addBubble(int speaker, float minX, float minY, float maxX, float maxY, float margin, boolean wasFaded) {
        return addBubble(speaker, minX, minY, maxX, maxY, margin, wasFaded, true);
    }

    /**
     * Adds a bubble, as {@link #addBubble(int, float, float, float, float, float, boolean)} does, that fades and pushes back
     * the farther speakers' bubbles it overlaps only if it {@code occludes}. Either way it is faded and pushed back itself
     * where it overlaps a bubble of a nearer speaker that occludes.
     *
     * @param speaker  the speaker's index from {@link #addSpeaker}
     * @param minX     left edge
     * @param minY     bottom edge
     * @param maxX     right edge
     * @param maxY     top edge
     * @param margin   the gap that ends a fade, in the same units: one font pixel at the bubble's scale
     * @param wasFaded whether the bubble's target was {@link #FADED} last frame, as the other {@code addBubble} has it
     * @param occludes whether it fades and pushes back the bubbles of farther speakers that it overlaps
     * @return the bubble's index, for {@link #target} and {@link #push}
     */
    public int addBubble(int speaker, float minX, float minY, float maxX, float maxY, float margin, boolean wasFaded,
                         boolean occludes) {
        if (bubbleCount == speakerOf.length) {
            int size = bubbleCount * 2;
            speakerOf = Arrays.copyOf(speakerOf, size);
            this.minX = Arrays.copyOf(this.minX, size);
            this.minY = Arrays.copyOf(this.minY, size);
            this.maxX = Arrays.copyOf(this.maxX, size);
            this.maxY = Arrays.copyOf(this.maxY, size);
            margins = Arrays.copyOf(margins, size);
            this.wasFaded = Arrays.copyOf(this.wasFaded, size);
            this.occludes = Arrays.copyOf(this.occludes, size);
            targets = Arrays.copyOf(targets, size);
            pushes = Arrays.copyOf(pushes, size);
        }
        speakerOf[bubbleCount] = speaker;
        this.minX[bubbleCount] = minX;
        this.minY[bubbleCount] = minY;
        this.maxX[bubbleCount] = maxX;
        this.maxY[bubbleCount] = maxY;
        margins[bubbleCount] = margin;
        this.wasFaded[bubbleCount] = wasFaded;
        this.occludes[bubbleCount] = occludes;
        return bubbleCount++;
    }

    /**
     * Works out every bubble's target and push: ranks the speakers (the one in front first, which is the nearest unless hysteresis keeps another ahead), fades each bubble that overlaps a bubble
     * of a nearer speaker that occludes, and pushes it back behind that bubble. O(n²) in the bubbles, which is fine at real
     * counts.
     *
     * <p>The ranking starts from the last solve's order, with the new speakers after it, nearest first. One insertion pass
     * then moves each speaker ahead of the one right before it while it {@linkplain #overtakes overtakes} it. Afterwards no
     * speaker overtakes the one ahead, so the same distances give the same order again and it can't flicker.
     */
    public void solve() {
        int kept = 0;
        for (int k = 0; k < lastCount; k++) {
            int s = indexOf(lastIds[k]);
            if (s >= 0) {
                order[kept++] = s;
            }
        }
        int count = kept;
        for (int s = 0; s < speakerCount; s++) {
            if (!wasInLastSolve(s)) {
                order[count++] = s;
            }
        }
        for (int i = kept + 1; i < count; i++) { // the new speakers, nearest first
            int s = order[i];
            int j = i - 1;
            while (j >= kept && nearer(s, order[j])) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = s;
        }
        for (int i = 1; i < count; i++) { // the sticky pass: insertion sort, few speakers, and no allocation
            int s = order[i];
            int j = i - 1;
            while (j >= 0 && overtakes(s, order[j])) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = s;
        }
        for (int r = 0; r < count; r++) {
            ranks[order[r]] = r;
            lastIds[r] = speakerIds[order[r]];
        }
        lastCount = count;
        for (int i = 0; i < bubbleCount; i++) {
            targets[i] = 1f;
            int rank = ranks[speakerOf[i]];
            float margin = wasFaded[i] ? margins[i] : 0f;
            for (int j = 0; j < bubbleCount; j++) {
                if (occludes[j] && ranks[speakerOf[j]] < rank && overlaps(i, j, margin)) {
                    targets[i] = FADED;
                    break;
                }
            }
        }
        // Pushes go nearest speaker first, so a bubble is pushed behind the nearer bubbles where they already stand.
        for (int r = 0; r < speakerCount; r++) {
            int s = order[r];
            for (int i = 0; i < bubbleCount; i++) {
                if (speakerOf[i] != s) {
                    continue;
                }
                double push = 1;
                for (int j = 0; j < bubbleCount; j++) {
                    int other = speakerOf[j];
                    if (occludes[j] && ranks[other] < r && overlaps(i, j, 0f)) {
                        // Behind in depth, for the depth test; and farther, for the see-through pass, sorted by distance.
                        push = Math.max(push, (pushes[j] * depths[other] + DEPTH_GAP) / depths[s]);
                        push = Math.max(push, (pushes[j] * distances[other] + DEPTH_GAP) / distances[s]);
                    }
                }
                pushes[i] = push;
            }
        }
    }

    /**
     * Returns a bubble's target opacity factor.
     *
     * @param bubble the bubble's index
     * @return {@link #FADED} if it overlaps a bubble of a nearer speaker, else 1
     */
    public float target(int bubble) {
        return targets[bubble];
    }

    /**
     * Returns how far a bubble is pushed back: a factor on its position and size relative to the camera, which leaves its
     * projection on screen the same but puts it behind the nearer speakers' bubbles it overlaps, in depth and in distance.
     *
     * <p>Known limitation (shipped as is, 2026-10-26): anything between the bubble's real depth and its pushed depth now
     * hides it, such as a wall just behind its speaker seen at an angle. The push isn't eased, so there the faded bubble can
     * pop out of view as the overlap starts. Drawing faded bubbles depth-tested without depth writes would need no push.
     *
     * @param bubble the bubble's index
     * @return 1 for a bubble left where it is, more for one pushed back
     */
    public float push(int bubble) {
        return (float) pushes[bubble];
    }

    /**
     * Returns a speaker's rank: the order in which speakers stay in front.
     *
     * @param speaker the speaker's index
     * @return 0 for the speaker in front and higher for those behind it. The front speaker is not always the nearest: a
     *         speaker from the last solve keeps its place until another from it is nearer by more than
     *         {@link #RANK_HYSTERESIS}, and with several speakers close together the lag can add up to more than that
     */
    public int rank(int speaker) {
        return ranks[speaker];
    }

    /**
     * Fades an alpha by an opacity factor, but never one that shows below {@link #MIN_VISIBLE_ALPHA}, so a faded box stays
     * faintly there instead of vanishing under the shader's cutoff.
     *
     * @param alpha     the alpha, 0 to 255
     * @param occlusion the opacity factor, from {@link #FADED} to 1
     * @return the faded alpha, 0 to 255
     */
    public static int fadedAlpha(int alpha, float occlusion) {
        if (occlusion >= 1f) {
            return alpha;
        }
        int faded = Math.round(alpha * occlusion);
        return alpha < MIN_VISIBLE_ALPHA ? faded : Math.max(MIN_VISIBLE_ALPHA, faded);
    }

    /**
     * Eases an occlusion factor towards its target at a fixed rate, the whole way from 1 to {@link #FADED} in
     * {@link #EASE_TICKS}, by the time passed: so not by the frame rate. It stops exactly at the target. The first time
     * (no last time yet), and with reduced motion, it snaps.
     *
     * @param current       the factor now
     * @param target        the factor to move towards
     * @param lastTime      when the factor was last eased, in ticks with the partial tick; NaN the first time
     * @param time          the time now, in the same ticks
     * @param reducedMotion whether the player turned motion off
     * @return the new factor
     */
    public static float ease(float current, float target, double lastTime, double time, boolean reducedMotion) {
        if (reducedMotion || Double.isNaN(lastTime)) {
            return target;
        }
        float step = (float) (Math.max(0, time - lastTime) * (1f - FADED) / EASE_TICKS);
        return current < target ? Math.min(target, current + step) : Math.max(target, current - step);
    }

    /** Whether speaker a counts as nearer than speaker b: by distance, then by the lower id. */
    private boolean nearer(int a, int b) {
        int byDistance = Double.compare(distances[a], distances[b]);
        return byDistance != 0 ? byDistance < 0 : speakerIds[a] < speakerIds[b];
    }

    /**
     * Whether speaker s moves ahead of speaker p, which is right before it. Two speakers from the last solve keep their order
     * unless s is nearer by more than {@link #RANK_HYSTERESIS}; otherwise s must be nearer.
     */
    private boolean overtakes(int s, int p) {
        if (wasInLastSolve(s) && wasInLastSolve(p)) {
            return distances[s] < distances[p] - RANK_HYSTERESIS;
        }
        return nearer(s, p);
    }

    /** The index of the speaker with this id, or -1. A linear scan, which is fine for a few speakers. */
    private int indexOf(int id) {
        for (int s = 0; s < speakerCount; s++) {
            if (speakerIds[s] == id) {
                return s;
            }
        }
        return -1;
    }

    /** Whether the speaker was in the last solve. A linear scan, which is fine for a few speakers. */
    private boolean wasInLastSolve(int speaker) {
        for (int k = 0; k < lastCount; k++) {
            if (lastIds[k] == speakerIds[speaker]) {
                return true;
            }
        }
        return false;
    }

    /** Whether bubble i, grown by the margin on every side, overlaps bubble j. Edges that only touch do not. */
    private boolean overlaps(int i, int j, float margin) {
        return minX[i] - margin < maxX[j] && minX[j] < maxX[i] + margin
                && minY[i] - margin < maxY[j] && minY[j] < maxY[i] + margin;
    }
}
