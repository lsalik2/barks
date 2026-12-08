package net.slk.barks.core.markup;

import java.util.Locale;

/**
 * The text a label glyph shows: a task's mark, or a countdown, drawn whole and counted as one letter. A countdown's text
 * changes as the bubble shows, so a label gives its text for a moment, not once.
 */
public sealed interface Label {
    /**
     * Returns the label's text a while after its bubble was shown.
     *
     * @param elapsedTicks the ticks since the bubble was shown
     * @return the text to draw
     */
    String text(int elapsedTicks);

    /**
     * Formats a duration in whole seconds as minutes and seconds, {@code 4:32}, under an hour, and as hours, minutes and
     * seconds, {@code 1:04:32}, from an hour up. The hours aren't capped. A negative duration is zero.
     *
     * @param seconds the duration in seconds
     * @return the formatted duration
     */
    static String duration(long seconds) {
        long left = Math.max(0, seconds);
        long hours = left / 3600;
        long minutes = left / 60 % 60;
        long rest = left % 60;
        return hours == 0
                ? String.format(Locale.ROOT, "%d:%02d", minutes, rest)
                : String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest);
    }

    /**
     * A label whose text never changes, such as a task's mark.
     *
     * @param text the text it shows
     */
    record Fixed(String text) implements Label {
        @Override
        public String text(int elapsedTicks) {
            return text;
        }
    }

    /**
     * A countdown, which shows the time left, rounded up to the second, and stays at {@code 0:00} once it reaches zero.
     *
     * @param ticksLeft the ticks left when its bubble was shown
     */
    record Countdown(int ticksLeft) implements Label {
        @Override
        public String text(int elapsedTicks) {
            long left = Math.max(0, (long) ticksLeft - elapsedTicks);
            return Label.duration((left + 19) / 20);
        }
    }
}
