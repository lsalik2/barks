package net.slk.barks.client.effect;

import net.slk.barks.api.client.BarkEffectSettings;
import net.slk.barks.api.client.BarkLetter;
import net.slk.barks.client.motion.GlyphPose;

/**
 * The one {@link BarkLetter} a line's motion hands every letter effect: a flyweight, moved from letter to letter and from
 * use to use, so calling a mod's code allocates nothing. Its setters write the letter's {@link GlyphPose}, refusing what
 * can't be drawn, and throw while the effect draws its extras.
 */
public final class LetterView implements BarkLetter {
    private final int count;
    private float ticks;
    private float leaving;
    private int seed;
    private boolean reducedMotion;
    private int index;
    private int codePoint;
    private float sinceTyped;
    private float sinceEmphasisTyped;
    private GlyphPose pose = new GlyphPose();
    private BarkEffectSettings settings = name -> {
        throw new IllegalStateException("No effect is using this view");
    };
    private float jolt;
    private boolean drawingExtras;

    /**
     * Makes the view of a line's letters.
     *
     * @param count how many glyphs the line has
     */
    public LetterView(int count) {
        this.count = count;
    }

    /**
     * Starts a frame: the inputs every letter shares, and no jolt yet.
     *
     * @param ticks         the line's clock, in ticks since the bubble showed
     * @param leaving       how far the bubble has left, 0 to 1
     * @param seed          the bubble's random seed
     * @param reducedMotion whether motion is reduced
     */
    public void frame(float ticks, float leaving, int seed, boolean reducedMotion) {
        this.ticks = ticks;
        this.leaving = leaving;
        this.seed = seed;
        this.reducedMotion = reducedMotion;
        this.jolt = 0;
        this.drawingExtras = false;
    }

    /**
     * Moves the view to a letter.
     *
     * @param index              the letter's index in the line
     * @param codePoint          its code point
     * @param sinceTyped         ticks since it typed
     * @param sinceEmphasisTyped ticks since its emphasised run finished typing, or {@code sinceTyped} outside one
     * @param pose               its pose, which the setters write
     */
    public void letter(int index, int codePoint, float sinceTyped, float sinceEmphasisTyped, GlyphPose pose) {
        this.index = index;
        this.codePoint = codePoint;
        this.sinceTyped = sinceTyped;
        this.sinceEmphasisTyped = sinceEmphasisTyped;
        this.pose = pose;
    }

    /**
     * Moves the view to the use of an effect about to be called.
     *
     * @param settings the use's settings
     */
    public void use(Settings settings) {
        this.settings = settings;
    }

    /**
     * Starts or ends the extras phase, in which every setter throws {@link IllegalStateException}.
     *
     * @param drawing true while an effect draws its extras
     */
    public void drawingExtras(boolean drawing) {
        this.drawingExtras = drawing;
    }

    /**
     * Gives the largest jolt asked for this frame.
     *
     * @return the jolt in pixels, 0 if none
     */
    public float jolt() {
        return jolt;
    }

    @Override
    public int index() {
        return index;
    }

    @Override
    public int count() {
        return count;
    }

    @Override
    public int codePoint() {
        return codePoint;
    }

    @Override
    public float ticks() {
        return ticks;
    }

    @Override
    public float sinceTyped() {
        return sinceTyped;
    }

    @Override
    public float sinceEmphasisTyped() {
        return sinceEmphasisTyped;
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
    public float offsetX() {
        return pose.dx;
    }

    @Override
    public void offsetX(float px) {
        pose.dx = finite("offsetX", px);
    }

    @Override
    public float offsetY() {
        return pose.dy;
    }

    @Override
    public void offsetY(float px) {
        pose.dy = finite("offsetY", px);
    }

    @Override
    public float scale() {
        return pose.scale;
    }

    @Override
    public void scale(float scale) {
        pose.scale = notNegative("scale", scale);
    }

    @Override
    public float alpha() {
        return pose.alpha;
    }

    @Override
    public void alpha(float alpha) {
        pose.alpha = Math.clamp(finite("alpha", alpha), 0f, 1f);
    }

    @Override
    public float roomX() {
        return pose.layoutX;
    }

    @Override
    public void roomX(float room) {
        pose.layoutX = Math.min(notNegative("roomX", room), GlyphPose.MAX_ROOM);
    }

    @Override
    public float roomY() {
        return pose.layoutY;
    }

    @Override
    public void roomY(float room) {
        pose.layoutY = Math.min(notNegative("roomY", room), GlyphPose.MAX_ROOM);
    }

    @Override
    public void color(int rgb) {
        writable();
        pose.recolored = true;
        pose.rgb = rgb & 0xFFFFFF;
    }

    @Override
    public void glyph(int codePoint) {
        writable();
        if (!Character.isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("A letter's glyph must be a valid code point, got " + codePoint);
        }
        pose.glyph = codePoint;
    }

    @Override
    public void jolt(float px) {
        jolt = Math.max(jolt, finite("jolt", px));
    }

    /** Refuses any change while an effect draws its extras. */
    private void writable() {
        if (drawingExtras) {
            throw new IllegalStateException("A letter's pose can't change while its extras are drawn");
        }
    }

    /** Refuses a value that isn't finite, or any change while an effect draws its extras. */
    private float finite(String what, float value) {
        writable();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("A letter's " + what + " must be finite, got " + value);
        }
        return value;
    }

    /** Refuses a value that is negative or isn't finite, or any change while an effect draws its extras. */
    private float notNegative(String what, float value) {
        if (finite(what, value) < 0) {
            throw new IllegalArgumentException("A letter's " + what + " can't be negative, got " + value);
        }
        return value;
    }
}
