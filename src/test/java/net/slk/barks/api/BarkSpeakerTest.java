package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** What a speaker refuses without a running level; the kinds' accessors and equality are game-tested. */
class BarkSpeakerTest {
    @Test
    void aScreenSpotMustBeFromZeroToOne() {
        assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.checkSpot(-0.01f, 0.5f));
        assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.checkSpot(0.5f, 1.01f));
        assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.checkSpot(Float.NaN, 0.5f));
        assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.checkSpot(0.5f, Float.NaN));
        assertDoesNotThrow(() -> BarkSpeaker.checkSpot(0f, 1f));
        assertDoesNotThrow(() -> BarkSpeaker.checkSpot(1f, 0f));
    }

    @Test
    void nullsAreRefused() {
        assertThrows(NullPointerException.class, () -> BarkSpeaker.of(null));
        assertThrows(NullPointerException.class, () -> BarkSpeaker.at(null, new Vec3(1, 2, 3)));
        assertThrows(NullPointerException.class, () -> BarkSpeaker.atBlock(null, new BlockPos(1, 2, 3)));
        assertThrows(NullPointerException.class, () -> BarkSpeaker.onScreen(null, 0.5f, 0.5f));
    }

    @Test
    void aScreenRecordHoldsTheInvariantEverywhere() {
        UUID id = UUID.randomUUID();
        assertThrows(NullPointerException.class, () -> new BarkSpeaker.Screen(null, .5f, .5f));
        assertThrows(IllegalArgumentException.class, () -> new BarkSpeaker.Screen(id, 1.01f, .5f));
        assertThrows(IllegalArgumentException.class, () -> new BarkSpeaker.Screen(id, .5f, Float.NaN));
        assertEquals(new BarkSpeaker.Screen(id, 0f, .5f), new BarkSpeaker.Screen(id, -0.0f, .5f));
        assertEquals(new BarkSpeaker.Screen(id, 0f, .5f).hashCode(), new BarkSpeaker.Screen(id, -0.0f, .5f).hashCode());
    }

    @Test
    void aPointMustBeFinite() {
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.cleanPoint(new Vec3(bad, 1, 1)));
            assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.cleanPoint(new Vec3(1, bad, 1)));
            assertThrows(IllegalArgumentException.class, () -> BarkSpeaker.cleanPoint(new Vec3(1, 1, bad)));
        }
    }

    @Test
    void aPointAtNegativeZeroIsTheSameAsAtZero() {
        assertEquals(new Vec3(0, 0, 0), BarkSpeaker.cleanPoint(new Vec3(-0.0, -0.0, -0.0)));
        assertEquals(new Vec3(0, 0, 0).hashCode(), BarkSpeaker.cleanPoint(new Vec3(-0.0, -0.0, -0.0)).hashCode());
    }
}
