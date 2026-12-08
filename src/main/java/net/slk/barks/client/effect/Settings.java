package net.slk.barks.client.effect;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.client.BarkEffectSettings;
import net.slk.barks.core.timing.EffectTiming;

/**
 * The settings of one use of an effect, worked out once for each line: each setting the effect on this client declares,
 * with the value the use sets or else its default, and the built-in of the effect's kind, from the use or else the server's
 * timing: {@link BarkEffect#TICKS} as the whole ticks Barks times the move by. A value the use sets for a setting this
 * client's version doesn't declare is left out. {@link #get} is a linear scan over two arrays, so reading a setting
 * allocates nothing.
 */
public final class Settings implements BarkEffectSettings {
    private final Identifier id;
    private final String[] names;
    private final float[] values;

    private Settings(Identifier id, String[] names, float[] values) {
        this.id = id;
        this.names = names;
        this.values = values;
    }

    /**
     * Works out the settings of one use of an effect.
     *
     * @param set    the values the use sets, by name: an emotion's custom move's, or a tag's arguments
     * @param effect the effect as this client registered it, which declares the settings and their defaults
     * @param timing the effect's timing as the server sent it, for the built-in of its kind
     * @return the settings
     */
    public static Settings of(Map<String, Float> set, BarkEffect effect, EffectTiming timing) {
        Map<String, Float> declared = effect.settings();
        String builtIn = switch (effect.kind()) {
            case ARRIVAL, LEAVING -> BarkEffect.TICKS;
            case EMPHASIS -> BarkEffect.TYPING_SPEED;
            default -> null;
        };
        int size = declared.size() + (builtIn == null ? 0 : 1);
        String[] names = new String[size];
        float[] values = new float[size];
        int i = 0;
        for (Map.Entry<String, Float> setting : declared.entrySet()) {
            names[i] = setting.getKey();
            values[i++] = set.getOrDefault(setting.getKey(), setting.getValue());
        }
        if (builtIn != null) {
            Float value = set.get(builtIn);
            names[i] = builtIn;
            if (builtIn.equals(BarkEffect.TICKS)) {
                // Whole ticks, rounded as BarkTiming.ticksOf times the move by.
                values[i] = value != null ? Math.round(value) : timing.ticks();
            } else {
                values[i] = value != null ? value : timing.typingSpeed();
            }
        }
        return new Settings(effect.id(), names, values);
    }

    @Override
    public float get(String name) {
        Objects.requireNonNull(name, "name");
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(name)) {
                return values[i];
            }
        }
        throw new IllegalArgumentException("The bark effect " + id + " has no setting '" + name + "' on this client: it has "
                + Arrays.toString(names));
    }

    /**
     * Compares these settings with others by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} holds the settings of the same effect, with the same names in the same order and the same
     *     values, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof Settings s && id.equals(s.id) && Arrays.equals(names, s.names) && Arrays.equals(values, s.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, Arrays.hashCode(names), Arrays.hashCode(values));
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Settings[").append(id);
        for (int i = 0; i < names.length; i++) {
            sb.append(", ").append(names[i]).append('=').append(values[i]);
        }
        return sb.append(']').toString();
    }
}
