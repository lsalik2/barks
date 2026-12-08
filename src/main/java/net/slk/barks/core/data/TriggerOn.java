package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * What a trigger file fires on: the twelve events of the {@code on} key.
 */
public enum TriggerOn {
    /** A player right-clicks the NPC. */
    RIGHT_CLICK(true, true, 16),
    /** A player comes near the NPC. */
    NEAR(true, true, 5),
    /** A player's feet enter a place. */
    PLACE(true, true, 16),
    /** The NPC is hurt. */
    HURT(false, true, 16),
    /** The NPC dies. */
    DEATH(false, true, 16),
    /** Every so often, while a player is near. */
    IDLE(false, false, 16),
    /** The level turns dark outside. */
    NIGHTFALL(false, false, 16),
    /** The level turns light outside. */
    DAYBREAK(false, false, 16),
    /** It starts raining in the level. */
    RAIN_STARTS(false, false, 16),
    /** It stops raining in the level. */
    RAIN_STOPS(false, false, 16),
    /** A player earns an advancement. */
    ADVANCEMENT(true, true, 16),
    /** A mod fires an event for a player. */
    EVENT(true, true, 16);

    private static final String NAMES = Arrays.stream(values()).map(TriggerOn::jsonName).collect(Collectors.joining(", "));

    /** The codec: the name in lower case. */
    public static final Codec<TriggerOn> CODEC = Codec.STRING.comapFlatMap(
            name -> Arrays.stream(values()).filter(on -> on.jsonName().equals(name)).findFirst()
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "unknown event '" + name + "'; the events are " + NAMES)),
            TriggerOn::jsonName);

    private final boolean alwaysHasPlayer;
    private final boolean mayHavePlayer;
    private final double defaultDistance;

    TriggerOn(boolean alwaysHasPlayer, boolean mayHavePlayer, double defaultDistance) {
        this.alwaysHasPlayer = alwaysHasPlayer;
        this.mayHavePlayer = mayHavePlayer;
        this.defaultDistance = defaultDistance;
    }

    /**
     * Gives the name a file writes.
     *
     * @return the name in lower case, like {@code right_click}
     */
    public String jsonName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Gives the name a file writes after its article, as a message names the event.
     *
     * @return the name after "a", or "an" before a vowel, like {@code a right_click} or {@code an idle}
     */
    public String withArticle() {
        String name = jsonName();
        return ("aeiou".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
    }

    /**
     * Tells whether a player is always there when this fires.
     *
     * @return true for a right-click, coming near, a place, an advancement and an event
     */
    public boolean alwaysHasPlayer() {
        return alwaysHasPlayer;
    }

    /**
     * Tells whether a player may be there when this fires: always, or when a player dealt the blow.
     *
     * @return true unless the event never has a player
     */
    public boolean mayHavePlayer() {
        return mayHavePlayer;
    }

    /**
     * Gives how far from a player the NPC may be unless the file says.
     *
     * @return 5 blocks for coming near, else 16
     */
    public double defaultDistance() {
        return defaultDistance;
    }
}
