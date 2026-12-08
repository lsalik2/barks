package net.slk.barks.client;

import java.util.Arrays;
import net.slk.barks.client.motion.SceneMotion;
import net.slk.barks.core.timing.BarkTiming;

/**
 * One bubble's life on the client clock: it shows (with the thinking dots) at {@code start}, may open before typing, types,
 * holds, lingers for {@link BarkTiming#LINGER_TICKS} and is gone, leaving over the last {@code leaveTicks}. It may end
 * early, leaving sooner.
 *
 * <p>A scene's line may also pause, behind the thinking dots, which moves every later time by the pause; be cut, which stops
 * its typing where it is and holds from there; be stilled, which stops its typing and any pause where they are and holds
 * from there; wait at its {@code <cut>} marker for the cut; and be knocked aside, which cuts it and has it gone once the knock
 * is over. A flinch, or a knock, also says which way the bubble is pushed. A bubble none of this happens to keeps the times
 * it was shown with ({@link #plain()}).
 *
 * <p>A line that asks a set of replies is kept while they show: it holds, however long that is, until it is released, and
 * then leaves quickly ({@link #keep}).
 */
public final class BubbleTimeline {
    /** How long a new bubble takes to fade in, with reduced motion. */
    public static final int FADE_IN_TICKS = 3;
    /** How long a bubble takes to leave with reduced motion. */
    public static final int FADE_OUT_TICKS = 10;
    /** How long an interrupted bubble, or one pushed past the per-speaker limit, takes to leave. */
    public static final int FAST_FADE_TICKS = 4;
    /** How long a scene's aside lingers after its turn, instead of {@link BarkTiming#LINGER_TICKS}: it is small and quick. */
    public static final int ASIDE_LINGER_TICKS = 20;
    /** A moment that hasn't come. */
    private static final long NEVER = Long.MIN_VALUE;
    private static final long[] NO_PAUSES = new long[0];

    private final long start;
    private final int thinking;
    private final int opening;
    private final int typing;
    private final int hold;
    private final int leaveTicks;
    private final int linger;
    private boolean endedEarly;
    private boolean quick;
    private long earlyStart;
    private long earlyEnd;
    /** Each pause's first tick and the tick it ends at, in order, in pairs; never overlapping. */
    private long[] pauses = NO_PAUSES;
    private int pauseCount;
    /** The typing tick a line waits at for its cut, or -1. */
    private int waitAt = -1;
    /** When typing was cut or stilled, or {@link #NEVER}. */
    private long stoppedAt = NEVER;
    /** The ticks into typing it stopped at. */
    private float stoppedTyping;
    private boolean cut;
    /** Whether it was stilled during a pause, so the dots stay. */
    private boolean stillPaused;
    private long flinchedAt = NEVER;
    private long knockedAt = NEVER;
    private float away = -1;
    /** Whether it was kept as its replies show, so its only end is an early one ({@link #keep}). */
    private boolean kept;

    /**
     * Creates a timeline that lingers for {@link BarkTiming#LINGER_TICKS}.
     *
     * @param start      the client tick the bubble shows at
     * @param thinking   the thinking pause before typing, in ticks
     * @param opening    the ticks the arrival opens the bubble for before typing starts, after the thinking
     * @param typing     the typing time, in ticks
     * @param hold       the hold after typing, in ticks
     * @param leaveTicks how long the bubble takes to leave, in ticks
     */
    public BubbleTimeline(long start, int thinking, int opening, int typing, int hold, int leaveTicks) {
        this(start, thinking, opening, typing, hold, leaveTicks, BarkTiming.LINGER_TICKS);
    }

    /**
     * Creates a timeline.
     *
     * @param start      the client tick the bubble shows at
     * @param thinking   the thinking pause before typing, in ticks
     * @param opening    the ticks the arrival opens the bubble for before typing starts, after the thinking
     * @param typing     the typing time, in ticks
     * @param hold       the hold after typing, in ticks
     * @param leaveTicks how long the bubble takes to leave, in ticks
     * @param linger     how long the bubble lingers after its turn, in ticks
     */
    public BubbleTimeline(long start, int thinking, int opening, int typing, int hold, int leaveTicks, int linger) {
        this.start = start;
        this.thinking = Math.max(0, thinking);
        this.opening = Math.max(0, opening);
        this.typing = Math.max(0, typing);
        this.hold = Math.max(0, hold);
        this.leaveTicks = Math.max(1, leaveTicks);
        this.linger = Math.max(0, linger);
    }

