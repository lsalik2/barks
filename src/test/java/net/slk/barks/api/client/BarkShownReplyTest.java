package net.slk.barks.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * A shown reply hangs under exactly one entity, block or point, as every reply does today, and compares, hashes and prints
 * by value.
 */
class BarkShownReplyTest {
    private static final OptionalInt ENTITY = OptionalInt.of(42);
    private static final Optional<BlockPos> BLOCK = Optional.of(new BlockPos(3, 64, -9));
    private static final Optional<Vec3> POINT = Optional.of(new Vec3(1.5, 64, -3.25));

    private static BarkShownReply reply(OptionalInt entity, Optional<BlockPos> block, Optional<Vec3> point) {
        return new BarkShownReply("wares", "Show me your wares", true, entity, block, point);
    }

    @Test
    void hangsUnderExactlyOneEntityBlockOrPoint() {
        assertEquals(ENTITY, reply(ENTITY, Optional.empty(), Optional.empty()).entity());
        assertEquals(BLOCK, reply(OptionalInt.empty(), BLOCK, Optional.empty()).block());
        assertEquals(POINT, reply(OptionalInt.empty(), Optional.empty(), POINT).point());
        List<Runnable> notOne = List.of(
                () -> reply(OptionalInt.empty(), Optional.empty(), Optional.empty()),
                () -> reply(ENTITY, BLOCK, Optional.empty()),
                () -> reply(ENTITY, Optional.empty(), POINT),
                () -> reply(OptionalInt.empty(), BLOCK, POINT),
                () -> reply(ENTITY, BLOCK, POINT));
        for (Runnable make : notOne) {
            assertThrows(IllegalArgumentException.class, make::run);
        }
    }

    @Test
    void refusesANull() {
        assertThrows(NullPointerException.class, () -> new BarkShownReply(null, "Yes", true, ENTITY, Optional.empty(), Optional.empty()));
        assertThrows(NullPointerException.class, () -> new BarkShownReply("yes", null, true, ENTITY, Optional.empty(), Optional.empty()));
        assertThrows(NullPointerException.class, () -> new BarkShownReply("yes", "Yes", true, null, BLOCK, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new BarkShownReply("yes", "Yes", true, ENTITY, null, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new BarkShownReply("yes", "Yes", true, ENTITY, Optional.empty(), null));
    }

    @Test
    void comparesHashesAndPrintsByValue() {
        BarkShownReply underEntity = reply(ENTITY, Optional.empty(), Optional.empty());
        assertEquals(underEntity, reply(OptionalInt.of(42), Optional.empty(), Optional.empty()));
        assertEquals(underEntity.hashCode(), reply(OptionalInt.of(42), Optional.empty(), Optional.empty()).hashCode());
        assertNotEquals(underEntity, reply(OptionalInt.of(43), Optional.empty(), Optional.empty()));
        assertNotEquals(underEntity, new BarkShownReply("wares", "Show me your wares", false, ENTITY, Optional.empty(), Optional.empty()));
        assertNotEquals(underEntity, new BarkShownReply("bye", "Show me your wares", true, ENTITY, Optional.empty(), Optional.empty()));
        assertNotEquals(underEntity, reply(OptionalInt.empty(), BLOCK, Optional.empty()));
        assertEquals("BarkShownReply[id=wares, text=Show me your wares, pickable=true, entity=42]", underEntity.toString());
        assertEquals("BarkShownReply[id=wares, text=Show me your wares, pickable=true, block=(3, 64, -9)]",
                reply(OptionalInt.empty(), BLOCK, Optional.empty()).toString());
        assertEquals("BarkShownReply[id=wares, text=Show me your wares, pickable=true, point=(1.5, 64.0, -3.25)]",
                reply(OptionalInt.empty(), Optional.empty(), POINT).toString());
    }
}
