package net.slk.barks.client.style;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.skin.Skin;
import net.slk.barks.client.skin.SkinSpec;
import org.jspecify.annotations.Nullable;

/**
 * Fits a skin's art to a bubble, on one {@link Canvas} that the painter is handed as one image
 * ({@link BubblePainter#image}). One pixel of art is one font pixel of the bubble, and the art is never stretched.
 * <ul>
 * <li><b>The box</b>'s edge is the art's outline, {@code outline} in from each side of the art; the art outside it, the
 * overhang, lies outside the box, as a style's shadow does. The box is sized as a style's is, from its edge: the padding
 * round the text, never smaller than the corners inside the outline ({@link SkinSpec.Box#innerCorner}), widened for its tab
 * as a style's is ({@link TabPlace#widening}), and as far open as the box is ({@link Silhouette#open}). The text block sits
 * in the middle of whatever room the corners and the tab add, across and down, whether the skin centres its rows or not.
 * Its art is cut in nine: the corners are copied as drawn, overhang and all, and the edges and the middle repeat from
 * their start between them.</li>
 * <li><b>The tail</b>'s art hangs centred under the box, or under its droop, its top {@code overlap} rows over the box's
 * bottom rows. A thought whose tail no art draws has Barks's round dots instead, edged in the art's outline colour and
 * filled with its middle's.</li>
 * <li><b>The tab</b>'s art is cut in nine too, round the name, {@code inset} in from the box's left and over its top
 * {@code overlap} rows. A skin without tab art gets Barks's own tab in the skin's colours ({@link #tab}), sized and
 * outlined as a style's is ({@link TabPlace}). Either is painted only once the box is fully open, unless the tab has moved
 * off it, as a style's is.</li>
 * <li><b>A line's tint</b> multiplies the middle piece's colours, and nothing else's.</li>
 * </ul>
 * Each pixel of the tail and the tab is laid over what is beneath it: a clear one leaves it, and a see-through one is
 * blended over it.
 *
 * <p><b>Shapes and edges.</b> A shape's or an edge's own art ({@link SkinSpec#shapes}, {@link SkinSpec#edges}) is drawn in
 * place of the box's or the tail's, fitted as they are; where both have art for a part, the edge's is drawn, and what
 * neither draws is the skin's own. Barks then adds nothing of its own for what has art: no jags and no dots for a shape
 * with art, and nothing of an edge with art, which never bends. What has no art Barks cuts into the art laid for the box,
 * from its own outline ({@link Silhouette#outline}): a shout's jags, and the edge's spikes, puffs, ripples or droop. A
 * pixel of the box the outline leaves out is cleared. A pixel the outline adds past the box, or one inside it whose steps
 * to the outline's border ({@link BorderSteps}) are no longer what they are in the plain box, takes the art of the box's
 * nearest side at that depth: its edge piece's ring that many pixels in from the outline, at its place along the side,
 * or the middle piece when it is deeper than that side's corner. So a spike's tip is the outline's colour, and a ripple
 * carries the rings with it. The overhang is never bent: an edge's pixels lie over it, and the rest is as drawn. A mod's
 * edge ({@link BubbleBox#customEdge}) is cut in so too, as on a style's frame, and the art for its fallback edge isn't used.
 *
 * <p><b>Replies</b> are drawn in the reply's box art, or the skin's box, never a shape's or an edge's, with no tail; a lit
 * box, as the reply aimed at is, has every pixel {@code band} steps in from the outline's border in gold
 * ({@link Frame#AIMED_GOLD}), lit where that border is up or to the left. A shade, as the picked reply has, is laid over
 * every pixel painted. A skin in frames is drawn from the box's frame ({@link BubbleBox#artFrame}), taken round them.
 *
 * <p><b>Too big.</b> A bubble whose image would be wider or taller than {@link #MAX_IMAGE} is not painted, and its image is
 * never made: the painter hears how big it would have been ({@link BubblePainter#tooBig}), and the renderer draws the
 * bubble in the player's own style instead.
 */
public final class SkinPainter {
    /** The widest and tallest image a skin paints a bubble as, in pixels. */
    public static final int MAX_IMAGE = 512;
    /** How far Barks's own tab sits in from the box's left, on a skin without tab art. */
    private static final int TAB_INSET = 6;
    /** How many of the box's top rows Barks's own tab covers, on a skin without tab art. */
    private static final int TAB_OVERLAP = 4;
    /** Barks's own tab in no colours, for its size, which is the same in every skin's colours. */
    private static final TabLook BARKS_TAB = barksTab(0, 0, 0);
    private static final BarkEdge PLAIN = BarkEdge.plain();

    private SkinPainter() {
    }

