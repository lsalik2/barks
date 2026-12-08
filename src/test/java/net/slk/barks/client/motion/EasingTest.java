package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class EasingTest {
    private static final float EPS = 1e-4f;

    @Test
    void jitterMatchesThePlayground() {
        assertEquals(0.077108f, Easing.jitter(1, 0, 3, 0), EPS);
        assertEquals(0.748667f, Easing.jitter(1, 0, 3, 1), EPS);
        assertEquals(-0.413027f, Easing.jitter(7, 2, 10, 3), EPS);
    }

    @Test
    void helpersHitTheirEndpoints() {
        assertEquals(0f, Easing.c01(-2f), EPS);
        assertEquals(1f, Easing.c01(2f), EPS);
        assertEquals(1f, Easing.outCubic(1f), EPS);
        assertEquals(1.1f, Easing.outOver(0.6f, 0.1f), EPS);
        assertEquals(1f, Easing.outOver(1f, 0.1f), EPS);
        assertEquals(1f, Easing.outBounce(1f), EPS);
        assertEquals(1f, Easing.kick(1f, 2f), EPS);
        assertEquals(0f, Easing.kick(3f, 2f), EPS);
    }
}
