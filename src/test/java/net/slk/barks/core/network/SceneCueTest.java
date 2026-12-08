package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/** The wire form of a scene line's cue. */
class SceneCueTest {
    @Test
    void aCueRoundTrips() {
        int all = SceneCue.ASIDE | SceneCue.FLINCH | SceneCue.SHOUT_OVER | SceneCue.CUT_AT_MARKER;
        for (int flags = 0; flags <= all; flags++) {
            SceneCue cue = new SceneCue(300, flags);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            cue.write(buf);
            assertEquals(cue, SceneCue.read(buf), "a cue with flags " + flags);
            assertFalse(buf.isReadable(), "the whole cue was read, with flags " + flags);
        }
    }
}