    /**
     * Paints {@code box} in {@code skin}'s art as a bubble that is not a reply, with no shade: {@link #paint(Skin, BubbleBox,
     * boolean, int, BubblePainter)}.
     *
     * @param skin    the skin
     * @param box     what to draw around
     * @param painter receives the image, in one call to {@link BubblePainter#image}
     * @return where the box, the text, the tail's tip, the tab and its name are
     */
    public static BubbleMetrics paint(Skin skin, BubbleBox box, BubblePainter painter) {
        return paint(skin, box, false, 0, painter);
    }

    /**
     * Paints {@code box} in {@code skin}'s art, handing the painter one image, and reports where everything landed, as a
     * style does ({@link BubbleStyle#paint}). It draws the box's shape and edge, lit or not, at its frame of the art. An
     * image that would be wider or taller than {@link #MAX_IMAGE} is never made: the painter is told its size
     * ({@link BubblePainter#tooBig}) in place of the image, and gets where everything would have landed.
     *
     * @param skin    the skin
     * @param box     what to draw around
     * @param reply   whether the bubble is a reply: drawn in the reply's art, with no tail
     * @param shade   a colour laid over every pixel painted, as the picked reply has, or 0 for none
     * @param painter receives the image, in one call to {@link BubblePainter#image}, or its size alone, in one call to
     *                {@link BubblePainter#tooBig}
     * @return where the box, the text, the tail's tip, the tab and its name are; its top is the highest row painted above
     *         the box, the overhang's or the tab's
     */
    public static BubbleMetrics paint(Skin skin, BubbleBox box, boolean reply, int shade, BubblePainter painter) {
        SkinSpec spec = skin.spec();
        int frameY = frameY(skin, box.artFrame());
        Fit fit = new Fit(spec, box, reply);
        CustomEdge customEdge = fit.customEdge;
        SkinSpec.Box art = fit.art;
        SkinSpec.Tail tail = fit.tail;
        boolean dots = fit.dots;
        BarkEdge edge = fit.edge;
        BarkShape shape = fit.shape;
        SkinSpec.Sides outline = spec.outline();
        SkinSpec.Sides corner = fit.corner;
        SkinSpec.Sides pad = spec.padding();
        SkinSpec.Tab tabArt = fit.tabArt;
        TabPlace place = fit.place;
        int extra = fit.opening.widening();
        int w = fit.opening.width();
        int h = fit.opening.height();
        boolean showTab = box.showsTab();
        int tabX = showTab ? place.x() : 0;
        int tabY = showTab ? place.y() : 0;
        Silhouette.Outline o = Silhouette.outline(w, h, fit.outlined, 0, true);
        boolean body = !box.bodyHidden();
        // whether Barks's outline is other than the box: a shout's jags, or an edge, Barks's or a mod's
        boolean reshaped = body && (customEdge != null || edge.move() != BarkEdge.Move.PLAIN || shape == BarkShape.SHOUT);
        boolean gilded = body && box.lit();
        int band = spec.reply().map(SkinSpec.Reply::band).orElse(1);
        // the body's pixels, its border and its steps to it, when the art is cut to it or gilded along it
        Body shaped = reshaped || gilded ? new Body(o, Math.max(Math.max(Math.max(corner.left(), corner.top()),
                Math.max(corner.right(), corner.bottom())), band) + 1) : null;
        int tailX = tail == null ? 0 : w / 2 - tail.piece().width() / 2;
        int tailY = tail == null ? 0 : o.tailTop - tail.overlap();
        int tipY = tail != null ? tailY + tail.piece().height() - 1 : dots ? o.tipY : h;
        // the canvas holds the box's art with its overhang, what Barks adds past it, the tail and the tab
        int[] bounds = {-outline.left(), -outline.top(), w + outline.right(), h + outline.bottom()};
        if (reshaped || dots) {
            reach(o, shaped == null ? null : shaped.in, reshaped, dots, bounds);
        }
        if (tail != null) {
            include(bounds, tailX, tailY, tailX + tail.piece().width(), tipY + 1);
        }
        if (showTab) {
            include(bounds, tabX, tabY, tabX + place.width(), tabY + place.height());
        }
        // the text block in the middle of the room the corners leave round it and the box widened by for its tab, however
        // the skin aligns its rows
        int textX = pad.left() + (fit.roomX + extra) / 2;
        int textY = pad.top() + fit.roomY / 2;
        // the highest row painted above the box: the overhang's while the box shows, or the tab's when that is higher, so
        // the room taken above the box holds whatever the art draws there
        int above = Math.min(body ? -outline.top() : 0, tabY);
        int nameX = showTab ? tabX + place.nameX() : 0;
        int nameY = showTab ? tabY + place.nameY() : 0;
        BubbleMetrics metrics = new BubbleMetrics(w, h, textX, textY, w / 2, tipY, above, nameX, nameY);
        int imageWidth = bounds[2] - bounds[0];
        int imageHeight = bounds[3] - bounds[1];
        if (imageWidth > MAX_IMAGE || imageHeight > MAX_IMAGE) {
            painter.tooBig(imageWidth, imageHeight);
            return metrics;
        }
        Canvas canvas = new Canvas(bounds[0], bounds[1], imageWidth, imageHeight);
        if (body) {
            Laid laid = new Laid(art, -outline.left(), -outline.top(), outline.left() + w + outline.right(),
                    outline.top() + h + outline.bottom());
            lay(canvas, skin, laid, frameY, box.tint());
            if (shaped != null) {
                cutIn(canvas, skin, laid, shaped, reshaped, gilded ? band : -1, outline, corner, w, h, frameY, box.tint());
            }
        }
        if (tail != null) {
            layTail(canvas, skin, tail, tailX, tailY, frameY, o);
        }
        if (dots) {
            int fill = centreColour(skin, art, frameY);
            dots(canvas, o, outlineColour(skin, art, outline, frameY),
                    box.tint().isPresent() ? tinted(fill, box.tint().getAsInt()) : fill);
        }
        if (showTab) {
            if (tabArt != null) {
                lay(canvas, skin, new Laid(tabArt.box(), tabX, tabY, place.width(), place.height()), frameY,
                        OptionalInt.empty());
            } else {
                FramePainter.paintTab(canvas, tab(skin, frameY).frame(), place.outline(), place.width(), place.height(),
                        tabX, tabY);
            }
        }
        if (shade != 0) {
            shade(canvas, shade);
        }
        canvas.emitImage(painter);
        return metrics;
    }

