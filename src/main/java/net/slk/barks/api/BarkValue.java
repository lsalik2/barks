package net.slk.barks.api;

import java.time.Duration;
import java.util.Objects;
import net.minecraft.network.chat.Component;

/**
 * A value a mod gives a line for one reader, through {@link BarkValues}. A line shows it where it has {@code <value:NS:PATH>},
 * or as a task mark with {@code <task:NS:PATH>}. Each reader can be given a different value.
 *
 * <p>Its kinds may grow in a later 1.x release, so a {@code switch} over them needs a default branch.
 */
public sealed interface BarkValue {
    /**
     * Text, shown as it is and never read as tags (a {@link Markup} is), styled as the component says over the look of the
     * text around its tag.
     * A reader with Barks sees it translated in their own language; a player without Barks sees the server's translation,
     * as the rest of the line. A text longer than 256 characters is cut to its first 256 as plain text, so it loses its
     * styles and its translation. A text that can't be sent to a player, such as a translation with an argument that isn't
     * a text, a string, a number or a boolean, shows {@code ?}, and Barks logs it once.
     *
     * @param text the text to show
     */
    record Text(Component text) implements BarkValue {
        /** Refuses a null text with a {@link NullPointerException}. */
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * A whole number, shown as digits where the line has {@code <value:NS:PATH>}. It can't be a task mark:
     * {@code <task:NS:PATH>} has no goal to measure it against, so a number there shows the tag as text, with a warning. A
     * task takes a {@link Progress}, or a {@link Done} for a task with no count.
     *
     * @param value the number
     */
    record Number(long value) implements BarkValue {}

    /**
     * A time left, shown as {@code m:ss} (or {@code h:mm:ss} from an hour up) and counting down on the reader's screen.
     * A negative time counts as zero.
     *
     * @param left the time left, never negative
     */
    record Countdown(Duration left) implements BarkValue {
        /** Refuses a null time with a {@link NullPointerException}, and makes a negative one zero. */
        public Countdown {
            Objects.requireNonNull(left, "left");
            if (left.isNegative()) {
                left = Duration.ZERO;
            }
        }

        /**
         * Returns the time left in game ticks, rounded up and capped at {@link Integer#MAX_VALUE}.
         *
         * @return the ticks left
         */
        public int ticks() {
            if (left.isNegative() || left.isZero()) {
                return 0;
            }
            long seconds = left.getSeconds();
            if (seconds >= Integer.MAX_VALUE / 20L) {
                return Integer.MAX_VALUE;
            }
            long millis = seconds * 1000 + (left.getNano() + 999_999) / 1_000_000;
            return (int) Math.min(Integer.MAX_VALUE, (millis + 49) / 50);
        }
    }

    /**
     * Progress towards a goal, shown as {@code have/goal}. As a task mark it is done once {@code have} reaches {@code goal}.
     *
     * @param have how far along, from 0
     * @param goal what counts as done, from 1
     */
    record Progress(long have, long goal) implements BarkValue {
        /** Refuses {@code have < 0} or {@code goal < 1} with an {@link IllegalArgumentException}. */
        public Progress {
            if (have < 0 || goal < 1) {
                throw new IllegalArgumentException("Progress needs have >= 0 and goal >= 1, got " + have + "/" + goal);
            }
        }
    }

    /**
     * Done or not yet, for a task mark.
     *
     * @param done whether it is done
     */
    record Done(boolean done) implements BarkValue {}

    /**
     * Text read as Barks tags where its {@code <value:NS:PATH>} tag stands, inside the spans open around the tag: in
     * {@code <b><value:mymod:grade></b>}, a value of {@code <rainbow>S+</rainbow>} shows a bold rainbow "S+". Every tag that
     * isn't a value's works in it: colours, kinds, rainbows, gradients, text styles, moves, keys, items and their pictures, and
     * mod tags. Its runs keep the styles the component gives them, laid over the look of the text around its tag.
     *
     * <p>It is translated in the reader's language, as a text value is, and then read as tags. Any span it opens ends where it
     * ends, so it can't change the rest of the line, and a closing tag in it with nothing open inside it shows as text, as an
     * unknown tag does. It can't hold value tags, {@code <task:…>}, {@code <next>}, {@code <cut>}, {@code <pause>} or
     * {@code <speed>}: such a tag shows as text, and Barks logs a warning once for the value's name. Its tags aren't letters,
     * so the line types and holds for its words. In {@code <task:NS:PATH>} it is the wrong kind, and shows the tag as text, as
     * a text value does.
     *
     * <p>It is the one kind whose text is read as tags, so text a player wrote, such as their name or an item they renamed,
     * must be escaped with {@link BarkText#escape} or {@link BarkText#literal} before it goes into one. The tags a value can't
     * hold are refused, but moves, {@code <em>} and item pictures would still take effect.
     *
     * <p>A player without Barks gets it in chat as its tags look there. It is checked and cut as a text value is: one that
     * can't be sent shows {@code ?}, and one longer than 256 characters, its tags counted, is cut to a literal of its first
     * 256 characters, which is then read as tags, so a tag the cut goes through shows its first part as letters.
     *
     * @param markup the text, with its tags
     */
    record Markup(Component markup) implements BarkValue {
        /** Refuses a null text with a {@link NullPointerException}. */
        public Markup {
            Objects.requireNonNull(markup, "markup");
        }
    }

    /**
     * Makes a text value.
     *
     * @param text the text
     * @return the value
     * @throws NullPointerException if {@code text} is null
     */
    static BarkValue text(Component text) {
        return new Text(text);
    }

    /**
     * Makes a number value.
     *
     * @param value the number
     * @return the value
     */
    static BarkValue number(long value) {
        return new Number(value);
    }

    /**
     * Makes a countdown. A negative time counts as zero. {@link Countdown#ticks()} rounds the time up to whole ticks.
     *
     * @param left the time left
     * @return the value
     * @throws NullPointerException if {@code left} is null
     */
    static BarkValue countdown(Duration left) {
        return new Countdown(left);
    }

    /**
     * Makes a progress value.
     *
     * @param have how far along, from 0
     * @param goal what counts as done, from 1
     * @return the value
     * @throws IllegalArgumentException if {@code have} is negative or {@code goal} is under 1
     */
    static BarkValue progress(long have, long goal) {
        return new Progress(have, goal);
    }

    /**
     * Makes a done-or-not value.
     *
     * @param done whether it is done
     * @return the value
     */
    static BarkValue done(boolean done) {
        return new Done(done);
    }

    /**
     * Makes a markup value, a text read as Barks tags where its value tag stands (see {@link Markup}). Escape any text a
     * player wrote with {@link BarkText#escape} before it goes into one.
     *
     * @param markup the text, with its tags
     * @return the value
     * @throws NullPointerException if {@code markup} is null
     */
    static BarkValue markup(Component markup) {
        return new Markup(markup);
    }
}
