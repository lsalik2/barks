package net.slk.barks.client.effect;

import net.slk.barks.api.client.BarkEffectSettings;
import net.slk.barks.api.client.BarkOutline;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;

/**
 * The {@link BarkOutline} an edge effect shapes: a flyweight, moved from outline to outline, so calling a mod's code
 * allocates nothing. It keeps the effect's pixels within its room, the box and the edge's reach round it, and writes them
 * to the outline's {@link Grid}. Outside {@link #shape} it holds no grid, and its pixels throw.
 */
public final class OutlineView implements BarkOutline {
    /** The pixels of an outline being shaped, in box coordinates. A pixel off the grid is empty, and is left alone. */
    public interface Grid {
        /**
         * Tells whether a pixel is painted: part of the body or of the tail.
         *
         * @param x the pixel's column
         * @param y the pixel's row
         * @return true if it is painted
         */
        boolean get(int x, int y);

        /**
         * Paints a pixel as body, unless it is painted already.
         *
         * @param x the pixel's column
         * @param y the pixel's row
         */
        void fill(int x, int y);

        /**
         * Cuts a pixel of the body away; any other pixel is left alone.
         *
         * @param x the pixel's column
         * @param y the pixel's row
         */
        void cut(int x, int y);
    }

    private @Nullable Grid grid;
    private int width;
    private int height;
    private int reach;
    private int ticks;
    private boolean reducedMotion;
    private BarkEffectSettings settings = name -> {
        throw new IllegalStateException("No edge is using this view");
    };

    /**
     * Has an edge shape an outline, unless the edge is off. The edge's code is called once, with this view on the grid.
     *
     * @param edge   the edge
     * @param grid   the outline's pixels, laid out as a plain edge's
     * @param width  the box's width
     * @param height the box's height
     * @param ticks  the box's {@code edgeFrame}: the ticks since the bubble showed for an animated edge, or 0
     * @return true if the edge shaped the grid; false if it is off, or it threw, which switches it off, and the grid may then
     *     be half shaped
     */
    public boolean shape(CustomEdge edge, Grid grid, int width, int height, int ticks) {
        if (!EffectGuard.on(edge.id())) {
            return false;
        }
        this.grid = grid;
        this.width = width;
        this.height = height;
        this.reach = edge.reach();
        this.ticks = ticks;
        this.reducedMotion = edge.reducedMotion();
        this.settings = edge.settings();
        try {
            edge.effect().shape(this);
            return true;
        } catch (Throwable e) {
            Callbacks.rethrowIfFatalExceptOverflow(e);
            EffectGuard.failed(edge.id(), e);
            return false;
        } finally {
            this.grid = null;
        }
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public int reach() {
        return reach;
    }

    @Override
    public int ticks() {
        return ticks;
    }

    @Override
    public boolean reducedMotion() {
        return reducedMotion;
    }

    @Override
    public BarkEffectSettings settings() {
        return settings;
    }

    @Override
    public boolean filled(int x, int y) {
        return grid().get(x, y);
    }

    @Override
    public void fill(int x, int y) {
        Grid g = grid();
        if (inRoom(x, y)) {
            g.fill(x, y);
        }
    }

    @Override
    public void clear(int x, int y) {
        Grid g = grid();
        if (inRoom(x, y)) {
            g.cut(x, y);
        }
    }

    /** Whether the pixel is in the box or within the edge's reach of it. */
    private boolean inRoom(int x, int y) {
        return x >= -reach && x < width + reach && y >= -reach && y < height + reach;
    }

    /** The grid being shaped, refusing a call outside {@link #shape}. */
    private Grid grid() {
        Grid g = grid;
        if (g == null) {
            throw new IllegalStateException("A bark outline is only valid during BarkEdgeEffect.shape");
        }
        return g;
    }
}
