package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EngineClockTest {
    private final EngineClock clock = new EngineClock();
    /** The server's tick count. */
    private long server;

    /** One server tick, as the server runs it: its count goes up, then the engine asks whether it works this tick. */
    private boolean serverTick() {
        server++;
        return clock.ticks(server);
    }

    @Test void unheldItIsTheServersTickCountAndTheEngineWorksEveryTick() {
        server = 500;
        assertEquals(500, clock.now(server));
        assertTrue(serverTick());
        assertTrue(serverTick());
        assertEquals(502, clock.now(server));
    }

    @Test void heldItStandsStillAndTheEngineRests() {
        server = 100;
        clock.hold();
        for (int i = 0; i < 5; i++) {
            assertFalse(serverTick());
        }
        assertEquals(100, clock.now(server));
    }

    /**
     * The server's count goes up as its tick begins, and the engine asks whether it works only at the tick's end: in between,
     * where a hurt villager's line is said, a held clock reads the tick it stands at, on a tick it rests on.
     */
    @Test void heldItReadsTheHeldTickAllThroughATickItRestsOn() {
        server = 99;
        serverTick();
        clock.hold();
        server++;
        assertEquals(100, clock.now(server));
        assertFalse(clock.ticks(server));
        assertEquals(100, clock.now(server));
    }

    /** On a stepped tick too, until the tick's end moves it on. */
    @Test void heldItReadsTheHeldTickThroughASteppedTickUntilItsEnd() {
        server = 99;
        serverTick();
        clock.hold();
        clock.step();
        server++;
        assertEquals(100, clock.now(server));
        assertTrue(clock.ticks(server));
        assertEquals(101, clock.now(server));
    }

    @Test void eachStepLetsExactlyOneTickThrough() {
        server = 100;
        clock.hold();
        serverTick();
        clock.step();
        assertTrue(serverTick());
        assertEquals(101, clock.now(server));
        assertFalse(serverTick());
        assertEquals(101, clock.now(server));
        clock.step();
        clock.step();
        assertTrue(serverTick());
        assertTrue(serverTick());
        assertFalse(serverTick());
        assertEquals(103, clock.now(server));
    }

    @Test void releasedItRunsOnFromWhereItStood() {
        server = 100;
        clock.hold();
        for (int i = 0; i < 7; i++) {
            serverTick();
        }
        clock.step();
        serverTick();
        clock.release();
        assertEquals(101, clock.now(server));
        assertTrue(serverTick());
        assertEquals(102, clock.now(server));
    }

    @Test void releasingDropsTheStepsNotTaken() {
        clock.hold();
        clock.step();
        clock.release();
        clock.hold();
        assertFalse(serverTick());
    }

    @Test void anUnheldClockCantBeStepped() {
        assertThrows(IllegalStateException.class, clock::step);
    }

    @Test void resetItRunsWithTheNextServersCountAgain() {
        server = 100;
        clock.hold();
        serverTick();
        serverTick();
        server = 0;
        clock.reset(server);
        assertEquals(0, clock.now(server));
        assertTrue(serverTick());
        assertEquals(1, clock.now(server));
    }

    /** Held before the new server's first tick, it stands at that server's count. */
    @Test void heldRightAfterAResetItStandsAtTheNewServersCount() {
        server = 100;
        serverTick();
        server = 50;
        clock.reset(server);
        clock.hold();
        assertEquals(50, clock.now(server));
        server++;
        assertEquals(50, clock.now(server));
        assertFalse(clock.ticks(server));
        assertEquals(50, clock.now(server));
    }
}
