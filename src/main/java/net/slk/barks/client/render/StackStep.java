package net.slk.barks.client.render;

import net.slk.barks.client.motion.Easing;
import net.slk.barks.client.render.BubbleRenderer.Kept;
import net.slk.barks.client.style.BubbleBox;

/**
 * How a speaker's stack steps back: each bubble above the newest is drawn smaller and fainter than the one below it, at
 * {@link #SIZE} of its size and {@link #STRENGTH} of its strength for each step up, its box, text and pictures alike. The
 * stepping stops at {@link #MAX_STEPS}, so every bubble higher up stays at that size and strength, and a player who shows
 * ten bubbles still sees them all. A bubble's age is its place among its speaker's bubbles drawn, the newest 0; a reply is
 * none of them, and never steps back.
 *
 * <p>When its place changes, as a new line arrives under it, a bubble eases to its new size and strength over the newest
 * bubble's arrival ({@link #step}), and snaps under reduced motion. When the speaker's name tab moves to another bubble,
 * as a new line takes it, the tab goes onto it whole, its name with it, and that box widens to hold it the same way, while
 * the box it left narrows back to its own width ({@link #easeTab}).
 *
 * <p>A step's strength never counts towards whether an item picture shows ({@link ItemPictures#shows}): a picture in an
 * older bubble shows just as it would in the newest, so only its shape, the distance or a nearer speaker's bubble hides
 * it, as they would anyway. Through blocks a picture is its item's sprite, which fades as a letter does, so there it steps
 * back with its letters ({@link BubbleRenderer#sprites}).
 */
public final class StackStep {
    /** How much smaller each step up the stack draws a bubble. */
    public static final float SIZE = 0.9f;
    /** How much fainter each step up the stack draws a bubble. */
    public static final float STRENGTH = 0.72f;
    /** The steps a bubble steps back at most: every bubble from this far above the newest on is drawn alike. */
    public static final int MAX_STEPS = 2;

    private StackStep() {}

    /**
     * Returns the size a bubble's place in its stack draws it at, as a factor on its shape's scale.
     *
     * @param age its place among its speaker's bubbles drawn, the newest 0
     * @return {@link #SIZE} to the power of its age, at most {@link #MAX_STEPS}
     */
    public static float size(int age) {
        return (float) Math.pow(SIZE, steps(age));
    }

    /**
     * Returns the strength a bubble's place in its stack draws it at, as a factor on its opacity.
     *
     * @param age its place among its speaker's bubbles drawn, the newest 0
     * @return {@link #STRENGTH} to the power of its age, at most {@link #MAX_STEPS}
     */
    public static float strength(int age) {
        return (float) Math.pow(STRENGTH, steps(age));
    }

    private static int steps(int age) {
        return Math.clamp(age, 0, MAX_STEPS);
    }

    /**
     * Returns a value easing from one step to the next: fast at first, settling at {@code to} once the arrival is over.
     *
     * @param from          the value as the ease began
     * @param to            the value it eases to
     * @param elapsedTicks  the ticks since it began, with the partial tick
     * @param arrivalTicks  how long it takes: the newest bubble's arrival, in ticks
     * @param reducedMotion whether motion is reduced, which snaps it to {@code to}
     * @return the value now
     */
    public static float ease(float from, float to, float elapsedTicks, int arrivalTicks, boolean reducedMotion) {
        if (reducedMotion || arrivalTicks <= 0 || elapsedTicks >= arrivalTicks) {
            return to;
        }
        return Easing.lerp(from, to, Easing.outCubic(elapsedTicks / arrivalTicks));
    }

    /**
     * Steps a speaker's bubble back for its place among the speaker's bubbles drawn this frame: eases its size and
     * strength to its age's over the newest bubble's arrival, from when the change began ({@link #changedAt}). A bubble
     * first drawn stands at its age's at once.
     *
     * @param bubble        the bubble, which keeps its eased size and strength
     * @param age           its index among the speaker's bubbles drawn so far this frame, the newest 0
     * @param newest        the speaker's newest bubble drawn this frame, moved for this frame: this one, at age 0
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps it
     */
    static void step(Kept bubble, int age, Kept newest, double time, boolean reducedMotion) {
        int ticks = BubbleRenderer.arrivalTicks(newest.source, reducedMotion);
        int newestLine = newest.source.payload().lineId();
        double changedAt = changedAt(time, newestIsNew(newestLine, bubble.stepNewest), newest.sinceShown, ticks);
        bubble.stepNewest = newestLine;
        bubble.stepSize.towards(size(age), time, changedAt, ticks, reducedMotion);
        bubble.stepStrength.towards(strength(age), time, changedAt, ticks, reducedMotion);
    }

