package net.slk.barks.client.render;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.render.BubbleRenderer.Kept;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.client.style.BubblePainter;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.ShapeTraits;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.KindColors;
import org.joml.Matrix3x2fStack;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Draws screen spots' bubbles on the HUD: a line over the player's vision, which stays put as the player turns. It is a
 * HUD element, so it hides with the rest of the HUD when the player presses F1, and open menus draw over it.
 *
 * <p>Each frame, every screen spot's bubbles go through the world's path ({@link BubbleRenderer}): their motion for the
 * moment, their look in the skin their line asks for or the player's pick, with no tail, and the newest one's name tab, their
 * text cut and posed, their countdowns' texts and their colours. Only the drawing differs. One font pixel is one GUI pixel,
 * whatever the player's bubble size ({@link net.slk.barks.core.config.ClientConfig#bubbleSize}): at the default field of
 * view and GUI scale, as big as a world bubble's about 3 blocks away at the default bubble size, or 4 at a size of 1. The
 * shape's scale applies on top, as in the world. A style's boxes are painted as GUI fills and a skin's image is drawn from
 * its texture, the text is drawn as GUI text, and the pictures as GUI items, so they can't fade either.
 *
 * <p>The newest bubble's box centres on the spot, and the older ones stack upward from it, as far apart as in the world
 * and stepping back as they do there, smaller and fainter ({@link StackStep}). Then the whole stack is shifted, never
 * squeezed, so all of it stays on screen, its edges, motion and tab included (see {@link ScreenLayout}). A speaker's
 * arriving and leaving bubbles are drawn after its others, so they pass in front of them, as in the world. Screen bubbles
 * take part in none of the world's other effects: no distance fading, no fading behind other speakers, no see-through
 * option.
 */
public final class ScreenBubbles {
    /** A screen bubble faces the player as it is drawn. */
    private static final Quaternionf FACING = new Quaternionf();
    /**
     * How far past its box a style paints, besides its edge (which a bubble's reach covers) and its name tab (which the
     * layout counts): its shadow, up to 2 pixels right of the box and below it. It is kept clear on every side, to be
     * simple. A skin's art may reach further, and then its margin is kept as well ({@link #pastBox}).
     */
    private static final int PAST_BOX = 2;

    private static volatile List<Drawn> frame = List.of();
    /** How many times the HUD drew the screen bubbles since the game started, for tests. */
    private static long frames;
    /** What is kept of each screen bubble while it lives; swapped with {@link #spare} each frame to drop the gone ones. */
    private static Map<ClientBubble, Kept> kept = new IdentityHashMap<>();
    private static Map<ClientBubble, Kept> spare = new IdentityHashMap<>();
    /** One speaker's bubbles drawn this frame, newest first; reused by {@link #extract}. */
    private static final List<Kept> STACK = new ArrayList<>();

    private ScreenBubbles() {}

    /**
     * A screen bubble as the HUD drew it in a frame, for tests.
     *
     * @param state  the bubble's render state, as a world bubble's but with no tail, a push of 1, no occlusion and its
     *               anchor on the HUD
     * @param x      x of its box's left edge at rest, in GUI pixels, at its shape's scale
     * @param y      y of its box's top edge at rest, in GUI pixels
     * @param width  its box's width at its shape's scale, in GUI pixels
     * @param height its box's height at its shape's scale, in GUI pixels
     */
    public record Drawn(BubbleRenderState state, int x, int y, int width, int height) {}

    /**
     * Draws the screen spots' bubbles into the HUD, as a HUD element does. Called on the render thread, with the HUD's
     * drawing, unless the HUD is hidden.
     *
     * @param graphics    the HUD's drawing
     * @param partialTick the fraction of the next tick that has passed
     */
    public static void extract(GuiGraphicsExtractor graphics, float partialTick) {
        Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> speakers = ClientBubbles.all();
        Map<ClientBubble, Kept> previous = kept;
        Map<ClientBubble, Kept> current = spare;
        List<Drawn> drawn = new ArrayList<>();
        if (!speakers.isEmpty()) {
            extract(graphics, partialTick, speakers, previous, current, drawn);
        }
        previous.clear();
        spare = previous;
        kept = current;
        frame = List.copyOf(drawn);
        frames++;
    }

