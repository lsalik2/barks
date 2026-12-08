package net.slk.barks.client.motion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.client.BarkBubbleEffect;
import net.slk.barks.api.client.BarkExtras;
import net.slk.barks.api.client.BarkLetterEffect;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.TypingSchedule;
import net.slk.barks.client.effect.BubbleView;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.CustomMoves.Use;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.effect.LetterView;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.TagEffect;
import org.jspecify.annotations.Nullable;

/**
 * What a bubble does over its life: it works out the line's timing once, then fills in the bubble's transform and each
 * glyph's pose for any moment, as the playground's {@code computeFrame} does. Mods' letter effects, the emotion's custom
 * moves and the line's tag effects, are called at the points Barks's own moves are, through one {@link LetterView}, and
 * again for their extras as the renderer draws each letter ({@link #extras}). Mods' bubble effects, the emotion's custom
 * arrival, leaving, bubble motion and typing reaction, are called in place of Barks's own, through one {@link BubbleView}.
 */
public final class LineMotion {
    /** The arrival that replaces the emotion's under reduced motion. */
    private static final BarkArrival REDUCED_ARRIVAL = BarkArrival.fade().ticks(BubbleTimeline.FADE_IN_TICKS);
    /** The line's own text motion under a custom one: still, so only Barks's tags move the glyphs before it. */
    private static final BarkTextMotion STILL = BarkTextMotion.still();

    private final BarkEmotion emotion;
    private final CustomMoves moves;
    private final int showFromReduced;
    private final int n;
    /** When each glyph is typed, in ticks since shown. */
    private final float[] typedAt;
    /** The tags on each glyph. */
    private final List<Set<String>> tags;
    /** Whether each glyph is in an emphasised run. */
    private final boolean[] emphasised;
    /** For an emphasised glyph, when its run's last glyph is typed. */
    private final float[] runEnd;
    private final float[] wordStarts;
    private final float[] letterStarts;
    /** How many words and letters start among the first i glyphs, for each i from 0 to n. */
    private final int[] wordsBefore;
    private final int[] lettersBefore;
    /** Each glyph's code point. */
    private final int[] codePoints;
    /** The usable tag effects on each glyph, outermost first: one shared list for each span, and an empty one for most. */
    private final List<List<Use<BarkLetterEffect>>> tagUses;
    /** Whether any glyph has a usable tag effect. */
    private final boolean anyTagUses;
    /** Whether a mod's letter effect may pose each glyph, as {@link #hasLetterEffects(int)} says. */
    private final boolean[] letterEffects;
    /** Whether a mod's letter effect may pose any glyph. */
    private final boolean anyLetterEffects;
    /** The view every letter effect is handed. */
    private final LetterView view;
    /** The view every bubble effect is handed. */
    private final BubbleView bubbleView;
    // The last frame's letter effects, which draw the extras of the glyphs they posed:
    /** Whether a frame was worked out yet; a reply's never is, as it keeps still. */
    private boolean framed;
    private @Nullable Use<BarkLetterEffect> framedEmphasis;
    private @Nullable Use<BarkLetterEffect> framedText;
    private @Nullable Use<BarkLetterEffect> framedLetters;
    /** Whether Barks's stamp emphasised, so the emphasised glyphs skipped the letters' move. */
    private boolean framedStamp;

    private LineMotion(BarkEmotion emotion, CustomMoves moves, int showFromReduced, float[] typedAt, List<Set<String>> tags,
            boolean[] emphasised, float[] runEnd, float[] wordStarts, float[] letterStarts, int[] wordsBefore,
            int[] lettersBefore, int[] codePoints, List<List<Use<BarkLetterEffect>>> tagUses, boolean anyTagUses) {
        this.emotion = emotion;
        this.moves = moves;
        this.showFromReduced = showFromReduced;
        this.n = typedAt.length;
        this.typedAt = typedAt;
        this.tags = tags;
        this.emphasised = emphasised;
        this.runEnd = runEnd;
        this.wordStarts = wordStarts;
        this.letterStarts = letterStarts;
        this.wordsBefore = wordsBefore;
        this.lettersBefore = lettersBefore;
        this.codePoints = codePoints;
        this.tagUses = tagUses;
        this.anyTagUses = anyTagUses;
        this.view = new LetterView(n);
        this.bubbleView = new BubbleView(wordStarts, letterStarts);
        // A custom text motion or letters may pose every glyph, a custom emphasis the emphasised ones, a tag its own.
        boolean every = moves.textMotion() != null || moves.letters() != null;
        this.letterEffects = new boolean[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            letterEffects[i] = every || !tagUses.get(i).isEmpty() || emphasised[i] && moves.emphasis() != null;
            any |= letterEffects[i];
        }
        this.anyLetterEffects = any;
    }

