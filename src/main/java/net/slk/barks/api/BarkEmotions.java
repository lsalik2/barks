package net.slk.barks.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.data.Definitions;

/** The emotion registry and Barks' built-in emotions. */
public final class BarkEmotions {
    private static final Map<Identifier, BarkEmotion> REGISTRY = new ConcurrentHashMap<>();

    /** Neutral: a fading bubble, still text and normal pacing. */
    public static final BarkEmotion NEUTRAL = builtIn("neutral", b -> b);
    /** A pop-in, waving text, bobbing puffy bubble, hopping on each word and a slightly higher voice. */
    public static final BarkEmotion HAPPY = builtIn("happy", b -> b
            .arrive(BarkArrival.pop().overshoot(0.15f))
            .leave(BarkLeaving.popOut())
            .textMotion(BarkTextMotion.wave())
            .letters(BarkLetters.pop())
            .bubbleMotion(BarkBubbleMotion.bob())
            .onTyping(BarkTypingReaction.hopEachWord())
            .emphasis(BarkEmphasis.stretch())
            .edge(BarkEdge.puffy())
            .voicePitchMultiplier(1.1f));
    /** A bursting spiky bubble with shaking text and slammed letters, a bit faster and lower. */
    public static final BarkEmotion ANGRY = builtIn("angry", b -> b
            .arrive(BarkArrival.burst())
            .leave(BarkLeaving.fade().ticks(6))
            .textMotion(BarkTextMotion.shake())
            .letters(BarkLetters.slam())
            .onTyping(BarkTypingReaction.joltEachWord().amount(1.5f))
            .emphasis(BarkEmphasis.stamp())
            .edge(BarkEdge.spiky())
            .typingSpeedMultiplier(1.1f)
            .voicePitchMultiplier(0.8f));
    /** A slow fade-in, drooping text and a sinking droopy bubble, slow and low. */
    public static final BarkEmotion SAD = builtIn("sad", b -> b
            .arrive(BarkArrival.fade().ticks(12))
            .leave(BarkLeaving.sink())
            .textMotion(BarkTextMotion.droop())
            .letters(BarkLetters.fade().ticks(6))
            .bubbleMotion(BarkBubbleMotion.sink())
            .emphasis(BarkEmphasis.stretch().width(1.3f).typingSpeed(0.3f).holdTicks(30).snapBack(0f))
            .edge(BarkEdge.droopy())
            .typingSpeedMultiplier(0.6f)
            .voicePitchMultiplier(0.85f));
    /** A jelly-like wobbly bubble with shivering text, fast and high. */
    public static final BarkEmotion SCARED = builtIn("scared", b -> b
            .arrive(BarkArrival.jelly().ticks(10).squash(0.25f).wobbles(3))
            .leave(BarkLeaving.shrink().ticks(5))
            .textMotion(BarkTextMotion.shiver())
            .bubbleMotion(BarkBubbleMotion.shiver().amount(0.4f))
            .emphasis(BarkEmphasis.stretch().width(1.4f))
            .edge(BarkEdge.wobbly())
            .typingSpeedMultiplier(1.4f)
            .voicePitchMultiplier(1.2f));
    /** A big pop-in with a spiky outline and a high voice. */
    public static final BarkEmotion SURPRISED = builtIn("surprised", b -> b
            .arrive(BarkArrival.pop().startSize(0.4f).overshoot(0.35f))
            .letters(BarkLetters.pop().overshoot(0.6f))
            .emphasis(BarkEmphasis.swell().size(2.2f))
            .edge(BarkEdge.spiky().size(3).gap(9).flicker(false))
            .voicePitchMultiplier(1.25f));
    /** A dropping bubble with hopping text and a puffy edge, quick and bright. */
    public static final BarkEmotion EXCITED = builtIn("excited", b -> b
            .arrive(BarkArrival.drop())
            .leave(BarkLeaving.popOut())
            .textMotion(BarkTextMotion.hop())
            .letters(BarkLetters.drop().ticks(4).distance(5f))
            .onTyping(BarkTypingReaction.hopEachLetter())
            .emphasis(BarkEmphasis.swell().size(2f))
            .edge(BarkEdge.puffy())
            .typingSpeedMultiplier(1.3f)
            .voicePitchMultiplier(1.15f));
    /** A slow unfolding bubble that breathes, with lazily wobbling text, slow and low. */
    public static final BarkEmotion SLEEPY = builtIn("sleepy", b -> b
            .arrive(BarkArrival.unfold().ticks(14).overshoot(0f))
            .leave(BarkLeaving.deflate().ticks(14))
            .textMotion(BarkTextMotion.wobble().size(0.75f).speed(0.25f))
            .letters(BarkLetters.fade().ticks(8))
            .bubbleMotion(BarkBubbleMotion.breathe().amount(0.04f).speed(0.25f))
            .emphasis(BarkEmphasis.swell().size(1.3f).typingSpeed(0.25f))
            .typingSpeedMultiplier(0.5f)
            .voicePitchMultiplier(0.9f));
    /** A jelly-like bubble that bobs and floats away, with wobbling text and a wobbly edge. */
    public static final BarkEmotion DIZZY = builtIn("dizzy", b -> b
            .arrive(BarkArrival.jelly().ticks(16).squash(0.4f).wobbles(3))
            .leave(BarkLeaving.floatAway())
            .textMotion(BarkTextMotion.wobble().size(1.25f).speed(0.6f))
            .letters(BarkLetters.slide().ticks(5).distance(4f))
            .bubbleMotion(BarkBubbleMotion.bob().amount(1.5f).speed(0.3f))
            .emphasis(BarkEmphasis.stretch().width(1.5f))
            .edge(BarkEdge.wobbly().speed(0.5f))
            .typingSpeedMultiplier(0.9f));

