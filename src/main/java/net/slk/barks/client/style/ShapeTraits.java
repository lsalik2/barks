package net.slk.barks.client.style;

import net.slk.barks.api.BarkShape;

/**
 * Size and opacity multipliers a shape applies on top of its style.
 *
 * @param scale multiplier on the whole bubble
 * @param alpha multiplier on the bubble's opacity
 */
public record ShapeTraits(float scale, float alpha) {
    /** The traits of {@code shape}. */
    public static ShapeTraits of(BarkShape shape) {
        return switch (shape) {
            case SPEECH, THOUGHT -> new ShapeTraits(1f, 1f);
            case SHOUT -> new ShapeTraits(1.25f, 1f);
            case WHISPER -> new ShapeTraits(0.8f, 0.6f);
        };
    }
}
