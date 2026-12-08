package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.network.ServerHelloPayload;
import org.junit.jupiter.api.Test;

class BarkEffectsTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void registersAndFinds() {
        BarkEffect sway = BarkEffect.textMotion(id("effectstest", "sway")).setting("height", 2);
        assertSame(sway, BarkEffects.register(sway));
        assertEquals(Optional.of(sway), BarkEffects.get(id("effectstest", "sway")));
        assertTrue(BarkEffects.all().contains(sway));
        assertEquals(Optional.empty(), BarkEffects.get(id("effectstest", "nothing_here")));
        assertThrows(UnsupportedOperationException.class, () -> BarkEffects.all().clear());
        assertThrows(NullPointerException.class, () -> BarkEffects.register(null));
    }

    @Test
    void eachRefusalThrows() {
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.tag(id("barks", "x"))));
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.textMotion(id("wave", "x"))));
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.tag(id("t", "a/b"))));
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.tag(id("t", ""))));
        assertThrows(IllegalArgumentException.class,
                () -> BarkEffects.register(BarkEffect.edge(id("effectstest", "x".repeat(60)))));
        BarkEffects.register(BarkEffect.arrival(id("effectstest", "taken")));
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.arrival(id("effectstest", "taken"))));
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.tag(id("effectstest", "taken"))));
        BarkTags.register(BarkTag.builder(id("effectstest", "a_tag"), 0xFF0000).build());
        assertThrows(IllegalArgumentException.class, () -> BarkEffects.register(BarkEffect.tag(id("effectstest", "a_tag"))));
        assertThrows(IllegalArgumentException.class,
                () -> BarkEffects.register(BarkEffect.bubbleMotion(id("effectstest", "a_tag"))));
        assertFalse(BarkEffects.get(id("effectstest", "a_tag")).isPresent());
    }

    @Test
    void theTagCapCountsTagEffects() {
        int tagEffects = 10;
        Set<Identifier> effects = new HashSet<>();
        for (int i = 0; i < tagEffects; i++) {
            effects.add(id("full", "e" + i));
        }
        Set<Identifier> tags = new HashSet<>();
        for (int i = 0; tags.size() < ServerHelloPayload.MAX_TAGS - BarkMarkup.TAG_NAMES.size() - tagEffects; i++) {
            tags.add(id("full", "t" + i));
        }
        Identifier next = id("full", "one_more");
        assertTrue(BarkEffects.refusal(next, BarkEffect.Kind.TAG, effects, tagEffects, tags).isPresent());
        assertEquals(Optional.empty(), BarkEffects.refusal(next, BarkEffect.Kind.TEXT_MOTION, effects, tagEffects, tags),
                "only a tag effect joins the hello's tag names");
        effects.remove(id("full", "e0"));
        assertEquals(Optional.empty(), BarkEffects.refusal(next, BarkEffect.Kind.TAG, effects, tagEffects - 1, tags));
        tags.remove(id("full", "t0"));
        assertEquals(Optional.empty(), BarkEffects.refusal(next, BarkEffect.Kind.TAG, effects, tagEffects, tags));
    }

    @Test
    void theEffectCapHolds() {
        Set<Identifier> effects = new HashSet<>();
        for (int i = 0; effects.size() < ServerHelloPayload.MAX_EFFECTS; i++) {
            effects.add(id("full", "e" + i));
        }
        Identifier next = id("full", "one_more");
        assertTrue(BarkEffects.refusal(next, BarkEffect.Kind.EDGE, effects, 0, Set.of()).isPresent());
        effects.remove(id("full", "e0"));
        assertEquals(Optional.empty(), BarkEffects.refusal(next, BarkEffect.Kind.EDGE, effects, 0, Set.of()));
    }
}
