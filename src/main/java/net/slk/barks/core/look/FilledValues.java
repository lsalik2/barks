package net.slk.barks.core.look;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.markup.Filled;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;

/** Turns the values the server worked out for one reader into the values the parser is given. */
public final class FilledValues {
    private FilledValues() {
    }

    /**
     * Makes the parser's values from a reader's. A text value becomes the runs {@code runs} makes of it, and so does a markup
     * value, which the parser then reads as tags; a time statistic becomes a number in seconds, a value the server found no
     * such thing for a broken one, and a ref with no value a missing one.
     *
     * <p>Each value is made once, when a tag first names it, and given again for every later tag, so a line that names a value
     * many times makes it into runs once: a value of many parts that show nothing costs a walk of every part, and no line can
     * have that walk repeated for each of its tags. The values are meant for one parse, or the parses of one line's parts, and
     * aren't for sharing between threads.
     *
     * @param values the reader's values
     * @param runs   splits a text or markup value into styled runs
     * @param <S>    the style type
     * @return the parser's values
     */
    public static <S> MarkupContext.Values<S> of(ReaderValues values, Function<Component, List<StyledRun<S>>> runs) {
        Map<ValueRef, Filled<S>> made = new HashMap<>();
        return ref -> made.computeIfAbsent(ref, key -> {
            Resolved resolved = values.values().get(key);
            return resolved == null ? new Filled.Missing<>() : filled(resolved, runs);
        });
    }

    private static <S> Filled<S> filled(Resolved resolved, Function<Component, List<StyledRun<S>>> runs) {
        return switch (resolved) {
            case Resolved.Of(BarkValue.Text(Component text)) -> new Filled.Text<>(runs.apply(text));
            case Resolved.Of(BarkValue.Number(long value)) -> new Filled.Number<>(value, false);
            case Resolved.Of(BarkValue.Countdown countdown) -> new Filled.Countdown<>(countdown.ticks());
            case Resolved.Of(BarkValue.Progress(long have, long goal)) -> new Filled.Progress<>(have, goal);
            case Resolved.Of(BarkValue.Done(boolean done)) -> new Filled.Done<>(done);
            case Resolved.Of(BarkValue.Markup(Component markup)) -> new Filled.Markup<>(runs.apply(markup));
            case Resolved.Seconds(long seconds) -> new Filled.Number<>(seconds, true);
            case Resolved.Missing _ -> new Filled.Missing<>();
            case Resolved.Unknown _ -> new Filled.Broken<>();
        };
    }
}
