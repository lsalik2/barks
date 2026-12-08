package net.slk.barks.client.skin;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.Identifier;

/**
 * A skin ready to paint: its id, its file ({@link SkinSpec}) and its picture's pixels. It is checked against its picture
 * when made, so every piece it names lies on the picture, and it never changes: the pixels are its own copy. A fully
 * clear pixel is kept as 0, whatever colour it was saved with.
 */
public final class Skin {
    private final Identifier id;
    private final SkinSpec spec;
    private final int width;
    private final int height;
    private final int[] argb;

    /**
     * A skin of a file and its picture.
     *
     * @param id     the skin's id, {@code <namespace>:<path>}
     * @param spec   its file
     * @param width  the picture's width, in pixels
     * @param height the picture's height, in pixels, with every frame
     * @param argb   the picture's pixels row by row from its top left, as 0xAARRGGBB with straight alpha; copied
     * @throws IllegalArgumentException when there aren't {@code width} by {@code height} pixels, or the file doesn't fit
     *                                  its picture ({@link SkinSpec#problems})
     */
    public Skin(Identifier id, SkinSpec spec, int width, int height, int[] argb) {
        this.id = Objects.requireNonNull(id, "id");
        this.spec = Objects.requireNonNull(spec, "spec");
        if (width < 1 || height < 1 || argb.length != width * height) {
            throw new IllegalArgumentException(id + ": a picture of " + argb.length + " pixels isn't " + width + "x" + height);
        }
        List<String> problems = spec.problems(width, height);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(id + ": " + String.join("; ", problems));
        }
        this.width = width;
        this.height = height;
        this.argb = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            this.argb[i] = argb[i] >>> 24 == 0 ? 0 : argb[i];
        }
    }

    /** The skin's id, {@code <namespace>:<path>}. */
    public Identifier id() {
        return id;
    }

    /** The skin's file. */
    public SkinSpec spec() {
        return spec;
    }

    /** The picture's width, in pixels. */
    public int width() {
        return width;
    }

    /** The picture's height, in pixels, with every frame. */
    public int height() {
        return height;
    }

    /**
     * Returns the picture's pixel at {@code (x, y)}, counted from its top left.
     *
     * @param x the pixel's column
     * @param y the pixel's row
     * @return the pixel as 0xAARRGGBB with straight alpha, or 0 where it is fully clear
     * @throws IndexOutOfBoundsException for a pixel off the picture
     */
    public int pixel(int x, int y) {
        return argb[Objects.checkIndex(y, height) * width + Objects.checkIndex(x, width)];
    }

    @Override
    public String toString() {
        return "Skin[" + id + ", " + width + "x" + height + "]";
    }
}
