package net.slk.barks.core.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.core.timing.BarkTiming;
import org.jspecify.annotations.Nullable;

/**
 * The lines one speaker has queued, and the one it is currently saying.
 *
 * <p>A line may wait aside: as the next line is picked, the engine may say a queued line waits (see {@link #tick(long, List,
 * Predicate)}), and the first after it that doesn't starts instead, in its place, while the one waiting keeps its place in the
 * queue, every part of it, and is asked again each time a line is picked. A line that interrupts leaves the lines waiting
 * aside be (see {@link #add(Entry, Predicate)}).
 *
 * @param <L> the line object
 */
public final class SpeakerQueue<L> {
    /**
     * A line waiting to be said.
     *
     * @param line      the line object
     * @param turnTicks its turn: thinking, opening, typing and hold
     * @param interrupt whether, as it is queued, it ends the current and every queued line but those waiting aside
     * @param continues whether it is a part after the first of a line cut by {@code <next>}, which carries on the line just
     *                  before it in the queue: a held queue still starts it, and the queue is busy until it has played
     */
    public record Entry<L>(L line, int turnTicks, boolean interrupt, boolean continues) {
        /** A line of its own, or the first part of a line cut by {@code <next>}: it continues nothing. */
        public Entry(L line, int turnTicks, boolean interrupt) {
            this(line, turnTicks, interrupt, false);
        }
    }

    /** A line that has ended, and how. */
    public record Ended<L>(L line, BarkOutcome outcome) {}

    private final Deque<Entry<L>> queued = new ArrayDeque<>();
    private Entry<L> current;
    private long currentStart;
    private long gapUntil = Long.MIN_VALUE;
    /** Set while a scene holds the speaker: no queued line starts, but the line playing finishes, every part of it. */
    private boolean held;

    /**
     * Queues an entry, with no line waiting aside: {@link #add(Entry, Predicate)} with a test that is never true. An interrupt
     * entry first ends the current and every queued line as INTERRUPTED.
     */
    public List<Ended<L>> add(Entry<L> entry) {
        return add(entry, line -> false);
    }

    /**
     * Queues an entry. An interrupt entry first ends the current line and every queued one as INTERRUPTED, except the queued
     * lines that wait aside now, by the test {@link #tick(long, List, Predicate)} asks as the next line is picked: each keeps
     * its place, with every later part of it, and the interrupt entry, queued after them, is picked past them. The test is
     * asked of each queued line's first part, never of a later part, which goes with its first: the later parts at the front
     * of the queue carry on the line the queue is busy with (see {@link #busyWith()}), and end with it.
     *
     * @param waitsAside whether a queued line, by its first part, waits aside for now
     * @return the lines the entry ended, in their order
     */
    public List<Ended<L>> add(Entry<L> entry, Predicate<L> waitsAside) {
        List<Ended<L>> ended = new ArrayList<>();
        if (entry.interrupt()) {
            if (current != null) {
                ended.add(new Ended<>(current.line(), BarkOutcome.INTERRUPTED));
                current = null;
            }
            boolean spared = false; // whether the line the entries up to here belong to waits aside
            for (var it = queued.iterator(); it.hasNext(); ) {
                Entry<L> e = it.next();
                if (!e.continues()) {
                    spared = waitsAside.test(e.line());
                }
                if (!spared) {
                    ended.add(new Ended<>(e.line(), BarkOutcome.INTERRUPTED));
                    it.remove();
                }
            }
            gapUntil = Long.MIN_VALUE;
        }
        queued.addLast(entry);
        return ended;
    }

    /**
     * Advances to the given tick, with no line waiting aside: {@link #tick(long, List, Predicate)} with a test that is never
     * true.
     *
     * @return the line started on this tick, if any
     */
    public Optional<L> tick(long now, List<Ended<L>> endedOut) {
        return tick(now, endedOut, line -> false);
    }

    /**
     * Advances to the given tick. Finished lines are appended to {@code endedOut}. A held queue starts only the next part of
     * the line it is busy with. Otherwise, as the next line is picked, a line's first part for which {@code waitsAside} is
     * true waits aside, with every later part of it, and the first line after it that doesn't wait starts instead: its later
     * parts come first in the queue from then on, so they follow it, and the lines that waited keep their places after them.
     * The test isn't asked of a line's later parts, which follow its first.
     *
     * @param waitsAside whether a queued line, by its first part, waits aside for now
     * @return the line started on this tick, if any
     */
    public Optional<L> tick(long now, List<Ended<L>> endedOut, Predicate<L> waitsAside) {
        if (current != null && now >= currentStart + current.turnTicks()) {
            endedOut.add(new Ended<>(current.line(), BarkOutcome.FINISHED));
            current = null;
            gapUntil = now + BarkTiming.GAP_TICKS;
        }
        if (current == null && !queued.isEmpty() && now >= gapUntil) {
            Entry<L> next = queued.peekFirst().continues() ? queued.pollFirst() : held ? null : pickPast(waitsAside);
            if (next != null) {
                current = next;
                currentStart = now;
                return Optional.of(current.line());
            }
        }
        return Optional.empty();
    }

