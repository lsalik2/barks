package net.slk.barks.core.markup;

import java.util.List;

/**
 * A value as the parser is given it, for one value tag and one reader. {@link ValueTags#shown(ValueTags.ValueTag, Filled)}
 * says what each shows.
 *
 * @param <S> the style type
 */
public sealed interface Filled<S> {
    /**
     * Text, shown as given and never read as tags.
     *
     * @param runs the text, each run keeping its style
     * @param <S>  the style type
     */
    record Text<S>(List<StyledRun<S>> runs) implements Filled<S> {
        public Text {
            runs = List.copyOf(runs);
        }
    }

    /**
     * Text read as tags where its value tag stands.
     *
     * @param runs the text, with its tags, each run keeping its style
     * @param <S>  the style type
     */
    record Markup<S>(List<StyledRun<S>> runs) implements Filled<S> {
        public Markup {
            runs = List.copyOf(runs);
        }
    }

    /**
     * A whole number.
     *
     * @param value   the number
     * @param seconds whether it is a time in seconds, from a time statistic, which shows like a countdown but doesn't tick
     * @param <S>     the style type
     */
    record Number<S>(long value, boolean seconds) implements Filled<S> {}

    /**
     * A countdown, which ticks while its bubble shows.
     *
     * @param ticksLeft the ticks left when the bubble is shown
     * @param <S>       the style type
     */
    record Countdown<S>(int ticksLeft) implements Filled<S> {}

    /**
     * A count against its own goal.
     *
     * @param have the count so far
     * @param goal the count that finishes it
     * @param <S>  the style type
     */
    record Progress<S>(long have, long goal) implements Filled<S> {}

    /**
     * Done or not done, for a task with no count.
     *
     * @param done whether it is done
     * @param <S>  the style type
     */
    record Done<S>(boolean done) implements Filled<S> {}

    /**
     * No value, because none was sent or its source failed: it shows {@code ?}, or a pending task.
     *
     * @param <S> the style type
     */
    record Missing<S>() implements Filled<S> {}

    /**
     * A value that can't be: the tag names no such thing, so it shows as text.
     *
     * @param <S> the style type
     */
    record Broken<S>() implements Filled<S> {}
}
