package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/** The extra fields after a payload's fixed fields: read in order, skipped when unknown, and rejected when malformed. */
class ExtrasTest {
    private static FriendlyByteBuf buf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    @Test
    void nothingAfterTheFixedFieldsReadsNothing() {
        List<Integer> seen = new ArrayList<>();
        Extras.read(buf(), (field, body) -> seen.add(field));
        assertEquals(List.of(), seen);
    }

    @Test
    void fieldsReadBackInOrderEachWithItsOwnBytes() {
        FriendlyByteBuf buf = buf();
        Extras.write(buf, 1, b -> b.writeVarInt(7));
        Extras.write(buf, 2, b -> b.writeUtf("x"));
        List<String> seen = new ArrayList<>();
        Extras.read(buf, (field, body) -> seen.add(field + "=" + (field == 1 ? body.readVarInt() : body.readUtf())));
        assertEquals(List.of("1=7", "2=x"), seen);
        assertFalse(buf.isReadable());
    }

    @Test
    void aFieldTheReaderIgnoresIsSkipped() {
        FriendlyByteBuf buf = buf();
        Extras.write(buf, 9, b -> b.writeLong(-1));
        Extras.write(buf, 2, b -> b.writeVarInt(5));
        List<Integer> values = new ArrayList<>();
        Extras.read(buf, (field, body) -> { if (field == 2) values.add(body.readVarInt()); });
        assertEquals(List.of(5), values);
    }

    @Test
    void aLengthPastTheEndIsRejected() {
        FriendlyByteBuf buf = buf();
        buf.writeVarInt(1);
        buf.writeVarInt(10);
        buf.writeByte(0);
        assertThrows(DecoderException.class, () -> Extras.read(buf, (field, body) -> {}));
    }

    @Test
    void aNegativeLengthIsRejected() {
        FriendlyByteBuf buf = buf();
        buf.writeVarInt(1);
        buf.writeVarInt(-1);
        assertThrows(DecoderException.class, () -> Extras.read(buf, (field, body) -> {}));
    }
}
