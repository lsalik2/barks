package net.slk.barks.core.network;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * Where a line's speaker is when it isn't an entity, as it travels to a client.
 *
 * <p>Wire format: a varint kind (0 a point, 1 a block, 2 a screen spot), then the body. A kind this version doesn't know
 * reads as empty, and the client then drops the line. A screen spot carries no player: only that player is sent it.
 */
public sealed interface SpeakerPlace {
    /** A point in the world: three doubles. */
    record Point(Vec3 point) implements SpeakerPlace {
        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(0);
            buf.writeDouble(point.x);
            buf.writeDouble(point.y);
            buf.writeDouble(point.z);
        }
    }

    /** A block position: its packed long. */
    record Block(BlockPos pos) implements SpeakerPlace {
        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(1);
            buf.writeLong(pos.asLong());
        }
    }

    /** A spot on one player's screen, as fractions of its width and height: two floats. */
    record Screen(float x, float y) implements SpeakerPlace {
        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(2);
            buf.writeFloat(x);
            buf.writeFloat(y);
        }
    }

    /** Writes this place: its kind, then its body. */
    void write(FriendlyByteBuf buf);

    /** Reads a place; a kind this version doesn't know reads as empty. */
    static Optional<SpeakerPlace> read(FriendlyByteBuf buf) {
        return switch (buf.readVarInt()) {
            case 0 -> Optional.of(new Point(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));
            case 1 -> Optional.of(new Block(BlockPos.of(buf.readLong())));
            case 2 -> Optional.of(new Screen(buf.readFloat(), buf.readFloat()));
            default -> Optional.empty();
        };
    }
}