    private static void extract(GuiGraphicsExtractor graphics, float partialTick,
                                Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> speakers, Map<ClientBubble, Kept> previous,
                                Map<ClientBubble, Kept> current, List<Drawn> drawn) {
        Font font = Minecraft.getInstance().font;
        ClientConfig config = BarksConfig.client();
        Skins skins = Skins.current();
        KindColors kinds = config.kindColors;
        float darkness = (float) config.darkness;
        long now = ClientBubbles.now();
        float clock = ClientBubbles.partialTick(partialTick); // the bubbles' own, which a frozen clock holds
        double time = now + (double) clock;
        for (Map.Entry<ClientSpeaker.OnScreen, SpeakerBubbles<ClientBubble>> speaker : ScreenLayout.inDrawingOrder(speakers)) {
            ClientSpeaker.OnScreen spot = speaker.getKey();
            List<SpeakerBubbles.Entry<ClientBubble>> entries = speaker.getValue().entries();
            STACK.clear();
            int count = entries.size();
            for (int i = 0; i < count; i++) {
                // Newest first, from the bottom up, as in the world: a bubble too faint to see is neither drawn nor stacked.
                SpeakerBubbles.Entry<ClientBubble> entry = entries.get(count - 1 - i);
                ClientBubble shown = entry.bubble();
                Kept bubble = previous.get(shown);
                if (bubble == null) {
                    bubble = new Kept(shown, font);
                    bubble.updatePictures(true);
                }
                current.put(shown, bubble); // kept while the bubble lives, drawn this frame or not
                ShapeTraits shape = ShapeTraits.of(shown.payload().shape());
                float alpha = shape.alpha() * BubbleRenderer.move(bubble, entry, config.reducedMotion, now, clock);
                // Each one above the newest drawn steps back, as in the world.
                int age = STACK.size();
                StackStep.step(bubble, age, age == 0 ? bubble : STACK.getFirst(), time, config.reducedMotion);
                bubble.strength = bubble.stepStrength.value();
                alpha *= bubble.strength;
                if (alpha < BubbleRenderer.MIN_ALPHA) {
                    continue;
                }
                bubble.entry = entry;
                bubble.owner = spot;
                bubble.alpha = alpha;
                bubble.scale = BubbleRenderer.scale(shown, shape) * bubble.stepSize.value();
                STACK.add(bubble);
            }
            // The newest, once its box is open, may carry the name tab, a spot's only from a name the mod or file gave its line.
            int tab = BubbleRenderer.tabbedBubble(STACK, config.nameTabs, null, null);
            for (int i = 0; i < STACK.size(); i++) {
                Kept bubble = STACK.get(i);
                StackStep.easeTab(bubble, i == tab, STACK.getFirst(), time, config.reducedMotion);
                BubbleStyle style = BubbleRenderer.style(bubble, null, skins, config); // a spot is no entity: no pack rule
                BubbleRenderer.look(bubble, bubble.source, style, kinds, darkness, false, i == tab, config.reducedMotion,
                        font, false, 0);
                bubble.reach = StackReach.of(bubble.source.emotion(), style, config.reducedMotion, bubble.look().height(),
                        bubble.source.motion().moves().customEdge(config.reducedMotion)) * bubble.scale;
            }
            stack(graphics, font, spot, drawn);
        }
        STACK.clear();
    }

