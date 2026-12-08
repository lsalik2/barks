package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.slk.barks.core.markup.Picture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The level's two world lights are {@code L0} and {@code L1}; the inventory turns them by {@code Lighting}'s matrices. */
class ItemPicturesTest {
    private static final Vector3f L0 = new Vector3f(0.2f, 1f, -0.7f).normalize();
    private static final Vector3f L1 = new Vector3f(-0.2f, 1f, 0.7f).normalize();

    @Test
    void picturesAreLitAsInTheirSlotWhereverTheCameraLooks() {
        Matrix4f flat = new Matrix4f().rotationY(-0.3926991f).rotateX(2.3561945f);
        Matrix4f cube = new Matrix4f().scaling(1, -1, 1).rotateYXZ(1.0821041f, 3.2375858f, 0f).rotateYXZ(-0.3926991f, 2.3561945f, 0f);
        Matrix3f slot = new Matrix3f().scaling(1, -1, 1);
        for (Vector3f n : List.of(new Vector3f(0, 0, 1), new Vector3f(0, 1, 0), new Vector3f(1, 0, 0), new Vector3f(0.6f, -0.8f, 0))) {
            for (Vector3f light : List.of(L0, L1)) {
                Vector3f inSlot = slot.transform(n, new Vector3f());
                assertEquals(inSlot.dot(flat.transformDirection(light, new Vector3f())),
                        ItemPictures.SLOT_FLAT.transform(n, new Vector3f()).dot(light), 1e-5f);
                assertEquals(inSlot.dot(cube.transformDirection(light, new Vector3f())),
                        ItemPictures.SLOT_3D.transform(n, new Vector3f()).dot(light), 1e-5f);
            }
        }
    }

    @Test
    void aSmallPictureTakesAPixelBeyondItsSizeAndALargeOneJustItsSize() {
        assertEquals(9, ItemPictures.advance(new Picture("minecraft:diamond", false)));
        assertEquals(16, ItemPictures.advance(new Picture("minecraft:diamond", true)));
        assertEquals(8, ItemPictures.sizeOf(9));
        assertEquals(16, ItemPictures.sizeOf(16));
        assertEquals(9, ItemPictures.cellHeight(new Picture("minecraft:diamond", false), 9));
        assertEquals(17, ItemPictures.cellHeight(new Picture("minecraft:diamond", true), 9));
    }
}
