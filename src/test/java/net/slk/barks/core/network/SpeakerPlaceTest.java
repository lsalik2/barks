package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** The wire form of a speaker that isn't an entity. */
class SpeakerPlaceTest {
    private static Optional<SpeakerPlace> roundTrip(SpeakerPlace place) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        place.write(buf);
        Optional<SpeakerPlace> read = SpeakerPlace.read(buf);
        assertFalse(buf.isReadable(), "the whole place was read");
        return read;
    }

    @Test
    void eachKindRoundTrips() {
        SpeakerPlace point = new SpeakerPlace.Point(new Vec3(10.5, 64.25, -3.125));
        SpeakerPlace block = new SpeakerPlace.Block(new BlockPos(-100, 70, 2000));
        SpeakerPlace screen = new SpeakerPlace.Screen(0.25f, 0.75f);
        assertEquals(Optional.of(point), roundTrip(point));
        assertEquals(Optional.of(block), roundTrip(block));
        assertEquals(Optional.of(screen), roundTrip(screen));
    }

    @Test
    void anUnknownKindReadsAsEmpty() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(9);
        buf.writeDouble(1);
        assertTrue(SpeakerPlace.read(buf).isEmpty());
    }
}
