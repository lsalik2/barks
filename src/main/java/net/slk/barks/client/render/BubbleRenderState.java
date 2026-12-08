package net.slk.barks.client.render;

import java.util.Arrays;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.effect.ExtrasView;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.core.config.KindColors;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * One bubble to draw this frame, taken from the client's bubbles at extraction: its look ({@link Painted}, kept while its
 * box stays the same), its text ({@link Text}, kept while the bubble lives), and what changes each frame, so the submit step
 * reads no game state. Coordinates below the pose are font pixels with y pointing down. A screen spot's bubble, drawn on
 * the HUD by {@link ScreenBubbles}, has one too, with its anchor on the HUD.
 *
 * <p>The transform, the poses, the glyph positions and colours are the bubble's own, filled in again each frame, as are the
 * pictures' models that animate, the countdowns' texts and the characters letter effects swap in: a state is good for the
 * frame it was made in.
 *
 * @param speaker        the speaker whose bubble it is
 * @param lineId         the bubble's line id; -1 for a reply
 * @param reply          for a reply under the speaker's bubbles ({@link ReplyLayout}), its index in its set; -1 for a
 *                       line's bubble
 * @param anchor         the point the stack stands on, relative to the camera: above an entity's head or a block, or a
 *                       point itself. For a reply, that point moved across the view to the middle of the reply's box. For a
 *                       screen spot's bubble, where its own tail tip would be, the middle of its box's bottom edge at rest,
 *                       in GUI pixels, with z 0
 * @param push           how far the bubble is pushed back from the camera, as a factor on its anchor and its size: 1 for
 *                       none. A pushed bubble looks the same on screen, but sits behind the nearer speakers' bubbles it
 *                       overlaps (see {@link Occlusion#push}); a block between its real and its pushed depth can hide it.
 *                       An arriving or leaving bubble is pulled a little nearer as well, so it is in front of its
 *                       speaker's other bubbles, and may be under 1
 * @param cameraRotation the camera's rotation, so the bubble faces it; none for a screen spot's bubble
 * @param lift           how far this bubble's bottom sits above the anchor in the stack, in unscaled font pixels; 0 for a
 *                       screen spot's bubble, whose anchor is its own
 * @param scale          the bubble's scale from its shape, and for a line the size its place in its speaker's stack steps
 *                       it back to ({@link StackStep})
 * @param painted        the bubble's look this frame
 * @param text           the bubble's text, cut into what is drawn together and what is drawn alone
 * @param transform      how the bubble is moved, scaled and faded this frame; it scales about its tail tip
 * @param poses          how each glyph of the line is moved, sized and faded this frame
 * @param glyphX         x of each glyph's cell at its layout size, in the box's pixels
 * @param glyphY         y of each glyph's cell at its layout size, in the box's pixels
 * @param pictures       each picture glyph's item model, by its index in the line, resolved as a slot resolves it; null
 *                       for a letter
 * @param hidden         each picture glyph's, by its index in the line: whether a block hid its middle when its speaker's
 *                       points were last cast, which they are only while the speaker is blocked ({@link BlockSight}); the
 *                       faint pass draws only these pictures. False for every other glyph, and empty for a line with no
 *                       picture
 * @param labels         each countdown glyph's text this frame, by its index in the line, drawn in place of its glyph in
 *                       {@link Text#glyphs}: the time left at the bubble's whole ticks since it showed, on the client's
 *                       clock, which stops while the game is paused, as the bubble does. Null for every other glyph, a
 *                       task's mark included, as its text never changes
 * @param colors         each glyph's colour this frame as 0xAARRGGBB, before the bubble's opacity: its {@link Text#colors},
 *                       a moving rainbow's hue at this moment, or the colour a letter effect gave it, at its alpha. A glyph
 *                       drawn alone is drawn in it
 * @param swaps          each glyph's holder of the character a letter effect draws in its place, by its index in the
 *                       line: drawn in place of the glyph where its pose asks for one ({@link GlyphPose#glyph}), set to it
 *                       this frame, and stale elsewhere
 * @param swapWidths     the width of each of {@code swaps}' characters where a pose asks for one, in font pixels
 * @param motion         the bubble's line's motion, whose letter effects posed the glyphs this frame and draw their
 *                       extras ({@link LineMotion#extras})
 * @param extras         what the letter effects draw their extras with, the bubble's own
 * @param dots           how many thinking dots show, 1 to 3; 0 once typing has started, or for a line that does not think
 * @param showing        how many of the line's glyphs show, from the first
 * @param alpha          the bubble's opacity from its transform, its distance and its shape, and its {@code strength},
 *                       from 0.02 to 1
 * @param strength       the strength it is drawn at for its place, which {@code alpha} already holds: for a line, the
 *                       strength its place in its speaker's stack steps it back to ({@link StackStep}), 1 for the newest;
 *                       for a reply, 1 while it is lit under the crosshair, while its pick is sent and unanswered, or
 *                       once it is picked, and {@link ReplyLayout#DIMMED} otherwise ({@link ReplyLayout#strength}). A
 *                       picture's cut-off leaves it out ({@link ItemPictures#shows})
 * @param occlusion      the factor its opacity is faded by while a nearer speaker's bubble overlaps it, from
 *                       {@link Occlusion#FADED} to 1. The bubble is drawn at {@code alpha * occlusion}, at least 0.02. A
 *                       screen spot's bubble is never faded so, and has 1
 * @param behind         whether a nearer speaker's bubble overlaps it this frame: the overlap's target, which
 *                       {@code occlusion} eases towards. It flips as that target does: on the frame the overlap starts,
 *                       and, with the overlap test's margin, once the bubble is clear of the nearer ones by a font pixel.
 *                       The push follows the same overlap without the margin, so a pushed bubble is always behind, though
 *                       one clear by less than a font pixel is behind and no longer pushed. A skin is then drawn before
 *                       the bubbles in front of it ({@link BubbleRenderer#submit}). Always false for a screen spot's
 *                       bubble
 * @param mode           the bubble's own pass: {@link Font.DisplayMode#SEE_THROUGH} to draw it through walls, at full
 *                       opacity, while the player's option has it and the server allows it, else
 *                       {@link Font.DisplayMode#NORMAL}, depth-tested, so a block in front hides it
 * @param faint          how strongly the part of the bubble behind a block shows, from 0 to 1: its speaker's faint, eased
 *                       towards 1 while a block hides its anchor or a corner of its bubbles and to 0 otherwise
 *                       ({@link BlockSight}), while the server allows see-through and the player's option is off. While
 *                       above 0, the bubble is drawn again through walls over its own pass, at {@link
 *                       BubbleRenderer#FAINT_ALPHA} times this of its opacity ({@link #faintPass}). 0 for no such pass:
 *                       with the option on, on a server that forbids see-through, and for a screen spot's bubble
 * @param texture        the bubble's texture slot ({@link SkinTextures}), whose top-left corner holds its look's image, drawn
 *                       as one quad; null for a look painted as rectangles, and for an image with no row painted yet
 */
public record BubbleRenderState(
        ClientSpeaker speaker,
        int lineId,
        int reply,
        Vec3 anchor,
        float push,
        Quaternionf cameraRotation,
        float lift,
        float scale,
        Painted painted,
        Text text,
        BubbleTransform transform,
        GlyphPose[] poses,
        float[] glyphX,
        float[] glyphY,
        @Nullable ItemStackRenderState[] pictures,
        boolean[] hidden,
        @Nullable FormattedCharSequence[] labels,
        int[] colors,
        SwapText[] swaps,
        int[] swapWidths,
        LineMotion motion,
        ExtrasView extras,
        int dots,
        int showing,
        float alpha,
        float strength,
        float occlusion,
        boolean behind,
        Font.DisplayMode mode,
        float faint,
        SkinTextures.@Nullable Texture texture) {
    /**
     * Returns the bubble as its faint pass through blocks draws it ({@link BubbleRenderer#submit}): through walls, at
     * {@link BubbleRenderer#FAINT_ALPHA} times its {@link #faint} of its opacity, then faded by its occlusion as its own pass
     * is, so a bubble faded behind a nearer speaker's stays faintly there rather than going under what the text shader
     * draws. It has no faint pass of its own.
     *
     * @return the state the faint pass draws
     */
    BubbleRenderState faintPass() {
        return new BubbleRenderState(speaker, lineId, reply, anchor, push, cameraRotation, lift, scale, painted, text, transform,
                poses, glyphX, glyphY, pictures, hidden, labels, colors, swaps, swapWidths, motion, extras, dots, showing,
                alpha * BubbleRenderer.FAINT_ALPHA * faint, strength, occlusion, behind, Font.DisplayMode.SEE_THROUGH, 0f,
                texture);
    }

    /**
     * A bubble's box painted for one {@link BubbleBox} in one style, and where its text goes: as rectangles in a style, or
     * as one image in a skin. It is painted once for what it is painted from, and shared by every bubble with the same look
     * while it is kept ({@link LookCache}): painted again only for a box not seen lately, as while the box opens, closes or
     * grows for emphasis, at each whole-pixel size, at each picture an animated edge shows, and at each frame of a skin's
     * animation. It never changes once made.
     *
     * @param style       the style it was painted in, a skin's or a built-in one, told apart from others by identity
     * @param box         what it was painted for: the first of the boxes it is the look of ({@link LookCache#key}), whose
     *                    amounts of opening and widening may differ from the others' by less than a pixel, and so are
     *                    never read from it
     * @param rects       the rectangles, in painting order; none when the style painted an image
     * @param image       the image the style painted, as a skin's is; null for a style painted as rectangles
     * @param marks       a reply's marks, its shade, painted over the box a little nearer the camera, so they never
     *                    z-fight with it; none for a line's bubble and for a reply that isn't picked, and none for an
     *                    image, which a skin shades itself
     * @param width       the box's width
     * @param height      the box's height, without the tail
     * @param bottom      the y of the bubble's bottom edge, tail included, which sits on the anchor
     * @param top         the y of the bubble's top edge at rest, its name tab and a skin's art above the box included: the
     *                    highest row painted above the box at rest, and so negative, for a box that carries a tab or a
     *                    skin's overhang, even while it opens or only its tail shows and neither is painted yet, so the
     *                    room it takes in the stack doesn't jump when they show; 0 for a box with neither
     * @param tipX        x of the tail's tip, which sits over the anchor (the box's middle without a tail)
     * @param textX       x of the text block's left edge: kept centred across a box that is opening or closing
     * @param textY       y of the text block's top edge: kept as far up from the bottom of a box that is opening or closing
     *                    as it is in the open box
     * @param textColor   the style's text colour, for the dots, as 0xAARRGGBB
     * @param textShadow  whether text has a drop shadow
     * @param centredText whether each row of text is centred in the text block
     * @param tabText     the speaker's name on the tab, fitted to it, in no style of its own; null while no tab is painted
     * @param tabX        x of the tab's name's top-left corner, or 0 with no tab painted
     * @param tabY        y of the tab's name's top-left corner, above the box and so negative, or 0 with no tab painted
     * @param tabColor    the name's colour, the style's, as 0xAARRGGBB, before the bubble's opacity
     * @param tabShadow   whether the name has the game's text shadow: a name colour whose red, green and blue add up to
     *                    more than 300 has, as the mockups draw it, and a darker one hasn't
     * @param shade       the colour of a shade painted over all the style painted on the box, as 0xAARRGGBB: the picked
     *                    reply's, {@link ReplyLayout#PICKED_SHADE}; 0 for none
     */
    public record Painted(
            BubbleStyle style,
            BubbleBox box,
            List<Rect> rects,
            @Nullable Image image,
            List<Rect> marks,
            int width,
            int height,
            int bottom,
            int top,
            int tipX,
            int textX,
            int textY,
            int textColor,
            boolean textShadow,
            boolean centredText,
            @Nullable FormattedCharSequence tabText,
            int tabX,
            int tabY,
            int tabColor,
            boolean tabShadow,
            int shade) {
        /**
         * Returns whether it was painted lit, its band 1 in gold, as the reply aimed at is when the player may pick it.
         *
         * @return true for the reply lit under the crosshair
         */
        public boolean lit() {
            return box.lit();
        }

        /**
         * Returns whether it was painted with a tail.
         *
         * @return true for the lowest bubble drawn of its speaker
         */
        public boolean tail() {
            return box.tail();
        }

        /**
         * Whether the box is partly open, so text shows only where it fits inside: not fully open ({@link BubbleBox#open()}),
         * as its look is told apart from the open box's ({@link LookCache#key}). Text is drawn only on a box whose body
         * shows, and there it is partly open while it is open less than all the way across or up.
         */
        boolean clipped() {
            return !box.open();
        }
    }

    /**
     * An image a skin painted a bubble as, trimmed to its rows from the first with anything painted to the last, so a
     * bubble that shows only its tail is no taller than the tail's rows that show.
     *
     * @param x      the image's left column, in box coordinates
     * @param y      the image's top row, in box coordinates
     * @param width  how many pixels each row has
     * @param height how many rows it has; 0 when nothing is painted
     * @param argb   its pixels row by row from the top left, as 0xAARRGGBB with straight alpha, 0 where it is clear; never
     *               changed once made
     */
    public record Image(int x, int y, int width, int height, int[] argb) {
        /**
         * Returns an image painted on a canvas, trimmed to its painted rows: the rows above the first with a pixel painted
         * and below the last are left out. The pixels are the canvas's own when no row is left out, and a copy otherwise.
         *
         * @param x      the canvas's left column, in box coordinates
         * @param y      the canvas's top row, in box coordinates
         * @param width  how many pixels each row has
         * @param height how many rows it has
         * @param argb   its pixels row by row, 0 where clear
         * @return the image
         */
        static Image trimmed(int x, int y, int width, int height, int[] argb) {
            int from = 0;
            while (from < height && clear(argb, from, width)) {
                from++;
            }
            int to = height;
            while (to > from && clear(argb, to - 1, width)) {
                to--;
            }
            if (from == 0 && to == height) {
                return new Image(x, y, width, height, argb);
            }
            return new Image(x, y + from, width, to - from, Arrays.copyOfRange(argb, from * width, to * width));
        }

        /** Whether every pixel of row {@code row} is clear. */
        private static boolean clear(int[] argb, int row, int width) {
            for (int i = row * width, end = i + width; i < end; i++) {
                if (argb[i] != 0) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * A filled rectangle, half-open: {@code [x0, x1) x [y0, y1)}.
     *
     * @param x0   left edge
     * @param y0   top edge
     * @param x1   right edge (exclusive)
     * @param y1   bottom edge (exclusive)
     * @param argb colour as 0xAARRGGBB, before the bubble's opacity
     */
    public record Rect(int x0, int y0, int x1, int y1, int argb) {}

    /**
     * A bubble's text cut for drawing, in one style's colours, with the kinds' colours and for motion on or reduced: runs of
     * glyphs that stay still, each drawn with one submit, and every glyph on its own, for those that move, grow or change
     * colour and for a box that is partly open.
     *
     * @param style         the style its colours are for, a skin's or a built-in one, told apart from others by identity
     * @param reducedMotion whether motion was reduced, so fewer glyphs move and a rainbow stands still
     * @param kinds         the kinds' colours it was cut with
     * @param layout        where the glyphs go, at their current sizes
     * @param runs          the still runs, in reading order
     * @param glyphs        each glyph of the line on its own, by its index in the line; null for a space, a picture
     *                      (drawn from {@link BubbleRenderState#pictures}) and a glyph the wrap dropped. A label is its
     *                      whole text as it starts, which a countdown's text this frame
     *                      ({@link BubbleRenderState#labels}) is drawn in place of
     * @param styles        each glyph's drawn style, by its index in the line, without scrambling under reduced motion: the
     *                      style a character a letter effect swaps in, or draws as an extra, is drawn in. Null for a picture
     *                      and a glyph the wrap dropped
     * @param colors        each glyph's colour as 0xAARRGGBB, before the bubble's opacity, a rainbow's as it starts
     * @param rainbow       each glyph's place in its rainbow, or -1 for a glyph of none. While motion is on, a rainbow glyph
     *                      is drawn alone, in a style without a colour, so its colour this frame shows
     * @param single        whether each glyph is drawn on its own, as it can move, grow or change colour, or is a label
     * @param lineHeight    the font's line height; a glyph is a pixel less tall
     * @param dotsWidth     the width of the three thinking dots
     * @param dotWidth      the width of one dot
     */
    public record Text(
            BubbleStyle style,
            boolean reducedMotion,
            KindColors kinds,
            TextLayout layout,
            List<Piece> runs,
            FormattedCharSequence[] glyphs,
            @Nullable Style[] styles,
            int[] colors,
            int[] rainbow,
            boolean[] single,
            int lineHeight,
            int dotsWidth,
            int dotWidth) {
        /** Whether this text was cut for these settings, in this very style. */
        boolean matches(BubbleStyle style, boolean reducedMotion, KindColors kinds) {
            return this.style == style && this.reducedMotion == reducedMotion && this.kinds.equals(kinds);
        }
    }

    /**
     * A run of glyphs of one style that stay still, drawn with one submit at its first glyph's place. A picture or a label
     * is never in a run.
     *
     * @param text       the run, with its style
     * @param string     the run's characters, for drawing only the part that shows so far
     * @param style      the run's style
     * @param color      its colour as 0xAARRGGBB, before the bubble's opacity
     * @param firstIndex the index in the line of its first glyph; its glyphs follow on
     * @param length     how many glyphs it has
     */
    public record Piece(FormattedCharSequence text, String string, Style style, int color, int firstIndex, int length) {}
}
