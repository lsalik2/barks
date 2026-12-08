package net.slk.barks.client.style;

import java.util.Objects;
import java.util.OptionalInt;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.motion.Easing;
import org.jspecify.annotations.Nullable;

/**
 * What a style has to draw around a block of text, at one moment of the bubble's life.
 *
 * @param textWidth  width of the text block, in font pixels
 * @param textHeight height of the text block, in font pixels
 * @param shape      the bubble shape
 * @param tail       whether to draw a tail towards the speaker
 * @param tint       an RGB colour replacing the fill's colour, if present
 * @param darkness   opacity of the DEFAULT fill, 0 to 1
 * @param edge       the emotion's edge, drawn around the box in place of the shape's own; with a custom edge, its fallback
 * @param edgeFrame  which of its pictures a moving edge shows, so moments that look the same share a frame; 0 for an edge
 *                   that holds still, or under reduced motion ({@link #edgeFrame(BarkEdge, CustomEdge, float, boolean)})
 * @param widthOpen  how far open the box is sideways, as a multiple of its full width
 * @param heightOpen how far open the box is upward, as a multiple of its full height
 * @param tailReveal how much of the tail shows while the body is hidden, 0 to 1, from its tip up
 * @param bodyHidden whether only the tail shows
 * @param tabWidth   the width of the name on the box's tab, in font pixels, or 0 for no tab
 * @param tabWiden   how far the box has widened to hold its tab, from 0 to 1: a box narrower than its tab with its inset
 *                   either side widens that share of the way, while the tab itself is whole. 1 at rest; less while the
 *                   tab has just moved onto the box, or since it moved off it
 * @param lit        whether the box is lit, as the reply aimed at is: its gold band is drawn ({@link Frame#AIMED_GOLD}),
 *                   band 1 for a style, and the skin's {@code reply.band} for a skin
 * @param tabGone    whether its tab has moved to another bubble: the box is still widened for it as far as
 *                   {@code tabWiden} says, as it narrows back to its own width, but the tab is neither painted nor given
 *                   room above the box
 * @param artFrame   which frame of a skin's art to draw, counted from 0 and wrapping round its frames; 0 for a still skin,
 *                   and unused by the styles
 * @param customEdge a mod's edge, drawn in place of {@code edge} while it is on ({@link Silhouette#outline}), or null for
 *                   none: set only when the client can draw it now
 *                   ({@link net.slk.barks.client.effect.CustomMoves#customEdge})
 */
