package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BarkEmotionsTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void builtInEmotionsAreRegistered() {
        for (String name : new String[] {
            "neutral", "happy", "angry", "sad", "scared", "surprised", "excited", "sleepy", "dizzy"
        }) {
            assertTrue(BarkEmotions.get(id("barks", name)).isPresent(), name);
        }
        assertSame(BarkEmotions.ANGRY, BarkEmotions.get(id("barks", "angry")).orElseThrow());
        assertEquals(BarkTextMotion.Move.SHAKE, BarkEmotions.ANGRY.textMotion().move());
        assertEquals(0.6f, BarkEmotions.SAD.typingSpeedMultiplier());
        assertEquals(BarkArrival.Move.POP, BarkEmotions.HAPPY.arrival().move());
    }

    @Test
    void duplicateEmotionIdThrows() {
        BarkEmotion dup = BarkEmotion.builder(id("barks", "happy")).build();
        assertThrows(IllegalArgumentException.class, () -> BarkEmotions.register(dup));
    }

    @Test
    void customEmotionCanBeRegistered() {
        BarkEmotion smug = BarkEmotion.builder(id("test", "smug"))
                .typingSpeedMultiplier(0.9f)
                .voicePitchMultiplier(0.95f)
                .build();
        assertSame(smug, BarkEmotions.register(smug));
        assertEquals(Optional.of(smug), BarkEmotions.get(id("test", "smug")));
    }

    @Test
    void unknownEmotionIsEmpty() {
        assertTrue(BarkEmotions.get(id("test", "nope")).isEmpty());
    }

    private static void check(
            BarkEmotion e, BarkArrival arrive, BarkLeaving leave, BarkTextMotion text, BarkLetters letters,
            BarkBubbleMotion bubble, BarkTypingReaction typing, BarkEmphasis emphasis, BarkEdge edge,
            float typingSpeed, float pitch) {
        String n = e.id().toString();
        assertEquals(arrive, e.arrival(), n);
        assertEquals(leave, e.leaving(), n);
        assertEquals(text, e.textMotion(), n);
        assertEquals(letters, e.letters(), n);
        assertEquals(bubble, e.bubbleMotion(), n);
        assertEquals(typing, e.typingReaction(), n);
        assertEquals(emphasis, e.emphasis(), n);
        assertEquals(edge, e.edge(), n);
        assertEquals(typingSpeed, e.typingSpeedMultiplier(), n);
        assertEquals(pitch, e.voicePitchMultiplier(), n);
    }

    @Test
    void readyMadeEmotionsMatchTheSpec() {
        check(BarkEmotions.NEUTRAL, BarkArrival.fade(), BarkLeaving.fade(), BarkTextMotion.still(),
                BarkLetters.instant(), BarkBubbleMotion.still(), BarkTypingReaction.nothing(),
                BarkEmphasis.swell().size(1.5f), BarkEdge.plain(), 1.0f, 1.0f);
        check(BarkEmotions.HAPPY, BarkArrival.pop().overshoot(0.15f), BarkLeaving.popOut(), BarkTextMotion.wave(),
                BarkLetters.pop(), BarkBubbleMotion.bob(), BarkTypingReaction.hopEachWord(), BarkEmphasis.stretch(),
                BarkEdge.puffy(), 1.0f, 1.1f);
        check(BarkEmotions.ANGRY, BarkArrival.burst(), BarkLeaving.fade().ticks(6), BarkTextMotion.shake(),
                BarkLetters.slam(), BarkBubbleMotion.still(), BarkTypingReaction.joltEachWord().amount(1.5f),
                BarkEmphasis.stamp(), BarkEdge.spiky(), 1.1f, 0.8f);
        check(BarkEmotions.SAD, BarkArrival.fade().ticks(12), BarkLeaving.sink(), BarkTextMotion.droop(),
                BarkLetters.fade().ticks(6), BarkBubbleMotion.sink(), BarkTypingReaction.nothing(),
                BarkEmphasis.stretch().width(1.3f).typingSpeed(0.3f).holdTicks(30).snapBack(0f), BarkEdge.droopy(),
                0.6f, 0.85f);
        check(BarkEmotions.SCARED, BarkArrival.jelly().ticks(10).squash(0.25f).wobbles(3),
                BarkLeaving.shrink().ticks(5), BarkTextMotion.shiver(), BarkLetters.instant(),
                BarkBubbleMotion.shiver().amount(0.4f), BarkTypingReaction.nothing(),
                BarkEmphasis.stretch().width(1.4f), BarkEdge.wobbly(), 1.4f, 1.2f);
        check(BarkEmotions.SURPRISED, BarkArrival.pop().startSize(0.4f).overshoot(0.35f), BarkLeaving.fade(),
                BarkTextMotion.still(), BarkLetters.pop().overshoot(0.6f), BarkBubbleMotion.still(),
                BarkTypingReaction.nothing(), BarkEmphasis.swell().size(2.2f),
                BarkEdge.spiky().size(3).gap(9).flicker(false), 1.0f, 1.25f);
        check(BarkEmotions.EXCITED, BarkArrival.drop(), BarkLeaving.popOut(), BarkTextMotion.hop(),
                BarkLetters.drop().ticks(4).distance(5f), BarkBubbleMotion.still(),
                BarkTypingReaction.hopEachLetter(), BarkEmphasis.swell().size(2f), BarkEdge.puffy(), 1.3f, 1.15f);
        check(BarkEmotions.SLEEPY, BarkArrival.unfold().ticks(14).overshoot(0f), BarkLeaving.deflate().ticks(14),
                BarkTextMotion.wobble().size(0.75f).speed(0.25f), BarkLetters.fade().ticks(8),
                BarkBubbleMotion.breathe().amount(0.04f).speed(0.25f), BarkTypingReaction.nothing(),
                BarkEmphasis.swell().size(1.3f).typingSpeed(0.25f), BarkEdge.plain(), 0.5f, 0.9f);
        check(BarkEmotions.DIZZY, BarkArrival.jelly().ticks(16).squash(0.4f).wobbles(3), BarkLeaving.floatAway(),
                BarkTextMotion.wobble().size(1.25f).speed(0.6f), BarkLetters.slide().ticks(5).distance(4f),
                BarkBubbleMotion.bob().amount(1.5f).speed(0.3f), BarkTypingReaction.nothing(),
                BarkEmphasis.stretch().width(1.5f), BarkEdge.wobbly().speed(0.5f), 0.9f, 1.0f);
    }
}
