package net.slk.barks.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.slk.barks.core.look.ItemLookup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.Picture;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/**
 * Item pictures in a bubble's text. A picture is the item's inventory model, as a slot draws it, submitted in the bubble's
 * pose with the level's other items. A slot is lit by the inventory's lights, which are the level's turned by a fixed
 * rotation, so a picture's normals are turned the other way ({@link #SLOT_FLAT}, {@link #SLOT_3D}): the level's lights
 * then shade it as its slot does, whichever way the camera looks.
 *
 * <p>An item model is drawn opaque, so a picture can't fade with its bubble: it shows only while its opacity is at least
 * {@link #MIN_ALPHA}, the fainter look of an older bubble in a stack and of a reply not aimed at apart ({@link #shows}).
 *
 * <p>In a pass through blocks, where a model, which is depth-tested, would be hidden by a block in front of it and covered
 * by the box drawn after it, a picture is its item's sprite instead: every picture with the player's "See through walls"
 * on, and in the faint pass only one a block hides ({@link BubbleRenderer#sprites}). It is the model's particle sprite,
 * drawn flat as a glyph of the font ({@link #sprite}), so it is drawn with the bubble's text, after its box, and fades as a
 * letter does. A flat item's sprite is its picture; a block's is one face of it, or a texture of its model, as a chest's
 * planks.
 */
public final class ItemPictures {
    /** A letter-height picture's size, in font pixels: half a slot's. */
    public static final int SMALL = 8;
    /** A large picture's size, in font pixels: a slot's. */
    public static final int LARGE = 16;
    /**
     * Below this opacity (the bubble's, its glyph's and its occlusion's together, the stack's step back and a reply's dimming
     * apart) a picture is not drawn.
     */
    public static final float MIN_ALPHA = 0.5f;
    /** The side of an item's sprite as the font draws it ({@link #sprite}), in font pixels: a letter's height less a pixel. */
    public static final int SPRITE = 8;
    /** How far a picture's middle sits in front of the text, in font pixels, so a block model stays in front of its box. */
    public static final float LIFT = 0.5f;
    /** How deep a picture is drawn, as a factor on its side: a block model lies nearly flat on the box. */
    public static final float DEPTH = 0.05f;
    /** Turns a flat item's normals so the level's lights shade it as the inventory's do in its slot. */
    public static final Matrix3fc SLOT_FLAT = slot(new Matrix4f().rotationY(-0.3926991f).rotateX(2.3561945f));
    /** Turns a block-lit item's normals so the level's lights shade it as the inventory's do in its slot. */
    public static final Matrix3fc SLOT_3D = slot(new Matrix4f().scaling(1, -1, 1)
            .rotateYXZ(1.0821041f, 3.2375858f, 0f).rotateYXZ(-0.3926991f, 2.3561945f, 0f));

    /**
     * Each sprite a picture was drawn as through blocks, as a glyph of the font; {@link FormattedCharSequence#EMPTY} for one
     * on an atlas the font doesn't draw from. A resource reload makes new sprites, and the old ones' glyphs go with them.
     */
    private static final Map<TextureAtlasSprite, FormattedCharSequence> SPRITES = new WeakHashMap<>();
    /** Picks a model's sprite, from the same seed each time, so a picture is drawn as the same sprite in every frame. */
    private static final RandomSource PICK = RandomSource.create(0L);

    /** The pictures submitted since the game started, for tests. */
    private static long submitted;

    private ItemPictures() {}

    /**
     * The normal matrix that lights a picture as its slot is lit. A slot's normals are {@code diag(1, -1, 1) · n}, as its
     * pose is scaled by {@code (s, -s, s)} for its slot's size {@code s}, and its lights are {@code R · Lᵢ} (see
     * Minecraft's {@code Lighting}), so its shading {@code (diag · n) · (R · L)} is {@code (Rᵀ · diag · n) · L}.
     *
     * @param lights {@code R}, which turns the level's lights into the inventory's
     */
    private static Matrix3fc slot(Matrix4fc lights) {
        return new Matrix3f(lights).transpose().scale(1, -1, 1);
    }

    /**
     * Returns whether a picture is drawn this frame: its bubble's opacity, less the strength it is drawn at for its place,
     * times its glyph's and its occlusion, is at least {@link #MIN_ALPHA}. Neither the stack's step back nor a reply's
     * dimming ever hides a picture, so one in an older bubble shows just as it would in the newest, and one in a reply not
     * aimed at just as it would in the one aimed at; its shape, the distance and a nearer speaker's bubble still hide it.
     *
     * @param alpha      the bubble's opacity, its strength included
     * @param strength   the strength it is drawn at for its place ({@link BubbleRenderState#strength}): the strength its
     *                   place in its speaker's stack steps it back to ({@link StackStep}), or a reply's
     *                   ({@link ReplyLayout#strength}); 1 for none
     * @param glyphAlpha the picture glyph's own opacity this frame
     * @param occlusion  the factor a nearer speaker's bubble fades it by
     * @return true if the picture is drawn
     */
    static boolean shows(float alpha, float strength, float glyphAlpha, float occlusion) {
        return alpha / strength * glyphAlpha * occlusion >= MIN_ALPHA;
    }

    /**
     * Returns a picture's advance. A letter-height picture takes a pixel beyond its size, as a letter takes one beyond its
     * glyph; a large picture takes only its size, as an item's own transparent margin is already wide at that size. With
     * the letter's trailing pixel before it, the visible gap beside a picture is then 1 to 2 font pixels, like the gap
     * between two letters.
     *
     * @param picture the picture
     * @return 9 for a letter-height picture, 16 for a large one
     */
    public static int advance(Picture picture) {
        return picture.large() ? LARGE : SMALL + 1;
    }

