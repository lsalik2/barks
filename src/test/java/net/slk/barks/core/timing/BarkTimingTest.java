package net.slk.barks.core.timing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.server.ServerMarkup;
import org.junit.jupiter.api.Test;

class BarkTimingTest {
    private static ParsedLine<String> parse(String text) {
        return BarkMarkup.parse(List.of(new StyledRun<>(text, "s")));
    }

    /** Knows one item, the diamond. */
    private static final MarkupContext<String> ITEMS = MarkupContext.<String>plain().withItems(id ->
            id.equals("minecraft:diamond") ? Optional.of(new MarkupContext.ItemName("Diamond", "item.minecraft.diamond"))
                    : Optional.empty());

    @Test void holdHasAFloorOfTwoSeconds() { assertEquals(40, BarkTiming.holdTicks(0)); }

    @Test void holdGrowsWithLength() {
        assertEquals(42, BarkTiming.holdTicks(10));
        assertEquals(150, BarkTiming.holdTicks(100));
    }

    @Test void holdHasACeilingOfTenSeconds() { assertEquals(200, BarkTiming.holdTicks(300)); }

    @Test void typingAtFortyPerSecond() {
        assertEquals(20, BarkTiming.typingTicks(parse("a".repeat(40)), 40.0));
    }

    @Test void typingCountsPausesAndRoundsUp() {
        assertEquals(12, BarkTiming.typingTicks(parse("ab<pause:10>c"), 40.0));
    }

    @Test void typingSpeedTagSlowsDown() {
        assertEquals(4, BarkTiming.typingTicks(parse("<speed:0.5>abcd"), 40.0));
    }

    @Test void aPictureCountsAsOneLetter() {
        ParsedLine<String> line =
                BarkMarkup.parse(List.of(new StyledRun<>("<item:minecraft:diamond>ab</item>", "s")), ITEMS);
        assertEquals(3, BarkTiming.typingTicks(line, 20.0));
    }