    /**
     * Returns how far {@code box} has opened in {@code skin}'s art, in whole pixels, as
     * {@link #paint(Skin, BubbleBox, boolean, int, BubblePainter)} paints it ({@link BubbleStyle#opening}): its size
     * from the art drawn for it, widened for its tab, and how many rows of the tail Barks hangs show while only the tail
     * does, whose rows the tail's art shows too.
     *
     * @param skin  the skin
     * @param box   what to draw around
     * @param reply whether the bubble is a reply: drawn in the reply's art, with no tail
     * @return the opening
     */
    public static Opening opening(Skin skin, BubbleBox box, boolean reply) {
        return new Fit(skin.spec(), box, reply).opening;
    }

    /**
     * How a box is fitted to a skin's art, before a pixel of it is painted: the art drawn for it, its tail, the box Barks
     * outlines for what has no art, its tab's place, and its opening. {@link #paint} paints from it, and {@link #opening}
     * reads its opening, so the two size a box alike.
     */
    private static final class Fit {
        /** The mod's edge drawn, which has no art; null for none, and for a reply. */
        final @Nullable CustomEdge customEdge;
        /** The box's art: the reply's, or else the edge's, the shape's or the skin's own. */
        final SkinSpec.Box art;
        /** The tail's art; null for no tail, and for a thought whose tail no art draws, which has Barks's dots. */
        final SkinSpec.@Nullable Tail tail;
        /** Whether the tail is Barks's dots. */
        final boolean dots;
        /** The edge Barks outlines: the box's, or plain when the edge has art, which never bends. */
        final BarkEdge edge;
        /** The shape Barks outlines: a thought for the dots, a speech bubble for a shape or an edge with art. */
        final BarkShape shape;
        /** The art's corners as they show inside its outline, which is the box's edge. */
        final SkinSpec.Sides corner;
        /** The tab's art; null for no tab, and for a skin without tab art, which has Barks's own tab. */
        final SkinSpec.@Nullable Tab tabArt;
        /** Where the tab goes and how big it is; null for no tab. */
        final @Nullable TabPlace place;
        /** The box Barks outlines ({@link Silhouette#outline}): its shape, edge and tail as above, with no tab. */
        final BubbleBox outlined;
        /** How far it has opened, its tail shown and widened for its tab, in whole pixels. */
        final Opening opening;
        /**
         * How much wider than the padded text the art's corners make the box, before its tab widens it; 0 when the padded
         * text is as wide as the corners or wider.
         */
        final int roomX;
        /** How much taller than the padded text the art's corners make the box; 0 when it is as tall as them or taller. */
        final int roomY;

