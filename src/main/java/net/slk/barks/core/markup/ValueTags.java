package net.slk.barks.core.markup;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The value tags: what each one names, and what it shows for the value it is given. The parser and the server, which fills
 * the values into lines for older readers, both follow these rules, so the two always agree.
 */
public final class ValueTags {
    /** The names of the tags that show a value, besides {@code <achievement:…/>}, which shares its name with the kind. */
    static final Set<String> NAMES = Set.of("player", "count", "kills", "stat", "score", "level", "value", "task");

    /** A goal: a whole number from 1, short enough for a {@code long}. */
    private static final Pattern GOAL = Pattern.compile("[1-9][0-9]{0,17}");
    /** A scoreboard objective's name, as a tag can hold it. */
    private static final Pattern OBJECTIVE = Pattern.compile("[^:\\s]+");
    /** The statistic type {@code <kills:…>} stands for. */
    private static final String KILLED = "minecraft:killed";
    /** A done task's mark, ✔. */
    private static final String DONE = "✔";
    /** A pending task's mark, ○. */
    private static final String PENDING = "○";

    private ValueTags() {}

    /** Where a value tag shows its value. */
    public enum Use {
        /** In the text, as the value itself: {@code <player>}, {@code <count:…>}, {@code <value:…>} and the rest. */
        INLINE,
        /** As a task's mark, from {@code <task:…>}. */
        TASK,
        /** As an advancement's title, from {@code <achievement:…/>}. */
        TITLE
    }

    /**
     * A value tag, read.
     *
     * @param ref  the value it shows
     * @param use  where it shows it
     * @param goal the count it is measured against, if the tag gives one
     */
    public record ValueTag(ValueRef ref, Use use, OptionalLong goal) {}

    /**
     * What a value tag shows for its value.
     *
     * @param <S> the style type
     */
    public sealed interface Shown<S> {
        /**
         * Letters, such as a number.
         *
         * @param text the letters
         * @param <S>  the style type
         */
        record Letters<S>(String text) implements Shown<S> {}

        /**
         * A text value's runs, never read as tags.
         *
         * @param runs the text, each run keeping its style
         * @param <S>  the style type
         */
        record Runs<S>(List<StyledRun<S>> runs) implements Shown<S> {}

        /**
         * A markup value's runs, read as tags where its tag stands.
         *
         * @param runs the text, with its tags, each run keeping its style
         * @param <S>  the style type
         */
        record Markup<S>(List<StyledRun<S>> runs) implements Shown<S> {}

        /**
         * A task's mark, in its own colour.
         *
         * @param text  the mark: ✔, ○, or a count such as {@code 2/5}
         * @param color its colour
         * @param <S>   the style type
         */
        record Mark<S>(String text, NamedColor color) implements Shown<S> {}

        /**
         * A countdown, which ticks while its bubble shows.
         *
         * @param ticksLeft the ticks left when the bubble is shown
         * @param <S>       the style type
         */
        record Ticking<S>(int ticksLeft) implements Shown<S> {}

        /**
         * A value that is missing, shown as {@code ?}.
         *
         * @param <S> the style type
         */
        record Unknown<S>() implements Shown<S> {}

        /**
         * Nothing: the tag shows as text and is reported, as a broken argument is.
         *
         * @param <S> the style type
         */
        record AsText<S>() implements Shown<S> {}
    }

    /**
     * Reads a value tag's body, as the text between its brackets without a closing tag's {@code /} or a self-closing tag's
     * trailing {@code /}. Only {@code <achievement:NS:PATH/>}, the title, closes itself; no value tag has a closing tag.
     * Ids are {@code namespace:path} as an item tag's are, and a goal is a whole number from 1. In a task, a mod's value
     * comes first: {@code task:NS:PATH} whose namespace Barks doesn't reserve is always the mod's value. The counted forms
     * ({@code count}, {@code kills}, {@code stat}, {@code score} and {@code level}) need a goal, and a task that names none
     * of them or {@code achievement} is a mod's value too.
     *
     * @param inner       the tag's body
     * @param selfClosing whether the tag closes itself
     * @return the tag, or empty if the body is no value tag or its argument is broken
     */
    public static Optional<ValueTag> read(String inner, boolean selfClosing) {
        String[] parts = inner.split(":", -1);
        if (selfClosing) {
            String id = parts[0].equals("achievement") && parts.length == 3 ? id(parts, 1) : null;
            return id == null ? Optional.empty() : tag(new ValueRef.Title(id), Use.TITLE);
        }
        return switch (parts[0]) {
            case "player" -> parts.length == 1 ? tag(new ValueRef.Player(), Use.INLINE) : Optional.empty();
            case "value" -> parts.length == 3 ? idTag(parts, 1, ValueRef.Mod::new, Use.INLINE) : Optional.empty();
            case "task" -> readTask(parts);
            default -> counted(parts, 0, Use.INLINE, ValueTags::nameParts);
        };
    }

