package net.slk.barks.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.effect.ExtrasView;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.motion.Easing;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.motion.SceneMotion;
import net.slk.barks.client.motion.StackReach;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.render.BubbleRenderState.Piece;
import net.slk.barks.client.render.BubbleRenderState.Rect;
import net.slk.barks.client.render.BubbleRenderState.Text;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.BubblePainter;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.skin.SkinChoice;
import net.slk.barks.client.skin.SkinSpec;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.client.style.Opening;
import net.slk.barks.client.style.ShapeTraits;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.Picture;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.timing.WorkTimer;
import org.joml.Quaternionf;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the bubbles in the world, like name tags: each frame, {@link #extract} reads the client's bubbles into render
 * states, and {@link #submit} turns those into text and text-background submits, and a skin's textured quad. Both run on
 * the render thread.
 *
 * <p>A bubble is laid out in font pixels, and drawn with each font pixel {@link #pixel()} blocks wide: a name tag's,
 * {@link #PIXEL}, times the player's bubble size ({@link ClientConfig#bubbleSize}), read once a frame. Its stack, its
 * replies' places, the overlap test, the aim at a reply and whether it is out of view all take that one size, so the size
 * changes only how big it is all drawn: the text wraps, the looks are painted and the gaps are counted in font pixels, the
 * same at any size.
 *
 * <p>A bubble fades out as the camera comes near its middle, so up close it never fills the view ({@link #stack}), and a
 * reply does too, though nearer ({@link ReplyLayout}). Those distances are in blocks, the same at any size.
 *
 * <p>A speaker's bubbles, their name tab and pictures with them, fade out over the last 20% of their range, and with the
 * player's Distance Fade on, as they get farther away, from Fade Start to Far Opacity at that edge ({@link
 * Placement#farAlpha}), but for the speaker the player is talking with ({@link #talkingWith}). Its replies take only the
 * edge's fade, and a screen spot's bubbles neither.
 *
 * <p>Each frame, a bubble's motion is worked out for the moment ({@link LineMotion#frame}): how it is moved, scaled and
 * faded, and each glyph's pose. Its text is measured at the letters' current sizes, and its box is painted again, as
 * rectangles or a skin's image, only when it differs from the box last painted: while it opens, closes or grows, at each
 * whole-pixel size, while its edge moves, and at each new frame of a skin in frames. Its text is cut once into runs that
 * stay still and glyphs drawn alone, in the colours of the style and of the player's kinds ({@link GlyphColors}), and only
 * a moving rainbow's colours are worked out again each frame. A glyph a mod's letter effect may pose is drawn alone too,
 * in the colour and the character the effect gives it that frame, and the extras the line's effects draw around their
 * letters ({@link LineMotion#extras}) are drawn before any of its letters, behind them. Its item pictures are the items'
 * inventory models, resolved when the bubble is first drawn and submitted after its letters, and through blocks their
 * sprites, drawn as glyphs after its letters (see {@link ItemPictures}). Its
 * labels, a task's mark or a countdown, are each drawn whole on their own, and only a countdown's text is made again, as
 * its time left changes.
 *
 * <p>A speaker's stack stands on its anchor, which the tail tip of its lowest bubble points at, its bubbles
 * {@link #STACK_GAP} font pixels apart, and each one above the newest steps back, smaller and fainter ({@link StackStep}).
 * Its newest bubble may carry the speaker's name on a tab ({@link NameTabs}), painted with its box, its name drawn as its
 * text is, and the bubble above it stands that much higher; with no tab, the bubbles keep the plain gap. When the tab moves
 * to another bubble, as a new line takes it, it goes onto it whole, its room with it, and that box widens to hold it while
 * the one it left narrows back, both eased. While one of an entity's bubbles carries the tab, vanilla's name tag over it is
 * hidden. An entity's anchor is above its head, or above its name tag when that shows; a point's is the point itself, as
 * the mod gave it; a block's is the middle of its top face, raised by the gap an entity's bubble keeps above its head.
 * Points and blocks need no entity, so they are drawn wherever the client is told of them, and take part in everything an
 * entity's bubbles do. A screen spot's bubbles are not drawn here: they belong to the HUD, where {@link ScreenBubbles}
 * draws them with this class's motion, look, cut text and drawing of what shows inside a box ({@link #body}), through a
 * {@link Surface} of its own.
 *
 * <p>Where bubbles of different speakers overlap on screen, the nearest speaker's stays in front: the others fade to
 * {@link Occlusion#FADED} while they overlap it, and are drawn before it and behind it (see {@link Occlusion}).
 *
 * <p>A bubble is depth-tested, so a block in front of it hides it, and the part behind a block shows faint: at most once a
 * tick, each speaker casts rays from the camera to its anchor and to the corners of its bubbles and replies
 * ({@link BlockSight}), and while one is blocked, with the player's "See through walls" off where the server allows
 * see-through, its bubbles and replies are drawn a second time through blocks, at {@link #FAINT_ALPHA} of their opacity,
 * eased in and out ({@link #submit}). With the option on, every bubble is drawn through blocks at full opacity instead, and
 * where the server forbids see-through, none is; either way, as no faint pass can show, no ray is cast. Through blocks an
 * item picture is drawn as its item's sprite ({@link #sprites}): with the option on every one, and in the faint pass only
 * one whose own middle a block hides, as a ray cast to it while its speaker is blocked finds.
 *
 * <p>A bubble that lies wholly outside the view, to the side of it, above or below, gets no render state, and so no
 * submit: all it may draw counts, its box, a skin's overhang and as far as its edge and motion reach
 * ({@link #outOfView(Painted, float, float, float, double, double, double, double, double)}). It is still moved, given its look
 * and stacked, and takes part in the overlap test, so its speaker's stack, ranks and fades are as they would be, and it
 * comes back into view where it would have been. Its look is asked for as a drawn bubble's is, so it stays kept; its
 * skin's texture slot is not, and goes back to the pool at the next tick, as any bubble's not drawn does
 * ({@link SkinTextures}).
 *
 * <p>Each bubble has a style of its own ({@link #style}): the player's, or a skin from a resource pack, which a pack's rule
 * or the line may ask for ({@link SkinChoice}). A skin paints its bubble as one image instead of rectangles, written into
 * a texture slot of the bubble's own only when its look changes ({@link SkinTextures}), and drawn as one quad under its
 * text: after the bubbles behind it, or, while a nearer speaker's bubble covers it, before those in front
 * ({@link #SKIN_TEXT_ORDER}, {@link #SKIN_BEHIND_ORDER}).
 *
 * <p>A speaker's replies hang from its anchor, in rows, and its stack stands on them: {@link ReplyLayout} lays them out and
 * draws each as a bubble of its own, through this class's look and paint, and {@link ReplyAim} keeps the one under the
 * crosshair, for the attack key. The room they take eases as it changes, and holds once they have gone while the next set
 * may be coming, so the stack doesn't drop between sets ({@link ReplyRoom}).
 */
public final class BubbleRenderer {
    /**
     * The world size of a font pixel at a bubble size of 1, in blocks, as on vanilla's name tags. The player's bubble size
     * scales it ({@link #pixel()}).
     */
    static final float PIXEL = 0.025f;
    /** The space between two stacked bubbles at rest, in font pixels; their edges and lasting motion widen it. */
    static final int STACK_GAP = 5;
    /** How far above the name tag attachment a bubble sits when the speaker's name tag shows, in blocks. */
    private static final double ABOVE_NAME_TAG = 0.5;
    /** How far above the name tag attachment a bubble sits otherwise, in blocks. */
    private static final double ABOVE_HEAD = 0.1;
    /** Below this opacity a bubble is not drawn, since the font treats near-zero alpha oddly. */
    static final float MIN_ALPHA = 0.02f;
    /** Below this scale on either axis a bubble or a glyph is too thin to see, and is not drawn. */
    private static final float MIN_SCALE = 1e-3f;
    /** How far a glyph may reach past a partly open box's inner area and still count as inside it: float error. */
    private static final float CLIP_SLACK = 1e-3f;
    /**
     * A bubble faces the camera, so it lies in the plane across the view through its anchor: one whose anchor is behind the
     * camera cannot show. This much behind, in blocks, is still kept, to be safe.
     */
    private static final double CULL_MARGIN = 0.1;
    /**
     * How far past the view's edges all a bubble may draw in its resting place may lie and the bubble still be drawn, in
     * perspective-divided camera space, where the view's top edge is at {@code tan(fov / 2)}
     * ({@link #outOfView(double, double, double, double, double, double, double)}), at a bubble size of 100% or less: room
     * for what isn't measured, such as the view's bobbing, motion to the side, and an arrival or a shout over moving or
     * growing a bubble. That motion is in font pixels, so over 100% the margin grows with the size ({@link #viewMargin}).
     */
    static final double VIEW_MARGIN = 0.1;
    /** A speaker whose anchor is nearer the camera plane than this, in blocks, takes no part in the overlap test. */
    static final double MIN_OVERLAP_DEPTH = 0.05;
    /**
     * How much nearer the camera an arriving or leaving bubble is drawn than its speaker's other bubbles, in blocks of
     * distance, and so at most as much in depth. At one depth every box is drawn before any text, so their text would show
     * over its box where it passes over them. Even off to the side of a wide view it is well beyond the text's lift off its
     * box in depth, and it is half the gap a bubble is pushed behind a nearer speaker's, in distance and in depth, so it
     * still stays behind those.
     */
    private static final double MOVING_PULL = Occlusion.DEPTH_GAP / 2;
    /** How far the text sits in front of the bubble's rectangles, in font pixels, so the two never z-fight. */
    private static final float TEXT_LIFT = 0.01f;
    /**
     * How far a reply's marks, the picked one's shade ({@link ReplyLayout}), sit in front of its box, in font pixels: half
     * the text's lift, so they never z-fight with the box they cover and stay behind the text.
     */
    private static final float MARK_LIFT = TEXT_LIFT / 2;
    /**
     * How far a letter effect's filled extra sits behind the text, in font pixels: a quarter of the text's lift, so it is
     * behind every letter and still in front of the box and a reply's marks, and z-fights with none of them.
     */
    private static final float FILL_DROP = TEXT_LIFT / 4;
    /**
     * How far a letter effect's glyph extra sits behind the text, in font pixels: an eighth of the text's lift, so the depth
     * test keeps it behind every letter, a translucent one too, and it is still in front of a filled extra, a reply's marks
     * and the box. A shadowed letter is drawn a little in front of its shadow ({@code Font.SHADOW_DEPTH}), further than this,
     * so an extra still shows over a neighbour's shadow, and the extra's own shadow stays behind the letters' shadows.
     */
    private static final float EXTRA_DROP = TEXT_LIFT / 8;
    /**
     * The submit order a skinned bubble's text and tab name go to while nothing nearer covers it. Its skin is one textured
     * quad, which the game draws after the text of its order, and text writes depth, so its letters would hide the skin
     * under them; in order 0 the skin is drawn after every other bubble's box and text, the farther ones it covers among
     * them, and its own text after it, here. Its pictures stay in order 0, drawn before the skin and in front of it; drawn
     * through blocks, as sprites, they go with its text.
     */
    private static final int SKIN_TEXT_ORDER = 1;
    /**
     * The submit order a skinned bubble's skin goes to while a nearer speaker's bubble covers it, by the overlap's target as
     * the push has it ({@link BubbleRenderState#behind}), not by its eased fade: before the boxes and text of order 0, its
     * own text with them, so a nearer bubble's see-through box shows it through. In order 0 the nearer box would be drawn
     * first and hide it.
     */
    private static final int SKIN_BEHIND_ORDER = -1;
    /**
     * How strongly the part of a bubble behind a block shows while the player's "See through walls" is off, as a factor on
     * its opacity, at its speaker's full {@link BubbleRenderState#faint}.
     */
    static final float FAINT_ALPHA = 0.4f;
    /** While thinking, one more dot shows every this many ticks: ".", "..", "...", and round again. */
    private static final int DOT_TICKS = 5;
    private static final String DOTS = "...";
    private static final FormattedCharSequence[] DOT_TEXTS = {
        FormattedCharSequence.forward(".", Style.EMPTY),
        FormattedCharSequence.forward("..", Style.EMPTY),
        FormattedCharSequence.forward("...", Style.EMPTY)};
    /** How a speaker's pack rule is looked up ({@link PackRule}): a constant, so a frame makes no function. */
    private static final BiFunction<Skins, Entity, Optional<Identifier>> RULE_FOR = Skins::ruleFor;
    /** Paints nothing, neither rectangles nor an image: for measuring a box without drawing it ({@link RestMetrics}). */
    static final BubblePainter NO_PAINT = new BubblePainter() {
        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
        }

        @Override
        public void image(int x, int y, int width, int height, int[] argb) {
        }
    };
    /**
     * Back to front by rank, so the speaker in front is submitted last. Each speaker's bubbles stay together, and its
     * arriving and leaving bubbles come after its others, so they are drawn in front of the neighbours they pass over (and
     * a little nearer, by {@link #MOVING_PULL}, so the neighbours' text stays behind them too). Otherwise the order holds:
     * the sort is stable.
     */
    private static final Comparator<Kept> SUBMIT_ORDER = (a, b) -> {
        int order = Integer.compare(b.rank, a.rank);
        if (order == 0) {
            order = Integer.compare(a.order, b.order);
        }
        return order != 0 ? order : Boolean.compare(a.moving, b.moving);
    };

    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The skins already warned about painting an image too big for a bubble: one warning each. */
    private static final Set<Identifier> TOO_BIG = ConcurrentHashMap.newKeySet();

    private static volatile List<BubbleRenderState> frame = List.of();
    /**
     * The world size of a font pixel that {@link #frame} was laid out at ({@link #pixel()}), which {@link #submit} draws it
     * at.
     */
    private static float framePixel = PIXEL;
    /** What is kept of each bubble while it lives; swapped with {@link #spare} each frame to drop the gone ones. */
    private static Map<ClientBubble, Kept> kept = new IdentityHashMap<>();
    private static Map<ClientBubble, Kept> spare = new IdentityHashMap<>();
    /** The bubbles drawn this frame, and the overlap test between them; both reused by {@link #extract}. */
    private static final List<Kept> DRAWN = new ArrayList<>();
    private static final Occlusion OCCLUSION = new Occlusion();
    /** This frame's speakers: those with bubbles, then those with only replies; reused by {@link #extract}. */
    private static final List<ClientSpeaker> OWNERS = new ArrayList<>();
    /**
     * What each speaker walked through in the last frame keeps of its sight through blocks ({@link BlockSight.Sight}). A
     * speaker that leaves, as its bubbles and replies go, it is dropped past the 256 kept, or its level is left, isn't
     * walked through, and is dropped at the end of the next frame's walk ({@link #extract}); all go on a frame with no
     * speakers, a new level and a disconnect.
     */
    private static final Map<ClientSpeaker, BlockSight.Sight> SIGHTS = new HashMap<>();
    /** How a speaker's sight is made, the first time it is walked through: a constant, so a frame makes no function. */
    private static final Function<ClientSpeaker, BlockSight.Sight> NEW_SIGHT = speaker -> new BlockSight.Sight();
    /** The walks through the speakers so far, which tell a sight walked through this frame ({@link BlockSight.Sight#walked}). */
    private static long walks;
    /**
     * The room under each speaker's bubbles that its replies take, held between sets ({@link ReplyRoom}): made as a speaker
     * shows a set, and moved on in every frame it is walked through, in view or not. As {@link #SIGHTS} are, a speaker's is
     * dropped at the end of the first walk it isn't walked through in, as when its bubbles and replies go, it is dropped
     * past the 256 kept or its level is left, and all go on a frame with no speakers, a new level and a disconnect. It is
     * dropped too once its hold has ended and it has eased to nothing ({@link ReplyRoom#idle}).
     */
    private static final Map<ClientSpeaker, ReplyRoom> ROOMS = new HashMap<>();
    /** The rooms walked through in this frame's walk and still easing or holding, which tell when to drop the others. */
    private static int roomsKept;
    /** A speaker's points to cast this frame, reused ({@link BlockSight#points}). */
    private static final List<Vec3> SIGHT_POINTS = new ArrayList<>(5);
    /** The pictures of a speaker to cast rays to, by their models, and their middles; reused ({@link #castPictures}). */
    private static final List<Object> PICTURES_CAST = new ArrayList<>(BlockSight.MAX_PICTURE_RAYS);
    private static final List<Vec3> PICTURE_MIDDLES = new ArrayList<>(BlockSight.MAX_PICTURE_RAYS);
    /** {@link Kept#hidden} for a line with no picture. */
    private static final boolean[] NO_PICTURES = new boolean[0];
    /** For tests: the time spent casting the speakers' points, by the wall clock, and the casts. */
    private static long sightNanos;
    private static long sightCasts;
    /**
     * The looks painted, shared by every bubble whose look is the same, the HUD's and the replies too, and keeping each
     * bubble's moving looks while it shows ({@link #look}).
     */
    private static final LookCache LOOKS = new LookCache();
    /**
     * The time spent in {@link #extract} and {@link #submit}, by the wall clock and, once a test turns it on, the render
     * thread's CPU time, and the frames submitted, for tests.
     */
    private static final WorkTimer RENDER_TIMING = new WorkTimer(false);
    private static long renderFrames;

    private BubbleRenderer() {}

    /**
     * Returns the world size of a font pixel of a bubble over a speaker or of a reply, at a scale of 1: a name tag's,
     * {@link #PIXEL}, times the player's bubble size. {@link #extract} reads it once a frame, and lays out and draws the
     * frame at it. A screen spot's bubbles don't use it: one of their font pixels is one GUI pixel.
     *
     * @return the size, in blocks
     */
    static float pixel() {
        return PIXEL * (float) BarksConfig.client().bubbleSize;
    }

    /**
     * Returns how far past the view's edges all a bubble may draw may lie and the bubble still be drawn, for a font pixel's
     * world size: {@link #VIEW_MARGIN} times the bubble size, at least 100%. The motion it makes room for is in font
     * pixels, so at 150% it reaches half as far again, and the margin does too; under 100% it stays as it is. It follows
     * the size {@link #pixel()} reads once a frame.
     *
     * @param pixel the world size of a font pixel at a scale of 1 this frame ({@link #pixel()}), in blocks
     * @return the margin, in perspective-divided camera space
     */
    static double viewMargin(float pixel) {
        return VIEW_MARGIN * Math.max(1f, pixel / PIXEL);
    }

    /**
     * What the renderer keeps of a bubble while it lives: where its text goes, the transform, poses, glyph positions,
     * colours, countdown texts and characters its letter effects swap in that it fills in each frame, what draws their
     * extras, its pictures, its look and its cut text, the metrics of the box its box opens to, how far its place in its
     * speaker's stack steps it back and how far its box has widened for its speaker's name tab, both eased, and how far it
     * is faded behind nearer speakers' bubbles.
     * Each frame the bubble is drawn, it also holds where the bubble is, until its render state is made.
     * {@link ScreenBubbles} keeps its own for the HUD's bubbles, which are never faded behind others.
     */
    static final class Kept {
        /** The bubble it is kept for. */
        final ClientBubble source;
        final TextLayout layout;
        final BubbleTransform transform = new BubbleTransform();
        final GlyphPose[] poses;
        /** Each glyph's holder of the character a letter effect draws in its place, set on each frame one asks for it. */
        final SwapText[] swaps;
        /** The width of each of {@link #swaps}' characters in its style, measured when either changes; -1 before. */
        final int[] swapWidths;
        /** What draws its letter effects' extras, with its own pool of characters. */
        final ExtrasView extras;
        final float[] glyphX;
        final float[] glyphY;
        /** Each picture glyph's item, by its index in the line; null for a letter, or an item that is gone. */
        final ItemPictures.@Nullable Shown[] shown;
        /** Each picture's model, the same objects as in {@link #shown}, for the render state. */
        final @Nullable ItemStackRenderState[] pictures;
        /**
         * Each picture glyph's: whether a block hid its middle when its speaker was last cast ({@link BlockSight.Sight#hides}),
         * by its index in the line; empty for a line with no picture.
         */
        final boolean[] hidden;
        /** Each glyph's colour this frame. */
        final int[] colors;
        /** The index in the line of each countdown glyph the wrap kept, in order; empty for a line with none. */
        final int[] countdowns;
        /** Each countdown glyph's text this frame, by its index in the line; null for every other glyph. */
        final @Nullable FormattedCharSequence[] labels;
        /** What each of {@link #labels} shows, before any scrambling; null for every other glyph. */
        final @Nullable String[] labelTexts;
        /** The whole ticks since the bubble showed that {@link #labels} were made at; -1 before the first time. */
        int labelsAt = -1;
        /** The cut text {@link #labels} were made for, whose styles they are drawn in. */
        @Nullable Text labelsCut;
        /**
         * The bubble's speaker name as its tab shows it, fitted in capitals or not as {@link #tabCapitals} says; null
         * until the bubble first carries its speaker's tab.
         */
        @Nullable String tabName;
        boolean tabCapitals;
        /** The width of {@link #tabName}, in font pixels. */
        int tabWidth;
        /**
         * How far its box has widened to hold its speaker's name tab, from 0 to 1, eased from 0 as the bubble takes the tab
         * and back to 0 once the tab moves off it ({@link StackStep#easeTab}).
         */
        final StackStep.Eased tabWiden = new StackStep.Eased();
        /** Whether it carried its speaker's name tab when it was last drawn, which keeps the tab on it until it moves. */
        boolean carriedTab;
        /** The size and strength its place in its speaker's stack steps it back to, eased as that place changes. */
        final StackStep.Eased stepSize = new StackStep.Eased();
        final StackStep.Eased stepStrength = new StackStep.Eased();
        /**
         * The line id of its speaker's newest bubble when it last stepped back, which tells a new line's arrival from other
         * changes ({@link StackStep#newestIsNew}); -1 before it first did.
         */
        int stepNewest = -1;
        @Nullable Painted look;
        /** The metrics of the box its box opens to, measured once while that box stays the same. */
        final RestMetrics rest = new RestMetrics();
        @Nullable Text text;
        /** The look a pack's rule gives its speaker, worked out once for each snapshot of the skins. */
        final PackRule rule = new PackRule();
        /**
         * The look asked of the bubble, a skin or what it fell to, whose image was too big for it, and the look it wears in
         * its place while that is asked ({@link #look}); both null while none was.
         */
        @Nullable BubbleStyle tooBig;
        @Nullable BubbleStyle instead;
        /** The occlusion factor, eased towards its target. */
        float occlusion = 1f;
        /** Whether its target was {@link Occlusion#FADED} last time, for the overlap test's margin. */
        boolean faded;
        /**
         * Whether it faded a farther speaker's bubble it overlapped in the last frame, as its near fade let it
         * ({@link Placement#nearOccludes}); true until its first frame.
         */
        boolean nearOccludes = true;
        /**
         * For a reply, whether its near fade let it be aimed at in the last frame ({@link Placement#aimable}); true until
         * its first frame. A line's bubble never reads it.
         */
        boolean nearAimable = true;
        /** When {@link #occlusion} was last eased, in client ticks with the partial tick; NaN before the first time. */
        double occlusionTime = Double.NaN;

        // This frame:
        /** The bubble's entry; null for a reply, which is no line. */
        SpeakerBubbles.@Nullable Entry<ClientBubble> entry;
        /** For a reply, its index in its set; -1 for a line's bubble. */
        int reply = -1;
        /** For a reply, its set; null for a line's bubble. */
        ClientReplies.@Nullable ReplySet replySet;
        /** The speaker whose bubble it is. */
        @Nullable ClientSpeaker owner;
        /** As {@link BubbleRenderState#anchor}. */
        @Nullable Vec3 anchor;
        /** The anchor's distance from the camera, in blocks. */
        double distance;
        /** Ticks since the bubble showed, with the partial tick. */
        float sinceShown;
        /**
         * Its opacity: its shape's and its motion's, in the world its distance fade's, for a line its far fade's
         * ({@link Placement#farAlpha}), its near fade's ({@link Placement#nearAlpha}), and its {@link #strength}. The fade
         * behind nearer speakers' bubbles is {@link #occlusion}, apart.
         */
        float alpha;
        /**
         * The strength it is drawn at for its place, as {@link BubbleRenderState#strength}: for a line its stack step's,
         * for a reply its dimming's ({@link ReplyLayout#strength}).
         */
        float strength = 1f;
        /** The shape's scale, and for a line times its stack step's size. */
        float scale;
        /**
         * How far the bubble may reach past its box up or down, for the gaps either side of it: its own pixels times its
         * shape's scale, as the stack's heights are.
         */
        float reach;
        int lift;
        int dots;
        /** How far a paused line's box has shrunk to its dots, from 0 to 1 ({@link SceneMotion#pauseShrink}). */
        float shrink;
        int showing;
        /** Whether it is arriving or leaving, so it may pass over its neighbours and is drawn in front of them. */
        boolean moving;
        /** The speaker's place in this frame's walk through the speakers, which keeps a speaker's bubbles together. */
        int order;
        /** The speaker's index in the overlap test, or -1 if it takes no part. */
        int speaker;
        /** The bubble's index in the overlap test, or -1. */
        int bubble;
        /** Whether the bubble's line holds a task mark; decided once, as its glyphs don't change. */
        final boolean tasks;
        /** The speaker's rank, 0 for the one in front (the nearest, give or take the ranking's hysteresis); -1 if it takes no part, so it is submitted last. */
        int rank;
        /**
         * Whether all it may draw in its resting place lies wholly outside the view
         * ({@link #outOfView(Painted, float, float, float, double, double, double, double, double)}), so it gets no
         * render state. It is still moved, stepped back, given its look and stacked, and takes part in the overlap test, so
         * it comes back where it would have been. Set as its speaker's bubbles are stacked ({@link #stack}); never for a
         * reply.
         */
        boolean outOfView;
        /**
         * How faint the part of it behind a block shows, its speaker's ({@link BlockSight.Sight#faint}), as
         * {@link BubbleRenderState#faint} has it when there is a pass for it.
         */
        float faint;

        /**
         * Measures the bubble's glyphs, once, with the font, for the layout: a letter or a label is a line tall, and a
         * picture as tall as its cell. Finds each picture's item, whose model is resolved later, and each countdown.
         */
        Kept(ClientBubble bubble, Font font) {
            source = bubble;
            List<List<Glyph<Style>>> rows = bubble.rows();
            int[][] advances = new int[rows.size()][];
            int[][] heights = new int[rows.size()][];
            for (int r = 0; r < rows.size(); r++) {
                List<Glyph<Style>> row = rows.get(r);
                advances[r] = new int[row.size()];
                heights[r] = new int[row.size()];
                for (int g = 0; g < row.size(); g++) {
                    advances[r][g] = ItemPictures.advance(font, row.get(g));
                    heights[r][g] = ItemPictures.cellHeight(row.get(g), font.lineHeight);
                }
            }
            List<Glyph<Style>> line = bubble.line().glyphs();
            layout = TextLayout.of(rows, line, advances, heights, font.lineHeight);
            poses = new GlyphPose[line.size()];
            swaps = new SwapText[line.size()];
            for (int i = 0; i < poses.length; i++) {
                poses[i] = new GlyphPose();
                swaps[i] = new SwapText();
            }
            swapWidths = new int[line.size()];
            Arrays.fill(swapWidths, -1);
            extras = new ExtrasView(font::width, font.lineHeight - 1);
            tasks = holdsTaskMark(line);
            glyphX = new float[line.size()];
            glyphY = new float[line.size()];
            colors = new int[line.size()];
            shown = new ItemPictures.Shown[line.size()];
            pictures = new ItemStackRenderState[line.size()];
            boolean pictured = false;
            for (int i = 0; i < shown.length; i++) {
                Picture picture = line.get(i).look().picture();
                shown[i] = picture == null ? null : ItemPictures.Shown.of(picture);
                pictures[i] = shown[i] == null ? null : shown[i].state();
                pictured |= pictures[i] != null;
            }
            hidden = pictured ? new boolean[line.size()] : NO_PICTURES;
            countdowns = IntStream.range(0, line.size())
                    .filter(i -> line.get(i).look().label() instanceof Label.Countdown && layout.row(i) >= 0)
                    .toArray();
            labels = new FormattedCharSequence[line.size()];
            labelTexts = new String[line.size()];
        }

        /** Takes which of its pictures a block hid from its speaker's sight ({@link #hidden}). */
        void takeHidden(BlockSight.Sight sight) {
            for (int i = 0; i < hidden.length; i++) {
                ItemStackRenderState picture = pictures[i];
                hidden[i] = picture != null && sight.hides(picture);
            }
        }

        /** Resolves the pictures' models: every one, for a new bubble, or else only those that animate, such as a clock. */
        void updatePictures(boolean all) {
            for (ItemPictures.Shown picture : shown) {
                if (picture != null && (all || picture.state().isAnimated())) {
                    picture.update();
                }
            }
        }

        Painted look() {
            return Objects.requireNonNull(look);
        }

        Text text() {
            return Objects.requireNonNull(text);
        }

        SpeakerBubbles.Entry<ClientBubble> entry() {
            return Objects.requireNonNull(entry);
        }

        Vec3 anchor() {
            return Objects.requireNonNull(anchor);
        }

        ClientSpeaker owner() {
            return Objects.requireNonNull(owner);
        }
    }

    /**
     * Reads every bubble the client shows into this frame's render states, and marks the entities one of whose bubbles
     * carries the name tab, whose name tags are then hidden from the next frame on ({@link NameTabs}).
     *
     * @param level       the client level
     * @param camera      the camera, already placed for this frame
     * @param partialTick the fraction of the next tick that has passed
     */
    public static void extract(ClientLevel level, Camera camera, float partialTick) {
        RENDER_TIMING.start();
        Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> speakers = ClientBubbles.all();
        Map<ClientBubble, Kept> previous = kept;
        Map<ClientBubble, Kept> current = spare;
        List<BubbleRenderState> states = new ArrayList<>();
        float pixel = pixel();
        if (!speakers.isEmpty() || !ClientReplies.all().isEmpty()) {
            extract(level, camera, partialTick, pixel, speakers, previous, current, states);
        } else {
            forgetRanks();
            SIGHTS.clear();
            ROOMS.clear();
            ReplyLayout.light(null, ReplyAim.settle(Minecraft.getInstance(), camera.position()));
        }
        previous.clear();
        spare = previous;
        kept = current;
        SkinTextures.shared().frame(); // the skinned bubbles not drawn give their texture slots back at the next tick
        framePixel = pixel;
        frame = List.copyOf(states);
        // The game read this frame's name tags before the bubbles, so the marks just made are read from the next frame on,
        // by its name tags and its anchors alike. It runs on a frame with no bubbles too, so an unmarked tag comes back.
        NameTabs.beginFrame();
        RENDER_TIMING.stop();
    }

    /**
     * Forgets the speakers' order, so those who come back after a quiet spell rank by distance alone, what they saw through
     * blocks and the room their replies took, gives every name tag the tabs hid back, and gives up every look kept
     * ({@link #clearLooks}).
     */
    public static void reset() {
        forgetRanks();
        SIGHTS.clear();
        ROOMS.clear();
        NameTabs.reset();
        clearLooks();
    }

    /**
     * Gives every name tag the tabs hid back, and forgets what the speakers saw through blocks and the room their replies
     * took, as a new level's entities may have the ids of the old one's, and gives up every look kept ({@link #clearLooks}).
     */
    public static void levelChanged() {
        NameTabs.reset();
        SIGHTS.clear();
        ROOMS.clear();
        clearLooks();
    }

    /**
     * Gives up every look kept for the bubbles ({@link LookCache#clear}): on a disconnect, a new level and a resource reload.
     * Runs between frames.
     */
    public static void clearLooks() {
        LOOKS.clear();
    }

    /** Solves a frame with no speakers: that is what empties the order that {@link Occlusion} keeps from the last solve. */
    private static void forgetRanks() {
        OCCLUSION.clear();
        OCCLUSION.solve();
    }

    /**
     * Reads every bubble into this frame's render states, as {@link #extract(ClientLevel, Camera, float)} says, for a frame
     * with speakers or replies to draw.
     *
     * @param pixel the world size of a font pixel this frame ({@link #pixel()}), which every place and rectangle is worked
     *              out at
     */
    private static void extract(ClientLevel level, Camera camera, float partialTick, float pixel,
                                Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> speakers, Map<ClientBubble, Kept> previous,
                                Map<ClientBubble, Kept> current, List<BubbleRenderState> states) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientConfig config = BarksConfig.client();
        Skins skins = Skins.current();
        KindColors kinds = config.kindColors;
        float darkness = (float) config.darkness;
        boolean allowed = ClientRules.allowSeeThrough();
        Font.DisplayMode mode = allowed && config.seeThroughWalls ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL;
        // With the option off where the server allows see-through, the part of a bubble behind a block shows faint, in a
        // pass of its own; with it on, the whole bubble is drawn through blocks, and where the server forbids it, nothing is.
        boolean faintPass = allowed && !config.seeThroughWalls;
        // The player's far fade, read once a frame: a speaker's bubbles fade as they get farther away, from the start to the
        // far opacity at the edge of each one's range.
        boolean farFade = config.distanceFade;
        double farStart = config.fadeStart;
        double farOpacity = config.farOpacity;
        long now = ClientBubbles.now();
        float clock = ClientBubbles.partialTick(partialTick); // the bubbles' own, which a frozen clock holds
        double time = now + (double) clock;
        Vec3 cameraPos = camera.position();
        Vector3fc forward = camera.forwardVector();
        Vector3fc up = camera.upVector();
        Vector3fc left = camera.leftVector();
        Quaternionf rotation = new Quaternionf(camera.rotation());
        // How far the view reaches up and across at a depth of 1, as the camera's projection has it: its field of view is
        // the height's, and the window's aspect widens it.
        double halfHeight = Math.tan(Math.toRadians(camera.getFov()) / 2);
        double halfWidth = halfHeight * minecraft.getWindow().getWidth() / minecraft.getWindow().getHeight();
        DRAWN.clear();
        OCCLUSION.clear();
        ReplyLayout.Frame replyFrame = ClientReplies.all().isEmpty() ? null : new ReplyLayout.Frame(minecraft.font, config,
                pixel, skins, now, clock, forward, up, left, previous, current, DRAWN, OCCLUSION);
        BlockSight.Clip clip = BlockSight.of(level, minecraft.options.getEffectiveRenderDistance());
        long walk = ++walks;
        roomsKept = 0;
        int order = 0;
        for (ClientSpeaker owner : owners(speakers)) {
            int speakerOrder = order++;
            // Its sight through blocks is eased first, towards what its rays found when last cast, drawn or not; once its
            // bubbles are stacked, they are cast again if due (see).
            BlockSight.Sight sight = SIGHTS.computeIfAbsent(owner, NEW_SIGHT);
            sight.walked = walk;
            sight.ease(time, config.reducedMotion);
            SpeakerBubbles<ClientBubble> shows = speakers.get(owner);
            List<SpeakerBubbles.Entry<ClientBubble>> entries = shows == null ? List.of() : shows.entries();
            for (SpeakerBubbles.Entry<ClientBubble> entry : entries) {
                Kept bubble = previous.get(entry.bubble());
                if (bubble != null) {
                    current.put(entry.bubble(), bubble); // kept while the bubble lives, drawn this frame or not
                }
            }
            ClientReplies.ReplySet replies = replyFrame == null ? null : ClientReplies.under(owner);
            if (replies != null) {
                replyFrame.keep(replies);
            }
            // The room its replies take under its bubbles, held between sets: moved on in every frame, drawn or not.
            ReplyRoom room = ROOMS.get(owner);
            if (room == null && replies != null) {
                room = new ReplyRoom();
                ROOMS.put(owner, room);
            }
            boolean typing = room != null && typing(entries, now, clock);
            // The speaker the player is talking with stays clear of the far fade.
            boolean fadesFar = farFade && !talkingWith(replies != null, room);
            Anchor anchor = anchor(minecraft, level, camera, owner, partialTick);
            // Whether the bubbles are drawn is measured from where the stack would stand with no tab hiding a name tag, so
            // it never hangs on the tag the speaker's own tab hides (see Anchor).
            Vec3 measured = anchor == null ? null : anchor.measured().subtract(cameraPos);
            if (anchor == null || dot(measured, forward) < -CULL_MARGIN) {
                // No anchor, or behind the camera, so its rows aren't laid out: its room moves on at their last height, so
                // it stands where it would when the speaker comes back into view.
                room(room, walk, 0, false, replies, typing, now, time, config.reducedMotion);
                continue;
            }
            double rangeDistance = measured.length();
            Vec3 relative = anchor.stands().subtract(cameraPos);
            double depth = dot(relative, forward);
            double distance = relative.length();
            int occluder = depth > MIN_OVERLAP_DEPTH ? OCCLUSION.addSpeaker(occlusionId(owner), distance, depth) : -1;
            int first = DRAWN.size();
            int count = entries.size();
            for (int i = 0; i < count; i++) {
                // Newest first, from the bottom up. The opacity comes first: a bubble too faint to see (fading in, or past
                // its own range) is neither painted nor stacked, nor given the tail or the tab.
                SpeakerBubbles.Entry<ClientBubble> entry = entries.get(count - 1 - i);
                ClientBubble shown = entry.bubble();
                ShapeTraits shape = ShapeTraits.of(shown.payload().shape());
                double range = range(shown, config);
                float fade = Placement.distanceAlpha(rangeDistance, range) * shape.alpha();
                if (fadesFar) {
                    fade *= Placement.farAlpha(rangeDistance, range, farStart, farOpacity);
                }
                if (fade < MIN_ALPHA) {
                    continue;
                }
                Kept bubble = current.get(shown);
                if (bubble == null) {
                    bubble = new Kept(shown, minecraft.font);
                    bubble.updatePictures(true);
                    current.put(shown, bubble);
                }
                float alpha = fade * move(bubble, entry, config.reducedMotion, now, clock);
                // Each one above the newest drawn steps back, and its strength counts towards whether it is seen.
                int age = DRAWN.size() - first;
                StackStep.step(bubble, age, age == 0 ? bubble : DRAWN.get(first), time, config.reducedMotion);
                bubble.strength = bubble.stepStrength.value();
                alpha *= bubble.strength;
                if (alpha < MIN_ALPHA) {
                    continue;
                }
                bubble.entry = entry;
                bubble.owner = owner;
                bubble.anchor = relative;
                bubble.distance = distance;
                bubble.alpha = alpha;
                bubble.scale = scale(shown, shape) * bubble.stepSize.value();
                bubble.order = speakerOrder;
                bubble.speaker = occluder;
                DRAWN.add(bubble);
            }
            int end = DRAWN.size();
            // Only the lowest drawn has a tail, and only one, the newest once its box is open, may carry the speaker's name
            // tab. An entity one of whose bubbles carries it is marked, so its name tag is hidden.
            Entity speaker = entity(level, owner);
            int tab = tabbedBubble(DRAWN.subList(first, end), config.nameTabs, speaker, minecraft.player);
            if (tab >= 0 && owner instanceof ClientSpeaker.OfEntity(int id)) {
                NameTabs.tabbed(id);
            }
            for (int i = first; i < end; i++) {
                Kept bubble = DRAWN.get(i);
                StackStep.easeTab(bubble, i - first == tab, DRAWN.get(first), time, config.reducedMotion);
                BubbleStyle style = style(bubble, speaker, skins, config);
                look(bubble, bubble.source, style, kinds, darkness, i == first, i - first == tab, config.reducedMotion,
                        minecraft.font, false, 0);
                bubble.reach = StackReach.of(bubble.source.emotion(), style, config.reducedMotion, bubble.look().height(),
                        bubble.source.motion().moves().customEdge(config.reducedMotion)) * bubble.scale;
            }
            // The replies hang from the anchor, and the bubbles stand on the room they take. They fade with the speaker's
            // bubbles, by the distance its bubbles are measured from.
            int rows = replies == null ? 0 : ReplyLayout.extract(replyFrame, replies, speaker, relative, distance,
                    rangeDistance, occluder, speakerOrder);
            int lift = room(room, walk, rows, true, replies, typing, now, time, config.reducedMotion);
            stack(first, end, lift, pixel, -dot(relative, left), dot(relative, up), depth, halfWidth, halfHeight);
            see(sight, clip, cameraPos, relative, first, pixel, left, up, now, faintPass);
        }
        if (SIGHTS.size() > OWNERS.size()) { // a speaker has left since the last frame
            SIGHTS.values().removeIf(sight -> sight.walked != walk);
        }
        if (ROOMS.size() > roomsKept) { // a speaker with a room has left since the last frame, or its room is idle
            ROOMS.values().removeIf(room -> room.walked != walk || room.idle());
        }
        ReplyLayout.light(replyFrame, ReplyAim.settle(minecraft, cameraPos));
        OCCLUSION.solve();
        for (Kept bubble : DRAWN) {
            float target = bubble.bubble >= 0 ? OCCLUSION.target(bubble.bubble) : 1f;
            bubble.faded = target < 1f;
            bubble.occlusion = Occlusion.ease(bubble.occlusion, target, bubble.occlusionTime, time, config.reducedMotion);
            bubble.occlusionTime = time;
            bubble.rank = bubble.speaker >= 0 ? OCCLUSION.rank(bubble.speaker) : -1;
        }
        // Submitted farthest speaker first: a nearer bubble's translucent box then blends over the farther ones it
        // overlaps, which are already drawn, and behind it in depth (pushed back if need be), so they never cover it. A
        // bubble out of view gets no render state, and so no submit, nor its skin a texture slot this frame.
        DRAWN.sort(SUBMIT_ORDER);
        for (Kept bubble : DRAWN) {
            if (!bubble.outOfView && bubble.alpha * bubble.occlusion >= MIN_ALPHA) {
                float push = bubble.bubble >= 0 ? OCCLUSION.push(bubble.bubble) : 1f;
                if (bubble.moving && bubble.bubble >= 0) {
                    // Drawn MOVING_PULL nearer than where it stands: the push scales its offset from the camera, so this
                    // takes exactly that off its distance and at most that off its depth. It is then in front of its
                    // speaker's other bubbles, and still behind a nearer speaker's.
                    push -= (float) (MOVING_PULL / bubble.distance);
                }
                bubble.updatePictures(false);
                GlyphColors.frame(bubble.text(), bubble.sinceShown, bubble.colors);
                letterEffects(bubble, minecraft.font);
                labels(bubble, minecraft.font);
                states.add(state(bubble, push, rotation, mode, faintPass ? bubble.faint : 0f));
            }
        }
        DRAWN.clear();
    }

    /**
     * Returns which of a speaker's bubbles drawn this frame carries the speaker's name on a tab, if one does, and remembers
     * it on each of them for the next frame ({@link Kept#carriedTab}). Both rules are {@link NameTabs}'s: which bubble may
     * carry it ({@link NameTabs#tabSource}), the newest once its box is open, and whether its line's name shows, which it
     * doesn't when vanilla hides the speaker's name from the player ({@link NameTabs#hidesName}).
     *
     * @param drawn      the speaker's bubbles drawn this frame, newest first, each moved for this frame; never a reply,
     *                   which is no line of the speaker's
     * @param nameTabsOn the player's Name Tabs option
     * @param entity     the speaking entity, or null for a speaker that is none
     * @param viewer     the player, or null when there is none
     * @return the index in {@code drawn} of the bubble that gets the tab, or -1 for none
     */
    static int tabbedBubble(List<Kept> drawn, boolean nameTabsOn, @Nullable Entity entity, @Nullable Player viewer) {
        int count = drawn.size();
        int carried = -1;
        for (int i = 0; i < count && carried < 0; i++) {
            if (drawn.get(i).carriedTab) {
                carried = i;
            }
        }
        BubbleTransform newest = count == 0 ? null : drawn.getFirst().transform;
        int source = NameTabs.tabSource(count, newest != null
                && BubbleBox.open(newest.widthOpen, newest.heightOpen, newest.bodyHidden), carried);
        ShowBarkPayload line = source < 0 ? null : drawn.get(source).source.payload();
        int tab = line != null && NameTabs.shows(nameTabsOn, line.speakerName(), line.ownName(),
                NameTabs.playerOrCustomNamed(entity), NameTabs.hidesName(entity, viewer)) ? source : -1;
        for (int i = 0; i < count; i++) {
            drawn.get(i).carriedTab = i == tab;
        }
        return tab;
    }

    /** The entity a speaker is, or null for a speaker that is no entity, or one the client doesn't have. */
    private static @Nullable Entity entity(ClientLevel level, ClientSpeaker speaker) {
        return speaker instanceof ClientSpeaker.OfEntity(int id) ? level.getEntity(id) : null;
    }

    /**
     * Returns the look a bubble wears this frame ({@link SkinChoice#styleFor}): a pack's rule for its speaker, the skin its
     * line asks for, or the player's own pick. A reply's line is the one it hangs under, whose skin it was given when it
     * showed ({@link ClientReplies}). The rule is looked up once for each snapshot of the skins and kept with the bubble,
     * as a bubble's speaker never changes, so a frame looks nothing up but the skins' maps.
     *
     * @param bubble  what is kept of the bubble
     * @param speaker the speaking entity, or null for a speaker that is none
     * @param skins   the current skins
     * @param config  the player's config
     * @return the look, a built-in style or a skin's
     */
    static BubbleStyle style(Kept bubble, @Nullable Entity speaker, Skins skins, ClientConfig config) {
        return SkinChoice.styleFor(skins, config, bubble.rule.of(skins, speaker, RULE_FOR),
                bubble.source.payload().skin());
    }

    /**
     * The look a pack's rule gives a bubble's speaker ({@link Skins#ruleFor}), kept with the bubble and looked up again
     * only when the skins are a new snapshot ({@link Skins#generation}), as on a resource reload: a bubble's speaker never
     * changes, so a frame looks nothing up.
     */
    static final class PackRule {
        private Optional<Identifier> look = Optional.empty();
        /** The {@link Skins#generation} {@link #look} was looked up in; -1 before the first time. */
        private long generation = -1;

        /**
         * Returns the look the skins' rules give a speaker, looked up only if the skins are another snapshot than last
         * time.
         *
         * @param skins   the current skins
         * @param speaker the speaker, or null for a speaker that is no entity, which no rule holds
         * @param lookUp  how a rule is looked up: {@link Skins#ruleFor}, or a fake in tests
         * @param <S>     the speaker's type
         * @return the rule's look, or none
         */
        <S> Optional<Identifier> of(Skins skins, @Nullable S speaker, BiFunction<Skins, S, Optional<Identifier>> lookUp) {
            if (generation != skins.generation()) {
                look = speaker == null ? Optional.empty() : lookUp.apply(skins, speaker);
                generation = skins.generation();
            }
            return look;
        }
    }

    /** This frame's speakers: every one with bubbles, then every one with only replies showing, as a speaker has one set. */
    private static List<ClientSpeaker> owners(Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> speakers) {
        OWNERS.clear();
        OWNERS.addAll(speakers.keySet());
        for (ClientReplies.ReplySet set : ClientReplies.all().values()) {
            if (!speakers.containsKey(set.speaker())) {
                OWNERS.add(set.speaker());
            }
        }
        return OWNERS;
    }

    /**
     * Moves a speaker's room under its bubbles on for this frame ({@link ReplyRoom}), as walked through in this walk, and
     * returns the room, which its lowest bubble stands on.
     *
     * @param room          the speaker's room; null for a speaker that shows no set and holds no room
     * @param walk          this frame's walk through the speakers
     * @param rows          its set's rows' height laid out this frame, in font pixels; ignored unless {@code laidOut} and
     *                      with a set
     * @param laidOut       whether its rows were laid out this frame: false while it is behind the camera or has no anchor,
     *                      when its room moves on at the rows last laid out
     * @param replies       its set; null for none
     * @param typing        whether it has a line typing ({@link #typing})
     * @param now           the client tick the bubbles are drawn at
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps the room's changes
     * @return the room, in whole font pixels, as a lift is; 0 with no room
     */
    private static int room(@Nullable ReplyRoom room, long walk, int rows, boolean laidOut,
                            ClientReplies.@Nullable ReplySet replies, boolean typing, long now, double time,
                            boolean reducedMotion) {
        if (room == null) {
            return 0;
        }
        room.walked = walk;
        int lift = Math.round(room.update(rows, laidOut, replies, typing, now, time, reducedMotion));
        if (!room.idle()) {
            roomsKept++;
        }
        return lift;
    }

    /**
     * Returns whether a speaker has a line typing, as its room's hold asks ({@link ReplyRoom}): one of its bubbles whose line
     * types on ({@link #typing(BubbleTimeline, int, int)}), by its clock ({@link ClientBubble#typed}). It goes by the
     * line's clock under reduced motion too, where the text shows whole at once, so the room holds the same.
     *
     * @param entries the speaker's bubbles
     * @param now     the client tick the bubbles are drawn at
     * @param clock   the bubbles' partial tick
     * @return whether one is typing
     */
    static boolean typing(List<SpeakerBubbles.Entry<ClientBubble>> entries, long now, float clock) {
        for (SpeakerBubbles.Entry<ClientBubble> entry : entries) {
            BubbleTimeline timeline = entry.timeline();
            ClientBubble shown = entry.bubble();
            if (typing(timeline, shown.typed(timeline, now, clock), shown.line().glyphs().size())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a line types on: it has typed fewer of its glyphs than it has, and its typing was neither cut nor
     * stilled ({@link BubbleTimeline#stopped}), so it will type more. A line yet to type, arriving or thinking first, types
     * on, and so does one paused, or waiting at its marker for a cut.
     *
     * @param timeline the line's bubble's timeline
     * @param typed    how many of its glyphs have typed ({@link ClientBubble#typed})
     * @param glyphs   how many glyphs it has
     * @return whether it types on
     */
    static boolean typing(BubbleTimeline timeline, int typed, int glyphs) {
        return !timeline.stopped() && typed < glyphs;
    }

    /**
     * Works out what a bubble does at this moment: fills in its transform and its glyphs' poses, and keeps how many glyphs
     * show, how many thinking dots, and whether it is arriving or leaving.
     *
     * <p>A scene's line whose timing changed ({@link BubbleTimeline#plain()} no longer) shows its glyphs by its own clock and
     * as far as it has typed: the dots show while it is paused, and none once it is cut. A scene's reactions then add their
     * moves ({@link SceneMotion}): a flinch, a shout over's grow as it arrives, and a knock.
     *
     * @return the transform's opacity, from 0 to 1
     */
    static float move(Kept bubble, SpeakerBubbles.Entry<ClientBubble> entry, boolean reducedMotion, long now,
                      float partialTick) {
        ClientBubble shown = entry.bubble();
        BubbleTimeline timeline = entry.timeline();
        float sinceShown = now - timeline.start() + partialTick;
        float leave = timeline.leaveProgress(now, partialTick);
        BubbleTransform transform = bubble.transform;
        bubble.sinceShown = sinceShown;
        if (timeline.plain()) {
            bubble.showing = shown.motion().frame(sinceShown, leave, timeline.quickLeave(), reducedMotion, shown.seed(),
                    transform, bubble.poses);
        } else {
            // A cut line's glyphs are those it had typed, and its dash: all show by its clock.
            int typed = reducedMotion || timeline.wasCut() ? shown.line().glyphs().size()
                    : shown.typed(timeline, now, partialTick);
            bubble.showing = shown.motion().frame(sinceShown, timeline.lineTicks(now, partialTick), typed, leave,
                    timeline.quickLeave(), reducedMotion, shown.seed(), transform, bubble.poses);
        }
        bubble.shrink = 0;
        if (timeline.paused(now)) {
            bubble.dots = 1 + ((int) (now - timeline.pausedSince()) / DOT_TICKS) % DOTS.length();
            bubble.shrink = SceneMotion.pauseShrink(now - timeline.pausedSince() + partialTick,
                    timeline.untilResume(now, partialTick), reducedMotion);
        } else {
            // The dots show while a line that thinks first has typed nothing yet, inside the arriving bubble.
            bubble.dots = thinks(shown) && !timeline.wasCut() && bubble.showing == 0
                    && now - timeline.typingStart() + partialTick < 0 ? 1 + ((int) sinceShown / DOT_TICKS) % DOTS.length() : 0;
        }
        if (timeline.flinched()) {
            SceneMotion.flinch(transform, now - timeline.flinchedAt() + partialTick, timeline.away(), reducedMotion);
        }
        if (shown.startsWith(SceneCue.SHOUT_OVER)) {
            SceneMotion.grow(transform, sinceShown, reducedMotion);
        }
        if (timeline.knocked()) {
            SceneMotion.knock(transform, now - timeline.knockedAt() + partialTick, timeline.away(), reducedMotion);
        }
        bubble.moving = sinceShown < arrivalTicks(shown, reducedMotion) || leave > 0;
        return Easing.c01(transform.alpha);
    }

    /**
     * How long a bubble takes to arrive, in ticks, as its motion draws it ({@link LineMotion#arrivalTicks}): a custom
     * arrival's while it runs, else its emotion's, or the fade in under reduced motion.
     */
    static int arrivalTicks(ClientBubble bubble, boolean reducedMotion) {
        return bubble.motion().arrivalTicks(reducedMotion);
    }

    /** The scale a bubble's shape is drawn at, made smaller for a scene's aside. */
    static float scale(ClientBubble bubble, ShapeTraits shape) {
        return bubble.aside() ? shape.scale() * SceneMotion.ASIDE_SCALE : shape.scale();
    }

    /**
     * Lays the bubble's text out at its letters' current sizes and makes its look: the box for that size, the transform's
     * opening and the emotion's edge, with its speaker's name tab and lit if asked, at the frame of a skin's art it is at.
     * The look is the one kept for all that ({@link LookCache}), shared by every bubble whose look is the same, and is
     * painted only when none is kept: within the looks' memory budget, once for each picture a moving edge or a skin's
     * frames show, not each tick, once for each whole-pixel size an opening box passes through, not each frame, and once
     * for a crowd saying the same line at the same moment. The box it opens to is measured once for the bubble
     * ({@link Kept#rest}). It is asked for on every frame the bubble is stacked, out of view too, as its place in the stack
     * and whether it is in view are measured by it, so the looks showing, and those out of view for now, are the last to be
     * given up. The text is cut again only if the style, the motion setting or the kinds' colours changed, and the tab's
     * name fitted again only if the style's capitals did. The tab is whole, its name with it, and the box widened to hold
     * it as far as {@link StackStep#easeTab} has eased. A box the tab has moved off has neither the tab nor its room, and
     * narrows back to its own width as far as that has eased. A reply, whose {@link Kept#reply} is set, is painted as one:
     * in a skin, in its reply art.
     *
     * <p>A skin whose image would be too big for the bubble is painted in the player's own style in its place
     * ({@link #paint}): from then on, while that skin is asked of it, the bubble wears that style, its text cut in it too,
     * and the skin isn't tried again.
     *
     * @param style the look asked of the bubble this frame ({@link #style})
     * @param tail  whether the box has a tail: the lowest of its speaker's bubbles drawn
     * @param tab   whether the box carries its line's speaker name on a tab, as {@link #tabbedBubble} says: the newest of
     *              its speaker's bubbles drawn once its box is open; its {@link Kept#tabWiden} eased for it this frame;
     *              never a reply
     * @param lit   whether the box is lit, its band 1 in gold, as the reply aimed at is when the player may pick it
     *              ({@link ReplyLayout#light}); never a line's bubble
     * @param shade the colour of a shade over the box, as the picked reply has ({@link ReplyLayout#shade}); 0 for none
     */
    static void look(Kept bubble, ClientBubble shown, BubbleStyle asked, KindColors kinds, float darkness,
                     boolean tail, boolean tab, boolean reducedMotion, Font font, boolean lit, int shade) {
        BubbleStyle style = asked == bubble.tooBig && bubble.instead != null ? bubble.instead : asked;
        if (bubble.text == null || !bubble.text.matches(style, reducedMotion, kinds)) {
            bubble.text = cut(font, style, reducedMotion, kinds, shown, bubble.layout);
        }
        TextLayout.Size size = bubble.layout.measure(bubble.poses);
        // A bubble that thinks first is wide enough for the dots from the start, and one paused while they show.
        int textWidth = thinks(shown) || bubble.dots > 0 ? Math.max(size.width(), bubble.text().dotsWidth()) : size.width();
        int textHeight = size.height();
        if (bubble.shrink > 0) {
            // A paused line's box shrinks towards its dots, a row tall, and grows back before it types on.
            textWidth = Math.round(Easing.lerp(textWidth, bubble.text().dotsWidth(), bubble.shrink));
            textHeight = Math.round(Easing.lerp(textHeight, bubble.text().lineHeight() - 1, bubble.shrink));
        }
        BubbleTransform transform = bubble.transform;
        BarkEdge edge = shown.emotion().edge();
        CustomEdge customEdge = shown.motion().moves().customEdge(reducedMotion);
        String tabName = tab ? tabName(bubble, style, font) : null;
        // The tab is whole from the start, and leaves at once; only the box's widening to hold it eases, both ways. A box
        // the tab has left keeps its width only while it narrows back; then it says no tab, and 1, as a box that never had
        // one, so its look isn't painted again.
        boolean gone = !tab && bubble.tabName != null && bubble.tabWiden.value() > 0f;
        BubbleBox box = new BubbleBox(textWidth, textHeight, shown.payload().shape(), tail, shown.payload().tint(), darkness,
                edge, BubbleBox.edgeFrame(edge, customEdge, bubble.sinceShown, reducedMotion), transform.widthOpen,
                transform.heightOpen, transform.tailReveal, transform.bodyHidden, tab || gone ? bubble.tabWidth : 0,
                tab || gone ? bubble.tabWiden.value() : 1f, lit, gone, artFrame(style, bubble.sinceShown, reducedMotion),
                customEdge);
        boolean centred = centresRows(style, bubble.tasks);
        boolean reply = bubble.reply >= 0;
        Painted look = lookFor(LOOKS, bubble.rest, style, box, centred, reply, shade, tabName);
        if (look.style() != style) {
            // too big for the skin: the bubble wears what it was painted in instead, made again wholly in that
            bubble.tooBig = asked;
            bubble.instead = look.style();
            look(bubble, shown, asked, kinds, darkness, tail, tab, reducedMotion, font, lit, shade);
            return;
        }
        bubble.look = look;
        bubble.layout.place(bubble.poses, look.textX(), look.textY(), look.centredText(), textWidth, bubble.glyphX,
                bubble.glyphY);
    }

    /**
     * Returns a bubble's look: the one kept for what it is painted from ({@link LookCache#key}), or else painted, with the
     * metrics of the box it opens to taken from {@code rest} ({@link #paint}), and kept.
     *
     * @param looks   the looks kept
     * @param rest    the bubble's own metrics of the box it opens to, measured once for it
     * @param style   the look's style
     * @param box     what the style draws around the text
     * @param centred whether the text's rows are centred
     * @param reply   whether the box is a reply's
     * @param shade   the colour of a shade over the box; 0 for none
     * @param tabName the name on the box's tab, or null for none
     * @return the look
     */
    static Painted lookFor(LookCache looks, RestMetrics rest, BubbleStyle style, BubbleBox box, boolean centred,
                           boolean reply, int shade, @Nullable String tabName) {
        return looks.get(LookCache.key(style, box, centred, reply, shade, tabName),
                () -> paint(style, box, centred, reply, shade, tabName, rest));
    }

    /**
     * A bubble's metrics of the box its box opens to ({@link #atRest}), which {@link #paint} reads while the box opens or
     * closes, to keep its text in place, and while it doesn't show its tab or a skin's art above it yet, for the room they
     * take. They are measured by painting that box with nothing painted ({@link #NO_PAINT}), once for the bubble while
     * that box, its style and whether it is a reply stay the same, and not again at each look painted as the box opens.
     */
    static final class RestMetrics {
        private @Nullable BubbleStyle style;
        private boolean reply;
        private @Nullable BubbleBox box;
        private @Nullable BubbleMetrics metrics;

        /**
         * Returns the metrics of the box {@code box} opens to in {@code style}, measured again only when that box, the style
         * or whether it is a reply changed since they were last measured.
         *
         * @param style the look's style
         * @param box   the box, at any moment of its opening
         * @param reply whether the box is a reply's, which a skin paints in its reply art
         * @return the metrics
         */
        BubbleMetrics of(BubbleStyle style, BubbleBox box, boolean reply) {
            BubbleBox rest = atRest(box);
            if (metrics == null || this.style != style || this.reply != reply || !rest.equals(this.box)) {
                metrics = paintBox(style, rest, reply, 0, NO_PAINT);
                this.style = style;
                this.reply = reply;
                this.box = rest;
            }
            return metrics;
        }
    }

    /**
     * The bubble's line's speaker name as its tab shows it in a style: fitted to {@link TabNames#MAX_WIDTH}, in capitals if
     * the style writes names so, and measured as it is drawn, in no style of its own. It is fitted once, and again only when
     * the style's capitals change.
     */
    private static String tabName(Kept bubble, BubbleStyle style, Font font) {
        boolean capitals = style.tab().capitals();
        if (bubble.tabName == null || bubble.tabCapitals != capitals) {
            ToIntFunction<String> width = text -> font.width(FormattedCharSequence.forward(text, Style.EMPTY));
            String fitted = TabNames.fit(bubble.source.payload().speakerName().getString(), capitals, width,
                    TabNames.MAX_WIDTH);
            bubble.tabName = fitted;
            bubble.tabCapitals = capitals;
            bubble.tabWidth = width.applyAsInt(fitted);
        }
        return bubble.tabName;
    }

    /** Whether a line thinks before it types, so it shows the dots first. */
    private static boolean thinks(ClientBubble bubble) {
        return bubble.payload().thinkingTicks() > 0;
    }

    /**
     * Which frame of a skin's art a bubble shows: the whole frames since it showed, each its skin's {@code frame_time}
     * ticks long, taken round the skin's frames, for a skin in frames. 0 for a skin of one frame or none, for a built-in
     * style and under reduced motion, so such a look is painted again only when its box changes, not on every frame tick.
     */
    static int artFrame(BubbleStyle style, float sinceShown, boolean reducedMotion) {
        if (reducedMotion || !(style instanceof SkinStyle skin)) {
            return 0;
        }
        Optional<SkinSpec.Animation> animation = skin.skin().spec().animation();
        if (animation.isEmpty()) {
            return 0;
        }
        return Math.floorMod((int) (sinceShown / animation.get().frameTime()), animation.get().frames());
    }

    /**
     * Stacks a speaker's bubbles drawn this frame, from {@code first} to {@code end}, on the room its replies take, and adds
     * each to the overlap test as its rectangle in perspective-divided camera space: its whole box, tail and name tab
     * included, and a skin's art above the box, as far up as its look's top ({@link Painted#top}, {@link #stackHeight}),
     * at its scale (its shape's, stepped back for its place), in its resting place. The
     * transform's shift and scaling don't count, so motion never pushes other bubbles, and nor does the tab's showing once
     * its box has opened: its room is kept from the start, and holds while its box widens. When the tab moves to a new
     * line, its room moves with it in the same frame, so the bubbles above rise only as a new line raises them. The gaps
     * make room for the edges and lasting motion of the bubbles either side. A bubble knocked aside by a shout over is on
     * its way out, and takes no part in the overlap test, so it never fades the shout that knocked it.
     *
     * <p>Once it has its place, each bubble fades out as the camera comes near its middle, halfway up its rectangle over
     * its anchor, between {@link Placement#LINE_NEAR_FULL} and {@link Placement#LINE_NEAR_GONE}
     * ({@link Placement#nearAlpha}), so up close it never fills the view. Its opacity takes the fade, so its faint pass,
     * its pictures and its sprites fade with it, and one faded out is left out by the opacity test that draws the bubbles:
     * the stack stands as it would without the fade, and nothing above it moves. One faded to under
     * {@link Placement#NEAR_OCCLUDES_DOWN} still takes part in the overlap test, where a nearer speaker's bubble may fade
     * it, but fades no farther speaker's bubble until it is back over {@link Placement#NEAR_OCCLUDES_UP}
     * ({@link Placement#nearOccludes}, kept by each bubble): up close, its rectangle covers much of the view, and would
     * fade every bubble behind it while showing little of itself.
     *
     * <p>A bubble that lies wholly outside the view, past its margin ({@link #viewMargin}), by all it may draw and not
     * its rectangle alone ({@link #outOfView(Painted, float, float, float, double, double, double, double, double)}),
     * is marked out of view ({@link Kept#outOfView}), a knocked one too; one whose speaker takes no part in the overlap
     * test, its anchor too near the camera plane to measure, never is. Everything else here is done for it all the
     * same, so its stack, its rank and its fade are as they would be, and nothing jumps when it comes back into view.
     *
     * @param first      the index in {@link #DRAWN} of the speaker's lowest bubble
     * @param end        the index in {@link #DRAWN} after its highest
     * @param room       how far above the anchor its lowest bubble sits, over its replies, in font pixels, as its
     *                   {@link ReplyRoom} stands: 0 for none
     * @param pixel      the world size of a font pixel this frame ({@link #pixel()}), in blocks
     * @param across     the anchor's offset to the right of the view, in blocks
     * @param upward     the anchor's offset up the view, in blocks
     * @param depth      the anchor's depth along the view, in blocks
     * @param halfWidth  how far the view reaches to either side at a depth of 1
     *                   ({@link #outOfView(Painted, float, float, float, double, double, double, double, double)})
     * @param halfHeight how far it reaches up and down at a depth of 1
     */
    private static void stack(int first, int end, int room, float pixel, double across, double upward, double depth,
                              double halfWidth, double halfHeight) {
        int count = end - first;
        int[] heights = new int[count];
        int[] gaps = new int[Math.max(0, count - 1)];
        for (int i = 0; i < count; i++) {
            Kept bubble = DRAWN.get(first + i);
            heights[i] = stackHeight(bubble.look(), bubble.scale);
            if (i > 0) {
                gaps[i - 1] = StackReach.gap(STACK_GAP, DRAWN.get(first + i - 1).reach, bubble.reach);
            }
        }
        int[] lifts = Placement.stackOffsets(heights, gaps);
        for (int i = 0; i < count; i++) {
            Kept bubble = DRAWN.get(first + i);
            bubble.lift = lifts[i] + room;
            bubble.bubble = -1;
            bubble.outOfView = false;
            Painted look = bubble.look();
            double bottom = upward + bubble.lift * pixel;
            double top = bottom + (look.bottom() - look.top()) * bubble.scale * pixel;
            // Faded as the camera comes near its middle, halfway up its rectangle over the anchor, once it has its place:
            // the stack stands as it would, and one faded out is left out by the opacity test that draws the bubbles.
            double middle = (bottom + top) / 2;
            float near = Placement.nearAlpha(Math.sqrt(across * across + middle * middle + depth * depth),
                    Placement.LINE_NEAR_FULL, Placement.LINE_NEAR_GONE);
            bubble.alpha *= near;
            bubble.nearOccludes = Placement.nearOccludes(near, bubble.nearOccludes);
            if (bubble.speaker < 0) {
                continue; // its anchor is too near the camera plane to measure: drawn
            }
            double left = across - (look.tipX() + 0.5) * bubble.scale * pixel; // the tail tip is over the anchor
            double right = left + look.width() * bubble.scale * pixel;
            boolean knocked = bubble.entry().timeline().knocked();
            // as far as its edge and lasting motion reach past its box, and a knock may push it
            float reach = bubble.reach + (knocked ? SceneMotion.KNOCK_REACH * bubble.scale : 0f);
            bubble.outOfView = outOfView(look, bubble.scale, reach, pixel, across, bottom, depth, halfWidth, halfHeight);
            if (!knocked) {
                float margin = (float) (pixel * bubble.scale / depth); // a font pixel at the bubble's scale
                bubble.bubble = OCCLUSION.addBubble(bubble.speaker,
                        (float) (left / depth), (float) (bottom / depth),
                        (float) (right / depth), (float) (top / depth), margin, bubble.faded,
                        bubble.nearOccludes);
            }
        }
    }

    /**
     * Casts a speaker's points through blocks again ({@link BlockSight}), while a faint pass can show, if they are due, on a
     * tick of the bubbles' clock they weren't cast on, and if any of its bubbles or replies drawn this frame is in view;
     * while none can show, with the option on or where the server forbids see-through, it casts nothing, and its sight is
     * forgotten ({@link BlockSight.Sight#forget}), so none of its bubbles is faint or has a picture hidden, and the first
     * cast once one can show snaps to what it finds. Then it gives each of those bubbles and replies its
     * speaker's faint. The points are its anchor, then the corners of the rectangle that covers its bubbles and replies drawn
     * this frame, each where it stands at rest in the stack and the overlap test ({@link #stack}, {@link ReplyLayout}): its
     * whole box, tail, name tab and a skin's art above it, at its scale, at the anchor's depth.
     *
     * <p>While the points are blocked, and the faint pass may draw, a ray is cast to the middle of each picture that shows
     * in those of its bubbles and replies in view, at most {@link BlockSight#MAX_PICTURE_RAYS} of them, placed as the points
     * are ({@link #castPictures}), and the pictures it finds hidden are kept with the speaker's sight; then each of its
     * bubbles and replies takes which of its pictures are hidden ({@link Kept#takeHidden}). While the points aren't
     * blocked, no picture is hidden.
     *
     * <p>A speaker none of whose bubbles is in view, and with no replies showing, casts nothing, as it draws nothing a ray
     * would tell about. Its last cast holds, and its faint eases on towards it ({@link BlockSight.Sight#ease}), so it comes
     * back into view as faint as it would have been, casts again on that frame, and eases from there towards what it finds.
     * Replies are never out of view, so a speaker casts while its replies show, its bubbles in view or not.
     *
     * @param sight    the speaker's sight, already eased this frame
     * @param clip     what blocks a ray: the level's blocks
     * @param camera   the camera's place in the level
     * @param relative the speaker's anchor, relative to the camera
     * @param first    the index in {@link #DRAWN} of the speaker's lowest bubble; its bubbles, then its replies, run to the
     *                 end of the list
     * @param pixel    the world size of a font pixel this frame ({@link #pixel()}), in blocks
     * @param left     the camera's left axis
     * @param up       the camera's up axis
     * @param now       the bubbles' tick
     * @param faintPass whether the part of a bubble behind a block is drawn faint this frame: the player's option off where
     *                  the server allows see-through, so the faint pass may draw the pictures a block hides
     */
    private static void see(BlockSight.Sight sight, BlockSight.Clip clip, Vec3 camera, Vec3 relative, int first, float pixel,
                            Vector3fc left, Vector3fc up, long now, boolean faintPass) {
        int end = DRAWN.size();
        if (!faintPass) {
            sight.forget();
        } else if (sight.due(now) && anyInView(first, end)) {
            double across = -dot(relative, left);
            double x0 = Double.POSITIVE_INFINITY;
            double y0 = Double.POSITIVE_INFINITY;
            double x1 = Double.NEGATIVE_INFINITY;
            double y1 = Double.NEGATIVE_INFINITY;
            for (int i = first; i < end; i++) {
                Kept bubble = DRAWN.get(i);
                Painted look = bubble.look();
                double scaled = bubble.scale * pixel;
                // A reply's tail tip, where it would be, stands across the view from its speaker's anchor; a bubble's is on it.
                double x = -dot(bubble.anchor(), left) - across - (look.tipX() + 0.5) * scaled;
                double y = bubble.lift * pixel;
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                x1 = Math.max(x1, x + look.width() * scaled);
                y1 = Math.max(y1, y + (look.bottom() - look.top()) * scaled);
            }
            SIGHT_POINTS.clear();
            Vec3 anchor = camera.add(relative);
            BlockSight.points(anchor, x0, y0, x1, y1, left, up, SIGHT_POINTS);
            long start = System.nanoTime();
            boolean blocked = BlockSight.anyBlocked(camera, SIGHT_POINTS, clip);
            sight.cast(blocked, now);
            if (blocked && faintPass) {
                castPictures(sight, clip, camera, anchor, across, first, end, pixel, left, up);
            }
            sightNanos += System.nanoTime() - start;
            sightCasts++;
        }
        float faint = sight.faint();
        for (int i = first; i < end; i++) {
            Kept bubble = DRAWN.get(i);
            bubble.faint = faint;
            if (faintPass) {
                bubble.takeHidden(sight);
            }
        }
    }

    /**
     * Casts a ray to the middle of each picture that shows in a blocked speaker's bubbles and replies in view, in the order
     * they are drawn, its bubbles newest first and then its replies, at most {@link BlockSight#MAX_PICTURE_RAYS}, and keeps
     * those a block hides with its sight ({@link BlockSight.Sight#castPictures}). Each picture is placed as {@link #see}
     * places the corners: where its bubble stands at rest in the stack, its glyph at its place at rest in the box, at its
     * scale, at the anchor's depth. Pictures past the most aren't placed, and count as not hidden.
     *
     * @param anchor the speaker's anchor, in the level
     * @param across the anchor's offset to the right of the view, in blocks
     */
    private static void castPictures(BlockSight.Sight sight, BlockSight.Clip clip, Vec3 camera, Vec3 anchor, double across,
                                     int first, int end, float pixel, Vector3fc left, Vector3fc up) {
        PICTURES_CAST.clear();
        PICTURE_MIDDLES.clear();
        for (int i = first; i < end && PICTURES_CAST.size() < BlockSight.MAX_PICTURE_RAYS; i++) {
            Kept bubble = DRAWN.get(i);
            if (bubble.outOfView || bubble.hidden.length == 0) {
                continue;
            }
            Painted look = bubble.look();
            double scaled = bubble.scale * pixel;
            // The box's top-left, as see() places its rectangle: its tail tip across from the anchor, its bottom at its lift.
            double boxX = -dot(bubble.anchor(), left) - across - (look.tipX() + 0.5) * scaled;
            double boxY = bubble.lift * pixel + look.bottom() * scaled;
            TextLayout layout = bubble.layout;
            int showing = Math.min(bubble.showing, bubble.pictures.length);
            for (int g = 0; g < showing && PICTURES_CAST.size() < BlockSight.MAX_PICTURE_RAYS; g++) {
                ItemStackRenderState picture = bubble.pictures[g];
                if (picture == null || layout.row(g) < 0) {
                    continue;
                }
                int advance = layout.advance(g);
                double x = boxX + (bubble.glyphX[g] + advance / 2.0) * scaled;
                double y = boxY - (bubble.glyphY[g] + ItemPictures.sizeOf(advance) / 2.0) * scaled;
                PICTURES_CAST.add(picture);
                PICTURE_MIDDLES.add(BlockSight.corner(anchor, x, y, left, up));
            }
        }
        sight.castPictures(camera, PICTURES_CAST, PICTURE_MIDDLES, clip);
        PICTURES_CAST.clear(); // so no model is held past the cast
        PICTURE_MIDDLES.clear();
    }

    /** Whether any of {@link #DRAWN} from {@code first} to before {@code end} is in view: a bubble not out of view, or a reply. */
    private static boolean anyInView(int first, int end) {
        for (int i = first; i < end; i++) {
            if (!DRAWN.get(i).outOfView) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a bubble in its resting place lies wholly outside the view and its margin at the player's bubble size
     * ({@link #outOfView(double, double, double, double, double, double, double)}, {@link #viewMargin}), measured by all it
     * may draw there. That is its box, tail and name tab and a skin's art above the box, as the overlap test has them
     * ({@link #stack}); then a skin's overhang past those on any side, as far as its image reaches; and past all that on
     * every side, {@code reach}: how far its edge and lasting motion reach past its box up and down ({@link Kept#reach}),
     * and a knock may push it. Motion to the side, as a shiver, is left to the margin.
     *
     * @param look       its look
     * @param scale      its scale: its shape's, stepped back for its place
     * @param reach      how far past its box and its image it may draw, on every side, in font pixels at the stack's scale
     * @param pixel      the world size of a font pixel at a scale of 1 this frame ({@link #pixel()}), in blocks
     * @param across     its tail tip's offset to the right of the view, in blocks: its anchor's
     * @param rise       its bottom edge's offset up the view, in blocks: its anchor's, raised by its lift
     * @param depth      its anchor's depth along the view, in blocks, above 0
     * @param halfWidth  how far the view reaches to either side at a depth of 1
     * @param halfHeight how far it reaches up and down at a depth of 1
     * @return whether none of what it may draw is in the view or its margin
     */
    static boolean outOfView(Painted look, float scale, float reach, float pixel, double across, double rise, double depth,
                             double halfWidth, double halfHeight) {
        // In the look's pixels, y down: from its left edge, x 0, and its top, to its width and its bottom, the tail's tip.
        int x0 = 0;
        int x1 = look.width();
        int y0 = look.top();
        int y1 = look.bottom();
        Image image = look.image();
        if (image != null && image.height() > 0) {
            x0 = Math.min(x0, image.x());
            x1 = Math.max(x1, image.x() + image.width());
            y0 = Math.min(y0, image.y());
            y1 = Math.max(y1, image.y() + image.height());
        }
        double scaled = scale * pixel;
        double out = reach * pixel;
        double tip = look.tipX() + 0.5; // the anchor is under the middle of the tip's pixel
        double left = across - (tip - x0) * scaled - out;
        double right = across + (x1 - tip) * scaled + out;
        double bottom = rise - (y1 - look.bottom()) * scaled - out;
        double top = rise + (look.bottom() - y0) * scaled + out;
        return outOfView(left / depth, bottom / depth, right / depth, top / depth, halfWidth, halfHeight, viewMargin(pixel));
    }

    /**
     * Whether a bubble's rectangle lies wholly outside the view, more than {@code margin} past one of its edges: to
     * the right of {@code halfWidth} or the left of {@code -halfWidth}, or above {@code halfHeight} or below
     * {@code -halfHeight}. All are in perspective-divided camera space, x to the right and y up, where a perspective view
     * reaches {@code tan(fov / 2)} up and down, of its vertical field of view, and that times its aspect to either side. A
     * view whose size can't be told, as from a window of no height, leaves nothing out.
     *
     * @param left       the rectangle's left edge
     * @param bottom     its bottom edge
     * @param right      its right edge
     * @param top        its top edge
     * @param halfWidth  how far the view reaches to either side
     * @param halfHeight how far it reaches up and down
     * @param margin     how far past the view's edges it may lie and still be in view ({@link #viewMargin})
     * @return whether none of the rectangle is in the view or its margin
     */
    static boolean outOfView(double left, double bottom, double right, double top, double halfWidth, double halfHeight,
                             double margin) {
        return right < -halfWidth - margin || left > halfWidth + margin
                || top < -halfHeight - margin || bottom > halfHeight + margin;
    }

    /**
     * Returns how tall a bubble stands in its speaker's stack: its box with its tail, and the room above it at rest, at its
     * scale: its name tab's when it carries the tab, or its skin's art above the box when that reaches higher
     * ({@link Painted#top}). A bubble with neither, or one the tab has moved off and no art above, takes no room above its
     * box, so the one above it keeps the plain gap.
     *
     * @param look  the bubble's look
     * @param scale its scale: its shape's, stepped back for its place
     * @return its height, in font pixels at the stack's scale
     */
    static int stackHeight(Painted look, float scale) {
        return Math.round((look.bottom() - look.top()) * scale);
    }

    /**
     * Returns whether the player is talking with a speaker, which keeps its bubbles clear of the far fade
     * ({@link Placement#farAlpha}): it shows a set of replies to the player, or its room still holds for one that has gone
     * ({@link ReplyRoom#holds}), as the answer to a pick types before the next set.
     *
     * @param showsSet whether the speaker shows a set of replies ({@link ClientReplies#under})
     * @param room     the speaker's room under its bubbles; null for none
     * @return whether its bubbles stay clear
     */
    static boolean talkingWith(boolean showsSet, @Nullable ReplyRoom room) {
        return showsSet || room != null && room.holds();
    }

    /** The distance fade over a bubble's range, capped by the player's. */
    static float distanceAlpha(ClientBubble bubble, ClientConfig config, double distance) {
        return Placement.distanceAlpha(distance, range(bubble, config));
    }

    /** The range a bubble shows at, in blocks: its line's, capped by the player's. */
    private static double range(ClientBubble bubble, ClientConfig config) {
        double range = bubble.payload().range();
        if (config.maxRange > 0) {
            range = Math.min(range, config.maxRange);
        }
        return range;
    }

    /**
     * Fills in each countdown's text this frame: the time its label shows at the bubble's whole ticks since it showed, in
     * the style its glyph was cut in, and scrambled as the cut scrambles it ({@link #labelText}). The client's clock stops
     * while the game is paused, and so does a countdown, as its bubble does; while the game runs it keeps real time. A
     * text is made again only when what it shows changes, once a second, or the cut does.
     */
    static void labels(Kept bubble, Font font) {
        if (bubble.countdowns.length == 0) {
            return;
        }
        Text text = bubble.text();
        int ticks = Math.max(0, (int) Math.floor(bubble.sinceShown));
        if (ticks == bubble.labelsAt && text == bubble.labelsCut) {
            return;
        }
        boolean recut = text != bubble.labelsCut;
        ClientBubble shown = bubble.source;
        List<Glyph<Style>> line = shown.line().glyphs();
        for (int i : bubble.countdowns) {
            Glyph<Style> glyph = line.get(i);
            String shows = Objects.requireNonNull(glyph.look().label()).text(ticks);
            if (!recut && shows.equals(bubble.labelTexts[i])) {
                continue;
            }
            bubble.labelTexts[i] = shows;
            bubble.labels[i] = labelText(font, shows, drawStyle(glyph, text.colors()[i],
                    shifts(text, i) || shown.motion().hasLetterEffects(i)), text.reducedMotion(), shown.seed() * 31 + i);
        }
        bubble.labelsAt = ticks;
        bubble.labelsCut = text;
    }

    /**
     * Gives this frame's glyphs what their letter effects asked of them as they posed: a colour of an effect's own in place
     * of the glyph's, at the glyph's alpha, and the character an effect draws in its place, set in the glyph's
     * {@link SwapText} and measured again only when the character or its style changes. A picture is neither recoloured nor
     * swapped, nor is a glyph the wrap dropped.
     */
    static void letterEffects(Kept bubble, Font font) {
        if (!bubble.source.motion().hasLetterEffects()) {
            return;
        }
        @Nullable Style[] styles = bubble.text().styles();
        for (int i = 0; i < bubble.showing; i++) {
            GlyphPose pose = bubble.poses[i];
            Style style = styles[i];
            if (style == null) {
                continue;
            }
            if (pose.recolored) {
                bubble.colors[i] = bubble.colors[i] & 0xFF000000 | pose.rgb;
            }
            SwapText swap = bubble.swaps[i];
            if (pose.glyph >= 0 && (bubble.swapWidths[i] < 0 || swap.codePoint() != pose.glyph || swap.style() != style)) {
                swap.set(pose.glyph, style);
                bubble.swapWidths[i] = font.width(swap);
            }
        }
    }

    /**
     * Makes a bubble's render state for this frame from what is kept of it. A skinned look's image, if any of it shows, is
     * in the bubble's texture slot from here on ({@link SkinTextures#slotFor}).
     *
     * @param mode  the bubble's own pass ({@link BubbleRenderState#mode})
     * @param faint how strongly its faint pass through blocks is drawn ({@link BubbleRenderState#faint}); 0 for none
     */
    static BubbleRenderState state(Kept kept, float push, Quaternionf rotation, Font.DisplayMode mode, float faint) {
        Painted look = kept.look();
        Image image = look.image();
        SkinTextures.Texture texture = image != null && image.height() > 0
                ? SkinTextures.shared().slotFor(kept, look) : null;
        return new BubbleRenderState(kept.owner(), kept.entry == null ? -1 : kept.entry.lineId(), kept.reply, kept.anchor(), push,
                rotation, kept.lift, kept.scale, look, kept.text(), kept.transform, kept.poses, kept.glyphX, kept.glyphY,
                kept.pictures, kept.hidden, kept.labels, kept.colors, kept.swaps, kept.swapWidths, kept.source.motion(),
                kept.extras, kept.dots, kept.showing, kept.alpha, kept.strength, kept.occlusion, kept.faded, mode, faint, texture);
    }

    /**
     * Submits this frame's bubbles, at the world size of a font pixel they were laid out at. Each faces the camera, centred
     * above its speaker's head with its tail tip on the anchor, raised to its place in the stack, then shifted and scaled
     * about that tip by its transform.
     *
     * <p>The pose stays on the anchor, and the box's offset and lift go into the coordinates, as do the glyphs' own scaling
     * about their middles: the see-through pass sorts submits by the distance of their pose, so it sorts the bubbles by
     * their speakers' (pushed) distances.
     *
     * <p>A skinned bubble's quad goes in order 0 and its text in {@link #SKIN_TEXT_ORDER}, or, while a nearer speaker's
     * bubble covers it ({@link BubbleRenderState#behind}), its quad in {@link #SKIN_BEHIND_ORDER} and its text in order 0,
     * so its skin is always drawn before its text.
     *
     * <p>A bubble is drawn in its own pass, as its {@link BubbleRenderState#mode} says. While part of it is behind a block,
     * with the player's "See through walls" off where the server allows see-through ({@link BubbleRenderState#faint}), it
     * is drawn again through blocks, at {@link #FAINT_ALPHA} times its faint of its opacity, then faded by its occlusion as
     * its own pass is ({@link BubbleRenderState#faintPass}): its rectangles or its skin's quad, a reply's marks, its text
     * and tab name, its letter effects' extras where its own pass drew them, and the item pictures a block hides as their
     * items' sprites ({@link #sprites}). That pass is drawn after the rest of the frame, as vanilla's name tags' part through
     * walls is, so it shows over the bubble's own pass where that is in plain view too, dimming its text a little towards its
     * box; a picture in plain view keeps its model, with no sprite over it. The skin's texture is the one its own pass draws,
     * neither painted nor written again.
     *
     * @param collector where the bubbles are submitted
     * @param pose      the level's pose stack, in camera-relative world space
     */
    public static void submit(SubmitNodeCollector collector, PoseStack pose) {
        RENDER_TIMING.start();
        for (BubbleRenderState state : frame) {
            BubbleTransform transform = state.transform();
            if (shrunkAway(transform)) {
                continue;
            }
            Painted look = state.painted();
            Vec3 anchor = state.anchor();
            float push = state.push();
            float size = framePixel * push;
            float scale = state.scale();
            pose.pushPose();
            pose.translate((float) (anchor.x * push), (float) (anchor.y * push), (float) (anchor.z * push));
            pose.rotate(state.cameraRotation());
            pose.scale(size, -size, size);
            pose.scale(scale * transform.scaleX, scale * transform.scaleY, scale);
            float left = boxLeft(state);
            float top = boxTop(state);
            BubbleRenderState faint = state.faint() > 0f ? state.faintPass() : null;
            box(collector, pose, state, left, top, false);
            if (faint != null) {
                box(collector, pose, faint, left, top, true);
            }
            if (!look.box().bodyHidden()) { // only the tail shows yet
                pose.translate(0f, 0f, TEXT_LIFT); // towards the camera
                OrderedSubmitNodeCollector texts = look.image() == null || state.behind() ? collector
                        : collector.order(SKIN_TEXT_ORDER);
                WorldSurface surface = new WorldSurface(collector, texts, pose, state, false);
                body(state, left, top, surface);
                tab(state, left, top, surface);
                if (faint != null) {
                    WorldSurface through = new WorldSurface(collector, texts, pose, faint, true);
                    body(faint, left, top, through);
                    tab(faint, left, top, through);
                }
            }
            pose.popPose();
        }
        RENDER_TIMING.stop();
        renderFrames++;
    }

    /**
     * Submits a bubble's box in one pass: its rectangles, or its skin's quad from its texture, then a reply's marks a little
     * in front of them.
     *
     * @param pose  the bubble's pose, at its anchor, facing the camera, in its font pixels
     * @param state the bubble as the pass draws it: as it is, or its faint pass ({@link BubbleRenderState#faintPass})
     * @param left  x of the box's left edge in the pose ({@link #boxLeft})
     * @param top   y of the box's top edge in the pose ({@link #boxTop})
     * @param faint whether it is the faint pass
     */
    private static void box(SubmitNodeCollector collector, PoseStack pose, BubbleRenderState state, float left, float top,
                            boolean faint) {
        Painted look = state.painted();
        SubmitPainter painter = new SubmitPainter(collector, pose, state.alpha(), state.occlusion(), state.mode(), faint, left,
                top);
        Image image = look.image();
        if (image == null) {
            paint(look, painter);
        } else if (state.texture() != null) {
            painter.texture(state.texture(), image, state.behind() ? SKIN_BEHIND_ORDER : 0);
        }
        if (!look.marks().isEmpty()) {
            pose.pushPose();
            pose.translate(0f, 0f, MARK_LIFT); // towards the camera
            paint(look.marks(), painter);
            pose.popPose();
        }
    }

    /**
     * Where a bubble's text and pictures go, and its letter effects' extras: submits in the world, or the HUD's drawing
     * ({@link ScreenBubbles}). Its coordinates are the bubble's font pixels in its pose, with y pointing down; the pose is
     * already moved to the bubble and scaled by its shape and its transform.
     */
    public interface Surface {
        /**
         * Draws text, scaled about its top-left corner.
         *
         * @param x      x of the text's top-left corner
         * @param y      y of the text's top-left corner
         * @param scaleX how much wider than its layout size it is drawn
         * @param scaleY how much taller than its layout size it is drawn
         * @param text   the text, in its drawn style
         * @param argb   its colour at the bubble's opacity, as 0xAARRGGBB, which shows
         * @param shadow whether it has the game's text shadow
         */
        void text(float x, float y, float scaleX, float scaleY, FormattedCharSequence text, int argb, boolean shadow);

        /**
         * Draws a letter effect's glyph extra, as {@link #text} draws text at its layout size, meant to sit behind the
         * text.
         *
         * @param x      x of the text's top-left corner
         * @param y      y of the text's top-left corner
         * @param text   the text, in its drawn style
         * @param argb   its colour at the bubble's opacity, as 0xAARRGGBB, which shows
         * @param shadow whether it has the game's text shadow
         */
        void extraText(float x, float y, FormattedCharSequence text, int argb, boolean shadow);

        /**
         * Fills a rectangle, {@code [x0, x1) x [y0, y1)}, behind the text drawn: a letter effect's filled extra.
         *
         * @param x0   the left edge
         * @param y0   the top edge
         * @param x1   the right edge
         * @param y1   the bottom edge
         * @param argb its colour at the bubble's opacity, as 0xAARRGGBB, which shows
         */
        void fill(float x0, float y0, float x1, float y1, int argb);

        /**
         * Draws a picture, as a slot would draw its item at the size given, or, through blocks, as its item's sprite
         * ({@link BubbleRenderer#sprites}).
         *
         * @param glyph the picture glyph's index in the line, whose model or item is the bubble's
         * @param x     x of the picture's middle
         * @param y     y of the picture's middle
         * @param side  the picture's size
         * @param argb  white at the picture's opacity, as 0xAARRGGBB, which shows: a sprite's, faded as a letter is; opaque
         *              for a model, which can't fade
         */
        void picture(int glyph, float x, float y, float side, int argb);

        /**
         * Returns whether this is a bubble's faint pass through blocks, drawn after its own pass in the same frame
         * ({@link BubbleRenderer#submit}): the letter effects' extras are then drawn again as its own pass drew them
         * ({@link ExtrasView#replay}), so an effect is asked once a frame. Only the world has one.
         *
         * @return true in the faint pass
         */
        default boolean faintPass() {
            return false;
        }
    }

    /**
     * The world's surface: text and text background submits and item models, in the bubble's pose, as the bubble's state
     * says, in one pass: the bubble's own, or its faint pass through blocks ({@link #submit}), whose state has its opacity
     * ({@link BubbleRenderState#faintPass}), so every colour comes faint, a text's shadow and the colours of its letters'
     * styles with it. The faint pass leaves out what is too faint for the text shader to draw ({@link SubmitPainter#shows}),
     * and draws the letter effects' extras where the bubble's own pass drew them ({@link ExtrasView#replay}) rather than
     * asking the effects again. A pass through blocks, the faint one or the option's, draws item pictures as their items'
     * sprites ({@link BubbleRenderer#sprites}), the faint one only those a block hides.
     *
     * <p>A letter effect's call reaches {@link #extraText} and {@link #fill}, so each pops the pose it pushes in a
     * {@code finally}. An effect that recurses without end most often runs out of stack in the submit, the deepest point of
     * its drawing, and its guard catches the overflow and goes on: a pop after the submit would be skipped, and the rest of
     * the frame's submits on the level's pose stack, Barks's and other mods', would be drawn in the pose left pushed.
     */
    private static final class WorldSurface implements Surface {
        private final SubmitNodeCollector collector;
        private final OrderedSubmitNodeCollector texts;
        private final PoseStack pose;
        /** The bubble as this pass draws it: as it is, or its faint pass ({@link BubbleRenderState#faintPass}). */
        private final BubbleRenderState state;
        /** Whether this is the bubble's faint pass through blocks, not its own. */
        private final boolean faint;

        WorldSurface(SubmitNodeCollector collector, OrderedSubmitNodeCollector texts, PoseStack pose, BubbleRenderState state,
                     boolean faint) {
            this.collector = collector;
            this.texts = texts;
            this.pose = pose;
            this.state = state;
            this.faint = faint;
        }

        @Override
        public boolean faintPass() {
            return faint;
        }

        @Override
        public void text(float x, float y, float scaleX, float scaleY, FormattedCharSequence text, int argb, boolean shadow) {
            if (!SubmitPainter.shows(argb, faint)) {
                return;
            }
            if (scaleX == 1f && scaleY == 1f) {
                submit(x, y, text, argb, shadow);
                return;
            }
            pose.pushPose();
            pose.scale(scaleX, scaleY, 1f); // about the pose's origin, which stays on the anchor
            submit(x / scaleX, y / scaleY, text, argb, shadow);
            pose.popPose();
        }

        private void submit(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {
            texts.submitText(pose, x, y, text, shadow, state.mode(), LightCoordsUtil.FULL_BRIGHT, argb, 0, 0);
        }

        /**
         * Submits the text as {@link #text} does, a little behind the text ({@link #EXTRA_DROP}). The game depth-tests
         * text in the world. With order-independent transparency a translucent extra blends by depth; without it,
         * translucent text isn't sorted, and its draws may be batched by render type out of submit order. Either way a
         * translucent extra at the letters' depth could show over them whatever order it was submitted in, and set
         * behind them it can't.
         */
        @Override
        public void extraText(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {
            if (!SubmitPainter.shows(argb, faint)) {
                return;
            }
            pose.pushPose();
            try {
                pose.translate(0f, 0f, -EXTRA_DROP); // away from the camera
                submit(x, y, text, argb, shadow);
            } finally {
                pose.popPose();
            }
        }

        /** Submits the rectangle as a text background, with the text and as {@link SubmitPainter#fill} does, behind it. */
        @Override
        public void fill(float x0, float y0, float x1, float y1, int argb) {
            if (!SubmitPainter.shows(argb, faint)) {
                return;
            }
            pose.pushPose();
            try {
                pose.translate(0f, 0f, -FILL_DROP); // away from the camera
                texts.submitTextBackground(pose, x0, y0, x1, y1, argb, state.mode(), LightCoordsUtil.FULL_BRIGHT);
            } finally {
                pose.popPose();
            }
        }

        /**
         * Submits the picture's item model, depth-tested; or, in a pass through blocks, its item's sprite, as {@link #text}
         * submits text, in the colour given and with no shadow, scaled about the pose's origin to the picture's size. The
         * font draws a sprite from a pixel above the text's top, so it is placed that much lower. A model with no sprite is
         * drawn as its model in the option's pass through blocks, as a model is anywhere, opaque and only while it shows
         * ({@link ItemPictures#shows}), so a block in front hides it; the faint pass draws nothing for it, as the bubble's own
         * pass has drawn its model.
         */
        @Override
        public void picture(int glyph, float x, float y, float side, int argb) {
            ItemStackRenderState item = Objects.requireNonNull(state.pictures()[glyph]);
            FormattedCharSequence sprite = sprites(state) ? ItemPictures.sprite(item) : null;
            if (sprite != null) {
                float scale = side / ItemPictures.SPRITE;
                text(x - side / 2, y - side / 2 + scale, scale, scale, sprite, argb, false);
            } else if (!sprites(state) || !faint && ItemPictures.shows(state.alpha(), state.strength(),
                    Easing.c01(state.poses()[glyph].alpha), state.occlusion())) {
                ItemPictures.submit(collector, pose, item, x, y, side);
            }
        }
    }

    /** Whether a bubble is shrunk away this frame: too thin to see on either axis, so it is not drawn. */
    static boolean shrunkAway(BubbleTransform transform) {
        return !(transform.scaleX >= MIN_SCALE && transform.scaleY >= MIN_SCALE);
    }

    /**
     * Returns x of the box's left edge in the bubble's pose, whose origin is the tail tip's middle at rest and which is
     * scaled by the bubble's shape and its transform: so the tip is at the origin, then shifted by the transform at the
     * shape's scale (as the box is), and all of it scaled about the tip.
     *
     * @param state the bubble this frame
     * @return the left edge, in the box's pixels
     */
    static float boxLeft(BubbleRenderState state) {
        BubbleTransform transform = state.transform();
        return transform.dx / transform.scaleX - (state.painted().tipX() + 0.5f);
    }

    /**
     * Returns y of the box's top edge in the bubble's pose, as {@link #boxLeft}: the bottom, tail included, at the origin
     * raised by the lift, then shifted by the transform.
     *
     * @param state the bubble this frame
     * @return the top edge, in the box's pixels
     */
    static float boxTop(BubbleRenderState state) {
        BubbleTransform transform = state.transform();
        return (transform.dy - state.lift() / state.scale()) / transform.scaleY - state.painted().bottom();
    }

    /** Paints a look's rectangles, in order. */
    static void paint(Painted look, BubblePainter painter) {
        paint(look.rects(), painter);
    }

    private static void paint(List<Rect> rects, BubblePainter painter) {
        for (Rect rect : rects) {
            painter.fill(rect.x0(), rect.y0(), rect.x1(), rect.y1(), rect.argb());
        }
    }

    /**
     * Draws what shows inside the box: the thinking dots, or else the text, labels and pictures.
     *
     * @param state   the bubble this frame
     * @param left    x of the box's left edge in the bubble's pose, from {@link #boxLeft}
     * @param top     y of the box's top edge in the bubble's pose, from {@link #boxTop}
     * @param surface where it goes
     */
    static void body(BubbleRenderState state, float left, float top, Surface surface) {
        if (state.dots() > 0) {
            dots(surface, state, left, top);
        } else {
            text(surface, state, left, top);
        }
    }

    /**
     * Draws the speaker's name on the box's tab, once the tab is painted: in the style's name colour, at the bubble's
     * opacity faded by its occlusion, as its text is, and with the text shadow if the colour is light.
     *
     * @param state   the bubble this frame
     * @param left    x of the box's left edge in the bubble's pose, from {@link #boxLeft}
     * @param top     y of the box's top edge in the bubble's pose, from {@link #boxTop}
     * @param surface where it goes
     */
    static void tab(BubbleRenderState state, float left, float top, Surface surface) {
        Painted look = state.painted();
        FormattedCharSequence name = look.tabText();
        if (name == null) {
            return;
        }
        int faded = SubmitPainter.fade(look.tabColor(), state.alpha(), state.occlusion());
        if (ARGB.alpha(faded) != 0) {
            surface.text(left + look.tabX(), top + look.tabY(), 1f, 1f, name, faded, look.tabShadow());
        }
    }

    /** Draws the thinking dots, each only where it fits while the box is partly open. */
    private static void dots(Surface surface, BubbleRenderState state, float left, float top) {
        Painted look = state.painted();
        Text text = state.text();
        int x = Placement.rowX(look.textX(), look.box().textWidth(), text.dotsWidth(), look.centredText());
        int y = look.textY();
        if (!look.clipped()) {
            draw(surface, state, left + x, top + y, 1f, 1f, DOT_TEXTS[state.dots() - 1], look.textColor(), 1f);
            return;
        }
        for (int d = 0; d < state.dots(); d++) {
            int dotX = x + d * text.dotWidth();
            if (inside(look, dotX, y, text.dotWidth(), text.lineHeight() - 1)) {
                draw(surface, state, left + dotX, top + y, 1f, 1f, DOT_TEXTS[0], look.textColor(), 1f);
            }
        }
    }

    /**
     * Draws the text that shows: first the extras of the line's letter effects ({@link #extras}), then each still run at
     * once at its first glyph's place, then each glyph that moves, grows or changes colour on its own, and each label, in
     * its colour this frame, shifted by its pose and scaled about its middle, then the pictures, each posed as a letter is. A
     * countdown is drawn as its text this frame. A glyph a letter effect swapped is drawn as the effect's character, as wide
     * as itself and centred where the glyph would be. While the box is partly open every glyph goes on its own, and only
     * those that fit inside it are drawn, and so are the extras.
     */
    private static void text(Surface surface, BubbleRenderState state, float left, float top) {
        Painted look = state.painted();
        Text text = state.text();
        float[] x = state.glyphX();
        float[] y = state.glyphY();
        int showing = state.showing();
        boolean clipped = look.clipped();
        LineMotion motion = state.motion();
        if (motion.hasLetterEffects()) {
            extras(surface, state, left, top);
        }
        if (!clipped) {
            for (Piece piece : text.runs()) {
                int typed = showing - piece.firstIndex();
                if (typed <= 0) {
                    break; // the runs are in reading order
                }
                FormattedCharSequence run = piece.text();
                if (typed < piece.length()) {
                    String part = piece.string().substring(0, piece.string().offsetByCodePoints(0, typed));
                    run = FormattedCharSequence.forward(part, piece.style());
                }
                int at = piece.firstIndex();
                draw(surface, state, left + x[at], top + y[at], 1f, 1f, run, piece.color(), 1f);
            }
        }
        GlyphPose[] poses = state.poses();
        float glyphHeight = text.lineHeight() - 1;
        @Nullable FormattedCharSequence[] labels = state.labels();
        @Nullable Style[] styles = text.styles();
        for (int i = 0; i < showing; i++) {
            if (!clipped && !text.single()[i]) {
                continue;
            }
            GlyphPose p = poses[i];
            boolean swapped = p.glyph >= 0 && styles[i] != null;
            FormattedCharSequence glyph = swapped ? state.swaps()[i] : labels[i] != null ? labels[i] : text.glyphs()[i];
            float alpha = Easing.c01(p.alpha);
            if (glyph == null || alpha <= 0) {
                continue;
            }
            float scaleX = p.scale * p.layoutX;
            float scaleY = p.scale * p.layoutY;
            float width = glyphWidth(state, i, swapped) * scaleX;
            float height = glyphHeight * scaleY;
            float gx = glyphLeft(state, i, swapped);
            float gy = glyphTop(state, i);
            if (!(scaleX >= MIN_SCALE && scaleY >= MIN_SCALE) || clipped && !inside(look, gx, gy, width, height)) {
                continue;
            }
            draw(surface, state, left + gx, top + gy, scaleX, scaleY, glyph, state.colors()[i], alpha);
        }
        pictures(surface, state, left, top);
    }

    /**
     * Has the letter effects draw the extras of each glyph they may pose that shows, a space included, and of each picture
     * they may pose, before any of the line's text or pictures. On the HUD the order alone puts every extra behind all the
     * line's letters, its own and its neighbours': the GUI draws text in the order given, with no depth test. In the world
     * the game blends translucent text by depth, whatever the order, so a glyph extra is also set a little behind the text
     * ({@link Surface#extraText}), as a filled one is ({@link Surface#fill}). Through walls there is no depth test: the
     * game draws that text farthest first, keeping the order of ties, and an extra is set a little farther, so it is
     * drawn before the letters. That rests on the game's sort and on a push of an eighth of the text lift, so Barks
     * promises it there only for a copy of a letter's own character. Each glyph's extras
     * are drawn at its drawn top-left and opacity, which {@link #text} and {@link #pictures} draw it at: a glyph's in its
     * style, and a picture's in no style of a letter's. Only a line with letter effects comes here, and it allocates
     * nothing.
     */
    private static void extras(Surface surface, BubbleRenderState state, float left, float top) {
        if (surface.faintPass()) {
            // The bubble's own pass has just drawn them: the same again, at the faint pass's opacity, so an effect is asked
            // once a frame.
            state.extras().replay(surface, state.alpha());
            return;
        }
        startExtras(surface, state, left, top);
        TextLayout layout = state.text().layout();
        LineMotion motion = state.motion();
        GlyphPose[] poses = state.poses();
        @Nullable Style[] styles = state.text().styles();
        @Nullable ItemStackRenderState[] pictures = state.pictures();
        int showing = state.showing();
        for (int i = 0; i < showing; i++) {
            float alpha = Easing.c01(poses[i].alpha);
            if (!motion.hasLetterEffects(i) || alpha <= 0) {
                continue;
            }
            Style style = styles[i];
            if (style != null) {
                boolean swapped = poses[i].glyph >= 0;
                drawExtras(state, i, left + glyphLeft(state, i, swapped), top + glyphTop(state, i), alpha, style);
            } else if (pictures[i] != null && layout.row(i) >= 0) {
                float side = pictureSide(state, i);
                float px = pictureLeft(state, i, side);
                float py = pictureTop(state, i, side);
                drawExtras(state, i, left + px, top + py, alpha, Style.EMPTY);
            }
        }
    }

    /**
     * Starts the bubble's letter effects' extras this frame, on its surface: faded as its letters are, and while its box is
     * partly open, kept inside it as they are.
     */
    private static void startExtras(Surface surface, BubbleRenderState state, float left, float top) {
        Painted look = state.painted();
        ExtrasView extras = state.extras();
        extras.frame(surface, state.alpha(), state.occlusion(), look.textShadow());
        if (look.clipped()) {
            extras.clip(left + 1 - CLIP_SLACK, top + 1 - CLIP_SLACK, left + look.width() - 1 + CLIP_SLACK,
                    top + look.height() - 1 + CLIP_SLACK);
        }
    }

    /**
     * Has the letter effects that posed glyph {@code i} draw its extras at its drawn top-left.
     *
     * @param style the glyph's drawn style without a colour, which a glyph extra is drawn in
     */
    private static void drawExtras(BubbleRenderState state, int i, float x, float y, float alpha, Style style) {
        ExtrasView extras = state.extras();
        extras.letter(x, y, alpha, style);
        state.motion().extras(i, state.poses()[i], extras);
    }

    /** How wide glyph {@code i} is at its layout size: its advance, or the width of the character an effect swapped in. */
    private static int glyphWidth(BubbleRenderState state, int i, boolean swapped) {
        return swapped ? state.swapWidths()[i] : state.text().layout().advance(i);
    }

    /**
     * Gives x of glyph {@code i}'s drawn top-left: its cell at the size it is drawn, about the middle of its cell at its
     * layout size, then shifted.
     */
    private static float glyphLeft(BubbleRenderState state, int i, boolean swapped) {
        GlyphPose p = state.poses()[i];
        float width = glyphWidth(state, i, swapped) * (p.scale * p.layoutX);
        return state.glyphX()[i] + p.dx + (state.text().layout().advance(i) * p.layoutX - width) / 2;
    }

    /** Gives y of glyph {@code i}'s drawn top-left, as {@link #glyphLeft} gives its x. */
    private static float glyphTop(BubbleRenderState state, int i) {
        GlyphPose p = state.poses()[i];
        float glyphHeight = state.text().lineHeight() - 1;
        return state.glyphY()[i] + p.dy + (glyphHeight * p.layoutY - glyphHeight * (p.scale * p.layoutY)) / 2;
    }

    /**
     * Draws the pictures that show, each a square of its size at its pose's scale and {@code layoutY}, centred in its cell
     * less the gap below it (a large picture's row has a pixel below it), as a letter is, and shifted. A model can't fade, so
     * a picture fainter than {@link ItemPictures#MIN_ALPHA} is left out, and one that shows is drawn opaque; neither the
     * stack's step back nor a reply's dimming ever hides one ({@link ItemPictures#shows}). Through blocks a picture is its
     * item's sprite ({@link #sprites}), which fades as a letter does, at the bubble's opacity and its own, faded by the
     * bubble's occlusion: every picture with the player's "See through walls" on, and in the faint pass only one whose middle
     * a block hid when its speaker was last cast ({@link BubbleRenderState#hidden}), so one in plain view keeps its model
     * alone. A picture a letter effect may pose follows its pose, and isn't recoloured or swapped.
     */
    private static void pictures(Surface surface, BubbleRenderState state, float left, float top) {
        Painted look = state.painted();
        TextLayout layout = state.text().layout();
        @Nullable ItemStackRenderState[] pictures = state.pictures();
        GlyphPose[] poses = state.poses();
        int showing = state.showing();
        boolean sprites = sprites(state);
        // The faint pass draws only the pictures a block hides: over one in plain view, its sprite would lie on its model.
        boolean onlyHidden = surface.faintPass();
        boolean[] hidden = state.hidden();
        for (int i = 0; i < showing; i++) {
            ItemStackRenderState picture = pictures[i];
            if (picture == null || layout.row(i) < 0 || onlyHidden && !hidden[i]) {
                continue;
            }
            float alpha = Easing.c01(poses[i].alpha);
            float side = pictureSide(state, i);
            if (!(side >= MIN_SCALE)) {
                continue;
            }
            int argb = 0xFFFFFFFF;
            if (sprites) {
                argb = SubmitPainter.fade(argb, state.alpha() * alpha, state.occlusion());
                if (ARGB.alpha(argb) == 0) {
                    continue;
                }
            } else if (!ItemPictures.shows(state.alpha(), state.strength(), alpha, state.occlusion())) {
                continue;
            }
            float px = pictureLeft(state, i, side);
            float py = pictureTop(state, i, side);
            if (look.clipped() && !inside(look, px, py, side, side)) {
                continue;
            }
            surface.picture(i, left + px + side / 2, top + py + side / 2, side, argb);
        }
    }

    /**
     * Returns whether a bubble's pass draws its item pictures as their items' sprites ({@link ItemPictures#sprite}): a pass
     * through blocks, the player's option's or the faint pass ({@link BubbleRenderState#faintPass}), which draws only those
     * a block hides. There a model, which is depth-tested, would be hidden by a block in front of it and covered by the box,
     * which is drawn after it; a sprite is a glyph of the font, drawn with the text, after the box, and fades as a letter
     * does. A model with no sprite is drawn as its model there too, in the option's pass. Elsewhere, and on the HUD, a
     * picture is its item's model.
     *
     * @param state the bubble as the pass draws it
     * @return true through blocks
     */
    static boolean sprites(BubbleRenderState state) {
        return state.mode() == Font.DisplayMode.SEE_THROUGH;
    }

    /** Gives the side of picture {@code i} as it is drawn: its size at its pose's scale and {@code layoutY}. */
    private static float pictureSide(BubbleRenderState state, int i) {
        GlyphPose p = state.poses()[i];
        return ItemPictures.sizeOf(state.text().layout().advance(i)) * p.scale * p.layoutY;
    }

    /** Gives x of picture {@code i}'s drawn top-left, {@code side} across: centred in its cell, then shifted. */
    private static float pictureLeft(BubbleRenderState state, int i, float side) {
        GlyphPose p = state.poses()[i];
        return state.glyphX()[i] + p.dx + (state.text().layout().advance(i) * p.layoutX - side) / 2;
    }

    /** Gives y of picture {@code i}'s drawn top-left, {@code side} down, as {@link #pictureLeft} gives its x. */
    private static float pictureTop(BubbleRenderState state, int i, float side) {
        GlyphPose p = state.poses()[i];
        return state.glyphY()[i] + p.dy + (ItemPictures.sizeOf(state.text().layout().advance(i)) * p.layoutY - side) / 2;
    }

    /** Whether a cell lies inside the box's inner area: a pixel in from its outline all round. */
    private static boolean inside(Painted look, float x, float y, float width, float height) {
        return x >= 1 - CLIP_SLACK && y >= 1 - CLIP_SLACK
                && x + width <= look.width() - 1 + CLIP_SLACK && y + height <= look.height() - 1 + CLIP_SLACK;
    }

    /**
     * Draws text at the bubble's opacity times {@code alpha}, faded by its occlusion, scaled about its top-left corner; text
     * that would not show is left out.
     */
    private static void draw(Surface surface, BubbleRenderState state, float x, float y, float scaleX, float scaleY,
                             FormattedCharSequence text, int color, float alpha) {
        int faded = SubmitPainter.fade(color, state.alpha() * alpha, state.occlusion());
        if (ARGB.alpha(faded) == 0) {
            return;
        }
        surface.text(x, y, scaleX, scaleY, text, faded, state.painted().textShadow());
    }

    private static double dot(Vec3 a, Vector3fc b) {
        return a.x * b.x() + a.y * b.y() + a.z * b.z();
    }

    /**
     * Returns the render states of the last frame extracted.
     *
     * @return a read-only list; empty when no bubble showed
     */
    public static List<BubbleRenderState> lastFrame() {
        return frame;
    }

    /**
     * Returns whether a block hid a speaker's anchor, or a corner of its bubbles and replies, when its points were last cast
     * ({@link BlockSight}). They are cast only while a faint pass can show, where the server allows see-through and the
     * player's "See through walls" is off; otherwise none is, and it is false. Called on the client thread.
     *
     * @param speaker the speaker
     * @return true if it was blocked; false for a speaker not walked through in the last frame, or never cast
     */
    public static boolean blocked(ClientSpeaker speaker) {
        BlockSight.Sight sight = SIGHTS.get(speaker);
        return sight != null && sight.blocked();
    }

    /**
     * For tests only: the time spent casting the speakers' points through blocks in {@link #extract}, by the wall clock,
     * part of {@link #renderNanos()}, since the game started or the render timing was last reset.
     *
     * @return the total in nanoseconds
     */
    public static long sightNanos() {
        return sightNanos;
    }

    /**
     * For tests only: how many times a speaker's points were cast through blocks, up to five rays each, since the game
     * started or the render timing was last reset.
     *
     * @return the casts
     */
    public static long sightCasts() {
        return sightCasts;
    }

    /**
     * For tests only: the time spent reading and submitting the bubbles, in {@link #extract} and {@link #submit}, by the
     * wall clock, since the game started or the render timing was last reset.
     *
     * @return the total in nanoseconds
     */
    public static long renderNanos() {
        return RENDER_TIMING.wallNanos();
    }

    /**
     * For tests only: the render thread's CPU time spent reading and submitting the bubbles, in {@link #extract} and
     * {@link #submit}, since {@link #resetRenderTiming(boolean)} turned CPU timing on. Unlike {@link #renderNanos()}, it
     * leaves out the time the thread spends off the processor while the machine's other work runs.
     *
     * @return the total in nanoseconds; 0 while CPU timing is off, as it is in a player's game
     */
    public static long renderCpuNanos() {
        return RENDER_TIMING.cpuNanos();
    }

    /**
     * For tests only: the frames whose bubbles were submitted since the game started or the render timing was last reset.
     *
     * @return the number of frames
     */
    public static long renderFrames() {
        return renderFrames;
    }

    /**
     * For tests only: starts {@link #renderNanos()}, {@link #renderFrames()} and the sight's timing ({@link #sightNanos()},
     * {@link #sightCasts()}) again from 0, and turns CPU timing off. Called on the render thread.
     */
    public static void resetRenderTiming() {
        resetRenderTiming(false);
    }

    /**
     * For tests only: starts {@link #renderNanos()}, {@link #renderCpuNanos()}, {@link #renderFrames()} and the sight's
     * timing ({@link #sightNanos()}, {@link #sightCasts()}) again from 0, and turns CPU timing on or off. Called on the
     * render thread, whose CPU time it times.
     *
     * @param cpu whether to time the render thread's CPU time as well as the wall clock
     * @return whether the CPU time is timed: false if {@code cpu} is false or the JVM can't give a thread's CPU time
     */
    public static boolean resetRenderTiming(boolean cpu) {
        renderFrames = 0;
        sightNanos = 0;
        sightCasts = 0;
        return RENDER_TIMING.reset(cpu);
    }

    /** Whether a line holds a task mark, a checklist's glyph; a countdown alone is no checklist. */
    static boolean holdsTaskMark(List<? extends Glyph<?>> line) {
        return line.stream().anyMatch(glyph -> glyph.look().label() instanceof Label.Fixed);
    }

    /**
     * Whether a bubble's rows are centred in its text block. A bubble with a task mark starts every row at the left on
     * every style, so the marks line up in a column; any other bubble keeps its style's alignment.
     */
    static boolean centresRows(BubbleStyle style, List<? extends Glyph<?>> line) {
        return centresRows(style, holdsTaskMark(line));
    }

    private static boolean centresRows(BubbleStyle style, boolean tasks) {
        return style.centredText() && !tasks;
    }

    /**
     * Paints a box, and works out where its text goes: where the style puts it, or, while the box is opening or closing,
     * centred across it and as far up from its bottom as in the open box, so the text stays over the tail. A built-in style
     * paints rectangles, and a skin one image ({@link Painted#image}), trimmed to its painted rows. A shade over the box, as
     * the picked reply has ({@link ReplyLayout}), is a style's marks, painted over the box a little nearer the camera, and
     * part of a skin's image. A lit box, as the reply aimed at is, is painted with its gold band by its style. A box with a
     * tab has its name to draw once the style paints the tab, and its top at rest is the tab's, or a skin's art above the
     * box when that is higher, from the start; a box without either, or one its tab has moved off without art above it,
     * has its top at 0, so it takes no room above it.
     *
     * @param style   the look: a built-in style, or a skin's ({@link SkinStyle})
     * @param centred whether the text's rows are centred ({@link #centresRows})
     * @param reply   whether the box is a reply's, which a skin paints in its reply art
     * @param shade   the colour of a shade over the box, as 0xAARRGGBB; 0 for none
     * @param tabName the name on the box's tab, as fitted and measured for its {@link BubbleBox#tabWidth}; null for none
     */
    static Painted paint(BubbleStyle style, BubbleBox box, boolean centred, boolean reply, int shade,
                         @Nullable String tabName) {
        return paint(style, box, centred, reply, shade, tabName, new RestMetrics());
    }

    /**
     * {@link #paint(BubbleStyle, BubbleBox, boolean, boolean, int, String)}, with the metrics of the box it opens to taken
     * from a bubble's own {@code rest}, so they are measured once for the bubble, not again for each look painted as its
     * box opens.
     */
    static Painted paint(BubbleStyle style, BubbleBox box, boolean centred, boolean reply, int shade,
                         @Nullable String tabName, RestMetrics rest) {
        Collected painted = new Collected();
        BubbleMetrics metrics = paintBox(style, box, reply, shade, painted);
        if (painted.tooBig != null && style instanceof SkinStyle skin) {
            int[] size = painted.tooBig;
            if (TOO_BIG.add(skin.skin().id())) {
                LOGGER.warn("Barks skin {} would paint a {}×{} bubble, over {}×{}; drawn in the player's style", skin.skin().id(),
                        size[0], size[1], SkinPainter.MAX_IMAGE, SkinPainter.MAX_IMAGE);
            }
            return paint(playerStyleFor(skin), box, centred, reply, shade, tabName, rest);
        }
        Image image = painted.image;
        List<Rect> marks = shade != 0 && image == null
                ? ReplyLayout.shade(painted.rects, metrics.width(), metrics.height(), shade) : List.of();
        // A tail's tip is its lowest pixel row; a style without one reports the box's bottom edge there.
        int bottom = metrics.tailTipY() > metrics.height() ? metrics.tailTipY() + 1 : metrics.height();
        int textX = metrics.textX();
        int textY = metrics.textY();
        if (opensOrCloses(box)) {
            BubbleMetrics open = rest.of(style, box, reply); // as widened for its tab as the box it opens to is
            textX += textShiftX(metrics.width(), open.width());
            textY += textShiftY(metrics.height(), open.height());
        }
        // The style paints a tab only once its box is fully open, and a skin its art above the box only while the box shows,
        // so until then the top at rest comes from the open box. A box the tab has moved off has neither the tab nor its
        // room.
        int top = metrics.top();
        boolean overhang = style instanceof SkinStyle skin && skin.skin().spec().outline().top() > 0;
        if (!box.open() && (box.tabWidth() > 0 && !box.tabGone() || overhang)) {
            top = Math.min(top, rest.of(style, box, reply).top());
        }
        FormattedCharSequence tabText = tabName != null && box.showsTab()
                ? FormattedCharSequence.forward(tabName, Style.EMPTY) : null;
        int tabColor = style.tab().nameColor();
        return new Painted(style, box, List.copyOf(painted.rects), image, List.copyOf(marks), metrics.width(),
                metrics.height(), bottom, top, metrics.tailTipX(), textX, textY, style.textColor(), style.textShadow(),
                centred, tabText, metrics.tabX(), metrics.tabY(), tabColor, NameTabs.shadowed(tabColor), shade);
    }

    /**
     * Paints a box in a look: a skin in its art ({@link SkinPainter}), as a reply in its reply art, with the shade laid over
     * it; a built-in style as it paints itself, with no shade, which {@link #paint} lays over it as marks.
     */
    private static BubbleMetrics paintBox(BubbleStyle style, BubbleBox box, boolean reply, int shade, BubblePainter painter) {
        return style instanceof SkinStyle skin
                ? SkinPainter.paint(skin.skin(), box, reply, shade, painter)
                : style.paint(box, painter);
    }

    /**
     * Returns how far a box has opened in a look, in whole pixels, as {@link #paintBox} paints it: a skin's as a reply in
     * its reply art, a built-in style's as it paints itself.
     *
     * @param style the look
     * @param box   what the style draws around the text
     * @param reply whether the box is a reply's
     * @return the opening
     */
    static Opening opening(BubbleStyle style, BubbleBox box, boolean reply) {
        return style instanceof SkinStyle skin ? SkinPainter.opening(skin.skin(), box, reply) : style.opening(box);
    }

    /**
     * Returns whether a box is opening or closing, or past open, so {@link #paint} keeps its text where it is in the box it
     * opens to.
     *
     * @param box the box
     * @return true while it is drawn at other than its full width and height
     */
    static boolean opensOrCloses(BubbleBox box) {
        return box.widthOpen() != 1f || box.heightOpen() != 1f;
    }

    /**
     * Returns how far right the text of a box that opens or closes is moved, so it stays centred across it: half what it is
     * wider than the box it opens to, rounded down, and so negative while it is narrower.
     *
     * @param width     the box's width as far open as it is
     * @param restWidth the width of the box it opens to
     * @return the shift, in pixels
     */
    static int textShiftX(int width, int restWidth) {
        return Math.floorDiv(width - restWidth, 2);
    }

    /**
     * Returns how far down the text of a box that opens or closes is moved, so it stays as far up from the box's bottom as
     * it is in the box it opens to: what it is taller than that box, and so negative while it is shorter.
     *
     * @param height     the box's height as far open as it is
     * @param restHeight the height of the box it opens to
     * @return the shift, in pixels
     */
    static int textShiftY(int height, int restHeight) {
        return height - restHeight;
    }

    /**
     * The look a bubble wears in place of a skin whose image would be too big for it: the player's own style
     * ({@link SkinChoice#playerStyle}), as a pack redraws it, or as Barks draws it when that redraw is the skin refused.
     */
    private static BubbleStyle playerStyleFor(SkinStyle refused) {
        ClientConfig config = BarksConfig.client();
        BubbleStyle own = SkinChoice.playerStyle(Skins.current(), config);
        return own == refused ? Styles.of(config.style) : own;
    }

    /**
     * Collects what a style paints: its rectangles, or the one image a skin paints, trimmed to its painted rows, or the size
     * of a skin's image too big to paint.
     */
    private static final class Collected implements BubblePainter {
        final List<Rect> rects = new ArrayList<>();
        @Nullable Image image;
        /** The width and height of the image a skin would have painted, past {@link SkinPainter#MAX_IMAGE}; null if none. */
        int @Nullable [] tooBig;

        @Override
        public void fill(int x0, int y0, int x1, int y1, int argb) {
            rects.add(new Rect(x0, y0, x1, y1, argb));
        }

        @Override
        public void image(int x, int y, int width, int height, int[] argb) {
            image = Image.trimmed(x, y, width, height, argb);
        }

        @Override
        public void tooBig(int width, int height) {
            tooBig = new int[] {width, height};
        }
    }

    /**
     * The box a box opens to, for measuring it: at rest, with the shape's own edge and its tab, if any, widened for as far
     * as the box is, or as far as it is still widened for a tab that has moved off it, and no tail.
     */
    static BubbleBox atRest(BubbleBox box) {
        return BubbleBox.of(box.textWidth(), box.textHeight(), box.shape(), false, box.tint(), box.darkness())
                .withTab(box.tabWidth()).widened(box.tabWiden()).withTabGone(box.tabGone());
    }

    /**
     * Cuts a bubble's text for drawing in a style: every glyph on its own with its colour and the style it is drawn with,
     * and the runs of glyphs of one drawn style in one row that stay still. A picture is in neither: it is drawn as a
     * model, and the runs either side of it stay apart. While motion is on, a rainbow glyph is drawn alone, as its colour
     * changes each frame. A label is always drawn alone, as its whole text as it starts, and the runs either side of it
     * stay apart too: a countdown's text changes as it ticks, and is drawn in place of this one (see {@link #labels}). A
     * glyph a mod's letter effect may pose ({@link LineMotion#hasLetterEffects(int)}) is drawn alone too, in its style
     * without a colour as a moving rainbow's is, so the colour it is drawn in shows, which an effect may change.
     * Under reduced motion a scrambled letter is drawn as one fixed letter of its width, as Minecraft's scrambling flickers,
     * and a scrambled label's text as fixed letters of its letters' widths ({@link #labelText}).
     */
    private static Text cut(Font font, BubbleStyle style, boolean reducedMotion, KindColors kinds, ClientBubble bubble,
                            TextLayout layout) {
        List<Glyph<Style>> line = bubble.line().glyphs();
        int n = line.size();
        FormattedCharSequence[] glyphs = new FormattedCharSequence[n];
        Style[] styles = new Style[n];
        int[] colors = new int[n];
        int[] rainbow = new int[n];
        boolean[] single = new boolean[n];
        List<Piece> runs = new ArrayList<>();
        Run run = new Run();
        int row = -1;
        for (int i = 0; i < n; i++) {
            Glyph<Style> glyph = line.get(i);
            Label label = glyph.look().label();
            colors[i] = GlyphColors.argb(glyph, style, kinds, 0);
            rainbow[i] = glyph.look().paint() instanceof Paint.Rainbow r ? r.index() : -1;
            boolean shifting = rainbow[i] >= 0 && !reducedMotion;
            boolean effects = bubble.motion().hasLetterEffects(i);
            Style drawStyle = drawStyle(glyph, colors[i], shifting || effects);
            single[i] = shifting || effects || label != null || single(glyph, bubble.emotion(), reducedMotion);
            if (layout.row(i) < 0) {
                continue; // the wrap dropped it, so it is never drawn
            }
            if (glyph.look().picture() != null) {
                run.end(runs); // and the next glyph starts another, as the run has no style now
                continue;
            }
            // A character an effect swaps in, or draws as an extra, is drawn in the glyph's style, never scrambling under
            // reduced motion.
            styles[i] = reducedMotion && drawStyle.isObfuscated() ? drawStyle.withObfuscated(false) : drawStyle;
            int codePoint = glyph.codePoint();
            if (reducedMotion && drawStyle.isObfuscated() && label == null && !blank(codePoint)) {
                // Minecraft's scrambling flickers, so a player who asked for less motion gets one fixed letter of the same width
                Style fixed = styles[i];
                codePoint = Scramble.pick(codePoint, widths(font, fixed), bubble.seed() * 31 + i);
                drawStyle = fixed;
            }
            if (label != null) {
                glyphs[i] = labelText(font, label.text(0), drawStyle, reducedMotion, bubble.seed() * 31 + i);
                run.end(runs); // and the next glyph starts another, as after a picture
                continue;
            }
            if (!blank(glyph.codePoint())) {
                glyphs[i] = FormattedCharSequence.forward(new String(Character.toChars(codePoint)), drawStyle);
            }
            if (layout.row(i) != row || single[i] || !drawStyle.equals(run.style)) {
                run.end(runs);
                row = layout.row(i);
            }
            if (!single[i]) {
                run.add(codePoint, drawStyle, colors[i], i);
            }
        }
        run.end(runs);
        return new Text(style, reducedMotion, kinds, layout, List.copyOf(runs), glyphs, styles, colors, rainbow, single,
                font.lineHeight, font.width(DOTS), font.width("."));
    }

    /**
     * Returns a label's text as it is drawn, in its glyph's drawn style. Under reduced motion, scrambled text would
     * flicker as Minecraft draws it, so a scrambled label's letters are each swapped for a fixed one of the same width, as
     * a scrambled letter is ({@link Scramble#text}), and drawn unscrambled. The seed is its glyph's, as a letter's is, so a
     * countdown's text scrambles the same way each time it reads the same, and its width stays its letters'.
     *
     * @param seed the glyph's seed: the bubble's, times 31, plus the glyph's index in the line
     */
    private static FormattedCharSequence labelText(Font font, String text, Style drawStyle, boolean reducedMotion,
                                                   int seed) {
        if (!reducedMotion || !drawStyle.isObfuscated()) {
            return FormattedCharSequence.forward(text, drawStyle);
        }
        Style fixed = drawStyle.withObfuscated(false);
        return FormattedCharSequence.forward(Scramble.text(text, widths(font, fixed), seed), fixed);
    }

    /** The width of each code point on its own in a style, for {@link Scramble}. */
    private static IntUnaryOperator widths(Font font, Style style) {
        return c -> font.width(FormattedCharSequence.forward(new String(Character.toChars(c)), style));
    }

    /**
     * Returns the style a glyph is drawn with: its own with its colour set in it, or without a colour while its colour
     * shifts each frame (a rainbow while motion is on), so the colour it is drawn in then shows.
     */
    private static Style drawStyle(Glyph<Style> glyph, int color, boolean shifting) {
        return shifting ? GlyphColors.frameStyle(glyph) : GlyphColors.drawStyle(glyph, color);
    }

    /** Whether a cut glyph's colour shifts each frame: a rainbow's, while motion is on. */
    private static boolean shifts(Text text, int index) {
        return text.rainbow()[index] >= 0 && !text.reducedMotion();
    }

    /**
     * Whether a glyph is drawn on its own because it can move or grow: the line's text motion or letters move every glyph,
     * a tag moves it, or the emotion's emphasis acts on it. With motion reduced nothing moves, and only an emphasis that
     * holds its size (stretch or swell) grows a glyph.
     */
    private static boolean single(Glyph<Style> glyph, BarkEmotion emotion, boolean reducedMotion) {
        BarkEmphasis.Move emphasis = emotion.emphasis().move();
        boolean emphasised = glyph.effects().contains(BarkMarkup.EM);
        if (reducedMotion) {
            return emphasised && (emphasis == BarkEmphasis.Move.STRETCH || emphasis == BarkEmphasis.Move.SWELL);
        }
        return emotion.textMotion().move() != BarkTextMotion.Move.STILL
                || emotion.letters().move() != BarkLetters.Move.INSTANT
                || moveTagged(glyph)
                || emphasised && emphasis != BarkEmphasis.Move.NOTHING;
    }

    /** Whether a glyph has a move tag: any of its effects but emphasis. */
    private static boolean moveTagged(Glyph<Style> glyph) {
        for (String effect : glyph.effects()) {
            if (!BarkMarkup.EM.equals(effect)) {
                return true;
            }
        }
        return false;
    }

    /** A run of still glyphs of one drawn style, and so of one colour, being collected. */
    private static final class Run {
        private final StringBuilder text = new StringBuilder();
        private @Nullable Style style;
        private int color;
        private int firstIndex;
        private int length;

        void add(int codePoint, Style drawStyle, int glyphColor, int index) {
            if (length == 0) {
                style = drawStyle;
                color = glyphColor;
                firstIndex = index;
            }
            text.appendCodePoint(codePoint);
            length++;
        }

        /** Adds the run as a piece, unless it is empty or only spaces, and starts a new one. */
        void end(List<Piece> pieces) {
            if (length > 0 && style != null && !text.toString().isBlank()) {
                String s = text.toString();
                pieces.add(new Piece(FormattedCharSequence.forward(s, style), s, style, color, firstIndex, length));
            }
            text.setLength(0);
            style = null;
            length = 0;
        }
    }

    private static boolean blank(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    /**
     * Where a speaker's stack stands this frame, and the point whether it is drawn is measured from: its distance for the
     * fade over its range, and its depth for culling. They differ only for an entity whose tab hides its name tag, whose
     * stack then stands over its head but is measured from over the tag, where it stands while the tag shows. Measured from
     * where it stands, a bubble at the edge of its range could leave it once its tab hid the tag, which would bring the tag
     * back, and the bubble with it: vanilla's tag would blink every frame.
     *
     * @param stands   the point the stack stands on, in the level
     * @param measured the point whether its bubbles are drawn is measured from, in the level
     */
    record Anchor(Vec3 stands, Vec3 measured) {
        /** A speaker measured from where it stands: a point or a block. */
        static Anchor at(Vec3 point) {
            return new Anchor(point, point);
        }

        /**
         * An entity's: over its name tag attachment, raised more while vanilla shows its name tag, so the bubbles sit above
         * it. While its tab hides the tag, the stack stands over its head, where the tag isn't, and is still measured from
         * over the tag.
         *
         * @param attachment   the entity's name tag attachment (or the top of its box), in the level
         * @param nameTagShows whether vanilla would show the entity's name tag, by its rules
         * @param tagHidden    whether the entity's tab hides that tag ({@link NameTabs#hidesNameTag})
         */
        static Anchor ofEntity(Vec3 attachment, boolean nameTagShows, boolean tagHidden) {
            Vec3 measured = attachment.add(0, nameTagShows ? ABOVE_NAME_TAG : ABOVE_HEAD, 0);
            return new Anchor(nameTagShows && tagHidden ? attachment.add(0, ABOVE_HEAD, 0) : measured, measured);
        }
    }

    /**
     * Where a speaker's stack stands this frame and where it is measured from ({@link Anchor}), or null if it isn't drawn in
     * the world: an entity the client doesn't have, the camera entity seen from inside its head (the player's own, in first
     * person), or a screen spot, which the HUD draws.
     */
    private static @Nullable Anchor anchor(Minecraft minecraft, ClientLevel level, Camera camera, ClientSpeaker speaker,
                                           float partialTick) {
        return switch (speaker) {
            case ClientSpeaker.OfEntity(int id) -> {
                Entity entity = level.getEntity(id);
                yield entity == null || entity == camera.entity() && !camera.isDetached()
                        ? null : anchor(minecraft, entity, camera.position(), partialTick);
            }
            case ClientSpeaker.AtPoint(Vec3 point) -> Anchor.at(point);
            case ClientSpeaker.AtBlock(BlockPos pos) -> Anchor.at(anchor(pos));
            case ClientSpeaker.OnScreen _ -> null;
        };
    }

    /**
     * The point a block speaker's stack stands on, and its voice plays from: the middle of the block's top face, raised by
     * the gap an entity's bubble keeps above its head, so the tail stops just short of the block as it does of a head. It is
     * the same whatever the block's shape, so a slab's or a flower's bubble floats a little higher over it than a full
     * block's.
     *
     * @param pos the block's position
     * @return where the stack stands, in the level
     */
    public static Vec3 anchor(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos).add(0, 1 + ABOVE_HEAD, 0);
    }

    /**
     * A speaker's id in the overlap test, which must differ from every other speaker's in the frame and stay the same while
     * it speaks, so its rank holds from frame to frame. An entity's is its id, as it always was, which is never negative.
     * Any other speaker's is a hash of its exact place, well mixed and made negative, so it never meets an entity's, and two
     * speakers at different places share one with odds of about one in two billion. A block position's own hash would not
     * do: two blocks 31 apart along x and one apart in height share it.
     */
    private static int occlusionId(ClientSpeaker speaker) {
        long hash;
        switch (speaker) {
            case ClientSpeaker.OfEntity(int id) -> {
                return id;
            }
            case ClientSpeaker.AtPoint(Vec3 point) -> hash = HashCommon.mix(HashCommon.mix(HashCommon.mix(
                    Double.doubleToLongBits(point.x)) ^ Double.doubleToLongBits(point.y)) ^ Double.doubleToLongBits(point.z));
            case ClientSpeaker.AtBlock(BlockPos pos) -> hash = HashCommon.mix(pos.asLong());
            case ClientSpeaker.OnScreen(float x, float y) -> hash = HashCommon.mix((long) Float.floatToIntBits(x) << 32
                    | Integer.toUnsignedLong(Float.floatToIntBits(y)));
        }
        return (int) (hash ^ hash >>> 32) | Integer.MIN_VALUE;
    }

    /**
     * Where an entity's stack stands ({@link Anchor#ofEntity}): over the name tag attachment (or the top of its box), raised
     * more when its name tag shows, so the bubbles sit above it. A name tag its tab hides doesn't show: this reads the same
     * finished frame's marks as the game's name tags did ({@link NameTabs#hidesNameTag}), so the stack stands where the tag
     * isn't.
     */
    private static Anchor anchor(Minecraft minecraft, Entity entity, Vec3 cameraPos, float partialTick) {
        Vec3 attachment = entity.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick));
        if (attachment == null) {
            attachment = new Vec3(0, entity.getBbHeight(), 0);
        }
        return Anchor.ofEntity(entity.getPosition(partialTick).add(attachment), nameTagShowing(minecraft, entity, cameraPos),
                NameTabs.hidesNameTag(entity.getId()));
    }

    /**
     * Whether vanilla draws the entity's name tag, by its main rules: a visible custom name (a player's name always), or a
     * custom name under the crosshair; for a living entity, not with the HUD hidden, nor on the camera entity, an
     * invisible or ridden one, or a sneaking one 32 blocks off or more. Team visibility rules are left out.
     */
    private static boolean nameTagShowing(Minecraft minecraft, Entity entity, Vec3 cameraPos) {
        if (!entity.shouldShowName() && !(entity.hasCustomName() && entity == minecraft.crosshairPickEntity)) {
            return false;
        }
        if (!(entity instanceof LivingEntity)) {
            return true;
        }
        if (entity.isDiscrete() && entity.distanceToSqr(cameraPos) >= 32 * 32) {
            return false;
        }
        return !minecraft.gui.hud.isHidden() && entity != minecraft.getCameraEntity() && !entity.isVehicle()
                && (minecraft.player == null || !entity.isInvisibleTo(minecraft.player));
    }
}
