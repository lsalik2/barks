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

/**
 * {@link SkinPainter} as it was before it worked out a reshaped body's border and steps and cut its art in one pass:
 * {@code reach}, {@code Body}'s border, {@code BorderSteps.count}, the two passes of {@code cutIn} and {@code gild}, each
 * over the whole grid. It is kept, unchanged, as the reference {@link SkinPainterEquivalenceTest} paints every look against;
 * see {@link SkinPainter} for what it paints.
 */
final class SkinPainterReference {
    /** The widest and tallest image a skin paints a bubble as, in pixels. */
    public static final int MAX_IMAGE = 512;
    /** How far Barks's own tab sits in from the box's left, on a skin without tab art. */
    private static final int TAB_INSET = 6;
    /** How many of the box's top rows Barks's own tab covers, on a skin without tab art. */
    private static final int TAB_OVERLAP = 4;
    private static final BarkEdge PLAIN = BarkEdge.plain();

    private SkinPainterReference() {
    }

    /**
     * Paints {@code box} in {@code skin}'s art as a bubble that is not a reply, with no shade: {@link #paint(Skin, BubbleBox,
     * boolean, boolean, int, BubblePainter)}.
     *
     * @param skin    the skin
     * @param box     what to draw around
     * @param centred whether the skin centres its text
     * @param painter receives the image, in one call to {@link BubblePainter#image}
     * @return where the box, the text, the tail's tip, the tab and its name are
     */
    public static BubbleMetrics paint(Skin skin, BubbleBox box, boolean centred, BubblePainter painter) {
        return paint(skin, box, centred, false, 0, painter);
    }

