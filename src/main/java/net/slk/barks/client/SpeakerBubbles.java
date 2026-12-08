package net.slk.barks.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.slk.barks.api.BarkOutcome;
import org.jspecify.annotations.Nullable;

/**
 * The bubbles one speaker shows, oldest first.
 *
 * @param <B> the bubble object
 */
public final class SpeakerBubbles<B> {
    /**
     * One bubble.
     *
     * @param lineId   the server's id of the bubble's line
     * @param bubble   the bubble
     * @param timeline its life on the client clock
     * @param <B>      the bubble object
     */
    public record Entry<B>(int lineId, B bubble, BubbleTimeline timeline) {}

    private final List<Entry<B>> entries = new ArrayList<>();

    /**
     * Adds a bubble, as the newest, unless this speaker shows its line already: a line shows once. The server sends a line
     * again to a player who comes late to the replies it asks, who may still show it.
     *
     * @param entry the bubble
     * @return whether it was added: false if this speaker shows its line already
     */
    public boolean add(Entry<B> entry) {
        if (entry(entry.lineId()) != null) {
            return false;
        }
        entries.add(entry);
        return true;
    }

    /**
     * Returns a line's bubble, if this speaker shows it.
     *
     * @param lineId the line's id
     * @return its entry, or null if this speaker doesn't show it
     */
    public @Nullable Entry<B> entry(int lineId) {
        for (Entry<B> entry : entries) {
            if (entry.lineId() == lineId) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Replaces a line's bubble object, if this speaker shows it, as a cut line's is: it keeps its place and its timeline. A
     * line it does not show is ignored.
     *
     * @param lineId the line's id
     * @param bubble the new bubble object
     */
    public void replace(int lineId, B bubble) {
        for (int i = 0; i < entries.size(); i++) {
            Entry<B> entry = entries.get(i);
            if (entry.lineId() == lineId) {
                entries.set(i, new Entry<>(lineId, bubble, entry.timeline()));
                return;
            }
        }
    }

    /**
     * Ends a line's bubble early, if this speaker shows it: an interrupted line leaves quickly, any other ending leaves by the emotion's leaving.
     * A line it does not show is ignored, so ends may arrive in any order.
     *
     * @param lineId  the line's id
     * @param outcome how the line ended
     * @param now     the current client tick
     */
    public void endEarly(int lineId, BarkOutcome outcome, long now) {
        Entry<B> entry = entry(lineId);
        if (entry != null) {
            entry.timeline().endEarly(now, outcome == BarkOutcome.INTERRUPTED);
        }
    }

    /**
     * Drops the bubbles that are gone, then sends the oldest bubbles off quickly while more than {@code limit} are not fading.
     *
     * @param now   the current client tick
     * @param limit the most bubbles this speaker may show at once, not counting those fading out early
     */
    public void tick(long now, int limit) {
        entries.removeIf(entry -> entry.timeline().expired(now));
        int showing = 0;
        for (Entry<B> entry : entries) {
            if (!entry.timeline().endedEarly()) {
                showing++;
            }
        }
        for (Entry<B> entry : entries) {
            if (showing <= limit) {
                break;
            }
            if (!entry.timeline().endedEarly()) {
                entry.timeline().endEarly(now, true);
                showing--;
            }
        }
    }

    /** The bubbles, oldest first: a read-only view that follows later changes. */
    public List<Entry<B>> entries() {
        return Collections.unmodifiableList(entries);
    }
}