    /**
     * Works out what a bubble needs once.
     *
     * @param glyphs       the line's glyphs
     * @param schedule     when each glyph is typed, from the start of typing
     * @param emotion      the bubble's emotion
     * @param typingFrom   when typing starts, in ticks since the bubble was shown
     * @param openingTicks how long the arrival opens the bubble before typing starts, in ticks, which is part of
     *                     {@code typingFrom}
     * @param moves        the mods' moves this client can draw for the line, which also find its tag effects
     * @return the motion
     */
    public static LineMotion of(List<? extends Glyph<?>> glyphs, TypingSchedule schedule, BarkEmotion emotion, int typingFrom,
            int openingTicks, CustomMoves moves) {
        int n = glyphs.size();
        float[] typedAt = new float[n];
        float[] runEnd = new float[n];
        boolean[] emphasised = new boolean[n];
        List<Set<String>> tags = new ArrayList<>(n);
        float[] words = new float[n];
        float[] letters = new float[n];
        int[] wordsBefore = new int[n + 1];
        int[] lettersBefore = new int[n + 1];
        int[] codePoints = new int[n];
        List<List<Use<BarkLetterEffect>>> tagUses = new ArrayList<>(n);
        // A span's glyphs share one list of tag effects, so each list is worked out once.
        Map<List<TagEffect>, List<Use<BarkLetterEffect>>> resolved = new IdentityHashMap<>();
        boolean anyTagUses = false;
        int wordCount = 0;
        int letterCount = 0;
        boolean afterSpace = true;
        for (int i = 0; i < n; i++) {
            Glyph<?> glyph = glyphs.get(i);
            typedAt[i] = (float) (typingFrom + schedule.time(i));
            tags.add(glyph.effects());
            codePoints[i] = glyph.codePoint();
            List<Use<BarkLetterEffect>> uses = glyph.tagEffects().isEmpty() ? List.of()
                    : resolved.computeIfAbsent(glyph.tagEffects(), list -> usable(list, moves));
            tagUses.add(uses);
            anyTagUses |= !uses.isEmpty();
            emphasised[i] = glyph.effects().contains(BarkMarkup.EM);
            boolean space = Character.isWhitespace(glyph.codePoint()) || Character.isSpaceChar(glyph.codePoint());
            if (!space) {
                letters[letterCount++] = typedAt[i];
                if (afterSpace) {
                    words[wordCount++] = typedAt[i];
                }
            }
            afterSpace = space;
            wordsBefore[i + 1] = wordCount;
            lettersBefore[i + 1] = letterCount;
        }
        int i = 0;
        while (i < n) {
            if (!emphasised[i]) {
                i++;
                continue;
            }
            int end = i;
            while (end + 1 < n && emphasised[end + 1]) {
                end++;
            }
            for (int k = i; k <= end; k++) {
                runEnd[k] = typedAt[end];
            }
            i = end + 1;
        }
        int showFromReduced = Math.max(0, typingFrom - openingTicks);
        return new LineMotion(emotion, moves, showFromReduced, typedAt, tags, emphasised, runEnd,
                Arrays.copyOf(words, wordCount), Arrays.copyOf(letters, letterCount), wordsBefore, lettersBefore, codePoints,
                tagUses, anyTagUses);
    }

    /** The tag effects of a list this client can draw, in the list's order: outermost first. */
    private static List<Use<BarkLetterEffect>> usable(List<TagEffect> tagEffects, CustomMoves moves) {
        List<Use<BarkLetterEffect>> uses = new ArrayList<>(tagEffects.size());
        for (TagEffect tag : tagEffects) {
            Use<BarkLetterEffect> use = moves.tag(tag);
            if (use != null) {
                uses.add(use);
            }
        }
        return List.copyOf(uses);
    }

    /**
     * Gives the mods' moves the line draws, as worked out when it was shown; its box's custom edge among them
     * ({@link CustomMoves#customEdge}).
     *
     * @return the line's custom moves
     */
    public CustomMoves moves() {
        return moves;
    }

    /**
     * Returns when each word starts.
     *
     * @return the times in ticks since the bubble was shown
     */
    public float[] wordStarts() {
        return wordStarts;
    }

