package net.slk.barks.client.render;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Supplier;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Opening;
import org.jspecify.annotations.Nullable;

/**
 * The bubbles' looks, each painted once for what it is painted from ({@link Key}) and kept: shared by every bubble whose
 * look is the same, at the same moment or later, the screen's bubbles, the HUD's and the replies alike, and keeping each
 * bubble's own moving looks while it shows. A moving edge's box takes only as many frames as the edge has pictures
 * ({@link BubbleBox#edgeFrame}), and a skin's only as many as its art, so once a bubble has gone round its pictures it
 * paints nothing more while the looks kept fit the budget, and a crowd saying the same line at once is painted once for
 * all of it. A box that opens, closes or widens for its tab is told apart by the whole pixels it comes to
 * ({@link BubbleStyle#opening}), so it is painted once for each size it passes through, not on every frame.
 *
 * <p>What it keeps is bounded by memory, not by count: every look's estimated heap ({@link #bytes(Painted)}) adds up to at
 * most {@link #BUDGET_BYTES}. Past that, the looks least lately drawn are given up first, and a bubble whose look was given
 * up paints it again when it next shows it, as every bubble did each time its box changed before looks were kept. The
 * renderer asks for each bubble's look on every frame it is drawn, or stacked out of view, so the look a bubble shows now
 * is among the most lately drawn. Only when each look was last drawn counts, though, not whether its bubble still shows:
 * a showing bubble's moving look it drew longest ago, as one of a long cycle of pictures, can be older than the last look
 * of a bubble just gone, and is given up before it, to be painted again when the bubble comes round to it. It holds no
 * GPU texture: a skinned bubble's texture is its own ({@link SkinTextures}). It is used on the client thread only.
 */
final class LookCache {
    /** The most heap the looks kept may take, by {@link #bytes(Painted)}: 64 MiB. */
    static final long BUDGET_BYTES = 64L * 1024 * 1024;
    /**
     * A look's own objects, with its key and its place in the map: the look, its box, its key, its lists, its tab's text
     * and its map entry, each with its header, rounded up.
     */
    static final int LOOK_BYTES = 512;
    /** A rectangle: its record, a 12-byte header and five ints, rounded to 8 bytes, and its reference in its list. */
    static final int RECT_BYTES = 40;
    /** An image's record and its pixel array's header, beside 4 bytes a pixel. */
    static final int IMAGE_BYTES = 48;

    /** The looks, least lately drawn first. */
    private final LinkedHashMap<Key, Painted> looks = new LinkedHashMap<>(256, 0.75f, true);
    private final long budget;
    /** The estimated heap of the looks kept. */
    private long bytes;

    /** Looks kept within {@link #BUDGET_BYTES}. */
    LookCache() {
        this(BUDGET_BYTES);
    }

    /**
     * Looks kept within a budget.
     *
     * @param budget the most heap the looks kept may take, in bytes, by {@link #bytes(Painted)}
     */
    LookCache(long budget) {
        if (budget < 1) {
            throw new IllegalArgumentException("a budget of " + budget + " bytes");
        }
        this.budget = budget;
    }

