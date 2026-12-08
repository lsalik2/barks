package net.slk.barks.api;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.resources.Identifier;

/**
 * A mod's move for one part of an emotion: the effect's kind and id, and the settings this use of it sets. Put it in an
 * emotion with {@link BarkEmotion.Builder#custom(BarkCustomMove)}, beside Barks's own move for the same part, which is the
 * fallback: a client draws the fallback wherever it can't draw the mod's move.
 *
 * <p>A value is immutable: start one with {@link #of(BarkEffect)}, then set a setting with {@link #setting(String, float)},
 * which gives a changed copy. A setting the move doesn't set takes the effect's declared default.
 */
public final class BarkCustomMove {
    private final BarkEffect.Kind kind;
    private final Identifier id;
    private final Map<String, Float> settings;

    private BarkCustomMove(BarkEffect.Kind kind, Identifier id, Map<String, Float> settings) {
        this.kind = kind;
        this.id = id;
        this.settings = settings;
    }

    /**
     * Gives a move that uses an effect, with no settings of its own.
     *
     * @param effect the effect, which gives the move its kind and id
     * @return the move
     * @throws NullPointerException     if {@code effect} is null
     * @throws IllegalArgumentException if the effect is a {@link BarkEffect.Kind#TAG tag}, which goes around words, not in
     *                                  an emotion
     */
    public static BarkCustomMove of(BarkEffect effect) {
        Objects.requireNonNull(effect, "effect");
        return of(effect.kind(), effect.id());
    }

    /**
     * Gives a move that uses an effect by its kind and id, with no settings of its own. The effect need not be registered
     * yet; a move whose effect the server doesn't know with that kind falls back.
     *
     * @param kind the part of an emotion the move is for
     * @param id   the effect's id
     * @return the move
     * @throws NullPointerException     if {@code kind} or {@code id} is null
     * @throws IllegalArgumentException if {@code kind} is {@link BarkEffect.Kind#TAG}, which goes around words, not in an
     *                                  emotion
     */
    public static BarkCustomMove of(BarkEffect.Kind kind, Identifier id) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        if (kind == BarkEffect.Kind.TAG) {
            throw new IllegalArgumentException("A tag effect goes around words, not in an emotion: " + id);
        }
        return new BarkCustomMove(kind, id, Map.of());
    }

    /**
     * Gives the part of an emotion this move is for.
     *
     * @return the effect's kind, never {@link BarkEffect.Kind#TAG}
     */
    public BarkEffect.Kind kind() {
        return kind;
    }

    /**
     * Gives the effect's id.
     *
     * @return the id of the effect this move uses
     */
    public Identifier id() {
        return id;
    }

    /**
     * Gives the settings this move sets.
     *
     * @return an unmodifiable map of each setting's name to its value, sorted by name
     */
    public Map<String, Float> settings() {
        return settings;
    }

    /**
     * Gives a copy that sets a setting, or changes its value if the move sets it already. The name follows the rule for
     * an effect's settings ({@link BarkEffect#setting(String, float)}), and the built-ins may be set on their kinds:
     * {@link BarkEffect#TICKS} on an arrival or a leaving, and {@link BarkEffect#TYPING_SPEED} on emphasis. Whether the
     * effect declares the name is checked when the server loads an emotion file, not here.
     *
     * @param name  the setting's name
     * @param value the setting's value
     * @return a copy with the setting
     * @throws NullPointerException     if {@code name} is null
     * @throws IllegalArgumentException if {@code name} is not a lowercase letter followed by up to 31 lowercase letters,
     *                                  digits and underscores; it is {@code kind} or {@code fallback}; it is
     *                                  {@link BarkEffect#TICKS} and the move is not an arrival or a leaving, or
     *                                  {@code value} doesn't round to at least 1; it is {@link BarkEffect#TYPING_SPEED}
     *                                  and the move is not an emphasis, or {@code value} is not above 0; {@code value}
     *                                  is not finite; or the move sets {@link BarkEffect#MAX_SETTINGS} + 1 settings
     *                                  already
     */
    public BarkCustomMove setting(String name, float value) {
        BarkEffect.checkName(name);
        BarkEffect.checkFinite(name, value);
        if (name.equals(BarkEffect.TICKS)) {
            if (kind != BarkEffect.Kind.ARRIVAL && kind != BarkEffect.Kind.LEAVING) {
                throw new IllegalArgumentException("Only an arrival or a leaving takes '" + name + "', not a "
                        + kind.label() + ": " + id);
            }
            if (Math.round(value) < 1) {
                throw new IllegalArgumentException("'" + name + "' must round to at least 1, got " + value);
            }
        } else if (name.equals(BarkEffect.TYPING_SPEED)) {
            if (kind != BarkEffect.Kind.EMPHASIS) {
                throw new IllegalArgumentException("Only an emphasis takes '" + name + "', not a " + kind.label() + ": " + id);
            }
            BarkChecks.above0(name, value);
        }
        if (!settings.containsKey(name) && settings.size() > BarkEffect.MAX_SETTINGS) {
            throw new IllegalArgumentException("A custom move sets at most " + (BarkEffect.MAX_SETTINGS + 1)
                    + " settings: " + id);
        }
        Map<String, Float> more = new TreeMap<>(settings);
        more.put(name, value);
        return new BarkCustomMove(kind, id, Collections.unmodifiableMap(more));
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same kind, id and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkCustomMove m && kind == m.kind && id.equals(m.id) && settings.equals(m.settings);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the kind, the id and the settings
     */
    @Override
    public int hashCode() {
        return Objects.hash(kind, id, settings);
    }

    /**
     * Describes this value for logs: the kind, the id and the settings it sets, by name.
     *
     * @return a string such as {@code BarkCustomMove[text_motion mymod:sway, height=2.0]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkCustomMove[").append(kind.label()).append(' ').append(id);
        settings.forEach((name, value) -> sb.append(", ").append(name).append('=').append(value));
        return sb.append(']').toString();
    }
}
