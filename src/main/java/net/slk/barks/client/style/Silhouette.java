package net.slk.barks.client.style;

import java.util.Arrays;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.effect.OutlineView;
import net.slk.barks.client.motion.Easing;
import net.slk.barks.client.motion.StackReach;
import org.jspecify.annotations.Nullable;

/**
 * Shared outlines: the body of each shape with the emotion's edge, or a mod's, and its tail, as a grid of pixels in box
 * coordinates. The edges are ported from the motion playground's {@code bubbleImage}, the approved pixel art.
 */
final class Silhouette {
    /** Rows below the box a tail may use. */
    private static final int TAIL_ROWS = 10;
    /** Rows below the droop a drip may use as it forms and falls. */
    private static final int DRIP_ROWS = 16;
    /** The playground's canvas starts this far left of and above the box, and its ripple's phase counts from there. */
    private static final int PLAYGROUND_MARGIN = 6;
    /**
     * How far either side of the tail's middle a mod's edge leaves the box's underside clear: the widest tail row's 3, and a
     * pixel more, as a wobbly edge leaves it.
     */
    private static final int MOUTH = 4;
    /** The one view every mod's edge shapes an outline through; outlines are made on the render thread only. */
    private static final OutlineView VIEW = new OutlineView();

    private static final byte EMPTY = 0;
    private static final byte BODY = 1;
    private static final byte TAIL = 2;
    /** Body that isn't part of the shape: the drip, which is shaded like the body but doesn't move the shape's ends. */
    private static final byte DRIP = 3;
    /** A corner or jag notch cut from the body: empty, but still part of the shape. */
    private static final byte CUT = 4;

    private Silhouette() {
    }

    /**
     * A bubble's pixels on a grid that reaches past the box wherever its edge, tail or drip can. Coordinates are the
     * box's: its top-left pixel is {@code (0, 0)}, so an edge's decorations can sit at negative coordinates. A mod's edge
     * shapes it as an {@link OutlineView.Grid}.
     */
    static final class Outline implements OutlineView.Grid {
        /** What the shape-end methods return for a row or column with none of the shape. */
        static final int NONE = Integer.MIN_VALUE;

        /** The grid's left column. */
        final int left;
        /** The grid's top row. */
        final int top;
        /** The grid's width. */
        final int width;
        /** The grid's height. */
        final int height;
        /** The lowest tail row, or the box's height without a tail. */
        final int tipY;
        /** The row the tail hangs from: the one under the box, or under the droop at the box's middle. */
        final int tailTop;
        private final byte[] cells;
        /** The tail's rows as {y, x0, x1} with x1 exclusive, or null without a tail. */
        private int[][] spans;
        /** The first tail row that shows. */
        private int tailFrom = Integer.MIN_VALUE;
        private int[] columnTop;
        private int[] columnBottom;
        private int[] rowLeft;
        private int[] rowRight;
        /** Each pixel's {@link #border} answer, worked out the first time a style asks. */
        private boolean[] borders;
        /** The grid rows from the first holding a painted pixel to just past the last; worked out the first time asked. */
        private int paintedFrom;
        private int paintedTo = -1;

        private Outline(int left, int top, int width, int height, int tipY, int tailTop) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.tipY = tipY;
            this.tailTop = tailTop;
            this.cells = new byte[width * height];
        }

        /** The column just past the grid's right edge. */
        int right() {
            return left + width;
        }

        /** The row just past the grid's bottom edge. */
        int bottom() {
            return top + height;
        }

        /** Whether the pixel is painted: part of the body, the drip or the tail. */
        @Override
        public boolean get(int x, int y) {
            int c = cell(x, y);
            return c != EMPTY && c != CUT;
        }

        /** Whether the pixel is painted and has a 4-neighbour that is not. */
        boolean edge(int x, int y) {
            return get(x, y) && !(get(x - 1, y) && get(x + 1, y) && get(x, y - 1) && get(x, y + 1));
        }

        /**
         * Whether the pixel is outside the bubble or part of its outline: not painted, or {@link #edge}. Pixels off the grid
         * are outside. The answers are worked out once, so a style can ask about every pixel's neighbours cheaply.
         */
        boolean border(int x, int y) {
            int gx = x - left;
            int gy = y - top;
            if (gx < 0 || gx >= width || gy < 0 || gy >= height) {
                return true;
            }
            return borders()[gy * width + gx];
        }

