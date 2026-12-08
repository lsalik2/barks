package net.slk.barks.client.style;

/**
 * Where a painted bubble put things. The box is {@code [0, width) x [0, height)} and the tail hangs below it; a name tab
 * sits over its top-left corner and reaches above it, and a skin's art may reach past the box on every side.
 *
 * @param width    box width
 * @param height   box height
 * @param textX    x of the text's top-left corner
 * @param textY    y of the text's top-left corner
 * @param tailTipX x of the lowest tail pixel
 * @param tailTipY y of the lowest tail pixel
 * @param top      how far above the box the bubble reaches, and so negative. For a skin, the top of its art above the
 *                 box: its tab's, or its overhang's when that is higher. For a style, its tab's top. An edge's
 *                 decorations above the box count for neither, as the stack's gaps make room for them
 *                 ({@link net.slk.barks.client.motion.StackReach}). 0 when there is no tab and no overhang
 * @param tabX     x of the tab's name's top-left corner, or 0 with no tab
 * @param tabY     y of the tab's name's top-left corner, or 0 with no tab
 */
public record BubbleMetrics(int width, int height, int textX, int textY, int tailTipX, int tailTipY, int top, int tabX,
                            int tabY) {
    /**
     * Where a bubble without a tab put things.
     *
     * @param width    box width
     * @param height   box height
     * @param textX    x of the text's top-left corner
     * @param textY    y of the text's top-left corner
     * @param tailTipX x of the lowest tail pixel
     * @param tailTipY y of the lowest tail pixel
     */
    public BubbleMetrics(int width, int height, int textX, int textY, int tailTipX, int tailTipY) {
        this(width, height, textX, textY, tailTipX, tailTipY, 0, 0, 0);
    }
}