    /**
     * Returns whether the speaker's newest bubble drawn is new to a bubble: a later line than the newest it last saw, as
     * line ids rise as lines start. An older line that is the newest again, once a newer one left, is not new.
     *
     * @param newestLine the line id of the speaker's newest bubble drawn this frame
     * @param seenNewest the line id of the newest the bubble saw when it last stepped back; -1 before it first did
     * @return whether it is new
     */
    static boolean newestIsNew(int newestLine, int seenNewest) {
        return newestLine > seenNewest;
    }

    /**
     * Returns when a change of a bubble's step counts from. One that comes with a new line, on the first frame the
     * speaker's newest bubble drawn is a later line than the bubble last saw as the newest ({@link #newestIsNew}), while
     * that line is still arriving, counts from when it showed: the step then eases as the line arrives, and how far it has
     * come hangs on the clock alone. Any other, as when a bubble below drops out partway through the newest's arrival, or
     * the newest leaves while the one below it is still arriving, counts from now, so the step eases from where it is
     * rather than jumping ahead.
     *
     * @param time             now, on the bubbles' clock, in ticks with the partial tick
     * @param newestIsNew      whether the speaker's newest bubble drawn is new to the bubble this frame
     * @param newestSinceShown the ticks since the newest showed, with the partial tick
     * @param arrivalTicks     the newest's arrival, in ticks
     * @return the moment, on the same clock
     */
    static double changedAt(double time, boolean newestIsNew, float newestSinceShown, int arrivalTicks) {
        return newestIsNew && newestSinceShown >= 0 && newestSinceShown < arrivalTicks ? time - newestSinceShown : time;
    }

    /**
     * Eases how far a bubble's box has widened to hold its speaker's name tab ({@link BubbleBox#tabWiden}): from 0 as the
     * bubble takes the tab, over the newest bubble's arrival from now, and back to 0 once the tab moves off it, so its box
     * narrows back to its own width over the same time. The tab itself, with its name and its room, goes onto the bubble
     * whole at once and leaves it at once. A bubble first drawn carrying the tab holds it all the way at once.
     *
     * @param bubble        the bubble, which keeps how far it has widened
     * @param carries       whether the bubble carries the tab this frame
     * @param newest        the speaker's newest bubble drawn this frame
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps it
     */
    static void easeTab(Kept bubble, boolean carries, Kept newest, double time, boolean reducedMotion) {
        bubble.tabWiden.towards(carries ? 1f : 0f, time, time, BubbleRenderer.arrivalTicks(newest.source, reducedMotion),
                reducedMotion);
    }

    /**
     * A bubble's value that eases to each new target from wherever it is, over the ticks given when the target changes:
     * its size or strength as its place in the stack changes, or how far its box has widened for its speaker's name tab. It
     * starts at its first target, so a bubble first drawn stands where its place puts it at once. It allocates nothing, so a
     * bubble keeps its own for as long as it lives.
     */
    static final class Eased {
        private float from;
        private float to;
        private float value = 1f;
        /** When the ease to {@link #to} counts from, on the bubbles' clock, in ticks; NaN before any. */
        private double since = Double.NaN;
        /** How long the ease to {@link #to} takes, in ticks: the newest bubble's arrival as it began. */
        private int ticks;

        /**
         * Returns the value at a moment, easing to a target: a new target starts a new ease from the value it has now,
         * over the arrival given, counted from {@code changedAt}; the same target carries on with the ease under way.
         *
         * @param target        the value its place asks for now
         * @param time          now, on the bubbles' clock, in ticks with the partial tick
         * @param changedAt     when a new target's ease counts from, on the same clock: now, or the moment the change began,
         *                      such as when the newest bubble showed, so how far it has run hangs on the clock alone
         * @param arrivalTicks  how long a new ease takes: the speaker's newest bubble's arrival, in ticks
         * @param reducedMotion whether motion is reduced, which snaps it to its target
         * @return the value now
         */
        float towards(float target, double time, double changedAt, int arrivalTicks, boolean reducedMotion) {
            if (Double.isNaN(since)) {
                from = target;
                to = target;
                since = changedAt;
                ticks = arrivalTicks;
            } else if (target != to) {
                from = value;
                to = target;
                since = changedAt;
                ticks = arrivalTicks;
            }
            value = ease(from, to, (float) (time - since), ticks, reducedMotion);
            return value;
        }

        /**
         * Returns the value as it was last worked out.
         *
         * @return the value; 1 before its first target, so a bubble read before it is eased is drawn whole
         */
        float value() {
            return value;
        }
    }
}
