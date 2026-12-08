package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkLeaving;
import net.slk.barks.api.BarkLetters;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.BarkTypingReaction;
import net.slk.barks.api.client.BarkBubble;
import net.slk.barks.api.client.BarkBubbleEffect;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkExtras;
import net.slk.barks.api.client.BarkLetter;
import net.slk.barks.api.client.BarkLetterEffect;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientHandshake;
import net.slk.barks.client.TypingSchedule;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LineMotionTest {
    private static List<Glyph<String>> glyphs(String markup) {
        return BarkMarkup.parse(List.of(new StyledRun<>(markup, "s"))).glyphs();
    }

    private static BarkEmotion only(BarkEmphasis emphasis) {
        return BarkEmotion.builder(Identifier.fromNamespaceAndPath("test", "e")).emphasis(emphasis).build();
    }

    private static GlyphPose[] poses(int n) {
        GlyphPose[] poses = new GlyphPose[n];
        for (int i = 0; i < n; i++) {
            poses[i] = new GlyphPose();
        }
        return poses;
    }

    private static LineMotion motion(String markup, int ticks, float factor, BarkEmotion emotion, int typingFrom) {
        List<Glyph<String>> g = glyphs(markup);
        return LineMotion.of(g, TypingSchedule.of(g, ticks, factor), emotion, typingFrom,
                BarkTiming.openingTicks(emotion.arrival()), CustomMoves.NONE);
    }

    @Test
    void glyphsShowOnSchedule() {
        LineMotion m = motion("abcd", 8, 1f, BarkEmotions.NEUTRAL, 5);
        GlyphPose[] p = poses(4);
        assertEquals(0, m.frame(6.9f, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(1, m.frame(7f, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(4, m.frame(13f, 0, false, false, 1, new BubbleTransform(), p));
    }

    @Test
    void wordAndLetterStarts() {
        LineMotion m = motion("hi there", 16, 1f, BarkEmotions.NEUTRAL, 0);
        assertArrayEquals(new float[] {2, 8}, m.wordStarts(), 1e-5f);
        assertArrayEquals(new float[] {2, 4, 8, 10, 12, 14, 16}, m.letterStarts(), 1e-5f);
    }

    @Test
    void emphasisWidensItsLettersOnly() {
        LineMotion m = motion("ab<em>cd</em>", 7, 0.4f, BarkEmotions.HAPPY, 0);
        GlyphPose[] p = poses(4);
        m.frame(6f, 0, false, false, 1, new BubbleTransform(), p);
        assertEquals(1f, p[0].layoutX, 1e-5);
        assertEquals(1f, p[1].layoutX, 1e-5);
        assertEquals(1.6125f, p[2].layoutX, 1e-4);
    }

    @Test
    void emphasisOfNothingLeavesLettersAlone() {
        LineMotion m = motion("ab<em>cd</em>", 7, 0.4f, only(BarkEmphasis.nothing()), 0);
        GlyphPose[] p = poses(4);
        for (float t : new float[] {0, 3, 6, 10, 50}) {
            m.frame(t, 0, false, false, 1, new BubbleTransform(), p);
            for (GlyphPose pose : p) {
                assertEquals(1f, pose.layoutX, 1e-6);
                assertEquals(1f, pose.scale, 1e-6);
            }
        }
    }

    @Test
    void reducedMotionIsStill() {
        LineMotion m = motion("ab<em>cd</em>", 7, 0.4f, BarkEmotions.HAPPY, 0);
        GlyphPose[] p = poses(4);
        float[] alpha = {1f / 3, 1, 1};
        float[] times = {1, 10, 50};
        for (int k = 0; k < times.length; k++) {
            BubbleTransform tr = new BubbleTransform();
            assertEquals(4, m.frame(times[k], 0, false, true, 1, tr, p));
            assertEquals(0f, tr.dx, 1e-6);
            assertEquals(0f, tr.dy, 1e-6);
            assertEquals(alpha[k], tr.alpha, 1e-5);
            for (GlyphPose pose : p) {
                assertEquals(0f, pose.dx, 1e-6);
                assertEquals(0f, pose.dy, 1e-6);
            }
            assertEquals(1.7f, p[2].layoutX, 1e-5);
            assertEquals(1.7f, p[3].layoutX, 1e-5);
        }
    }

    @Test
    void reducedMotionShowsFromTheEndOfThinking() {
        // thinking 5 + opening 14 = 19
        LineMotion m = motion("abcd", 8, 1f, BarkEmotions.SLEEPY, 19);
        GlyphPose[] p = poses(4);
        assertEquals(0, m.frame(4.9f, 0, false, true, 1, new BubbleTransform(), p));
        assertEquals(4, m.frame(5f, 0, false, true, 1, new BubbleTransform(), p));
        // with motion on they still wait for the typing
        assertEquals(0, m.frame(5f, 0, false, false, 1, new BubbleTransform(), p));
    }

    @Test
    void reducedMotionShowsTheTextWhenItsTimelineSays() {
        // Built as the client builds a sleepy line's bubble: the chat copy and the voice wait for textStart.
        BubbleTimeline timeline = new BubbleTimeline(100, 5, BarkTiming.openingTicks(BarkEmotions.SLEEPY.arrival()), 8, 40,
                BubbleTimeline.FADE_OUT_TICKS);
        LineMotion m = motion("abcd", 8, 1f, BarkEmotions.SLEEPY, (int) (timeline.typingStart() - timeline.start()));
        float shows = timeline.textStart(true) - timeline.start();
        GlyphPose[] p = poses(4);
        assertEquals(0, m.frame(shows - 0.1f, 0, false, true, 1, new BubbleTransform(), p));
        assertEquals(4, m.frame(shows, 0, false, true, 1, new BubbleTransform(), p));
        float typed = timeline.textStart(false) - timeline.start();
        assertEquals(0, m.frame(typed, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(1, m.frame(typed + 2, 0, false, false, 1, new BubbleTransform(), p));
    }

    @Test
    void stampJoltsTheBubble() {
        LineMotion m = motion("<em>x</em>", 0, 1f, only(BarkEmphasis.stamp()), 0);
        BubbleTransform tr = new BubbleTransform();
        m.frame(6f, 0, false, false, 1, tr, poses(1));
        assertEquals(2f, tr.dy, 1e-5);
    }

    @Test
    void severalRunsJoltByTheLargest() {
        // the last letter types at 10, so by 16 the first run's jolt is long over and only the second is left
        LineMotion m = motion("<em>x</em> y <em>z</em>", 10, 1f, only(BarkEmphasis.stamp()), 0);
        BubbleTransform tr = new BubbleTransform();
        m.frame(16f, 0, false, false, 1, tr, poses(5));
        assertEquals(2f, tr.dy, 1e-5);
    }

    @Test
    void leavingUsesTheEmotion() {
        LineMotion m = motion("ab", 4, 1f, BarkEmotions.HAPPY, 0);
        GlyphPose[] p = poses(2);
        BubbleTransform tr = new BubbleTransform();
        m.frame(100f, 0.2f, false, false, 1, tr, p);
        assertEquals(1.13125f, tr.scaleX, 1e-4);
        BubbleTransform quick = new BubbleTransform();
        m.frame(100f, 0.2f, true, false, 1, quick, p);
        assertEquals(0.8f, quick.alpha, 1e-5);
        assertEquals(1f, quick.scaleX, 1e-5);
    }

    @Test
    void oddRunsAreSafe() {
        for (String markup : new String[] {"<em></em>x", "<em> </em>x", "<em>x</em>", "x<em>y</em>"}) {
            List<Glyph<String>> g = glyphs(markup);
            for (BarkEmotion e : new BarkEmotion[] {BarkEmotions.HAPPY, BarkEmotions.ANGRY, BarkEmotions.SLEEPY}) {
                LineMotion m = LineMotion.of(g, TypingSchedule.of(g, 4, 0.5f), e, 0, BarkTiming.openingTicks(e.arrival()),
                        CustomMoves.NONE);
                GlyphPose[] p = poses(g.size());
                for (float t : new float[] {0, 5, 100}) {
                    m.frame(t, 0, false, false, 3, new BubbleTransform(), p);
                    m.frame(t, 0.5f, false, true, 3, new BubbleTransform(), p);
                }
                for (float s : m.letterStarts()) {
                    assertEquals(true, Float.isFinite(s));
                }
            }
        }
        assertEquals(1, motion("<em> </em>x", 4, 1f, BarkEmotions.HAPPY, 0).letterStarts().length);
    }

    @Test
    void theTypedCountHoldsGlyphsBack() {
        LineMotion m = motion("abcd", 8, 1f, BarkEmotions.NEUTRAL, 5);
        GlyphPose[] p = poses(4);
        assertEquals(4, m.frame(13f, 13f, 4, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(2, m.frame(13f, 13f, 2, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(0, m.frame(13f, 13f, 0, 0, false, false, 1, new BubbleTransform(), p));
        // Under reduced motion the line shows whole, but no further than the count either.
        assertEquals(3, m.frame(13f, 13f, 3, 0, false, true, 1, new BubbleTransform(), p));
    }

    @Test
    void theLinesOwnClockTimesTheGlyphs() {
        // A pause of 10 ticks: 20 ticks after it showed, the line's own clock is at 10.
        LineMotion m = motion("abcd", 8, 1f, BarkEmotions.NEUTRAL, 5);
        GlyphPose[] p = poses(4);
        assertEquals(2, m.frame(20f, 10f, 4, 0, false, false, 1, new BubbleTransform(), p));
        assertEquals(m.frame(10f, 0, false, false, 1, new BubbleTransform(), poses(4)), m.frame(10f, 10f, 4, 0, false, false, 1,
                new BubbleTransform(), p), "with nothing in the way it is the same as the ordinary frame");
    }

    @Test
    void lettersHeldBackAreNotReactedTo() {
        BarkEmotion hops = BarkEmotion.builder(Identifier.fromNamespaceAndPath("test", "hops"))
                .onTyping(BarkTypingReaction.hopEachLetter()).build();
        LineMotion m = motion("abcd", 8, 1f, hops, 0);
        // Letter 3 types at 6 on the schedule: with only two typed, nothing hops then.
        BubbleTransform held = new BubbleTransform();
        m.frame(7f, 7f, 2, 0, false, false, 1, held, poses(4));
        assertEquals(0f, held.dy, 1e-5);
        BubbleTransform typing = new BubbleTransform();
        m.frame(7f, 7f, 4, 0, false, false, 1, typing, poses(4));
        assertTrue(typing.dy < 0, "it hops as the letter types: " + typing.dy);
    }

    // Mods' letter effects. Each test registers its effects under ids of its own, since the registries live as long as the
    // test run, and names them in a hello as a server would.

    @AfterEach
    void forget() {
        ClientHandshake.reset();
        EffectGuard.reset();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("test", path);
    }

    /** Registers an effect on both sides: its common half, then its code on the client. */
    private static BarkEffect register(BarkEffect effect, BarkLetterEffect code) {
        BarkEffects.register(effect);
        BarkClientEffects.registerLetterEffect(effect.id(), code);
        return effect;
    }

    /** Keeps the hello of a server that registered those effects. */
    private static void hello(BarkEffect... effects) {
        Map<String, EffectTiming> named = new HashMap<>();
        Set<String> tags = new HashSet<>(BarkMarkup.TAG_NAMES);
        for (BarkEffect effect : effects) {
            named.put(effect.id().toString(), EffectTiming.of(effect));
            if (effect.kind() == BarkEffect.Kind.TAG) {
                tags.add(effect.id().toString());
            }
        }
        ClientHandshake.received(new ServerHelloPayload(BarksProtocol.CURRENT, "0.16.0", tags, true, Map.of(), Set.of(), named));
    }

    /** Parses a line that may use those tag effects. */
    private static List<Glyph<String>> glyphs(String markup, BarkEffect... tags) {
        Map<String, List<String>> effectTags = new HashMap<>();
        for (BarkEffect tag : tags) {
            effectTags.put(tag.id().toString(), List.copyOf(tag.settings().keySet()));
        }
        return BarkMarkup.parse(List.of(new StyledRun<>(markup, "s")), MarkupContext.<String>plain().withEffectTags(effectTags))
                .glyphs();
    }

    /** Builds a line's motion as the client does, with the custom moves its hello and its code let it draw. */
    private static LineMotion custom(List<Glyph<String>> g, int ticks, BarkEmotion emotion) {
        return LineMotion.of(g, TypingSchedule.of(g, ticks, 1f), emotion, 0, 0,
                CustomMoves.of(emotion, ClientHandshake.effectTimings()));
    }

    private static BarkEmotion with(BarkCustomMove... moves) {
        BarkEmotion.Builder builder = BarkEmotion.builder(id("custom_emotion"));
        for (BarkCustomMove move : moves) {
            builder.custom(move);
        }
        return builder.build();
    }

    private static GlyphPose[] frameAt(LineMotion m, int n, float t, boolean reducedMotion) {
        GlyphPose[] p = poses(n);
        m.frame(t, 0, false, reducedMotion, 1, new BubbleTransform(), p);
        return p;
    }

    private static void assertSamePoses(GlyphPose[] expected, GlyphPose[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i].dx, actual[i].dx, 1e-6, "dx of " + i);
            assertEquals(expected[i].dy, actual[i].dy, 1e-6, "dy of " + i);
            assertEquals(expected[i].scale, actual[i].scale, 1e-6, "scale of " + i);
            assertEquals(expected[i].alpha, actual[i].alpha, 1e-6, "alpha of " + i);
            assertEquals(expected[i].layoutX, actual[i].layoutX, 1e-6, "layoutX of " + i);
            assertEquals(expected[i].layoutY, actual[i].layoutY, 1e-6, "layoutY of " + i);
            assertEquals(expected[i].recolored, actual[i].recolored, "recolored " + i);
            assertEquals(expected[i].glyph, actual[i].glyph, "glyph of " + i);
        }
    }

    private static void assertReset(GlyphPose pose) {
        assertSamePoses(new GlyphPose[] {new GlyphPose()}, new GlyphPose[] {pose});
    }

    @Test
    void aCustomTextMotionMovesEveryTypedLetter() {
        BarkEffect lift = register(BarkEffect.textMotion(id("lm_lift_all")), letter -> letter.offsetY(-2));
        hello(lift);
        // typed at 2, 4, 6 and 8
        GlyphPose[] p = frameAt(custom(glyphs("abcd"), 8, with(BarkCustomMove.of(lift))), 4, 5f, false);
        assertEquals(-2f, p[0].dy, 1e-6);
        assertEquals(-2f, p[1].dy, 1e-6);
        assertReset(p[2]);
        assertReset(p[3]);
    }

    @Test
    void aCustomTextMotionGetsTheLinesInputs() {
        List<float[]> seen = new ArrayList<>();
        BarkEffect lean = register(BarkEffect.textMotion(id("lm_lean")).setting("speed", 1f), letter -> seen.add(new float[] {
            letter.index(), letter.count(), letter.codePoint(), letter.ticks(), letter.sinceTyped(), letter.sinceEmphasisTyped(),
            letter.leaving(), letter.seed(), letter.reducedMotion() ? 1 : 0, letter.settings().get("speed"),
        }));
        hello(lean);
        LineMotion m = custom(glyphs("abc"), 6, with(BarkCustomMove.of(lean).setting("speed", 2f)));
        // typed at 2, 4 and 6
        m.frame(5f, 5f, 3, 0.25f, false, false, 7, new BubbleTransform(), poses(3));
        assertEquals(2, seen.size());
        assertArrayEquals(new float[] {0, 3, 'a', 5, 3, 3, 0.25f, 7, 0, 2}, seen.get(0), 1e-6f);
        assertArrayEquals(new float[] {1, 3, 'b', 5, 1, 1, 0.25f, 7, 0, 2}, seen.get(1), 1e-6f);
    }

    @Test
    void anEmphasisedLetterCountsFromTheEndOfItsRun() {
        List<Float> seen = new ArrayList<>();
        BarkEffect thump = register(BarkEffect.emphasis(id("lm_since_run")), letter -> seen.add(letter.sinceEmphasisTyped()));
        hello(thump);
        // typed at 2, 4 and 6: the run ends at 6
        LineMotion m = custom(glyphs("<em>abc</em>"), 6, with(BarkCustomMove.of(thump)));
        m.frame(5f, 0, false, false, 1, new BubbleTransform(), poses(3));
        assertEquals(List.of(-1f, -1f), seen);
    }

    @Test
    void aTagEffectPosesOnlyItsLetters() {
        BarkEffect lift = register(BarkEffect.tag(id("lm_lift_tag")), letter -> letter.offsetY(-2));
        hello(lift);
        GlyphPose[] p = frameAt(custom(glyphs("a<test:lm_lift_tag>bc</test:lm_lift_tag>d", lift), 8, BarkEmotions.NEUTRAL), 4,
                20f, false);
        assertEquals(0f, p[0].dy, 1e-6);
        assertEquals(-2f, p[1].dy, 1e-6);
        assertEquals(-2f, p[2].dy, 1e-6);
        assertEquals(0f, p[3].dy, 1e-6);
    }

    @Test
    void aTagsArgumentsReachItsCode() {
        List<Float> speeds = new ArrayList<>();
        BarkEffect tStatic = register(BarkEffect.tag(id("t_static")).setting("speed", 1f),
                letter -> speeds.add(letter.settings().get("speed")));
        hello(tStatic);
        LineMotion m = custom(glyphs("<test:t_static:3>a</test:t_static>b<test:t_static>c</test:t_static>", tStatic), 6,
                BarkEmotions.NEUTRAL);
        m.frame(20f, 0, false, false, 1, new BubbleTransform(), poses(3));
        assertEquals(List.of(3f, 1f), speeds);
    }

    @Test
    void tagEffectsRunOutermostFirstAfterTheTextMotion() {
        List<String> calls = new ArrayList<>();
        BarkEffect text = register(BarkEffect.textMotion(id("lm_order_text")), letter -> calls.add("text"));
        BarkEffect outer = register(BarkEffect.tag(id("lm_order_outer")), letter -> calls.add("outer"));
        BarkEffect inner = register(BarkEffect.tag(id("lm_order_inner")), letter -> calls.add("inner"));
        BarkEffect letters = register(BarkEffect.letters(id("lm_order_letters")), letter -> calls.add("letters"));
        hello(text, outer, inner, letters);
        List<Glyph<String>> g = glyphs("<test:lm_order_outer><test:lm_order_inner>x</test:lm_order_inner></test:lm_order_outer>",
                outer, inner);
        custom(g, 2, with(BarkCustomMove.of(text), BarkCustomMove.of(letters))).frame(10f, 0, false, false, 1,
                new BubbleTransform(), poses(1));
        assertEquals(List.of("text", "outer", "inner", "letters"), calls);
    }

    @Test
    void barksOwnTagsStillMoveUnderACustomTextMotion() {
        BarkEffect nothing = register(BarkEffect.textMotion(id("lm_with_wave")), letter -> { });
        hello(nothing);
        BarkEmotion emotion = BarkEmotion.builder(id("lm_with_wave_emotion")).textMotion(BarkTextMotion.shake())
                .custom(BarkCustomMove.of(nothing)).build();
        GlyphPose[] p = frameAt(custom(glyphs("<wave>abc</wave>"), 6, emotion), 3, 10f, false);
        GlyphPose[] waveAlone = frameAt(LineMotion.of(glyphs("<wave>abc</wave>"),
                TypingSchedule.of(glyphs("<wave>abc</wave>"), 6, 1f), BarkEmotions.NEUTRAL, 0, 0, CustomMoves.NONE), 3, 10f, false);
        assertSamePoses(waveAlone, p);
        assertNotEquals(0f, p[1].dy, "the wave moves it");
    }

    @Test
    void aCustomLettersMoveReplacesTheAppearMove() {
        BarkEffect half = register(BarkEffect.letters(id("lm_half")), letter -> letter.alpha(0.5f));
        hello(half);
        BarkEmotion emotion = BarkEmotion.builder(id("lm_half_emotion")).letters(BarkLetters.fade())
                .custom(BarkCustomMove.of(half)).build();
        // typed at 2 and 4: at 3 the first has faded in only part of the way
        GlyphPose[] fading = frameAt(custom(glyphs("ab"), 4, emotion.withFallbacks()), 2, 3f, false);
        assertNotEquals(0.5f, fading[0].alpha, 1e-3);
        assertTrue(fading[0].alpha < 1, "it fades in: " + fading[0].alpha);
        GlyphPose[] p = frameAt(custom(glyphs("ab"), 4, emotion), 2, 3f, false);
        assertEquals(0.5f, p[0].alpha, 1e-6);
    }

    @Test
    void aCustomEmphasisPosesEmphasisedLettersAndJoltsTheBubble() {
        BarkEffect thump = register(BarkEffect.emphasis(id("lm_thump")), letter -> {
            letter.scale(2f);
            letter.jolt(3f);
        });
        hello(thump);
        LineMotion m = custom(glyphs("a<em>b</em>"), 4, with(BarkCustomMove.of(thump)));
        GlyphPose[] p = poses(2);
        BubbleTransform tr = new BubbleTransform();
        m.frame(10f, 0, false, false, 1, tr, p);
        assertEquals(1f, p[0].scale, 1e-6);
        assertEquals(2f, p[1].scale, 1e-6);
        assertEquals(1f, p[1].layoutX, 1e-6, "the fallback swell doesn't run");
        assertEquals(3f, tr.dy, 1e-5);
    }

    @Test
    void theLargestJoltOfAnyLetterEffectDropsTheBubble() {
        BarkEffect thump = register(BarkEffect.emphasis(id("lm_jolt_small")), letter -> letter.jolt(1f));
        int[] calls = {0};
        BarkEffect bump = register(BarkEffect.tag(id("lm_jolt_big")), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                calls[0]++;
                letter.jolt(4f);
            }

            @Override
            public boolean handlesReducedMotion() {
                return true;
            }
        });
        hello(thump, bump);
        LineMotion m = custom(glyphs("<em>a</em><test:lm_jolt_big>b</test:lm_jolt_big>", bump), 4, with(BarkCustomMove.of(thump)));
        BubbleTransform tr = new BubbleTransform();
        m.frame(10f, 0, false, false, 1, tr, poses(2));
        assertEquals(4f, tr.dy, 1e-5);
        int before = calls[0];
        BubbleTransform reduced = new BubbleTransform();
        m.frame(10f, 0, false, true, 1, reduced, poses(2));
        assertTrue(calls[0] > before, "the tag handles reduced motion, so it is called and jolts");
        assertEquals(0f, reduced.dy, 1e-6, "under reduced motion the bubble doesn't move");
    }

    @Test
    void colourAndGlyphReachThePose() {
        BarkEffect swap = register(BarkEffect.tag(id("lm_swap")), letter -> {
            letter.color(0xFF123456);
            letter.glyph('Z');
        });
        hello(swap);
        GlyphPose[] p = frameAt(custom(glyphs("<test:lm_swap>a</test:lm_swap>b", swap), 2, BarkEmotions.NEUTRAL), 2, 10f, false);
        assertTrue(p[0].recolored);
        assertEquals(0x123456, p[0].rgb, "the alpha byte is ignored");
        assertEquals('Z', p[0].glyph);
        assertFalse(p[1].recolored);
        assertEquals(-1, p[1].glyph);
        p[0].reset();
        assertReset(p[0]);
        assertEquals(0, p[0].rgb);
    }

    @Test
    void withoutClientCodeTheFallbackDraws() {
        BarkEffect jitter = BarkEffects.register(BarkEffect.textMotion(id("lm_no_code")));
        hello(jitter);
        BarkEmotion emotion = BarkEmotion.builder(id("lm_no_code_emotion")).textMotion(BarkTextMotion.shake())
                .custom(BarkCustomMove.of(jitter)).build();
        GlyphPose[] fallback = frameAt(custom(glyphs("abcd"), 8, emotion.withFallbacks()), 4, 10f, false);
        assertNotEquals(0f, fallback[0].dx, "the fallback shakes");
        assertSamePoses(fallback, frameAt(custom(glyphs("abcd"), 8, emotion), 4, 10f, false));
    }

    @Test
    void whenTheServerDoesNotNameItTheFallbackDraws() {
        int[] calls = {0};
        BarkEffect jitter = register(BarkEffect.textMotion(id("lm_unnamed")), letter -> calls[0]++);
        hello();
        BarkEmotion emotion = BarkEmotion.builder(id("lm_unnamed_emotion")).textMotion(BarkTextMotion.shake())
                .custom(BarkCustomMove.of(jitter)).build();
        GlyphPose[] fallback = frameAt(custom(glyphs("abcd"), 8, emotion.withFallbacks()), 4, 10f, false);
        assertSamePoses(fallback, frameAt(custom(glyphs("abcd"), 8, emotion), 4, 10f, false));
        assertEquals(0, calls[0]);
    }

    @Test
    void aThrowingEffectFallsBackFromTheNextFrame() {
        int[] calls = {0};
        BarkEffect broken = register(BarkEffect.textMotion(id("lm_throws")), letter -> {
            calls[0]++;
            throw new IllegalStateException("a test effect that always throws");
        });
        hello(broken);
        BarkEmotion emotion = BarkEmotion.builder(id("lm_throws_emotion")).textMotion(BarkTextMotion.shake())
                .custom(BarkCustomMove.of(broken)).build();
        LineMotion m = custom(glyphs("abcd"), 8, emotion);
        frameAt(m, 4, 10f, false);
        assertEquals(1, calls[0], "switched off at its first throw");
        assertFalse(EffectGuard.on(broken.id()));
        GlyphPose[] next = frameAt(m, 4, 10f, false);
        assertEquals(1, calls[0]);
        assertSamePoses(frameAt(custom(glyphs("abcd"), 8, emotion.withFallbacks()), 4, 10f, false), next);
    }

    @Test
    void anEffectThrowingAnErrorIsSwitchedOff() {
        int[] calls = {0};
        BarkEffect broken = register(BarkEffect.textMotion(id("lm_errors")), letter -> {
            calls[0]++;
            throw new Error("TODO"); // as Kotlin's TODO() throws, an Error that is neither a linkage nor an assertion error
        });
        hello(broken);
        BarkEmotion emotion = BarkEmotion.builder(id("lm_errors_emotion")).textMotion(BarkTextMotion.shake())
                .custom(BarkCustomMove.of(broken)).build();
        LineMotion m = custom(glyphs("abcd"), 8, emotion);
        assertDoesNotThrow(() -> frameAt(m, 4, 10f, false));
        assertEquals(1, calls[0], "switched off at its first throw");
        assertFalse(EffectGuard.on(broken.id()));
    }

    @Test
    void aThrowingTagFallsBackToNothing() {
        BarkEffect broken = register(BarkEffect.tag(id("lm_tag_throws")), letter -> {
            letter.offsetY(-2);
            throw new IllegalStateException("a test effect that always throws");
        });
        hello(broken);
        LineMotion m = custom(glyphs("<test:lm_tag_throws>ab</test:lm_tag_throws>", broken), 4, BarkEmotions.NEUTRAL);
        frameAt(m, 2, 10f, false);
        assertFalse(EffectGuard.on(broken.id()));
        GlyphPose[] next = frameAt(m, 2, 10f, false);
        assertReset(next[0]);
        assertReset(next[1]);
    }

    @Test
    void aNonFiniteValueSwitchesTheEffectOff() {
        BarkEffect garbage = register(BarkEffect.textMotion(id("lm_nan")), letter -> letter.offsetX(Float.NaN));
        hello(garbage);
        LineMotion m = custom(glyphs("ab"), 4, with(BarkCustomMove.of(garbage)));
        GlyphPose[] p = frameAt(m, 2, 10f, false);
        assertFalse(EffectGuard.on(garbage.id()));
        for (GlyphPose pose : p) {
            assertEquals(0f, pose.dx, 1e-6, "never drawn as garbage");
        }
    }

    @Test
    void aSetterRefusesWhatItCantDraw() {
        List<String> refused = new ArrayList<>();
        BarkEffect strict = register(BarkEffect.tag(id("lm_refusals")), letter -> {
            tryTo(refused, "scale", () -> letter.scale(-1f));
            tryTo(refused, "roomX", () -> letter.roomX(-0.5f));
            tryTo(refused, "roomY", () -> letter.roomY(Float.POSITIVE_INFINITY));
            tryTo(refused, "glyph", () -> letter.glyph(-5));
            tryTo(refused, "jolt", () -> letter.jolt(Float.NaN));
            letter.alpha(4f);
        });
        hello(strict);
        GlyphPose[] p = frameAt(custom(glyphs("<test:lm_refusals>a</test:lm_refusals>", strict), 2, BarkEmotions.NEUTRAL), 1,
                10f, false);
        assertEquals(List.of("scale", "roomX", "roomY", "glyph", "jolt"), refused);
        assertEquals(1f, p[0].alpha, 1e-6, "alpha is clamped");
        assertTrue(EffectGuard.on(strict.id()), "it caught each refusal itself");
    }

    @Test
    void aHugeRoomIsHeld() {
        BarkEffect wide = register(BarkEffect.tag(id("lm_huge_room")), letter -> {
            letter.roomX(1e30f);
            letter.roomY(1e30f);
        });
        hello(wide);
        GlyphPose[] p = frameAt(custom(glyphs("<test:lm_huge_room>a</test:lm_huge_room>", wide), 2, BarkEmotions.NEUTRAL), 1,
                10f, false);
        assertEquals(4f, p[0].layoutX, 1e-6, "a mod's bug can't make the box as wide as it likes");
        assertEquals(4f, p[0].layoutY, 1e-6);
        assertTrue(EffectGuard.on(wide.id()), "a huge room is held, not refused");
    }

    private static void tryTo(List<String> refused, String what, Runnable set) {
        try {
            set.run();
        } catch (IllegalArgumentException e) {
            refused.add(what);
        }
    }

    @Test
    void reducedMotionUsesTheFallbackUnlessTheEffectHandlesIt() {
        BarkEffect plain = register(BarkEffect.textMotion(id("lm_reduced_plain")), letter -> letter.offsetY(-2));
        BarkEffect tag = register(BarkEffect.tag(id("lm_reduced_tag")), letter -> letter.offsetY(-2));
        BarkEffect handles = BarkEffects.register(BarkEffect.textMotion(id("lm_reduced_handles")));
        BarkClientEffects.registerLetterEffect(handles.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(letter.reducedMotion() ? -1 : -2);
            }

            @Override
            public boolean handlesReducedMotion() {
                return true;
            }
        });
        hello(plain, tag, handles);
        List<Glyph<String>> g = glyphs("a<test:lm_reduced_tag>b</test:lm_reduced_tag>", tag);
        GlyphPose[] fallback = frameAt(custom(g, 4, with(BarkCustomMove.of(plain))), 2, 1f, true);
        assertReset(fallback[0]);
        assertReset(fallback[1]);
        GlyphPose[] handled = frameAt(custom(g, 4, with(BarkCustomMove.of(handles))), 2, 1f, true);
        assertEquals(-1f, handled[0].dy, 1e-6);
        assertEquals(-1f, handled[1].dy, 1e-6, "the tag that doesn't handle it adds nothing");
        assertEquals(-2f, frameAt(custom(g, 4, with(BarkCustomMove.of(handles))), 2, 10f, false)[0].dy, 1e-6);
    }

    @Test
    void aTagWhoseReducedMotionAnswerThrowsIsAskedOnce() {
        int[] asked = {0};
        BarkEffect broken = BarkEffects.register(BarkEffect.tag(id("lm_reduced_throws")));
        BarkClientEffects.registerLetterEffect(broken.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(-2);
            }

            @Override
            public boolean handlesReducedMotion() {
                asked[0]++;
                throw new IllegalStateException("a test effect that always throws");
            }
        });
        hello(broken);
        LineMotion m = custom(glyphs("<test:lm_reduced_throws>abc</test:lm_reduced_throws>", broken), 6, BarkEmotions.NEUTRAL);
        frameAt(m, 3, 10f, true);
        assertEquals(1, asked[0], "switched off at its first throw, so the other letters don't ask it");
        assertFalse(EffectGuard.on(broken.id()));
        GlyphPose[] next = frameAt(m, 3, 10f, true);
        assertEquals(1, asked[0], "a switched-off effect is never asked again");
        for (GlyphPose pose : next) {
            assertReset(pose);
        }
    }

    @Test
    void customLetterEffectsAllocateNothingPerFrame() {
        BarkEffect text = register(BarkEffect.textMotion(id("lm_alloc_text")).setting("height", 2f),
                letter -> letter.offsetY(letter.offsetY() - letter.settings().get("height") * (float) Math.sin(letter.ticks()
                        + letter.index())));
        BarkEffect tag = register(BarkEffect.tag(id("lm_alloc_tag")).setting("speed", 1f), letter -> {
            letter.color(0x00FF00 + letter.index());
            letter.scale(1 + 0.1f * letter.settings().get("speed"));
        });
        BarkEffect letters = register(BarkEffect.letters(id("lm_alloc_letters")),
                letter -> letter.alpha(letter.sinceTyped() / 4));
        hello(text, tag, letters);
        List<Glyph<String>> g = glyphs("<wave>abcde</wave> <test:lm_alloc_tag:2>fghij klmno</test:lm_alloc_tag> pqrst uvwxyz",
                tag);
        assertEquals(30, g.size());
        LineMotion m = custom(g, 60, with(BarkCustomMove.of(text), BarkCustomMove.of(letters)));
        GlyphPose[] p = poses(g.size());
        BubbleTransform tr = new BubbleTransform();
        for (int k = 0; k < 200; k++) {
            m.frame(k * 0.4f, 0, false, false, 1, tr, p);
        }
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        for (int k = 0; k < 1000; k++) {
            m.frame((k % 200) * 0.4f, 0, false, false, 1, tr, p);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;
        assertTrue(p[29].alpha > 0 && p[10].recolored, "the effects ran");
        assertTrue(allocated < 16_384, "1000 frames allocated " + allocated + " bytes");
    }

    // Their extras, which the renderer asks for just before it draws each letter.

    /** Draws nothing: what an effect's extras are handed here. */
    private static final BarkExtras NO_EXTRAS = new BarkExtras() {
        @Override
        public void glyph(int codePoint, float x, float y, int argb) {}

        @Override
        public void fill(float x0, float y0, float x1, float y1, int argb) {}
    };

    /** Registers an effect that poses nothing and notes its name each time it is asked for its extras. */
    private static BarkEffect drawsExtras(BarkEffect effect, List<String> calls) {
        BarkEffects.register(effect);
        BarkClientEffects.registerLetterEffect(effect.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {}

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                calls.add(effect.id().getPath() + " " + letter.index());
            }
        });
        return effect;
    }

    @Test
    void eachEffectThatPosedALetterDrawsItsExtrasInTheSameOrder() {
        List<String> calls = new ArrayList<>();
        BarkEffect emphasis = drawsExtras(BarkEffect.emphasis(id("lx_emphasis")), calls);
        BarkEffect text = drawsExtras(BarkEffect.textMotion(id("lx_text")), calls);
        BarkEffect outer = drawsExtras(BarkEffect.tag(id("lx_outer")), calls);
        BarkEffect inner = drawsExtras(BarkEffect.tag(id("lx_inner")), calls);
        BarkEffect letters = drawsExtras(BarkEffect.letters(id("lx_letters")), calls);
        hello(emphasis, text, outer, inner, letters);
        LineMotion m = custom(glyphs("<em><test:lx_outer><test:lx_inner>a</test:lx_inner></test:lx_outer></em>b", outer, inner),
                4, with(BarkCustomMove.of(emphasis), BarkCustomMove.of(text), BarkCustomMove.of(letters)));
        GlyphPose[] p = poses(2);
        m.frame(10f, 0, false, false, 1, new BubbleTransform(), p);
        assertTrue(calls.isEmpty(), "posing draws no extras");
        m.extras(0, p[0], NO_EXTRAS);
        assertEquals(List.of("lx_emphasis 0", "lx_text 0", "lx_outer 0", "lx_inner 0", "lx_letters 0"), calls);
        calls.clear();
        m.extras(1, p[1], NO_EXTRAS);
        assertEquals(List.of("lx_text 1", "lx_letters 1"), calls);
    }

    @Test
    void extrasSeeTheLetterTheySitAround() {
        List<String> seen = new ArrayList<>();
        List<Float> shifts = new ArrayList<>();
        BarkEffect glow = BarkEffects.register(BarkEffect.tag(id("lx_glow")).setting("size", 1f));
        BarkClientEffects.registerLetterEffect(glow.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(-3);
            }

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                seen.add(letter.index() + " " + (char) letter.codePoint() + " " + letter.sinceTyped() + " "
                        + letter.settings().get("size"));
                shifts.add(letter.offsetY());
                extras.fill(0, 0, letter.settings().get("size"), 1, 0xFFFFFFFF);
            }
        });
        hello(glow);
        // typed at 2 and 4
        LineMotion m = custom(glyphs("a<test:lx_glow:2>b</test:lx_glow>", glow), 4, BarkEmotions.NEUTRAL);
        GlyphPose[] p = poses(2);
        m.frame(5f, 0, false, false, 1, new BubbleTransform(), p);
        List<Float> sizes = new ArrayList<>();
        BarkExtras sizing = new BarkExtras() {
            @Override
            public void glyph(int codePoint, float x, float y, int argb) {}

            @Override
            public void fill(float x0, float y0, float x1, float y1, int argb) {
                sizes.add(x1);
            }
        };
        m.extras(0, p[0], sizing);
        m.extras(1, p[1], sizing);
        assertEquals(List.of("1 b 1.0 2.0"), seen, "only the letter the tag is on");
        assertEquals(List.of(p[1].dy), shifts, "its pose as every effect left it");
        assertEquals(List.of(2f), sizes);
    }

    @Test
    void anEffectWhoseExtrasThrowIsSwitchedOff() {
        BarkEffect broken = BarkEffects.register(BarkEffect.tag(id("lx_throws")));
        BarkClientEffects.registerLetterEffect(broken.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(-2);
            }

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                throw new IllegalStateException("a test effect whose extras always throw");
            }
        });
        hello(broken);
        LineMotion m = custom(glyphs("<test:lx_throws>ab</test:lx_throws>", broken), 4, BarkEmotions.NEUTRAL);
        GlyphPose[] p = poses(2);
        m.frame(10f, 0, false, false, 1, new BubbleTransform(), p);
        assertEquals(-2f, p[1].dy, 1e-6);
        m.extras(0, p[0], NO_EXTRAS);
        assertFalse(EffectGuard.on(broken.id()));
        m.frame(10f, 0, false, false, 1, new BubbleTransform(), p);
        assertReset(p[0]);
        assertReset(p[1]);
    }

    @Test
    void extrasFollowWhatRanThisFrame() {
        List<String> calls = new ArrayList<>();
        BarkEffect tag = drawsExtras(BarkEffect.tag(id("lx_reduced_tag")), calls);
        BarkEffect text = drawsExtras(BarkEffect.textMotion(id("lx_reduced_text")), calls);
        hello(tag, text);
        LineMotion m = custom(glyphs("<test:lx_reduced_tag>ab</test:lx_reduced_tag>", tag), 4, with(BarkCustomMove.of(text)));
        GlyphPose[] p = poses(2);
        m.extras(0, p[0], NO_EXTRAS);
        assertTrue(calls.isEmpty(), "a line never framed, as a reply's isn't, draws none");
        m.frame(10f, 0, false, true, 1, new BubbleTransform(), p);
        m.extras(0, p[0], NO_EXTRAS);
        assertTrue(calls.isEmpty(), "under reduced motion, effects that don't handle it draw none");
        m.frame(10f, 0, false, false, 1, new BubbleTransform(), p);
        m.extras(0, p[0], NO_EXTRAS);
        assertEquals(List.of("lx_reduced_text 0", "lx_reduced_tag 0"), calls);
    }

    @Test
    void whichLettersAnEffectMayPose() {
        BarkEffect tag = register(BarkEffect.tag(id("lx_which_tag")), letter -> { });
        BarkEffect thump = register(BarkEffect.emphasis(id("lx_which_thump")), letter -> { });
        BarkEffect text = register(BarkEffect.textMotion(id("lx_which_text")), letter -> { });
        BarkEffect letters = register(BarkEffect.letters(id("lx_which_letters")), letter -> { });
        hello(tag, thump, text, letters);
        List<Glyph<String>> g = glyphs("a<em>b</em><test:lx_which_tag>c</test:lx_which_tag>", tag);
        LineMotion plain = custom(g, 6, BarkEmotions.NEUTRAL);
        assertTrue(plain.hasLetterEffects());
        assertEquals(List.of(false, false, true), List.of(plain.hasLetterEffects(0), plain.hasLetterEffects(1),
                plain.hasLetterEffects(2)));
        LineMotion emphasis = custom(g, 6, with(BarkCustomMove.of(thump)));
        assertEquals(List.of(false, true, true), List.of(emphasis.hasLetterEffects(0), emphasis.hasLetterEffects(1),
                emphasis.hasLetterEffects(2)));
        for (LineMotion every : List.of(custom(g, 6, with(BarkCustomMove.of(text))), custom(g, 6, with(BarkCustomMove.of(letters))))) {
            assertEquals(List.of(true, true, true), List.of(every.hasLetterEffects(0), every.hasLetterEffects(1),
                    every.hasLetterEffects(2)));
        }
        LineMotion none = custom(glyphs("a<em>b</em><wave>c</wave>"), 6, BarkEmotions.NEUTRAL);
        assertFalse(none.hasLetterEffects());
        assertFalse(none.hasLetterEffects(1) || none.hasLetterEffects(2), "Barks's own moves are no mod's effects");
    }

    @Test
    void extrasAllocateNothingPerFrame() {
        int[] drawn = {0};
        BarkExtras counting = new BarkExtras() {
            @Override
            public void glyph(int codePoint, float x, float y, int argb) {
                drawn[0]++;
            }

            @Override
            public void fill(float x0, float y0, float x1, float y1, int argb) {
                drawn[0]++;
            }
        };
        BarkEffect tag = BarkEffects.register(BarkEffect.tag(id("lx_alloc_tag")).setting("size", 2f));
        BarkClientEffects.registerLetterEffect(tag.id(), new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(-1);
            }

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                extras.glyph(letter.codePoint(), -1, letter.offsetY(), 0x80FFFFFF);
                extras.fill(0, 0, letter.settings().get("size"), 1, 0x40FFFFFF);
            }
        });
        BarkEffect letters = drawsExtras(BarkEffect.letters(id("lx_alloc_letters")), new ArrayList<>());
        hello(tag, letters);
        List<Glyph<String>> g = glyphs("abcde <test:lx_alloc_tag:3>fghij klmno pqrst</test:lx_alloc_tag> uvwxyz", tag);
        LineMotion m = custom(g, 60, BarkEmotions.NEUTRAL);
        GlyphPose[] p = poses(g.size());
        BubbleTransform tr = new BubbleTransform();
        Runnable frame = () -> {
            m.frame(70f, 0, false, false, 1, tr, p);
            for (int i = 0; i < p.length; i++) {
                m.extras(i, p[i], counting);
            }
        };
        for (int k = 0; k < 200; k++) {
            frame.run();
        }
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        for (int k = 0; k < 1000; k++) {
            frame.run();
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;
        assertEquals(1200 * 17 * 2, drawn[0], "17 tagged glyphs, two extras each");
        assertTrue(allocated < 16_384, "1000 frames allocated " + allocated + " bytes");
    }

    // Mods' bubble effects: a custom arrival, leaving, bubble motion and typing reaction.

    /** Registers a bubble effect on both sides: its common half, then its code on the client. */
    private static BarkEffect registerBubble(BarkEffect effect, BarkBubbleEffect code) {
        BarkEffects.register(effect);
        BarkClientEffects.registerBubbleEffect(effect.id(), code);
        return effect;
    }

    private static BubbleTransform transformAt(LineMotion m, int n, float t, float leave, boolean reducedMotion) {
        BubbleTransform tr = new BubbleTransform();
        m.frame(t, leave, false, reducedMotion, 1, tr, poses(n));
        return tr;
    }

    private static void assertSameTransform(BubbleTransform expected, BubbleTransform actual) {
        assertEquals(expected.alpha, actual.alpha, 1e-6, "alpha");
        assertEquals(expected.scaleX, actual.scaleX, 1e-6, "scaleX");
        assertEquals(expected.scaleY, actual.scaleY, 1e-6, "scaleY");
        assertEquals(expected.dx, actual.dx, 1e-6, "dx");
        assertEquals(expected.dy, actual.dy, 1e-6, "dy");
        assertEquals(expected.widthOpen, actual.widthOpen, 1e-6, "widthOpen");
        assertEquals(expected.heightOpen, actual.heightOpen, 1e-6, "heightOpen");
        assertEquals(expected.tailReveal, actual.tailReveal, 1e-6, "tailReveal");
        assertEquals(expected.bodyHidden, actual.bodyHidden, "bodyHidden");
    }

    @Test
    void aCustomArrivalPosesTheBubbleUntilItsTicksEnd() {
        List<float[]> seen = new ArrayList<>();
        BarkEffect open = registerBubble(BarkEffect.arrival(id("lb_open")).ticks(10).setting("glow", 1f), bubble -> {
            seen.add(new float[] {bubble.ticks(), bubble.progress(), bubble.leaving(), bubble.seed(),
                bubble.reducedMotion() ? 1 : 0, bubble.settings().get(BarkEffect.TICKS), bubble.settings().get("glow")});
            bubble.alpha(bubble.progress());
        });
        hello(open);
        LineMotion m = custom(glyphs("ab"), 4, with(BarkCustomMove.of(open).setting("glow", 2f)));
        BubbleTransform tr = new BubbleTransform();
        m.frame(5f, 0, false, false, 7, tr, poses(2));
        assertEquals(0.5f, tr.alpha, 1e-6);
        assertEquals(1, seen.size());
        assertArrayEquals(new float[] {5, 0.5f, 0, 7, 0, 10, 2}, seen.get(0), 1e-6f);
        BubbleTransform arrived = transformAt(m, 2, 10f, 0, false);
        assertEquals(1, seen.size(), "no call once its ticks end");
        assertSameTransform(new BubbleTransform(), arrived);
    }

    @Test
    void aCustomArrivalCanReshapeTheBox() {
        BarkEffect puff = registerBubble(BarkEffect.arrival(id("lb_reshape")), bubble -> {
            bubble.openWidth(0.5f);
            bubble.openHeight(0.25f);
            bubble.bodyHidden(true);
            bubble.tailReveal(0.3f);
            bubble.scaleX(2f);
            bubble.scaleY(0.5f);
            bubble.offsetX(1f);
            bubble.offsetY(-3f);
        });
        hello(puff);
        BubbleTransform tr = transformAt(custom(glyphs("ab"), 4, with(BarkCustomMove.of(puff))), 2, 1f, 0, false);
        assertEquals(0.5f, tr.widthOpen, 1e-6);
        assertEquals(0.25f, tr.heightOpen, 1e-6);
        assertTrue(tr.bodyHidden);
        assertEquals(0.3f, tr.tailReveal, 1e-6);
        assertEquals(2f, tr.scaleX, 1e-6);
        assertEquals(0.5f, tr.scaleY, 1e-6);
        assertEquals(1f, tr.dx, 1e-6);
        assertEquals(-3f, tr.dy, 1e-6);
    }

    @Test
    void aCustomArrivalMayOvershootTheOpenBoxAsBarkssDoes() {
        BarkEffect over = registerBubble(BarkEffect.arrival(id("lb_overshoot")), bubble -> {
            bubble.openWidth(1.3f);
            bubble.openHeight(1.3f);
        });
        BarkEffect far = registerBubble(BarkEffect.arrival(id("lb_overshoot_far")), bubble -> {
            bubble.openWidth(5f);
            bubble.openHeight(5f);
        });
        hello(over, far);
        BubbleTransform overshot = transformAt(custom(glyphs("ab"), 4, with(BarkCustomMove.of(over))), 2, 1f, 0, false);
        assertEquals(1.3f, overshot.widthOpen, 1e-6);
        assertEquals(1.3f, overshot.heightOpen, 1e-6);
        BubbleTransform clamped = transformAt(custom(glyphs("ab"), 4, with(BarkCustomMove.of(far))), 2, 1f, 0, false);
        assertEquals(2f, clamped.widthOpen, 1e-6, "clamped to twice open");
        assertEquals(2f, clamped.heightOpen, 1e-6, "clamped to twice open");
        assertTrue(EffectGuard.on(far.id()), "clamping refuses nothing");
    }

    @Test
    void aCustomLeavingRunsAsTheBubbleGoes() {
        List<float[]> seen = new ArrayList<>();
        BarkEffect drift = registerBubble(BarkEffect.leaving(id("lb_drift")), bubble -> {
            seen.add(new float[] {bubble.progress(), bubble.leaving(), bubble.ticks()});
            bubble.offsetY(bubble.offsetY() - 10 * bubble.progress());
        });
        hello(drift);
        BarkEmotion emotion = BarkEmotion.builder(id("lb_drift_emotion")).leave(BarkLeaving.shrink())
                .custom(BarkCustomMove.of(drift)).build();
        LineMotion m = custom(glyphs("ab"), 4, emotion);
        transformAt(m, 2, 50f, 0, false);
        assertTrue(seen.isEmpty(), "not called before the bubble leaves");
        BubbleTransform tr = transformAt(m, 2, 50f, 0.4f, false);
        assertArrayEquals(new float[] {0.4f, 0.4f, 50}, seen.get(0), 1e-6f);
        assertEquals(-4f, tr.dy, 1e-5);
        assertEquals(1f, tr.scaleX, 1e-6, "the fallback shrink doesn't run");
        assertEquals(1f, tr.alpha, 1e-6);
    }

    @Test
    void aQuickLeaveFadesWithoutTheCustomLeaving() {
        int[] calls = {0};
        BarkEffect drift = registerBubble(BarkEffect.leaving(id("lb_quick")), bubble -> {
            calls[0]++;
            bubble.offsetY(-5);
        });
        hello(drift);
        LineMotion m = custom(glyphs("ab"), 4, with(BarkCustomMove.of(drift)));
        BubbleTransform quick = new BubbleTransform();
        m.frame(50f, 0.2f, true, false, 1, quick, poses(2));
        assertEquals(0.8f, quick.alpha, 1e-5);
        assertEquals(0f, quick.dy, 1e-6);
        BubbleTransform reduced = transformAt(m, 2, 50f, 0.2f, true);
        assertEquals(0.8f, reduced.alpha, 1e-5, "under reduced motion it fades too, as it doesn't handle that");
        assertEquals(0f, reduced.dy, 1e-6);
        assertEquals(0, calls[0]);
    }

    @Test
    void aCustomBubbleMotionAndTypingReactionReplaceTheirFallbacks() {
        List<float[]> seen = new ArrayList<>();
        BarkEffect sway = registerBubble(BarkEffect.bubbleMotion(id("lb_sway")), bubble -> {
            seen.add(new float[] {bubble.ticks(), bubble.progress()});
            bubble.offsetX(bubble.offsetX() + 3);
        });
        BarkEffect count = registerBubble(BarkEffect.typingReaction(id("lb_count")), bubble -> seen.add(new float[] {
            bubble.ticks(), bubble.progress(), bubble.words(), bubble.wordStart(0), bubble.letters(),
            bubble.letterStart(bubble.letters() - 1)}));
        hello(sway, count);
        BarkEmotion emotion = BarkEmotion.builder(id("lb_replace_emotion")).bubbleMotion(BarkBubbleMotion.bob())
                .onTyping(BarkTypingReaction.hopEachLetter()).custom(BarkCustomMove.of(sway)).custom(BarkCustomMove.of(count))
                .build();
        // words start at 2 and 8; letters at 2, 4, 8, 10, 12, 14 and 16
        BubbleTransform fallback = transformAt(custom(glyphs("hi there"), 16, emotion.withFallbacks()), 8, 9f, 0, false);
        assertTrue(Math.abs(fallback.dy) > 1e-3, "the bob and the hop move the fallback: " + fallback.dy);
        LineMotion m = custom(glyphs("hi there"), 16, emotion);
        BubbleTransform tr = transformAt(m, 8, 9f, 0, false);
        assertEquals(3f, tr.dx, 1e-6);
        assertEquals(0f, tr.dy, 1e-6, "neither the bob nor the hop runs");
        assertArrayEquals(new float[] {9, 0}, seen.get(0), 1e-6f);
        assertArrayEquals(new float[] {9, 0, 2, 2, 3, 8}, seen.get(1), 1e-5f);
        // Held back at three glyphs on a clock paused at 9, the reaction sees the line's clock and what has typed.
        m.frame(20f, 9f, 3, 0, false, false, 1, new BubbleTransform(), poses(8));
        assertArrayEquals(new float[] {20, 0}, seen.get(2), 1e-6f);
        assertArrayEquals(new float[] {9, 0, 1, 2, 2, 4}, seen.get(3), 1e-5f);
    }

    @Test
    void withoutClientCodeTheBubbleFallbackDraws() {
        BarkEffect noCode = BarkEffects.register(BarkEffect.bubbleMotion(id("lb_no_code")));
        BarkEffect noCodeArrival = BarkEffects.register(BarkEffect.arrival(id("lb_no_code_arrival")).ticks(20));
        hello(noCode, noCodeArrival);
        BarkEmotion emotion = BarkEmotion.builder(id("lb_no_code_emotion")).bubbleMotion(BarkBubbleMotion.shake())
                .arrive(BarkArrival.pop()).custom(BarkCustomMove.of(noCode)).custom(BarkCustomMove.of(noCodeArrival)).build();
        for (float t : new float[] {2f, 30f}) {
            BubbleTransform fallback = transformAt(custom(glyphs("ab"), 4, emotion.withFallbacks()), 2, t, 0, false);
            assertSameTransform(fallback, transformAt(custom(glyphs("ab"), 4, emotion), 2, t, 0, false));
        }
        assertNotEquals(0f, transformAt(custom(glyphs("ab"), 4, emotion), 2, 30f, 0, false).dx, "the fallback shakes");
    }

    @Test
    void theArrivalLastsTheCustomTicksOnlyWhenItRuns() {
        BarkEffect open = registerBubble(BarkEffect.arrival(id("lb_lasts")).ticks(10), bubble -> { });
        BarkEffect noCode = BarkEffects.register(BarkEffect.arrival(id("lb_lasts_no_code")).ticks(10));
        BarkEffect handles = BarkEffects.register(BarkEffect.arrival(id("lb_lasts_handles")).ticks(10));
        BarkClientEffects.registerBubbleEffect(handles.id(), new BarkBubbleEffect() {
            @Override
            public void pose(BarkBubble bubble) {}

            @Override
            public boolean handlesReducedMotion() {
                return true;
            }
        });
        hello(open, noCode, handles);
        BarkArrival fallback = BarkArrival.pop().ticks(6);
        LineMotion runs = custom(glyphs("ab"), 4, BarkEmotion.builder(id("lb_lasts_runs")).arrive(fallback)
                .custom(BarkCustomMove.of(open)).build());
        LineMotion falls = custom(glyphs("ab"), 4, BarkEmotion.builder(id("lb_lasts_falls")).arrive(fallback)
                .custom(BarkCustomMove.of(noCode)).build());
        assertEquals(10, runs.arrivalTicks(false));
        assertEquals(6, falls.arrivalTicks(false), "the fallback's, without code");
        assertEquals(3, runs.arrivalTicks(true), "the reduced fade, as it doesn't handle reduced motion");
        assertEquals(3, falls.arrivalTicks(true));
        assertEquals(10, custom(glyphs("ab"), 4, with(BarkCustomMove.of(handles))).arrivalTicks(true));
        assertEquals(8, custom(glyphs("ab"), 4, with(BarkCustomMove.of(open).setting(BarkEffect.TICKS, 7.6f)))
                .arrivalTicks(false), "a move's own ticks, rounded as the server times them");
        LineMotion plain = motion("ab", 4, 1f, BarkEmotions.HAPPY, 0);
        assertEquals(BarkEmotions.HAPPY.arrival().ticks(), plain.arrivalTicks(false));
        assertEquals(BubbleTimeline.FADE_IN_TICKS, plain.arrivalTicks(true));
    }

    @Test
    void aThrowingArrivalFallsBack() {
        int[] calls = {0};
        BarkEffect broken = registerBubble(BarkEffect.arrival(id("lb_throws")).ticks(10), bubble -> {
            calls[0]++;
            throw new IllegalStateException("a test effect that always throws");
        });
        hello(broken);
        BarkEmotion emotion = BarkEmotion.builder(id("lb_throws_emotion")).arrive(BarkArrival.pop())
                .custom(BarkCustomMove.of(broken)).build();
        LineMotion m = custom(glyphs("ab"), 4, emotion);
        transformAt(m, 2, 2f, 0, false);
        assertEquals(1, calls[0], "switched off at its first throw");
        assertFalse(EffectGuard.on(broken.id()));
        BubbleTransform next = transformAt(m, 2, 2f, 0, false);
        assertEquals(1, calls[0]);
        assertSameTransform(transformAt(custom(glyphs("ab"), 4, emotion.withFallbacks()), 2, 2f, 0, false), next);
        assertNotEquals(1f, next.scaleX, "the fallback pop scales it");
        assertEquals(BarkArrival.pop().ticks(), m.arrivalTicks(false), "it lasts as long as the fallback now");
    }

    @Test
    void reducedMotionSkipsACustomBubbleMotionUnlessItHandlesIt() {
        BarkEffect plain = registerBubble(BarkEffect.bubbleMotion(id("lb_reduced_plain")), bubble -> bubble.offsetY(-2));
        BarkEffect handles = BarkEffects.register(BarkEffect.typingReaction(id("lb_reduced_handles")));
        BarkClientEffects.registerBubbleEffect(handles.id(), new BarkBubbleEffect() {
            @Override
            public void pose(BarkBubble bubble) {
                bubble.offsetX(bubble.reducedMotion() ? -1 : -2);
            }

            @Override
            public boolean handlesReducedMotion() {
                return true;
            }
        });
        hello(plain, handles);
        LineMotion m = custom(glyphs("ab"), 4, with(BarkCustomMove.of(plain), BarkCustomMove.of(handles)));
        BubbleTransform reduced = transformAt(m, 2, 50f, 0, true);
        assertEquals(0f, reduced.dy, 1e-6, "the motion that doesn't handle it is skipped");
        assertEquals(-1f, reduced.dx, 1e-6, "the reaction that handles it runs");
        BubbleTransform moving = transformAt(m, 2, 50f, 0, false);
        assertEquals(-2f, moving.dy, 1e-6);
        assertEquals(-2f, moving.dx, 1e-6);
    }

    @Test
    void aBubbleEffectWhoseReducedMotionAnswerThrowsIsAskedOnce() {
        int[] asked = {0};
        BarkEffect broken = BarkEffects.register(BarkEffect.bubbleMotion(id("lb_reduced_throws")));
        BarkClientEffects.registerBubbleEffect(broken.id(), new BarkBubbleEffect() {
            @Override
            public void pose(BarkBubble bubble) {
                bubble.offsetY(-2);
            }

            @Override
            public boolean handlesReducedMotion() {
                asked[0]++;
                throw new IllegalStateException("a test effect that always throws");
            }
        });
        hello(broken);
        LineMotion m = custom(glyphs("ab"), 4, with(BarkCustomMove.of(broken)));
        assertEquals(0f, transformAt(m, 2, 50f, 0, true).dy, 1e-6);
        assertEquals(1, asked[0]);
        assertFalse(EffectGuard.on(broken.id()));
        transformAt(m, 2, 50f, 0, true);
        m.arrivalTicks(true);
        assertEquals(1, asked[0], "a switched-off effect is never asked again");
        assertEquals(0f, transformAt(m, 2, 50f, 0, false).dy, 1e-6, "nor called with motion on");
    }

    @Test
    void aBubbleSetterRefusesWhatItCantDraw() {
        List<String> refused = new ArrayList<>();
        BarkEffect strict = registerBubble(BarkEffect.bubbleMotion(id("lb_refusals")), bubble -> {
            tryTo(refused, "scaleX", () -> bubble.scaleX(-1f));
            tryTo(refused, "scaleY", () -> bubble.scaleY(Float.NaN));
            tryTo(refused, "offsetX", () -> bubble.offsetX(Float.POSITIVE_INFINITY));
            tryTo(refused, "offsetY", () -> bubble.offsetY(Float.NaN));
            tryTo(refused, "alpha", () -> bubble.alpha(Float.NaN));
            tryTo(refused, "openWidth", () -> bubble.openWidth(Float.NEGATIVE_INFINITY));
            tryTo(refused, "openHeight", () -> bubble.openHeight(Float.NaN));
            tryTo(refused, "tailReveal", () -> bubble.tailReveal(Float.NaN));
            for (int bad : new int[] {-1, bubble.words()}) {
                try {
                    bubble.wordStart(bad);
                } catch (IndexOutOfBoundsException e) {
                    refused.add("wordStart " + bad);
                }
            }
            try {
                bubble.letterStart(bubble.letters());
            } catch (IndexOutOfBoundsException e) {
                refused.add("letterStart");
            }
            bubble.alpha(4f);
            bubble.openWidth(-1f);
            bubble.openHeight(5f);
            bubble.tailReveal(-0.5f);
        });
        hello(strict);
        BubbleTransform tr = transformAt(custom(glyphs("ab cd"), 10, with(BarkCustomMove.of(strict))), 5, 5f, 0, false);
        assertEquals(List.of("scaleX", "scaleY", "offsetX", "offsetY", "alpha", "openWidth", "openHeight", "tailReveal",
                "wordStart -1", "wordStart 1", "letterStart"), refused);
        assertEquals(1f, tr.alpha, 1e-6, "clamped");
        assertEquals(0f, tr.widthOpen, 1e-6, "clamped");
        assertEquals(2f, tr.heightOpen, 1e-6, "clamped");
        assertEquals(0f, tr.tailReveal, 1e-6, "clamped");
        assertEquals(1f, tr.scaleX, 1e-6, "a refused value is never drawn");
        assertTrue(EffectGuard.on(strict.id()), "it caught each refusal itself");
    }

    @Test
    void customBubbleEffectsAllocateNothingPerFrame() {
        int[] calls = {0};
        BarkEffect arrival = registerBubble(BarkEffect.arrival(id("lb_alloc_arrival")).ticks(40), bubble -> {
            calls[0]++;
            bubble.alpha(bubble.alpha() * bubble.progress());
            bubble.openWidth(bubble.progress());
        });
        BarkEffect motion = registerBubble(BarkEffect.bubbleMotion(id("lb_alloc_motion")).setting("height", 2f), bubble -> {
            calls[0]++;
            bubble.offsetY(bubble.offsetY() + bubble.settings().get("height") * (float) Math.sin(bubble.ticks() + bubble.seed()));
        });
        BarkEffect reaction = registerBubble(BarkEffect.typingReaction(id("lb_alloc_reaction")), bubble -> {
            calls[0]++;
            float kick = 0;
            for (int i = 0; i < bubble.letters(); i++) {
                kick = Math.max(kick, 1 - Math.min(1, (bubble.ticks() - bubble.letterStart(i)) / 3));
            }
            for (int i = 0; i < bubble.words(); i++) {
                kick = Math.max(kick, 1 - Math.min(1, (bubble.ticks() - bubble.wordStart(i)) / 4));
            }
            bubble.scaleY(bubble.scaleY() * (1 + 0.1f * kick));
        });
        BarkEffect leaving = registerBubble(BarkEffect.leaving(id("lb_alloc_leaving")), bubble -> {
            calls[0]++;
            bubble.bodyHidden(bubble.progress() > 0.5f);
            bubble.tailReveal(1 - bubble.leaving());
        });
        hello(arrival, motion, reaction, leaving);
        List<Glyph<String>> g = glyphs("abcde fghij klmno pqrst uvwxyz");
        assertEquals(30, g.size());
        LineMotion m = custom(g, 60, with(BarkCustomMove.of(arrival), BarkCustomMove.of(motion), BarkCustomMove.of(reaction),
                BarkCustomMove.of(leaving)));
        GlyphPose[] p = poses(g.size());
        BubbleTransform tr = new BubbleTransform();
        int[] frames = {0};
        int[] arrivalTicks = {0};
        Runnable frame = () -> {
            int k = frames[0]++;
            float leave = k % 3 == 0 ? (k % 10) / 10f : 0;
            m.frame((k % 200) * 0.4f, leave, false, false, 1, tr, p);
            // the renderer asks for the arrival's length each frame, too
            arrivalTicks[0] = m.arrivalTicks(false) + m.arrivalTicks(true);
        };
        for (int k = 0; k < 200; k++) {
            frame.run();
        }
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        calls[0] = 0;
        for (int k = 0; k < 1000; k++) {
            frame.run();
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;
        // the motion and the reaction every frame, the arrival in half of them, and the leaving in 300
        assertEquals(1000 + 1000 + 500 + 300, calls[0], "the effects ran");
        assertEquals(40 + 3, arrivalTicks[0]);
        assertTrue(allocated < 16_384, "1000 frames allocated " + allocated + " bytes");
    }
}
