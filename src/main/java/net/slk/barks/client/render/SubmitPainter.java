package net.slk.barks.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.style.BubblePainter;

/**
 * Paints a bubble's rectangles into the world as text backgrounds, so they sort and depth-test with the bubble's text. The
 * rectangles share one pose, and are drawn in the order they are filled. A skin's bubble is one image instead, drawn from
 * its texture as one quad ({@link #texture}). It paints one pass of the bubble: its own, or its faint pass through blocks,
 * which leaves out what the text shader wouldn't draw ({@link #shows}).
 */
public final class SubmitPainter implements BubblePainter {
    private final SubmitNodeCollector collector;
    private final PoseStack pose;
    private final float alpha;
    private final float occlusion;
    private final Font.DisplayMode mode;
    private final boolean faint;
    private final float x;
    private final float y;

    /**
     * Creates a painter.
     *
     * @param collector where the rectangles are submitted
     * @param pose      the bubble's pose, in font pixels with y pointing down
     * @param alpha     multiplies every rectangle's opacity
     * @param occlusion fades every rectangle further, as {@link #fade} does
     * @param mode      {@link Font.DisplayMode#SEE_THROUGH} to draw through walls, else {@link Font.DisplayMode#NORMAL}
     * @param faint     whether this is the bubble's faint pass through blocks, which leaves out a colour too faint to draw
     *                  ({@link #shows}); its opacity is in {@code alpha}
     * @param x         added to every rectangle's x, in the pose's font pixels
     * @param y         added to every rectangle's y, in the pose's font pixels
     */
    public SubmitPainter(SubmitNodeCollector collector, PoseStack pose, float alpha, float occlusion, Font.DisplayMode mode,
                         boolean faint, float x, float y) {
        this.collector = collector;
        this.pose = pose;
        this.alpha = alpha;
        this.occlusion = occlusion;
        this.mode = mode;
        this.faint = faint;
        this.x = x;
        this.y = y;
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int argb) {
        int color = fade(argb, alpha, occlusion);
        if (!shows(color, faint)) {
            return;
        }
        collector.submitTextBackground(pose, x + x0, y + y0, x + x1, y + y1, color, mode, LightCoordsUtil.FULL_BRIGHT);
    }

    /**
     * Draws a skin's image, uploaded to a texture, as one textured quad over its place, at the opacity every rectangle is
     * drawn at, full bright as text is. It is custom geometry, which the game draws after the text of the same order, so
     * the order decides what it is drawn before and after (see {@link BubbleRenderer#submit}).
     *
     * @param texture the texture holding the image in its top-left corner, which is drawn
     * @param image   the image, for its place in the box and its size
     * @param order   the submit order it goes to; the collector's own is 0
     */
    void texture(SkinTextures.Texture texture, Image image, int order) {
        int color = fade(0xFFFFFFFF, alpha, occlusion);
        if (!shows(color, faint)) {
            return;
        }
        float x0 = x + image.x();
        float y0 = y + image.y();
        float x1 = x0 + image.width();
        float y1 = y0 + image.height();
        // the image's corner of the texture
        float u1 = (float) image.width() / texture.width();
        float v1 = (float) image.height() / texture.height();
        int light = LightCoordsUtil.FULL_BRIGHT;
        Identifier id = texture.id();
        RenderType type = mode == Font.DisplayMode.SEE_THROUGH ? RenderTypes.textSeeThrough(id) : RenderTypes.text(id);
        OrderedSubmitNodeCollector target = order == 0 ? collector : collector.order(order);
        target.submitCustomGeometry(pose, type, (p, vertices) -> {
            vertices.addVertex(p, x0, y1, 0f).setColor(color).setUv(0f, v1).setLight(light);
            vertices.addVertex(p, x1, y1, 0f).setColor(color).setUv(u1, v1).setLight(light);
            vertices.addVertex(p, x1, y0, 0f).setColor(color).setUv(u1, 0f).setLight(light);
            vertices.addVertex(p, x0, y0, 0f).setColor(color).setUv(0f, 0f).setLight(light);
        });
    }

    /**
     * Returns a colour at a bubble's opacity: its alpha times the bubble's, then faded by the occlusion factor, but never
     * below what the text shader still draws if it showed before (see {@link Occlusion#fadedAlpha}).
     *
     * @param argb      the colour, as 0xAARRGGBB
     * @param alpha     the bubble's opacity
     * @param occlusion the bubble's occlusion factor
     * @return the colour to draw
     */
    public static int fade(int argb, float alpha, float occlusion) {
        int color = ARGB.multiplyAlpha(argb, alpha);
        return ARGB.color(Occlusion.fadedAlpha(ARGB.alpha(color), occlusion), color);
    }

    /**
     * Returns whether a colour, at its bubble's opacity ({@link #fade}), is submitted in a pass: in the bubble's own pass
     * unless it is clear, as before; in its faint pass through blocks only at {@link Occlusion#MIN_VISIBLE_ALPHA} or more,
     * as the text shader draws nothing fainter, so what it would leave out costs no submit. A faint pass's colour is faded by
     * the bubble's occlusion after its faintness, so one that showed before the occlusion isn't faded below that.
     *
     * @param argb  the colour, as 0xAARRGGBB
     * @param faint whether it is the faint pass's
     * @return true to submit it
     */
    public static boolean shows(int argb, boolean faint) {
        return ARGB.alpha(argb) >= (faint ? Occlusion.MIN_VISIBLE_ALPHA : 1);
    }
}