    /**
     * Returns when each letter, any glyph that is not a space, is typed.
     *
     * @return the times in ticks since the bubble was shown
     */
    public float[] letterStarts() {
        return letterStarts;
    }

    /**
     * Tells whether a mod's letter effect may pose any glyph of the line.
     *
     * @return true if the line has a custom text motion, letters or emphasis this client can draw, or a tag effect it can
     */
    public boolean hasLetterEffects() {
        return anyLetterEffects;
    }

    /**
     * Tells whether a mod's letter effect may pose a glyph, so it is drawn on its own, in a colour an effect may change, and
     * its extras are drawn: under a custom text motion or letters every glyph, under a custom emphasis an emphasised one, and
     * a glyph inside a tag effect. It holds whether the effect is switched off or kept still by reduced motion.
     *
     * @param index the glyph's index in the line
     * @return true if an effect may pose it
     */
    public boolean hasLetterEffects(int index) {
        return letterEffects[index];
    }

    /**
     * Gives how long the bubble takes to arrive, as {@link #frame} draws it: a custom arrival's ticks while it runs, else
     * the fallback's, or under reduced motion the short fade's. It falls back once the custom arrival is switched off.
     *
     * @param reducedMotion whether motion is reduced
     * @return the ticks
     */
    public int arrivalTicks(boolean reducedMotion) {
        Use<BarkBubbleEffect> custom = running(moves.arrival(), reducedMotion);
        return custom != null ? custom.ticks() : fallbackArrival(reducedMotion).ticks();
    }

    /** Barks's own arrival: the emotion's, or the short fade under reduced motion. */
    private BarkArrival fallbackArrival(boolean reducedMotion) {
        return reducedMotion ? REDUCED_ARRIVAL : emotion.arrival();
    }

    /**
     * Fills in the bubble's transform and each glyph's pose at one moment, without allocating.
     *
     * @param sinceShown    ticks since the bubble was shown, with the partial tick
     * @param leave         how far the bubble has left, 0 to 1, 0 if it has not started
     * @param quick         whether it is leaving quickly, as a plain fade
     * @param reducedMotion whether motion is reduced
     * @param seed          the bubble's random seed
     * @param tr            the transform to fill
     * @param poses         one pose per glyph to fill
     * @return how many glyphs are showing
     */
    public int frame(float sinceShown, float leave, boolean quick, boolean reducedMotion, int seed, BubbleTransform tr,
            GlyphPose[] poses) {
        return frame(sinceShown, sinceShown, n, leave, quick, reducedMotion, seed, tr, poses);
    }