    /**
     * Returns the size of the picture that has the advance given.
     *
     * @param advance a picture's advance, from {@link #advance(Picture)}
     * @return its side, in font pixels
     */
    public static int sizeOf(int advance) {
        return advance >= LARGE ? LARGE : advance - 1;
    }

    /**
     * Returns the height of a picture's cell, gap included, as a letter's is a line.
     *
     * @param picture    the picture
     * @param lineHeight the font's line height
     * @return a line for a letter-height picture; its size and a pixel, 17, for a large one, so its row has a pixel below it
     */
    public static int cellHeight(Picture picture, int lineHeight) {
        return picture.large() ? LARGE + 1 : lineHeight;
    }

    /**
     * Returns the height of a glyph's cell, gap included.
     *
     * @param glyph      the glyph
     * @param lineHeight the font's line height
     * @return a picture's {@link #cellHeight(Picture, int)}, or a line for a letter or a label
     */
    public static int cellHeight(Glyph<Style> glyph, int lineHeight) {
        Picture picture = glyph.look().picture();
        return picture == null ? lineHeight : cellHeight(picture, lineHeight);
    }

    /**
     * Returns a glyph's advance at rest: a picture's, a label's text's as it starts, or a letter's, in its style. A
     * countdown keeps the width it starts with, so its bubble doesn't shrink as its numbers get shorter.
     *
     * @param font  the font
     * @param glyph the glyph
     * @return its width in font pixels
     */
    public static int advance(Font font, Glyph<Style> glyph) {
        Picture picture = glyph.look().picture();
        if (picture != null) {
            return advance(picture);
        }
        Style style = glyph.style() == null ? Style.EMPTY : glyph.style();
        Label label = glyph.look().label();
        String text = label == null ? new String(Character.toChars(glyph.codePoint())) : label.text(0);
        return font.width(FormattedCharSequence.forward(text, style));
    }

    /**
     * A picture as a bubble shows it: the item, and its model resolved as a slot resolves it.
     *
     * @param stack the item, one of it
     * @param state its model, filled in by {@link #update}
     */
    public record Shown(ItemStack stack, ItemStackRenderState state) {
        /**
         * Returns a picture to show, with its model not yet resolved.
         *
         * @param picture the picture
         * @return the picture to show; {@code null} if there is no such item
         */
        public static @Nullable Shown of(Picture picture) {
            return ItemLookup.item(picture.item())
                    .map(item -> new Shown(new ItemStack(item), new ItemStackRenderState()))
                    .orElse(null);
        }

        /** Resolves the item's model as a slot does, again: once, then each frame for a model that animates. */
        public void update() {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, minecraft.level,
                    minecraft.player, 0);
        }
    }

    /**
     * Submits a picture in a bubble's pose, as a slot would draw it at the size given: lifted {@link #LIFT} towards the
     * camera, flattened to {@link #DEPTH}, and lit as in its slot. It is drawn at full brightness, as the text is.
     *
     * @param collector where the picture is submitted
     * @param pose      the bubble's pose, in font pixels with y pointing down and z towards the camera
     * @param item      the picture's model
     * @param x         x of the picture's middle, in the pose's font pixels
     * @param y         y of the picture's middle, in the pose's font pixels
     * @param side      the picture's size, in the pose's font pixels
     */
    public static void submit(SubmitNodeCollector collector, PoseStack pose, ItemStackRenderState item, float x, float y,
                              float side) {
        pose.pushPose();
        pose.translate(x, y, LIFT);
        pose.scale(side, -side, side * DEPTH); // a slot's model is a unit cube about its middle, y up
        // After the scale, so its shading is the slot's, whichever way the bubble faces.
        pose.last().normal().set(item.usesBlockLight() ? SLOT_3D : SLOT_FLAT);
        item.submit(pose, collector, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
        submitted++;
    }

    /**
     * Returns the glyph a picture is drawn as through blocks: its model's particle sprite, the one a block's or an item's
     * particles show, as a glyph of the font, an object text component of the sprite. The font draws it {@link #SPRITE}
     * font pixels square, its top a pixel above the text's top, in the colour it is given, which tints it: white at an
     * opacity fades it as a letter fades. A model of several layers shows one of their sprites, the same one each frame.
     * Called on the render thread.
     *
     * @param item the picture's model, resolved
     * @return the sprite's glyph; {@code null} for a model with no sprite, or one on an atlas the font doesn't draw from,
     *         which is drawn as its model instead
     */
    public static @Nullable FormattedCharSequence sprite(ItemStackRenderState item) {
        PICK.setSeed(0L);
        Material.Baked material = item.pickParticleMaterial(PICK);
        if (material == null) {
            return null;
        }
        FormattedCharSequence glyph = SPRITES.computeIfAbsent(material.sprite(), ItemPictures::glyph);
        return glyph == FormattedCharSequence.EMPTY ? null : glyph;
    }

    /**
     * Makes a sprite's glyph: an object text component of it on its atlas, by the atlas's id, which the font finds it by;
     * {@link FormattedCharSequence#EMPTY} if no atlas the game keeps holds it.
     */
    private static FormattedCharSequence glyph(TextureAtlasSprite sprite) {
        @Nullable Identifier[] atlas = {null};
        Minecraft.getInstance().getAtlasManager().forEach((id, texture) -> {
            if (texture.location().equals(sprite.atlasLocation())) {
                atlas[0] = id;
            }
        });
        return atlas[0] == null ? FormattedCharSequence.EMPTY
                : Component.object(new AtlasSprite(atlas[0], sprite.contents().name())).getVisualOrderText();
    }

    /**
     * For tests only: the pictures submitted since the game started.
     *
     * @return the number of calls to {@link #submit}
     */
    public static long submittedSoFar() {
        return submitted;
    }
}
