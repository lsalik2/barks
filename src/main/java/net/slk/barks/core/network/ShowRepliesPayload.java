package net.slk.barks.core.network;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.values.ReaderValues;

/**
 * Server to client, from 0.11.0, to a reader on protocol 6 or later: the replies a speaker's line offers, to show under its
 * bubble. A reader on an older Barks is never sent one: for them the replies are chat lines.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel. Extra field 1 carries the place of a speaker that isn't an entity, as {@link SpeakerPlace}
 * describes and as {@link PauseBarkPayload} carries it; an entity's replies leave it out.
 *
 * <p>Extra field 2, from 0.17.0, carries the replies' ids, as their conversation or scene names them: a varint count, then
 * that many strings, one for each reply in order. It is always sent, after the place if there is one, and a reader that
 * doesn't know it skips it. A payload without it, as 0.16.0 sends, reads with every id empty, and so does one whose count
 * isn't the replies' or that this version can't read. An id longer than the 32,767 characters a string may have
 * ({@link FriendlyByteBuf#MAX_STRING_LENGTH}) is sent empty, so writing the payload never fails on it.
 *
 * <p>Extra field 3, from 0.18.0, names the set this one continues, as a varint: the server sends a set that continues another
 * when a reply is withdrawn at its pick, as its check no longer holds, with the other replies under a new id. It is sent only
 * for such a set, after the ids. A reader that knows it puts the set in the old one's place with its arrival kept, so the
 * replies don't pop in again; one that doesn't skips it, and the new id replaces the old set all the same, its replies
 * arriving again. A payload without it continues no set, and so does one whose field 3 this version can't read.
 *
 * <p>From 1.0.0 a set carries at most {@link #MAX_REPLIES} replies. The writer sends the first 64 of a longer set, and the
 * server offers no more than that (see {@code ReplySet}). A reader keeps the first 64 of a longer set, as a server older than
 * 1.0.0 may send, with their ids, and reads past the rest, so a server can't make it keep any number, and what follows them
 * still reads in step. It refuses, as a malformed payload, a count of replies that the bytes left couldn't hold, each taking
 * at least 3. A reader older than 1.0.0 keeps any count.
 *
 * @param setId         the set of replies, which the pick and the close name
 * @param entityId      the speaker's entity id, -1 for a speaker that isn't an entity
 * @param askingLineId  the line that asks, as its show payload gave it, -1 for none
 * @param replies       the replies, in order
 * @param place         where the speaker is when it isn't an entity, empty for an entity
 * @param continues     the set this one continues, in its place under the same speaker; empty for none
 */
