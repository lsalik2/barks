package net.slk.barks.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import org.junit.jupiter.api.Test;

class BarkClientEffectsTest {
    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("client_effects_test", path);
    }

    @Test
    void registersALetterEffectForEachLetterKind() {
        List<BarkEffect> effects = List.of(BarkEffect.tag(id("tag")), BarkEffect.textMotion(id("text")),
                BarkEffect.letters(id("letters")), BarkEffect.emphasis(id("emphasis")));
        for (BarkEffect effect : effects) {
            BarkEffects.register(effect);
            BarkLetterEffect code = letter -> letter.offsetY(-1);
            BarkClientEffects.registerLetterEffect(effect.id(), code);
            assertSame(code, BarkClientEffects.letterEffect(effect.id()).orElseThrow(), effect.kind().name());
        }
        assertEquals(Optional.empty(), BarkClientEffects.letterEffect(id("never_registered")));
    }

    @Test
    void registersABubbleEffectForEachBubbleKind() {
        List<BarkEffect> effects = List.of(BarkEffect.bubbleMotion(id("bubble_motion")),
                BarkEffect.typingReaction(id("typing_reaction")), BarkEffect.arrival(id("bubble_arrival")),
                BarkEffect.leaving(id("bubble_leaving")));
        for (BarkEffect effect : effects) {
            BarkEffects.register(effect);
            BarkBubbleEffect code = bubble -> bubble.offsetY(-1);
            BarkClientEffects.registerBubbleEffect(effect.id(), code);
            assertSame(code, BarkClientEffects.bubbleEffect(effect.id()).orElseThrow(), effect.kind().name());
            assertEquals(Optional.empty(), BarkClientEffects.letterEffect(effect.id()), "a bubble effect is no letter effect");
        }
        assertEquals(Optional.empty(), BarkClientEffects.bubbleEffect(id("never_registered")));
    }

    @Test
    void registersAnEdgeEffect() {
        BarkEffect crackle = BarkEffects.register(BarkEffect.edge(id("crackle")));
        BarkEdgeEffect code = outline -> outline.fill(-1, 0);
        BarkClientEffects.registerEdgeEffect(crackle.id(), code);
        assertSame(code, BarkClientEffects.edgeEffect(crackle.id()).orElseThrow());
        assertEquals(Optional.empty(), BarkClientEffects.letterEffect(crackle.id()), "an edge effect is no letter effect");
        assertEquals(Optional.empty(), BarkClientEffects.bubbleEffect(crackle.id()), "nor a bubble effect");
        assertEquals(Optional.empty(), BarkClientEffects.edgeEffect(id("never_registered")));
        // its defaults: a reach of 4, still, and replaced by its fallback under reduced motion
        assertEquals(List.of(4, false, false), List.of(code.reach(), code.animated(), code.handlesReducedMotion()));
        // an edge is neither a letter effect nor a bubble effect
        IllegalArgumentException asLetter = assertThrows(IllegalArgumentException.class,
                () -> BarkClientEffects.registerLetterEffect(crackle.id(), letter -> { }));
        assertTrue(asLetter.getMessage().contains("edge"), asLetter.getMessage());
        // every other kind is refused as an edge effect
        for (BarkEffect effect : List.of(BarkEffect.tag(id("not_edge_tag")), BarkEffect.textMotion(id("not_edge_text")),
                BarkEffect.letters(id("not_edge_letters")), BarkEffect.emphasis(id("not_edge_emphasis")),
                BarkEffect.bubbleMotion(id("not_edge_bubble_motion")), BarkEffect.typingReaction(id("not_edge_reaction")),
                BarkEffect.arrival(id("not_edge_arrival")), BarkEffect.leaving(id("not_edge_leaving")))) {
            BarkEffects.register(effect);
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> BarkClientEffects.registerEdgeEffect(effect.id(), outline -> { }));
            assertTrue(refused.getMessage().contains(effect.kind().name().toLowerCase(Locale.ROOT)), refused.getMessage());
            assertTrue(refused.getMessage().contains("an edge effect draws an edge"), refused.getMessage());
            assertEquals(Optional.empty(), BarkClientEffects.edgeEffect(effect.id()));
        }
        // one with no common half, a second one, and nulls
        IllegalArgumentException clientOnly = assertThrows(IllegalArgumentException.class,
                () -> BarkClientEffects.registerEdgeEffect(id("edge_client_only"), outline -> { }));
        assertTrue(clientOnly.getMessage().contains("common initializer"), clientOnly.getMessage());
        assertThrows(IllegalArgumentException.class, () -> BarkClientEffects.registerEdgeEffect(crackle.id(), outline -> { }));
        assertSame(code, BarkClientEffects.edgeEffect(crackle.id()).orElseThrow());
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerEdgeEffect(null, outline -> { }));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerEdgeEffect(crackle.id(), null));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.edgeEffect(null));
    }

    @Test
    void refusesALetterKindForABubbleEffect() {
        for (BarkEffect effect : List.of(BarkEffect.tag(id("not_bubble_tag")), BarkEffect.textMotion(id("not_bubble_text")),
                BarkEffect.letters(id("not_bubble_letters")), BarkEffect.emphasis(id("not_bubble_emphasis")),
                BarkEffect.edge(id("not_bubble_edge")))) {
            BarkEffects.register(effect);
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> BarkClientEffects.registerBubbleEffect(effect.id(), bubble -> { }));
            assertTrue(refused.getMessage().contains(effect.kind().name().toLowerCase(Locale.ROOT)), refused.getMessage());
            assertEquals(Optional.empty(), BarkClientEffects.bubbleEffect(effect.id()));
        }
    }

    @Test
    void refusesABubbleEffectWithNoCommonRegistrationOrASecondOne() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> BarkClientEffects.registerBubbleEffect(id("bubble_client_only"), bubble -> { }));
        assertTrue(refused.getMessage().contains("common initializer"), refused.getMessage());
        BarkEffect bob = BarkEffects.register(BarkEffect.bubbleMotion(id("bubble_twice")));
        BarkBubbleEffect first = bubble -> { };
        BarkClientEffects.registerBubbleEffect(bob.id(), first);
        assertThrows(IllegalArgumentException.class, () -> BarkClientEffects.registerBubbleEffect(bob.id(), bubble -> { }));
        assertSame(first, BarkClientEffects.bubbleEffect(bob.id()).orElseThrow());
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerBubbleEffect(null, bubble -> { }));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerBubbleEffect(bob.id(), null));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.bubbleEffect(null));
    }

    @Test
    void refusesAnEffectWithNoCommonRegistration() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> BarkClientEffects.registerLetterEffect(id("client_only"), letter -> { }));
        assertTrue(refused.getMessage().contains("common initializer"), refused.getMessage());
        assertEquals(Optional.empty(), BarkClientEffects.letterEffect(id("client_only")));
    }

    @Test
    void refusesAKindThatIsNotAboutLetters() {
        BarkEffect arrival = BarkEffects.register(BarkEffect.arrival(id("arrival")));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> BarkClientEffects.registerLetterEffect(arrival.id(), letter -> { }));
        assertTrue(refused.getMessage().contains("arrival"), refused.getMessage());
        assertEquals(Optional.empty(), BarkClientEffects.letterEffect(arrival.id()));
    }

    @Test
    void refusesASecondRegistration() {
        BarkEffect sway = BarkEffects.register(BarkEffect.textMotion(id("twice")));
        BarkLetterEffect first = letter -> { };
        BarkClientEffects.registerLetterEffect(sway.id(), first);
        assertThrows(IllegalArgumentException.class, () -> BarkClientEffects.registerLetterEffect(sway.id(), letter -> { }));
        assertSame(first, BarkClientEffects.letterEffect(sway.id()).orElseThrow());
    }

    @Test
    void refusesNull() {
        BarkEffect tag = BarkEffects.register(BarkEffect.tag(id("null_code")));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerLetterEffect(null, letter -> { }));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.registerLetterEffect(tag.id(), null));
        assertThrows(NullPointerException.class, () -> BarkClientEffects.letterEffect(null));
        assertEquals(Optional.empty(), BarkClientEffects.letterEffect(tag.id()));
    }
}
