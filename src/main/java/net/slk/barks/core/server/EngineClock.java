package net.slk.barks.core.server;

/**
 * The engine's clock: the tick its lines, scenes and conversations run on. It is the server's tick count, unless a test holds
 * it (see {@link BarkEngine#holdClock}): then it stands still while the server ticks on, and the engine works only on the
 * ticks the test steps it on, one at a time. Released, it runs on from where it stood, as far behind the server's count as the
 * ticks it stood still for. In a player's game it is never held, so it reads the server's count. Server thread only.
 *
 * <p>The server's count goes up as its tick begins, and the engine asks whether it works on the tick at the tick's end
 * ({@link #ticks}). Unheld, the clock reads the count all through the tick, so what happens during a tick happens at it. Held,
 * it reads the tick it stands at, which only a stepped tick's end moves on: during a tick, where a hurt speaker's line is
 * said, it reads the tick it stood at when the tick began, whether the tick is stepped or not.
 */
final class EngineClock {
    /** The server ticks the clock has stood still for, in all: it reads the server's count less these. */
    private long behind;
    private boolean held;
    /** The ticks a test has stepped the held clock on that haven't run yet. */
    private int steps;
    /** The tick the clock read at the end of the server's last tick: what it reads while held. */
    private long standing;

    /** The clock's tick, at this tick count of the server's. */
    long now(long serverTicks) {
        return held ? standing : serverTicks - behind;
    }

    /**
     * Tells whether the engine works on this server tick, asked once on each, at its end, after the server's count went up by
     * one. Unheld, it always does. Held, it works on a tick a test stepped it on, and the clock moves on by one; on any other
     * the clock stands still, a tick further behind the server's count.
     *
     * @param serverTicks the server's tick count
     */
    boolean ticks(long serverTicks) {
        boolean works = !held || steps > 0;
        if (held && steps > 0) {
            steps--;
        } else if (held) {
            behind++;
        }
        standing = serverTicks - behind;
        return works;
    }

    /**
     * For tests only: stands the clock still from now on, at the tick it read at the end of the server's last tick, or, before
     * the first tick since it was reset has ended, at the server's count it was reset with. Held between ticks, it stands at
     * the tick it reads; held during a tick, at the one before, since the server's count went up as the tick began. Holding a
     * held clock changes nothing.
     */
    void hold() {
        held = true;
    }

    /**
     * For tests only: lets the held clock on by one more tick, on a server tick to come.
     *
     * @throws IllegalStateException if the clock isn't held
     */
    void step() {
        if (!held) {
            throw new IllegalStateException("Only a held clock is stepped");
        }
        steps++;
    }

    /** For tests only: lets the clock run with the server again, on from where it stood. Steps not yet taken are dropped. */
    void release() {
        held = false;
        steps = 0;
    }

    /** Runs the clock with a new server's count, unheld, as the engine opens for that server. */
    void reset(long serverTicks) {
        behind = 0;
        held = false;
        steps = 0;
        standing = serverTicks;
    }
}
