package net.slk.barks.core.markup;

import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * What a value tag names: a fact about the reader, or a mod's value. A goal isn't part of it, so {@code <count:x>} and
 * {@code <count:x:5>} share one value. Its key is how it travels with a line.
 */
public sealed interface ValueRef {
    /**
     * Returns the ref's key, which {@link #fromKey(String)} reads back: {@code player}, {@code count:NS:PATH},
     * {@code stat:TNS:TPATH:SNS:SPATH}, {@code score:OBJ}, {@code level}, {@code advancement:NS:PATH},
     * {@code title:NS:PATH} or {@code value:NS:PATH}.
     *
     * @return the key
     */
    String key();

    /**
     * Reads a key back into its ref.
     *
     * @param key a key, as {@link #key()} gives it
     * @return the ref, or empty if the key is no ref's
     */
    static Optional<ValueRef> fromKey(String key) {
        String[] parts = key.split(":", -1);
        int length = parts.length;
        ValueRef ref = switch (parts[0]) {
            case "player" -> length == 1 ? new Player() : null;
            case "level" -> length == 1 ? new Level() : null;
            case "count" -> length == 3 ? withId(parts, 1, Count::new) : null;
            case "stat" -> {
                String type = length == 5 ? ValueTags.id(parts, 1) : null;
                String stat = length == 5 ? ValueTags.id(parts, 3) : null;
                yield type == null || stat == null ? null : new Stat(type, stat);
            }
            case "score" -> length == 2 && ValueTags.isObjective(parts[1]) ? new Score(parts[1]) : null;
            case "advancement" -> length == 3 ? withId(parts, 1, Advancement::new) : null;
            case "title" -> length == 3 ? withId(parts, 1, Title::new) : null;
            case "value" -> length == 3 ? withId(parts, 1, Mod::new) : null;
            default -> null;
        };
        return Optional.ofNullable(ref);
    }

    private static @Nullable ValueRef withId(String[] parts, int at, Function<String, ValueRef> ref) {
        String id = ValueTags.id(parts, at);
        return id == null ? null : ref.apply(id);
    }

    /** The reader's plain name, from {@code <player>}. */
    record Player() implements ValueRef {
        @Override
        public String key() {
            return "player";
        }
    }

    /**
     * How many of an item the reader carries, from {@code <count:…>}.
     *
     * @param item the item's id, such as {@code minecraft:diamond}
     */
    record Count(String item) implements ValueRef {
        @Override
        public String key() {
            return "count:" + item;
        }
    }

    /**
     * One of the reader's statistics, from {@code <stat:…>}, or {@code <kills:…>} for the {@code minecraft:killed} type.
     *
     * @param type the statistic's type, such as {@code minecraft:mined}
     * @param stat the statistic within its type, such as {@code minecraft:iron_ore}
     */
    record Stat(String type, String stat) implements ValueRef {
        @Override
        public String key() {
            return "stat:" + type + ":" + stat;
        }
    }

    /**
     * The reader's score in a scoreboard objective, from {@code <score:…>}.
     *
     * @param objective the objective's name, which holds no {@code :} and no space
     */
    record Score(String objective) implements ValueRef {
        @Override
        public String key() {
            return "score:" + objective;
        }
    }

    /** The reader's experience level, from {@code <level>}. */
    record Level() implements ValueRef {
        @Override
        public String key() {
            return "level";
        }
    }

    /**
     * Whether the reader has an advancement, from {@code <task:achievement:…>}.
     *
     * @param id the advancement's id, such as {@code minecraft:story/enter_the_nether}
     */
    record Advancement(String id) implements ValueRef {
        @Override
        public String key() {
            return "advancement:" + id;
        }
    }

    /**
     * An advancement's title, from {@code <achievement:…/>}.
     *
     * @param advancement the advancement's id, such as {@code minecraft:story/enter_the_nether}
     */
    record Title(String advancement) implements ValueRef {
        @Override
        public String key() {
            return "title:" + advancement;
        }
    }

    /**
     * A mod's value, from {@code <value:…>} or {@code <task:…>}.
     *
     * @param name the name the mod registered it under, such as {@code synergy:fruit_restock}
     */
    record Mod(String name) implements ValueRef {
        @Override
        public String key() {
            return "value:" + name;
        }
    }
}