    /**
     * Places one speaker's bubbles drawn this frame, {@link #STACK}, on the screen, then draws them: those that stay still
     * first, then those arriving or leaving.
     */
    private static void stack(GuiGraphicsExtractor graphics, Font font, ClientSpeaker.OnScreen spot, List<Drawn> drawn) {
        int count = STACK.size();
        if (count == 0) {
            return;
        }
        int[] widths = new int[count];
        int[] heights = new int[count];
        int[] above = new int[count];
        int[] gaps = new int[count - 1];
        float margin = 0; // the farthest any of them reaches past its box
        for (int i = 0; i < count; i++) {
            Kept bubble = STACK.get(i);
            widths[i] = Math.round(bubble.look().width() * bubble.scale);
            heights[i] = Math.round(bubble.look().bottom() * bubble.scale);
            // its room at rest above its box: its tab's, if it carries the tab, or a skin's art's when that is higher
            above[i] = Math.round(-bubble.look().top() * bubble.scale);
            if (i > 0) {
                gaps[i - 1] = StackReach.gap(BubbleRenderer.STACK_GAP, STACK.get(i - 1).reach, bubble.reach);
            }
            margin = Math.max(margin, bubble.reach + pastBox(bubble.look()) * bubble.scale);
        }
        int[][] at = ScreenLayout.place(graphics.guiWidth(), graphics.guiHeight(), spot.x(), spot.y(), widths, heights, gaps,
                (int) Math.ceil(margin) + PAST_BOX, above);
        for (boolean moving : new boolean[] {false, true}) {
            for (int i = 0; i < count; i++) {
                Kept bubble = STACK.get(i);
                if (bubble.moving != moving) {
                    continue;
                }
                Painted look = bubble.look();
                // The pose's origin is the tail tip's middle at rest, as in the world, which for a box with no tail is the
                // middle of its bottom edge: so the box's top-left at rest is where the layout put it.
                bubble.anchor = new Vec3(at[i][0] + (look.tipX() + 0.5) * bubble.scale, at[i][1] + look.bottom() * bubble.scale,
                        0);
                bubble.lift = 0;
                bubble.updatePictures(false);
                GlyphColors.frame(bubble.text(), bubble.sinceShown, bubble.colors);
                BubbleRenderer.letterEffects(bubble, font);
                BubbleRenderer.labels(bubble, font);
                BubbleRenderState state = BubbleRenderer.state(bubble, 1f, FACING, Font.DisplayMode.NORMAL, 0f);
                draw(graphics, font, state, bubble.shown);
                drawn.add(new Drawn(state, at[i][0], at[i][1], widths[i], heights[i]));
            }
        }
    }

    /**
     * How much further than {@link #PAST_BOX} a look's skin art reaches past its box to the left, the right or below; 0 for a
     * style, and for a skin that keeps within it. Above the box is the layout's to count ({@link Painted#top}).
     */
    private static int pastBox(Painted look) {
        Image image = look.image();
        if (image == null) {
            return 0;
        }
        int past = Math.max(Math.max(-image.x(), image.x() + image.width() - look.width()),
                image.y() + image.height() - look.bottom());
        return Math.max(0, past - PAST_BOX);
    }

    /**
     * Draws one bubble on the HUD: its pose at its anchor, scaled by its shape and its transform about its tail tip's
     * place, then its box, what shows inside it and the name on its tab, as the world draws them.
     */
    private static void draw(GuiGraphicsExtractor graphics, Font font, BubbleRenderState state,
                             ItemPictures.@Nullable Shown[] pictures) {
        BubbleTransform transform = state.transform();
        if (BubbleRenderer.shrunkAway(transform)) {
            return;
        }
        Painted look = state.painted();
        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate((float) state.anchor().x, (float) state.anchor().y);
        pose.scale(state.scale() * transform.scaleX, state.scale() * transform.scaleY);
        float left = BubbleRenderer.boxLeft(state);
        float top = BubbleRenderer.boxTop(state);
        GuiPainter painter = new GuiPainter(graphics, state.alpha(), left, top);
        Image image = look.image();
        if (image == null) {
            BubbleRenderer.paint(look, painter);
        } else if (state.texture() != null) {
            painter.texture(state.texture(), image);
        }
        if (!look.box().bodyHidden()) {
            HudSurface surface = new HudSurface(graphics, font, pictures);
            BubbleRenderer.body(state, left, top, surface);
            BubbleRenderer.tab(state, left, top, surface);
        }
        pose.popMatrix();
    }

    /**
     * Returns the screen bubbles the HUD drew the last time it drew them. While the HUD is hidden it draws none, and this
     * stays as it was: see {@link #framesSoFar()}.
     *
     * @return a read-only list; empty when none showed
     */
    public static List<Drawn> lastFrame() {
        return frame;
    }

    /**
     * For tests only: how many times the HUD drew the screen bubbles since the game started, whether any showed or not. It
     * stands still while the HUD is hidden.
     *
     * @return the number of frames
     */
    public static long framesSoFar() {
        return frames;
    }