    /**
     * What a look is painted from, as {@link BubbleRenderer#paint} paints it, and so what tells two looks apart: the style,
     * the very same object; the box, by its equality, but for its amounts of opening, of its tail's showing and of its
     * widening for its tab, which change every frame while it opens or widens; those amounts as the whole pixels the style
     * paints them, its opening; how far its text is moved to keep it where it is in the box it opens to; whether the rows
     * are centred; whether it is a reply's; its shade; and the name on its tab while the box shows its tab. This is the
     * one place that says so.
     *
     * @param style   the look's style, a skin's or a built-in one, told apart from others by identity
     * @param box     what the style draws around the text, its amounts at rest ({@link BubbleBox#withoutAmounts})
     * @param opening how far the box has opened, its tail shown and widened for its tab, in the style's whole pixels
     *                ({@link BubbleRenderer#opening})
     * @param shiftX  how far its text is moved right while it opens or closes ({@link BubbleRenderer#textShiftX}); 0
     *                otherwise
     * @param shiftY  how far its text is moved down while it opens or closes ({@link BubbleRenderer#textShiftY}); 0
     *                otherwise
     * @param centred whether the text's rows are centred
     * @param reply   whether the box is a reply's, which a skin paints in its reply art
     * @param shade   the colour of a shade over the box, as 0xAARRGGBB; 0 for none
     * @param tabName the name on the box's tab while it shows ({@link BubbleBox#showsTab}); null otherwise
     */
    record Key(BubbleStyle style, BubbleBox box, Opening opening, int shiftX, int shiftY, boolean centred, boolean reply,
               int shade, @Nullable String tabName) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && style == k.style && box.equals(k.box) && opening.equals(k.opening)
                    && shiftX == k.shiftX && shiftY == k.shiftY && centred == k.centred && reply == k.reply
                    && shade == k.shade && Objects.equals(tabName, k.tabName);
        }

        @Override
        public int hashCode() {
            int h = System.identityHashCode(style);
            h = 31 * h + box.hashCode();
            h = 31 * h + opening.hashCode();
            h = 31 * h + shiftX;
            h = 31 * h + shiftY;
            h = 31 * h + Boolean.hashCode(centred);
            h = 31 * h + Boolean.hashCode(reply);
            h = 31 * h + shade;
            return 31 * h + Objects.hashCode(tabName);
        }
    }

    /**
     * Returns the key a look is kept under. Boxes whose amounts of opening, of their tail's showing and of their widening
     * differ, but come to the same pixels in the style, are the same look: a box that opens is painted again only when its
     * pixels change. A name shows only on a box that shows its tab, so it is left out of the key of a box that doesn't,
     * which is the same look whatever its name.
     *
     * @param style   the look's style
     * @param box     what the style draws around the text
     * @param centred whether the text's rows are centred
     * @param reply   whether the box is a reply's
     * @param shade   the colour of a shade over the box; 0 for none
     * @param tabName the name on the box's tab, or null for none
     * @return the key
     */
    static Key key(BubbleStyle style, BubbleBox box, boolean centred, boolean reply, int shade, @Nullable String tabName) {
        Objects.requireNonNull(style, "style");
        Opening opening = BubbleRenderer.opening(style, box, reply);
        int shiftX = 0;
        int shiftY = 0;
        if (BubbleRenderer.opensOrCloses(box)) {
            // the box it opens to, sized without painting it, as the paint measures it
            Opening rest = BubbleRenderer.opening(style, BubbleRenderer.atRest(box), reply);
            shiftX = BubbleRenderer.textShiftX(opening.width(), rest.width());
            shiftY = BubbleRenderer.textShiftY(opening.height(), rest.height());
        }
        return new Key(style, box.withoutAmounts(), opening, shiftX, shiftY, centred, reply, shade,
                box.showsTab() ? tabName : null);
    }

    /**
     * Returns the look kept under a key, the most lately drawn from now on, or paints it, keeps it and returns it. Keeping
     * it past the budget gives up the looks least lately drawn until the rest fit, never the one just painted.
     *
     * @param key   what the look is painted from
     * @param paint paints the look, as {@link BubbleRenderer#paint} would from the key
     * @return the look
     */
    Painted get(Key key, Supplier<Painted> paint) {
        Painted look = looks.get(key);
        if (look == null) {
            look = Objects.requireNonNull(paint.get(), "a look");
            looks.put(key, look);
            bytes += bytes(look);
            Iterator<Painted> eldest = looks.values().iterator();
            while (bytes > budget && looks.size() > 1) {
                bytes -= bytes(eldest.next());
                eldest.remove();
            }
        }
        return look;
    }

    /**
     * Returns a look's estimated heap, as the budget counts it: {@link #LOOK_BYTES}, {@link #RECT_BYTES} for each of its
     * rectangles and marks, and its image's {@link #IMAGE_BYTES} and 4 bytes a pixel of the array it holds.
     *
     * @param look the look
     * @return its bytes
     */
    static long bytes(Painted look) {
        long bytes = LOOK_BYTES + (long) RECT_BYTES * (look.rects().size() + look.marks().size());
        Image image = look.image();
        return image == null ? bytes : bytes + IMAGE_BYTES + 4L * image.argb().length;
    }

    /**
     * Returns how many looks are kept.
     *
     * @return the looks
     */
    int size() {
        return looks.size();
    }

    /**
     * Returns the estimated heap of the looks kept.
     *
     * @return at most the budget, by {@link #bytes(Painted)}, unless one look is bigger
     */
    long bytes() {
        return bytes;
    }

    /** Gives up every look: on a new level, a disconnect and a resource reload. */
    void clear() {
        looks.clear();
        bytes = 0;
    }
}
