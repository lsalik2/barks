package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

class BarkValueTest {
    private static int ticks(BarkValue value) {
        return ((BarkValue.Countdown) value).ticks();
    }

    @Test
    void aCountdownIsInTicksRoundedUp() {
        assertEquals(21, ticks(BarkValue.countdown(Duration.ofMillis(1001))));
        assertEquals(0, ticks(BarkValue.countdown(Duration.ofSeconds(-5))));
        assertEquals(Integer.MAX_VALUE, ticks(BarkValue.countdown(Duration.ofDays(9999))));
    }

    @Test
    void progressRefusesNegativesAndAGoalUnderOne() {
        assertThrows(IllegalArgumentException.class, () -> BarkValue.progress(-1, 5));
        assertThrows(IllegalArgumentException.class, () -> BarkValue.progress(0, 0));
        assertEquals(new BarkValue.Progress(0, 1), BarkValue.progress(0, 1));
    }

    @Test
    void nullsAreRefused() {
        assertThrows(NullPointerException.class, () -> BarkValue.text(null));
        assertThrows(NullPointerException.class, () -> BarkValue.countdown(null));
        assertEquals(new BarkValue.Text(Component.literal("x")), BarkValue.text(Component.literal("x")));
    }

    @Test
    void theRecordsValidateLikeTheFactories() {
        assertThrows(NullPointerException.class, () -> new BarkValue.Text(null));
        assertThrows(NullPointerException.class, () -> new BarkValue.Countdown(null));
        assertThrows(IllegalArgumentException.class, () -> new BarkValue.Progress(-1, 5));
        assertThrows(IllegalArgumentException.class, () -> new BarkValue.Progress(0, 0));
        assertEquals(Duration.ZERO, new BarkValue.Countdown(Duration.ofSeconds(-5)).left());
    }
}