        Fit(SkinSpec spec, BubbleBox box, boolean reply) {
            // the art drawn: the reply's, or else the edge's, the shape's or the skin's own, part by part; a mod's edge has
            // no art, and its fallback's isn't drawn
            customEdge = reply ? null : box.customEdge();
            SkinSpec.Part shapeArt = reply ? null : spec.shapes().get(box.shape());
            SkinSpec.Part edgeArt = reply || customEdge != null ? null : spec.edges().get(box.edge().move());
            art = reply ? spec.reply().flatMap(SkinSpec.Reply::box).orElse(spec.box())
                    : drawn(edgeArt, shapeArt, SkinSpec.Part::box).orElse(spec.box());
            boolean tailed = box.tail() && !reply;
            // a thought whose tail nothing draws has Barks's dots
            tail = !tailed ? null : drawn(edgeArt, shapeArt, SkinSpec.Part::tail)
                    .orElse(box.shape() == BarkShape.THOUGHT && shapeArt == null ? null : spec.tail());
            dots = tailed && tail == null;
            // Barks's outline of what has no art: the edge unless it has art, and the shout's jags unless either has
            edge = edgeArt == null ? box.edge() : PLAIN;
            shape = dots ? BarkShape.THOUGHT : shapeArt != null || edgeArt != null ? BarkShape.SPEECH : box.shape();
            corner = art.innerCorner(spec.outline());
            SkinSpec.Sides pad = spec.padding();
            // the tab, when the box has one: the tab art round the name, or else Barks's own in the skin's colours, which
            // is the same size in any colours
            boolean hasTab = box.tabWidth() > 0;
            tabArt = hasTab ? spec.tab().orElse(null) : null;
            place = !hasTab ? null : tabArt != null ? artTab(tabArt, box.tabWidth())
                    : TabPlace.of(BARKS_TAB, box.tabWidth());
            int paddedWidth = pad.left() + box.textWidth() + pad.right();
            int paddedHeight = pad.top() + box.textHeight() + pad.bottom();
            int fullWidth = Math.max(paddedWidth, corner.left() + corner.right());
            int fullHeight = Math.max(paddedHeight, corner.top() + corner.bottom());
            roomX = fullWidth - paddedWidth;
            roomY = fullHeight - paddedHeight;
            int extra = hasTab ? place.widening(fullWidth, box.tabWiden()) : 0;
            outlined = new BubbleBox(box.textWidth(), box.textHeight(), shape, tailed, box.tint(), box.darkness(), edge,
                    box.edgeFrame(), box.widthOpen(), box.heightOpen(), box.tailReveal(), box.bodyHidden(), 0, 1f, false,
                    false, 0, customEdge);
            opening = Silhouette.opening(fullWidth, fullHeight, extra, outlined, true);
        }
    }

    /**
     * Returns the name tab a skin's style reports ({@link BubbleStyle#tab}): Barks's own, drawn as a style's tab is, in
     * the skin's colours. Its outline is the box art's outline pixel halfway down its left side, and its fill the middle
     * piece's centre pixel; it has no shadow, as Barks adds none to a skin. It sits 6 in from the box's left and over its
     * top 4 rows. Only a skin without tab art is painted with it, but the name on any skin's tab is in its colour: the tab
     * art's text colour, or the skin's text colour without tab art, never in capitals.
     *
     * @param skin the skin
     * @return the tab's look
     */
    public static TabLook tab(Skin skin) {
        return tab(skin, 0);
    }

    /** {@link #tab(Skin)}, in the colours of the skin's frame {@code frameY} rows down its picture. */
    private static TabLook tab(Skin skin, int frameY) {
        SkinSpec spec = skin.spec();
        int outline = outlineColour(skin, spec.box(), spec.outline(), frameY);
        int fill = centreColour(skin, spec.box(), frameY);
        int name = spec.tab().map(SkinSpec.Tab::textColor).orElse(spec.text().color());
        return barksTab(outline, fill, name);
    }

    /**
     * Barks's own tab in these colours: one band of outline round the fill, Barks's tab padding and no shadow, 6 in from the
     * box's left and over its top 4 rows.
     */
    private static TabLook barksTab(int outline, int fill, int name) {
        return new TabLook(new Frame(List.of(Frame.Band.of(outline)), fill, fill, false, List.of(), Frame.Pad.TAB), name,
                TAB_INSET, TAB_OVERLAP, false);
    }

    /** The box art's outline pixel halfway down its left side, in the frame {@code frameY} rows down the picture. */
    private static int outlineColour(Skin skin, SkinSpec.Box art, SkinSpec.Sides outline, int frameY) {
        SkinSpec.Piece piece = art.piece();
        return skin.pixel(piece.x() + outline.left(), piece.y() + piece.height() / 2 + frameY);
    }

    /** The box art's middle piece's centre pixel, in the frame {@code frameY} rows down the picture. */
    private static int centreColour(Skin skin, SkinSpec.Box art, int frameY) {
        SkinSpec.Piece piece = art.piece();
        SkinSpec.Sides corner = art.corner();
        return skin.pixel(piece.x() + corner.left() + (piece.width() - corner.left() - corner.right()) / 2,
                piece.y() + corner.top() + (piece.height() - corner.top() - corner.bottom()) / 2 + frameY);
    }

