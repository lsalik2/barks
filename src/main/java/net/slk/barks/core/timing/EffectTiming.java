package net.slk.barks.core.timing;

import java.util.Objects;
import net.slk.barks.api.BarkEffect;

/**
 * What a line's timing needs to know of an effect: its kind, and the timing that kind has. A custom move may set its own
 * {@link BarkEffect#TICKS} or {@link BarkEffect#TYPING_SPEED}, which takes the place of the one here:
 * {@link BarkTiming#ticksOf} and {@link BarkTiming#typingSpeedOf} give the one that counts.
 *
 * @param kind              what the effect does
 * @param ticks             the length of an arrival or a leaving in ticks, and 0 for any other kind
 * @param opensBeforeTyping whether an arrival makes the text wait until the bubble has finished arriving; false for every
 *                          other kind
 * @param typingSpeed       how fast emphasised words are typed, as a factor of the line's speed; 1 for every kind but
 *                          emphasis
 */
public record EffectTiming(BarkEffect.Kind kind, int ticks, boolean opensBeforeTyping, float typingSpeed) {
    /**
     * Makes a timing, refusing one no effect can have, since a client builds them from what its server sends.
     *
     * @throws NullPointerException     if {@code kind} is null
     * @throws IllegalArgumentException if {@code ticks} is below 0, or {@code typingSpeed} is not a finite number above 0
     */
    public EffectTiming {
        Objects.requireNonNull(kind, "kind");
        if (ticks < 0) {
            throw new IllegalArgumentException("An effect's ticks can't be below 0: " + ticks);
        }
        if (!(typingSpeed > 0f) || Float.isInfinite(typingSpeed)) {
            throw new IllegalArgumentException("An effect's typing speed is a finite number above 0: " + typingSpeed);
        }
    }

    /**
     * Gives an effect's timing.
     *
     * @param effect the effect
     * @return the effect's kind, {@link BarkEffect#ticks() ticks}, {@link BarkEffect#opensBeforeTyping() opening} and
     *     {@link BarkEffect#typingSpeed() typing speed}
     * @throws NullPointerException if {@code effect} is null
     */
    public static EffectTiming of(BarkEffect effect) {
        return new EffectTiming(effect.kind(), effect.ticks(), effect.opensBeforeTyping(), effect.typingSpeed());
    }
}
