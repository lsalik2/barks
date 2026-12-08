package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.Test;

/**
 * The two hello payloads: their fixed fields round-trip, unknown extra fields are skipped, they share one channel, and their
 * length limits hold, since a 0.6 client rejects anything past them.
 */
class HelloPayloadsTest {
    @Test
    void clientHelloRoundTripsAndSkipsAnUnknownExtra() {
        ClientHelloPayload sent = new ClientHelloPayload(1, "0.6.0");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientHelloPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeBoolean(true));
        assertEquals(sent, ClientHelloPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void serverHelloRoundTripsAndSkipsAnUnknownExtra() {
        ServerHelloPayload sent = new ServerHelloPayload(2, "0.7.0", Set.of("b", "wave", "gold", "mymod:quest"), false);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeBoolean(true));
        assertEquals(sent, ServerHelloPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    private static final ServerHelloPayload FULL = new ServerHelloPayload(2, "0.7.0", Set.of("b", "synergy:technique", "synergy:place"), true,
            Map.of("synergy:technique", new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD),
                    "synergy:place", new TagLook(new Paint.Exact(0x88CC00), TextStyler.ITALIC | TextStyler.UNDERLINED)),
            Set.of("synergy:technique_scroll"),
            Map.of("synergy:zap", new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, true, 1f)));

