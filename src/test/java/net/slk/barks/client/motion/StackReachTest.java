package net.slk.barks.client.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.client.effect.CustomEdge;
import net.slk.barks.client.effect.Settings;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.Test;

class StackReachTest {
    private static final BubbleStyle STYLE = Styles.of(BubbleStyleKind.DEFAULT);

    private static BarkEmotion edged(BarkEdge edge) {
        return BarkEmotion.builder(Identifier.fromNamespaceAndPath("test", "e")).edge(edge).build();
    }

    @Test
    void neutralReachesNothing() {
        assertEquals(0f, StackReach.of(BarkEmotions.NEUTRAL, STYLE, false, 20), 1e-6);
    }

    @Test
    void happyReachesItsPuffsBobAndHop() {
        assertEquals(5f, StackReach.of(BarkEmotions.HAPPY, STYLE, false, 20), 1e-6);
    }

    @Test
    void reducedMotionKeepsOnlyTheEdge() {
        assertEquals(3f, StackReach.of(BarkEmotions.HAPPY, STYLE, true, 20), 1e-6);
    }

    @Test
    void breatheScalesWithTheBox() {
        assertEquals(0.4f, StackReach.of(BarkEmotions.SLEEPY, STYLE, false, 20), 1e-6);
    }

    @Test
    void edgesReachNoFurtherThanTheyAreDrawn() {
        assertEquals(16f, StackReach.of(edged(BarkEdge.puffy().size(100)), STYLE, false, 20), 1e-6);
        assertEquals(16f, StackReach.of(edged(BarkEdge.spiky().size(17)), STYLE, false, 20), 1e-6);
        assertEquals(16f, StackReach.of(edged(BarkEdge.wobbly().amount(100)), STYLE, false, 20), 1e-6);
        assertEquals(18f, StackReach.of(edged(BarkEdge.droopy().sag(100)), STYLE, false, 20), 1e-6);
        assertEquals(16f, StackReach.of(edged(BarkEdge.puffy().size(16)), STYLE, false, 20), 1e-6);
    }

    @Test
    void everyStyleDrawsTheEdge() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            assertEquals(3f, StackReach.of(BarkEmotions.HAPPY, style, true, 20), 1e-6, kind.toString());
            // happy's puffs, bob and hop
            assertEquals(5f, StackReach.of(BarkEmotions.HAPPY, style, false, 20), 1e-6, kind.toString());
            // a droop reaches its sag and two pixels more
            assertEquals(5f, StackReach.of(edged(BarkEdge.droopy()), style, false, 20), 1e-6, kind.toString());
        }
    }

    @Test
    void aCustomEdgeCountsItsReach() {
        BarkEffect effect = BarkEffect.edge(Identifier.fromNamespaceAndPath("test", "crackle"));
        CustomEdge custom = new CustomEdge(effect.id(), outline -> outline.fill(-7, 3),
                Settings.of(Map.of(), effect, EffectTiming.of(effect)), 7, false, true);
        // in place of its fallback droop's sag and two pixels more
        assertEquals(7f, StackReach.of(edged(BarkEdge.droopy()), STYLE, true, 20, custom), 1e-6);
        assertEquals(5f, StackReach.of(edged(BarkEdge.droopy()), STYLE, true, 20, null), 1e-6);
        // with motion, happy's bob and hop on top of it, in place of its puffs
        assertEquals(9f, StackReach.of(BarkEmotions.HAPPY, STYLE, false, 20, custom), 1e-6);
        assertEquals(StackReach.of(BarkEmotions.HAPPY, STYLE, false, 20),
                StackReach.of(BarkEmotions.HAPPY, STYLE, false, 20, null), 1e-6);
        // a custom edge of no reach reaches nothing, even with a fallback that would
        CustomEdge flat = new CustomEdge(effect.id(), outline -> { }, custom.settings(), 0, false, true);
        assertEquals(0f, StackReach.of(edged(BarkEdge.spiky().size(9)), STYLE, true, 20, flat), 1e-6);
    }

    @Test
    void gapAddsBothReaches() {
        assertEquals(5, StackReach.gap(2, 1.5f, 1.5f));
        assertEquals(2, StackReach.gap(2, 0, 0));
    }
}
