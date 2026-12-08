package net.slk.barks.client.effect;

import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.client.BarkBubbleEffect;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkEdgeEffect;
import net.slk.barks.api.client.BarkLetterEffect;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.markup.TagEffect;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.timing.EffectTimings;
import org.jspecify.annotations.Nullable;

/**
 * The mods' moves a client can draw for one line, worked out once as the line is shown: each custom move of its emotion,
 * and each tag effect in it, that is usable. A move is usable when the server's timings name its effect with the move's kind,
 * this client registered the effect as that kind, and {@link BarkClientEffects} has code for it. A part with no usable
 * move draws its fallback, and a tag with none draws nothing. The custom edge the line's box carries is worked out the first
 * time the box is drawn ({@link #customEdge}).
 */
public final class CustomMoves {
    /** No custom moves, and no tag effects. */
    public static final CustomMoves NONE = new CustomMoves(EffectTimings.NONE, null, null, null, null, null, null, null,
            null);

    /**
     * A usable use of an effect.
     *
     * @param id       the effect's id
     * @param effect   the code that draws it
     * @param settings its settings for this use
     * @param ticks    its length in ticks, as the line is timed by it: an arrival's or a leaving's, and 0 for any other kind
     * @param <E>      the kind of code
     */
    public record Use<E>(Identifier id, E effect, Settings settings, int ticks) {
        /**
         * Tells whether the use runs: its effect is on, and motion isn't reduced or the effect handles reduced motion. The
         * guard comes first, so a switched-off effect is never asked; one whose answer throws is switched off, and doesn't
         * run.
         *
         * @param reducedMotion whether motion is reduced
         * @return true if Barks calls the effect, false if it draws the fallback
         */
        public boolean runs(boolean reducedMotion) {
            return EffectGuard.on(id) && (!reducedMotion || handlesReducedMotion());
        }

        /** Asks the effect whether it handles reduced motion; one that throws is switched off, and doesn't. */
        private boolean handlesReducedMotion() {
            try {
                return switch (effect) {
                    case BarkLetterEffect letter -> letter.handlesReducedMotion();
                    case BarkBubbleEffect bubble -> bubble.handlesReducedMotion();
                    case BarkEdgeEffect edge -> edge.handlesReducedMotion();
                    default -> false;
                };
            } catch (Throwable e) {
                Callbacks.rethrowIfFatalExceptOverflow(e);
                EffectGuard.failed(id, e);
                return false;
            }
        }
    }

    private final EffectTimings timings;
    private final @Nullable Use<BarkLetterEffect> textMotion;
    private final @Nullable Use<BarkLetterEffect> letters;
    private final @Nullable Use<BarkLetterEffect> emphasis;
    private final @Nullable Use<BarkBubbleEffect> bubbleMotion;
    private final @Nullable Use<BarkBubbleEffect> typingReaction;
    private final @Nullable Use<BarkBubbleEffect> arrival;
    private final @Nullable Use<BarkBubbleEffect> leaving;
    private final @Nullable Use<BarkEdgeEffect> edge;
    /** The custom edge under full motion, once worked out: its reach asked, and whether it moves. */
    private @Nullable CustomEdge movingEdge;
    /** The custom edge under reduced motion, once worked out. */
    private @Nullable CustomEdge stillEdge;
    /** Whether the edge has been asked if it handles reduced motion, and its answer. */
    private boolean edgeAsked;
    private boolean edgeHandles;

    private CustomMoves(EffectTimings timings, @Nullable Use<BarkLetterEffect> textMotion,
            @Nullable Use<BarkLetterEffect> letters, @Nullable Use<BarkLetterEffect> emphasis,
            @Nullable Use<BarkBubbleEffect> bubbleMotion, @Nullable Use<BarkBubbleEffect> typingReaction,
            @Nullable Use<BarkBubbleEffect> arrival, @Nullable Use<BarkBubbleEffect> leaving,
            @Nullable Use<BarkEdgeEffect> edge) {
        this.timings = timings;
        this.textMotion = textMotion;
        this.letters = letters;
        this.emphasis = emphasis;
        this.bubbleMotion = bubbleMotion;
        this.typingReaction = typingReaction;
        this.arrival = arrival;
        this.leaving = leaving;
        this.edge = edge;
    }

    /**
     * Works out the moves a client can draw for a line.
     *
     * @param emotion the line's emotion
     * @param timings the effects the server named, with their timing
     * @return the usable moves, which find the line's tag effects with the same timings
     */
    public static CustomMoves of(BarkEmotion emotion, EffectTimings timings) {
        return new CustomMoves(timings, move(emotion, BarkEffect.Kind.TEXT_MOTION, timings, BarkClientEffects::letterEffect),
                move(emotion, BarkEffect.Kind.LETTERS, timings, BarkClientEffects::letterEffect),
                move(emotion, BarkEffect.Kind.EMPHASIS, timings, BarkClientEffects::letterEffect),
                move(emotion, BarkEffect.Kind.BUBBLE_MOTION, timings, BarkClientEffects::bubbleEffect),
                move(emotion, BarkEffect.Kind.TYPING_REACTION, timings, BarkClientEffects::bubbleEffect),
                move(emotion, BarkEffect.Kind.ARRIVAL, timings, BarkClientEffects::bubbleEffect),
                move(emotion, BarkEffect.Kind.LEAVING, timings, BarkClientEffects::bubbleEffect),
                move(emotion, BarkEffect.Kind.EDGE, timings, BarkClientEffects::edgeEffect));
    }

