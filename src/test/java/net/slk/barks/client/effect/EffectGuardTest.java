package net.slk.barks.client.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EffectGuardTest {
    private static final Identifier BROKEN = Identifier.fromNamespaceAndPath("guard_test", "broken");
    private static final Identifier FINE = Identifier.fromNamespaceAndPath("guard_test", "fine");

    @AfterEach
    void switchEverythingBackOn() {
        EffectGuard.reset();
    }

    @Test
    void aThrowIsLoggedOnceAndSwitchesTheEffectOff() {
        assertTrue(EffectGuard.on(BROKEN));
        IllegalStateException thrown = new IllegalStateException("a test effect that always throws");
        assertTrue(EffectGuard.failed(BROKEN, thrown), "the first throw is logged");
        assertFalse(EffectGuard.on(BROKEN));
        assertFalse(EffectGuard.failed(BROKEN, thrown), "a later throw is not logged again");
        assertFalse(EffectGuard.on(BROKEN));
        assertTrue(EffectGuard.on(FINE), "the other effects stay on");
    }

    @Test
    void resetSwitchesEveryEffectBackOn() {
        IllegalStateException thrown = new IllegalStateException("a test effect that always throws");
        EffectGuard.failed(BROKEN, thrown);
        EffectGuard.failed(FINE, thrown);
        EffectGuard.reset();
        assertTrue(EffectGuard.on(BROKEN));
        assertTrue(EffectGuard.on(FINE));
        assertTrue(EffectGuard.failed(BROKEN, thrown), "after the reset, a throw is logged again");
    }

    /** Threads that fail one effect together switch it off once: one of them logs it, and only that one is told so. */
    @Test
    void anEffectThatFailsOnSeveralThreadsAtOnceIsLoggedOnce() throws InterruptedException {
        IllegalStateException thrown = new IllegalStateException("a test effect that throws on every thread");
        for (int round = 0; round < 10; round++) {
            EffectGuard.reset();
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger first = new AtomicInteger();
            List<Thread> threads = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                Thread thread = new Thread(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (EffectGuard.failed(BROKEN, thrown)) {
                        first.incrementAndGet();
                    }
                });
                thread.start();
                threads.add(thread);
            }
            start.countDown();
            for (Thread thread : threads) {
                thread.join();
            }
            assertEquals(1, first.get(), "round " + round + ": one thread is told it was the first throw");
            assertFalse(EffectGuard.on(BROKEN));
        }
    }
}
