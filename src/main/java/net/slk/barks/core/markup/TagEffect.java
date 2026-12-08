package net.slk.barks.core.markup;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A mod's tag effect on a glyph, from a tag such as {@code <mymod:creep:2:0.5>} around it.
 *
 * @param id       the tag's id, {@code namespace:path}
 * @param settings the settings the tag's arguments set, each by its name, in the order the effect declares them; a
 *                 setting no argument reached is left out
 */
public record TagEffect(String id, Map<String, Float> settings) {
    public TagEffect {
        settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings));
    }
}
