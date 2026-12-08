package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BarkValuesTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void aValueNameMustBeInModIdFormWithoutASlash() {
        assertTrue(BarkValues.refusal(id("x", ""), Set.of()).isPresent());
        assertTrue(BarkValues.refusal(id("x", "a/b"), Set.of()).isPresent());
        assertEquals(Optional.empty(), BarkValues.refusal(id("x", "a"), Set.of()));
    }

    @Test
    void aValueCantUseBarksOrATagNameAsItsNamespace() {
        for (String ns : new String[] {"barks", "count", "task", "achievement", "gold"}) {
            assertTrue(BarkValues.refusal(id(ns, "x"), Set.of()).isPresent(), ns);
        }
    }

    @Test
    void aValueNameIsRegisteredOnce() {
        Identifier name = id("valuestest", "once");
        assertEquals(Optional.empty(), BarkValues.refusal(name, Set.of()));
        assertTrue(BarkValues.refusal(name, Set.of(name)).isPresent());
        BarkValues.register(name, (speaker, reader) -> null);
        assertTrue(BarkValues.get(name).isPresent());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> BarkValues.register(name, (speaker, reader) -> null));
    }

    @Test
    void aValueNameIsAtMost64Characters() {
        assertTrue(BarkValues.refusal(id("valuestest", "x".repeat(60)), Set.of()).isPresent());
        assertEquals(Optional.empty(), BarkValues.refusal(id("valuestest", "x".repeat(50)), Set.of()));
    }
}