    /**
     * Paints {@code box} in {@code skin}'s art, handing the painter one image, and reports where everything landed, as a
     * style does ({@link BubbleStyle#paint}). It draws the box's shape and edge, lit or not, at its frame of the art. An
     * image that would be wider or taller than {@link #MAX_IMAGE} is never made: the painter is told its size
     * ({@link BubblePainter#tooBig}) in place of the image, and gets where everything would have landed.
     *
     * @param skin    the skin
     * @param box     what to draw around
     * @param centred whether the skin centres its text: a box widened for its tab keeps centred text in its middle, and
     *                text on the left at the left
     * @param reply   whether the bubble is a reply: drawn in the reply's art, with no tail
     * @param shade   a colour laid over every pixel painted, as the picked reply has, or 0 for none
     * @param painter receives the image, in one call to {@link BubblePainter#image}, or its size alone, in one call to
     *                {@link BubblePainter#tooBig}
     * @return where the box, the text, the tail's tip, the tab and its name are; its top is the highest row painted above
     *         the box, the overhang's or the tab's
     */
    public static BubbleMetrics paint(Skin skin, BubbleBox box, boolean centred, boolean reply, int shade,
                                      BubblePainter painter) {
        SkinSpec spec = skin.spec();
        int frameY = frameY(skin, box.artFrame());
        // the art drawn: the reply's, or else the edge's, the shape's or the skin's own, part by part; a mod's edge has no art,
        // and its fallback's isn't drawn
        CustomEdge customEdge = reply ? null : box.customEdge();
        SkinSpec.Part shapeArt = reply ? null : spec.shapes().get(box.shape());
        SkinSpec.Part edgeArt = reply || customEdge != null ? null : spec.edges().get(box.edge().move());
        SkinSpec.Box art = reply ? spec.reply().flatMap(SkinSpec.Reply::box).orElse(spec.box())
                : drawn(edgeArt, shapeArt, SkinSpec.Part::box).orElse(spec.box());
        boolean tailed = box.tail() && !reply;
        // a thought whose tail nothing draws has Barks's dots
        SkinSpec.Tail tail = !tailed ? null : drawn(edgeArt, shapeArt, SkinSpec.Part::tail)
                .orElse(box.shape() == BarkShape.THOUGHT && shapeArt == null ? null : spec.tail());
        boolean dots = tailed && tail == null;
        // Barks's outline of what has no art: the edge unless it has art, and the shout's jags unless either has
        BarkEdge edge = edgeArt == null ? box.edge() : PLAIN;
        BarkShape shape = dots ? BarkShape.THOUGHT : shapeArt != null || edgeArt != null ? BarkShape.SPEECH : box.shape();
        SkinSpec.Sides outline = spec.outline();
        // the corners as they show inside the outline, which is the box's edge
        SkinSpec.Sides corner = art.innerCorner(outline);
        SkinSpec.Sides pad = spec.padding();
        // the tab, when the box has one: the tab art round the name, or else Barks's own in the skin's colours
        boolean hasTab = box.tabWidth() > 0;
        SkinSpec.Tab tabArt = hasTab ? spec.tab().orElse(null) : null;
        TabLook barksTab = hasTab && tabArt == null ? tab(skin, frameY) : null;
        TabPlace place = !hasTab ? null : tabArt != null ? artTab(tabArt, box.tabWidth())
                : TabPlace.of(barksTab, box.tabWidth());
        int fullWidth = Math.max(pad.left() + box.textWidth() + pad.right(), corner.left() + corner.right());
        int fullHeight = Math.max(pad.top() + box.textHeight() + pad.bottom(), corner.top() + corner.bottom());
        int extra = hasTab ? place.widening(fullWidth, box.tabWiden()) : 0;
        int[] size = Silhouette.open(fullWidth + extra, fullHeight, box);
        int w = size[0];
        int h = size[1];
        boolean showTab = box.showsTab();
        int tabX = showTab ? place.x() : 0;
        int tabY = showTab ? place.y() : 0;
        Silhouette.Outline o = Silhouette.outline(w, h, new BubbleBox(box.textWidth(), box.textHeight(), shape, tailed,
                box.tint(), box.darkness(), edge, box.edgeFrame(), box.widthOpen(), box.heightOpen(), box.tailReveal(),
                box.bodyHidden(), 0, 1f, false, false, 0, customEdge), 0, true);
        boolean body = !box.bodyHidden();
        // whether Barks's outline is other than the box: a shout's jags, or an edge, Barks's or a mod's
        boolean reshaped = body && (customEdge != null || edge.move() != BarkEdge.Move.PLAIN || shape == BarkShape.SHOUT);
        int tailX = tail == null ? 0 : w / 2 - tail.piece().width() / 2;
        int tailY = tail == null ? 0 : o.tailTop - tail.overlap();
        int tipY = tail != null ? tailY + tail.piece().height() - 1 : dots ? o.tipY : h;
        // the canvas holds the box's art with its overhang, what Barks adds past it, the tail and the tab
        int[] bounds = {-outline.left(), -outline.top(), w + outline.right(), h + outline.bottom()};
        if (reshaped || dots) {
            reach(o, reshaped, dots, bounds);
        }
        if (tail != null) {
            include(bounds, tailX, tailY, tailX + tail.piece().width(), tipY + 1);
        }
        if (showTab) {
            include(bounds, tabX, tabY, tabX + place.width(), tabY + place.height());
        }
        int textX = pad.left() + (centred ? extra / 2 : 0);
        // the highest row painted above the box: the overhang's while the box shows, or the tab's when that is higher, so
        // the room taken above the box holds whatever the art draws there
        int above = Math.min(body ? -outline.top() : 0, tabY);
        int nameX = showTab ? tabX + place.nameX() : 0;
        int nameY = showTab ? tabY + place.nameY() : 0;
        BubbleMetrics metrics = new BubbleMetrics(w, h, textX, pad.top(), w / 2, tipY, above, nameX, nameY);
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
            int band = spec.reply().map(SkinSpec.Reply::band).orElse(1);
            if (reshaped || box.lit()) {
                Body shaped = new Body(o, Math.max(Math.max(Math.max(corner.left(), corner.top()),
                        Math.max(corner.right(), corner.bottom())), band) + 1);
                if (reshaped) {
                    cutIn(canvas, skin, laid, shaped, outline, corner, w, h, frameY, box.tint());
                }
                if (box.lit()) {
                    gild(canvas, shaped, band);
                }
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
                FramePainter.paintTab(canvas, barksTab.frame(), place.outline(), place.width(), place.height(), tabX, tabY);
            }
        }
        if (shade != 0) {
            shade(canvas, shade);
        }
        canvas.emitImage(painter);
        return metrics;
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
     * outline {@code o}: the body with its edge when the box is {@code reshaped}, and the dots when it has {@code dots}.
     */
    private static void reach(Silhouette.Outline o, boolean reshaped, boolean dots, int[] bounds) {
        for (int gy = o.paintedFrom(); gy < o.paintedTo(); gy++) {
            for (int gx = 0, i = gy * o.width; gx < o.width; gx++, i++) {
                if (reshaped && o.body(i) || dots && o.tail(i)) {
                    include(bounds, gx + o.left, gy + o.top, gx + o.left + 1, gy + o.top + 1);
                }
            }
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
     * Cuts Barks's outline into the box's art laid over a box {@code w} by {@code h}: clears the box's pixels the outline
     * leaves out, and gives each pixel the outline adds past the box, and each inside it now a different number of steps
     * from the outline's border than in the plain box, the art of the box's nearest side at its depth ({@link #ring}). A
     * pixel as deep as the middle that already holds the middle keeps it. The overhang, outside the box, is left as it is
     * but where the outline lies over it.
     */
    private static void cutIn(Canvas canvas, Skin skin, Laid laid, Body shaped, SkinSpec.Sides outline,
                              SkinSpec.Sides corner, int w, int h, int frameY, OptionalInt tint) {
        Silhouette.Outline o = shaped.outline;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!o.body(x, y)) {
                    canvas.set(x, y, 0);
                }
            }
        }
        for (int gy = o.paintedFrom(); gy < o.paintedTo(); gy++) {
            for (int gx = 0, i = gy * o.width; gx < o.width; gx++, i++) {
                if (!o.body(i)) {
                    continue;
                }
                int x = gx + o.left;
                int y = gy + o.top;
                int steps = shaped.steps(i);
                int side = side(x, y, w, h);
                if (x >= 0 && y >= 0 && x < w && y < h) {
                    int plain = Math.min(shaped.cap, Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y)));
                    if (steps == plain || steps >= depth(corner, side) && laid.middle(laid.columns[x - laid.x0],
                            laid.rows[y - laid.y0])) {
                        continue;
                    }
                }
                canvas.set(x, y, ring(skin, laid, outline, corner, frameY, tint, steps, side, x, y));
            }
        }
    }

    /**
     * Returns the art at {@code steps} in from the outline on {@code side} of the box, at {@code (x, y)}'s place along it:
     * that side's edge piece's ring {@code steps} pixels in from the outline, at the column (or row) of the edge piece the
     * place falls on as the edge repeats, carried on past the box's ends; or, for a pixel as deep as that side's corner or
     * deeper, the middle piece at that place, tinted as the middle is.
     *
     * @param corner the corners inside the outline, which say how deep each side's rings go
     */
    private static int ring(Skin skin, Laid laid, SkinSpec.Sides outline, SkinSpec.Sides corner, int frameY, OptionalInt tint,
                            int steps, int side, int x, int y) {
        SkinSpec.Piece piece = laid.art.piece();
        int artX = laid.alongX(x);
        int artY = laid.alongY(y);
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
     * Turns every pixel of {@code shaped}'s body {@code band} steps in from its border gold ({@link Frame#AIMED_GOLD}): lit
     * where that border is up or to the left, and shaded where it is down or to the right, as a style's lit band 1 is.
     */
    private static void gild(Canvas canvas, Body shaped, int band) {
        Silhouette.Outline o = shaped.outline;
        for (int gy = o.paintedFrom(); gy < o.paintedTo(); gy++) {
            for (int gx = 0, i = gy * o.width; gx < o.width; gx++, i++) {
                if (o.body(i) && shaped.steps(i) == band) {
                    canvas.set(gx + o.left, gy + o.top, shaped.lit(i) ? Frame.AIMED_GOLD.lit() : Frame.AIMED_GOLD.shaded());
                }
            }
        }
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
     * it: how many steps in from its border each pixel of it lies ({@link BorderSteps}), counted up to {@code cap}.
     */
    private static final class Body {
        final Silhouette.Outline outline;
        final int cap;
        /** Whether each pixel of the outline's grid is outside the body or on its border. */
        private final boolean[] border;
        private final int[] counted;

        Body(Silhouette.Outline outline, int cap) {
            this.outline = outline;
            this.cap = cap;
            int width = outline.width;
            int height = outline.height;
            int from = outline.paintedFrom();
            int to = outline.paintedTo();
            border = new boolean[width * height];
            Arrays.fill(border, true);
            for (int gy = Math.max(1, from); gy < Math.min(height - 1, to); gy++) {
                for (int gx = 1, i = gy * width + 1; gx < width - 1; gx++, i++) {
                    border[i] = !outline.body(i) || !outline.body(i - 1) || !outline.body(i + 1)
                            || !outline.body(i - width) || !outline.body(i + width);
                }
            }
            counted = BorderSteps.count(border, width, from, to, cap);
        }

        /** How many steps in from the border the pixel at grid index {@code i} lies: 0 on the border, at most the cap. */
        int steps(int i) {
            return border[i] ? 0 : BorderSteps.steps(counted[i]);
        }

        /**
         * Whether the border nearest the body's pixel at grid index {@code i} is up or to the left: for one on the border,
         * whether the pixel above it or left of it is outside.
         */
        boolean lit(int i) {
            if (!border[i]) {
                return BorderSteps.lit(counted[i]);
            }
            int width = outline.width;
            return i < width || i % width == 0 || !outline.body(i - width) || !outline.body(i - 1);
        }
    }
}