    /**
     * Returns how far down the picture the frame drawn starts: frame {@code artFrame}, taken round the skin's frames, each
     * the picture's height over their number. 0 for a still skin.
     */
    private static int frameY(Skin skin, int artFrame) {
        Optional<SkinSpec.Animation> animation = skin.spec().animation();
        if (animation.isEmpty()) {
            return 0;
        }
        int frames = animation.get().frames();
        return Math.floorMod(artFrame, frames) * (skin.height() / frames);
    }

    /** The art of one part, the box's or the tail's: the edge's if it has it, or else the shape's, or none. */
    private static <T> Optional<T> drawn(SkinSpec.Part edge, SkinSpec.Part shape, Function<SkinSpec.Part, Optional<T>> part) {
        Optional<T> art = edge == null ? Optional.empty() : part.apply(edge);
        return art.isPresent() || shape == null ? art : part.apply(shape);
    }

    /**
     * Grows {@code bounds}, {left, top, right, bottom} with right and bottom exclusive, to hold what Barks paints of its
     * outline {@code o}: the body with its edge when the box is {@code reshaped}, its pixels {@code inBody}
     * ({@link Body#in}), and the dots when it has {@code dots}. Each row's first and last such pixel bound it.
     */
    private static void reach(Silhouette.Outline o, boolean[] inBody, boolean reshaped, boolean dots, int[] bounds) {
        for (int gy = o.paintedFrom(); gy < o.paintedTo(); gy++) {
            int row = gy * o.width;
            int first = 0;
            while (first < o.width && !(reshaped && inBody[row + first] || dots && o.tail(row + first))) {
                first++;
            }
            if (first == o.width) {
                continue;
            }
            int last = o.width - 1;
            while (!(reshaped && inBody[row + last] || dots && o.tail(row + last))) {
                last--;
            }
            include(bounds, first + o.left, gy + o.top, last + o.left + 1, gy + o.top + 1);
        }
    }

    /** Grows {@code bounds}, {left, top, right, bottom} with right and bottom exclusive, to hold another such rectangle. */
    private static void include(int[] bounds, int left, int top, int right, int bottom) {
        bounds[0] = Math.min(bounds[0], left);
        bounds[1] = Math.min(bounds[1], top);
        bounds[2] = Math.max(bounds[2], right);
        bounds[3] = Math.max(bounds[3], bottom);
    }

    /**
     * Lays a box's art cut in nine as {@code laid} says: its corners as drawn, and its edges and middle repeating from
     * their start between them ({@link #slices}), from the frame {@code frameY} rows down the picture. With a tint, the
     * middle piece's pixels are multiplied by it ({@link #tinted}).
     */
    private static void lay(Canvas canvas, Skin skin, Laid laid, int frameY, OptionalInt tint) {
        SkinSpec.Piece piece = laid.art.piece();
        for (int j = 0; j < laid.rows.length; j++) {
            int artY = laid.rows[j];
            for (int i = 0; i < laid.columns.length; i++) {
                int artX = laid.columns[i];
                int argb = skin.pixel(piece.x() + artX, piece.y() + artY + frameY);
                if (tint.isPresent() && laid.middle(artX, artY)) {
                    argb = tinted(argb, tint.getAsInt());
                }
                over(canvas, laid.x0 + i, laid.y0 + j, argb);
            }
        }
    }

