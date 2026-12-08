package net.slk.barks.client.style;

import java.util.Objects;

/**
 * How a style draws its name tab: a small bubble with no tail over the box's top-left corner, holding one line, the
 * speaker's name. {@link FramePainter} paints its frame with the same band rules as the box's.
 *
 * @param frame     its bands, fill, shadow and the space round the name; a tab has no tail
 * @param nameColor the name's colour, as opaque 0xAARRGGBB
 * @param inset     how many font pixels its left edge is in from the box's
 * @param overlap   how many of the box's top rows it covers: its bottom row is row {@code overlap - 1} of the box
 * @param capitals  whether the name is written in capitals
 */
public record TabLook(Frame frame, int nameColor, int inset, int overlap, boolean capitals) {
    /** Refuses a missing frame. */
    public TabLook {
        Objects.requireNonNull(frame, "frame");
    }
}
