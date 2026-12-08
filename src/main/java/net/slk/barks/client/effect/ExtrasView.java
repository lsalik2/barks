package net.slk.barks.client.effect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.slk.barks.api.client.BarkExtras;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.SubmitPainter;
import net.slk.barks.client.render.SwapText;
import org.jspecify.annotations.Nullable;

/**
 * The one {@link BarkExtras} a bubble hands its letter effects: a flyweight, bound each frame to where the bubble is drawn
 * and to its fade, then moved from letter to letter, to its drawn top-left and its opacity. A glyph extra is drawn as extra
 * text, in the letter's style and at the bubble's size, and a fill as a filled rectangle, both meant to sit behind the
 * letters ({@link BubbleRenderer.Surface#extraText}, {@link BubbleRenderer.Surface#fill}); each one's alpha is multiplied
 * by the letter's, the bubble's and its occlusion, as {@link SubmitPainter#fade} does a letter's. While the box is partly
 * open, an extra that doesn't fit wholly inside it is left out, as a letter is.
 *
 * <p>A glyph extra's text is a {@link SwapText} from the bubble's pool, which grows as an effect needs more and starts over
 * each frame: the game reads text only when it draws the frame, so each extra of a frame has its own, and a frame makes
 * none once the pool is big enough.
 *
 * <p>The extras drawn since the frame started are kept, where each went, in what colour and at what letter's opacity, so a
 * second pass of the bubble, as its faint pass through blocks, draws them again at its own opacity ({@link #replay}),
 * without asking the effects twice in a frame.
 */
public final class ExtrasView implements BarkExtras {
    /** The holders of the glyph extras, reused from frame to frame. */
    private final List<SwapText> pool = new ArrayList<>();
    private final ToIntFunction<FormattedCharSequence> width;
    private final int glyphHeight;
    /** How many of {@link #pool} this frame's glyph extras use. */
    private int used;
    /** This frame's extras as drawn, four numbers each: a glyph's top-left and two unused, or a fill's edges. */
    private float[] drawnAt = new float[16];
    /** Each drawn extra's colour, as the effect gave it, before any fading. */
    private int[] drawnColors = new int[4];
    /** The opacity of each drawn extra's letter. */
    private float[] drawnAlphas = new float[4];
    /** Each drawn extra's holder in {@link #pool}, for a glyph, or -1 for a fill. */
    private int[] drawnHolders = new int[4];
    /** How many extras this frame has drawn. */
    private int drawn;
    private BubbleRenderer.@Nullable Surface surface;
    private float bubbleAlpha = 1;
    private float occlusion = 1;
    private boolean shadow;
    private boolean clipped;
    private float clipX0;
    private float clipY0;
    private float clipX1;
    private float clipY1;
    private float x;
    private float y;
    private float alpha = 1;
    private Style style = Style.EMPTY;

    /**
     * Makes the view of a bubble's extras.
     *
     * @param width       how wide a character is in its style, as the font measures it, for a box that is partly open
     * @param glyphHeight how tall a character is: the font's line height less a pixel
     */
    public ExtrasView(ToIntFunction<FormattedCharSequence> width, int glyphHeight) {
        this.width = width;
        this.glyphHeight = glyphHeight;
    }

    /**
     * Starts a frame of the bubble: where its extras go and how faded they are, with its box open; the pool starts over.
     *
     * @param surface   where the bubble is drawn
     * @param alpha     the bubble's opacity
     * @param occlusion the bubble's occlusion factor, as {@link SubmitPainter#fade} takes it
     * @param shadow    whether the bubble's text has the game's text shadow, which glyph extras then have too
     */
    public void frame(BubbleRenderer.Surface surface, float alpha, float occlusion, boolean shadow) {
        this.surface = surface;
        this.bubbleAlpha = alpha;
        this.occlusion = occlusion;
        this.shadow = shadow;
        this.clipped = false;
        this.used = 0;
        this.drawn = 0;
    }

    /**
     * Keeps this frame's extras inside the box's inner area, as its letters are while it is partly open.
     *
     * @param x0 the area's left edge on the surface
     * @param y0 its top edge
     * @param x1 its right edge
     * @param y1 its bottom edge
     */
    public void clip(float x0, float y0, float x1, float y1) {
        this.clipped = true;
        this.clipX0 = x0;
        this.clipY0 = y0;
        this.clipX1 = x1;
        this.clipY1 = y1;
    }