    /** Reads a task: a mod's value, a counted fact with its goal, or an advancement. */
    private static Optional<ValueTag> readTask(String[] parts) {
        return readTask(parts, ValueTags::nameParts);
    }

    /**
     * Reads a task, given the counted facts: how many parts each one's name takes after the fact, or -1 for a name that is
     * no counted fact. A mod's value comes first, by its whole id, as a mod's tag does: a task of three parts whose namespace
     * isn't in {@link BarkMarkup#RESERVED_NAMESPACES} is always the mod's value. So a counted fact a later Barks adds outside
     * the reserved names can't have a task form of three parts, such as {@code <task:fact:5>}: its name must take at least
     * one part.
     */
    static Optional<ValueTag> readTask(String[] parts, ToIntFunction<String> facts) {
        if (parts.length < 2) {
            return Optional.empty();
        }
        if (parts.length == 3 && !BarkMarkup.isReservedNamespace(parts[1])) {
            return idTag(parts, 1, ValueRef.Mod::new, Use.TASK);
        }
        if (facts.applyAsInt(parts[1]) >= 0) {
            return counted(parts, 1, Use.TASK, facts);
        }
        if (parts[1].equals("achievement")) {
            return parts.length == 4 ? idTag(parts, 2, ValueRef.Advancement::new, Use.TASK) : Optional.empty();
        }
        // A reserved namespace that no form takes, such as <task:gold:x>: a value no mod can register, which shows as text.
        return parts.length == 3 ? idTag(parts, 1, ValueRef.Mod::new, Use.TASK) : Optional.empty();
    }

    /**
     * Reads a counted fact whose name is {@code parts[at]}: its own parts, then a goal, which a task must have and an
     * inline tag may. {@code facts} gives how many parts each fact's name takes, as {@link #nameParts} does.
     */
    private static Optional<ValueTag> counted(String[] parts, int at, Use use, ToIntFunction<String> facts) {
        int size = facts.applyAsInt(parts[at]);
        int goalAt = at + 1 + size;
        if (size < 0 || parts.length < goalAt || parts.length > goalAt + 1) {
            return Optional.empty();
        }
        OptionalLong goal = OptionalLong.empty();
        if (parts.length == goalAt + 1) {
            if (!GOAL.matcher(parts[goalAt]).matches()) {
                return Optional.empty();
            }
            goal = OptionalLong.of(Long.parseLong(parts[goalAt]));
        } else if (use == Use.TASK) {
            return Optional.empty();
        }
        ValueRef ref = switch (parts[at]) {
            case "count" -> {
                String item = id(parts, at + 1);
                yield item == null ? null : new ValueRef.Count(item);
            }
            case "kills" -> {
                String mob = id(parts, at + 1);
                yield mob == null ? null : new ValueRef.Stat(KILLED, mob);
            }
            case "stat" -> {
                String type = id(parts, at + 1);
                String stat = id(parts, at + 3);
                yield type == null || stat == null ? null : new ValueRef.Stat(type, stat);
            }
            case "score" -> isObjective(parts[at + 1]) ? new ValueRef.Score(parts[at + 1]) : null;
            case "level" -> new ValueRef.Level();
            default -> null;
        };
        return ref == null ? Optional.empty() : Optional.of(new ValueTag(ref, use, goal));
    }

    /**
     * How many parts a counted fact's name takes after the fact itself, or -1 if it is no counted fact. A fact added here whose
     * name isn't in {@link BarkMarkup#RESERVED_NAMESPACES} needs at least one: a task of three parts in its name reads as a
     * mod's value (see {@link #readTask(String[], ToIntFunction)}).
     */
    private static int nameParts(String fact) {
        return switch (fact) {
            case "count", "kills" -> 2;
            case "stat" -> 4;
            case "score" -> 1;
            case "level" -> 0;
            default -> -1;
        };
    }

    private static Optional<ValueTag> tag(ValueRef ref, Use use) {
        return Optional.of(new ValueTag(ref, use, OptionalLong.empty()));
    }

    private static Optional<ValueTag> idTag(String[] parts, int at, Function<String, ValueRef> ref, Use use) {
        String id = id(parts, at);
        return id == null ? Optional.empty() : tag(ref.apply(id), use);
    }