    @Test
    void modTagsLargeItemsAndEffectsRoundTrip() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, FULL);
        Extras.write(buf, 99, b -> b.writeBoolean(true));
        assertEquals(FULL, ServerHelloPayload.STREAM_CODEC.decode(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void aReaderOf06SkipsTheNewFields() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, FULL);
        assertEquals(2, buf.readVarInt());
        assertEquals("0.7.0", buf.readUtf(BarksProtocol.MAX_NAME_LENGTH));
        assertEquals(3, buf.readVarInt());
        for (int i = 0; i < 3; i++) {
            buf.readUtf(BarksProtocol.MAX_NAME_LENGTH);
        }
        assertTrue(buf.readBoolean());
        List<Integer> fields = new ArrayList<>();
        Extras.read(buf, (field, body) -> fields.add(field));
        assertEquals(List.of(1, 2, 3), fields);
    }

    @Test
    void anEmptyHelloHasNoExtraFields() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(2, "0.7.0", Set.of(), true));
        buf.readVarInt();
        buf.readUtf(BarksProtocol.MAX_NAME_LENGTH);
        assertEquals(0, buf.readVarInt());
        assertTrue(buf.readBoolean());
        List<Integer> fields = new ArrayList<>();
        Extras.read(buf, (field, body) -> fields.add(field));
        assertEquals(List.of(), fields);
    }

    @Test
    void aModTagInAColourFormThisVersionCannotReadIsSkipped() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(3, "0.8.0", Set.of("a:x", "a:y"), true));
        Extras.write(buf, 1, b -> {
            b.writeVarInt(2);
            b.writeUtf("a:x");
            b.writeVarInt(16 + 0x1000000); // past the exact colours
            b.writeByte(0);
            b.writeUtf("a:y");
            b.writeVarInt(NamedColor.DARK_RED.ordinal());
            b.writeByte(TextStyler.BOLD | 0x80); // a style bit from later
        });
        ServerHelloPayload read = ServerHelloPayload.STREAM_CODEC.decode(buf);
        assertEquals(Map.of("a:y", new TagLook(new Paint.Named(NamedColor.DARK_RED), TextStyler.BOLD)), read.modTags());
    }

    @Test
    void effectsRoundTrip() {
        Map<String, EffectTiming> effects = new HashMap<>();
        for (BarkEffect.Kind kind : BarkEffect.Kind.values()) {
            effects.put("rt:" + kind.name().toLowerCase(Locale.ROOT),
                    new EffectTiming(kind, kind.ordinal(), kind == BarkEffect.Kind.ARRIVAL, 0.25f + kind.ordinal()));
        }
        ServerHelloPayload sent = new ServerHelloPayload(9, "0.16.0", Set.of("rt:tag"), true, Map.of(), Set.of(), effects);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeBoolean(true));
        ServerHelloPayload read = ServerHelloPayload.STREAM_CODEC.decode(buf);
        assertEquals(sent, read);
        assertEquals(effects, read.effects());
        assertFalse(buf.isReadable());
    }

    /** The kind codes are part of the wire format, so they never follow the enum's order. */
    @Test
    void theKindCodesAreFixed() {
        List<BarkEffect.Kind> codes = List.of(BarkEffect.Kind.TAG, BarkEffect.Kind.TEXT_MOTION, BarkEffect.Kind.LETTERS,
                BarkEffect.Kind.EMPHASIS, BarkEffect.Kind.BUBBLE_MOTION, BarkEffect.Kind.TYPING_REACTION, BarkEffect.Kind.EDGE,
                BarkEffect.Kind.ARRIVAL, BarkEffect.Kind.LEAVING);
        ServerHelloPayload read = withEffectsField(b -> {
            b.writeVarInt(codes.size());
            for (int code = 0; code < codes.size(); code++) {
                entry(b, "k:c" + code, code, 0, false, 1f);
            }
        });
        for (int code = 0; code < codes.size(); code++) {
            assertEquals(codes.get(code), read.effects().get("k:c" + code).kind(), "code " + code);
        }
    }

    @Test
    void anEffectOfAKindThisVersionCannotReadIsSkipped() {
        ServerHelloPayload read = withEffectsField(b -> {
            b.writeVarInt(3);
            entry(b, "a:before", 7, 12, true, 1f);
            entry(b, "a:later", 99, 5, false, 1f); // a kind from later
            entry(b, "a:after", 3, 0, false, 0.5f);
        });
        assertEquals(Map.of("a:before", new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, true, 1f),
                "a:after", new EffectTiming(BarkEffect.Kind.EMPHASIS, 0, false, 0.5f)), read.effects());
    }

    @Test
    void anEffectWhoseNameIsNoIdIsSkipped() {
        ServerHelloPayload read = withEffectsField(b -> {
            b.writeVarInt(2);
            entry(b, "Not An Id!", 1, 0, false, 1f);
            entry(b, "a:fine", 1, 0, false, 1f);
        });
        assertEquals(Map.of("a:fine", new EffectTiming(BarkEffect.Kind.TEXT_MOTION, 0, false, 1f)), read.effects());
    }

    /** A timing no effect can have, which a later or a broken server might send, is skipped, not kept to time lines by. */
    @Test
    void anEffectWithBadTimingIsSkipped() {
        ServerHelloPayload read = withEffectsField(b -> {
            b.writeVarInt(6);
            entry(b, "a:first", 8, 10, false, 1f);
            entry(b, "a:backwards", 7, -1, true, 1f);
            entry(b, "a:stopped", 3, 0, false, 0f);
            entry(b, "a:reversed", 3, 0, false, -2f);
            entry(b, "a:nan", 3, 0, false, Float.NaN);
            entry(b, "a:endless", 3, 0, false, Float.POSITIVE_INFINITY);
        });
        assertEquals(Map.of("a:first", new EffectTiming(BarkEffect.Kind.LEAVING, 10, false, 1f)), read.effects());
    }

    @Test
    void aHelloWithoutEffectsReadsNone() {
        ServerHelloPayload sent = new ServerHelloPayload(8, "0.15.0", Set.of("gold"), true);
        assertEquals(Map.of(), sent.effects());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, sent);
        assertEquals(Map.of(), ServerHelloPayload.STREAM_CODEC.decode(buf).effects());
    }

    @Test
    void bothHellosUseOneChannel() {
        Identifier hello = Identifier.fromNamespaceAndPath("barks", "hello");
        assertEquals(hello, ClientHelloPayload.TYPE.id());
        assertEquals(hello, ServerHelloPayload.TYPE.id());
    }

    @Test
    void theLongestNamesAndTheMostTagsRoundTrip() {
        String longest = "v".repeat(BarksProtocol.MAX_NAME_LENGTH);
        Set<String> tags = tags(ServerHelloPayload.MAX_TAGS - 1);
        tags.add("t".repeat(BarksProtocol.MAX_NAME_LENGTH));
        ServerHelloPayload server = new ServerHelloPayload(1, longest, tags, true);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, server);
        assertEquals(server, ServerHelloPayload.STREAM_CODEC.decode(buf));

        ClientHelloPayload client = new ClientHelloPayload(1, longest);
        ClientHelloPayload.STREAM_CODEC.encode(buf, client);
        assertEquals(client, ClientHelloPayload.STREAM_CODEC.decode(buf));
    }

    @Test
    void aLongerVersionFailsToEncode() {
        String tooLong = "v".repeat(BarksProtocol.MAX_NAME_LENGTH + 1);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        assertThrows(EncoderException.class,
                () -> ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(1, tooLong, Set.of(), true)));
        assertThrows(EncoderException.class,
                () -> ClientHelloPayload.STREAM_CODEC.encode(buf, new ClientHelloPayload(1, tooLong)));
    }

    @Test
    void aLongerTagNameFailsToEncode() {
        Set<String> tags = Set.of("t".repeat(BarksProtocol.MAX_NAME_LENGTH + 1));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        assertThrows(EncoderException.class,
                () -> ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(1, "0.6.0", tags, true)));
    }

    @Test
    void moreTagsFailToEncode() {
        Set<String> tags = tags(ServerHelloPayload.MAX_TAGS + 1);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        assertThrows(EncoderException.class,
                () -> ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(1, "0.6.0", tags, true)));
    }

    @Test
    void moreEffectsFailToEncode() {
        Map<String, EffectTiming> effects = new HashMap<>();
        for (int i = 0; i <= ServerHelloPayload.MAX_EFFECTS; i++) {
            effects.put("fx:e" + i, new EffectTiming(BarkEffect.Kind.TEXT_MOTION, 0, false, 1f));
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        assertThrows(EncoderException.class, () -> ServerHelloPayload.STREAM_CODEC.encode(buf,
                new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(), effects)));
        assertThrows(DecoderException.class, () -> withEffectsField(b -> b.writeVarInt(ServerHelloPayload.MAX_EFFECTS + 1)),
                "a reader refuses a hello that claims more");
    }

    @Test
    void aNegativeEffectCountIsBad() {
        DecoderException bad = assertThrows(DecoderException.class, () -> withEffectsField(b -> b.writeVarInt(-1)));
        assertEquals("Bad effect count: -1", bad.getMessage());
    }

    /** Reads a hello whose effects field is the one {@code body} writes. */
    private static ServerHelloPayload withEffectsField(Consumer<FriendlyByteBuf> body) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerHelloPayload.STREAM_CODEC.encode(buf, new ServerHelloPayload(9, "0.16.0", Set.of(), true));
        Extras.write(buf, ServerHelloPayload.EFFECTS_FIELD, body);
        return ServerHelloPayload.STREAM_CODEC.decode(buf);
    }

    /** Writes one effect entry as the effects field holds it. */
    private static void entry(FriendlyByteBuf b, String name, int code, int ticks, boolean opens, float typingSpeed) {
        b.writeUtf(name);
        b.writeByte(code);
        b.writeVarInt(ticks);
        b.writeBoolean(opens);
        b.writeFloat(typingSpeed);
    }

    /** As many short, distinct tag names as asked for. */
    private static Set<String> tags(int count) {
        Set<String> tags = new HashSet<>();
        for (int i = 0; i < count; i++) {
            tags.add("tag" + i);
        }
        return tags;
    }
}