    /**
     * Moves the view to a letter whose extras are about to be drawn.
     *
     * @param x     x of the letter's drawn top-left on the surface
     * @param y     y of the letter's drawn top-left on the surface
     * @param alpha the letter's opacity, 0 to 1
     * @param style the letter's drawn style without a colour, which its glyph extras are drawn in
     */
    public void letter(float x, float y, float alpha, Style style) {
        this.x = x;
        this.y = y;
        this.alpha = alpha;
        this.style = style;
    }

    @Override
    public void glyph(int codePoint, float x, float y, int argb) {
        if (!Character.isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("An extra glyph must be a valid code point, got " + codePoint);
        }
        float left = this.x + finite("x", x);
        float top = this.y + finite("y", y);
        int faded = SubmitPainter.fade(argb, bubbleAlpha * alpha, occlusion);
        if (ARGB.alpha(faded) == 0) {
            return;
        }
        SwapText text = next();
        text.set(codePoint, style);
        if (clipped && !inside(left, top, left + width.applyAsInt(text), top + glyphHeight)) {
            used--; // its holder goes back for the next
            return;
        }
        surface().extraText(left, top, text, faded, shadow);
        keep(left, top, 0, 0, argb, used - 1);
    }

    @Override
    public void fill(float x0, float y0, float x1, float y1, int argb) {
        float left = x + finite("x0", x0);
        float top = y + finite("y0", y0);
        float right = x + finite("x1", x1);
        float bottom = y + finite("y1", y1);
        if (right <= left || bottom <= top) {
            return;
        }
        int faded = SubmitPainter.fade(argb, bubbleAlpha * alpha, occlusion);
        if (ARGB.alpha(faded) == 0 || clipped && !inside(left, top, right, bottom)) {
            return;
        }
        surface().fill(left, top, right, bottom, faded);
        keep(left, top, right, bottom, argb, -1);
    }

    /**
     * Draws the extras this frame has drawn since it started again, on another surface, in the same order, places and
     * characters, each in its colour faded as {@link #glyph} and {@link #fill} fade it but at another opacity of the bubble:
     * the bubble's second pass, as its faint pass through blocks. One faded to nothing is left out. The effects aren't asked
     * again, so it draws what they drew this frame even if they draw at random.
     *
     * @param surface where they are drawn again
     * @param alpha   the bubble's opacity in that pass, in place of the one the frame started with
     */
    public void replay(BubbleRenderer.Surface surface, float alpha) {
        for (int i = 0; i < drawn; i++) {
            int faded = SubmitPainter.fade(drawnColors[i], alpha * drawnAlphas[i], occlusion);
            if (ARGB.alpha(faded) == 0) {
                continue;
            }
            int at = i * 4;
            int holder = drawnHolders[i];
            if (holder >= 0) {
                surface.extraText(drawnAt[at], drawnAt[at + 1], pool.get(holder), faded, shadow);
            } else {
                surface.fill(drawnAt[at], drawnAt[at + 1], drawnAt[at + 2], drawnAt[at + 3], faded);
            }
        }
    }

    /** Keeps an extra drawn this frame, in the effect's colour at the current letter's opacity, for {@link #replay}. */
    private void keep(float x0, float y0, float x1, float y1, int argb, int holder) {
        if (drawn == drawnColors.length) {
            drawnAt = Arrays.copyOf(drawnAt, drawn * 8);
            drawnColors = Arrays.copyOf(drawnColors, drawn * 2);
            drawnAlphas = Arrays.copyOf(drawnAlphas, drawn * 2);
            drawnHolders = Arrays.copyOf(drawnHolders, drawn * 2);
        }
        int at = drawn * 4;
        drawnAt[at] = x0;
        drawnAt[at + 1] = y0;
        drawnAt[at + 2] = x1;
        drawnAt[at + 3] = y1;
        drawnColors[drawn] = argb;
        drawnAlphas[drawn] = alpha;
        drawnHolders[drawn] = holder;
        drawn++;
    }

    /** The next holder of the pool, a new one once every one is in use this frame. */
    private SwapText next() {
        if (used == pool.size()) {
            pool.add(new SwapText());
        }
        return pool.get(used++);
    }

    /** Whether a rectangle on the surface lies inside the clip. */
    private boolean inside(float x0, float y0, float x1, float y1) {
        return x0 >= clipX0 && y0 >= clipY0 && x1 <= clipX1 && y1 <= clipY1;
    }

    private BubbleRenderer.Surface surface() {
        return Objects.requireNonNull(surface, "No bubble frame has started");
    }

    /** Refuses a coordinate that isn't finite. */
    private static float finite(String what, float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("An extra's " + what + " must be finite, got " + value);
        }
        return value;
    }
}
