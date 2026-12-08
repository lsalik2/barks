package net.slk.barks.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import net.minecraft.resources.Identifier;

/**
 * An effect a mod adds: a tag around words, such as {@code <mymod:creep>}, or a custom move for one part of an emotion,
 * such as {@code "text_motion": "mymod:sway"}. This is the common half of an effect, known on both sides: its id, its kind,
 * the settings it declares with their defaults, and the timing the server needs. Register it with
 * {@link BarkEffects#register(BarkEffect)} in a common initializer. The code that draws it is registered on the client.
 *
 * <p>A value is immutable: start one with the factory for its kind, which gives the effect with its defaults, then change
 * it with the matching method, which gives a changed copy. A kind without a setting refuses it with an
 * {@link IllegalStateException}.
 *
 * <p>An effect declares its settings in order, each with a default. A file or a {@link BarkCustomMove} may set them by
 * name, and a tag's arguments fill them in order: {@code <mymod:creep:2:0.5>} sets the first two. Barks itself reads two
 * built-in settings, which an effect never declares: {@link #TICKS} on an arrival or a leaving, and {@link #TYPING_SPEED}
 * on emphasis.
 */
public final class BarkEffect {
    /**
     * What an effect does: a tag around words, or a custom move for one of the parts an emotion sets, such as its
     * {@link BarkEmotion#textMotion() text motion}.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Kind {
        /** A tag around words, such as {@code <mymod:creep>}, which changes the letters inside it. */
        TAG,
        /** A motion of the whole text, as {@link BarkTextMotion} is. */
        TEXT_MOTION,
        /** How each letter appears as it is typed, as {@link BarkLetters} is. */
        LETTERS,
        /** How words wrapped in {@code <em>} stand out, as {@link BarkEmphasis} is. */
        EMPHASIS,
        /** A motion of the whole bubble while it is shown, as {@link BarkBubbleMotion} is. */
        BUBBLE_MOTION,
        /** How the bubble reacts as the line is typed, as {@link BarkTypingReaction} is. */
        TYPING_REACTION,
        /** The shape of the bubble's outline, as {@link BarkEdge} is. */
        EDGE,
        /** How the bubble appears, as {@link BarkArrival} is. */
        ARRIVAL,
        /** How the bubble goes away, as {@link BarkLeaving} is. */
        LEAVING;

        /**
         * The kind's name in lowercase, as messages name it: {@code text_motion}, {@code typing_reaction} and so on. A file
         * names a typing reaction {@code on_typing}.
         */
        String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The most settings an effect may declare. */
    public static final int MAX_SETTINGS = 16;
    /**
     * The built-in setting for the length of an arrival or a leaving in ticks. An effect sets its default with
     * {@link #ticks(int)}, and a {@link BarkCustomMove} may set it by this name.
     */
    public static final String TICKS = "ticks";
    /**
     * The built-in setting for how fast emphasised words are typed, as a factor of the line's speed. An effect sets its
     * default with {@link #typingSpeed(float)}, and a {@link BarkCustomMove} may set it by this name.
     */
    public static final String TYPING_SPEED = "typing_speed";

    private static final Pattern SETTING_NAME = Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final int ARRIVAL_TICKS = 8;
    private static final int LEAVING_TICKS = 10;

    private final Identifier id;
    private final Kind kind;
    private final Map<String, Float> settings;
    private final int ticks;
    private final boolean opensBeforeTyping;
    private final float typingSpeed;

    private BarkEffect(Identifier id, Kind kind, Map<String, Float> settings, int ticks, boolean opensBeforeTyping,
            float typingSpeed) {
        this.id = id;
        this.kind = kind;
        this.settings = settings;
        this.ticks = ticks;
        this.opensBeforeTyping = opensBeforeTyping;
        this.typingSpeed = typingSpeed;
    }

    private static BarkEffect of(Identifier id, Kind kind, int ticks) {
        return new BarkEffect(Objects.requireNonNull(id, "id"), kind, Map.of(), ticks, false, 1f);
    }