public record BubbleBox(int textWidth, int textHeight, BarkShape shape, boolean tail, OptionalInt tint,
                        float darkness, BarkEdge edge, int edgeFrame, float widthOpen, float heightOpen,
                        float tailReveal, boolean bodyHidden, int tabWidth, float tabWiden, boolean lit, boolean tabGone,
                        int artFrame, @Nullable CustomEdge customEdge) {
    private static final BarkEdge PLAIN = BarkEdge.plain();

    /** Refuses a missing edge. */
    public BubbleBox {
        Objects.requireNonNull(edge, "edge");
    }

    /** A box at a skin's first frame of art, as every style's box is, with no custom edge. */
    public BubbleBox(int textWidth, int textHeight, BarkShape shape, boolean tail, OptionalInt tint, float darkness,
                     BarkEdge edge, int edgeFrame, float widthOpen, float heightOpen, float tailReveal, boolean bodyHidden,
                     int tabWidth, float tabWiden, boolean lit, boolean tabGone) {
        this(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen, tailReveal,
                bodyHidden, tabWidth, tabWiden, lit, tabGone, 0, null);
    }

    /** A box carrying its tab, if it has one, rather than one its tab has moved off. */
    public BubbleBox(int textWidth, int textHeight, BarkShape shape, boolean tail, OptionalInt tint, float darkness,
                     BarkEdge edge, int edgeFrame, float widthOpen, float heightOpen, float tailReveal, boolean bodyHidden,
                     int tabWidth, float tabWiden, boolean lit) {
        this(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen, tailReveal,
                bodyHidden, tabWidth, tabWiden, lit, false);
    }

    /** An unlit box widened all the way to hold its tab, if it has one, as a box at rest is. */
    public BubbleBox(int textWidth, int textHeight, BarkShape shape, boolean tail, OptionalInt tint, float darkness,
                     BarkEdge edge, int edgeFrame, float widthOpen, float heightOpen, float tailReveal, boolean bodyHidden,
                     int tabWidth) {
        this(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen, tailReveal,
                bodyHidden, tabWidth, 1f, false);
    }

    /**
     * A box at rest: the shape's own edge, fully open, with its whole tail and its body showing, no tab, and unlit.
     *
     * @param textWidth  width of the text block, in font pixels
     * @param textHeight height of the text block, in font pixels
     * @param shape      the bubble shape
     * @param tail       whether to draw a tail towards the speaker
     * @param tint       an RGB colour replacing the fill's colour, if present
     * @param darkness   opacity of the DEFAULT fill, 0 to 1
     * @return the box
     */
    public static BubbleBox of(int textWidth, int textHeight, BarkShape shape, boolean tail, OptionalInt tint,
                               float darkness) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, PLAIN, 0, 1f, 1f, 1f, false, 0, 1f, false,
                false, 0, null);
    }

    /**
     * This box with a name tab holding a name {@code tabWidth} font pixels wide, or with no tab for 0, widened as far as
     * this box is ({@link #tabWiden}).
     *
     * @param tabWidth the name's width, in font pixels
     * @return the box
     */
    public BubbleBox withTab(int tabWidth) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box widened that share of the way to hold its tab, as while the tab has just moved onto it.
     *
     * @param tabWiden how far it has widened, from 0 to 1
     * @return the box
     */
    public BubbleBox widened(float tabWiden) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box lit, as the reply aimed at is, or unlit.
     *
     * @param lit whether its gold band is drawn: band 1 for a style, and the skin's {@code reply.band} for a skin
     * @return the box
     */
    public BubbleBox withLit(boolean lit) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box with its tab moved to another bubble, or carrying it: one its tab has left is still widened for it as far
     * as {@link #tabWiden} says, but its tab is neither painted nor given room.
     *
     * @param tabGone whether its tab has moved off it
     * @return the box
     */
    public BubbleBox withTabGone(boolean tabGone) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box at frame {@code artFrame} of a skin's art, as a skin with frames is drawn as they show.
     *
     * @param artFrame the frame, counted from 0; the skin takes it round its own frames
     * @return the box
     */
    public BubbleBox withArtFrame(int artFrame) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box with a mod's edge in place of its emotion's, or with none.
     *
     * @param customEdge the edge, or null for none
     * @return the box
     */
    public BubbleBox withCustomEdge(@Nullable CustomEdge customEdge) {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, widthOpen, heightOpen,
                tailReveal, bodyHidden, tabWidth, tabWiden, lit, tabGone, artFrame, customEdge);
    }

    /**
     * This box with the amounts a style paints in whole pixels at rest: open all the way across and up, its whole tail
     * showing while only its tail does, and widened all the way for its tab. Those amounts change every frame while the box
     * opens or widens, but a style paints only the pixels they come to, its {@link Opening} of the box: this box and that
     * opening together say what it is painted from. Whether only its tail shows is kept.
     *
     * @return the box
     */
    public BubbleBox withoutAmounts() {
        return new BubbleBox(textWidth, textHeight, shape, tail, tint, darkness, edge, edgeFrame, 1f, 1f, 1f, bodyHidden,
                tabWidth, 1f, lit, tabGone, artFrame, customEdge);
    }

    /**
     * Returns the frame of a box's edge's animation: which of its pictures the edge shows, so two moments that look the same
     * have the same frame, and their box is painted once ({@link Silhouette#outline} draws the same edge from either). It
     * is 0 for an edge that holds still and under reduced motion. From {@code t}, the whole ticks since the bubble showed:
     * <ul>
     * <li>a flickering spiky edge, whose spikes swap every 4 ticks: {@code 4 * floorMod(floorDiv(t, 4), 2)}, 0 or 4;
     * <li>a droopy edge that drips, with {@code c = floorMod(t, 40)}: {@code c < 28 ? c - c % 7 : c}, as the drip grows a
     * row every 7 ticks for 28 ticks, then falls a row a tick;
     * <li>a wobbly edge, which ripples once every {@code 20 / speed} ticks: {@code t % (20 / speed)} when that is a whole
     * number of ticks, and {@code t} when it isn't;
     * <li>a custom edge its code says is animated, as it was asked once for the line: {@code t}, as Barks can't tell when its
     * pictures repeat.
     * </ul>
     *
     * @param edge          the emotion's edge
     * @param customEdge    the mod's edge drawn in its place, or null for none
     * @param sinceShown    ticks since the bubble showed
     * @param reducedMotion whether motion is reduced
     * @return the frame, for {@link #edgeFrame()}
     */
    public static int edgeFrame(BarkEdge edge, @Nullable CustomEdge customEdge, float sinceShown, boolean reducedMotion) {
        if (reducedMotion) {
            return 0;
        }
        int t = (int) Math.floor(sinceShown);
        if (customEdge != null) {
            return customEdge.animated() ? t : 0;
        }
        return switch (edge.move()) {
            case SPIKY -> edge.flicker() ? 4 * Math.floorMod(Math.floorDiv(t, 4), 2) : 0;
            case WOBBLY -> {
                int cycle = Easing.cycleTicks(edge.speed());
                yield cycle > 0 ? Math.floorMod(t, cycle) : t;
            }
            case DROOPY -> {
                if (!edge.drip()) {
                    yield 0;
                }
                int c = Math.floorMod(t, 40);
                yield c < 28 ? c - c % 7 : c;
            }
            default -> 0;
        };
    }

    /**
     * Returns whether the box is fully open: its body shows, and it is open all the way across and up. Only a fully open
     * box shows its tab, and only once the newest bubble's box is does the speaker's tab move onto it.
     *
     * @return true when fully open
     */
    public boolean open() {
        return open(widthOpen, heightOpen, bodyHidden);
    }

    /**
     * Returns whether the box's name tab is painted: it has one that hasn't moved off it, and it is fully open. A style and a
     * skin paint the tab only then, so only then is the name on it drawn.
     *
     * @return true when the tab is painted
     */
    public boolean showsTab() {
        return tabWidth > 0 && !tabGone && open();
    }

    /**
     * Returns whether a box opened this far is fully open, as {@link #open()} says.
     *
     * @param widthOpen  how far open it is sideways
     * @param heightOpen how far open it is upward
     * @param bodyHidden whether only its tail shows
     * @return true when fully open
     */
    public static boolean open(float widthOpen, float heightOpen, boolean bodyHidden) {
        return !bodyHidden && widthOpen >= 1f && heightOpen >= 1f;
    }
}
