package net.slk.barks.core.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The extra fields a Barks payload may carry after its fixed fields, so that a later Barks can add data without renaming
 * the payload's channel.
 *
 * <p>The rule: today's fields come first and stay forever. Extra fields follow, up to the end of the payload, with no
 * count. Each is a varint field number, a varint length and that many bytes. A reader skips the fields it doesn't know,
 * and a payload with no extra fields is valid. Field numbers count from 1 on each payload and are never reused. No
 * payload has an extra field in 0.6.0.
 */
public final class Extras {
    private Extras() {
    }

    /** Reads the body of one extra field; whatever it leaves unread is skipped. */
    @FunctionalInterface
    public interface FieldReader {
        void read(int field, FriendlyByteBuf body);
    }

    /** Writes one extra field: its number, the length of its body, then the body. */
    public static void write(FriendlyByteBuf buf, int field, Consumer<FriendlyByteBuf> body) {
        FriendlyByteBuf scratch = new FriendlyByteBuf(Unpooled.buffer());
        try {
            body.accept(scratch);
            buf.writeVarInt(field);
            buf.writeVarInt(scratch.readableBytes());
            buf.writeBytes(scratch);
        } finally {
            scratch.release();
        }
    }

    /** Reads the extra fields up to the end of {@code buf}, handing each to {@code reader} on a view of just its body. */
    public static void read(FriendlyByteBuf buf, FieldReader reader) {
        while (buf.isReadable()) {
            int field = buf.readVarInt();
            int length = buf.readVarInt();
            if (length < 0 || length > buf.readableBytes()) {
                throw new DecoderException("Barks extra field " + field + " claims " + length + " bytes, but " + buf.readableBytes() + " remain");
            }
            reader.read(field, new FriendlyByteBuf(buf.readSlice(length)));
        }
    }
}
