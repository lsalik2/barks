package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.network.SpeakerPlace;
import org.junit.jupiter.api.Test;

/** The key the client keeps a speaker's bubbles by, made from a payload's entity id and place. */
class ClientSpeakerTest {
    @Test
    void ofMapsEachPlace() {
        Vec3 point = new Vec3(10.5, 64.25, -3.125);
        BlockPos pos = new BlockPos(-100, 70, 2000);
        assertEquals(new ClientSpeaker.OfEntity(7), ClientSpeaker.of(7, Optional.empty()));
        assertEquals(new ClientSpeaker.AtPoint(point), ClientSpeaker.of(-1, Optional.of(new SpeakerPlace.Point(point))));
        assertEquals(new ClientSpeaker.AtBlock(pos), ClientSpeaker.of(-1, Optional.of(new SpeakerPlace.Block(pos))));
        assertEquals(new ClientSpeaker.OnScreen(0.25f, 0.75f),
                ClientSpeaker.of(-1, Optional.of(new SpeakerPlace.Screen(0.25f, 0.75f))));
    }

    @Test
    void aPlaceWinsOverTheEntityId() {
        Vec3 point = new Vec3(1, 2, 3);
        assertEquals(new ClientSpeaker.AtPoint(point), ClientSpeaker.of(7, Optional.of(new SpeakerPlace.Point(point))));
        assertEquals(new ClientSpeaker.OnScreen(0.5f, 0.5f), ClientSpeaker.of(7, Optional.of(new SpeakerPlace.Screen(0.5f, 0.5f))));
    }
}