    /**
     * Fills in the bubble's transform and each glyph's pose at one moment, as {@link #frame(float, float, boolean, boolean,
     * int, BubbleTransform, GlyphPose[])} does, for a line whose typing was held back, as a scene's may be: paused, waiting
     * at its marker, or cut. The bubble arrives, moves and leaves by the time since it showed; its glyphs show, move and
     * are reacted to by the line's own clock, which stands still during a pause, and no more than {@code typed} of them show.
     *
     * <p>The mods' letter effects run where Barks's own moves do, in {@link net.slk.barks.api.client.BarkLetterEffect}'s
     * order: a custom emphasis in place of Barks's, then each showing glyph's text motion, a custom one after Barks's tags,
     * its tag effects outermost first, and custom letters in place of Barks's way of appearing. The mods' bubble effects
     * run in place of Barks's own, in {@link BarkBubbleEffect}'s order: a custom arrival for its ticks, bubble motion,
     * typing reaction, and leaving, unless the bubble leaves quickly. Under reduced motion only those that handle it run.
     * One that throws is switched off, so the rest of the frame skips it and the next draws its fallback.
     *
     * @param sinceShown    ticks since the bubble was shown, with the partial tick
     * @param lineTicks     ticks since the bubble was shown on the line's own clock, with the partial tick
     * @param typed         how many glyphs have typed, from the first, at most
     * @param leave         how far the bubble has left, 0 to 1, 0 if it has not started
     * @param quick         whether it is leaving quickly, as a plain fade
     * @param reducedMotion whether motion is reduced
     * @param seed          the bubble's random seed
     * @param tr            the transform to fill
     * @param poses         one pose per glyph to fill
     * @return how many glyphs are showing
     */
    public int frame(float sinceShown, float lineTicks, int typed, float leave, boolean quick, boolean reducedMotion, int seed,
            BubbleTransform tr, GlyphPose[] poses) {
        int limit = Math.clamp(typed, 0, n);
        BarkEmphasis emphasis = emotion.emphasis();
        Use<BarkLetterEffect> customEmphasis = running(moves.emphasis(), reducedMotion);
        Use<BarkLetterEffect> customText = running(moves.textMotion(), reducedMotion);
        Use<BarkLetterEffect> customLetters = running(moves.letters(), reducedMotion);
        boolean stamp = customEmphasis == null && emphasis.move() == BarkEmphasis.Move.STAMP;
        boolean emphasising = customEmphasis != null || emphasis.move() != BarkEmphasis.Move.NOTHING;
        framed = true;
        framedEmphasis = customEmphasis;
        framedText = customText;
        framedLetters = customLetters;
        framedStamp = stamp;
        tr.reset();
        view.frame(lineTicks, leave, seed, reducedMotion);
        float jolt = 0;
        int showing = 0;
        for (int i = 0; i < n; i++) {
            GlyphPose pose = poses[i];
            pose.reset();
            if (!shows(i, limit, sinceShown, lineTicks, reducedMotion)) {
                continue;
            }
            showing++;
            if (emphasised[i] && emphasising) {
                if (customEmphasis != null) {
                    pose(customEmphasis, i, lineTicks, pose);
                } else {
                    jolt = Math.max(jolt, GlyphMoves.emphasise(pose, emphasis, lineTicks - typedAt[i], lineTicks, runEnd[i],
                            reducedMotion));
                }
            }
        }
        jolt = Math.max(jolt, view.jolt());
        bubbleView.frame(tr, sinceShown, lineTicks, wordsBefore[limit], lettersBefore[limit], leave, seed, reducedMotion);
        Use<BarkBubbleEffect> customArrival = running(moves.arrival(), reducedMotion);
        if (customArrival != null) {
            if (sinceShown < customArrival.ticks()) {
                pose(customArrival, Easing.c01(sinceShown / customArrival.ticks()), false);
            }
        } else {
            BarkArrival arrival = fallbackArrival(reducedMotion);
            if (sinceShown < arrival.ticks()) {
                BubbleMoves.arrive(tr, arrival, sinceShown, seed);
            }
        }
        Use<BarkBubbleEffect> customMotion = running(moves.bubbleMotion(), reducedMotion);
        if (customMotion != null) {
            pose(customMotion, 0, false);
        } else if (!reducedMotion) {
            BubbleMoves.move(tr, emotion.bubbleMotion(), sinceShown, seed);
        }
        Use<BarkBubbleEffect> customReaction = running(moves.typingReaction(), reducedMotion);
        if (customReaction != null) {
            pose(customReaction, 0, true);
        } else if (!reducedMotion) {
            BubbleMoves.react(tr, emotion.typingReaction(), lineTicks, wordStarts, wordsBefore[limit], letterStarts,
                    lettersBefore[limit]);
        }
        if (!reducedMotion) {
            tr.dy += jolt;
        }
        if (leave > 0) {
            // A quick leave always fades: it isn't the emotion's leaving, custom or not.
            Use<BarkBubbleEffect> customLeaving = quick ? null : running(moves.leaving(), reducedMotion);
            if (customLeaving != null) {
                pose(customLeaving, leave, false);
            } else if (quick || reducedMotion) {
                tr.alpha *= 1 - leave;
            } else {
                BubbleMoves.leave(tr, emotion.leaving(), leave);
            }
        }
        if (reducedMotion && customText == null && customLetters == null && !anyTagUses) {
            return showing;
        }
        BarkTextMotion lineMotion = customText != null ? STILL : emotion.textMotion();
        for (int i = 0; i < limit; i++) {
            if (!shows(i, limit, sinceShown, lineTicks, reducedMotion)) {
                continue;
            }
            GlyphPose pose = poses[i];
            if (!reducedMotion) {
                GlyphMoves.text(pose, lineMotion, tags.get(i), i, n, lineTicks, typedAt[i], seed);
            }
            if (customText != null) {
                pose(customText, i, lineTicks, pose);
            }
            List<Use<BarkLetterEffect>> uses = tagUses.get(i);
            for (int k = 0; k < uses.size(); k++) {
                Use<BarkLetterEffect> use = uses.get(k);
                // The guard comes first: a switched-off effect's code is never called, not even to ask about reduced motion.
                if (use.runs(reducedMotion)) {
                    pose(use, i, lineTicks, pose);
                }
            }
            if (!(emphasised[i] && stamp)) {
                if (customLetters != null) {
                    pose(customLetters, i, lineTicks, pose);
                } else if (!reducedMotion) {
                    GlyphMoves.appear(pose, emotion.letters(), lineTicks - typedAt[i]);
                }
            }
        }
        // A letter effect after the emphasis may jolt further; the bubble drops by the largest jolt of the frame.
        if (!reducedMotion && view.jolt() > jolt) {
            tr.dy += view.jolt() - jolt;
        }
        return showing;
    }