        /**
         * Every pixel's {@link #border} answer by grid index, {@code (y - top) * width + (x - left)}, worked out the first
         * time it is asked for. The array is the outline's own, and is only read.
         */
        boolean[] borders() {
            if (borders == null) {
                // Straight from the cells: every pixel at the grid's rim is on the border, and one inside it when it or one
                // of its four neighbours isn't painted. Rows with nothing painted are all border.
                boolean[] b = new boolean[width * height];
                Arrays.fill(b, true);
                for (int by = Math.max(1, paintedFrom()), to = Math.min(height - 1, paintedTo()); by < to; by++) {
                    for (int bx = 1, i = by * width + 1; bx < width - 1; bx++, i++) {
                        b[i] = !paints(cells[i]) || !paints(cells[i - 1]) || !paints(cells[i + 1])
                                || !paints(cells[i - width]) || !paints(cells[i + width]);
                    }
                }
                borders = b;
            }
            return borders;
        }

        /**
         * The first grid row ({@code y - top}) that holds a painted pixel, or 0 when none does. No row above it holds one.
         */
        int paintedFrom() {
            paintedRows();
            return paintedFrom;
        }

        /** The grid row just past the last that holds a painted pixel, or 0 when none does. No row from it on holds one. */
        int paintedTo() {
            paintedRows();
            return paintedTo;
        }

        /** Works out {@link #paintedFrom} and {@link #paintedTo} the first time either is asked for. */
        private void paintedRows() {
            if (paintedTo >= 0) {
                return;
            }
            int from = 0;
            while (from < height && !rowPainted(from)) {
                from++;
            }
            int to = height;
            while (to > from && !rowPainted(to - 1)) {
                to--;
            }
            paintedFrom = from < to ? from : 0;
            paintedTo = from < to ? to : 0;
        }

        /** Whether grid row {@code gy} holds a painted pixel. */
        private boolean rowPainted(int gy) {
            for (int i = gy * width, end = i + width; i < end; i++) {
                if (paints(cells[i])) {
                    return true;
                }
            }
            return false;
        }

        /** Whether a cell holding {@code c} is painted, as {@link #get} says. */
        private static boolean paints(byte c) {
            return c != EMPTY && c != CUT;
        }

        /** Whether the cell at grid index {@code i} is painted, as {@link #get} says. */
        boolean painted(int i) {
            return paints(cells[i]);
        }

        /** Whether the cell at grid index {@code i} is part of the tail, as {@link #tail} says. */
        boolean tail(int i) {
            return cells[i] == TAIL;
        }

        /** Whether the pixel is part of the tail. */
        boolean tail(int x, int y) {
            return cell(x, y) == TAIL;
        }

        /** Whether the pixel is part of the body: the box with its edge, or the drip. */
        boolean body(int x, int y) {
            int c = cell(x, y);
            return c == BODY || c == DRIP;
        }

        /** Whether the cell at grid index {@code i} is part of the body, as {@link #body(int, int)} says. */
        boolean body(int i) {
            return cells[i] == BODY || cells[i] == DRIP;
        }

        /** Whether the tail's row {@code y} shows. */
        boolean tailRowShows(int y) {
            return y >= tailFrom;
        }

        /** The tail's rows as {y, x0, x1} with x1 exclusive, or null without a tail. Each row may not show. */
        int[][] spans() {
            return spans;
        }

        /**
         * The topmost row of the shape in column {@code x}: the body before its corners are cut, without the tail or the
         * drip. {@link #NONE} if the column has none of it.
         */
        int shapeTop(int x) {
            ends();
            int gx = x - left;
            return gx >= 0 && gx < width ? columnTop[gx] : NONE;
        }

        /** The bottommost row of the shape in column {@code x}, or {@link #NONE}. */
        int shapeBottom(int x) {
            ends();
            int gx = x - left;
            return gx >= 0 && gx < width ? columnBottom[gx] : NONE;
        }

        /** The leftmost column of the shape in row {@code y}, or {@link #NONE}. */
        int shapeLeft(int y) {
            ends();
            int gy = y - top;
            return gy >= 0 && gy < height ? rowLeft[gy] : NONE;
        }

        /** The rightmost column of the shape in row {@code y}, or {@link #NONE}. */
        int shapeRight(int y) {
            ends();
            int gy = y - top;
            return gy >= 0 && gy < height ? rowRight[gy] : NONE;
        }

