package net.slk.barks.core.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** A memory: its codec, which the attachments save with, and its withers, which give changed copies. */
class MemoryTest {
    private static final Identifier DOJO = Identifier.fromNamespaceAndPath("test", "dojo");
    private static final Identifier SMITH = Identifier.fromNamespaceAndPath("test", "smith");
    private static final Identifier HELPED = Identifier.fromNamespaceAndPath("test", "helped");
    private static final Identifier GREET = Identifier.fromNamespaceAndPath("test", "smith_greet");

    @Test
    void aMemoryRoundTrips() {
        Memory memory = new Memory(true, Set.of(DOJO, SMITH), Map.of(DOJO, Map.of("greet", Set.of("ready"))), Set.of(HELPED),
                Map.of(GREET, 24_000L));
        JsonElement json = Memory.CODEC.encodeStart(JsonOps.INSTANCE, memory).getOrThrow();
        assertEquals(memory, Memory.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(), "decoded from " + json);
        assertEquals(memory, Memory.EMPTY.withMet().withFinished(DOJO).withFinished(SMITH).withPick(DOJO, "greet", "ready")
                .withMark(HELPED).withFired(GREET, 24_000L), "the withers build the same memory");
    }

    @Test
    void emptyEncodesSmall() {
        assertEquals(new JsonObject(), Memory.CODEC.encodeStart(JsonOps.INSTANCE, Memory.EMPTY).getOrThrow());
    }

    @Test
    void withersDontChangeTheOriginal() {
        Memory marked = Memory.EMPTY.withMark(HELPED);
        assertTrue(marked.marks().contains(HELPED), "the copy has the mark");
        assertFalse(Memory.EMPTY.marks().contains(HELPED), "EMPTY still doesn't");
        assertFalse(marked.withoutMark(HELPED).marks().contains(HELPED), "a copy without it doesn't");
        assertTrue(marked.marks().contains(HELPED), "and the marked one still has it");
        Memory picked = marked.withPick(DOJO, "greet", "ready");
        assertTrue(picked.picked(DOJO, "greet", "ready") && !marked.picked(DOJO, "greet", "ready"), "a pick goes to the copy only");
        assertTrue(picked.withPick(DOJO, "greet", "what").picked(DOJO, "greet", "ready"), "another pick at the moment keeps the first");
    }
}
