package net.slk.barks.client;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Style;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.network.LinePart;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.network.ShowBarkPayload;

/**
 * A bubble the client shows: its line as the client translated and parsed it, laid out, scheduled, and its motion worked out.
 * A scene's line also carries its cue, and a line cut by {@code <next>} its part, both from its payload.
 *
 * @param payload       the server's show payload
 * @param line          the line, translated and parsed on the client: for a line cut by {@code <next>}, the part it shows
 * @param chatCopy      what a copy to the chat copies as its text starts to show: the line; for a line cut by {@code <next>},
 *                      at its first part every part of the whole line, and at a later part nothing
 * @param rows          the line's glyphs wrapped into rows, top to bottom, at their resting sizes
 * @param schedule      when each glyph appears while typing
 * @param motion        what the bubble and its glyphs do over its life, worked out once
 * @param seed          the seed of its random-looking moves (its line id), so they look the same each time
 * @param emotion       the line's emotion; neutral when the client does not know its id
 * @param voice         the line's voice, if it has one the client knows
 * @param revealedSoFar how many glyphs had appeared at the last client tick, or -1 before typing started
 */
public record ClientBubble(
        ShowBarkPayload payload,
        ParsedLine<Style> line,
        List<ParsedLine<Style>> chatCopy,
        List<List<Glyph<Style>>> rows,
        TypingSchedule schedule,
        LineMotion motion,
        int seed,
        BarkEmotion emotion,
        Optional<BarkVoice> voice,
        AtomicInteger revealedSoFar) {
    /** The line's scene and how it reacts there, empty for a line that isn't in a scene. */
    public Optional<SceneCue> cue() {
        return payload.cue();
    }

    /** Which part of a line cut by {@code <next>} the bubble shows, empty for a line in one part. */
    public Optional<LinePart> part() {
        return payload.part();
    }

    /**
     * Whether the line's scene cue has a flag.
     *
     * @param flag one of {@link SceneCue}'s flags
     * @return false for a line that isn't in a scene
     */
    public boolean cued(int flag) {
        return payload.cue().isPresent() && (payload.cue().get().flags() & flag) != 0;
    }

    /** Whether the line is a scene's aside: a small, quick bubble. */
    public boolean aside() {
        return cued(SceneCue.ASIDE);
    }

    /**
     * Whether the line's bubble shows a reaction that belongs to the line's start, a flinch or a shout over, as one with
     * that flag does: a line in one part, or the first part of a line cut by {@code <next>}.
     *
     * @param flag {@link SceneCue#FLINCH} or {@link SceneCue#SHOUT_OVER}
     * @return whether its bubble reacts so
     */
    public boolean startsWith(int flag) {
        return cued(flag) && (payload.part().isEmpty() || payload.part().get().index() == 0);
    }

    /**
     * Returns how many of the line's glyphs have typed at a moment, from the first: as many as its schedule shows at its
     * timeline's ticks into typing. A line that waits at its {@code <cut>} marker shows nothing past it until it gives up
     * waiting, even where the glyph after the marker would show within the same tick.
     *
     * @param timeline    the bubble's timeline
     * @param now         the current client tick
     * @param partialTick the fraction of the next tick that has passed
     * @return the number of glyphs typed
     */
    public int typed(BubbleTimeline timeline, long now, float partialTick) {
        int count = schedule.visibleCount(timeline.ticksIntoTyping(now, partialTick));
        return line.cutAt().isPresent() && timeline.holdsAtMarker(now, partialTick)
                ? Math.min(count, line.cutAt().getAsInt()) : count;
    }
}
