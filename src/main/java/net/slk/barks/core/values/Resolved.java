package net.slk.barks.core.values;

import net.slk.barks.api.BarkValue;

/** One value as the server worked it out for one reader. */
public sealed interface Resolved {
    /**
     * A value to show.
     *
     * @param value the value
     */
    record Of(BarkValue value) implements Resolved {}

    /**
     * A time statistic, in whole seconds.
     *
     * @param seconds the seconds
     */
    record Seconds(long seconds) implements Resolved {}

    /** A source failed or gave nothing: the line shows {@code ?}. */
    record Missing() implements Resolved {}

    /** No such item, mob, statistic, objective, advancement or value name, or an advancement with no title. */
    record Unknown() implements Resolved {}
}