    /** Reads {@code parts[at]} and {@code parts[at + 1]} as an id's namespace and path, or returns null if they are no id. */
    static @Nullable String id(String[] parts, int at) {
        String namespace = parts[at];
        String path = parts[at + 1];
        return BarkMarkup.NAMESPACE.matcher(namespace).matches() && BarkMarkup.PATH.matcher(path).matches()
                ? namespace + ":" + path : null;
    }

    /** Returns whether a name can be a scoreboard objective's in a tag. */
    static boolean isObjective(String name) {
        return OBJECTIVE.matcher(name).matches();
    }

    /**
     * Returns what a value tag shows for its value. Inline, a text shows as its runs, a markup value as its runs read as
     * tags, and a number as itself, or as a duration if it is in seconds, and against a goal as {@code have/goal}, never past
     * the goal. A task is done once its count reaches its goal, and shows ✔ in green, its count in yellow until then,
     * {@code 0/5} included, or ○ in grey for a task not done that has no count. A title shows its text. A missing value shows
     * {@code ?}, or a pending task. A broken value, or one of the wrong kind for its tag, such as a text or markup value in a
     * task, shows the tag as text, except that a title whose advancement doesn't exist or has no title, such as a recipe
     * unlock, shows the advancement's id, as an unknown word-less item shows its id.
     *
     * @param tag   the value tag
     * @param value its value
     * @param <S>   the style type
     * @return what it shows
     */
    public static <S> Shown<S> shown(ValueTag tag, Filled<S> value) {
        if (value instanceof Filled.Broken) {
            return tag.ref() instanceof ValueRef.Title title ? new Shown.Letters<>(title.advancement()) : new Shown.AsText<>();
        }
        return switch (tag.use()) {
            case INLINE -> inline(tag, value);
            case TASK -> task(tag, value);
            case TITLE -> switch (value) {
                case Filled.Text<S> text -> new Shown.Runs<>(text.runs());
                case Filled.Missing<S> _ -> new Shown.Unknown<>();
                default -> new Shown.AsText<>();
            };
        };
    }

    private static <S> Shown<S> inline(ValueTag tag, Filled<S> value) {
        return switch (value) {
            case Filled.Text<S> text -> new Shown.Runs<>(text.runs());
            case Filled.Markup<S> markup -> new Shown.Markup<>(markup.runs());
            case Filled.Number<S> number -> new Shown.Letters<>(tag.goal().isPresent()
                    ? fraction(number.value(), tag.goal().getAsLong(), number.seconds())
                    : format(number.value(), number.seconds()));
            case Filled.Progress<S> progress -> new Shown.Letters<>(fraction(progress.have(), progress.goal(), false));
            case Filled.Countdown<S> countdown -> new Shown.Ticking<>(countdown.ticksLeft());
            case Filled.Missing<S> _ -> new Shown.Unknown<>();
            case Filled.Done<S> _, Filled.Broken<S> _ -> new Shown.AsText<>();
        };
    }

    private static <S> Shown<S> task(ValueTag tag, Filled<S> value) {
        return switch (value) {
            case Filled.Number<S> number when tag.goal().isPresent() ->
                    mark(number.value(), tag.goal().getAsLong(), number.seconds());
            case Filled.Progress<S> progress -> mark(progress.have(), progress.goal(), false);
            case Filled.Done<S> done -> done.done() ? new Shown.Mark<>(DONE, NamedColor.GREEN) : pending();
            case Filled.Missing<S> _ -> pending();
            default -> new Shown.AsText<>();
        };
    }

    /** A counted task's mark: ✔ once it reaches its goal, else its count in yellow. */
    private static <S> Shown<S> mark(long have, long goal, boolean seconds) {
        return have >= goal
                ? new Shown.Mark<>(DONE, NamedColor.GREEN)
                : new Shown.Mark<>(fraction(have, goal, seconds), NamedColor.YELLOW);
    }

    private static <S> Shown<S> pending() {
        return new Shown.Mark<>(PENDING, NamedColor.GRAY);
    }

    /** A count against its goal, {@code have/goal}, never past the goal, each part formatted the same way. */
    private static String fraction(long have, long goal, boolean seconds) {
        return format(Math.min(have, goal), seconds) + "/" + format(goal, seconds);
    }

    /** A number as it shows: ungrouped, or a duration if it is in seconds. */
    private static String format(long number, boolean seconds) {
        return seconds ? Label.duration(number) : Long.toString(number);
    }
}
