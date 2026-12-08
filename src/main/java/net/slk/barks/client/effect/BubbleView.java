package net.slk.barks.client.effect;

import java.util.Objects;
import net.slk.barks.api.client.BarkBubble;
import net.slk.barks.api.client.BarkEffectSettings;
import net.slk.barks.client.motion.BubbleTransform;

/**
 * The one {@link BarkBubble} a line's motion hands every bubble effect: a flyweight, moved from frame to frame and from use
 * to use, so calling a mod's code allocates nothing. Its setters write the bubble's {@link BubbleTransform}, refusing what
 * can't be drawn. It counts the words and letters typed so far only when an effect first asks, once a frame.
 */
public final class BubbleView implements BarkBubble {
    /** The most a box may open, as a share of its size: room for an overshoot, as Barks's unroll and unfold have. */
    private static final float MAX_OPEN = 2f;

    private final float[] wordStarts;
    private final float[] letterStarts;
    private float sinceShown;
    private float lineTicks;
    private float leaving;
    private int seed;
    private boolean reducedMotion;
    /** The most words and letters that may count this frame: those of the glyphs it shows at most. */
    private int wordLimit;
    private int letterLimit;
    /** How many have typed by the line's clock, or -1 until an effect first asks this frame. */
    private int words = -1;
    private int letters = -1;
    private BubbleTransform transform = new BubbleTransform();
    private BarkEffectSettings settings = name -> {
        throw new IllegalStateException("No effect is using this view");
    };
    private float ticks;
    private float progress;

    /**
     * Makes the view of a line's bubble.
     *
     * @param wordStarts   when each word of the line starts, in ticks on the line's clock, never decreasing
     * @param letterStarts when each letter of the line types, in ticks on the line's clock, never decreasing
     */
    public BubbleView(float[] wordStarts, float[] letterStarts) {
        this.wordStarts = wordStarts;
        this.letterStarts = letterStarts;
    }

    /**
     * Starts a frame: the inputs every effect shares.
     *
     * @param transform     the bubble's transform, which the setters write
     * @param sinceShown    ticks since the bubble showed
     * @param lineTicks     the line's clock, in ticks since the bubble showed
     * @param wordLimit     how many of the line's words may count as typed, at most
     * @param letterLimit   how many of its letters may count as typed, at most
     * @param leaving       how far the bubble has left, 0 to 1
     * @param seed          the bubble's random seed
     * @param reducedMotion whether motion is reduced
     */
    public void frame(BubbleTransform transform, float sinceShown, float lineTicks, int wordLimit, int letterLimit,
            float leaving, int seed, boolean reducedMotion) {
        this.transform = transform;
        this.sinceShown = sinceShown;
        this.lineTicks = lineTicks;
        this.wordLimit = wordLimit;
        this.letterLimit = letterLimit;
        this.leaving = leaving;
        this.seed = seed;
        this.reducedMotion = reducedMotion;
        this.words = -1;
        this.letters = -1;
    }

    /**
     * Moves the view to the use of an effect about to be called.
     *
     * @param settings  the use's settings
     * @param progress  how far along an arrival or a leaving is, 0 to 1, or 0 for any other kind
     * @param lineClock whether the effect's time is the line's clock, as a typing reaction's is, rather than the time
     *                  since the bubble showed
     */
    public void use(Settings settings, float progress, boolean lineClock) {
        this.settings = settings;
        this.progress = progress;
        this.ticks = lineClock ? lineTicks : sinceShown;
    }

    @Override
    public float ticks() {
        return ticks;
    }

    @Override
    public float progress() {
        return progress;
    }

    @Override
    public float leaving() {
        return leaving;
    }

    @Override
    public int seed() {
        return seed;
    }

    @Override
    public boolean reducedMotion() {
        return reducedMotion;
    }

    @Override
    public BarkEffectSettings settings() {
        return settings;
    }

    @Override
    public int words() {
        if (words < 0) {
            words = typed(wordStarts, wordLimit);
        }
        return words;
    }

    @Override
    public float wordStart(int i) {
        return wordStarts[Objects.checkIndex(i, words())];
    }

    @Override
    public int letters() {
        if (letters < 0) {
            letters = typed(letterStarts, letterLimit);
        }
        return letters;
    }

    @Override
    public float letterStart(int i) {
        return letterStarts[Objects.checkIndex(i, letters())];
    }

    /** How many of the first {@code limit} starts have come by the line's clock; they never decrease. */
    private int typed(float[] starts, int limit) {
        int count = 0;
        while (count < limit && starts[count] <= lineTicks) {
            count++;
        }
        return count;
    }

    @Override
    public float alpha() {
        return transform.alpha;
    }

    @Override
    public void alpha(float alpha) {
        transform.alpha = Math.clamp(finite("alpha", alpha), 0f, 1f);
    }

    @Override
    public float scaleX() {
        return transform.scaleX;
    }

    @Override
    public void scaleX(float scale) {
        transform.scaleX = notNegative("scaleX", scale);
    }

    @Override
    public float scaleY() {
        return transform.scaleY;
    }

    @Override
    public void scaleY(float scale) {
        transform.scaleY = notNegative("scaleY", scale);
    }

    @Override
    public float offsetX() {
        return transform.dx;
    }

    @Override
    public void offsetX(float px) {
        transform.dx = finite("offsetX", px);
    }

    @Override
    public float offsetY() {
        return transform.dy;
    }

    @Override
    public void offsetY(float px) {
        transform.dy = finite("offsetY", px);
    }

    @Override
    public float openWidth() {
        return transform.widthOpen;
    }

    @Override
    public void openWidth(float open) {
        transform.widthOpen = Math.clamp(finite("openWidth", open), 0f, MAX_OPEN);
    }

    @Override
    public float openHeight() {
        return transform.heightOpen;
    }

    @Override
    public void openHeight(float open) {
        transform.heightOpen = Math.clamp(finite("openHeight", open), 0f, MAX_OPEN);
    }

    @Override
    public float tailReveal() {
        return transform.tailReveal;
    }

    @Override
    public void tailReveal(float reveal) {
        transform.tailReveal = Math.clamp(finite("tailReveal", reveal), 0f, 1f);
    }

    @Override
    public boolean bodyHidden() {
        return transform.bodyHidden;
    }

    @Override
    public void bodyHidden(boolean hidden) {
        transform.bodyHidden = hidden;
    }

    /** Refuses a value that isn't finite. */
    private static float finite(String what, float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("A bubble's " + what + " must be finite, got " + value);
        }
        return value;
    }

    /** Refuses a value that is negative or isn't finite. */
    private static float notNegative(String what, float value) {
        if (finite(what, value) < 0) {
            throw new IllegalArgumentException("A bubble's " + what + " can't be negative, got " + value);
        }
        return value;
    }
}