        private int cell(int x, int y) {
            int gx = x - left;
            int gy = y - top;
            return gx >= 0 && gx < width && gy >= 0 && gy < height ? cells[gy * width + gx] : EMPTY;
        }

        /** Fills an empty pixel, as the playground's {@code set} does; one already filled keeps what it is. */
        private void set(int x, int y, byte what) {
            int gx = x - left;
            int gy = y - top;
            if (gx >= 0 && gx < width && gy >= 0 && gy < height) {
                int i = gy * width + gx;
                if (cells[i] == EMPTY || cells[i] == CUT) {
                    cells[i] = what;
                }
            }
        }

        /** Empties a pixel, taking it out of the shape. */
        private void clear(int x, int y) {
            put(x, y, EMPTY);
        }

        /** Paints an empty pixel as body; one already painted keeps what it is. */
        @Override
        public void fill(int x, int y) {
            set(x, y, BODY);
        }

        /** Cuts a body pixel away, leaving it part of the shape. */
        @Override
        public void cut(int x, int y) {
            if (cell(x, y) == BODY) {
                put(x, y, CUT);
            }
        }

        private void put(int x, int y, byte what) {
            int gx = x - left;
            int gy = y - top;
            if (gx >= 0 && gx < width && gy >= 0 && gy < height) {
                cells[gy * width + gx] = what;
            }
        }

