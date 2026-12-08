package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * What can play a role of a scene or conversation file, which is filled as it starts. In JSON it is one of:
 * <ul>
 * <li>{@code {"tag": ..., "type": ...}}, with at least one of the two: an entity with that tag, of that type;</li>
 * <li>{@code {"block": [x, y, z]}}, a block;</li>
 * <li>{@code {"point": [x, y, z]}}, a point;</li>
 * <li>{@code {"screen": [x, y]}}, a spot on the player's screen, each from 0 to 1.</li>
 * </ul>
 * Blocks and points are in the level the scene or conversation starts in. The role name {@link #PLAYER} always means the
 * player, and a file can't define it.
 */
public sealed interface RoleSpec {
    /** The role that is always the player. */
    String PLAYER = "player";

    /** How far from the player or place roles are filled, in blocks, unless the file says otherwise. */
    double DEFAULT_SEARCH_DISTANCE = 16;

    /** The codec. */
    Codec<RoleSpec> CODEC = codec();

    /** The codec of a file's roles: an object of names to roles, kept in the order written, which is the order they fill. */
    Codec<List<Named>> ROLES = TemplateCodecs.map(CODEC).xmap(
            roles -> roles.entrySet().stream().map(role -> new Named(role.getKey(), role.getValue())).toList(),
            roles -> {
                Map<String, RoleSpec> map = new LinkedHashMap<>();
                roles.forEach(role -> map.put(role.name(), role.spec()));
                return TemplateCodecs.ordered(map);
            });

    /**
     * An entity with a tag, of a type, or both.
     *
     * @param tag the tag the entity has
     * @param type the entity's type
     */
    record Match(Optional<String> tag, Optional<Identifier> type) implements RoleSpec {
        public Match {
            if (tag.isEmpty() && type.isEmpty()) {
                throw new IllegalArgumentException("a role needs a tag, a type, or both");
            }
        }
    }

    /**
     * A block.
     *
     * @param pos the block's position
     */
    record Block(BlockPos pos) implements RoleSpec {}

    /**
     * A point.
     *
     * @param point the point
     */
    record Point(Vec3 point) implements RoleSpec {}

    /**
     * A spot on the player's screen.
     *
     * @param x how far across, from 0 (left) to 1 (right)
     * @param y how far down, from 0 (top) to 1 (bottom)
     */
    record Screen(float x, float y) implements RoleSpec {}

    /**
     * A role with its name, as a file lists it.
     *
     * @param name the role's name, which lines and {@code replies_under} use
     * @param spec what can play it
     */
    record Named(String name, RoleSpec spec) {}

    /** Makes the codec: the first of block, point and screen that is there picks the kind, else it is a match. */
    private static Codec<RoleSpec> codec() {
        MapCodec<Match> match = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.optional("tag", TemplateCodecs.NAME).forGetter(Match::tag),
                        TemplateCodecs.optional("type", Identifier.CODEC).forGetter(Match::type))
                .apply(i, Match::new));
        Codec<List<Float>> xy = Codec.FLOAT.listOf().validate(spot -> spot.size() == 2 && spot.stream().allMatch(f -> f >= 0 && f <= 1)
                ? DataResult.success(spot)
                : DataResult.error(() -> "a screen spot is [x, y], each from 0 to 1, not " + spot));
        MapCodec<Block> block = TemplateCodecs.required("block", BlockPos.CODEC).xmap(Block::new, Block::pos);
        MapCodec<Point> point = TemplateCodecs.required("point", Vec3.CODEC).xmap(Point::new, Point::point);
        MapCodec<Screen> screen = TemplateCodecs.required("screen", xy).xmap(
                spot -> new Screen(spot.getFirst(), spot.get(1)), spot -> List.of(spot.x(), spot.y()));
        Map<String, MapCodec<? extends RoleSpec>> places = new LinkedHashMap<>();
        places.put("block", block);
        places.put("point", point);
        places.put("screen", screen);
        Set<String> keys = Set.of("tag", "type", "block", "point", "screen");
        MapCodec<RoleSpec> role = new MapCodec<>() {
            @Override
            public <T> Stream<T> keys(DynamicOps<T> ops) {
                return keys.stream().map(ops::createString);
            }

            @Override
            public <T> DataResult<RoleSpec> decode(DynamicOps<T> ops, MapLike<T> input) {
                for (Map.Entry<String, MapCodec<? extends RoleSpec>> place : places.entrySet()) {
                    if (input.get(place.getKey()) == null) {
                        continue;
                    }
                    Optional<String> other = keys.stream().filter(key -> !key.equals(place.getKey()) && input.get(key) != null).findFirst();
                    if (other.isPresent()) {
                        return TemplateCodecs.error(other.get(), "a role is {tag, type}, {block}, {point} or {screen}, so "
                                + other.get() + " can't go with " + place.getKey());
                    }
                    return place.getValue().decode(ops, input).map(spec -> spec);
                }
                if (input.get("tag") == null && input.get("type") == null) {
                    return TemplateCodecs.error("", "a role needs a tag, a type, or both; or a block, a point or a screen spot");
                }
                return match.decode(ops, input).map(spec -> spec);
            }

            @Override
            public <T> RecordBuilder<T> encode(RoleSpec input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                return switch (input) {
                    case Match m -> match.encode(m, ops, prefix);
                    case Block b -> block.encode(b, ops, prefix);
                    case Point p -> point.encode(p, ops, prefix);
                    case Screen s -> screen.encode(s, ops, prefix);
                };
            }
        };
        return TemplateCodecs.object(TemplateCodecs.strict(role, keys), "a role");
    }
}
