package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.network.ServerHelloPayload;
import org.junit.jupiter.api.Test;

class BarkTagsTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void aTagIsRegisteredAndFound() {
        BarkTag tag = BarkTag.builder(id("tagstest", "technique"), ChatFormatting.DARK_AQUA).bold().build();
        assertSame(tag, BarkTags.register(tag));
        assertEquals(Optional.of(tag), BarkTags.get(id("tagstest", "technique")));
        assertTrue(tag.bold() && !tag.italic());
        assertEquals(Optional.of(ChatFormatting.DARK_AQUA), tag.namedColor());
        assertEquals(OptionalInt.empty(), tag.rgb());
    }

    @Test
    void eachRefusalThrows() {
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("tagstest", "a/b"), 0xFF0000).build()));
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("item", "scroll"), 0xFF0000).build()));
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("barks", "x"), 0xFF0000).build()));
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("tagstest", "x".repeat(60)), 0xFF0000).build()));
        BarkTags.register(BarkTag.builder(id("tagstest", "taken"), 0xFF0000).build());
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("tagstest", "taken"), 0x00FF00).build()));
        assertThrows(IllegalArgumentException.class, () -> BarkTag.builder(id("tagstest", "bold"), ChatFormatting.BOLD));
    }

    @Test
    void theRegistryStopsAtTheHellosCap() {
        Set<Identifier> registered = new HashSet<>();
        for (int i = 0; registered.size() < ServerHelloPayload.MAX_TAGS - BarkMarkup.TAG_NAMES.size(); i++) {
            registered.add(id("full", "t" + i));
        }
        assertTrue(BarkTags.refusal(id("full", "one_more"), registered, Set.of(), 0).isPresent());
        registered.remove(id("full", "t0"));
        assertEquals(Optional.empty(), BarkTags.refusal(id("full", "one_more"), registered, Set.of(), 0));
        assertTrue(BarkTags.refusal(id("full", "one_more"), registered, Set.of(id("full", "e0")), 1).isPresent(),
                "a tag effect counts toward the cap");
        assertEquals(Optional.empty(), BarkTags.refusal(id("full", "one_more"), registered, Set.of(id("full", "e0")), 0),
                "an effect of another kind doesn't");
    }

    @Test
    void anIdRegisteredAsAnEffectIsRefused() {
        BarkEffects.register(BarkEffect.tag(id("tagstest", "glow")));
        BarkEffects.register(BarkEffect.textMotion(id("tagstest", "sway")));
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("tagstest", "glow"), 0xFF0000).build()));
        assertThrows(IllegalArgumentException.class, () -> BarkTags.register(BarkTag.builder(id("tagstest", "sway"), 0xFF0000).build()));
        assertEquals(Optional.empty(), BarkTags.get(id("tagstest", "glow")));
        assertTrue(BarkTags.refusal(id("x", "y"), Set.of(), Set.of(id("x", "y")), 0).isPresent());
    }
}
