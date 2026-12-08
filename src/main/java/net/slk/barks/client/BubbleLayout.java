package net.slk.barks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.ToIntFunction;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.ParsedLine;

/** Wraps a line's glyphs into the rows of a bubble. */
public final class BubbleLayout {
    /** The widest a bubble's text gets, in font pixels. */
    public static final int MAX_WIDTH = 140;
    /**
     * The most rows a bubble's text has, so a long line can't make a box thousands of pixels tall to paint. A line that wraps
     * to more keeps the glyphs of its first rows only and ends in an ellipsis where it is cut; its copy in the chat isn't cut.
     */
    public static final int MAX_ROWS = 32;
    /** The ellipsis a bubble's text ends in where {@link #MAX_ROWS} cuts it. */
    static final int ELLIPSIS = 0x2026;

    private BubbleLayout() {}

    /**
     * A line as its bubble shows it, and its rows.
     *
     * @param line the line: as it was, if it wraps to at most {@link #MAX_ROWS} rows, else cut to fit them
     * @param rows its glyphs wrapped into rows, top to bottom: at most {@link #MAX_ROWS}
     * @param <S>  the style type
     */
    record Fitted<S>(ParsedLine<S> line, List<List<Glyph<S>>> rows) {}

    /**
     * Fits a line to a bubble: wraps it ({@link #wrap}), and if it wraps to more than {@link #MAX_ROWS} rows, keeps the
     * glyphs of its first {@link #MAX_ROWS}, less the spaces they end in, with the last of them replaced by an ellipsis in
     * its look ({@link #ELLIPSIS}), and wraps those again. If every row past them is blank, holding only spaces and line
     * breaks, those rows just go, with no ellipsis, as nothing that shows was cut. An ellipsis wider than the glyph it
     * replaces may not fit on the last row, and then as many glyphs before it are kept as let it fit. A {@code <cut>} marker
     * past the glyphs kept moves to their end. It is worked out once, as a line arrives, never as it is drawn.
     *
     * @param line     the line
     * @param advance  each glyph's width
     * @param maxWidth the widest a row may be
     * @param <S>      the style type
     * @return the line as its bubble shows it, and its rows
     */
    static <S> Fitted<S> fit(ParsedLine<S> line, ToIntFunction<Glyph<S>> advance, int maxWidth) {
        List<List<Glyph<S>>> rows = wrap(line.glyphs(), advance, maxWidth);
        if (rows.size() <= MAX_ROWS) {
            return new Fitted<>(line, rows);
        }
        List<Glyph<S>> glyphs = line.glyphs();
        // The rows hold the line's own glyph objects, in order, some left out: count the glyphs up to the last one kept.
        int end = 0;
        for (List<Glyph<S>> row : rows.subList(0, MAX_ROWS)) {
            for (Glyph<S> glyph : row) {
                while (glyphs.get(end) != glyph) {
                    end++; // past a glyph the wrap dropped
                }
                end++;
            }
        }
        if (blankFrom(glyphs, end)) {
            // Only blank rows are past the cap: they go, and as nothing that shows was cut, no ellipsis says so.
            int last = end;
            while (last > 0 && blank(glyphs.get(last - 1))) {
                last--;
            }
            List<Glyph<S>> kept = List.copyOf(glyphs.subList(0, last));
            List<List<Glyph<S>>> keptRows = wrap(kept, advance, maxWidth);
            if (keptRows.size() <= MAX_ROWS) {
                return new Fitted<>(withGlyphs(line, kept), keptRows);
            }
        }
        List<Glyph<S>> kept = endInEllipsis(glyphs, end);
        rows = wrap(kept, advance, maxWidth);
        if (rows.size() > MAX_ROWS) {
            // The ellipsis didn't fit where the glyph it replaced was: find the most glyphs before it that let it fit. Keeping
            // none leaves the ellipsis alone, which always fits.
            int fits = 0;
            int over = end;
            while (over - fits > 1) {
                int mid = (fits + over) >>> 1;
                if (wrap(endInEllipsis(glyphs, mid), advance, maxWidth).size() <= MAX_ROWS) {
                    fits = mid;
                } else {
                    over = mid;
                }
            }
            kept = endInEllipsis(glyphs, fits);
            rows = wrap(kept, advance, maxWidth);
        }
        return new Fitted<>(withGlyphs(line, kept), rows);
    }

    /** A line with fewer glyphs, its {@code <cut>} marker moved to their end if it was past them. */
    private static <S> ParsedLine<S> withGlyphs(ParsedLine<S> line, List<Glyph<S>> kept) {
        OptionalInt cutAt = line.cutAt().isPresent() ? OptionalInt.of(Math.min(line.cutAt().getAsInt(), kept.size()))
                : OptionalInt.empty();
        return new ParsedLine<>(kept, line.unknownTags(), line.hasMarkup(), line.unknownItems(), line.undegradable(),
                line.valueRefs(), line.missingValues(), cutAt);
    }

