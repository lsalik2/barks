package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class BarkCustomMoveTest {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("movetest", "sway");

    @Test
    void ofAnEffectTakesItsKindAndId() {
        BarkCustomMove move = BarkCustomMove.of(BarkEffect.bubbleMotion(ID).setting("speed", 2));
        assertEquals(BarkEffect.Kind.BUBBLE_MOTION, move.kind());
        assertEquals(ID, move.id());
        assertTrue(move.settings().isEmpty(), "the effect's defaults stay with the effect");
        assertEquals(BarkCustomMove.of(BarkEffect.Kind.BUBBLE_MOTION, ID), move);
    }

    @Test
    void aTagIsNotAMove() {
        assertThrows(IllegalArgumentException.class, () -> BarkCustomMove.of(BarkEffect.tag(ID)));
        assertThrows(IllegalArgumentException.class, () -> BarkCustomMove.of(BarkEffect.Kind.TAG, ID));
        assertThrows(NullPointerException.class, () -> BarkCustomMove.of(null));
        assertThrows(NullPointerException.class, () -> BarkCustomMove.of(null, ID));
        assertThrows(NullPointerException.class, () -> BarkCustomMove.of(BarkEffect.Kind.EDGE, null));
    }

    @Test
    void settingsSortByName() {
        BarkCustomMove move = BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, ID).setting("b", 1).setting("a", 2);
        assertEquals(List.of("a", "b"), List.copyOf(move.settings().keySet()));
        assertEquals(Map.of("a", 2f, "b", 1f), move.settings());
        assertThrows(UnsupportedOperationException.class, () -> move.settings().put("c", 3f));
        assertEquals(Map.of("a", 5f, "b", 1f), move.setting("a", 5).settings(), "setting a name again changes its value");
    }

    @Test
    void badSettingsAreRefused() {
        BarkCustomMove move = BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, ID);
        for (String bad : new String[] {"Speed", "1x", "", "a".repeat(33), "kind", "fallback", "a-b"}) {
            assertThrows(IllegalArgumentException.class, () -> move.setting(bad, 1), bad);
        }
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> move.setting("speed", bad));
        }
        assertThrows(NullPointerException.class, () -> move.setting(null, 1));
    }

    @Test
    void aMoveHoldsOneMoreThanAnEffectDeclares() {
        BarkCustomMove move = BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting(BarkEffect.TICKS, 12);
        for (int i = 0; i < BarkEffect.MAX_SETTINGS; i++) {
            move = move.setting("s" + i, i);
        }
        assertEquals(BarkEffect.MAX_SETTINGS + 1, move.settings().size());
        BarkCustomMove full = move;
        assertThrows(IllegalArgumentException.class, () -> full.setting("one_more", 1));
        assertEquals(3f, full.setting("s0", 3).settings().get("s0"), "a full move still changes a value it holds");
    }

    @Test
    void builtInsOnlyOnTheirKinds() {
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, ID).setting(BarkEffect.TICKS, 12));
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, ID).setting(BarkEffect.TICKS, 12));
        assertEquals(Map.of("ticks", 12f), BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting("ticks", 12).settings());
        assertEquals(Map.of("ticks", 12f), BarkCustomMove.of(BarkEffect.Kind.LEAVING, ID).setting("ticks", 12).settings());
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting(BarkEffect.TICKS, 0.2f));
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting(BarkEffect.TICKS, Float.POSITIVE_INFINITY));
        assertEquals(Map.of("ticks", 0.5f), BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting("ticks", 0.5f).settings(),
                "0.5 rounds to 1");

        assertEquals(Map.of("typing_speed", 0.5f),
                BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, ID).setting(BarkEffect.TYPING_SPEED, 0.5f).settings());
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.ARRIVAL, ID).setting(BarkEffect.TYPING_SPEED, 0.5f));
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, ID).setting(BarkEffect.TYPING_SPEED, 0));
        assertThrows(IllegalArgumentException.class,
                () -> BarkCustomMove.of(BarkEffect.Kind.EMPHASIS, ID).setting(BarkEffect.TYPING_SPEED, Float.NaN));
    }

    @Test
    void equalByValue() {
        BarkCustomMove a = BarkCustomMove.of(BarkEffect.Kind.EDGE, ID).setting("size", 2).setting("gap", 1);
        BarkCustomMove b = BarkCustomMove.of(BarkEffect.Kind.EDGE, ID).setting("gap", 1).setting("size", 2);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, BarkCustomMove.of(BarkEffect.Kind.EDGE, ID).setting("size", 3).setting("gap", 1));
        assertNotEquals(a, BarkCustomMove.of(BarkEffect.Kind.LETTERS, ID).setting("size", 2).setting("gap", 1));
        assertNotEquals(a, BarkCustomMove.of(BarkEffect.Kind.EDGE, Identifier.fromNamespaceAndPath("movetest", "other"))
                .setting("size", 2).setting("gap", 1));
        assertNotEquals(a, BarkCustomMove.of(BarkEffect.Kind.EDGE, ID));
    }

    @Test
    void toStringNamesKindAndSettings() {
        assertEquals("BarkCustomMove[edge movetest:sway, gap=1.0, size=2.0]",
                BarkCustomMove.of(BarkEffect.Kind.EDGE, ID).setting("size", 2).setting("gap", 1).toString());
        assertEquals("BarkCustomMove[text_motion movetest:sway]", BarkCustomMove.of(BarkEffect.Kind.TEXT_MOTION, ID).toString());
    }
}