    /**
     * Gives the custom text motion.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkLetterEffect> textMotion() {
        return textMotion;
    }

    /**
     * Gives the custom letters' way of appearing.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkLetterEffect> letters() {
        return letters;
    }

    /**
     * Gives the custom emphasis.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkLetterEffect> emphasis() {
        return emphasis;
    }

    /**
     * Gives the custom bubble motion.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkBubbleEffect> bubbleMotion() {
        return bubbleMotion;
    }

    /**
     * Gives the custom typing reaction.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkBubbleEffect> typingReaction() {
        return typingReaction;
    }

    /**
     * Gives the custom arrival.
     *
     * @return its use, whose ticks are the arrival's length as the server times it, or null if the emotion has none this
     *     client can draw
     */
    public @Nullable Use<BarkBubbleEffect> arrival() {
        return arrival;
    }

    /**
     * Gives the custom leaving.
     *
     * @return its use, whose ticks are the leaving's length, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkBubbleEffect> leaving() {
        return leaving;
    }

    /**
     * Gives the custom edge.
     *
     * @return its use, or null if the emotion has none this client can draw
     */
    public @Nullable Use<BarkEdgeEffect> edge() {
        return edge;
    }

    /**
     * Gives the custom edge the line's box carries in place of its emotion's own, if it has one it can draw now: it is on,
     * and motion isn't reduced or it handles reduced motion. Its code is asked for its reach and whether it moves the first
     * time it is drawn, and whether it handles reduced motion the first time it is drawn under reduced motion, then never
     * again for the line; one whose answer throws is switched off. The edge is worked out once for each motion setting, so
     * a frame that asks again allocates nothing, and gets the very same edge.
     *
     * @param reducedMotion whether motion is reduced
     * @return the edge, or null when the box draws its emotion's own
     */
    public @Nullable CustomEdge customEdge(boolean reducedMotion) {
        if (edge == null || !EffectGuard.on(edge.id())) {
            return null;
        }
        if (reducedMotion) {
            if (!edgeAsked) {
                edgeAsked = true;
                edgeHandles = edge.runs(true);
            }
            if (!edgeHandles) {
                return null;
            }
        }
        if (movingEdge == null) {
            movingEdge = CustomEdge.of(edge);
            if (movingEdge == null) {
                return null;
            }
        }
        if (!reducedMotion) {
            return movingEdge;
        }
        if (stillEdge == null) {
            stillEdge = movingEdge.still();
        }
        return stillEdge;
    }

    /**
     * Works out one tag effect of the line, with its arguments as its settings.
     *
     * @param tag the tag effect, as the markup gave it to a glyph
     * @return its use, or null if this client can't draw it
     */
    public @Nullable Use<BarkLetterEffect> tag(TagEffect tag) {
        Identifier id = Identifier.tryParse(tag.id());
        return id == null ? null : use(id, BarkEffect.Kind.TAG, tag.settings(), timings, null,
                BarkClientEffects::letterEffect);
    }

    /**
     * Finds a tag effect this client can draw: the timings name it as a tag, this client registered it as a tag, and has
     * code for it.
     *
     * @param id      the effect's id
     * @param timings the effects the server named, with their timing
     * @return the effect as this client registered it, or empty if this client can't draw it
     */
    public static Optional<BarkEffect> drawableTag(Identifier id, EffectTimings timings) {
        return use(id, BarkEffect.Kind.TAG, Map.of(), timings, null, BarkClientEffects::letterEffect) == null
                ? Optional.empty() : BarkEffects.get(id);
    }

    /** The use of an emotion's custom move for one part, if it has one this client can draw; else null. */
    private static <E> @Nullable Use<E> move(BarkEmotion emotion, BarkEffect.Kind kind, EffectTimings timings,
            Function<Identifier, Optional<E>> registered) {
        BarkCustomMove move = emotion.custom(kind).orElse(null);
        return move == null ? null : use(move.id(), kind, move.settings(), timings, move, registered);
    }

    /**
     * A use of an effect, if the timings name it with the kind, this client registered it as that kind, and it has code;
     * else null. This is the one place the rule lives.
     */
    private static <E> @Nullable Use<E> use(Identifier id, BarkEffect.Kind kind, Map<String, Float> set,
            EffectTimings timings, @Nullable BarkCustomMove move, Function<Identifier, Optional<E>> registered) {
        EffectTiming timing = timings.of(id).filter(t -> t.kind() == kind).orElse(null);
        BarkEffect effect = BarkEffects.get(id).filter(e -> e.kind() == kind).orElse(null);
        E code = registered.apply(id).orElse(null);
        if (timing == null || effect == null || code == null) {
            return null;
        }
        int ticks = move == null ? timing.ticks() : BarkTiming.ticksOf(move, timing);
        return new Use<>(id, code, Settings.of(set, effect, timing), ticks);
    }
}
