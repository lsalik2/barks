package net.slk.barks.client.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.Test;

class SettingsTest {
    private static final BarkEffect SWAY = BarkEffect.textMotion(Identifier.fromNamespaceAndPath("settings_test", "sway"))
            .setting("speed", 1f).setting("height", 2f);
    private static final EffectTiming SWAY_TIMING = EffectTiming.of(SWAY);

    @Test
    void aSetValueWins() {
        assertEquals(3f, Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING).get("speed"));
    }

    @Test
    void theDeclaredDefaultFillsIn() {
        Settings settings = Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING);
        assertEquals(2f, settings.get("height"));
        assertEquals(1f, Settings.of(Map.of(), SWAY, SWAY_TIMING).get("speed"));
    }

    @Test
    void ticksComesFromTheTimingWhenUnset() {
        BarkEffect zap = BarkEffect.arrival(Identifier.fromNamespaceAndPath("settings_test", "zap")).ticks(8);
        EffectTiming servers = new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, false, 1f);
        assertEquals(12f, Settings.of(Map.of(), zap, servers).get(BarkEffect.TICKS));
        assertEquals(5f, Settings.of(Map.of(BarkEffect.TICKS, 5f), zap, servers).get(BarkEffect.TICKS));
        BarkEffect thump = BarkEffect.emphasis(Identifier.fromNamespaceAndPath("settings_test", "thump"));
        EffectTiming slow = new EffectTiming(BarkEffect.Kind.EMPHASIS, 0, false, 0.5f);
        assertEquals(0.5f, Settings.of(Map.of(), thump, slow).get(BarkEffect.TYPING_SPEED));
    }

    @Test
    void ticksIsTheWholeNumberBarksTimesTheMoveBy() {
        BarkEffect zap = BarkEffect.arrival(Identifier.fromNamespaceAndPath("settings_test", "rounded")).ticks(8);
        EffectTiming servers = EffectTiming.of(zap);
        for (float set : new float[] {7.6f, 7.4f, 7.5f, 1.2f}) {
            BarkCustomMove move = BarkCustomMove.of(zap.kind(), zap.id()).setting(BarkEffect.TICKS, set);
            assertEquals((float) BarkTiming.ticksOf(move, servers), Settings.of(move.settings(), zap, servers)
                    .get(BarkEffect.TICKS), "set to " + set);
        }
        assertEquals(8f, Settings.of(Map.of(BarkEffect.TICKS, 7.6f), zap, servers).get(BarkEffect.TICKS));
    }

    @Test
    void anUndeclaredNameIsRefused() {
        Settings settings = Settings.of(Map.of(), SWAY, SWAY_TIMING);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> settings.get("depth"));
        assertTrue(refused.getMessage().contains("depth"), refused.getMessage());
        // the built-ins belong to their kinds only
        assertThrows(IllegalArgumentException.class, () -> settings.get(BarkEffect.TICKS));
        assertThrows(IllegalArgumentException.class, () -> settings.get(BarkEffect.TYPING_SPEED));
        assertThrows(NullPointerException.class, () -> settings.get(null));
    }

    @Test
    void aSetValueTheClientsVersionDoesNotDeclareIsIgnored() {
        Settings settings = Settings.of(Map.of("speed", 3f, "depth", 4f), SWAY, SWAY_TIMING);
        assertThrows(IllegalArgumentException.class, () -> settings.get("depth"));
        assertEquals(3f, settings.get("speed"));
        assertEquals(2f, settings.get("height"));
        assertEquals(Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING), settings);
    }

    @Test
    void settingsAreEqualByValue() {
        Settings settings = Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING);
        assertEquals(Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING), settings);
        assertEquals(Settings.of(Map.of("speed", 3f), SWAY, SWAY_TIMING).hashCode(), settings.hashCode());
        assertNotEquals(Settings.of(Map.of("speed", 4f), SWAY, SWAY_TIMING), settings);
        assertNotEquals(Settings.of(Map.of("speed", 3f), SWAY.setting("depth", 0f), SWAY_TIMING), settings);
    }
}