public record ShowRepliesPayload(int setId, int entityId, int askingLineId, List<ReplyEntry> replies,
                                 Optional<SpeakerPlace> place, OptionalInt continues) implements CustomPacketPayload {
    public static final Type<ShowRepliesPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "replies"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShowRepliesPayload> STREAM_CODEC = StreamCodec.of(
            ShowRepliesPayload::write, ShowRepliesPayload::read);

    /**
     * The most replies a set carries, from 1.0.0: the writer sends the first this many of a longer set, with their ids, and a
     * reader keeps the first this many of one, as an older server may send, and reads past the rest.
     */
    public static final int MAX_REPLIES = 64;
    /**
     * The fewest bytes a reply takes on the wire: its text, a tag of at least its type's byte; its values, a count of at
     * least a byte; and whether it is the reader's, a byte.
     */
    private static final int MIN_REPLY_BYTES = 3;
    /** The extra field that carries the place. */
    private static final int PLACE_FIELD = 1;
    /** The extra field that carries the replies' ids. */
    private static final int IDS_FIELD = 2;
    /** The extra field that carries the set this one continues. */
    private static final int CONTINUES_FIELD = 3;

    /**
     * One reply, as the reader sees it.
     *
     * @param id     the reply's id, as its conversation or scene names it ({@link net.slk.barks.api.BarkReply#id()}); empty
     *               when the server sent none
     * @param text   the reply's text, with its value tags still in it
     * @param values the reader's values for the text's value tags, empty if it has none
     * @param mine   whether this reader may pick it, which the server works out for them
     */
    public record ReplyEntry(String id, Component text, ReaderValues values, boolean mine) {
    }

    private static void write(RegistryFriendlyByteBuf buf, ShowRepliesPayload p) {
        // The server offers no more than MAX_REPLIES; a longer set is cut here too, so a reader never refuses what it is sent.
        List<ReplyEntry> sent = p.replies.size() > MAX_REPLIES ? p.replies.subList(0, MAX_REPLIES) : p.replies;
        buf.writeVarInt(p.setId);
        buf.writeVarInt(p.entityId);
        buf.writeVarInt(p.askingLineId);
        buf.writeVarInt(sent.size());
        for (ReplyEntry entry : sent) {
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, entry.text);
            ValueField.write(buf, entry.values);
            buf.writeBoolean(entry.mine);
        }
        p.place.ifPresent(place -> Extras.write(buf, PLACE_FIELD, place::write));
        Extras.write(buf, IDS_FIELD, body -> {
            body.writeVarInt(sent.size());
            for (ReplyEntry entry : sent) {
                body.writeUtf(entry.id.length() > FriendlyByteBuf.MAX_STRING_LENGTH ? "" : entry.id);
            }
        });
        p.continues.ifPresent(set -> Extras.write(buf, CONTINUES_FIELD, body -> body.writeVarInt(set)));
    }

    private static ShowRepliesPayload read(RegistryFriendlyByteBuf buf) {
        int setId = buf.readVarInt();
        int entityId = buf.readVarInt();
        int askingLineId = buf.readVarInt();
        int count = buf.readVarInt();
        if (count < 0 || count > buf.readableBytes() / MIN_REPLY_BYTES) {
            throw new DecoderException("Bad reply count: " + count + ", with " + buf.readableBytes() + " bytes left");
        }
        List<ReplyEntry> replies = new ArrayList<>(Math.min(count, MAX_REPLIES));
        for (int i = 0; i < count; i++) {
            // Each reply is read whole, a kept one or not, so what follows the replies reads in step.
            Component text = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
            ReaderValues values = ValueField.read(buf);
            boolean mine = buf.readBoolean();
            if (i < MAX_REPLIES) {
                replies.add(new ReplyEntry("", text, values, mine));
            }
        }
        SpeakerPlace[] place = {null};
        OptionalInt[] continues = {OptionalInt.empty()};
        Extras.read(buf, (field, body) -> {
            if (field == PLACE_FIELD) {
                try {
                    place[0] = SpeakerPlace.read(body).orElse(null);
                } catch (RuntimeException e) {
                    // A place this version can't read leaves the replies without one, which the client ignores.
                }
            } else if (field == IDS_FIELD) {
                // The ids of every reply the server sent, of which those of the replies kept go to them.
                List<String> ids = readIds(body, count);
                for (int i = 0; i < Math.min(ids.size(), replies.size()); i++) {
                    ReplyEntry entry = replies.get(i);
                    replies.set(i, new ReplyEntry(ids.get(i), entry.text, entry.values, entry.mine));
                }
            } else if (field == CONTINUES_FIELD) {
                try {
                    continues[0] = OptionalInt.of(body.readVarInt());
                } catch (RuntimeException e) {
                    // A field this version can't read continues no set: the replies arrive again, as on an older client.
                }
            }
        });
        return new ShowRepliesPayload(setId, entityId, askingLineId, List.copyOf(replies), Optional.ofNullable(place[0]),
                continues[0]);
    }

    /**
     * Reads the body of the ids field.
     *
     * @param body  the field's body
     * @param count how many replies the payload has
     * @return one id for each reply, in order; empty if the field's count isn't {@code count} or it can't be read
     */
    private static List<String> readIds(FriendlyByteBuf body, int count) {
        try {
            if (body.readVarInt() != count) {
                return List.of();
            }
            List<String> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                ids.add(body.readUtf());
            }
            return ids;
        } catch (RuntimeException e) {
            return List.of(); // ids this version can't read leave every reply without one
        }
    }

    @Override
    public Type<ShowRepliesPayload> type() {
        return TYPE;
    }
}
