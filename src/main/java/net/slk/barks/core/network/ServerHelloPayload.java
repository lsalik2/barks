package net.slk.barks.core.network;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.timing.EffectTiming;

/**
 * Server to client, during configuration: the server's protocol and Barks version, the markup tags it knows, and whether
 * it tells players about Barks when they join. Its extra fields carry the looks of its mods' tags (field 1), the items
 * whose pictures are large (field 2) and the effects the server registered with their timing, keyed by id (field 3), each
 * written only when not empty.
 *
 * <p>Wire format: the fixed fields come first, then any extra fields, as {@link Extras} describes, so a later Barks can add
 * data without a new channel. It shares the name {@code barks:hello} with {@link ClientHelloPayload}, since each direction
 * has its own registry.
 */
public record ServerHelloPayload(int protocol, String modVersion, Set<String> tags, boolean joinNotices,
        Map<String, TagLook> modTags, Set<String> largeItems, Map<String, EffectTiming> effects) implements CustomPacketPayload {
    public static final Type<ServerHelloPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("barks", "hello"));
    /**
     * The most tag names a hello may list. Like {@link BarksProtocol#MAX_NAME_LENGTH}, it is a permanent wire limit: Barks
     * 0.6.0 refuses a hello with more, and a server that lists more fails to encode its hello, which would fail every Barks
     * player's join. The fixed tag list can never grow past it; a later release that needs more names must send the rest in
     * an extra field. The mod tag registry refuses a tag that would take the list past it.
     */
    public static final int MAX_TAGS = 1024;
    /**
     * The most effects a hello may list. Like {@link #MAX_TAGS}, it is a permanent wire limit: a reader refuses a hello with
     * more, and a server that lists more fails to encode its hello. The effect registry refuses an effect past it.
     */
    public static final int MAX_EFFECTS = 1024;
    /** The extra field of the mods' tags: a count, then each tag's name, colour code and style flags. */
    public static final int MOD_TAGS_FIELD = 1;
    /** The extra field of the items whose pictures are large. */
    public static final int LARGE_ITEMS_FIELD = 2;
    /**
     * The extra field of the effects: a count of at most {@link #MAX_EFFECTS}, then each effect's id, kind code, ticks,
     * whether it opens before typing and typing speed. A reader skips an entry whose kind code it doesn't know, whose name
     * isn't an id, or whose timing no effect can have, and refuses more than {@link #MAX_EFFECTS}.
     */
    public static final int EFFECTS_FIELD = 3;
    /** The most large-picture items a hello may list. */
    public static final int MAX_LARGE_ITEMS = 1024;
    /** The longest item id a hello may list. */
    public static final int MAX_ITEM_ID_LENGTH = 128;
    /** The style flags this version knows. */
    private static final int KNOWN_STYLES = TextStyler.BOLD | TextStyler.ITALIC | TextStyler.UNDERLINED | TextStyler.STRIKETHROUGH
            | TextStyler.OBFUSCATED;
    /**
     * The effect kinds by their wire code, which is each one's index here. The codes are permanent: a kind a later version
     * adds takes the next code, and a reader skips a code past the end.
     */
    private static final List<BarkEffect.Kind> KIND_CODES = List.of(BarkEffect.Kind.TAG, BarkEffect.Kind.TEXT_MOTION,
            BarkEffect.Kind.LETTERS, BarkEffect.Kind.EMPHASIS, BarkEffect.Kind.BUBBLE_MOTION, BarkEffect.Kind.TYPING_REACTION,
            BarkEffect.Kind.EDGE, BarkEffect.Kind.ARRIVAL, BarkEffect.Kind.LEAVING);
    private static final StreamCodec<ByteBuf, String> NAME = ByteBufCodecs.stringUtf8(BarksProtocol.MAX_NAME_LENGTH);
    private static final StreamCodec<ByteBuf, Set<String>> TAGS = ByteBufCodecs.collection(HashSet::new, NAME, MAX_TAGS)
            .map(Set::copyOf, HashSet::new);
    public static final StreamCodec<FriendlyByteBuf, ServerHelloPayload> STREAM_CODEC = StreamCodec.of(
            ServerHelloPayload::write, ServerHelloPayload::read);

    private static final StreamCodec<ByteBuf, String> ITEM = ByteBufCodecs.stringUtf8(MAX_ITEM_ID_LENGTH);
    private static final StreamCodec<ByteBuf, Set<String>> ITEMS = ByteBufCodecs.collection(HashSet::new, ITEM, MAX_LARGE_ITEMS)
            .map(Set::copyOf, HashSet::new);

    /** A hello from a server with no mod tags, large pictures or effects, such as 0.6.0's. */
    public ServerHelloPayload(int protocol, String modVersion, Set<String> tags, boolean joinNotices) {
        this(protocol, modVersion, tags, joinNotices, Map.of(), Set.of(), Map.of());
    }

    public ServerHelloPayload {
        tags = Set.copyOf(tags);
        modTags = Map.copyOf(modTags);
        largeItems = Set.copyOf(largeItems);
        effects = Map.copyOf(effects);
    }

    private static void write(FriendlyByteBuf buf, ServerHelloPayload p) {
        buf.writeVarInt(p.protocol);
        NAME.encode(buf, p.modVersion);
        TAGS.encode(buf, p.tags);
        buf.writeBoolean(p.joinNotices);
        if (!p.modTags.isEmpty()) {
            Extras.write(buf, MOD_TAGS_FIELD, body -> writeModTags(body, p.modTags));
        }
        if (!p.largeItems.isEmpty()) {
            Extras.write(buf, LARGE_ITEMS_FIELD, body -> ITEMS.encode(body, p.largeItems));
        }
        if (!p.effects.isEmpty()) {
            Extras.write(buf, EFFECTS_FIELD, body -> writeEffects(body, p.effects));
        }
    }

    private static void writeModTags(FriendlyByteBuf body, Map<String, TagLook> modTags) {
        if (modTags.size() > MAX_TAGS) {
            throw new EncoderException("Too many mod tags: " + modTags.size());
        }
        body.writeVarInt(modTags.size());
        new TreeMap<>(modTags).forEach((name, look) -> {
            NAME.encode(body, name);
            body.writeVarInt(look.paint() instanceof Paint.Named named
                    ? named.color().ordinal()
                    : 16 + (((Paint.Exact) look.paint()).rgb() & 0xFFFFFF));
            body.writeByte(look.styles());
        });
    }

    /** Reads the mod tags, skipping an entry whose colour code this version doesn't know and any style bit it doesn't. */
    private static Map<String, TagLook> readModTags(FriendlyByteBuf body) {
        int count = body.readVarInt();
        if (count < 0 || count > MAX_TAGS) {
            throw new DecoderException("Too many mod tags: " + count);
        }
        Map<String, TagLook> modTags = new HashMap<>();
        NamedColor[] named = NamedColor.values();
        for (int i = 0; i < count; i++) {
            String name = NAME.decode(body);
            int code = body.readVarInt();
            int styles = body.readByte() & KNOWN_STYLES;
            if (code >= 0 && code < named.length) {
                modTags.put(name, new TagLook(new Paint.Named(named[code]), styles));
            } else if (code >= 16 && code - 16 <= 0xFFFFFF) {
                modTags.put(name, new TagLook(new Paint.Exact(code - 16), styles));
            }
        }
        return modTags;
    }

    private static void writeEffects(FriendlyByteBuf body, Map<String, EffectTiming> effects) {
        if (effects.size() > MAX_EFFECTS) {
            throw new EncoderException("Too many effects: " + effects.size());
        }
        body.writeVarInt(effects.size());
        new TreeMap<>(effects).forEach((name, timing) -> {
            int code = KIND_CODES.indexOf(timing.kind());
            if (code < 0) {
                throw new EncoderException("The effect kind " + timing.kind() + " has no wire code");
            }
            NAME.encode(body, name);
            body.writeByte(code);
            body.writeVarInt(timing.ticks());
            body.writeBoolean(timing.opensBeforeTyping());
            body.writeFloat(timing.typingSpeed());
        });
    }

    /**
     * Reads the effects, skipping an entry whose kind code this version doesn't know, whose name isn't an id, or whose
     * timing no effect can have.
     */
    private static Map<String, EffectTiming> readEffects(FriendlyByteBuf body) {
        int count = body.readVarInt();
        if (count < 0) {
            throw new DecoderException("Bad effect count: " + count);
        }
        if (count > MAX_EFFECTS) {
            throw new DecoderException("Too many effects: " + count);
        }
        Map<String, EffectTiming> effects = new HashMap<>();
        for (int i = 0; i < count; i++) {
            String name = NAME.decode(body);
            int code = body.readUnsignedByte();
            int ticks = body.readVarInt();
            boolean opensBeforeTyping = body.readBoolean();
            float typingSpeed = body.readFloat();
            Identifier id = Identifier.tryParse(name);
            if (id != null && code < KIND_CODES.size()) {
                timing(KIND_CODES.get(code), ticks, opensBeforeTyping, typingSpeed)
                        .ifPresent(timing -> effects.put(id.toString(), timing));
            }
        }
        return effects;
    }

    /** The timing a hello gave, or empty if no effect can have it. */
    private static Optional<EffectTiming> timing(BarkEffect.Kind kind, int ticks, boolean opensBeforeTyping, float typingSpeed) {
        try {
            return Optional.of(new EffectTiming(kind, ticks, opensBeforeTyping, typingSpeed));
        } catch (IllegalArgumentException outOfRange) {
            return Optional.empty();
        }
    }

    private static ServerHelloPayload read(FriendlyByteBuf buf) {
        int protocol = buf.readVarInt();
        String modVersion = NAME.decode(buf);
        Set<String> tags = TAGS.decode(buf);
        boolean joinNotices = buf.readBoolean();
        Map<String, TagLook> modTags = new HashMap<>();
        Set<String> largeItems = new HashSet<>();
        Map<String, EffectTiming> effects = new HashMap<>();
        Extras.read(buf, (field, body) -> {
            if (field == MOD_TAGS_FIELD) {
                modTags.putAll(readModTags(body));
            } else if (field == LARGE_ITEMS_FIELD) {
                largeItems.addAll(ITEMS.decode(body));
            } else if (field == EFFECTS_FIELD) {
                effects.putAll(readEffects(body));
            }
        });
        return new ServerHelloPayload(protocol, modVersion, tags, joinNotices, modTags, largeItems, effects);
    }

    @Override
    public Type<ServerHelloPayload> type() {
        return TYPE;
    }
}
