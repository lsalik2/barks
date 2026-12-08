package net.slk.barks.core.network;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server to client, from 0.12.0, to a reader on protocol 7 or later: the emotions and voices the server defines, so a
 * client shows them as the server does without having them itself. It is sent on joining and after each {@code /reload}. A
 * reader on an older Barks is never sent one.
 *
 * <p>Each definition is its file's JSON text with an {@code id} field added, as {@code EmotionFiles} and {@code VoiceFiles}
 * write it. Wire format: the emotions, then the voices, each a count and that many strings, then any extra fields, as
 * {@link Extras} describes.
 *
 * @param emotions the emotions, each as JSON text with an {@code id}
 * @param voices   the voices, each as JSON text with an {@code id}
 */
public record DefinitionsPayload(List<String> emotions, List<String> voices) implements CustomPacketPayload {
    public static final Type<DefinitionsPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "definitions"));
    public static final StreamCodec<FriendlyByteBuf, DefinitionsPayload> STREAM_CODEC = StreamCodec.of(
            DefinitionsPayload::write, DefinitionsPayload::read);

    public DefinitionsPayload {
        emotions = List.copyOf(emotions);
        voices = List.copyOf(voices);
    }

    private static void write(FriendlyByteBuf buf, DefinitionsPayload p) {
        writeAll(buf, p.emotions);
        writeAll(buf, p.voices);
    }

    private static void writeAll(FriendlyByteBuf buf, List<String> all) {
        buf.writeVarInt(all.size());
        all.forEach(buf::writeUtf);
    }

    private static List<String> readAll(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<String> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            all.add(buf.readUtf());
        }
        return all;
    }

    private static DefinitionsPayload read(FriendlyByteBuf buf) {
        List<String> emotions = readAll(buf);
        List<String> voices = readAll(buf);
        Extras.read(buf, (field, body) -> {
            // No extra fields are defined yet; a later Barks may add some.
        });
        return new DefinitionsPayload(emotions, voices);
    }

    @Override
    public Type<DefinitionsPayload> type() {
        return TYPE;
    }
}
