package net.slk.barks.api;

import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * A named mood that changes how a line is typed, voiced and shown. An emotion is immutable: build one with
 * {@link #builder(Identifier)} and register it with {@link BarkEmotions#register(BarkEmotion)}.
 *
 * <p>Each part (the arrival, the text motion and so on) holds one of Barks's own moves. A part may also hold a mod's
 * {@link BarkCustomMove} beside it, which {@link #custom(BarkEffect.Kind)} gives. Barks's own move is then the fallback:
 * a client draws it wherever it can't draw the mod's move.
 */
public final class BarkEmotion {
    private final Identifier id;
    private final BarkArrival arrival;
    private final BarkLeaving leaving;
    private final BarkTextMotion textMotion;
    private final BarkLetters letters;
    private final BarkBubbleMotion bubbleMotion;
    private final BarkTypingReaction typingReaction;
    private final BarkEmphasis emphasis;
    private final BarkEdge edge;
    private final float typingSpeedMultiplier;
    private final float voicePitchMultiplier;
    private final EnumMap<BarkEffect.Kind, BarkCustomMove> custom;

    private BarkEmotion(Builder b) {
        this.id = b.id;
        this.arrival = b.arrival;
        this.leaving = b.leaving;
        this.textMotion = b.textMotion;
        this.letters = b.letters;
        this.bubbleMotion = b.bubbleMotion;
        this.typingReaction = b.typingReaction;
        this.emphasis = b.emphasis;
        this.edge = b.edge;
        this.typingSpeedMultiplier = b.typingSpeedMultiplier;
        this.voicePitchMultiplier = b.voicePitchMultiplier;
        this.custom = new EnumMap<>(b.custom);
    }

    /**
     * Starts building an emotion. Unset options are neutral: a fading arrival and leaving, still text and bubble, instant
     * letters, no typing reaction, a plain edge, a {@link BarkEmphasis#swell() swell} to 1.5 times for emphasis and both
     * multipliers 1.
     *
     * @param id the emotion's unique id
     * @return a new builder
     * @throws NullPointerException if {@code id} is null
     */
    public static Builder builder(Identifier id) {
        return new Builder(Objects.requireNonNull(id, "id"));
    }

    /**
     * Gives the emotion's id.
     *
     * @return the emotion's unique id
     */
    public Identifier id() {
        return id;
    }

    /**
     * Gives how the bubble appears.
     *
     * @return Barks's own arrival, the fallback when the emotion has a custom arrival
     */
    public BarkArrival arrival() {
        return arrival;
    }

    /**
     * Gives how the bubble goes away.
     *
     * @return Barks's own leaving, the fallback when the emotion has a custom leaving
     */
    public BarkLeaving leaving() {
        return leaving;
    }

    /**
     * Gives the motion of the whole text.
     *
     * @return Barks's own text motion, the fallback when the emotion has a custom text motion
     */
    public BarkTextMotion textMotion() {
        return textMotion;
    }

    /**
     * Gives how each letter appears as it is typed.
     *
     * @return Barks's own letters' arrival, the fallback when the emotion has a custom one
     */
    public BarkLetters letters() {
        return letters;
    }

    /**
     * Gives the motion of the whole bubble while it is shown.
     *
     * @return Barks's own bubble motion, the fallback when the emotion has a custom bubble motion
     */
    public BarkBubbleMotion bubbleMotion() {
        return bubbleMotion;
    }

    /**
     * Gives how the bubble reacts as the line is typed.
     *
     * @return Barks's own typing reaction, the fallback when the emotion has a custom typing reaction
     */
    public BarkTypingReaction typingReaction() {
        return typingReaction;
    }

    /**
     * Gives how words wrapped in {@code <em>} stand out.
     *
     * @return Barks's own emphasis, the fallback when the emotion has a custom emphasis
     */
    public BarkEmphasis emphasis() {
        return emphasis;
    }

    /**
     * Gives the shape of the bubble's outline.
     *
     * @return Barks's own edge, the fallback when the emotion has a custom edge
     */
    public BarkEdge edge() {
        return edge;
    }

    /**
     * Gives the typing speed multiplier.
     *
     * @return the factor applied to the typing speed; above 1 is faster
     */
    public float typingSpeedMultiplier() {
        return typingSpeedMultiplier;
    }

    /**
     * Gives the voice pitch multiplier.
     *
     * @return the factor applied to the voice pitch; above 1 is higher
     */
    public float voicePitchMultiplier() {
        return voicePitchMultiplier;
    }

    /**
     * Gives the mod's move for one part, if the emotion has one. The part's typed getter, such as {@link #textMotion()},
     * still gives Barks's own move, which is the fallback.
     *
     * @param part the part, such as {@link BarkEffect.Kind#TEXT_MOTION}
     * @return the custom move, or empty if the part has only Barks's own move
     * @throws NullPointerException     if {@code part} is null
     * @throws IllegalArgumentException if {@code part} is {@link BarkEffect.Kind#TAG}, which is not a part of an emotion
     */
    public Optional<BarkCustomMove> custom(BarkEffect.Kind part) {
        requirePart(part);
        return Optional.ofNullable(custom.get(part));
    }

    /**
     * Gives this emotion with Barks's own move in every part: a copy with no custom moves, under the same id.
     *
     * @return a copy with no custom moves, or this emotion if it has none
     */
    public BarkEmotion withFallbacks() {
        if (custom.isEmpty()) {
            return this;
        }
        Builder b = toBuilder(id);
        b.custom.clear();
        return b.build();
    }

    /**
     * Starts a builder holding every setting and custom move of this emotion, under a new id.
     *
     * @param id the new emotion's unique id
     * @return a new builder
     * @throws NullPointerException if {@code id} is null
     */
    public Builder toBuilder(Identifier id) {
        Builder b = new Builder(Objects.requireNonNull(id, "id"));
        b.arrival = arrival;
        b.leaving = leaving;
        b.textMotion = textMotion;
        b.letters = letters;
        b.bubbleMotion = bubbleMotion;
        b.typingReaction = typingReaction;
        b.emphasis = emphasis;
        b.edge = edge;
        b.typingSpeedMultiplier = typingSpeedMultiplier;
        b.voicePitchMultiplier = voicePitchMultiplier;
        b.custom.putAll(custom);
        return b;
    }

    /**
     * Compares this emotion with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is an emotion with every field and every custom move equal, the floats compared as
     *     {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkEmotion e
                && id.equals(e.id)
                && arrival.equals(e.arrival)
                && leaving.equals(e.leaving)
                && textMotion.equals(e.textMotion)
                && letters.equals(e.letters)
                && bubbleMotion.equals(e.bubbleMotion)
                && typingReaction.equals(e.typingReaction)
                && emphasis.equals(e.emphasis)
                && edge.equals(e.edge)
                && Float.compare(typingSpeedMultiplier, e.typingSpeedMultiplier) == 0
                && Float.compare(voicePitchMultiplier, e.voicePitchMultiplier) == 0
                && custom.equals(e.custom);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of every field and the custom moves
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, arrival, leaving, textMotion, letters, bubbleMotion, typingReaction, emphasis, edge,
                typingSpeedMultiplier, voicePitchMultiplier, custom);
    }

    /**
     * Describes this emotion for logs: every field, by name, then the custom moves if it has any.
     *
     * @return a string such as {@code BarkEmotion[id=..., arrival=..., ..., custom=[...]]}
     */
    @Override
    public String toString() {
        return "BarkEmotion[id=" + id + ", arrival=" + arrival + ", leaving=" + leaving + ", textMotion=" + textMotion
                + ", letters=" + letters + ", bubbleMotion=" + bubbleMotion + ", typingReaction=" + typingReaction
                + ", emphasis=" + emphasis + ", edge=" + edge + ", typingSpeedMultiplier=" + typingSpeedMultiplier
                + ", voicePitchMultiplier=" + voicePitchMultiplier
                + (custom.isEmpty() ? "" : ", custom=" + custom.values()) + "]";
    }

    private static void requirePart(BarkEffect.Kind part) {
        Objects.requireNonNull(part, "part");
        if (part == BarkEffect.Kind.TAG) {
            throw new IllegalArgumentException("A tag effect goes around words, not in an emotion");
        }
    }

    /** Builds a {@link BarkEmotion}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private final Identifier id;
        private BarkArrival arrival = BarkArrival.fade();
        private BarkLeaving leaving = BarkLeaving.fade();
        private BarkTextMotion textMotion = BarkTextMotion.still();
        private BarkLetters letters = BarkLetters.instant();
        private BarkBubbleMotion bubbleMotion = BarkBubbleMotion.still();
        private BarkTypingReaction typingReaction = BarkTypingReaction.nothing();
        private BarkEmphasis emphasis = BarkEmphasis.swell().size(1.5f);
        private BarkEdge edge = BarkEdge.plain();
        private float typingSpeedMultiplier = 1f;
        private float voicePitchMultiplier = 1f;
        private final EnumMap<BarkEffect.Kind, BarkCustomMove> custom = new EnumMap<>(BarkEffect.Kind.class);

        private Builder(Identifier id) {
            this.id = id;
        }

        /**
         * Sets how the bubble appears.
         *
         * @param arrival the arrival
         * @return this builder
         * @throws NullPointerException if {@code arrival} is null
         */
        public Builder arrive(BarkArrival arrival) {
            this.arrival = Objects.requireNonNull(arrival, "arrival");
            return this;
        }

        /**
         * Sets how the bubble goes away.
         *
         * @param leaving the leaving
         * @return this builder
         * @throws NullPointerException if {@code leaving} is null
         */
        public Builder leave(BarkLeaving leaving) {
            this.leaving = Objects.requireNonNull(leaving, "leaving");
            return this;
        }

        /**
         * Sets the motion of the whole text.
         *
         * @param textMotion the text motion
         * @return this builder
         * @throws NullPointerException if {@code textMotion} is null
         */
        public Builder textMotion(BarkTextMotion textMotion) {
            this.textMotion = Objects.requireNonNull(textMotion, "textMotion");
            return this;
        }

        /**
         * Sets how each letter appears as it is typed.
         *
         * @param letters the letters' arrival
         * @return this builder
         * @throws NullPointerException if {@code letters} is null
         */
        public Builder letters(BarkLetters letters) {
            this.letters = Objects.requireNonNull(letters, "letters");
            return this;
        }

        /**
         * Sets the motion of the whole bubble while it is shown.
         *
         * @param bubbleMotion the bubble motion
         * @return this builder
         * @throws NullPointerException if {@code bubbleMotion} is null
         */
        public Builder bubbleMotion(BarkBubbleMotion bubbleMotion) {
            this.bubbleMotion = Objects.requireNonNull(bubbleMotion, "bubbleMotion");
            return this;
        }

        /**
         * Sets how the bubble reacts as the line is typed.
         *
         * @param typingReaction the typing reaction
         * @return this builder
         * @throws NullPointerException if {@code typingReaction} is null
         */
        public Builder onTyping(BarkTypingReaction typingReaction) {
            this.typingReaction = Objects.requireNonNull(typingReaction, "typingReaction");
            return this;
        }

        /**
         * Sets how words wrapped in {@code <em>} stand out.
         *
         * @param emphasis the emphasis
         * @return this builder
         * @throws NullPointerException if {@code emphasis} is null
         */
        public Builder emphasis(BarkEmphasis emphasis) {
            this.emphasis = Objects.requireNonNull(emphasis, "emphasis");
            return this;
        }

        /**
         * Sets the shape of the bubble's outline.
         *
         * @param edge the edge
         * @return this builder
         * @throws NullPointerException if {@code edge} is null
         */
        public Builder edge(BarkEdge edge) {
            this.edge = Objects.requireNonNull(edge, "edge");
            return this;
        }

        /**
         * Sets the typing speed multiplier.
         *
         * @param multiplier the factor applied to the typing speed; above 1 is faster
         * @return this builder
         * @throws IllegalArgumentException if {@code multiplier} is not a positive finite number
         */
        public Builder typingSpeedMultiplier(float multiplier) {
            if (!(multiplier > 0f) || Float.isInfinite(multiplier)) {
                throw new IllegalArgumentException("typingSpeedMultiplier must be positive: " + multiplier);
            }
            this.typingSpeedMultiplier = multiplier;
            return this;
        }

        /**
         * Sets the voice pitch multiplier.
         *
         * @param multiplier the factor applied to the voice pitch; above 1 is higher
         * @return this builder
         * @throws IllegalArgumentException if {@code multiplier} is not a positive finite number
         */
        public Builder voicePitchMultiplier(float multiplier) {
            if (!(multiplier > 0f) || Float.isInfinite(multiplier)) {
                throw new IllegalArgumentException("voicePitchMultiplier must be positive: " + multiplier);
            }
            this.voicePitchMultiplier = multiplier;
            return this;
        }

        /**
         * Adds a mod's move for one part, beside Barks's own move for that part, which becomes its fallback. It replaces
         * any custom move the builder holds for the same part.
         *
         * @param move the custom move; its {@link BarkCustomMove#kind() kind} names the part
         * @return this builder
         * @throws NullPointerException if {@code move} is null
         */
        public Builder custom(BarkCustomMove move) {
            Objects.requireNonNull(move, "move");
            custom.put(move.kind(), move);
            return this;
        }

        /**
         * Removes the mod's move for one part, leaving Barks's own move there. A part without one is left as it is.
         *
         * @param part the part, such as {@link BarkEffect.Kind#TEXT_MOTION}
         * @return this builder
         * @throws NullPointerException     if {@code part} is null
         * @throws IllegalArgumentException if {@code part} is {@link BarkEffect.Kind#TAG}, which is not a part of an
         *                                  emotion
         */
        public Builder removeCustom(BarkEffect.Kind part) {
            requirePart(part);
            custom.remove(part);
            return this;
        }

        /**
         * Builds the emotion.
         *
         * @return a new emotion
         */
        public BarkEmotion build() {
            return new BarkEmotion(this);
        }
    }
}