    /** The client tick the bubble shows at. */
    public long start() {
        return start;
    }

    /** The client tick typing starts at, after the thinking pause and the arrival's opening, and any pause before it. */
    public long typingStart() {
        return later(start + thinking + opening);
    }

    /**
     * Returns the client tick the line's text starts to show, which is when the chat copy and the voice start too: when
     * typing starts, or with reduced motion when the thinking pause ends, since the whole line then shows at once and no
     * opening plays first.
     *
     * @param reducedMotion whether motion is reduced
     * @return the client tick
     */
    public long textStart(boolean reducedMotion) {
        return reducedMotion ? later(start + thinking) : typingStart();
    }

    /**
     * The client tick the line finishes typing at: as shown, moved by its pauses and, for a line that waits at its marker,
     * by the wait it gives up on; or when it was cut or stilled.
     */
    public long typingEnd() {
        return stopped() ? stoppedAt : later(start + thinking + opening + typing + waitShift());
    }

    /** The client tick the line's turn ends at: thinking, opening, typing and hold, or the hold from a cut or a still. */
    public long turnEnd() {
        return stopped() ? stoppedAt + hold : later(start + thinking + opening + typing + waitShift() + hold);
    }

    /**
     * The client tick the bubble is gone at, unless it ends early: the turn plus the linger, or the end of its knock. A kept
     * bubble has no end of its own ({@link Long#MAX_VALUE}): it ends when it is released.
     */
    public long lifeEnd() {
        if (knocked()) {
            return knockedAt + SceneMotion.KNOCK_TICKS;
        }
        return kept ? Long.MAX_VALUE : turnEnd() + linger;
    }

    /**
     * Keeps the bubble as the replies its line asks show: it holds, past its turn's end, and neither lingers nor leaves until
     * it is {@linkplain #release released}. A bubble already ending early leaves as it was, and a knock still ends it.
     *
     * @param now the current client tick
     */
    public void keep(long now) {
        kept = true;
    }

    /**
     * Releases a kept bubble as its replies close: it ends early from now, quickly ({@link #FAST_FADE_TICKS}), as the next
     * line takes its place. A bubble that isn't kept is left as it is.
     *
     * @param now the current client tick
     */
    public void release(long now) {
        if (kept) {
            endEarly(now, true);
        }
    }

    /**
     * Whether nothing has changed the bubble's timing since it showed: no pause, no wait at a marker, no cut and no still.
     * Its typing then follows the clock, as an ordinary line's does.
     */
    public boolean plain() {
        return pauseCount == 0 && waitAt < 0 && !stopped();
    }

    /**
     * Pauses the line from now: its typed text hides behind the thinking dots, and every later time moves by the pause. A
     * pause that comes while one is on adds to it; one after a cut or a still is ignored.
     *
     * @param now   the current client tick
     * @param ticks how long it pauses for
     */
    public void pause(long now, int ticks) {
        if (stopped() || ticks <= 0) {
            return;
        }
        if (pauseCount > 0 && now < pauses[2 * pauseCount - 1]) {
            pauses[2 * pauseCount - 1] += ticks;
            return;
        }
        if (2 * pauseCount == pauses.length) {
            pauses = Arrays.copyOf(pauses, Math.max(2, 2 * pauses.length));
        }
        pauses[2 * pauseCount] = now;
        pauses[2 * pauseCount + 1] = now + ticks;
        pauseCount++;
    }

    /**
     * Has a line that is cut at its {@code <cut>} marker wait there: once its typing gets to the marker, it types no further
     * until the cut comes. If the cut never comes, it gives up at its own typing end and types the rest, every later time
     * moved by the wait.
     *
     * @param typingTick the tick into typing that typing gets to the marker at
     */
    public void waitAt(int typingTick) {
        waitAt = typingTick < typing ? Math.max(0, typingTick) : -1;
    }

    /**
     * Cuts the line now: its typing stops where it is, and it holds from now, then lingers and leaves as usual. A line that
     * waits at its marker, and hasn't given up waiting, stops at the marker, even if its typing hasn't got there yet: what is
     * left before the marker shows at once. A cut ends a pause. Only the first cut or still counts.
     *
     * @param now the current client tick
     */
    public void cut(long now) {
        stop(now, true);
    }

