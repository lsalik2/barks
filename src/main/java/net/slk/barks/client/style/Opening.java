package net.slk.barks.client.style;

/**
 * How far a box has opened, how much of its tail shows and how far it has widened for its tab, as a style paints it: in
 * whole pixels. A box's amounts ({@link BubbleBox#widthOpen}, {@link BubbleBox#heightOpen}, {@link BubbleBox#tailReveal}
 * and {@link BubbleBox#tabWiden}) change every frame while it opens, unfolds, puffs or rolls up, or while it widens for
 * its tab, but a style paints only the pixels they come to. Two boxes alike in all else, whose amounts come to the same
 * opening in a style, are painted the same in it ({@link BubbleStyle#opening}).
 *
 * @param width    the box's width as far open as it is ({@link Silhouette#open}), its widening included
 * @param height   the box's height as far open as it is
 * @param widening how many pixels the box has widened to hold its tab ({@link TabPlace#widening}); 0 without a tab
 * @param open     whether the box is fully open ({@link BubbleBox#open()}): only then is its tab painted, and its text
 *                 drawn whole rather than only where it fits
 * @param tailRows how many of the tail's rows show, from its tip up, while only the tail shows
 *                 ({@link BubbleBox#bodyHidden}); -1 while the body shows, and with it the whole tail
 */
public record Opening(int width, int height, int widening, boolean open, int tailRows) {
}