    private BarkEmotions() {}

    private static BarkEmotion builtIn(String path, UnaryOperator<BarkEmotion.Builder> configure) {
        Identifier id = Identifier.fromNamespaceAndPath(Barks.MOD_ID, path);
        return register(configure.apply(BarkEmotion.builder(id)).build());
    }

    /**
     * Registers an emotion so barks can refer to it by id.
     *
     * @param emotion the emotion to add
     * @return {@code emotion}, for assigning to a constant
     * @throws IllegalArgumentException if an emotion with the same id is already registered
     * @throws NullPointerException     if {@code emotion} is null
     */
    public static BarkEmotion register(BarkEmotion emotion) {
        if (REGISTRY.putIfAbsent(emotion.id(), emotion) != null) {
            throw new IllegalArgumentException("Bark emotion already registered: " + emotion.id());
        }
        return emotion;
    }

    /**
     * Looks up an emotion. The current definitions answer first: on a client they are what the server sent, and on a server
     * the emotions of the loaded data files. Emotions registered in Java answer when no file defines the id,
     * so a data pack can replace a registered emotion. Registering an emotion on the server alone is enough: the server
     * sends each client every emotion it has that isn't one of Barks' built-ins, registered in Java or defined by a file,
     * and a built-in too when a file overrides it.
     *
     * @param id the emotion id
     * @return the emotion, or empty if none is defined or registered under {@code id}
     */
    public static Optional<BarkEmotion> get(Identifier id) {
        Optional<BarkEmotion> sent = Definitions.receivedEmotion(id);
        if (sent.isPresent()) {
            return sent;
        }
        BarkEmotion defined = Definitions.current().emotions().get(id);
        return defined != null ? Optional.of(defined) : Optional.ofNullable(REGISTRY.get(id));
    }

    /**
     * Returns every emotion registered in Java, Barks' own included. Emotions that data files define are not in it.
     *
     * @return a snapshot of the registered emotions
     */
    public static Collection<BarkEmotion> all() {
        return Set.copyOf(REGISTRY.values());
    }
}
