package net.slk.barks.api.client;

import net.slk.barks.api.BarkEffect;

/**
 * The settings of one use of an effect, by name: the effect's declared settings ({@link BarkEffect#setting}), as an
 * emotion's custom move or a tag's arguments set them, and the built-in {@link BarkEffect#TICKS} and
 * {@link BarkEffect#TYPING_SPEED} on the kinds that have them. Barks works them out once for each line, so reading one is a
 * short lookup.
 *
 * <p>Not intended to be implemented outside Barks.
 */
public interface BarkEffectSettings {
    /**
     * Gives a setting's value. For a setting the effect on this client declares, it is the value the emotion's file, its
     * Java {@link net.slk.barks.api.BarkCustomMove move}, or the tag's arguments set, or else the declared default. For a
     * built-in of the effect's kind, {@link BarkEffect#TICKS} on an arrival or a leaving and {@link BarkEffect#TYPING_SPEED}
     * on emphasis, it is the value the emotion sets, or else the effect's timing the server sent, which may differ from
     * the default this client's version declares. {@link BarkEffect#TICKS} is always whole: the ticks Barks times the move
     * by, with a value the emotion sets rounded as the server rounds it. The one exception is a leaving under reduced
     * motion, which Barks times as its plain fade, whatever this gives (see {@link BarkBubbleEffect}).
     *
     * <p>A value set for a setting this client's version of the effect doesn't declare, as a newer server's may be, is
     * ignored.
     *
     * @param name the setting's name
     * @return its value
     * @throws NullPointerException     if {@code name} is null
     * @throws IllegalArgumentException if the effect on this client doesn't declare a setting by that name, and it is not a
     *                                  built-in of the effect's kind
     */
    float get(String name);
}