    /**
     * Stills the line now: its typing and any pause stop where they are, so a paused line keeps its dots and never resumes,
     * and it holds from now, then lingers and leaves as usual. Only the first cut or still counts.
     *
     * @param now the current client tick
     */
    public void still(long now) {
        stop(now, false);
    }

    private void stop(long now, boolean cutting) {
        if (stopped()) {
            return;
        }
        stillPaused = !cutting && paused(now);
        stoppedTyping = ticksIntoTyping(now, 0f);
        if (cutting && waitAt >= 0 && untilNow(now) < typing) {
            stoppedTyping = Math.max(stoppedTyping, waitAt); // a marked cut lands at the marker
        }
        stoppedAt = now;
        cut = cutting;
    }

    /**
     * Whether the line's typing was stopped where it was, by a cut or a still, so it types no further; a pause doesn't stop
     * it.
     */
    public boolean stopped() {
        return stoppedAt != NEVER;
    }

    /** Whether the line was cut, or knocked aside, rather than typing to its end. */
    public boolean wasCut() {
        return cut;
    }

    /**
     * Knocks the bubble aside now, as a shout over cuts it: it is cut, and gone once the knock is over, {@link
     * SceneMotion#KNOCK_TICKS} from now. Only the first knock counts.
     *
     * @param now  the current client tick
     * @param away which way the knock pushes it, away from the shouter: 1 for right, -1 for left
     */
    public void knock(long now, float away) {
        if (knocked()) {
            return;
        }
        cut(now);
        knockedAt = now;
        this.away = away;
    }

    /** Whether the bubble was knocked aside. */
    public boolean knocked() {
        return knockedAt != NEVER;
    }

    /** The client tick the bubble was knocked aside at; only meaningful once {@link #knocked()}. */
    public long knockedAt() {
        return knockedAt;
    }

    /**
     * Has the bubble flinch now, as another speaker in its scene shouts: its timing doesn't change. A later flinch starts
     * again.
     *
     * @param now  the current client tick
     * @param away which way it flinches, away from the shouter: 1 for right, -1 for left
     */
    public void flinch(long now, float away) {
        flinchedAt = now;
        this.away = away;
    }

    /** Whether the bubble has flinched. */
    public boolean flinched() {
        return flinchedAt != NEVER;
    }

    /** The client tick the bubble last flinched at; only meaningful once {@link #flinched()}. */
    public long flinchedAt() {
        return flinchedAt;
    }

    /** Which way the last flinch or knock pushes the bubble, away from the shouter: 1 for right, -1 for left. */
    public float away() {
        return away;
    }

    /**
     * Whether the line is paused at a client tick, and so shows the thinking dots: from a pause's first tick to the tick it
     * ends, that one too, so a still that comes on that tick finds it paused; or for good, once stilled during a pause.
     *
     * @param now the client tick
     * @return whether it is paused
     */
    public boolean paused(long now) {
        if (stopped()) {
            return stillPaused;
        }
        return pauseCount > 0 && now >= pauses[2 * pauseCount - 2] && now <= pauses[2 * pauseCount - 1];
    }

    /** The client tick the latest pause started at, which the dots count from; only meaningful while {@link #paused}. */
    public long pausedSince() {
        return pauseCount == 0 ? start : pauses[2 * pauseCount - 2];
    }

    /**
     * Returns the ticks until a paused line types on again: until the tick after its pause's last, or for ever for a line
     * stilled during a pause, which never does; only meaningful while {@link #paused}.
     *
     * @param now         the current client tick
     * @param partialTick how far into that tick
     * @return the ticks left, or {@link Float#POSITIVE_INFINITY}
     */
    public float untilResume(long now, float partialTick) {
        if (stillPaused) {
            return Float.POSITIVE_INFINITY;
        }
        return pauseCount == 0 ? 0 : pauses[2 * pauseCount - 1] + 1 - now - partialTick;
    }

    /**
     * Returns how far the line has typed: the ticks since typing started, with the pauses taken out, held at the marker while
     * the line waits there, and stopped by a cut or a still; never more than the typing time. It is below 0 before typing
     * starts.
     *
     * @param now         the current client tick
     * @param partialTick the fraction of the next tick that has passed
     * @return the ticks into typing, for {@link TypingSchedule#visibleCount}
     */
    public float ticksIntoTyping(long now, float partialTick) {
        double t = now + (double) partialTick;
        if (stopped() && t >= stoppedAt) {
            return stoppedTyping;
        }
        double typed = untilNow(t);
        if (waitAt >= 0 && typed >= waitAt) {
            // Held at the marker until the typing end, then the rest types on.
            typed = typed < typing ? waitAt : waitAt + typed - typing;
        }
        return (float) Math.min(typed, typing);
    }

