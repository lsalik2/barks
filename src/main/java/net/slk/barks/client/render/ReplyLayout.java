package net.slk.barks.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.client.BubbleLayout;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.motion.Easing;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.motion.SceneMotion;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.render.BubbleRenderState.Rect;
import net.slk.barks.client.render.BubbleRenderer.Kept;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.core.config.ClientConfig;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * Lays a speaker's replies out under its bubbles, in rows, and draws them, each frame, for {@link BubbleRenderer}. Where the
 * rows break and where a row starts ({@link #rows}, {@link #rowLeft}) is worked out apart from the game.
 *
 * <p>A reply is drawn as a bubble is, through the bubbles' text, look and paint, never a painter of its own: in the look of
 * the line it hangs under ({@link BubbleRenderer#style}), a skin's in its reply art, with no tail and no name tab, at
 * {@link #REPLY_SCALE}, its text whole, moved by {@link ReplyMotion}. A reply not aimed at is drawn at half strength: its box
 * and text at {@link #DIMMED} of their opacity, while its pictures, which can't fade, still show; through blocks, drawn as
 * their items' sprites, they are dimmed with its text ({@link BubbleRenderer#sprites}). The one aimed at, if the
 * player may pick it, is lit: drawn whole, its gold band showing ({@link #light}). A reply the player can't pick, another
 * player's, never lights. The one clicked stays whole, unlit, while the server answers, and the picked one is drawn whole
 * and shaded, black at 0.3 over its box in every style ({@link #shade}), and over all a skin paints. Replies take part in
 * the overlap test with other speakers' bubbles as bubbles do. A reply fades out close to the camera, as a bubble does
 * though nearer ({@link Placement#REPLY_NEAR_GONE}), and one faded by it to under a fifth of its opacity isn't aimed at
 * until it is back to 30% ({@link Placement#aimable}). With the player's Fade Up Close off, a reply doesn't fade up close,
 * and stays whole and aimable however close ({@link Placement#replyNear}).
 */
public final class ReplyLayout {
    /** The space between two replies in a row, in font pixels. */
    public static final int REPLY_GAP = 3;
    /** The space between two rows of replies, and between the top row and the speaker's bubbles, in font pixels. */
    public static final int ROW_GAP = 2;
    /** The scale a reply is drawn at, as an aside is: smaller than a line's bubble. */
    public static final float REPLY_SCALE = SceneMotion.ASIDE_SCALE;
    /** The shade over the picked reply's box, as 0xAARRGGBB: black at 0.3 opacity, in every style and skin. */
    public static final int PICKED_SHADE = 0x4D000000;
    /**
     * The strength a reply not aimed at is drawn at: its box and text at half their opacity. Its item pictures can't fade, and
     * still show: they hide only below {@link ItemPictures#MIN_ALPHA}, and the dimming doesn't count towards that
     * ({@link ItemPictures#shows}). Through blocks they are their items' sprites, which are dimmed as the text is.
     */
    public static final float DIMMED = 0.5f;

    /** The reply drawn lit last frame, which is painted lit again until the aim moves off it; null for none. */
    private static @Nullable Kept lit;

    private ReplyLayout() {}

    /**
     * Returns the strength a reply is drawn at: whole while it is lit, aimed at by the player who may pick it; while its pick
     * is sent and the server hasn't answered, though it isn't lit then; and once it is picked. {@link #DIMMED} otherwise.
     *
     * @param lit     whether it is lit
     * @param picked  whether it is the reply picked
     * @param pending whether it is the reply whose pick was sent, unanswered yet ({@link ClientReplies.ReplySet#pending})
     * @return its strength, as a factor on its opacity
     */
    public static float strength(boolean lit, boolean picked, boolean pending) {
        return lit || picked || pending ? 1f : DIMMED;
    }

    /**
     * The strength a reply of a set is drawn at, lit or not, as {@link #strength(boolean, boolean, boolean)} says from where
     * its set stands: the one rule both {@link #extract} and {@link #light} draw it by.
     */
    private static float strength(ClientReplies.ReplySet set, int index, boolean lit) {
        return strength(lit, set.picked() == index, set.pending() == index);
    }

    /**
     * What a frame's extraction hands the replies' share of it ({@link BubbleRenderer#extract}): the settings, the world
     * size of a font pixel, the bubbles' clock, the camera's axes, what is kept of each bubble, and where the bubbles drawn
     * and the overlap test are collected.
     *
     * @param font     the font
     * @param config   the client's config
     * @param pixel    the world size of a font pixel this frame, at a scale of 1, in blocks
     *                 ({@link BubbleRenderer#pixel()}): the replies' places and rectangles are worked out at it, as their
     *                 speakers' bubbles' are
     * @param skins    the skins the replies' looks are chosen from
     * @param now      the client tick the bubbles are drawn at
     * @param clock    the bubbles' partial tick
     * @param forward  the camera's forward axis
     * @param up       the camera's up axis
     * @param left     the camera's left axis
     * @param previous what was kept of each bubble last frame
     * @param current  what is kept of each bubble this frame
     * @param drawn    the bubbles drawn this frame, which each reply drawn joins
     * @param overlap  the overlap test, which each reply drawn takes part in
     */
    record Frame(Font font, ClientConfig config, float pixel, Skins skins, long now, float clock, Vector3fc forward,
                 Vector3fc up, Vector3fc left, Map<ClientBubble, Kept> previous, Map<ClientBubble, Kept> current,
                 List<Kept> drawn, Occlusion overlap) {
        /** Keeps what is kept of a set's replies for this frame, drawn or not, as a speaker's bubbles' is kept. */
        void keep(ClientReplies.ReplySet set) {
            for (ClientReplies.Reply reply : set.replies()) {
                Kept kept = previous.get(reply.bubble());
                if (kept != null) {
                    current.put(reply.bubble(), kept);
                }
            }
        }

        /** What is kept of a reply's bubble this frame: last frame's, or new. */
        Kept kept(ClientBubble bubble) {
            Kept kept = current.get(bubble);
            if (kept == null) {
                kept = new Kept(bubble, font);
                kept.updatePictures(true);
                current.put(bubble, kept);
            }
            return kept;
        }
    }

    /**
     * Draws a speaker's set of replies this frame, under its bubbles, and returns the room they take there.
     *
     * <p>The replies go into rows as their text, at their scale, fits {@link BubbleLayout#MAX_WIDTH} with the gaps between
     * them: a row holds as much reply text as a line's widest row does, whatever the style's padding. Each row is centred on
     * the speaker's anchor, the lowest on it and each other {@link #ROW_GAP} above the one below, and a row's replies line up
     * at its top, a skin's art above a box counted with the box. A reply stands on its own anchor, the middle of its box's
     * bottom edge, moved across the view from the speaker's, so it pops in and leaves about that point. Every reply is laid
     * out, so the rows stay put as they pop in; each that shows is drawn, at its
     * {@link #strength(boolean, boolean, boolean) strength}: the reply lit last frame lit again while its set is open, the one
     * clicked whole while its pick waits, and the picked one shaded. It joins the frame's bubbles at its speaker's place in
     * the walk, and the overlap test with its box at rest, as a bubble does, and if that box holds the crosshair it is offered
     * to the aim ({@link ReplyAim}).
     *
     * @param frame         this frame's share for the replies
     * @param set           the speaker's set
     * @param speaker       the speaking entity, whose pack rule the replies' look follows; null for a speaker that is none
     * @param relative      the speaker's anchor, relative to the camera
     * @param distance      the anchor's distance from the camera, in blocks
     * @param rangeDistance the distance the speaker's bubbles fade by, in blocks ({@link BubbleRenderer.Anchor#measured}),
     *                      which its replies fade by too, so a speaker's bubbles and replies fade together
     * @param occluder      the speaker's index in the overlap test, or -1 if it takes no part
     * @param order         the speaker's place in the frame's walk through the speakers
     * @return the room the rows take under the speaker's bubbles, in font pixels: their height, each row with
     *         {@link #ROW_GAP} above it, every reply laid out whether it has popped in or not. The bubbles stand on it as
     *         {@link ReplyRoom} eases it and holds it between sets
     */
    static int extract(Frame frame, ClientReplies.ReplySet set, @Nullable Entity speaker, Vec3 relative, double distance,
                       double rangeDistance, int occluder, int order) {
        ClientConfig config = frame.config();
        boolean reducedMotion = config.reducedMotion;
        float sinceShown = frame.now() - set.shownAt() + frame.clock();
        float sinceClosed = set.sinceClosed(frame.now(), frame.clock());
        List<ClientReplies.Reply> replies = set.replies();
        int count = replies.size();
        Kept[] kept = new Kept[count];
        int[] widths = new int[count];
        int[] texts = new int[count];
        int[] heights = new int[count];
        for (int i = 0; i < count; i++) {
            ClientBubble shown = replies.get(i).bubble();
            Kept reply = frame.kept(shown);
            boolean picked = set.picked() == i;
            move(reply, i, sinceShown, sinceClosed, picked, reducedMotion);
            boolean lighted = reply == lit && set.state() == ClientReplies.State.OPEN;
            reply.replySet = set;
            reply.reply = i; // before its look, which paints it as a reply
            // no tail, and never a name tab: a reply is no line of its speaker's
            BubbleRenderer.look(reply, shown, BubbleRenderer.style(reply, speaker, frame.skins(), config), config.kindColors,
                    (float) config.darkness, false, false, reducedMotion, frame.font(), lighted, picked ? PICKED_SHADE : 0);
            reply.strength = strength(set, i, lighted);
            Painted look = reply.look();
            widths[i] = Math.round(look.width() * REPLY_SCALE);
            texts[i] = Math.round(look.box().textWidth() * REPLY_SCALE);
            heights[i] = Math.round((look.bottom() - look.top()) * REPLY_SCALE);
            kept[i] = reply;
        }
        List<int[]> rows = rows(texts, BubbleLayout.MAX_WIDTH, REPLY_GAP);
        int bottom = 0;
        for (int r = rows.size() - 1; r >= 0; r--) {
            int[] row = rows.get(r);
            int height = 0;
            for (int i : row) {
                height = Math.max(height, heights[i]);
            }
            float x = rowLeft(widths, row, REPLY_GAP);
            for (int i : row) {
                place(frame, set, i, kept[i], x, bottom + height - heights[i], relative, distance, rangeDistance, occluder,
                        order);
                x += widths[i] + REPLY_GAP;
            }
            bottom += height + ROW_GAP;
        }
        return bottom;
    }

    /**
     * Works out what a reply does at this moment, as {@link BubbleRenderer#move} does for a bubble: its transform from
     * {@link ReplyMotion}, and its glyphs at rest, every one showing.
     */
    private static void move(Kept reply, int index, float sinceShown, float sinceClosed, boolean picked, boolean reducedMotion) {
        ReplyMotion.frame(reply.transform, index, sinceShown, sinceClosed, picked, reducedMotion);
        for (GlyphPose pose : reply.poses) {
            pose.reset();
        }
        reply.sinceShown = sinceShown;
        reply.showing = reply.poses.length;
        reply.dots = 0;
        reply.shrink = 0;
        reply.moving = ReplyMotion.moving(index, sinceShown, sinceClosed);
    }

    /**
     * Places a reply this frame, if it shows: its anchor, the middle of its box's bottom edge, {@code x} plus that far across
     * the view from the speaker's, and its lift; then adds it to the frame's bubbles, to the overlap test, and to the aim if
     * its box at rest holds the crosshair. Its opacity is its speaker's distance fade's, its motion's, its strength's and
     * its near fade's: it fades out as the camera comes near the middle of its box at rest, between
     * {@link Placement#REPLY_NEAR_FULL} and {@link Placement#REPLY_NEAR_GONE}, nearer than a line does, so a reply within
     * the player's reach can still be aimed at; with the player's Fade Up Close off it has none, so it is drawn whole and
     * aimable however close ({@link Placement#replyNear}). One too faint to draw, faded out up close too, is neither drawn
     * nor aimed at, and the attack key goes on as usual; one the near fade leaves under {@link Placement#REPLY_AIM_DOWN} of
     * its opacity is drawn while it shows, but isn't aimed at either until it is back to
     * {@link Placement#REPLY_AIM_UP} ({@link Placement#aimable}, kept by each reply). Its room in the rows is kept all the
     * same ({@link #extract}). One faded to under {@link Placement#NEAR_OCCLUDES_DOWN} by the near fade fades no farther
     * speaker's bubble in the overlap test until it is back over {@link Placement#NEAR_OCCLUDES_UP}
     * ({@link Placement#nearOccludes}, kept by each reply), as a line's bubble faded so doesn't ({@link BubbleRenderer}).
     *
     * @param x    x of the reply's box's left edge, relative to the speaker's anchor, in font pixels
     * @param lift how far above the speaker's anchor its box's bottom edge is, in font pixels
     */
    private static void place(Frame frame, ClientReplies.ReplySet set, int index, Kept reply, float x, int lift, Vec3 relative,
                              double distance, double rangeDistance, int occluder, int order) {
        Painted look = reply.look();
        Vector3fc left = frame.left();
        Vector3fc up = frame.up();
        float pixel = frame.pixel();
        double across = (x + (look.tipX() + 0.5) * REPLY_SCALE) * pixel; // a box with no tail has its tip there
        // The middle of its box at rest, which the near fade measures, relative to the camera: up the view from its anchor.
        double rise = (lift + (look.bottom() - look.top()) * REPLY_SCALE / 2) * pixel;
        double middleX = relative.x - left.x() * across + up.x() * rise;
        double middleY = relative.y - left.y() * across + up.y() * rise;
        double middleZ = relative.z - left.z() * across + up.z() * rise;
        float near = Placement.replyNear(Math.sqrt(middleX * middleX + middleY * middleY + middleZ * middleZ),
                frame.config().fadeUpClose);
        reply.nearOccludes = Placement.nearOccludes(near, reply.nearOccludes);
        reply.nearAimable = Placement.aimable(near, reply.nearAimable);
        float alpha = BubbleRenderer.distanceAlpha(reply.source, frame.config(), rangeDistance)
                * Easing.c01(reply.transform.alpha) * reply.strength * near;
        if (alpha < BubbleRenderer.MIN_ALPHA) {
            return; // so a reply faded out, close to the camera too, is never aimed at
        }
        Vec3 anchor = relative.add(-left.x() * across, -left.y() * across, -left.z() * across);
        reply.entry = null;
        reply.owner = set.speaker();
        reply.anchor = anchor;
        reply.distance = anchor.length();
        reply.alpha = alpha;
        reply.scale = REPLY_SCALE;
        reply.reach = 0;
        reply.lift = lift;
        reply.order = order;
        reply.speaker = occluder;
        reply.bubble = -1;
        frame.drawn().add(reply);
        double depth = dot(relative, frame.forward());
        if (!(depth > BubbleRenderer.MIN_OVERLAP_DEPTH)) {
            return;
        }
        // Its whole box at rest, in perspective-divided camera space, as a bubble's: the transform's scaling doesn't count.
        double x0 = -dot(relative, left) + x * pixel;
        double x1 = x0 + look.width() * REPLY_SCALE * pixel;
        double y0 = dot(relative, up) + lift * pixel;
        double y1 = y0 + (look.bottom() - look.top()) * REPLY_SCALE * pixel;
        if (occluder >= 0) {
            float margin = (float) (pixel * REPLY_SCALE / depth);
            reply.bubble = frame.overlap().addBubble(occluder, (float) (x0 / depth), (float) (y0 / depth), (float) (x1 / depth),
                    (float) (y1 / depth), margin, reply.faded, reply.nearOccludes);
        }
        // The crosshair is (0, 0), and the depth is above 0. Barely there up close, a reply isn't aimed at.
        if (x0 <= 0 && x1 >= 0 && y0 <= 0 && y1 >= 0 && reply.nearAimable) {
            ReplyAim.offer(set, index, distance, relative, reply);
        }
    }

    /**
     * Draws the reply lit that the aim says is, once every speaker's replies are drawn this frame: under the crosshair, the
     * player's to pick, open and within reach. It is drawn whole, its band 1 in gold in every style, and the one lit last
     * frame, if it is no longer, goes back to {@link #DIMMED}; each snaps, as the aim moves. A look is painted again only when
     * that changes: {@link #extract} draws the reply lit last frame lit again.
     *
     * @param frame this frame's share for the replies; null for a frame with none, which forgets the one lit
     * @param aimed what is kept of the reply to draw lit, already drawn this frame; null for none
     */
    static void light(@Nullable Frame frame, @Nullable Kept aimed) {
        if (frame == null) {
            lit = null;
            return;
        }
        if (lit != null && lit != aimed && lit.look().lit()) {
            relight(frame, lit, false);
        }
        if (aimed != null && !aimed.look().lit()) {
            relight(frame, aimed, true);
        }
        lit = aimed;
    }

    /**
     * Makes a reply's look again, lit or not, with the shade it has, and draws it at the strength that goes with that from
     * this frame on, by the rule {@link #extract} draws it by: its opacity, already worked out this frame at its old
     * strength, is moved to its new one.
     */
    private static void relight(Frame frame, Kept reply, boolean lighted) {
        ClientConfig config = frame.config();
        BubbleRenderer.look(reply, reply.source, reply.look().style(), config.kindColors, (float) config.darkness, false,
                false, config.reducedMotion, frame.font(), lighted, reply.look().shade());
        float strength = strength(Objects.requireNonNull(reply.replySet), reply.reply, lighted);
        reply.alpha *= strength / reply.strength;
        reply.strength = strength;
    }

    /**
     * Returns a shade over a box, as the picked reply has: rectangles in the shade's colour over every pixel its style painted
     * on the box, each pixel once, even where a style paints over itself. It darkens all the style painted on the box by the
     * same amount, in any style and whatever the player's darkness, and nothing else: the corners a style leaves clear, and
     * what it paints outside the box, such as a drop shadow, stay as they are. Rows of the box alike share their rectangles.
     *
     * @param painted the style's rectangles
     * @param width   the box's width
     * @param height  the box's height, without a tail
     * @param argb    the shade's colour, as 0xAARRGGBB
     * @return the shade's rectangles, which never overlap
     */
    static List<Rect> shade(List<Rect> painted, int width, int height, int argb) {
        List<Rect> shade = new ArrayList<>();
        if (width <= 0 || height <= 0) {
            return shade;
        }
        boolean[] covered = new boolean[width * height];
        for (Rect rect : painted) {
            for (int y = Math.max(rect.y0(), 0); y < Math.min(rect.y1(), height); y++) {
                for (int x = Math.max(rect.x0(), 0); x < Math.min(rect.x1(), width); x++) {
                    covered[y * width + x] = true;
                }
            }
        }
        List<int[]> runs = List.of();
        int from = 0;
        for (int y = 0; y <= height; y++) {
            List<int[]> row = y < height ? runs(covered, width, y) : List.of();
            if (!alike(row, runs)) {
                for (int[] run : runs) {
                    shade.add(new Rect(run[0], from, run[1], y, argb));
                }
                runs = row;
                from = y;
            }
        }
        return shade;
    }

    /** A row's runs of covered pixels, left to right, each as its first column and the column after its last. */
    private static List<int[]> runs(boolean[] covered, int width, int y) {
        List<int[]> runs = new ArrayList<>();
        int x = 0;
        while (x < width) {
            if (!covered[y * width + x]) {
                x++;
                continue;
            }
            int start = x;
            while (x < width && covered[y * width + x]) {
                x++;
            }
            runs.add(new int[] {start, x});
        }
        return runs;
    }

    /** Whether two rows have the same runs. */
    private static boolean alike(List<int[]> a, List<int[]> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!Arrays.equals(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static double dot(Vec3 a, Vector3fc b) {
        return a.x * b.x() + a.y * b.y() + a.z * b.z();
    }

    /**
     * Puts replies into rows, left to right: a reply joins the row while it fits there, after the gap, and otherwise starts the
     * next row. A reply wider than the row may be on its own takes a row of its own.
     *
     * @param widths   each reply's width, in order
     * @param maxWidth the widest a row may be
     * @param gap      the space between two replies in a row
     * @return the rows, top to bottom, each the indices of its replies, left to right; none for no replies
     */
    public static List<int[]> rows(int[] widths, int maxWidth, int gap) {
        List<int[]> rows = new ArrayList<>();
        int start = 0;
        int width = 0;
        for (int i = 0; i < widths.length; i++) {
            if (i > start && width + gap + widths[i] > maxWidth) {
                rows.add(range(start, i));
                start = i;
                width = 0;
            }
            width += (i > start ? gap : 0) + widths[i];
        }
        if (start < widths.length) {
            rows.add(range(start, widths.length));
        }
        return rows;
    }

    private static int[] range(int from, int to) {
        int[] row = new int[to - from];
        Arrays.setAll(row, i -> from + i);
        return row;
    }

    /**
     * Returns where a row starts, centred on the speaker's anchor: minus half its replies' widths and the gaps between them.
     *
     * @param widths each reply's width, by its index
     * @param row    the indices of the row's replies, left to right
     * @param gap    the space between two replies in a row
     * @return x of the row's left edge, relative to the anchor
     */
    public static float rowLeft(int[] widths, int[] row, int gap) {
        int width = 0;
        for (int i = 0; i < row.length; i++) {
            width += (i > 0 ? gap : 0) + widths[row[i]];
        }
        return -width / 2f;
    }
}
