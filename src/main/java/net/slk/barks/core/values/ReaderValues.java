package net.slk.barks.core.values;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.slk.barks.core.markup.ValueRef;

/**
 * Every value one reader sees in one line, by ref, in the order the line named them.
 *
 * @param values the values; copied, keeping their order
 */
public record ReaderValues(Map<ValueRef, Resolved> values) {
    /** No values. */
    public static final ReaderValues EMPTY = new ReaderValues(Map.of());

    /** Copies the map into an unmodifiable one that keeps its order. */
    public ReaderValues {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Returns whether there are no values.
     *
     * @return true if empty
     */
    public boolean isEmpty() {
        return values.isEmpty();
    }
}
