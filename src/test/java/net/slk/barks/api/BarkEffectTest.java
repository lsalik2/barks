package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BarkEffectTest {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("effecttest", "x");

    @Test
    void eachFactoryMakesItsKind() {
        assertEquals(BarkEffect.Kind.TAG, BarkEffect.tag(ID).kind());
        assertEquals(BarkEffect.Kind.TEXT_MOTION, BarkEffect.textMotion(ID).kind());
        assertEquals(BarkEffect.Kind.LETTERS, BarkEffect.letters(ID).kind());
        assertEquals(BarkEffect.Kind.EMPHASIS, BarkEffect.emphasis(ID).kind());
        assertEquals(BarkEffect.Kind.BUBBLE_MOTION, BarkEffect.bubbleMotion(ID).kind());
        assertEquals(BarkEffect.Kind.TYPING_REACTION, BarkEffect.typingReaction(ID).kind());
        assertEquals(BarkEffect.Kind.EDGE, BarkEffect.edge(ID).kind());
        assertEquals(BarkEffect.Kind.ARRIVAL, BarkEffect.arrival(ID).kind());
        assertEquals(BarkEffect.Kind.LEAVING, BarkEffect.leaving(ID).kind());
        assertEquals(ID, BarkEffect.edge(ID).id());
        assertEquals(9, BarkEffect.Kind.values().length);
    }

    @Test
    void defaults() {
        assertEquals(8, BarkEffect.arrival(ID).ticks());
        assertEquals(10, BarkEffect.leaving(ID).ticks());
        assertEquals(0, BarkEffect.textMotion(ID).ticks());
        assertEquals(1f, BarkEffect.emphasis(ID).typingSpeed());
        assertFalse(BarkEffect.arrival(ID).opensBeforeTyping());
        assertTrue(BarkEffect.tag(ID).settings().isEmpty());
    }

    @Test
    void timingIsKept() {
        BarkEffect arrival = BarkEffect.arrival(ID).ticks(12).opensBeforeTyping(true);
        assertEquals(12, arrival.ticks());
        assertTrue(arrival.opensBeforeTyping());
        assertEquals(20, BarkEffect.leaving(ID).ticks(20).ticks());
        assertEquals(0.5f, BarkEffect.emphasis(ID).typingSpeed(0.5f).typingSpeed());
        assertEquals(8, BarkEffect.arrival(ID).ticks(), "a copy-setter leaves the original as it was");
    }

    @Test
    void settingsKeepTheirOrder() {
        BarkEffect effect = BarkEffect.tag(ID).setting("b", 1).setting("a", 2);
        assertEquals(List.of("b", "a"), List.copyOf(effect.settings().keySet()));
        assertEquals(Map.of("a", 2f, "b", 1f), effect.settings());
        assertThrows(UnsupportedOperationException.class, () -> effect.settings().put("c", 3f));
    }

    @Test
    void badSettingsAreRefused() {
        BarkEffect effect = BarkEffect.textMotion(ID);
        for (String bad : new String[] {"Speed", "1x", "", "a".repeat(33), "kind", "fallback", "ticks", "typing_speed",
                "a-b", "a b"}) {
            assertThrows(IllegalArgumentException.class, () -> effect.setting(bad, 1), bad);
        }
        assertEquals(1, effect.setting("a".repeat(32), 1).settings().size(), "32 characters is the most");
        assertThrows(IllegalArgumentException.class, () -> effect.setting("speed", 1).setting("speed", 2));
        BarkEffect full = effect;
        for (int i = 0; i < BarkEffect.MAX_SETTINGS; i++) {
            full = full.setting("s" + i, i);
        }
        BarkEffect sixteen = full;
        assertThrows(IllegalArgumentException.class, () -> sixteen.setting("one_more", 1));
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> effect.setting("speed", bad));
        }
        assertThrows(NullPointerException.class, () -> effect.setting(null, 1));
    }

    @Test
    void aSettingTheKindLacksIsRefused() {
        assertThrows(IllegalStateException.class, () -> BarkEffect.tag(ID).ticks(3));
        assertThrows(IllegalStateException.class, () -> BarkEffect.textMotion(ID).opensBeforeTyping(true));
        assertThrows(IllegalStateException.class, () -> BarkEffect.arrival(ID).typingSpeed(2));
        assertThrows(IllegalStateException.class, () -> BarkEffect.leaving(ID).opensBeforeTyping(true));
        assertThrows(IllegalArgumentException.class, () -> BarkEffect.arrival(ID).ticks(0));
        assertThrows(IllegalArgumentException.class, () -> BarkEffect.emphasis(ID).typingSpeed(0));
        assertThrows(IllegalArgumentException.class, () -> BarkEffect.emphasis(ID).typingSpeed(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> BarkEffect.emphasis(ID).typingSpeed(Float.POSITIVE_INFINITY));
    }

    @Test
    void nullIdsAreRefused() {
        assertThrows(NullPointerException.class, () -> BarkEffect.tag(null));
        assertThrows(NullPointerException.class, () -> BarkEffect.arrival(null));
    }

    @Test
    void equalByValue() {
        BarkEffect a = BarkEffect.arrival(ID).ticks(12).opensBeforeTyping(true).setting("speed", 2);
        BarkEffect b = BarkEffect.arrival(ID).ticks(12).opensBeforeTyping(true).setting("speed", 2);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, BarkEffect.arrival(ID).ticks(12).opensBeforeTyping(true).setting("speed", 3));
        assertNotEquals(a, BarkEffect.arrival(ID).ticks(11).opensBeforeTyping(true).setting("speed", 2));
        assertNotEquals(a, BarkEffect.arrival(ID).ticks(12).setting("speed", 2));
        assertNotEquals(a, BarkEffect.arrival(Identifier.fromNamespaceAndPath("effecttest", "y")).ticks(12)
                .opensBeforeTyping(true).setting("speed", 2));
        assertNotEquals(BarkEffect.tag(ID), BarkEffect.textMotion(ID));
        assertNotEquals(BarkEffect.emphasis(ID), BarkEffect.emphasis(ID).typingSpeed(0.5f));
        assertNotEquals(BarkEffect.tag(ID).setting("a", 1).setting("b", 2), BarkEffect.tag(ID).setting("b", 2).setting("a", 1),
                "the order of the settings is the order a tag's arguments fill them");
    }

    @Test
    void toStringNamesKindAndSettings() {
        assertEquals("BarkEffect[tag effecttest:x, speed=2.0, size=0.5]",
                BarkEffect.tag(ID).setting("speed", 2).setting("size", 0.5f).toString());
        assertEquals("BarkEffect[arrival effecttest:x, ticks=12, opensBeforeTyping=true]",
                BarkEffect.arrival(ID).ticks(12).opensBeforeTyping(true).toString());
        assertEquals("BarkEffect[leaving effecttest:x, ticks=10]", BarkEffect.leaving(ID).toString());
        assertEquals("BarkEffect[emphasis effecttest:x, typingSpeed=0.5, width=1.0]",
                BarkEffect.emphasis(ID).typingSpeed(0.5f).setting("width", 1).toString());
        assertEquals("BarkEffect[text_motion effecttest:x]", BarkEffect.textMotion(ID).toString());
    }
}