    /**
     * Paints a bubble's rectangles on the HUD as GUI fills at the bubble's opacity, in the order they are filled, or a skin's
     * image from its texture ({@link #texture}).
     */
    private static final class GuiPainter implements BubblePainter {
        private final GuiGraphicsExtractor graphics;
        private final float alpha;
        private final float x;
        private final float y;

        /**
         * @param graphics the HUD's drawing, its pose at the bubble's
         * @param alpha    multiplies every rectangle's opacity
         * @param x        added to every rectangle's x, in the pose's font pixels
         * @param y        added to every rectangle's y, in the pose's font pixels
         */
        GuiPainter(GuiGraphicsExtractor graphics, float alpha, float x, float y) {
            this.graphics = graphics;
            this.alpha = alpha;
            this.x = x;
            this.y = y;
        }

        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
            int color = SubmitPainter.fade(argb, alpha, 1f);
            if (ARGB.alpha(color) == 0) {
                return;
            }
            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(x, y);
            graphics.fill(x0, y0, x1, y1, color);
            pose.popMatrix();
        }

        /**
         * Draws a skin's image, uploaded to a texture, over its place at the bubble's opacity, one texture pixel to a font
         * pixel.
         *
         * @param texture the texture holding the image in its top-left corner, which is drawn
         * @param image   the image, for its place in the box and its size
         */
        void texture(SkinTextures.Texture texture, Image image) {
            int color = SubmitPainter.fade(0xFFFFFFFF, alpha, 1f);
            if (ARGB.alpha(color) == 0) {
                return;
            }
            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(x, y);
            graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(), image.x(), image.y(), 0f, 0f, image.width(),
                    image.height(), texture.width(), texture.height(), color);
            pose.popMatrix();
        }
    }

    /**
     * The HUD's surface: GUI text, GUI fills and GUI items, in the bubble's pose.
     *
     * <p>A letter effect's call reaches {@link #extraText}, through {@link #text}, and {@link #fill}, so each pops the pose
     * it pushes in a {@code finally}, as the world's surface does: an effect that runs out of stack while drawing leaves the
     * GUI's pose for the rest of the HUD as it found it.
     */
    private static final class HudSurface implements BubbleRenderer.Surface {
        private final GuiGraphicsExtractor graphics;
        private final Font font;
        private final ItemPictures.@Nullable Shown[] pictures;

        HudSurface(GuiGraphicsExtractor graphics, Font font, ItemPictures.@Nullable Shown[] pictures) {
            this.graphics = graphics;
            this.font = font;
            this.pictures = pictures;
        }

        @Override
        public void text(float x, float y, float scaleX, float scaleY, FormattedCharSequence text, int argb, boolean shadow) {
            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            try {
                pose.translate(x, y);
                pose.scale(scaleX, scaleY);
                graphics.text(font, text, 0, 0, argb, shadow);
            } finally {
                pose.popMatrix();
            }
        }

        /**
         * Draws the text as {@link #text} does. The HUD draws text in the order it is given, with no depth test, so the
         * extras the renderer gives first are behind the letters it gives after them, with no push back.
         */
        @Override
        public void extraText(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {
            text(x, y, 1f, 1f, text, argb, shadow);
        }

        /** Fills the rectangle as a GUI fill of one pixel, scaled to it, which the HUD draws before the text over it. */
        @Override
        public void fill(float x0, float y0, float x1, float y1, int argb) {
            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            try {
                pose.translate(x0, y0);
                pose.scale(x1 - x0, y1 - y0);
                graphics.fill(0, 0, 1, 1, argb);
            } finally {
                pose.popMatrix();
            }
        }

        /**
         * Draws the picture's item as a slot does, a slot's 16 pixels scaled to the picture's size. A screen spot's bubble
         * is drawn in its own pass, never through blocks, so the colour is always opaque white.
         */
        @Override
        public void picture(int glyph, float x, float y, float side, int argb) {
            ItemPictures.Shown picture = Objects.requireNonNull(pictures[glyph]);
            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(x, y);
            pose.scale(side / ItemPictures.LARGE);
            graphics.item(picture.stack(), -ItemPictures.LARGE / 2, -ItemPictures.LARGE / 2);
            pose.popMatrix();
        }
    }
}