    /**
     * Cuts Barks's outline into the box's art laid over a box {@code w} by {@code h}, when the box is {@code reshaped}, and
     * gilds its band, in one pass over the outline from its bottom right, as each pixel's steps from the outline's border
     * are counted ({@link Body}).
     *
     * <p>Cutting clears the box's pixels the outline leaves out, and gives each pixel the outline adds past the box, and
     * each inside it now a different number of steps from the outline's border than in the plain box, the art of the box's
     * nearest side at its depth ({@link #ring}). A pixel as deep as the middle that already holds the middle keeps it. The
     * overhang, outside the box, is left as it is but where the outline lies over it.
     *
     * <p>Gilding turns every pixel of the body {@code band} steps in from its border gold ({@link Frame#AIMED_GOLD}): lit
     * where that border is up or to the left, and shaded where it is down or to the right, as a style's lit band 1 is. It
     * comes after the cut, so a pixel both cut and gilded is gold.
     *
     * @param band the band gilded, or -1 for none
     */
    private static void cutIn(Canvas canvas, Skin skin, Laid laid, Body shaped, boolean reshaped, int band,
                              SkinSpec.Sides outline, SkinSpec.Sides corner, int w, int h, int frameY, OptionalInt tint) {
        Silhouette.Outline o = shaped.outline;
        boolean[] in = shaped.in;
        boolean[] border = shaped.border;
        int[] upLeft = shaped.upLeft;
        BorderSteps counting = shaped.counting;
        int cap = shaped.cap;
        int[] columns = laid.columns;
        int[] rows = laid.rows;
        int width = o.width;
        int from = o.paintedFrom();
        int to = o.paintedTo();
        // the middle's column at each of the grid's columns, and its row at each of its rows, as the middle repeats
        int[] alongX = new int[width];
        int[] alongY = new int[o.height];
        if (reshaped) {
            for (int gx = 0; gx < width; gx++) {
                alongX[gx] = laid.alongX(gx + o.left);
            }
            for (int gy = from; gy < to; gy++) {
                alongY[gy] = laid.alongY(gy + o.top);
            }
            // the box's rows with nothing painted are left out whole
            for (int y = 0; y < h; y++) {
                if (y - o.top < from || y - o.top >= to) {
                    for (int x = 0; x < w; x++) {
                        canvas.set(x, y, 0);
                    }
                }
            }
        }
        // The pass counts each pixel's steps from the bottom right, as BorderSteps.count's second pass does, and paints it as
        // soon as they are known. The outline's grid holds the whole box, so every pixel of the box's rows painted is passed.
        for (int gy = to - 1; gy >= from; gy--) {
            counting.startRow();
            int y = gy + o.top;
            boolean boxRow = y >= 0 && y < h;
            for (int gx = width - 1, i = gy * width + gx; gx >= 0; gx--, i--) {
                int counted;
                if (border[i]) {
                    counting.border(gx);
                    counted = 0;
                } else {
                    counted = counting.inside(gx, upLeft[i]);
                }
                int x = gx + o.left;
                if (!in[i]) {
                    if (reshaped && boxRow && x >= 0 && x < w) {
                        canvas.set(x, y, 0);
                    }
                    continue;
                }
                int steps = BorderSteps.steps(counted);
                if (reshaped) {
                    boolean inBox = boxRow && x >= 0 && x < w;
                    if (!inBox || steps != Math.min(cap, Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y)))) {
                        int side = side(x, y, w, h);
                        if (!inBox || steps < depth(corner, side)
                                || !laid.middle(columns[x - laid.x0], rows[y - laid.y0])) {
                            canvas.set(x, y, ring(skin, laid, outline, corner, frameY, tint, steps, side, alongX[gx],
                                    alongY[gy]));
                        }
                    }
                }
                if (steps == band) {
                    boolean lit = border[i] ? i < width || i % width == 0 || !in[i - width] || !in[i - 1]
                            : BorderSteps.lit(counted);
                    canvas.set(x, y, lit ? Frame.AIMED_GOLD.lit() : Frame.AIMED_GOLD.shaded());
                }
            }
        }
    }

    /**
     * Returns the art at {@code steps} in from the outline on {@code side} of the box, at a pixel's place along it: that
     * side's edge piece's ring {@code steps} pixels in from the outline, at the column (or row) of the edge piece the place
     * falls on as the edge repeats, carried on past the box's ends; or, for a pixel as deep as that side's corner or deeper,
     * the middle piece at that place, tinted as the middle is.
     *
     * @param corner the corners inside the outline, which say how deep each side's rings go
     * @param alongX the middle's column at the pixel's place, as it repeats across the box ({@link Laid#alongX})
     * @param alongY the middle's row at the pixel's place, as it repeats down the box ({@link Laid#alongY})
     */
    private static int ring(Skin skin, Laid laid, SkinSpec.Sides outline, SkinSpec.Sides corner, int frameY, OptionalInt tint,
                            int steps, int side, int alongX, int alongY) {
        SkinSpec.Piece piece = laid.art.piece();
        int artX = alongX;
        int artY = alongY;
        boolean edge = steps < depth(corner, side);
        if (edge) {
            switch (side) {
                case BorderSteps.UP -> artY = outline.top() + steps;
                case BorderSteps.LEFT -> artX = outline.left() + steps;
                case BorderSteps.DOWN -> artY = piece.height() - 1 - outline.bottom() - steps;
                default -> artX = piece.width() - 1 - outline.right() - steps;
            }
        }
        int argb = skin.pixel(piece.x() + artX, piece.y() + artY + frameY);
        return !edge && tint.isPresent() ? tinted(argb, tint.getAsInt()) : argb;
    }

    /** How deep {@code side}'s corner reaches in from the outline: how many rings that side's edge piece has. */
    private static int depth(SkinSpec.Sides corner, int side) {
        return switch (side) {
            case BorderSteps.UP -> corner.top();
            case BorderSteps.LEFT -> corner.left();
            case BorderSteps.DOWN -> corner.bottom();
            default -> corner.right();
        };
    }

    /**
     * Returns the side of a box {@code w} by {@code h} that {@code (x, y)} is nearest, as {@link BorderSteps#UP} and the
     * rest: inside the box, the side fewest pixels away, a tie going up, then left, then down, then right; outside it, the
     * side it lies past, or past a corner the side it lies less far past.
     */
    private static int side(int x, int y, int w, int h) {
        int up = y;
        int left = x;
        int down = h - 1 - y;
        int right = w - 1 - x;
        int least = Math.min(Math.min(up, left), Math.min(down, right));
        if (least >= 0) {
            return up == least ? BorderSteps.UP : left == least ? BorderSteps.LEFT
                    : down == least ? BorderSteps.DOWN : BorderSteps.RIGHT;
        }
        int side = BorderSteps.UP;
        int past = Integer.MIN_VALUE;
        if (up < 0) {
            past = up;
        }
        if (left < 0 && left > past) {
            side = BorderSteps.LEFT;
            past = left;
        }
        if (down < 0 && down > past) {
            side = BorderSteps.DOWN;
            past = down;
        }
        if (right < 0 && right > past) {
            side = BorderSteps.RIGHT;
        }
        return side;
    }

    /**
     * Lays the tail's art with its top-left pixel at {@code (x0, y0)}, from the frame {@code frameY} rows down the picture.
     * While only the tail shows, its rows show from its tip up as Barks's own tail's do from its tip
     * ({@link Silhouette.Outline#tailRowShows}): as many of its bottom rows as Barks's tail in {@code o} shows. Otherwise
     * every row shows.
     */
    private static void layTail(Canvas canvas, Skin skin, SkinSpec.Tail tail, int x0, int y0, int frameY,
                                Silhouette.Outline o) {
        SkinSpec.Piece piece = tail.piece();
        int tip = y0 + piece.height() - 1;
        for (int j = 0; j < piece.height(); j++) {
            if (!o.tailRowShows(y0 + j - tip + o.tipY)) {
                continue;
            }
            for (int i = 0; i < piece.width(); i++) {
                over(canvas, x0 + i, y0 + j, skin.pixel(piece.x() + i, piece.y() + j + frameY));
            }
        }
    }

    /**
     * Paints the thought dots of {@code o} that show: their pixels with a pixel of no dot beside them in {@code outline},
     * and the rest, inside, in {@code fill}.
     */
    private static void dots(Canvas canvas, Silhouette.Outline o, int outline, int fill) {
        for (int[] span : o.spans()) {
            int y = span[0];
            if (!o.tailRowShows(y)) {
                continue;
            }
            for (int x = span[1]; x < span[2]; x++) {
                boolean inside = o.tail(x - 1, y) && o.tail(x + 1, y) && o.tail(x, y - 1) && o.tail(x, y + 1);
                canvas.set(x, y, inside ? fill : outline);
            }
        }
    }

    /** Lays {@code shade} over every pixel of the canvas that has anything painted. */
    private static void shade(Canvas canvas, int shade) {
        int[] px = canvas.pixels();
        for (int i = 0; i < px.length; i++) {
            if (px[i] >>> 24 != 0) {
                px[i] = Frame.over(px[i], shade);
            }
        }
    }

    /**
     * Returns which of the art's columns, or rows, lands at each place of a span {@code n} long, from art {@code length}
     * long whose corners are {@code lo} and {@code hi}: the corners' as drawn at the ends, and between them the middle's,
     * repeating from its start, so the {@code k}th tile is the middle's columns from the left. A span shorter than the two
     * corners, as a box has for a moment while it opens, keeps the outer part of each, meeting in the middle.
     *
     * @return the art's column or row for each place, counted from the art's left or top
     */
    static int[] slices(int n, int lo, int hi, int length) {
        int first = middleStart(n, lo, hi);
        int last = n < lo + hi ? n - first : hi;
        int middle = length - lo - hi;
        int[] at = new int[n];
        for (int i = 0; i < n; i++) {
            at[i] = i < first ? i : i >= n - last ? length - (n - i) : lo + (i - first) % middle;
        }
        return at;
    }

    /**
     * Returns where the middle starts in a span {@code n} long whose corners are {@code lo} and {@code hi}
     * ({@link #slices}): after the first corner, or, in a span shorter than the two, after the part of it that is kept.
     */
    private static int middleStart(int n, int lo, int hi) {
        return n < lo + hi ? Math.min(lo, n - Math.min(hi, n / 2)) : lo;
    }

    /** {@code argb} with each of its red, green and blue times the tint's, over 255; its alpha is kept. */
    static int tinted(int argb, int tint) {
        int out = argb & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            out |= ((argb >>> shift) & 0xFF) * ((tint >>> shift) & 0xFF) / 255 << shift;
        }
        return out;
    }

    /**
     * Lays a pixel over what the canvas holds at {@code (x, y)}: a clear one leaves it, an opaque one replaces it, and one
     * between is blended over it ({@link Frame#over}).
     */
    private static void over(Canvas canvas, int x, int y, int argb) {
        if (argb == 0) {
            return;
        }
        int beneath = argb >>> 24 == 0xFF ? 0 : canvas.get(x, y);
        canvas.set(x, y, beneath == 0 ? argb : Frame.over(beneath, argb));
    }

    /**
     * Returns where the tab art goes: its corners round a name {@code nameWidth} across, as far in and over the box as the
     * art says.
     */
    private static TabPlace artTab(SkinSpec.Tab art, int nameWidth) {
        SkinSpec.Sides corner = art.box().corner();
        return new TabPlace(corner.left() + nameWidth + corner.right(),
                corner.top() + FramePainter.TAB_TEXT_HEIGHT + corner.bottom(), art.inset(), art.overlap(), corner.left(),
                corner.top(), nameWidth);
    }

    /**
     * A box's art cut in nine and laid over a span {@code w} by {@code h} whose top-left pixel is {@code (x0, y0)}: which of
     * the art's columns and rows lands at each place ({@link #slices}), and where the middle's would land carried on past
     * them.
     */
    private static final class Laid {
        final SkinSpec.Box art;
        final int x0;
        final int y0;
        final int[] columns;
        final int[] rows;
        /** Where the middle starts across the span, and down it. */
        private final int firstX;
        private final int firstY;

        Laid(SkinSpec.Box art, int x0, int y0, int w, int h) {
            SkinSpec.Piece piece = art.piece();
            SkinSpec.Sides corner = art.corner();
            this.art = art;
            this.x0 = x0;
            this.y0 = y0;
            this.columns = slices(w, corner.left(), corner.right(), piece.width());
            this.rows = slices(h, corner.top(), corner.bottom(), piece.height());
            this.firstX = middleStart(w, corner.left(), corner.right());
            this.firstY = middleStart(h, corner.top(), corner.bottom());
        }

        /** Whether the art's column {@code artX} and row {@code artY} are both the middle piece's. */
        boolean middle(int artX, int artY) {
            SkinSpec.Sides corner = art.corner();
            return artX >= corner.left() && artX < art.piece().width() - corner.right() && artY >= corner.top()
                    && artY < art.piece().height() - corner.bottom();
        }

        /** The middle's column at {@code x} as it repeats across the span, carried on past the span's ends. */
        int alongX(int x) {
            SkinSpec.Sides corner = art.corner();
            return corner.left() + Math.floorMod(x - x0 - firstX, art.piece().width() - corner.left() - corner.right());
        }

        /** The middle's row at {@code y} as it repeats down the span, carried on past the span's ends. */
        int alongY(int y) {
            SkinSpec.Sides corner = art.corner();
            return corner.top() + Math.floorMod(y - y0 - firstY, art.piece().height() - corner.top() - corner.bottom());
        }
    }

    /**
     * Barks's outline of a bubble's body, its box with its edge and the drip, but not its tail, as a skin's art is cut to
     * it: which of its pixels are the body, which are outside it or on its border, and each inside pixel's fewer steps up
     * or left to the border, counted up to {@code cap} ({@link BorderSteps#upLeftRow}), all worked out in one pass down the
     * grid's painted rows. {@link #cutIn} counts the rest of the steps as it paints.
     */
    private static final class Body {
        final Silhouette.Outline outline;
        final int cap;
        /** Whether each pixel of the outline's grid is the body ({@link Silhouette.Outline#body(int)}). */
        final boolean[] in;
        /** Whether each pixel of the painted rows is outside the body or on its border; the other rows' aren't used. */
        final boolean[] border;
        /** The counting, ready for its second pass. */
        final BorderSteps counting;
        /** Each inside pixel's count up or left. */
        final int[] upLeft;

        Body(Silhouette.Outline outline, int cap) {
            this.outline = outline;
            this.cap = cap;
            int width = outline.width;
            int height = outline.height;
            int from = outline.paintedFrom();
            int to = outline.paintedTo();
            in = new boolean[width * height];
            border = new boolean[width * height];
            upLeft = new int[width * height];
            counting = new BorderSteps(width, cap);
            // Only the painted rows can hold the body. A row's border needs the rows either side of it, so each row's body is
            // read a row ahead of its border and its count up or left.
            if (from < to) {
                bodyRow(from);
            }
            for (int gy = from; gy < to; gy++) {
                if (gy + 1 < to) {
                    bodyRow(gy + 1);
                }
                int row = gy * width;
                if (gy == 0 || gy == height - 1) {
                    Arrays.fill(border, row, row + width, true); // the grid's rim
                } else {
                    border[row] = true;
                    border[row + width - 1] = true;
                    for (int i = row + 1, end = row + width - 1; i < end; i++) {
                        border[i] = !(in[i] & in[i - 1] & in[i + 1] & in[i - width] & in[i + width]);
                    }
                }
                counting.upLeftRow(border, gy, upLeft);
            }
            counting.endUpLeft();
        }

        /** Reads grid row {@code gy}'s body. */
        private void bodyRow(int gy) {
            for (int i = gy * outline.width, end = i + outline.width; i < end; i++) {
                in[i] = outline.body(i);
            }
        }
    }
}