    /**
     * Gives a tag effect, written in a line as {@code <namespace:path>} around the words it changes. Its defaults: no
     * settings.
     *
     * @param id the effect's id, which is also the tag's name
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect tag(Identifier id) {
        return of(id, Kind.TAG, 0);
    }

    /**
     * Gives a text motion effect, a custom move for an emotion's {@code text_motion}. Its defaults: no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect textMotion(Identifier id) {
        return of(id, Kind.TEXT_MOTION, 0);
    }

    /**
     * Gives a letters effect, a custom move for an emotion's {@code letters}. Its defaults: no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect letters(Identifier id) {
        return of(id, Kind.LETTERS, 0);
    }

    /**
     * Gives an emphasis effect, a custom move for an emotion's {@code emphasis}. Its defaults: typing speed 1, no
     * settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect emphasis(Identifier id) {
        return of(id, Kind.EMPHASIS, 0);
    }

    /**
     * Gives a bubble motion effect, a custom move for an emotion's {@code bubble_motion}. Its defaults: no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect bubbleMotion(Identifier id) {
        return of(id, Kind.BUBBLE_MOTION, 0);
    }

    /**
     * Gives a typing reaction effect, a custom move for an emotion's typing reaction, {@code on_typing} in a file. Its
     * defaults: no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect typingReaction(Identifier id) {
        return of(id, Kind.TYPING_REACTION, 0);
    }

    /**
     * Gives an edge effect, a custom move for an emotion's {@code edge}. Its defaults: no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect edge(Identifier id) {
        return of(id, Kind.EDGE, 0);
    }

    /**
     * Gives an arrival effect, a custom move for an emotion's {@code arrival}. Its defaults: ticks 8, the text starts
     * as the bubble starts to arrive, no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect arrival(Identifier id) {
        return of(id, Kind.ARRIVAL, ARRIVAL_TICKS);
    }

    /**
     * Gives a leaving effect, a custom move for an emotion's {@code leaving}. Its defaults: ticks 10, no settings.
     *
     * @param id the effect's id
     * @return the effect with its defaults
     * @throws NullPointerException if {@code id} is null
     */
    public static BarkEffect leaving(Identifier id) {
        return of(id, Kind.LEAVING, LEAVING_TICKS);
    }

    /**
     * Gives the effect's id.
     *
     * @return the effect's unique id
     */
    public Identifier id() {
        return id;
    }

    /**
     * Gives what the effect does.
     *
     * @return the effect's kind
     */
    public Kind kind() {
        return kind;
    }

    /**
     * Gives the settings the effect declares, with their defaults. The built-in {@link #TICKS} and
     * {@link #TYPING_SPEED} are not among them: {@link #ticks()} and {@link #typingSpeed()} give those.
     *
     * @return an unmodifiable map of each setting's name to its default, in the order they were declared
     */
    public Map<String, Float> settings() {
        return settings;
    }

    /**
     * Gives a copy that declares one more setting, after those it declares already. A file or a {@link BarkCustomMove}
     * sets it by name, and a tag's arguments fill the settings in the order they were declared.
     *
     * @param name         the setting's name: a lowercase letter, then up to 31 lowercase letters, digits and
     *                     underscores
     * @param defaultValue the value the effect gets when nothing sets this setting
     * @return a copy with the new setting
     * @throws NullPointerException     if {@code name} is null
     * @throws IllegalArgumentException if {@code name} is not a lowercase letter followed by up to 31 lowercase letters,
     *                                  digits and underscores; it is {@code kind}, {@code fallback}, {@link #TICKS} or
     *                                  {@link #TYPING_SPEED}; the effect declares it already; the effect declares
     *                                  {@link #MAX_SETTINGS} already; or {@code defaultValue} is not finite
     */
    public BarkEffect setting(String name, float defaultValue) {
        checkName(name);
        if (name.equals(TICKS) || name.equals(TYPING_SPEED)) {
            throw new IllegalArgumentException("'" + name + "' is a built-in setting: set its default with "
                    + (name.equals(TICKS) ? "ticks(int)" : "typingSpeed(float)") + ", on the effects of the kinds that have it");
        }
        if (settings.containsKey(name)) {
            throw new IllegalArgumentException("The effect " + id + " declares the setting '" + name + "' already");
        }
        if (settings.size() >= MAX_SETTINGS) {
            throw new IllegalArgumentException("An effect declares at most " + MAX_SETTINGS + " settings: " + id);
        }
        checkFinite(name, defaultValue);
        Map<String, Float> more = new LinkedHashMap<>(settings);
        more.put(name, defaultValue);
        return new BarkEffect(id, kind, Collections.unmodifiableMap(more), ticks, opensBeforeTyping, typingSpeed);
    }

    /**
     * Gives the length of the arrival or the leaving in ticks, which the server times the line by. A custom move may
     * set its own with the {@link #TICKS} setting.
     *
     * @return the length in ticks: 8 for an arrival and 10 for a leaving unless changed, and 0 for any other kind
     */
    public int ticks() {
        return ticks;
    }

