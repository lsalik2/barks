package net.slk.barks.client.render;

import net.slk.barks.client.ClientReplies;
import org.jspecify.annotations.Nullable;

/**
 * The room a speaker's replies take under its bubbles, which its bubbles stand on, for {@link BubbleRenderer}: one for each
 * speaker that shows a set, kept from frame to frame while the speaker is walked through, in view or not.
 *
 * <p>While the speaker shows a set, the room is its rows' height ({@link ReplyLayout#extract}). Once the set has gone, the
 * room holds at that height, so the bubbles don't drop while the next set may be coming: for {@link #HOLD_TICKS} after the
 * set went, and while the speaker has a line typing or finished typing under {@link #TYPED_HOLD_TICKS} ago, 0.6 seconds,
 * counted from the first frame it is seen done, as the answer to a pick types before the server shows the next set a beat
 * after it; but never once {@link #HOLD_MAX_TICKS}, 2 seconds, have passed since the set went. So an answer that types for
 * longer lets the room ease down while it types, and its set raises it again. A line cut or stilled partway types no
 * further, so it holds as one that finished typing does, {@link #TYPED_HOLD_TICKS} from the first frame it is seen stopped,
 * while one paused partway types on, and holds while paused. After the hold the room is 0 until a set shows again, and a
 * line that types later holds nothing.
 *
 * <p>Each change of the room's height eases over {@link #ROOM_EASE_TICKS} from where it stands ({@link StackStep.Eased}):
 * up as the first set shows, from what is held to the next set's rows, and down once the hold ends. A set's arrival counts
 * from the tick it showed, so how far it has come hangs on the clock alone: a set first laid out once it has shown that
 * long, as when its speaker was out of view behind the camera or had no anchor as it showed, or on a clock a test froze,
 * stands at its rows at once, and a speaker turned to later doesn't rise. Every other change counts from the frame it is
 * seen in. Under reduced motion each change snaps, and the hold is the same.
 */
final class ReplyRoom {
    /** How long the room holds after a set went, in ticks. */
    static final int HOLD_TICKS = 10;
    /**
     * How long the room holds after the speaker's last line finished typing, in ticks, from the first frame it is seen done:
     * longer than the beat the server waits, after an answer types, before it shows the next set
     * ({@link net.slk.barks.core.timing.BarkTiming#BEAT_TICKS}), and the tick that set lands on, as typing ends partway
     * through one. Counted from that frame, which is never before typing ends, the set lands inside it however far apart
     * the frames are.
     */
    static final int TYPED_HOLD_TICKS = 12;
    /** How long after a set went the room holds at most, in ticks, whatever the speaker types. */
    static final int HOLD_MAX_TICKS = 40;
    /** How long a change of the room's height takes to ease, in ticks. */
    static final int ROOM_EASE_TICKS = 5;
    /** {@link #laidOutSet} for no set laid out. */
    private static final long NONE = Long.MIN_VALUE;

    private final StackStep.Eased height = new StackStep.Eased();
    /** The rows' height of the speaker's set, the last laid out: what the room holds once it has gone. */
    private int rowsHeight;
    /** Whether the speaker showed a set in the last frame, which tells the frame it went. */
    private boolean hadSet;
    /** The client tick the speaker's last set went at: the tick of the first frame without it. */
    private long goneAt;
    /** The id of the set whose rows were laid out last, or {@link #NONE}. */
    private long laidOutSet = NONE;
    /**
     * When the speaker was first seen with no line typing after it had one, on the bubbles' clock, in ticks; never before
     * that.
     */
    private double doneAt = Double.NEGATIVE_INFINITY;
    /** Whether the speaker had a line typing in the last frame, which tells the first frame it is seen done. */
    private boolean wasTyping;
    /** Whether the hold since the speaker's last set has ended, so the room is 0 until a set shows again. */
    private boolean released;
    /** The walk through the speakers the room was last moved on in ({@link BubbleRenderer#extract}). */
    long walked;

    ReplyRoom() {
        height.towards(0f, 0, 0, ROOM_EASE_TICKS, false); // made from nothing, so the first set's room eases up
    }