    /**
     * Takes the first queued line that doesn't wait aside, by its first part, and moves its later parts to the front, so they
     * follow it; the lines before it keep their places and order.
     *
     * @return the line's first part, or null if every queued line waits aside
     */
    private @Nullable Entry<L> pickPast(Predicate<L> waitsAside) {
        if (!waitsAside.test(queued.getFirst().line())) {
            return queued.pollFirst(); // as nearly always: the first line plays next
        }
        List<Entry<L>> entries = new ArrayList<>(queued);
        for (int i = 1; i < entries.size(); i++) {
            Entry<L> entry = entries.get(i);
            if (entry.continues()) {
                continue; // a later part of a line waiting aside: it waits with it
            }
            if (waitsAside.test(entry.line())) {
                continue;
            }
            int end = i + 1;
            while (end < entries.size() && entries.get(end).continues()) {
                end++;
            }
            queued.clear();
            queued.addAll(entries.subList(i + 1, end));
            queued.addAll(entries.subList(0, i));
            queued.addAll(entries.subList(end, entries.size()));
            return entry;
        }
        return null;
    }

    /** Cancels a line, whether current or queued. Lines are matched by identity, not {@code equals()}. */
    public Optional<Ended<L>> cancel(L line) {
        return end(line, BarkOutcome.CANCELLED);
    }

    /**
     * Ends a line early, whether current or queued, with the given outcome: the next line may then start at once, with no gap.
     * Lines are matched by identity, as in {@link #cancel}.
     *
     * @return the line's end, or empty if it is neither current nor queued
     */
    public Optional<Ended<L>> end(L line, BarkOutcome outcome) {
        if (current != null && current.line() == line) {
            current = null;
            gapUntil = Long.MIN_VALUE;
            return Optional.of(new Ended<>(line, outcome));
        }
        for (var it = queued.iterator(); it.hasNext(); ) {
            if (it.next().line() == line) {
                it.remove();
                return Optional.of(new Ended<>(line, outcome));
            }
        }
        return Optional.empty();
    }

    /**
     * Gives the line being said now another turn, still counted from when it started: the engine times a line with values
     * again as it starts, once it knows its readers' values. The line is matched by identity, as in {@link #cancel}.
     *
     * @param line      the line
     * @param turnTicks its new turn
     * @return true if it was the current line; false, changing nothing, if it wasn't
     */
    public boolean retime(L line, int turnTicks) {
        if (current == null || current.line() != line) {
            return false;
        }
        current = new Entry<>(line, turnTicks, current.interrupt(), current.continues());
        return true;
    }

    /**
     * Holds the queue, or lets it go again: while a scene holds its speaker's queue, {@link #tick} lets the current line
     * finish, and for a line cut by {@code <next>} plays the rest of its parts, but starts no other queued line.
     *
     * @param held true to hold the queue, false to let it go
     */
    public void hold(boolean held) {
        this.held = held;
    }

    /** Ends the current and every queued line with the given outcome. */
    public List<Ended<L>> clear(BarkOutcome outcome) {
        List<Ended<L>> ended = new ArrayList<>();
        if (current != null) {
            ended.add(new Ended<>(current.line(), outcome));
            current = null;
        }
        for (Entry<L> e : queued) {
            ended.add(new Ended<>(e.line(), outcome));
        }
        queued.clear();
        gapUntil = Long.MIN_VALUE;
        return ended;
    }

    /**
     * Whether the queue is busy with a line: one is playing, or a line cut by {@code <next>} has a part still to start, in the
     * gap after the part before it. A scene waits for this before its own line from the speaker starts.
     */
    public boolean busy() {
        if (current != null) {
            return true;
        }
        Entry<L> next = queued.peekFirst();
        return next != null && next.continues();
    }

    /**
     * Gives the line the queue is busy with (see {@link #busy()}): the one playing, or in the gap between two parts of a line
     * cut by {@code <next>}, the part still to start.
     */
    public Optional<L> busyWith() {
        Entry<L> playing = current;
        if (playing != null) {
            return Optional.of(playing.line());
        }
        Entry<L> next = queued.peekFirst();
        return next != null && next.continues() ? Optional.of(next.line()) : Optional.empty();
    }

    /** Returns true when nothing is playing or queued. */
    public boolean isEmpty() {
        return current == null && queued.isEmpty();
    }

    /**
     * Returns the line being said now, if any. It reads the line once, so asked off the server thread, as
     * {@code isSpeaking} may be, while the line ends, it gives the line or nothing, never a null in between.
     */
    public Optional<L> current() {
        Entry<L> playing = current;
        return playing == null ? Optional.empty() : Optional.of(playing.line());
    }
}
