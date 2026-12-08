package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;

/**
 * Who says the lines of a trigger that has no NPC: in JSON {@code "player"}, or a block, point or screen role.
 */
public sealed interface SpeakerSpec {
    /** The codec. */
    Codec<SpeakerSpec> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<SpeakerSpec, T>> decode(DynamicOps<T> ops, T input) {
            if (ops.getStringValue(input).isSuccess()) {
                return ops.getStringValue(input).flatMap(name -> name.equals(RoleSpec.PLAYER)
                        ? DataResult.success(Pair.of((SpeakerSpec) new ThePlayer(), ops.empty()))
                        : DataResult.error(() -> "a speaker is \"player\", or a block, point or screen role, not \"" + name + "\""));
            }
            return RoleSpec.CODEC.decode(ops, input).flatMap(pair -> pair.getFirst() instanceof RoleSpec.Match
                    ? DataResult.<Pair<SpeakerSpec, T>>error(() -> "a speaker is \"player\", or a block, point or screen role: "
                            + "an entity is the NPC, which who names")
                    : DataResult.success(Pair.of((SpeakerSpec) new Fixed(pair.getFirst()), pair.getSecond())));
        }

        @Override
        public <T> DataResult<T> encode(SpeakerSpec input, DynamicOps<T> ops, T prefix) {
            return switch (input) {
                case ThePlayer player -> ops.mergeToPrimitive(prefix, ops.createString(RoleSpec.PLAYER));
                case Fixed fixed -> RoleSpec.CODEC.encode(fixed.role(), ops, prefix);
            };
        }
    };

    /** The player the lines are for. */
    record ThePlayer() implements SpeakerSpec {}

    /**
     * A block, a point or a spot on the player's screen.
     *
     * @param role the role, never a match
     */
    record Fixed(RoleSpec role) implements SpeakerSpec {
        public Fixed {
            if (role instanceof RoleSpec.Match) {
                throw new IllegalArgumentException("a fixed speaker is a block, a point or a screen spot");
            }
        }
    }
}