        /** Works out the shape's ends in each row and column, the first time a style asks. */
        private void ends() {
            if (columnTop != null) {
                return;
            }
            columnTop = new int[width];
            columnBottom = new int[width];
            rowLeft = new int[height];
            rowRight = new int[height];
            Arrays.fill(columnTop, NONE);
            Arrays.fill(columnBottom, NONE);
            Arrays.fill(rowLeft, NONE);
            Arrays.fill(rowRight, NONE);
            for (int gy = 0; gy < height; gy++) {
                for (int gx = 0; gx < width; gx++) {
                    byte c = cells[gy * width + gx];
                    if (c != BODY && c != CUT) {
                        continue;
                    }
                    int x = gx + left;
                    int y = gy + top;
                    if (columnTop[gx] == NONE) {
                        columnTop[gx] = y;
                    }
                    columnBottom[gx] = y;
                    if (rowLeft[gy] == NONE) {
                        rowLeft[gy] = x;
                    }
                    rowRight[gy] = x;
                }
            }
        }
    }

    /**
     * The box's current size: its full size times how far open it is, never below 6 by 5 pixels (or the full size, when
     * that is smaller), so a box that has barely started to open still has room for its outline.
     *
     * @return {width, height}
     */
    static int[] open(int fullWidth, int fullHeight, BubbleBox box) {
        return new int[] {
            Math.max(Math.min(6, fullWidth), Math.round(fullWidth * box.widthOpen())),
            Math.max(Math.min(5, fullHeight), Math.round(fullHeight * box.heightOpen()))};
    }

    /**
     * Returns a box's opening in whole pixels, as a style paints it: its size as far open as it is ({@link #open}), with
     * the widening for its tab, whether it is fully open, and how many of its tail's rows show while only its tail does
     * ({@link #tailRows}). A style sizes the box, and its painting and its {@link BubbleStyle#opening} both come here.
     *
     * @param fullWidth    the box's width fully open, without the widening
     * @param fullHeight   the box's height fully open
     * @param widening     how many pixels it has widened for its tab
     * @param box          the box as it is outlined ({@link #outline}): its shape and tail as the outline hangs the tail
     * @param roundThought whether a thought's tail is the round dots, as the outline is given
     * @return the opening
     */
    static Opening opening(int fullWidth, int fullHeight, int widening, BubbleBox box, boolean roundThought) {
        int[] size = open(fullWidth + widening, fullHeight, box);
        return new Opening(size[0], size[1], widening, box.open(), box.bodyHidden() ? tailRows(box, roundThought) : -1);
    }

    /**
     * Returns how many of a box's tail's rows show from its tip up while only its tail shows, as {@link #outline} hangs
     * them: its reveal's share of the rows from the top of the tail to its tip, rounded up. 0 for a box without a tail.
     */
    private static int tailRows(BubbleBox box, boolean roundThought) {
        int[][] spans = tailOf(box, 0, 0, roundThought);
        return spans == null ? 0 : shown(box.tailReveal(), spans[spans.length - 1][0] + 1);
    }

    /** How many of a tail's {@code rows} show at {@code reveal}, from its tip up: its share of them, rounded up. */
    private static int shown(float reveal, int rows) {
        return (int) Math.ceil(Easing.c01(reveal) * rows);
    }

    /**
     * The outline of a {@code w} by {@code h} box drawn for {@code box}: the body with {@code cut} corners (0 square, 1
     * one pixel, 2 a stair) or a plain shout's jag, then the edge's decoration, then the tail, which hangs from under
     * the droop and, while the body is hidden, shows from its tip up. {@code roundThought} gives a thought the dots big
     * enough to hold a fill inside an outline. A box's custom edge, while it is on, decorates the body in place of the
     * box's edge ({@link #custom}); one that throws is switched off, and the box's edge, its fallback, is drawn.
     */
    static Outline outline(int w, int h, BubbleBox box, int cut, boolean roundThought) {
        CustomEdge custom = box.customEdge();
        if (custom != null) {
            Outline shaped = custom(w, h, box, cut, roundThought, custom);
            if (shaped != null) {
                return shaped;
            }
        }
        BarkEdge edge = box.edge();
        BarkEdge.Move move = edge.move();
        int reach = switch (move) {
            case SPIKY, PUFFY -> Math.min(edge.size(), StackReach.MAX_EDGE);
            case WOBBLY -> Math.min(edge.amount(), StackReach.MAX_EDGE);
            default -> 0;
        };
        int sag = move == BarkEdge.Move.DROOPY ? Math.min(edge.sag(), StackReach.MAX_EDGE) : 0;
        boolean drip = move == BarkEdge.Move.DROOPY && edge.drip();
        int cx = w / 2;
        int tailTop = h + sagAt(sag, w, cx);
        int[][] spans = tailOf(box, cx, tailTop, roundThought);
        int tipY = spans == null ? h : spans[spans.length - 1][0];
        int below = Math.max(reach, sag + (drip ? DRIP_ROWS : TAIL_ROWS));
        // a 6-wide box's tail is a pixel wider than the box
        int right = Math.max(w + reach, cx + 4);
        Outline o = new Outline(-reach, -reach, right + reach, reach + h + below, tipY, tailTop);
        if (!box.bodyHidden()) {
            body(o, w, h, box, cut, move == BarkEdge.Move.PLAIN);
            switch (move) {
                case SPIKY -> spiky(o, w, h, box.tail(), reach, Math.max(1, edge.gap()),
                        edge.flicker() && Math.floorMod(Math.floorDiv(box.edgeFrame(), 4), 2) == 1);
                case PUFFY -> puffy(o, w, h, box.tail(), reach);
                case WOBBLY -> wobbly(o, w, h, box.tail(), reach, Easing.cycle(edge.speed(), box.edgeFrame()));
                case DROOPY -> droopy(o, w, h, sag, drip, box.edgeFrame());
                default -> {
                }
            }
        }
        hang(o, spans, box);
        return o;
    }

    /**
     * The outline of a box with a mod's edge: its room reaches the edge's reach round the box, as Barks's edges' does, and
     * the tail hangs under the box. The body is filled as a plain edge's, with its corners cut or a shout's jag, and the
     * edge then shapes it through {@link #VIEW}, with the tail already in place so it can neither cover nor cut it.
     * Last, what it put under the box at the tail's mouth is cut again, as Barks's edges leave the mouth clear
     * ({@link #mouth}). A hidden body isn't shaped. Null when the edge is off, or throws, which switches it off.
     */
    private static @Nullable Outline custom(int w, int h, BubbleBox box, int cut, boolean roundThought, CustomEdge edge) {
        if (!EffectGuard.on(edge.id())) {
            return null;
        }
        int reach = edge.reach();
        int cx = w / 2;
        int[][] spans = tailOf(box, cx, h, roundThought);
        int tipY = spans == null ? h : spans[spans.length - 1][0];
        int below = Math.max(reach, TAIL_ROWS);
        int right = Math.max(w + reach, cx + 4);
        Outline o = new Outline(-reach, -reach, right + reach, reach + h + below, tipY, h);
        hang(o, spans, box);
        if (!box.bodyHidden()) {
            body(o, w, h, box, cut, true);
            if (!VIEW.shape(edge, o, w, h, box.edgeFrame())) {
                return null;
            }
            for (int y = h; y < h + reach; y++) {
                for (int x = -reach; x < w + reach; x++) {
                    if (mouth(box.tail(), x, cx, MOUTH)) {
                        o.cut(x, y);
                    }
                }
            }
        }
        return o;
    }

    /** The tail's rows hanging from row {@code tailTop}, or null for a box without a tail ({@link #tailSpans}). */
    private static int @Nullable [][] tailOf(BubbleBox box, int cx, int tailTop, boolean roundThought) {
        return !box.tail() ? null
                : roundThought && box.shape() == BarkShape.THOUGHT ? roundThoughtSpans(cx, tailTop)
                : tailSpans(box.shape(), cx, tailTop);
    }

    /**
     * Fills the box's body, then cuts its {@code cut} corners, or a shout's jag when its edge is {@code plain}: a shout's
     * jag is its plain edge.
     */
    private static void body(Outline o, int w, int h, BubbleBox box, int cut, boolean plain) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                o.put(x, y, BODY);
            }
        }
        if (plain && box.shape() == BarkShape.SHOUT) {
            jag(o, w, h, box.tail());
        } else {
            cutCorners(o, w, h, cut);
        }
    }

    /**
     * Hangs the tail's rows on the outline where nothing is painted yet: those that show, all of them unless the body is
     * hidden, when they show from the tip up as far as the box's tail reveal says.
     */
    private static void hang(Outline o, int @Nullable [][] spans, BubbleBox box) {
        if (spans == null) {
            return;
        }
        if (box.bodyHidden()) {
            o.tailFrom = o.tipY - shown(box.tailReveal(), o.tipY - o.tailTop + 1) + 1;
        }
        o.spans = spans;
        for (int[] s : spans) {
            if (o.tailRowShows(s[0])) {
                for (int x = s[1]; x < s[2]; x++) {
                    o.set(x, s[0], TAIL);
                }
            }
        }
    }

    /** Tail rows as {y, x0, x1} with x1 exclusive. SPEECH and SHOUT point, WHISPER is shorter, THOUGHT is circles. */
    private static int[][] tailSpans(BarkShape shape, int cx, int h) {
        return switch (shape) {
            case SPEECH, SHOUT -> pointed(cx, h, 3);
            case WHISPER -> pointed(cx, h, 2);
            case THOUGHT -> new int[][] {
                {h + 1, cx, cx + 1}, {h + 2, cx - 1, cx + 2}, {h + 3, cx, cx + 1},
                {h + 5, cx - 1, cx + 1}, {h + 6, cx - 1, cx + 1}};
        };
    }

    /**
     * Thought dots big enough to hold a fill inside an outline: a 4-pixel dot, then a 3-pixel one below it and to the left.
     * They start a row lower than the plain dots, leaving a clear row between a drop shadow under the box and the first.
     */
    private static int[][] roundThoughtSpans(int cx, int h) {
        return new int[][] {
            {h + 2, cx - 1, cx + 1}, {h + 3, cx - 2, cx + 2}, {h + 4, cx - 2, cx + 2}, {h + 5, cx - 1, cx + 1},
            {h + 7, cx - 2, cx - 1}, {h + 8, cx - 3, cx}, {h + 9, cx - 2, cx - 1}};
    }

    /** The fill with the box's tint RGB, keeping the fill's alpha. */
    static int tinted(int fill, BubbleBox box) {
        return box.tint().isPresent() ? (fill & 0xFF000000) | (box.tint().getAsInt() & 0xFFFFFF) : fill;
    }

    private static int[][] pointed(int cx, int h, int halfWidth) {
        int[][] rows = new int[halfWidth + 1][];
        for (int i = 0; i <= halfWidth; i++) {
            int hw = halfWidth - i;
            rows[i] = new int[] {h + i, cx - hw, cx + hw + 1};
        }
        return rows;
    }

    private static void cutCorners(Outline o, int w, int h, int cut) {
        if (cut == 0) {
            return;
        }
        int[][] offsets = cut == 1 ? new int[][] {{0, 0}} : new int[][] {{0, 0}, {1, 0}, {0, 1}};
        for (int cornerX = 0; cornerX < 2; cornerX++) {
            for (int cornerY = 0; cornerY < 2; cornerY++) {
                for (int[] d : offsets) {
                    o.cut(cornerX == 0 ? d[0] : w - 1 - d[0], cornerY == 0 ? d[1] : h - 1 - d[1]);
                }
            }
        }
    }

    /** Notches the outer ring in a 2-on, 2-off sawtooth. A tail's mouth is left whole. */
    private static void jag(Outline o, int w, int h, boolean tail) {
        int cx = w / 2;
        for (int x = 0; x < w; x++) {
            if (gap(Math.min(x, w - 1 - x))) {
                o.cut(x, 0);
                if (!mouth(tail, x, cx, 3)) {
                    o.cut(x, h - 1);
                }
            }
        }
        for (int y = 0; y < h; y++) {
            if (gap(Math.min(y, h - 1 - y))) {
                o.cut(0, y);
                o.cut(w - 1, y);
            }
        }
    }

    private static boolean gap(int i) {
        return ((i + 1) / 2) % 2 == 0;
    }

    /** Whether column {@code x} is within {@code reach} of the tail's mouth, which a bottom decoration leaves alone. */
    private static boolean mouth(boolean tail, int x, int cx, int reach) {
        return tail && Math.abs(x - cx) <= reach;
    }

    /** How far the droop hangs below the box in column {@code x}: a half sine across the box, deepest in the middle. */
    private static int sagAt(int sag, int w, int x) {
        return sag == 0 ? 0 : (int) Math.round(sag * Math.sin(Math.PI * (x + 0.5) / w));
    }

    /** How many decorations are spread evenly along an edge {@code len} long, {@code step} apart, kept off its ends. */
    private static int spreadCount(int len, int step, int margin) {
        return Math.max(1, Math.floorDiv(len - 2 * margin, step) + 1);
    }

    /** Where the first of {@code n} decorations {@code step} apart sits, so the row of them is centred on the edge. */
    private static int spreadStart(int len, int step, int n) {
        return (int) Math.round((len - (n - 1) * step) / 2.0);
    }

    /**
     * Spikes {@code s} pixels tall along each side, {@code gap} apart. With {@code shifted}, the top and bottom ones
     * move half a gap along.
     */
    private static void spiky(Outline o, int w, int h, boolean tail, int s, int gap, boolean shifted) {
        int cx = w / 2;
        int shift = shifted ? gap >> 1 : 0;
        int n = spreadCount(w, gap, 3);
        int start = spreadStart(w, gap, n);
        for (int i = 0; i < n; i++) {
            int x = start + i * gap + shift;
            if (x > w - 3) {
                continue;
            }
            spike(o, x, 0, 0, -1, s);
            if (!mouth(tail, x, cx, 5 + s)) {
                spike(o, x, h - 1, 0, 1, s);
            }
        }
        n = spreadCount(h, gap, 3);
        start = spreadStart(h, gap, n);
        for (int i = 0; i < n; i++) {
            int y = start + i * gap;
            spike(o, 0, y, -1, 0, s);
            spike(o, w - 1, y, 1, 0, s);
        }
    }

    /** A spike from the edge pixel {@code (x, y)} outward along {@code (dx, dy)}, narrowing to a 1-pixel tip. */
    private static void spike(Outline o, int x, int y, int dx, int dy, int s) {
        for (int i = 1; i <= s; i++) {
            for (int k = -(s - i); k <= s - i; k++) {
                if (dy != 0) {
                    o.set(x + k, y + dy * i, BODY);
                } else {
                    o.set(x + dx * i, y + k, BODY);
                }
            }
        }
    }

    /** Round bumps of radius {@code r} side by side along each side, like a cloud. */
    private static void puffy(Outline o, int w, int h, boolean tail, int r) {
        int cx = w / 2;
        int step = 2 * r + 1;
        double rr = (r + 0.3) * (r + 0.3);
        int n = spreadCount(w, step, r + 1);
        int start = spreadStart(w, step, n);
        for (int i = 0; i < n; i++) {
            int x = start + i * step;
            bump(o, x, 0, 0, -1, r, rr);
            if (!mouth(tail, x, cx, r + 4)) {
                bump(o, x, h - 1, 0, 1, r, rr);
            }
        }
        n = spreadCount(h, step, r + 1);
        start = spreadStart(h, step, n);
        for (int i = 0; i < n; i++) {
            int y = start + i * step;
            bump(o, 0, y, -1, 0, r, rr);
            bump(o, w - 1, y, 1, 0, r, rr);
        }
    }

    /** A half disc on the edge pixel {@code (bx, by)}, bulging outward along {@code (dx, dy)}. */
    private static void bump(Outline o, int bx, int by, int dx, int dy, int r, double rr) {
        for (int a = -r; a <= r; a++) {
            for (int b = 1; b <= r; b++) {
                if (a * a + (b - 0.5) * (b - 0.5) <= rr) {
                    if (dy != 0) {
                        o.set(bx + a, by + dy * b, BODY);
                    } else {
                        o.set(bx + dx * b, by + a, BODY);
                    }
                }
            }
        }
    }

    /**
     * Ripples each side out and in by up to {@code a} pixels, the waves running along the top and bottom in opposite
     * directions as the phase {@code ph} turns, and up and down the sides likewise. Positions count from
     * {@link #PLAYGROUND_MARGIN} pixels left of and above the box, where the design playground's canvas started, so the
     * ripple's shape along a side is the one it was designed with; its sides now turn at the edge's speed, where the
     * playground's turned a tenth faster. Every side turns with the phase itself, so a whole turn of it draws the same edge,
     * and an edge whose cycle is whole ticks repeats every cycle
     * ({@link BubbleBox#edgeFrame(BarkEdge, CustomEdge, float, boolean)}).
     */
    private static void wobbly(Outline o, int w, int h, boolean tail, int a, float ph) {
        int cx = w / 2;
        int m = PLAYGROUND_MARGIN;
        for (int x = 0; x < w; x++) {
            pushColumn(o, x, 0, -1, (int) Math.round(a * Math.sin((x + m) * 0.6 + ph)));
            if (!mouth(tail, x, cx, 4)) {
                pushColumn(o, x, h - 1, 1, (int) Math.round(a * Math.sin((x + m) * 0.6 - ph + 1.7)));
            }
        }
        for (int y = 2; y < h - 2; y++) {
            pushRow(o, y, 0, -1, (int) Math.round(a * Math.sin((y + m) * 0.7 + ph + 0.8)));
            pushRow(o, y, w - 1, 1, (int) Math.round(a * Math.sin((y + m) * 0.7 - ph + 2.4)));
        }
    }

    /** Moves the edge pixel {@code (x, edgeY)} outward ({@code dir}) by {@code by} pixels, or inward when negative. */
    private static void pushColumn(Outline o, int x, int edgeY, int dir, int by) {
        for (int k = 1; k <= by; k++) {
            o.set(x, edgeY + dir * k, BODY);
        }
        for (int k = 0; k < -by; k++) {
            o.clear(x, edgeY - dir * k);
        }
    }

    /** Moves the edge pixel {@code (edgeX, y)} outward ({@code dir}) by {@code by} pixels, or inward when negative. */
    private static void pushRow(Outline o, int y, int edgeX, int dir, int by) {
        for (int k = 1; k <= by; k++) {
            o.set(edgeX + dir * k, y, BODY);
        }
        for (int k = 0; k < -by; k++) {
            o.clear(edgeX - dir * k, y);
        }
    }

    /**
     * Sags the bottom by up to {@code sag} pixels, slumps the top corners, and lets a drip form under the droop, fall
     * and form again every 40 ticks.
     */
    private static void droopy(Outline o, int w, int h, int sag, boolean drip, int frame) {
        for (int x = 0; x < w; x++) {
            for (int k = 0; k < sagAt(sag, w, x); k++) {
                o.set(x, h + k, BODY);
            }
        }
        for (int i = 0; i < sag; i++) {
            for (int y = 0; y < sag - i; y++) {
                o.clear(i, y);
                o.clear(w - 1 - i, y);
            }
        }
        if (!drip) {
            return;
        }
        int dx = Math.max(3, (int) Math.round(w * 0.22));
        int by = h + sagAt(sag, w, dx);
        int c = Math.floorMod(frame, 40);
        o.set(dx, by, DRIP);
        if (c < 28) {
            int len = 1 + c / 7;
            if (len >= 2) {
                blob(o, dx, by + 1, len - 1);
            }
        } else {
            blob(o, dx, by + 3 + (c - 28), 2);
        }
    }

    /** A 3-pixel-wide run of drip rows from {@code y0}. */
    private static void blob(Outline o, int dx, int y0, int rows) {
        for (int y = y0; y < y0 + rows; y++) {
            for (int k = -1; k <= 1; k++) {
                o.set(dx + k, y, DRIP);
            }
        }
    }
}
