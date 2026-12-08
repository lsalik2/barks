package net.slk.barks.core.timing;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import org.jspecify.annotations.Nullable;

/**
 * Times work on one thread, for Barks's performance checks: by the wall clock always, and, with CPU timing on, by the
 * thread's own CPU time too. The CPU time leaves out the time the thread spends off the processor while the machine's other
 * work runs, which the wall clock counts as the work's. Each {@link #start()} and {@link #stop()} pair adds to both totals.
 * They allocate nothing, and with CPU timing off they read the wall clock alone, as a bare {@code System.nanoTime()} pair
 * would. A timer isn't shared between threads: it is started and stopped on the thread whose work it times.
 */
public final class WorkTimer {
    private boolean cpu;
    private long wallStarted;
    private long cpuStarted;
    private long wallNanos;
    private long cpuNanos;

    /**
     * Makes a timer with both totals at 0.
     *
     * @param cpu whether to time the thread's CPU time as well as the wall clock; it stays off if the JVM can't give it
     */
    public WorkTimer(boolean cpu) {
        reset(cpu);
    }

    /**
     * Starts both totals again from 0, and turns CPU timing on or off.
     *
     * @param cpu whether to time the thread's CPU time as well as the wall clock
     * @return whether the CPU time is timed: false if {@code cpu} is false or the JVM can't give a thread's CPU time
     */
    public boolean reset(boolean cpu) {
        this.cpu = cpu && CpuClock.AVAILABLE;
        wallNanos = 0;
        cpuNanos = 0;
        return this.cpu;
    }

    /** Starts timing a piece of work on this thread. */
    public void start() {
        wallStarted = System.nanoTime();
        if (cpu) {
            cpuStarted = CpuClock.THREADS.getCurrentThreadCpuTime();
        }
    }

    /** Stops timing the piece of work started last, and adds its time to the totals. */
    public void stop() {
        if (cpu) { // read first, so the wall clock's span holds the CPU clock's
            cpuNanos += CpuClock.THREADS.getCurrentThreadCpuTime() - cpuStarted;
        }
        wallNanos += System.nanoTime() - wallStarted;
    }

    /**
     * Gives whether the thread's CPU time is timed.
     *
     * @return true if CPU timing was asked for and the JVM gives a thread's CPU time
     */
    public boolean timesCpu() {
        return cpu;
    }

    /**
     * Gives the work's time by the wall clock since the timer was made or reset.
     *
     * @return the total in nanoseconds
     */
    public long wallNanos() {
        return wallNanos;
    }

    /**
     * Gives the work's time by the thread's CPU clock since the timer was made or reset.
     *
     * @return the total in nanoseconds; 0 while CPU timing is off
     */
    public long cpuNanos() {
        return cpuNanos;
    }

    /**
     * The JVM's thread clock, looked up the first time CPU timing is asked for, so a timer that never times the CPU never
     * touches it.
     */
    private static final class CpuClock {
        /** The thread clock, or null if the JVM can't give the current thread's CPU time; read only with CPU timing on. */
        static final @Nullable ThreadMXBean THREADS = turnOn();
        /** Whether the JVM gives the current thread's CPU time, turned on if it was off. */
        static final boolean AVAILABLE = THREADS != null;

        /** Looks the thread clock up and turns CPU time on; any failure, even a runtime without java.management, gives null. */
        private static @Nullable ThreadMXBean turnOn() {
            try {
                ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                if (!threads.isCurrentThreadCpuTimeSupported()) {
                    return null;
                }
                if (!threads.isThreadCpuTimeEnabled()) {
                    threads.setThreadCpuTimeEnabled(true);
                }
                return threads.isThreadCpuTimeEnabled() ? threads : null;
            } catch (RuntimeException | LinkageError e) {
                return null;
            }
        }
    }
}