    /**
     * Moves the room on for this frame from where the speaker's set stands, as
     * {@link #update(int, boolean, boolean, int, long, boolean, long, double, boolean)} does.
     *
     * @param rowsHeight    the set's rows' height laid out this frame, in font pixels ({@link ReplyLayout#extract}); ignored
     *                      unless {@code laidOut} and with a set
     * @param laidOut       whether the speaker's rows were laid out this frame: false while it is out of view behind the
     *                      camera or has no anchor
     * @param set           the speaker's set, open, waiting on a pick or closed; null once it has gone, or for none
     * @param speakerTyping whether the speaker has a line typing ({@link BubbleRenderer#typing})
     * @param now           the client tick the bubbles are drawn at
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps each change
     * @return the room, in font pixels
     */
    float update(int rowsHeight, boolean laidOut, ClientReplies.@Nullable ReplySet set, boolean speakerTyping, long now,
                 double time, boolean reducedMotion) {
        return set == null ? update(rowsHeight, laidOut, false, 0, 0, speakerTyping, now, time, reducedMotion)
                : update(rowsHeight, laidOut, true, set.id(), set.shownAt(), speakerTyping, now, time, reducedMotion);
    }

    /**
     * Moves the room on for this frame from where the speaker's set stands, given by its id and the tick it showed at, and
     * returns it: remembers the tick the set went at, the first frame without it, and counts a set's arrival, on the first
     * frame its rows are laid out, from the tick it showed; then as {@link #update(int, boolean, long, boolean, double,
     * boolean)} does, at the rows last laid out on a frame that lays none out.
     *
     * @param rowsHeight    the set's rows' height laid out this frame, in font pixels; ignored unless {@code laidOut} and
     *                      with a set
     * @param laidOut       whether the speaker's rows were laid out this frame
     * @param hasSet        whether the speaker shows a set
     * @param setId         the set's id ({@link ClientReplies.ReplySet#id}); ignored with no set
     * @param shownAt       the client tick the set showed at ({@link ClientReplies.ReplySet#shownAt}); ignored with no set
     * @param speakerTyping whether the speaker has a line typing
     * @param now           the client tick the bubbles are drawn at
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps each change
     * @return the room, in font pixels
     */
    float update(int rowsHeight, boolean laidOut, boolean hasSet, int setId, long shownAt, boolean speakerTyping, long now,
                 double time, boolean reducedMotion) {
        double changedAt = time;
        if (hasSet) {
            hadSet = true;
            if (laidOut && laidOutSet != setId) {
                changedAt = Math.min(time, shownAt); // its arrival hangs on the clock alone
                laidOutSet = setId;
            }
        } else {
            if (hadSet) {
                goneAt = now;
                hadSet = false;
            }
            laidOutSet = NONE;
        }
        return update(laidOut ? rowsHeight : this.rowsHeight, hasSet, goneAt, speakerTyping, time, changedAt, reducedMotion);
    }

    /**
     * Moves the room on for this frame, and returns it. With a set, it eases to the rows' height; with none, it holds at the
     * last set's while the hold lasts, then eases to 0. A change counts from now.
     *
     * @param rowsHeight    the set's rows' height, in font pixels; ignored with no set
     * @param hasSet        whether the speaker shows a set
     * @param goneAt        the client tick the speaker's last set went at; ignored with a set
     * @param speakerTyping whether the speaker has a line typing, or yet to type, neither cut nor stilled
     * @param time          the bubbles' clock now, in ticks with the partial tick
     * @param reducedMotion whether motion is reduced, which snaps each change but leaves the hold as it is
     * @return the room, in font pixels
     */
    float update(int rowsHeight, boolean hasSet, long goneAt, boolean speakerTyping, double time, boolean reducedMotion) {
        return update(rowsHeight, hasSet, goneAt, speakerTyping, time, time, reducedMotion);
    }

    private float update(int rowsHeight, boolean hasSet, long goneAt, boolean speakerTyping, double time, double changedAt,
                         boolean reducedMotion) {
        if (speakerTyping) {
            wasTyping = true;
        } else if (wasTyping) {
            doneAt = time;
            wasTyping = false;
        }
        float target;
        if (hasSet) {
            this.rowsHeight = rowsHeight;
            released = false;
            target = rowsHeight;
        } else {
            double sinceGone = time - goneAt;
            boolean holds = sinceGone < HOLD_TICKS || speakerTyping || time - doneAt < TYPED_HOLD_TICKS;
            released |= !holds || sinceGone >= HOLD_MAX_TICKS;
            target = released ? 0 : this.rowsHeight;
        }
        return height.towards(target, time, changedAt, ROOM_EASE_TICKS, reducedMotion);
    }

    /**
     * Returns whether the room holds for its speaker's set: while the set shows, and once it has gone until the hold ends,
     * as the room starts down. A room is made only as a set shows to this player.
     *
     * @return whether it holds, as of the last frame it was moved on in
     */
    boolean holds() {
        return !released;
    }

    /**
     * Returns whether the room has no more to do: its hold has ended and it has eased to 0, so it stands as a new one would.
     *
     * @return whether it may be dropped
     */
    boolean idle() {
        return released && height.value() == 0f;
    }
}
