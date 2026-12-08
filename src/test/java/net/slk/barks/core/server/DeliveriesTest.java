package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.server.Deliveries.Delivery;
import net.slk.barks.core.server.Deliveries.Kind;
import net.slk.barks.core.server.Deliveries.Listener;
import org.junit.jupiter.api.Test;

class DeliveriesTest {
    /** A speaker in the world, at the origin. */
    private static final Optional<Vec3> SPEAKER = Optional.of(Vec3.ZERO);
    /** A speaker with no place in the world: a spot on one player's screen. */
    private static final Optional<Vec3> NOWHERE = Optional.empty();
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    /** A listener whose client has the speaker loaded. */
    private static Listener at(UUID id, double x, int protocol) {
        return new Listener(id, new Vec3(x, 0, 0), protocol, true);
    }

    /** A listener whose client does not have the speaker loaded (too far for its tracking range, or a marker). */
    private static Listener untracked(UUID id, double x, int protocol) {
        return new Listener(id, new Vec3(x, 0, 0), protocol, false);
    }

    @Test
    void inRangeWithBarksGetsABubble() {
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(at(A, 5, BarksProtocol.FIRST)), null));
    }

    @Test
    void inRangeWithoutBarksGetsChat() {
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(at(A, 5, BarksProtocol.NONE)), null));
    }

    @Test
    void exactlyAtRangeIsIncluded() {
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(at(A, 24.0, BarksProtocol.FIRST)), null));
    }

    @Test
    void outOfRangeGetsNothing() {
        assertEquals(List.of(),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(at(A, 24.01, BarksProtocol.FIRST)), null));
    }

    @Test
    void audienceExcludesOthersInRange() {
        assertEquals(List.of(new Delivery(B, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.of(Set.of(B)), BarksProtocol.FIRST,
                        List.of(at(A, 1, BarksProtocol.FIRST), at(B, 2, BarksProtocol.NONE)), null));
    }

    @Test
    void audienceMemberOutOfRangeGetsNothing() {
        assertEquals(List.of(),
                Deliveries.plan(SPEAKER, 24, Optional.of(Set.of(A)), BarksProtocol.FIRST, List.of(at(A, 30, BarksProtocol.FIRST)), null));
    }

    @Test
    void barksPlayerWhoDoesNotTrackTheSpeakerGetsChat() {
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(untracked(A, 5, BarksProtocol.FIRST)), null));
    }

    @Test
    void untrackedPlayerWithoutBarksStillGetsChat() {
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(untracked(A, 5, BarksProtocol.NONE)), null));
    }

    @Test
    void untrackedPlayerOutOfRangeGetsNothing() {
        assertEquals(List.of(),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, List.of(untracked(A, 30, BarksProtocol.FIRST)), null));
    }

    @Test
    void aListenerBelowTheLinesProtocolGetsChat() {
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), 2, List.of(at(A, 5, 1)), null));
    }

    @Test
    void aListenerAtOrAboveTheLinesProtocolGetsABubble() {
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE), new Delivery(B, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), 2, List.of(at(A, 5, 2), at(B, 6, 3)), null));
    }

    @Test
    void aNewerListenerStillNeedsTheSpeakerLoaded() {
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), 1, List.of(untracked(A, 5, 2)), null));
    }

    /** The engine counts every player as tracking a block or a point, which needs no entity loaded: all in range get a bubble. */
    @Test
    void aSpeakerWithoutAnEntityIsTrackedByEveryoneInRange() {
        UUID far = UUID.randomUUID();
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE), new Delivery(B, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FOURTH,
                        List.of(at(A, 5, BarksProtocol.FOURTH), at(B, 23, BarksProtocol.FOURTH), at(far, 25, BarksProtocol.FOURTH)), null));
    }

    /** A screen spot is nowhere in the world, so range doesn't apply: its listener is reached however far off, whatever the range. */
    @Test
    void aSpeakerWithNoPlaceReachesItsListenersWhateverTheRange() {
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE)),
                Deliveries.plan(NOWHERE, 0, Optional.empty(), BarksProtocol.FOURTH, List.of(at(A, 1000, BarksProtocol.FOURTH)), null));
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(NOWHERE, 24, Optional.empty(), BarksProtocol.FOURTH, List.of(at(A, 1000, BarksProtocol.THIRD)), null),
                "an older reader still gets chat");
    }

    @Test
    void aSpeakerWithNoPlaceStillKeepsToTheAudience() {
        assertEquals(List.of(),
                Deliveries.plan(NOWHERE, 24, Optional.of(Set.of(B)), BarksProtocol.FOURTH, List.of(at(A, 1, BarksProtocol.FOURTH)), null));
    }

    /**
     * A conversation's player within talking distance is always reached, whatever the range and the audience: a whisper of 8
     * blocks reaches them 40 blocks off. Anyone else that far gets nothing, as before.
     */
    @Test
    void theAlwaysListenerIsReachedOutOfRange() {
        List<Listener> far = List.of(at(A, 40, BarksProtocol.CURRENT), at(B, 40, BarksProtocol.CURRENT));
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 8, Optional.empty(), BarksProtocol.FIRST, far, A), "A, always reached, gets a bubble");
        assertEquals(List.of(), Deliveries.plan(SPEAKER, 8, Optional.empty(), BarksProtocol.FIRST, far, null), "and nothing otherwise");
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE)),
                Deliveries.plan(SPEAKER, 8, Optional.of(Set.of(B)), BarksProtocol.FIRST, far, A), "whatever the audience");
        assertEquals(List.of(new Delivery(A, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 8, Optional.empty(), BarksProtocol.FIRST, List.of(at(A, 40, BarksProtocol.NONE)), A),
                "without Barks, in chat");
    }

    /**
     * A listener the line is held back from, in a private copy with its speaker that isn't the line's, is left out whatever
     * else would reach them, the always listener included; the others are planned as ever.
     */
    @Test
    void aHeldBackListenerIsLeftOut() {
        List<Listener> near = List.of(at(A, 5, BarksProtocol.CURRENT), at(B, 5, BarksProtocol.NONE));
        assertEquals(List.of(new Delivery(B, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, near, null, Set.of(A)), "A is left out, B reached");
        assertEquals(List.of(new Delivery(B, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, near, A, Set.of(A)), "even as the always listener");
        assertEquals(List.of(new Delivery(A, Kind.BUBBLE), new Delivery(B, Kind.CHAT)),
                Deliveries.plan(SPEAKER, 24, Optional.empty(), BarksProtocol.FIRST, near, null, Set.of()), "none held back, both reached");
    }
}
