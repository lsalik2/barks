package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BarkEmotionTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void unsetOptionsAreNeutral() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "plain")).build();
        assertEquals(id("test", "plain"), emotion.id());
        assertEquals(1f, emotion.typingSpeedMultiplier());
        assertEquals(1f, emotion.voicePitchMultiplier());
        assertEquals(BarkArrival.fade(), emotion.arrival());
        assertEquals(BarkLeaving.fade(), emotion.leaving());
        assertEquals(BarkTextMotion.still(), emotion.textMotion());
        assertEquals(BarkLetters.instant(), emotion.letters());
        assertEquals(BarkBubbleMotion.still(), emotion.bubbleMotion());
        assertEquals(BarkTypingReaction.nothing(), emotion.typingReaction());
        assertEquals(BarkEmphasis.swell().size(1.5f), emotion.emphasis());
        assertEquals(BarkEdge.plain(), emotion.edge());
    }

    @Test
    void movesAreKept() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "moves"))
                .arrive(BarkArrival.drop())
                .edge(BarkEdge.puffy().size(4))
                .build();
        assertEquals(BarkArrival.drop(), emotion.arrival());
        assertEquals(BarkEdge.puffy().size(4), emotion.edge());
    }

    @Test
    void toBuilderCopiesUnderANewId() {
        BarkEmotion copy = BarkEmotions.HAPPY.toBuilder(id("test", "glad")).edge(BarkEdge.spiky()).build();
        assertEquals(id("test", "glad"), copy.id());
        assertEquals(BarkEmotions.HAPPY.arrival(), copy.arrival());
        assertEquals(BarkEmotions.HAPPY.textMotion(), copy.textMotion());
        assertEquals(BarkEmotions.HAPPY.typingSpeedMultiplier(), copy.typingSpeedMultiplier());
        assertEquals(BarkEmotions.HAPPY.voicePitchMultiplier(), copy.voicePitchMultiplier());
        assertEquals(BarkEdge.spiky(), copy.edge());
    }

    @Test
    void nullMovesAreRefused() {
        BarkEmotion.Builder b = BarkEmotion.builder(id("test", "nulls"));
        assertThrows(NullPointerException.class, () -> b.arrive(null));
        assertThrows(NullPointerException.class, () -> b.leave(null));
        assertThrows(NullPointerException.class, () -> b.textMotion(null));
        assertThrows(NullPointerException.class, () -> b.letters(null));
        assertThrows(NullPointerException.class, () -> b.bubbleMotion(null));
        assertThrows(NullPointerException.class, () -> b.onTyping(null));
        assertThrows(NullPointerException.class, () -> b.emphasis(null));
        assertThrows(NullPointerException.class, () -> b.edge(null));
    }

    @Test
    void setOptionsAreKept() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "smug"))
                .textMotion(BarkTextMotion.wave())
                .typingSpeedMultiplier(0.9f)
                .voicePitchMultiplier(1.05f)
                .arrive(BarkArrival.pop())
                .build();
        assertEquals(BarkTextMotion.wave(), emotion.textMotion());
        assertEquals(0.9f, emotion.typingSpeedMultiplier());
        assertEquals(1.05f, emotion.voicePitchMultiplier());
        assertEquals(BarkArrival.pop(), emotion.arrival());
    }

    @Test
    void badMultipliersAreRefused() {
        BarkEmotion.Builder builder = BarkEmotion.builder(id("test", "bad"));
        for (float bad : new float[] {0f, -1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> builder.typingSpeedMultiplier(bad));
            assertThrows(IllegalArgumentException.class, () -> builder.voicePitchMultiplier(bad));
        }
    }

    @Test
    void nullsAreRefused() {
        assertThrows(NullPointerException.class, () -> BarkEmotion.builder(null));
    }

    @Test
    void equalValuesAreEqual() {
        BarkEmotion a = BarkEmotion.builder(id("test", "e")).textMotion(BarkTextMotion.shake()).voicePitchMultiplier(1.1f).build();
        BarkEmotion b = BarkEmotion.builder(id("test", "e")).textMotion(BarkTextMotion.shake()).voicePitchMultiplier(1.1f).build();
        BarkEmotion c = BarkEmotion.builder(id("test", "e")).textMotion(BarkTextMotion.shake()).voicePitchMultiplier(1.2f).build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        BarkEmotion d = a.toBuilder(id("test", "e")).edge(BarkEdge.spiky()).build();
        assertNotEquals(a, d);
    }

    private static final BarkCustomMove SWAY = BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, id("emotiontest", "sway"))
            .setting("height", 2);
    private static final BarkCustomMove ZAP = BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, id("emotiontest", "zap"));

    @Test
    void aCustomMoveKeepsTheFallbackPart() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "custom")).textMotion(BarkTextMotion.shake()).custom(SWAY).build();
        assertEquals(BarkTextMotion.shake(), emotion.textMotion());
        assertSame(SWAY, emotion.custom(BarkEffect.Kind.TEXT_MOTION).get());
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.ARRIVAL));
        assertEquals(Optional.empty(), BarkEmotion.builder(id("test", "plain")).build().custom(BarkEffect.Kind.EDGE));
    }

    @Test
    void aCustomMoveReplacesAnotherOfItsKind() {
        BarkCustomMove other = BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, id("emotiontest", "other"));
        BarkEmotion emotion = BarkEmotion.builder(id("test", "twice")).custom(SWAY).custom(ZAP).custom(other).build();
        assertEquals(Optional.of(other), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.of(ZAP), emotion.custom(BarkEffect.Kind.ARRIVAL));
    }

    @Test
    void withFallbacksDropsEveryCustomMove() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "custom"))
                .textMotion(BarkTextMotion.shake())
                .arrive(BarkArrival.pop())
                .custom(SWAY)
                .custom(ZAP)
                .build();
        BarkEmotion plain = emotion.withFallbacks();
        for (BarkEffect.Kind part : BarkEffect.Kind.values()) {
            if (part != BarkEffect.Kind.TAG) {
                assertEquals(Optional.empty(), plain.custom(part), part.name());
            }
        }
        assertEquals(BarkEmotion.builder(id("test", "custom")).textMotion(BarkTextMotion.shake()).arrive(BarkArrival.pop()).build(),
                plain);
        assertEquals(Optional.of(SWAY), emotion.custom(BarkEffect.Kind.TEXT_MOTION), "the original keeps its moves");
    }

    @Test
    void withFallbacksOfAPlainEmotionIsItself() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "plain")).textMotion(BarkTextMotion.wave()).build();
        assertSame(emotion, emotion.withFallbacks());
    }

    @Test
    void removeCustom() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "custom")).custom(SWAY).custom(ZAP)
                .removeCustom(BarkEffect.Kind.TEXT_MOTION)
                .removeCustom(BarkEffect.Kind.EDGE)
                .build();
        assertEquals(Optional.empty(), emotion.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.of(ZAP), emotion.custom(BarkEffect.Kind.ARRIVAL));
    }

    @Test
    void customMovesCountInEquality() {
        BarkEmotion a = BarkEmotion.builder(id("test", "e")).custom(SWAY).build();
        BarkEmotion b = BarkEmotion.builder(id("test", "e")).custom(SWAY).build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, BarkEmotion.builder(id("test", "e")).build());
        assertNotEquals(a, BarkEmotion.builder(id("test", "e")).custom(SWAY.setting("height", 3)).build());
        assertNotEquals(a, BarkEmotion.builder(id("test", "e")).custom(SWAY).custom(ZAP).build());
        assertTrue(a.toString().contains(SWAY.toString()), a.toString());
    }

    @Test
    void toBuilderKeepsCustomMoves() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "custom")).custom(SWAY).custom(ZAP).build();
        BarkEmotion copy = emotion.toBuilder(id("test", "copy")).removeCustom(BarkEffect.Kind.ARRIVAL).build();
        assertEquals(Optional.of(SWAY), copy.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.empty(), copy.custom(BarkEffect.Kind.ARRIVAL));
        assertEquals(Optional.of(ZAP), emotion.custom(BarkEffect.Kind.ARRIVAL), "a builder's changes don't reach the source");
        assertEquals(emotion, emotion.toBuilder(id("test", "custom")).build());
    }

    @Test
    void aBuiltEmotionDoesNotChangeWithItsBuilder() {
        BarkEmotion.Builder builder = BarkEmotion.builder(id("test", "custom")).custom(SWAY);
        BarkEmotion first = builder.build();
        builder.custom(ZAP).removeCustom(BarkEffect.Kind.TEXT_MOTION);
        assertEquals(Optional.of(SWAY), first.custom(BarkEffect.Kind.TEXT_MOTION));
        assertEquals(Optional.empty(), first.custom(BarkEffect.Kind.ARRIVAL));
    }

    @Test
    void customOfATagIsRefused() {
        BarkEmotion emotion = BarkEmotion.builder(id("test", "custom")).custom(SWAY).build();
        assertThrows(IllegalArgumentException.class, () -> emotion.custom(BarkEffect.Kind.TAG));
        assertThrows(IllegalArgumentException.class,
                () -> BarkEmotion.builder(id("test", "custom")).removeCustom(BarkEffect.Kind.TAG));
        assertThrows(NullPointerException.class, () -> emotion.custom(null));
        assertThrows(NullPointerException.class, () -> BarkEmotion.builder(id("test", "custom")).custom(null));
        assertThrows(NullPointerException.class, () -> BarkEmotion.builder(id("test", "custom")).removeCustom(null));
    }
}
