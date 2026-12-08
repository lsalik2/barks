package net.slk.barks.core.markup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LabelTest {
    @Test
    void aDurationIsMinutesAndSecondsUnderAnHour() {
        assertEquals("4:32", Label.duration(272));
        assertEquals("0:59", Label.duration(59));
        assertEquals("59:59", Label.duration(3599));
    }

    @Test
    void aDurationFromAnHourHasHours() {
        assertEquals("1:00:00", Label.duration(3600));
        assertEquals("1:04:32", Label.duration(3872));
        assertEquals("100:00:00", Label.duration(360000), "the hours aren't capped");
    }

    @Test
    void aCountdownRoundsUpAndStopsAtZero() {
        Label countdown = new Label.Countdown(5440);
        assertEquals("4:32", countdown.text(0));
        assertEquals("4:32", countdown.text(10), "271.5 s left rounds up");
        assertEquals("4:31", countdown.text(20));
        assertEquals("0:00", countdown.text(5440));
        assertEquals("0:00", countdown.text(9999), "it stays at zero");
    }

    @Test
    void aFixedLabelIgnoresTime() {
        assertEquals("2/5", new Label.Fixed("2/5").text(400));
    }
}