    /** Whether a glyph is blank: a space or a line break, which shows nothing. */
    private static boolean blank(Glyph<?> glyph) {
        return glyph.codePoint() == ' ' || glyph.codePoint() == '\n';
    }

    /** Whether every glyph from an index on is blank. */
    private static boolean blankFrom(List<? extends Glyph<?>> glyphs, int from) {
        for (int i = from; i < glyphs.size(); i++) {
            if (!blank(glyphs.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a line's first {@code count} glyphs, less the spaces and line breaks they end in, with the last of them replaced
     * by an ellipsis in its style, moves and colour, as a letter; with none left, the ellipsis alone, in the first glyph's.
     */
    private static <S> List<Glyph<S>> endInEllipsis(List<Glyph<S>> glyphs, int count) {
        int end = count;
        while (end > 0 && blank(glyphs.get(end - 1))) {
            end--;
        }
        List<Glyph<S>> kept = new ArrayList<>(glyphs.subList(0, end));
        Glyph<S> last = end > 0 ? kept.removeLast() : glyphs.getFirst();
        Look look = last.look();
        kept.add(new Glyph<>(ELLIPSIS, last.style(), last.effects(), last.pauseTicksBefore(), last.typingWeight(),
                new Look(look.paint(), look.atom(), null, null), last.tagEffects()));
        return List.copyOf(kept);
    }

    /**
     * Wraps glyphs into rows no wider than {@code maxWidth}. A row breaks after the last space that fits, and the spaces at
     * the break are dropped; a row with no space to break at (a word wider than the row, or text without spaces, like CJK)
     * breaks after the last glyph that fits. A picture stays with the word before it: a word that carries one moves down as
     * a whole, and when a row breaks inside a word just before a picture, the row's last glyph moves down with it, if the
     * row holds another and the two fit. A {@code '\n'} always breaks, and is dropped. Only a single glyph wider than
     * {@code maxWidth} makes a row wider than it, on a row of its own.
     *
     * @param glyphs   the line's glyphs
     * @param advance  each glyph's width
     * @param maxWidth the widest a row may be
     * @param <S>      the style type
     * @return the rows, top to bottom; none for no glyphs
     */
    public static <S> List<List<Glyph<S>>> wrap(List<Glyph<S>> glyphs, ToIntFunction<Glyph<S>> advance, int maxWidth) {
        List<List<Glyph<S>>> rows = new ArrayList<>();
        List<Glyph<S>> row = new ArrayList<>();
        int width = 0;
        int lastSpace = -1;
        boolean atBreak = false;
        for (Glyph<S> glyph : glyphs) {
            int cp = glyph.codePoint();
            if (cp == '\n') {
                rows.add(List.copyOf(row));
                row = new ArrayList<>();
                width = 0;
                lastSpace = -1;
                atBreak = false;
                continue;
            }
            if (cp == ' ' && atBreak) {
                continue; // a space just after a break is dropped
            }
            atBreak = false;
            int w = advance.applyAsInt(glyph);
            if (width + w > maxWidth && !row.isEmpty()) {
                if (cp == ' ') {
                    // The break falls on this space: it is dropped.
                    addBrokenRow(rows, row);
                    row = new ArrayList<>();
                    width = 0;
                    lastSpace = -1;
                    atBreak = true;
                    continue;
                }
                if (lastSpace >= 0) {
                    // Break after the last space, dropping it, and carry the word after it to the next row.
                    addBrokenRow(rows, row.subList(0, lastSpace));
                    row = new ArrayList<>(row.subList(lastSpace + 1, row.size()));
                    width = 0;
                    for (Glyph<S> carried : row) {
                        width += advance.applyAsInt(carried);
                    }
                    lastSpace = -1;
                }
                if (width + w > maxWidth && !row.isEmpty()) {
                    // No space left to break at: break after the last glyph that fits. A picture takes the glyph before it
                    // down with it, so it never starts a row alone after a break inside a word.
                    Glyph<S> carried = null;
                    if (glyph.look().picture() != null && row.size() >= 2
                            && advance.applyAsInt(row.getLast()) + w <= maxWidth) {
                        carried = row.removeLast();
                    }
                    rows.add(List.copyOf(row));
                    row = new ArrayList<>();
                    width = 0;
                    if (carried != null) {
                        row.add(carried);
                        width = advance.applyAsInt(carried);
                    }
                }
            }
            if (cp == ' ') {
                lastSpace = row.size();
            }
            row.add(glyph);
            width += w;
        }
        if (!row.isEmpty()) {
            rows.add(List.copyOf(row));
        }
        return List.copyOf(rows);
    }

    /** Adds the row before a break at a space, without the spaces it ends with; a row of only spaces is not added. */
    private static <S> void addBrokenRow(List<List<Glyph<S>>> rows, List<Glyph<S>> row) {
        int end = row.size();
        while (end > 0 && row.get(end - 1).codePoint() == ' ') {
            end--;
        }
        if (end > 0) {
            rows.add(List.copyOf(row.subList(0, end)));
        }
    }
}