    /**
     * Calls each letter effect that posed a glyph in the last frame to draw its extras around it, in the order they posed
     * it, before the renderer draws any of the line's letters: the letter's pose may be read but not changed, as every
     * setter throws. An effect that throws is switched off, as when it poses. A line whose frame was never worked out, as
     * a reply's isn't, draws none. It allocates nothing.
     *
     * @param index  the glyph's index in the line, one that showed in the last frame
     * @param pose   its pose in that frame
     * @param extras what draws the extras, bound to the glyph
     */
    public void extras(int index, GlyphPose pose, BarkExtras extras) {
        if (!framed || !letterEffects[index]) {
            return;
        }
        float lineTicks = view.ticks();
        float sinceTyped = lineTicks - typedAt[index];
        view.letter(index, codePoints[index], sinceTyped, emphasised[index] ? lineTicks - runEnd[index] : sinceTyped, pose);
        view.drawingExtras(true);
        if (emphasised[index] && framedEmphasis != null) {
            extras(framedEmphasis, extras);
        }
        if (framedText != null) {
            extras(framedText, extras);
        }
        List<Use<BarkLetterEffect>> uses = tagUses.get(index);
        for (int k = 0; k < uses.size(); k++) {
            Use<BarkLetterEffect> use = uses.get(k);
            if (use.runs(view.reducedMotion())) {
                extras(use, extras);
            }
        }
        if (framedLetters != null && !(emphasised[index] && framedStamp)) {
            extras(framedLetters, extras);
        }
        view.drawingExtras(false);
    }

    /** Calls an effect to draw the extras of the letter the view is on, unless it is off; one that throws is switched off. */
    private void extras(Use<BarkLetterEffect> use, BarkExtras extras) {
        if (!EffectGuard.on(use.id())) {
            return;
        }
        view.use(use.settings());
        try {
            use.effect().extras(view, extras);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatalExceptOverflow(e);
            EffectGuard.failed(use.id(), e);
        }
    }

    /** Whether glyph {@code i} shows: typed by the line's clock, or under reduced motion once the bubble has opened. */
    private boolean shows(int i, int limit, float sinceShown, float lineTicks, boolean reducedMotion) {
        return i < limit && (reducedMotion ? sinceShown >= showFromReduced : lineTicks >= typedAt[i]);
    }

    /**
     * The use, if it runs this frame ({@link Use#runs}): it is on, and motion isn't reduced or it handles reduced motion.
     * The guard comes first, so a switched-off effect is never asked.
     */
    private static <E> @Nullable Use<E> running(@Nullable Use<E> use, boolean reducedMotion) {
        return use != null && use.runs(reducedMotion) ? use : null;
    }

    /**
     * Calls an effect to pose glyph {@code i}, unless it is off. One that throws, or passes a value its letter refuses, is
     * switched off, so the rest of this frame skips it and the next draws its fallback.
     */
    private void pose(Use<BarkLetterEffect> use, int i, float lineTicks, GlyphPose pose) {
        if (!EffectGuard.on(use.id())) {
            return;
        }
        float sinceTyped = lineTicks - typedAt[i];
        view.letter(i, codePoints[i], sinceTyped, emphasised[i] ? lineTicks - runEnd[i] : sinceTyped, pose);
        view.use(use.settings());
        try {
            use.effect().pose(view);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatalExceptOverflow(e);
            EffectGuard.failed(use.id(), e);
        }
    }

    /**
     * Calls a bubble effect to pose the bubble, unless it is off. One that throws, or passes a value the bubble refuses, is
     * switched off, so the next frame draws its fallback.
     *
     * @param progress  how far along an arrival or a leaving is, 0 to 1, or 0 for any other kind
     * @param lineClock whether the effect's time is the line's clock, as a typing reaction's is
     */
    private void pose(Use<BarkBubbleEffect> use, float progress, boolean lineClock) {
        if (!EffectGuard.on(use.id())) {
            return;
        }
        bubbleView.use(use.settings(), progress, lineClock);
        try {
            use.effect().pose(bubbleView);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatalExceptOverflow(e);
            EffectGuard.failed(use.id(), e);
        }
    }
}