    /**
     * Gives a copy with a different length of the arrival or the leaving in ticks.
     *
     * @param ticks the new length in ticks
     * @return a copy with the new value
     * @throws IllegalStateException    if the effect is not an arrival or a leaving
     * @throws IllegalArgumentException if {@code ticks} is below 1
     */
    public BarkEffect ticks(int ticks) {
        BarkChecks.requireSetting(describe(), "ticks", kind == Kind.ARRIVAL || kind == Kind.LEAVING);
        BarkChecks.atLeastOne("ticks", ticks);
        return new BarkEffect(id, kind, settings, ticks, opensBeforeTyping, typingSpeed);
    }

    /**
     * Tells whether the text waits until the bubble has finished arriving, as Barks's unroll does.
     *
     * @return true if the line starts typing only after the arrival's {@link #ticks()}; false by default and for every
     *     kind but an arrival
     */
    public boolean opensBeforeTyping() {
        return opensBeforeTyping;
    }

    /**
     * Gives a copy that does or doesn't make the text wait until the bubble has finished arriving. The server and every
     * client time the line by it, so the line starts typing at the same moment everywhere.
     *
     * @param opens true to start typing only after the arrival's {@link #ticks()}
     * @return a copy with the new value
     * @throws IllegalStateException if the effect is not an arrival
     */
    public BarkEffect opensBeforeTyping(boolean opens) {
        BarkChecks.requireSetting(describe(), "opensBeforeTyping", kind == Kind.ARRIVAL);
        return new BarkEffect(id, kind, settings, ticks, opens, typingSpeed);
    }

    /**
     * Gives how fast emphasised words are typed, as a factor of the line's speed, where 0.5 types them at half speed.
     * A custom move may set its own with the {@link #TYPING_SPEED} setting.
     *
     * @return the factor: 1 unless changed, and always 1 for every kind but emphasis
     */
    public float typingSpeed() {
        return typingSpeed;
    }

    /**
     * Gives a copy with a different speed for typing emphasised words, as a factor of the line's speed, where 0.5 types
     * them at half speed. The server and every client time the line by it.
     *
     * @param speed the new factor
     * @return a copy with the new value
     * @throws IllegalStateException    if the effect is not an emphasis
     * @throws IllegalArgumentException if {@code speed} is not a finite number above 0
     */
    public BarkEffect typingSpeed(float speed) {
        BarkChecks.requireSetting(describe(), "typingSpeed", kind == Kind.EMPHASIS);
        BarkChecks.above0("typingSpeed", speed);
        return new BarkEffect(id, kind, settings, ticks, opensBeforeTyping, speed);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same id, kind and timing, and declares the same settings in the same order with
     *     the same defaults, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkEffect e
                && id.equals(e.id)
                && kind == e.kind
                && ticks == e.ticks
                && opensBeforeTyping == e.opensBeforeTyping
                && Float.compare(typingSpeed, e.typingSpeed) == 0
                && List.copyOf(settings.entrySet()).equals(List.copyOf(e.settings.entrySet()));
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the id, the kind, the timing and the settings
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, kind, settings, ticks, opensBeforeTyping, typingSpeed);
    }

    /**
     * Describes this value for logs: the kind, the id, the timing its kind has, and the settings it declares.
     *
     * @return a string such as {@code BarkEffect[arrival mymod:zap, ticks=8, opensBeforeTyping=false, speed=2.0]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkEffect[").append(describe());
        if (kind == Kind.ARRIVAL || kind == Kind.LEAVING) {
            sb.append(", ticks=").append(ticks);
        }
        if (kind == Kind.ARRIVAL) {
            sb.append(", opensBeforeTyping=").append(opensBeforeTyping);
        }
        if (kind == Kind.EMPHASIS) {
            sb.append(", typingSpeed=").append(typingSpeed);
        }
        settings.forEach((name, value) -> sb.append(", ").append(name).append('=').append(value));
        return sb.append(']').toString();
    }

    private String describe() {
        return kind.label() + " " + id;
    }

    /** Refuses a setting name that isn't a lowercase letter then up to 31 lowercase letters, digits and underscores. */
    static void checkName(String name) {
        Objects.requireNonNull(name, "name");
        if (!SETTING_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("A setting's name is a lowercase letter, then up to 31 lowercase letters,"
                    + " digits and underscores: '" + name + "'");
        }
        if (name.equals("kind") || name.equals("fallback")) {
            throw new IllegalArgumentException("'" + name + "' names a move's own key in a file, not a setting");
        }
    }

    /** Refuses a setting value that isn't finite. */
    static void checkFinite(String name, float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("The setting '" + name + "' must be a finite number, got " + value);
        }
    }
}
