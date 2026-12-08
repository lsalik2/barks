package net.slk.barks.core.timing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Test;

/**
 * The timer behind the performance checks. Its margins are wide on purpose: the machine may be busy with other work, which
 * slows a busy loop down by the wall clock and must not fail these tests.
 */
class WorkTimerTest {
    private static final long MILLI = 1_000_000;

    /** Keeps the CPU busy until {@code nanos} have passed on the wall clock. */
    private static void spin(long nanos) {
        long end = System.nanoTime() + nanos;
        while (System.nanoTime() < end) {
            Thread.onSpinWait();
        }
    }

    @Test
    void theCpuClockIsThereOnThisJvm() {
        assertTrue(new WorkTimer(true).timesCpu(), "HotSpot gives a thread's CPU time, so the checks can time by it");
    }

    @Test
    void aBusyLoopTakesCpuTimeCloseToItsWallTime() {
        WorkTimer timer = new WorkTimer(true);
        timer.start();
        spin(200 * MILLI);
        timer.stop();
        long wall = timer.wallNanos();
        long cpu = timer.cpuNanos();
        assertTrue(wall >= 200 * MILLI, "the wall clock counts the 200 ms: " + wall);
        // Busy all along, the thread takes CPU time for most of it, unless other work takes the processor away.
        assertTrue(cpu >= wall / 3, "a busy loop takes CPU time: " + cpu + " of " + wall + " ns");
        assertTrue(cpu <= wall + 5 * MILLI, "one thread takes no more CPU time than the wall clock: " + cpu + " of " + wall + " ns");
    }

    @Test
    void aSleepTakesWallTimeButAlmostNoCpuTime() throws InterruptedException {
        WorkTimer timer = new WorkTimer(true);
        timer.start();
        Thread.sleep(200);
        timer.stop();
        long wall = timer.wallNanos();
        long cpu = timer.cpuNanos();
        assertTrue(wall >= 190 * MILLI, "the wall clock counts the sleep: " + wall);
        // A thread off the processor takes no CPU time, which is why the checks time by it.
        assertTrue(cpu >= 0 && cpu < 10 * MILLI, "a sleeping thread takes almost no CPU time: " + cpu + " ns");
    }

    @Test
    void withCpuTimingOffTheCpuNanosStayZero() throws InterruptedException {
        WorkTimer timer = new WorkTimer(false);
        assertFalse(timer.timesCpu());
        timer.start();
        spin(50 * MILLI);
        Thread.sleep(50);
        timer.stop();
        assertTrue(timer.wallNanos() >= 100 * MILLI, "the wall clock is timed still: " + timer.wallNanos());
        assertEquals(0, timer.cpuNanos());
    }

    @Test
    void itAddsUpOnlyTheTimeBetweenEachStartAndStop() throws InterruptedException {
        WorkTimer timer = new WorkTimer(true);
        for (int i = 0; i < 2; i++) {
            timer.start();
            spin(50 * MILLI);
            timer.stop();
            Thread.sleep(300); // between a stop and a start, nothing is timed
        }
        long wall = timer.wallNanos();
        long cpu = timer.cpuNanos();
        // Counting even one of the sleeps would give at least 400 ms.
        assertTrue(wall >= 100 * MILLI && wall < 350 * MILLI, "the two 50 ms loops, and not the sleeps: " + wall);
        assertTrue(cpu >= wall / 3 && cpu <= wall + 5 * MILLI, "their CPU time: " + cpu + " of " + wall + " ns");
    }

    @Test
    void aResetStartsBothTotalsAgainAndChoosesTheClock() {
        WorkTimer timer = new WorkTimer(true);
        timer.start();
        spin(20 * MILLI);
        timer.stop();
        assertTrue(timer.wallNanos() > 0 && timer.cpuNanos() > 0, "both clocks ran");
        timer.reset(false);
        assertEquals(0, timer.wallNanos());
        assertEquals(0, timer.cpuNanos());
        assertFalse(timer.timesCpu());
        timer.start();
        spin(20 * MILLI);
        timer.stop();
        assertTrue(timer.wallNanos() > 0, "the wall clock runs on");
        assertEquals(0, timer.cpuNanos(), "the CPU clock is off");
        assertTrue(timer.reset(true), "it turns the CPU clock back on");
        assertEquals(0, timer.wallNanos());
        assertTrue(timer.timesCpu());
    }

    @Test
    void startingAndStoppingAllocatesNothing() {
        for (boolean cpu : new boolean[] {false, true}) {
            WorkTimer timer = new WorkTimer(cpu);
            for (int i = 0; i < 20_000; i++) {
                timer.start();
                timer.stop();
            }
            var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long before = threads.getCurrentThreadAllocatedBytes();
            assertTrue(before >= 0, "the JVM measures this thread's allocations, so the test can't pass on a -1");
            for (int i = 0; i < 100_000; i++) {
                timer.start();
                timer.stop();
            }
            long allocated = threads.getCurrentThreadAllocatedBytes() - before;
            assertTrue(allocated < 1024, "100 000 starts and stops, CPU timing " + (cpu ? "on" : "off") + ", allocated "
                    + allocated + " bytes");
        }
    }
}