    /**
     * Whether a line that waits at its marker hasn't given up waiting at a moment, so it shows nothing past the marker yet:
     * from the start until its own typing end, and for good once cut or stilled before then.
     *
     * @param now         the current client tick
     * @param partialTick the fraction of the next tick that has passed
     * @return whether it holds at its marker; false for a line that doesn't wait at one
     */
    public boolean holdsAtMarker(long now, float partialTick) {
        if (waitAt < 0) {
            return false;
        }
        double t = now + (double) partialTick;
        return untilNow(stopped() ? Math.min(t, stoppedAt) : t) < typing;
    }

    /**
     * Returns the ticks since the bubble showed on the line's own clock, which stands still during a pause and runs on after
     * a cut or a still: what its glyphs move by.
     *
     * @param now         the current client tick
     * @param partialTick the fraction of the next tick that has passed
     * @return the ticks
     */
    public float lineTicks(long now, float partialTick) {
        double t = now + (double) partialTick;
        return (float) (t - start - pausedBy(t));
    }

    /** The ticks into typing at a time by the line's own clock, before any wait or stop: below 0 before typing starts. */
    private double untilNow(double t) {
        return t - pausedBy(t) - (start + thinking + opening);
    }

    /** How many ticks of pauses have passed by a time. */
    private double pausedBy(double t) {
        double paused = 0;
        for (int i = 0; i < pauseCount; i++) {
            paused += Math.clamp(t - pauses[2 * i], 0, pauses[2 * i + 1] - pauses[2 * i]);
        }
        return paused;
    }

    /** A time as the line was shown with it, moved by every pause that started before it. */
    private long later(long time) {
        for (int i = 0; i < pauseCount; i++) {
            if (pauses[2 * i] < time) {
                time += pauses[2 * i + 1] - pauses[2 * i];
            }
        }
        return time;
    }

    /** How much later a line that waits at its marker types its last glyph, if it gives up waiting. */
    private int waitShift() {
        return waitAt < 0 ? 0 : typing - waitAt;
    }

    /**
     * Ends the bubble early: it leaves from now, over the quick fade or the emotion's leaving, and is gone then. Only the
     * first call counts, and the bubble is never kept past its own life.
     *
     * @param now   the current client tick
     * @param quick whether to leave by the quick fade, rather than by the emotion's leaving
     */
    public void endEarly(long now, boolean quick) {
        if (endedEarly) {
            return;
        }
        endedEarly = true;
        this.quick = quick;
        earlyStart = now;
        earlyEnd = Math.min(now + (quick ? FAST_FADE_TICKS : leaveTicks), lifeEnd());
    }

    /** Whether the bubble was ended early, and so is leaving or gone. */
    public boolean endedEarly() {
        return endedEarly;
    }

    /** Whether the bubble is leaving by the quick fade. */
    public boolean quickLeave() {
        return endedEarly && quick;
    }

    /**
     * Returns how far the bubble has left: 0 until the leaving starts, then rising to 1 as it ends. A natural end leaves over
     * the last {@code leaveTicks} of life, and an early end from its call. When both apply, the further along counts. A
     * knocked bubble has no natural leaving: its knock fades it.
     *
     * @param now         the current client tick
     * @param partialTick the fraction of the next tick that has passed
     * @return the progress, from 0 to 1
     */
    public float leaveProgress(long now, float partialTick) {
        double t = now + (double) partialTick;
        double progress = knocked() ? 0 : (t - (lifeEnd() - leaveTicks)) / leaveTicks;
        if (endedEarly) {
            double length = earlyEnd - earlyStart;
            progress = Math.max(progress, length > 0 ? (t - earlyStart) / length : (t >= earlyEnd ? 1 : 0));
        }
        return (float) Math.clamp(progress, 0.0, 1.0);
    }

    /** Whether the bubble is gone at the given client tick. */
    public boolean expired(long now) {
        long end = endedEarly ? Math.min(lifeEnd(), earlyEnd) : lifeEnd();
        return now >= end;
    }
}