    /** The server times a tag effect's words alone, as a client that draws it or drops it shows them. */
    @Test void anEffectTagsMarkupTakesNoTypingTime() {
        BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "t_glow")).setting("speed", 1f));
        MarkupContext<String> server = ServerMarkup.context();
        int plain = BarkTiming.typingTicks(BarkMarkup.parse(List.of(new StyledRun<>("ab", "s")), server), 20.0);
        assertEquals(plain, BarkTiming.typingTicks(
                BarkMarkup.parse(List.of(new StyledRun<>("<test:t_glow>ab</test:t_glow>", "s")), server), 20.0));
        assertEquals(plain, BarkTiming.typingTicks(
                BarkMarkup.parse(List.of(new StyledRun<>("<test:t_glow:3>ab</test:t_glow>", "s")), server), 20.0));
    }

    @Test void emphasisSlowsItsLetters() {
        assertEquals(7, BarkTiming.typingTicks(parse("<em>Hello</em>"), 40.0, 0.4f));
        assertEquals(3, BarkTiming.typingTicks(parse("<em>Hello</em>"), 40.0, 1f));
    }

    @Test void emphasisOfNothingKeepsTheSpeed() {
        assertEquals(3, BarkTiming.typingTicks(parse("<em>Hello</em>"), 40.0, BarkEmphasis.nothing().typingFactor()));
    }

    @Test void openingTicks() {
        assertEquals(14, BarkTiming.openingTicks(BarkArrival.unfold().ticks(14)));
        assertEquals(0, BarkTiming.openingTicks(BarkArrival.pop()));
        assertEquals(14, BarkTiming.openingTicks(BarkArrival.puff()));
    }

    private static final Identifier EMOTION = Identifier.fromNamespaceAndPath("timingtest", "emotion");
    private static final Identifier ZAP = Identifier.fromNamespaceAndPath("timingtest", "zap");

    /** Times the effects in the map, and no others. */
    private static EffectTimings timings(Map<Identifier, EffectTiming> map) {
        return id -> Optional.ofNullable(map.get(id));
    }

    /** An emotion that unrolls, with a custom arrival {@link #ZAP} beside it. */
    private static BarkEmotion arrivingBy(BarkCustomMove move) {
        return BarkEmotion.builder(EMOTION).arrive(BarkArrival.unroll()).custom(move).build();
    }

    @Test void aCustomArrivalThatOpensBeforeTypingDelaysTyping() {
        EffectTimings timings = timings(Map.of(ZAP, EffectTiming.of(BarkEffect.arrival(ZAP).ticks(12).opensBeforeTyping(true))));
        BarkCustomMove zap = BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ZAP);
        assertEquals(12, BarkTiming.openingTicks(arrivingBy(zap), timings));
        assertEquals(20, BarkTiming.openingTicks(arrivingBy(zap.setting(BarkEffect.TICKS, 20)), timings));
    }

    @Test void aCustomArrivalThatDoesNotOpenAddsNothing() {
        EffectTimings timings = timings(Map.of(ZAP, EffectTiming.of(BarkEffect.arrival(ZAP).ticks(12))));
        assertEquals(0, BarkTiming.openingTicks(arrivingBy(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ZAP)), timings));
    }

    @Test void anUnknownCustomArrivalTimesByItsFallback() {
        BarkEmotion emotion = arrivingBy(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ZAP));
        assertEquals(BarkArrival.unroll().ticks(), BarkTiming.openingTicks(emotion, EffectTimings.NONE));
    }

    @Test void aCustomArrivalOfAnotherKindTimesByItsFallback() {
        // Were the kind not checked, this timing would open for 30 ticks.
        EffectTimings timings = timings(Map.of(ZAP, new EffectTiming(BarkEffect.Kind.LEAVING, 30, true, 1f)));
        BarkEmotion emotion = arrivingBy(BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ZAP));
        assertEquals(BarkArrival.unroll().ticks(), BarkTiming.openingTicks(emotion, timings));
    }

    @Test void aCustomEmphasisSlowsItsLetters() {
        EffectTimings timings = timings(Map.of(ZAP, EffectTiming.of(BarkEffect.emphasis(ZAP).typingSpeed(0.5f))));
        BarkCustomMove zap = BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, ZAP);
        BarkEmphasis fallback = BarkEmphasis.stretch();
        BarkEmotion emotion = BarkEmotion.builder(EMOTION).emphasis(fallback).custom(zap).build();
        assertEquals(0.5f, BarkTiming.emphasisFactor(emotion, timings));
        BarkEmotion set = BarkEmotion.builder(EMOTION).emphasis(fallback).custom(zap.setting(BarkEffect.TYPING_SPEED, 0.25f)).build();
        assertEquals(0.25f, BarkTiming.emphasisFactor(set, timings));
        assertEquals(fallback.typingFactor(), BarkTiming.emphasisFactor(emotion, EffectTimings.NONE));
        EffectTimings anotherKind = timings(Map.of(ZAP, new EffectTiming(BarkEffect.Kind.TEXT_MOTION, 0, false, 0.5f)));
        assertEquals(fallback.typingFactor(), BarkTiming.emphasisFactor(emotion, anotherKind));
    }

    /**
     * An emotion with no custom move times as it did before 0.16, whatever effects the timings know: every built-in opens
     * by its arrival and slows its emphasis by its own factor.
     */
    @Test void anEmotionWithoutCustomMovesTimesAsBefore() {
        Identifier slow = Identifier.fromNamespaceAndPath("timingtest", "slow");
        EffectTimings timings = timings(Map.of(
                ZAP, EffectTiming.of(BarkEffect.arrival(ZAP).ticks(30).opensBeforeTyping(true)),
                slow, EffectTiming.of(BarkEffect.emphasis(slow).typingSpeed(0.1f))));
        List<BarkEmotion> builtIns = List.of(BarkEmotions.NEUTRAL, BarkEmotions.HAPPY, BarkEmotions.ANGRY, BarkEmotions.SAD,
                BarkEmotions.SCARED, BarkEmotions.SURPRISED, BarkEmotions.EXCITED, BarkEmotions.SLEEPY, BarkEmotions.DIZZY);
        for (BarkEmotion e : builtIns) {
            assertEquals(BarkTiming.openingTicks(e.arrival()), BarkTiming.openingTicks(e, timings), e.id().toString());
            assertEquals(e.emphasis().typingFactor(), BarkTiming.emphasisFactor(e, timings), e.id().toString());
        }
    }

    /** The registered timings find each effect as it is registered, even one registered after they were made. */
    @Test void registeredFindsARegisteredEffect() {
        EffectTimings registered = EffectTimings.registered();
        Identifier late = Identifier.fromNamespaceAndPath("timingtest", "registered_late");
        assertEquals(Optional.empty(), registered.of(late));
        BarkEffect effect = BarkEffects.register(BarkEffect.leaving(late).ticks(14));
        assertEquals(Optional.of(EffectTiming.of(effect)), registered.of(late));
        assertEquals(14, registered.of(late).orElseThrow().ticks());
    }

    @Test void turnIsTheSumOfItsParts() { assertEquals(74, BarkTiming.turnTicks(10, 14, 20, 30)); }

    @Test void turnSaturatesInsteadOfOverflowing() {
        assertEquals(Integer.MAX_VALUE, BarkTiming.turnTicks(0, 0, 10, Integer.MAX_VALUE));
    }

    @Test void longThinkingWithAnOpeningSaturates() {
        int opening = BarkTiming.openingTicks(BarkArrival.unfold());
        assertEquals(Integer.MAX_VALUE, BarkTiming.turnTicks(Integer.MAX_VALUE, opening, 10, 40));
        assertEquals(Integer.MAX_VALUE, BarkTiming.turnTicks(Integer.MAX_VALUE - 5, opening, 0, 0));
    }

    @Test void typingTicksBeforeCountsWeightsAndPauses() {
        ParsedLine<String> line = parse("ab<pause:10>cd");
        assertEquals(0, BarkTiming.typingTicksBefore(line, 0, 20.0, 1f));
        assertEquals(2, BarkTiming.typingTicksBefore(line, 2, 20.0, 1f));
        assertEquals(13, BarkTiming.typingTicksBefore(line, 3, 20.0, 1f));
        assertEquals(BarkTiming.typingTicks(line, 20.0, 1f), BarkTiming.typingTicksBefore(line, line.glyphs().size(), 20.0, 1f));
    }
}
