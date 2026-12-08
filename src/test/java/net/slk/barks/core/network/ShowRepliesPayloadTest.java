package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.network.ShowRepliesPayload.ReplyEntry;
import net.slk.barks.core.values.ReaderValues;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A set of replies carries at most {@link ShowRepliesPayload#MAX_REPLIES}: a reader keeps the first 64 of a longer set, as a
 * server older than 1.0.0 may send, and reads past the rest; it refuses a count the payload's bytes couldn't hold. The writer
 * sends only the first 64 of a longer set, with their ids. Minecraft is bootstrapped first, as a reply's text is written with
 * its codec.
 */
class ShowRepliesPayloadTest {
    /** The place the older server's payloads name. */
    private static final SpeakerPlace PLACE = new SpeakerPlace.Point(new Vec3(1.5, 64, -3.25));

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RegistryFriendlyByteBuf registryBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    /** That many replies, each with an id and a text of its own. */
    private static List<ReplyEntry> replies(int count) {
        List<ReplyEntry> replies = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            replies.add(new ReplyEntry("r" + i, Component.literal("Reply " + i), ReaderValues.EMPTY, i % 2 == 0));
        }
        return replies;
    }

    /** The fixed fields, with a count of replies, as a point's payload has them. */
    private static RegistryFriendlyByteBuf fixedFields(int count) {
        RegistryFriendlyByteBuf buf = registryBuf();
        buf.writeVarInt(7);
        buf.writeVarInt(-1);
        buf.writeVarInt(40);
        buf.writeVarInt(count);
        return buf;
    }

    /** Writes replies whole, each one a reader could read, as every Barks writes them. */
    private static void writeReplies(RegistryFriendlyByteBuf buf, List<ReplyEntry> replies) {
        for (ReplyEntry entry : replies) {
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, entry.text());
            ValueField.write(buf, entry.values());
            buf.writeBoolean(entry.mine());
        }
    }

    /**
     * A payload as a server older than 1.0.0 writes it, which sends any number of replies: the fixed fields, that many whole
     * replies, then the place, every reply's id and the set it continues, as extra fields 1, 2 and 3.
     */
    private static RegistryFriendlyByteBuf asOlderServer(int count) {
        RegistryFriendlyByteBuf buf = fixedFields(count);
        List<ReplyEntry> replies = replies(count);
        writeReplies(buf, replies);
        Extras.write(buf, 1, PLACE::write);
        Extras.write(buf, 2, body -> {
            body.writeVarInt(count);
            replies.forEach(entry -> body.writeUtf(entry.id()));
        });
        Extras.write(buf, 3, body -> body.writeVarInt(5));
        return buf;
    }

    /**
     * A 1.0 player on an older server that offers 70 replies isn't disconnected: their game keeps the first 64, with their
     * ids, and reads past the other 6, so what follows them, the place, the ids and the set it continues, still reads in
     * step, and the payload is read to its end.
     */
    @Test
    void readerKeepsTheFirst64Replies() {
        assertEquals(64, ShowRepliesPayload.MAX_REPLIES);
        RegistryFriendlyByteBuf buf = asOlderServer(70);
        ShowRepliesPayload read = ShowRepliesPayload.STREAM_CODEC.decode(buf);
        assertEquals(replies(64), read.replies(), "the first 64, each with its id");
        assertEquals(Optional.of(PLACE), read.place(), "the place after the replies read past");
        assertEquals(OptionalInt.of(5), read.continues(), "and the set it continues, after the ids");
        assertFalse(buf.isReadable(), "read to the end");
        assertEquals(new ShowRepliesPayload(7, -1, 40, replies(64), Optional.of(PLACE), OptionalInt.of(5)),
                ShowRepliesPayload.STREAM_CODEC.decode(asOlderServer(64)), "64 read as before");
    }

    /**
     * A count the payload's bytes couldn't hold, each reply taking at least 3, is refused as a malformed payload, before any
     * reply is read, and so is a count below 0.
     */
    @Test
    void readerRefusesACountPastTheBuffer() {
        for (int count : new int[] {Integer.MAX_VALUE, 1_000_000, 1_000, -1}) {
            RegistryFriendlyByteBuf buf = fixedFields(count);
            writeReplies(buf, replies(2));
            assertThrows(DecoderException.class, () -> ShowRepliesPayload.STREAM_CODEC.decode(buf),
                    "a count of " + count + " with two replies' bytes");
        }
    }

    @Test
    void writerSendsAtMost64() {
        ShowRepliesPayload sent = new ShowRepliesPayload(7, 12, 40, replies(70), Optional.empty(), OptionalInt.empty());
        RegistryFriendlyByteBuf buf = registryBuf();
        ShowRepliesPayload.STREAM_CODEC.encode(buf, sent);
        RegistryFriendlyByteBuf wire = registryBuf();
        wire.writeBytes(buf, buf.readerIndex(), buf.readableBytes());
        assertEquals(7, wire.readVarInt());
        assertEquals(12, wire.readVarInt());
        assertEquals(40, wire.readVarInt());
        assertEquals(64, wire.readVarInt(), "the count on the wire");
        ShowRepliesPayload read = ShowRepliesPayload.STREAM_CODEC.decode(buf);
        assertEquals(replies(64), read.replies(), "the first 64, with their ids");
        assertFalse(buf.isReadable());
    }
}
