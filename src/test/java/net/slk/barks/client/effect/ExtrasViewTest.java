package net.slk.barks.client.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkExtras;
import net.slk.barks.api.client.BarkLetter;
import net.slk.barks.api.client.BarkLetterEffect;
import net.slk.barks.client.ClientHandshake;
import net.slk.barks.client.TypingSchedule;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ExtrasViewTest {
    /** Every character is this wide, as a font would measure it. */
    private static final int WIDTH = 5;
    /** A glyph's height, as the renderer gives it: the font's line height less a pixel. */
    private static final int HEIGHT = 8;

    /** Extra text a surface was asked to draw, behind the letters. */
    private record Text(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {}

    /** A rectangle a surface was asked to fill. */
    private record Fill(float x0, float y0, float x1, float y1, int argb) {}

    /** A surface that keeps what it was asked to draw. */
    private static final class Recording implements BubbleRenderer.Surface {
        final List<Text> texts = new ArrayList<>();
        final List<Fill> fills = new ArrayList<>();

        @Override
        public void text(float x, float y, float scaleX, float scaleY, FormattedCharSequence text, int argb, boolean shadow) {
            throw new AssertionError("a glyph extra is drawn as extra text, behind the letters, not as a letter");
        }

        @Override
        public void extraText(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {
            texts.add(new Text(x, y, text, argb, shadow));
        }

        @Override
        public void fill(float x0, float y0, float x1, float y1, int argb) {
            fills.add(new Fill(x0, y0, x1, y1, argb));
        }

        @Override
        public void picture(int glyph, float x, float y, float side, int argb) {
            throw new AssertionError("extras draw no pictures");
        }
    }

    private static ExtrasView view() {
        return new ExtrasView(text -> WIDTH, HEIGHT);
    }

    /** The one code point a text holds, as a font would read it. */
    private static int codePoint(FormattedCharSequence text) {
        int[] seen = {-1, 0};
        text.accept((index, style, codePoint) -> {
            seen[0] = codePoint;
            seen[1]++;
            return true;
        });
        assertEquals(1, seen[1], "one code point");
        return seen[0];
    }

    @Test
    void extrasDrawAtTheLetterWithItsFade() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        Style bold = Style.EMPTY.withBold(true);
        extras.frame(surface, 1f, 1f, true);
        extras.letter(10, 4, 0.5f, bold);
        extras.glyph('x', 1, -1, 0x80FFFFFF);
        extras.fill(0, 0, 2, 1, 0xFF000000);
        assertEquals(1, surface.texts.size());
        Text glyph = surface.texts.getFirst();
        assertEquals(11f, glyph.x());
        assertEquals(3f, glyph.y());
        assertEquals(0x40FFFFFF, glyph.argb());
        assertTrue(glyph.shadow(), "with the bubble's text shadow");
        assertEquals('x', codePoint(glyph.text()));
        glyph.text().accept((index, style, codePoint) -> {
            assertSame(bold, style, "in the letter's style");
            return true;
        });
        // 255 at half is 127.5, which SubmitPainter.fade, through ARGB.multiplyAlpha, floors to 127: as the letter fades
        assertEquals(List.of(new Fill(10, 4, 12, 5, 0x7F000000)), surface.fills);
    }

    @Test
    void aReplayDrawsTheFramesExtrasAgainAsDrawn() {
        Recording own = new Recording();
        ExtrasView extras = view();
        extras.frame(own, 0.5f, 1f, true);
        extras.clip(0, 0, 20, 10);
        extras.letter(2, 1, 1f, Style.EMPTY);
        extras.glyph('a', 0, 0, 0xFFFFFFFF);
        extras.glyph('b', 30, 0, 0xFFFFFFFF); // past the clip: not drawn, so not drawn again
        extras.fill(0, 0, 3, 2, 0xFF00FF00);
        extras.glyph('c', 5, 0, 0xFFFF0000);
        Recording again = new Recording();
        extras.replay(again, 0.5f);
        assertEquals(own.texts, again.texts, "at the frame's opacity, the same glyphs, places, colours and shadow, in order");
        assertEquals(own.fills, again.fills);
        assertEquals(2, again.texts.size());
        for (int i = 0; i < 2; i++) {
            assertSame(own.texts.get(i).text(), again.texts.get(i).text(), "the very text the own pass submitted, unchanged");
        }
        assertEquals('a', codePoint(again.texts.get(0).text()));
        assertEquals('c', codePoint(again.texts.get(1).text()));

        // A new frame starts over: nothing to draw again until its extras are drawn.
        extras.frame(own, 1f, 1f, false);
        Recording next = new Recording();
        extras.replay(next, 1f);
        assertTrue(next.texts.isEmpty() && next.fills.isEmpty());
    }

    @Test
    void aReplayFadesTheExtrasAtItsOwnOpacityAndOcclusion() {
        Recording own = new Recording();
        ExtrasView extras = view();
        extras.frame(own, 1f, 0.25f, false); // faded behind a nearer speaker
        extras.letter(0, 0, 1f, Style.EMPTY);
        extras.glyph('a', 0, 0, 0xFFFFFFFF);
        extras.letter(0, 0, 0.5f, Style.EMPTY);
        extras.fill(0, 0, 1, 1, 0xFF000000);
        Recording faint = new Recording();
        extras.replay(faint, 0.4f);
        // The glyph: 255 at 0.4 is 102, at a quarter 25.5, rounded to 26. The fill, its letter at half: 255 at 0.2 is 51,
        // at a quarter 12.75, which the overlap fade keeps at 26, the least the text shader draws.
        assertEquals(26, faint.texts.getFirst().argb() >>> 24);
        assertEquals(26, faint.fills.getFirst().argb() >>> 24);
        assertEquals(0xFFFFFF, faint.texts.getFirst().argb() & 0xFFFFFF, "in the effect's colour");
    }

    @Test
    void aReplayKeepsEveryExtraOfABusyFrame() {
        Recording own = new Recording();
        ExtrasView extras = view();
        extras.frame(own, 1f, 1f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        for (int i = 0; i < 40; i++) {
            extras.glyph('a' + i % 26, i, 0, 0xFFFFFFFF);
            extras.fill(i, 0, i + 1, 1, 0xFF000000);
        }
        Recording again = new Recording();
        extras.replay(again, 1f);
        assertEquals(own.texts, again.texts);
        assertEquals(own.fills, again.fills);
        assertEquals(40, again.texts.size());
    }

    @Test
    void theBubblesFadeAndOcclusionApplyToo() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 0.5f, 0.5f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        extras.fill(0, 0, 1, 1, 0xFF00FF00);
        // as the letter is: 255 * 0.5 floors to 127, then faded by the occlusion to 64
        assertEquals(List.of(new Fill(0, 0, 1, 1, 0x4000FF00)), surface.fills);
    }

    @Test
    void anExtraTooFaintToShowIsLeftOut() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 1f, 1f, false);
        extras.letter(0, 0, 0.001f, Style.EMPTY);
        extras.glyph('x', 0, 0, 0xFFFFFFFF);
        extras.fill(0, 0, 1, 1, 0x00FFFFFF);
        assertTrue(surface.texts.isEmpty() && surface.fills.isEmpty());
    }

    @Test
    void anEmptyFillDrawsNothing() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 1f, 1f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        extras.fill(2, 0, 2, 4, 0xFFFFFFFF);
        extras.fill(0, 3, 4, 1, 0xFFFFFFFF);
        assertTrue(surface.fills.isEmpty());
    }

    @Test
    void extrasOutsideAPartlyOpenBoxAreLeftOut() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 1f, 1f, false);
        extras.clip(0, 0, 20, 10);
        extras.letter(10, 1, 1f, Style.EMPTY);
        extras.glyph('a', 0, 0, 0xFFFFFFFF); // 10..15 x 1..9: inside
        extras.glyph('b', 6, 0, 0xFFFFFFFF); // 16..21: past the right edge
        extras.glyph('c', 0, 2, 0xFFFFFFFF); // 3..11: past the bottom
        extras.fill(-10, -1, 10, 9, 0xFFFFFFFF); // 0..20 x 0..10: inside
        extras.fill(-11, 0, 0, 1, 0xFFFFFFFF); // from -1: past the left edge
        assertEquals(List.of((int) 'a'), surface.texts.stream().map(t -> codePoint(t.text())).toList());
        assertEquals(List.of(new Fill(0, 0, 20, 10, 0xFFFFFFFF)), surface.fills);

        extras.frame(surface, 1f, 1f, false);
        extras.letter(10, 1, 1f, Style.EMPTY);
        extras.glyph('b', 6, 0, 0xFFFFFFFF);
        assertEquals(2, surface.texts.size(), "a new frame starts with the box open");
    }

    @Test
    void thePoolIsReusedEachFrame() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        for (int frame = 0; frame < 2; frame++) {
            extras.frame(surface, 1f, 1f, false);
            extras.letter(0, 0, 1f, Style.EMPTY);
            for (int k = 0; k < 3; k++) {
                extras.glyph('a' + k + frame, k, 0, 0xFFFFFFFF);
            }
        }
        List<Text> texts = surface.texts;
        assertEquals(6, texts.size());
        for (int k = 0; k < 3; k++) {
            assertSame(texts.get(k).text(), texts.get(k + 3).text(), "the same holder for extra " + k);
            assertEquals('a' + k + 1, codePoint(texts.get(k + 3).text()));
        }
        // within a frame each extra has its own, as the game reads them only when it draws the frame
        assertNotSame(texts.get(0).text(), texts.get(1).text());
        assertNotSame(texts.get(1).text(), texts.get(2).text());
        assertNotSame(texts.get(0).text(), texts.get(2).text());
    }

    @Test
    void thePoolGrowsAsNeeded() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 1f, 1f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        for (int k = 0; k < 40; k++) {
            extras.glyph('a', k, 0, 0xFFFFFFFF);
        }
        assertEquals(40, surface.texts.stream().map(Text::text).distinct().count());
    }

    @Test
    void extrasRefuseWhatTheyCantDraw() {
        Recording surface = new Recording();
        ExtrasView extras = view();
        extras.frame(surface, 1f, 1f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        assertThrows(IllegalArgumentException.class, () -> extras.glyph(-1, 0, 0, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> extras.glyph(Character.MAX_CODE_POINT + 1, 0, 0, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> extras.glyph('x', Float.NaN, 0, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> extras.glyph('x', 0, Float.POSITIVE_INFINITY, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> extras.fill(Float.NaN, 0, 1, 1, 0xFFFFFFFF));
        assertThrows(IllegalArgumentException.class, () -> extras.fill(0, 0, 1, Float.NEGATIVE_INFINITY, 0xFFFFFFFF));
        assertTrue(surface.texts.isEmpty() && surface.fills.isEmpty());
    }

    @Test
    void extrasAllocateNothingPerFrame() {
        int[] drawn = {0};
        BubbleRenderer.Surface counting = new BubbleRenderer.Surface() {
            @Override
            public void text(float x, float y, float scaleX, float scaleY, FormattedCharSequence text, int argb,
                    boolean shadow) {
                throw new AssertionError("a glyph extra is drawn as extra text");
            }

            @Override
            public void extraText(float x, float y, FormattedCharSequence text, int argb, boolean shadow) {
                drawn[0]++;
            }

            @Override
            public void fill(float x0, float y0, float x1, float y1, int argb) {
                drawn[0]++;
            }

            @Override
            public void picture(int glyph, float x, float y, float side, int argb) {}
        };
        ExtrasView extras = view();
        Runnable frame = () -> {
            extras.frame(counting, 0.8f, 1f, false);
            for (int i = 0; i < 30; i++) {
                extras.letter(i * 6, 2, 0.5f, Style.EMPTY);
                extras.glyph('a' + i, -1, 1, 0x80FFFFFF);
                extras.glyph('a' + i, 1, -1, 0x80FFFFFF);
                extras.fill(0, 0, 5, 8, 0x40FFEE00);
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
        assertEquals(1200 * 90, drawn[0]);
        assertTrue(allocated < 16_384, "1000 frames allocated " + allocated + " bytes");
    }

    // A letter's pose while its extras are drawn, through a line's motion, as the renderer calls it.

    @AfterEach
    void forget() {
        ClientHandshake.reset();
        EffectGuard.reset();
    }

    @Test
    void aPoseChangeWhileDrawingExtrasThrows() {
        List<String> refused = new ArrayList<>();
        Identifier id = Identifier.fromNamespaceAndPath("test", "ev_strict");
        BarkEffect strict = BarkEffects.register(BarkEffect.tag(id));
        BarkClientEffects.registerLetterEffect(id, new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                letter.offsetY(-2);
            }

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                tryTo(refused, "offsetX", () -> letter.offsetX(1));
                tryTo(refused, "offsetY", () -> letter.offsetY(1));
                tryTo(refused, "scale", () -> letter.scale(2));
                tryTo(refused, "alpha", () -> letter.alpha(0.5f));
                tryTo(refused, "roomX", () -> letter.roomX(2));
                tryTo(refused, "roomY", () -> letter.roomY(2));
                tryTo(refused, "color", () -> letter.color(0xFF0000));
                tryTo(refused, "glyph", () -> letter.glyph('z'));
                tryTo(refused, "jolt", () -> letter.jolt(3));
                assertEquals(-2f, letter.offsetY(), "its pose may still be read");
            }
        });
        hello(strict);
        List<Glyph<String>> g = BarkMarkup.parse(List.of(new StyledRun<>("<test:ev_strict>a</test:ev_strict>", "s")),
                MarkupContext.<String>plain().withEffectTags(Map.of(id.toString(), List.of()))).glyphs();
        LineMotion motion = LineMotion.of(g, TypingSchedule.of(g, 2, 1f), BarkEmotions.NEUTRAL, 0, 0,
                CustomMoves.of(BarkEmotions.NEUTRAL, ClientHandshake.effectTimings()));
        GlyphPose[] poses = {new GlyphPose()};
        motion.frame(10f, 0, false, false, 1, new BubbleTransform(), poses);
        ExtrasView extras = view();
        extras.frame(new Recording(), 1f, 1f, false);
        extras.letter(0, 0, 1f, Style.EMPTY);
        motion.extras(0, poses[0], extras);
        assertEquals(List.of("offsetX", "offsetY", "scale", "alpha", "roomX", "roomY", "color", "glyph", "jolt"), refused);
        GlyphPose unchanged = poses[0];
        assertEquals(0f, unchanged.dx);
        assertEquals(-2f, unchanged.dy);
        assertEquals(1f, unchanged.scale);
        assertEquals(1f, unchanged.alpha);
        assertEquals(1f, unchanged.layoutX);
        assertEquals(1f, unchanged.layoutY);
        assertFalse(unchanged.recolored);
        assertEquals(-1, unchanged.glyph);
        assertTrue(EffectGuard.on(id), "it caught each refusal itself");

        // and the next frame poses it again
        motion.frame(11f, 0, false, false, 1, new BubbleTransform(), poses);
        assertEquals(-2f, poses[0].dy);
    }

    private static void tryTo(List<String> refused, String what, Runnable set) {
        try {
            set.run();
        } catch (IllegalStateException e) {
            refused.add(what);
        }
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
}
