package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

class BarkConditionsTest {
    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("conditionstest", path);
    }

    @Test
    void aConditionIsRegisteredAndFound() {
        Predicate<ServerPlayer> test = player -> true;
        BarkConditions.register(id("found"), test);
        assertSame(test, BarkConditions.get(id("found")).orElseThrow());
        assertEquals(Optional.empty(), BarkConditions.get(id("never_registered")));
    }

    @Test
    void anIdIsRegisteredOnce() {
        Predicate<ServerPlayer> first = player -> true;
        BarkConditions.register(id("once"), first);
        assertThrows(IllegalArgumentException.class, () -> BarkConditions.register(id("once"), player -> false));
        assertSame(first, BarkConditions.get(id("once")).orElseThrow(), "the first registration stays");
    }

    @Test
    void nullsAreRefused() {
        assertThrows(NullPointerException.class, () -> BarkConditions.register(null, player -> true));
        assertThrows(NullPointerException.class, () -> BarkConditions.register(id("null_test"), null));
        assertThrows(NullPointerException.class, () -> BarkConditions.get(null));
        assertEquals(Optional.empty(), BarkConditions.get(id("null_test")), "a refused registration registers nothing");
    }
}
