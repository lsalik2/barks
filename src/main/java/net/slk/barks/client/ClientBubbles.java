package net.slk.barks.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkValue;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.client.BarkBubbleEffect;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.LineParts;
import net.slk.barks.core.markup.Look;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.LinePart;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every bubble the client shows, by speaker ({@link ClientSpeaker}), on a client tick clock. The server says when a line
 * starts (a show payload) and when one ends early (an end payload); the client times the rest itself. Touched only on the
 * client thread.
 *
 * <p>It keeps the bubbles of at most {@link #MAX_SPEAKERS} speakers, so a server can't make it keep, and scan in every frame,
 * any number of them: a line of one more drops the speaker whose newest bubble is oldest, with its replies.
 */
public final class ClientBubbles {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The dash a cut line ends in: an em dash. */
    private static final int DASH = 0x2014;

    /**
     * The most speakers whose bubbles are kept: a line of one more drops the speaker whose newest bubble is oldest, with its
     * replies ({@link #keep}).
     */
    public static final int MAX_SPEAKERS = 256;
    /** The speakers' bubbles, the speaker whose newest bubble is oldest first: a speaker goes last as it shows a line. */
    private static final LinkedHashMap<ClientSpeaker, SpeakerBubbles<ClientBubble>> SPEAKERS = new LinkedHashMap<>();
    /** The unknown tag names already logged, so each is logged once on a server. */
    private static final Set<String> WARNED_TAGS = new HashSet<>();
    /** The unknown item ids already logged, so each is logged once on a server. */
    private static final Set<String> WARNED_ITEMS = new HashSet<>();
    /** The keys of the value tags already logged as having no value, so each is logged once on a server. */
    private static final Set<String> WARNED_VALUES = new HashSet<>();
    /**
     * The most warnings of a server's lines logged on that server, from joining it to leaving it, of unknown tags, unknown
     * items and value tags with no value together, so a server's lines can't flood the log; after the last, one line says no
     * more are. Leaving the server starts them again ({@link #resetWarnings}), so one server can't use them up for the next.
     */
    static final int MAX_WARNINGS = 100;
    /** The most characters of a server's text a warning quotes. */
    private static final int MAX_QUOTED = 120;
    /** Where the warnings of a server's lines go: the log, or a test's list. */
    static WarnSink warnSink = (format, arguments) -> LOGGER.warn(format, arguments);
    /** How many warnings of a server's lines were logged on it, up to {@link #MAX_WARNINGS}. */
    private static int warnings;
    /** How many times a line was parsed again to say where its unknown tags are, for tests. */
    private static long sourceParses;
    private static long now;
    /** Whether the clock is stopped, for tests: see {@link #freezeAt}. */
    private static boolean frozen;
    /** The partial tick a stopped clock draws at, for tests: see {@link #freezeAt(long, float)}. */
    private static float frozenPartial;

    private ClientBubbles() {}

    /**
     * Shows a line's bubble above its speaker, as the speaker's newest. The text is translated and parsed here, with the
     * values the server worked out for this player, so the bubble is in the client's language with the player's own values.
     * A line with neither an entity nor a place, as one whose place is of a kind this version doesn't know, is dropped.
     *
     * <p>A part of a line cut by {@code <next>} comes with the whole line: the bubble shows the client's own translation's
     * part ({@link #parsePart}), and none at all for a part that translation doesn't have, or one with nothing to show but
     * markup. The first part's bubble copies the whole line to the chat, and the others copy nothing.
     *
     * <p>A line the speaker shows already is ignored: the server sends the line that asks a set of replies again to a player
     * who comes late to them, who may still show it.
     *
     * <p>A scene's line comes with its cue. An aside lingers {@link BubbleTimeline#ASIDE_LINGER_TICKS} after its turn. A line
     * the scene's next turn cuts at its marker waits at the client's own translation's {@code <cut>}, if it has one, for the
     * cut. A flinch, at the line's start, has the scene's showing bubbles of every other speaker flinch away from its speaker.
     *
     * <p>A line that wraps to more than {@link BubbleLayout#MAX_ROWS} rows shows the glyphs of its first ones, ending in an
     * ellipsis, and types them over the line's whole typing time; its copy in the chat isn't cut.
     *
     * <p>A line of a speaker past the {@link #MAX_SPEAKERS} kept drops the speaker whose newest bubble is oldest ({@link #keep}).
     *
     * @param payload the server's show payload
     */
    public static void show(ShowBarkPayload payload) {
        if (payload.entityId() == -1 && payload.place().isEmpty()) {
            return;
        }
        ClientSpeaker speaker = ClientSpeaker.of(payload.entityId(), payload.place());
        ParsedLine<Style> parsed;
        List<ParsedLine<Style>> chatCopy;
        if (payload.part().isPresent()) {
            LinePart part = payload.part().get();
            Optional<ParsedLine<Style>> picked = parsePart(payload.text(), part, payload.values());
            if (picked.isEmpty()) {
                return;
            }
            parsed = picked.get();
            chatCopy = part.index() == 0 ? parseParts(payload.text(), payload.values()) : List.of();
        } else {
            parsed = parse(payload.text(), payload.values());
            chatCopy = List.of(parsed);
        }
        warn(parsed, payload.text(), payload.values());
        Font font = Minecraft.getInstance().font;
        BubbleLayout.Fitted<Style> fitted = BubbleLayout.fit(parsed, glyph -> ItemPictures.advance(font, glyph),
                BubbleLayout.MAX_WIDTH);
        ParsedLine<Style> line = fitted.line();
        List<List<Glyph<Style>>> rows = fitted.rows();
        BarkEmotion emotion = BarkEmotions.get(payload.emotion()).orElse(BarkEmotions.NEUTRAL);
        TypingSchedule schedule = schedule(line.glyphs(), payload.typingTicks(), emotion);
        Optional<BarkVoice> voice = payload.voice().flatMap(BarkVoices::get);
        CustomMoves moves = CustomMoves.of(emotion, ClientHandshake.effectTimings());
        int leaveTicks = leaveTicks(emotion, moves, BarksConfig.client().reducedMotion);
        int opening = openingTicks(emotion);
        LineMotion motion = LineMotion.of(line.glyphs(), schedule, emotion, typingFrom(payload, emotion), opening, moves);
        ClientBubble bubble = new ClientBubble(payload, line, chatCopy, rows, schedule, motion, payload.lineId(), emotion, voice,
                new AtomicInteger(-1));
        BubbleTimeline timeline = new BubbleTimeline(now, payload.thinkingTicks(), opening,
                payload.typingTicks(), payload.holdTicks(), leaveTicks,
                bubble.aside() ? BubbleTimeline.ASIDE_LINGER_TICKS : BarkTiming.LINGER_TICKS);
        if (bubble.cued(SceneCue.CUT_AT_MARKER) && line.cutAt().isPresent()) {
            // Typing gets to the marker as the glyph before it shows.
            int marker = line.cutAt().getAsInt();
            timeline.waitAt(marker == 0 ? 0 : schedule.revealTick(marker - 1));
        }
        if (!keep(speaker, new SpeakerBubbles.Entry<>(payload.lineId(), bubble, timeline))) {
            return; // the speaker shows the line already, as the server sends a set's asking line again to a late reader
        }
        if (bubble.startsWith(SceneCue.FLINCH)) {
            flinch(speaker, payload.cue().get().sceneId());
        }
    }

    /**
     * Keeps a bubble as its speaker's newest, unless the speaker shows its line already, so the speaker's newest bubble is now
     * the newest of all. A speaker past the {@link #MAX_SPEAKERS} kept drops the one whose newest bubble is oldest, with all
     * the client keeps for it: its bubbles and its replies ({@link ClientReplies#forget}).
     *
     * @param speaker the line's speaker
     * @param entry   the bubble
     * @return whether it was kept: false if the speaker shows its line already
     */
    static boolean keep(ClientSpeaker speaker, SpeakerBubbles.Entry<ClientBubble> entry) {
        SpeakerBubbles<ClientBubble> bubbles = SPEAKERS.get(speaker);
        if (bubbles == null) {
            bubbles = new SpeakerBubbles<>();
        }
        if (!bubbles.add(entry)) {
            return false;
        }
        SPEAKERS.putLast(speaker, bubbles);
        while (SPEAKERS.size() > MAX_SPEAKERS) {
            ClientReplies.forget(SPEAKERS.pollFirstEntry().getKey());
        }
        return true;
    }

    /**
     * A line's typing schedule: its glyphs over the server's typing ticks, its emphasised ones slowed as the server slowed
     * them, by a custom emphasis when the server's hello names its effect, else by the fallback.
     */
    static TypingSchedule schedule(List<Glyph<Style>> glyphs, int typingTicks, BarkEmotion emotion) {
        return TypingSchedule.of(glyphs, typingTicks, BarkTiming.emphasisFactor(emotion, ClientHandshake.effectTimings()));
    }

    /**
     * The ticks a line's bubble takes to leave: its custom leaving's, when this client can draw it and it is on, else its
     * fallback's, or under reduced motion the plain fade's.
     */
    static int leaveTicks(BarkEmotion emotion, CustomMoves moves, boolean reducedMotion) {
        if (reducedMotion) {
            return BubbleTimeline.FADE_OUT_TICKS;
        }
        CustomMoves.Use<BarkBubbleEffect> custom = moves.leaving();
        return custom != null && EffectGuard.on(custom.id()) ? custom.ticks() : emotion.leaving().ticks();
    }

    /** The ticks from a line's bubble showing to its typing, as it was sent: its thinking and its arrival's opening. */
    static int typingFrom(ShowBarkPayload payload, BarkEmotion emotion) {
        return Math.max(0, payload.thinkingTicks()) + openingTicks(emotion);
    }

    /**
     * The ticks an emotion's arrival opens the bubble for before typing, as the server timed it: by a custom arrival when
     * the server's hello names its effect, else by the fallback.
     */
    private static int openingTicks(BarkEmotion emotion) {
        return BarkTiming.openingTicks(emotion, ClientHandshake.effectTimings());
    }

    /**
     * Has the showing bubbles of a scene flinch, as one of its lines flinches: every other speaker's that isn't leaving, each
     * away from the flinching line's speaker.
     */
    private static void flinch(ClientSpeaker shouter, int sceneId) {
        for (Map.Entry<ClientSpeaker, SpeakerBubbles<ClientBubble>> speaker : SPEAKERS.entrySet()) {
            if (speaker.getKey().equals(shouter)) {
                continue;
            }
            for (SpeakerBubbles.Entry<ClientBubble> entry : speaker.getValue().entries()) {
                BubbleTimeline timeline = entry.timeline();
                if (inScene(entry.bubble(), sceneId) && !timeline.endedEarly() && !timeline.knocked() && !timeline.expired(now)) {
                    timeline.flinch(now, away(speaker.getKey(), shouter));
                }
            }
        }
    }

    /** Whether a bubble is a line of a scene. */
    private static boolean inScene(ClientBubble bubble, int sceneId) {
        return bubble.cue().isPresent() && bubble.cue().get().sceneId() == sceneId;
    }

    /**
     * Which way is away from a shouter, for a speaker's bubble: 1 if the bubble is to the shouter's right, -1 if to its left.
     * In the world it is across the camera's view, by where they stand; on the screen, where a screen spot is across it, and
     * a speaker in the world where it shows there. With no shouter, or none this client can place, it is to the left.
     */
    private static float away(ClientSpeaker speaker, @Nullable ClientSpeaker shouter) {
        if (shouter == null) {
            return -1;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = minecraft.gameRenderer.mainCamera();
        boolean onScreen = speaker instanceof ClientSpeaker.OnScreen || shouter instanceof ClientSpeaker.OnScreen;
        double from = across(minecraft, camera, shouter, onScreen);
        double to = across(minecraft, camera, speaker, onScreen);
        return Double.isNaN(from) || Double.isNaN(to) || to <= from ? -1 : 1;
    }

    /**
     * Where a speaker stands across the camera's view, to the right of its middle: in the world, how far, in blocks; on the
     * screen, the tangent of its angle, which a screen spot gives by where it is across the screen. NaN for one this client
     * can't place: an entity it doesn't have, or one behind the camera on the screen.
     */
    private static double across(Minecraft minecraft, Camera camera, ClientSpeaker speaker, boolean onScreen) {
        if (speaker instanceof ClientSpeaker.OnScreen(float x, float y)) {
            double aspect = (double) minecraft.getWindow().getWidth() / Math.max(1, minecraft.getWindow().getHeight());
            return (2 * x - 1) * Math.tan(Math.toRadians(camera.getFov()) / 2) * aspect;
        }
        Vec3 at = switch (speaker) {
            case ClientSpeaker.OfEntity(int id) -> {
                Entity entity = minecraft.level == null ? null : minecraft.level.getEntity(id);
                yield entity == null ? null : entity.position();
            }
            case ClientSpeaker.AtPoint(Vec3 point) -> point;
            case ClientSpeaker.AtBlock(BlockPos pos) -> BubbleRenderer.anchor(pos);
            case ClientSpeaker.OnScreen _ -> null;
        };
        if (at == null) {
            return Double.NaN;
        }
        Vec3 relative = at.subtract(camera.position());
        Vector3fc left = camera.leftVector();
        double across = -(relative.x * left.x() + relative.y * left.y() + relative.z * left.z());
        if (!onScreen) {
            return across;
        }
        Vector3fc forward = camera.forwardVector();
        double depth = relative.x * forward.x() + relative.y * forward.y() + relative.z * forward.z();
        return depth > 0 ? across / depth : Double.NaN;
    }

    /**
     * Parses a line's text with what the client knows ({@link ClientMarkup#context()}): {@code <b>} made Minecraft's bold
     * so the wrap and the drawing both use it, the tags the server listed, and the items of the item registry.
     */
    static ParsedLine<Style> parse(Component text) {
        return ComponentLines.parse(text, ClientMarkup.context());
    }

    /**
     * Parses a line's text as {@link #parse(Component)} does, with the values the server worked out for this player: a text
     * value is resolved in the client's language. A value tag they leave out shows {@code ?}, and a task's mark pending.
     */
    static ParsedLine<Style> parse(Component text, ReaderValues values) {
        return ComponentLines.parse(text, context(values));
    }

    /**
     * Parses the client's own translation's part of a line cut by {@code <next>}, as {@link #parse(Component, ReaderValues)}
     * parses a line, the part alone: as {@link LineParts#pick} gives it, so a translation with more parts than the server's
     * has the extra ones joined onto its last, and one with fewer has nothing for a part it lacks. A part with nothing to show
     * but markup is nothing too, as the server skips such a part of its own.
     *
     * @param text   the whole line
     * @param part   which part to show, of how many the server's line has
     * @param values the reader's values
     * @return the part, parsed; empty if the client's translation doesn't have it, or it shows nothing
     */
    static Optional<ParsedLine<Style>> parsePart(Component text, LinePart part, ReaderValues values) {
        List<StyledRun<Style>> picked = LineParts.pick(LineParts.split(ComponentLines.runs(text)), part.index(), part.count());
        if (picked.isEmpty()) {
            return Optional.empty();
        }
        ParsedLine<Style> parsed = ComponentLines.parse(picked, context(values));
        return parsed.plainText().isBlank() ? Optional.empty() : Optional.of(parsed);
    }

    /** Parses every part of the client's own translation of a line cut by {@code <next>}, each alone, in order: the whole line. */
    static List<ParsedLine<Style>> parseParts(Component text, ReaderValues values) {
        MarkupContext<Style> context = context(values);
        return LineParts.split(ComponentLines.runs(text)).stream().map(part -> ComponentLines.parse(part, context)).toList();
    }

    /** What the client parses a line with: what it knows ({@link ClientMarkup#context()}), and the player's own values. */
    private static MarkupContext<Style> context(ReaderValues values) {
        return ClientMarkup.context().withValues(FilledValues.of(values, ComponentLines::runs));
    }

    /**
     * Logs a line's warnings: of each unknown tag, unknown item and value tag the server sent no value for, each once on the
     * server, and at most {@link #MAX_WARNINGS} of them in all. Each quotes at most {@link #MAX_QUOTED} characters of the
     * server's text. Where the line's unknown tags are is worked out once for the line, and only if one is logged.
     *
     * @param line   the line, as the client parsed it
     * @param text   the line's text, as the server sent it
     * @param values the reader's values, as the server sent them
     */
    static void warn(ParsedLine<Style> line, Component text, ReaderValues values) {
        if (warnings >= MAX_WARNINGS) {
            return;
        }
        TagSources sources = new TagSources(text, values);
        for (String tag : line.unknownTags()) {
            String name = cut(tag);
            if (warnings < MAX_WARNINGS && !WARNED_TAGS.contains(name)) {
                warnOnce(WARNED_TAGS, name, "Unknown bark tag <{}>: it shows as text (in {})", name, sources.of(tag));
            }
        }
        for (String item : line.unknownItems()) {
            String id = cut(item);
            if (warnings < MAX_WARNINGS && !WARNED_ITEMS.contains(id)) {
                warnOnce(WARNED_ITEMS, id, "Unknown item {} in a bark: its words show without a picture (in {})", id,
                        sources.line());
            }
        }
        // A value tag the server sent no value for: one only in this client's translation, or one whose value failed.
        for (ValueRef ref : line.missingValues()) {
            String key = cut(ref.key());
            if (warnings < MAX_WARNINGS && !WARNED_VALUES.contains(key)) {
                warnOnce(WARNED_VALUES, key, "No value for <{}> in a bark: it shows ? (in {})", key, sources.line());
            }
        }
    }

    /**
     * Logs a warning, unless its key was logged already or {@link #MAX_WARNINGS} were; after the last, says no more are. The
     * keys are cut as the warnings quote them, so the sets of keys stay small.
     */
    private static void warnOnce(Set<String> warned, String key, String format, Object... arguments) {
        if (warnings >= MAX_WARNINGS || !warned.add(key)) {
            return;
        }
        warnSink.warn(format, arguments);
        if (++warnings == MAX_WARNINGS) {
            warnSink.warn("Further unknown bark tags, items and values aren't logged on this server");
        }
    }

    /** A server's text as a warning quotes it: at most {@link #MAX_QUOTED} characters, in quotes. */
    private static String quoted(String text) {
        return "\"" + cut(text) + "\"";
    }

    /** A server's text cut to at most {@link #MAX_QUOTED} characters, with an ellipsis where it is cut. */
    private static String cut(String text) {
        if (text.length() <= MAX_QUOTED) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAX_QUOTED - 1)) ? MAX_QUOTED - 1 : MAX_QUOTED;
        return text.substring(0, end) + "\u2026";
    }

    /**
     * Says where a line's unknown tag is, for its warning: the line's text, quoted, or, for a tag a markup value holds and the
     * line's own text doesn't, the value's name and its text, quoted, since the line's text doesn't show it. Each quote is at
     * most {@link #MAX_QUOTED} characters.
     *
     * @param tag    the unknown tag's name
     * @param text   the line's text, as the server sent it
     * @param values the reader's values, as the server sent them
     * @return where the tag is, as the warning says it
     */
    static String unknownTagSource(String tag, Component text, ReaderValues values) {
        return new TagSources(text, values).of(tag);
    }

    /**
     * Where a line's unknown tags are, for their warnings, worked out once for the line, as a warning first needs it: the line
     * and each of its markup values are parsed again at most once, however many tags it holds.
     */
    private static final class TagSources {
        private final Component text;
        private final ReaderValues values;
        private @Nullable String line;
        private @Nullable Set<String> inLine;
        private @Nullable Map<String, String> inValues;

        TagSources(Component text, ReaderValues values) {
            this.text = text;
            this.values = values;
        }

        /** The line's text, quoted. */
        String line() {
            if (line == null) {
                line = quoted(text.getString());
            }
            return line;
        }

        /** Where a tag is: the line's text, or the first markup value holding a tag the line's own text doesn't. */
        String of(String tag) {
            if (inLine == null) {
                sourceParses++;
                inLine = parse(text).unknownTags();
            }
            if (inLine.contains(tag)) {
                return line();
            }
            if (inValues == null) {
                inValues = new HashMap<>();
                for (Map.Entry<ValueRef, Resolved> value : values.values().entrySet()) {
                    if (value.getKey() instanceof ValueRef.Mod(String name)
                            && value.getValue() instanceof Resolved.Of(BarkValue.Markup(Component markup))) {
                        String source = "value " + cut(name) + ", " + quoted(markup.getString());
                        for (String held : BarkMarkup.parseValue(ComponentLines.runs(markup), ClientMarkup.context()).unknownTags()) {
                            inValues.putIfAbsent(held, source);
                        }
                    }
                }
            }
            return inValues.getOrDefault(tag, line());
        }
    }

    /** For tests: how many times a line was parsed again to say where its unknown tags are, since the game started. */
    static long sourceParses() {
        return sourceParses;
    }

    /**
     * Forgets the warnings of a server's lines, so the next server's are logged afresh, each once and up to
     * {@link #MAX_WARNINGS}. Called on the client thread when the client leaves a server and when it joins one.
     */
    public static void resetWarnings() {
        WARNED_TAGS.clear();
        WARNED_ITEMS.clear();
        WARNED_VALUES.clear();
        warnings = 0;
    }

    /** Where the warnings of a server's lines go. */
    @FunctionalInterface
    interface WarnSink {
        /**
         * Logs a warning.
         *
         * @param format    the message, with a {@code {}} for each argument
         * @param arguments its arguments
         */
        void warn(String format, Object... arguments);
    }

    /** Parses a line's text, leaving the tags the server listed but this client doesn't know as plain text, without a warning. */
    static ParsedLine<Style> parse(Component text, Set<String> dropped) {
        return ComponentLines.parse(text, ClientMarkup.context().withDropped(dropped));
    }

    /**
     * Ends a line's bubble early. The end may come after the speaker's next line has shown; an end for a line the client
     * never showed, or no longer shows, is ignored.
     *
     * <p>A scene's line may say how it ended. A cut one stops typing where it is, or at its marker if it waits there, and ends
     * in a dash ({@link #cutLine}), then holds, lingers and leaves as usual; a knocked one is cut too, and knocked aside, away
     * from the scene's latest shout over, as it fades out; a stilled one stops typing and any pause where they are, and holds.
     * Any other end, a how this version doesn't know included, ends it early as before.
     *
     * @param payload the server's end payload
     */
    public static void end(EndBarkPayload payload) {
        ClientSpeaker key = ClientSpeaker.of(payload.entityId(), payload.place());
        SpeakerBubbles<ClientBubble> speaker = SPEAKERS.get(key);
        if (speaker == null) {
            return;
        }
        switch (payload.how()) {
            case EndBarkPayload.HOW_CUT, EndBarkPayload.HOW_KNOCKED -> {
                SpeakerBubbles.Entry<ClientBubble> entry = speaker.entry(payload.lineId());
                if (entry == null || entry.timeline().wasCut()) {
                    return;
                }
                BubbleTimeline timeline = entry.timeline();
                if (payload.how() == EndBarkPayload.HOW_KNOCKED) {
                    timeline.knock(now, away(key, shouterOf(entry.bubble(), key)));
                } else {
                    timeline.cut(now);
                }
                if (timeline.wasCut()) {
                    speaker.replace(payload.lineId(), cut(entry.bubble(), timeline));
                }
            }
            case EndBarkPayload.HOW_STILL -> {
                SpeakerBubbles.Entry<ClientBubble> entry = speaker.entry(payload.lineId());
                if (entry != null) {
                    entry.timeline().still(now);
                }
            }
            default -> speaker.endEarly(payload.lineId(), payload.outcome(), now);
        }
    }

    /**
     * Pauses a scene's line's bubble for a while, behind the thinking dots: its typing waits, then carries on. A pause for a
     * line the client doesn't show is ignored.
     *
     * @param payload the server's pause payload
     */
    public static void pause(PauseBarkPayload payload) {
        SpeakerBubbles<ClientBubble> speaker = SPEAKERS.get(ClientSpeaker.of(payload.entityId(), payload.place()));
        SpeakerBubbles.Entry<ClientBubble> entry = speaker == null ? null : speaker.entry(payload.lineId());
        if (entry != null) {
            entry.timeline().pause(now, payload.ticks());
        }
    }

    /**
     * The speaker of a scene's latest shout over, which knocks a line aside as it shows: the newest showing bubble of the
     * scene with that flag, of another speaker; null if there is none.
     */
    private static @Nullable ClientSpeaker shouterOf(ClientBubble knocked, ClientSpeaker speaker) {
        if (knocked.cue().isEmpty()) {
            return null;
        }
        int sceneId = knocked.cue().get().sceneId();
        ClientSpeaker shouter = null;
        long latest = Long.MIN_VALUE;
        for (Map.Entry<ClientSpeaker, SpeakerBubbles<ClientBubble>> other : SPEAKERS.entrySet()) {
            if (other.getKey().equals(speaker)) {
                continue;
            }
            for (SpeakerBubbles.Entry<ClientBubble> entry : other.getValue().entries()) {
                ClientBubble bubble = entry.bubble();
                if (inScene(bubble, sceneId) && bubble.startsWith(SceneCue.SHOUT_OVER) && entry.timeline().start() >= latest) {
                    shouter = other.getKey();
                    latest = entry.timeline().start();
                }
            }
        }
        return shouter;
    }

    /**
     * Makes a cut line's bubble: the glyphs typed where its timeline stopped, which for a marked cut is its marker, then the
     * dash, wrapped again. Any of them not yet shown, and the dash, show at the cut. Its text has shown for good, so nothing
     * more is copied to the chat or voiced.
     */
    private static ClientBubble cut(ClientBubble bubble, BubbleTimeline timeline) {
        Font font = Minecraft.getInstance().font;
        // The dash may take one more row than the line had, so a cut line is fitted to the rows' cap too.
        BubbleLayout.Fitted<Style> fitted = BubbleLayout.fit(cutLine(bubble.line(), bubble.typed(timeline, now, 0f)),
                glyph -> ItemPictures.advance(font, glyph), BubbleLayout.MAX_WIDTH);
        ParsedLine<Style> line = fitted.line();
        List<List<Glyph<Style>>> rows = fitted.rows();
        int typingFrom = typingFrom(bubble.payload(), bubble.emotion());
        TypingSchedule schedule = bubble.schedule().cut(line.glyphs().size() - 1, timeline.lineTicks(now, 0f) - typingFrom);
        LineMotion motion = LineMotion.of(line.glyphs(), schedule, bubble.emotion(), typingFrom, openingTicks(bubble.emotion()),
                CustomMoves.of(bubble.emotion(), ClientHandshake.effectTimings()));
        bubble.revealedSoFar().set(line.glyphs().size());
        return new ClientBubble(bubble.payload(), line, bubble.chatCopy(), rows, schedule, motion, bubble.seed(),
                bubble.emotion(), bubble.voice(), bubble.revealedSoFar());
    }

    /**
     * Returns a line cut short: its first {@code count} glyphs, less any spaces they end in, then a dash after the last
     * letter, in its style and colour, as an ordinary letter; for a line cut before any letter, the dash alone, in the first
     * glyph's style.
     *
     * @param line  the line
     * @param count how many of its glyphs had typed
     * @return the cut line, with no {@code <cut>} marker
     */
    static ParsedLine<Style> cutLine(ParsedLine<Style> line, int count) {
        List<Glyph<Style>> glyphs = line.glyphs();
        int kept = Math.clamp(count, 0, glyphs.size());
        while (kept > 0 && Character.isWhitespace(glyphs.get(kept - 1).codePoint())) {
            kept--;
        }
        List<Glyph<Style>> cut = new ArrayList<>(glyphs.subList(0, kept));
        Glyph<Style> last = kept > 0 ? glyphs.get(kept - 1) : glyphs.isEmpty() ? null : glyphs.getFirst();
        cut.add(last == null ? new Glyph<>(DASH, Style.EMPTY, Set.of(), 0, 1f)
                : new Glyph<>(DASH, last.style(), last.effects(), 0, last.typingWeight(),
                        new Look(last.look().paint(), last.look().atom(), null, null), last.tagEffects()));
        return new ParsedLine<>(List.copyOf(cut), line.unknownTags(), line.hasMarkup(), line.unknownItems(), line.undegradable(),
                line.valueRefs(), line.missingValues());
    }

    /**
     * Advances the clock by one tick, unless the game is paused: drops the bubbles that are gone, fades the oldest past the
     * per-speaker limit, and for the bubbles that type copies a line to the chat as its text starts to show and plays the
     * voice as glyphs appear: at an entity's eyes while the client has the entity, at a point or above a block where its
     * bubble stands, and with no position for a screen spot. Called at the end of each client tick.
     *
     * @param minecraft the client
     */
    public static void tick(Minecraft minecraft) {
        if (minecraft.isPaused()) {
            return; // in singleplayer the server, and so every line's turn, is paused too
        }
        if (!frozen) {
            now++;
        }
        int limit = BarksConfig.client().bubblesPerSpeaker;
        for (Iterator<Map.Entry<ClientSpeaker, SpeakerBubbles<ClientBubble>>> it = SPEAKERS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<ClientSpeaker, SpeakerBubbles<ClientBubble>> speaker = it.next();
            SpeakerBubbles<ClientBubble> bubbles = speaker.getValue();
            bubbles.tick(now, limit);
            if (bubbles.entries().isEmpty()) {
                it.remove();
                continue;
            }
            // Where the voice plays: an entity the client doesn't have is silent, and a screen spot's has no position.
            boolean voiced = true;
            Vec3 voiceAt = null;
            switch (speaker.getKey()) {
                case ClientSpeaker.OfEntity(int id) -> {
                    Entity entity = minecraft.level == null ? null : minecraft.level.getEntity(id);
                    voiced = entity != null;
                    if (entity != null) {
                        voiceAt = new Vec3(entity.getX(), entity.getEyeY(), entity.getZ());
                    }
                }
                case ClientSpeaker.AtPoint(Vec3 point) -> voiceAt = point;
                case ClientSpeaker.AtBlock(BlockPos pos) -> voiceAt = BubbleRenderer.anchor(pos);
                case ClientSpeaker.OnScreen _ -> { }
            }
            for (SpeakerBubbles.Entry<ClientBubble> entry : bubbles.entries()) {
                type(entry, voiced, voiceAt);
            }
        }
    }

    /**
     * Posts the chat copy when the text starts to show, a countdown in it as it reads then, and plays the voice for the
     * glyphs that appeared since the last tick, if {@code voiced}: at {@code voiceAt}, or with no position if that is null.
     * With reduced motion the whole text appears when the thinking pause ends, without waiting for an opening, so the voice
     * blips once then and never again.
     */
    private static void type(SpeakerBubbles.Entry<ClientBubble> entry, boolean voiced, @Nullable Vec3 voiceAt) {
        BubbleTimeline timeline = entry.timeline();
        boolean reducedMotion = BarksConfig.client().reducedMotion;
        // A bubble that ended early is leaving: no chat copy if its text never showed, and no more blips.
        if (timeline.endedEarly() || now < timeline.textStart(reducedMotion)) {
            return;
        }
        ClientBubble bubble = entry.bubble();
        AtomicInteger revealed = bubble.revealedSoFar();
        if (revealed.get() < 0) {
            if ((bubble.payload().copyToChat() || BarksConfig.client().copyToChat) && !bubble.chatCopy().isEmpty()) {
                // A countdown in it reads as the bubble's does now, from the bubble's arrival.
                ChatCopy.post(bubble.payload().speakerName(), bubble.chatCopy(),
                        Math.clamp(now - timeline.start(), 0, Integer.MAX_VALUE));
            }
            revealed.set(0);
        }
        int visible;
        if (reducedMotion) {
            visible = bubble.line().glyphs().size();
        } else {
            visible = timeline.plain() ? bubble.schedule().visibleCount(now - timeline.typingStart())
                    : bubble.typed(timeline, now, 0f);
        }
        if (visible > revealed.get()) {
            if (voiced) {
                VoicePlayer.onReveal(bubble, voiceAt, visible);
            }
            revealed.set(visible);
        }
    }

    /** Forgets every bubble, when the client leaves a server. */
    public static void clear() {
        SPEAKERS.clear();
    }

    /**
     * Forgets the bubbles of points and blocks, when the client changes level, as it does on a change of dimension: they
     * stood in the level it left. If such a line is still playing on the server, it isn't shown again; an end for it is
     * ignored. An entity's bubbles stay, drawn again if the entity is in the new level too, and so do a screen spot's, as the
     * screen goes with the player. Called on the client thread, by the client's level-change event.
     */
    public static void levelChanged() {
        SPEAKERS.keySet().removeIf(speaker -> speaker instanceof ClientSpeaker.AtPoint || speaker instanceof ClientSpeaker.AtBlock);
    }

    /**
     * Returns a speaker's bubbles, oldest first.
     *
     * @param speaker the speaker
     * @return a read-only view of its bubbles; empty if it shows none
     */
    public static List<SpeakerBubbles.Entry<ClientBubble>> forSpeaker(ClientSpeaker speaker) {
        SpeakerBubbles<ClientBubble> bubbles = SPEAKERS.get(speaker);
        return bubbles == null ? List.of() : bubbles.entries();
    }

    /**
     * Returns a speaker's bubble of a line.
     *
     * @param speaker the speaker
     * @param lineId  the line's id
     * @return its entry, or null if the speaker doesn't show it
     */
    static SpeakerBubbles.@Nullable Entry<ClientBubble> entry(ClientSpeaker speaker, int lineId) {
        SpeakerBubbles<ClientBubble> bubbles = SPEAKERS.get(speaker);
        return bubbles == null ? null : bubbles.entry(lineId);
    }

    /**
     * Returns an entity's bubbles, oldest first.
     *
     * @param entityId the speaker's entity id
     * @return a read-only view of its bubbles; empty if it shows none
     */
    public static List<SpeakerBubbles.Entry<ClientBubble>> forEntity(int entityId) {
        return forSpeaker(new ClientSpeaker.OfEntity(entityId));
    }

    /** Returns every speaker's bubbles, by speaker: a read-only view. */
    public static Map<ClientSpeaker, SpeakerBubbles<ClientBubble>> all() {
        return Collections.unmodifiableMap(SPEAKERS);
    }

    /** The client tick clock that bubble timelines run on. */
    public static long now() {
        return now;
    }

    /**
     * Returns how far into the next tick the bubbles are drawn: the frame's own partial tick, or the held one while the
     * clock is frozen.
     *
     * @param partialTick the frame's partial tick
     * @return the partial tick the bubbles move by
     */
    public static float partialTick(float partialTick) {
        return frozen ? frozenPartial : partialTick;
    }

    /**
     * For tests only: stops the clock at a tick, so a screenshot catches every bubble at a chosen moment of its life. This
     * is {@link #freezeAt(long, float)} at a partial tick of 0.
     *
     * @param tick the client tick to hold the clock at
     */
    public static void freezeAt(long tick) {
        freezeAt(tick, 0f);
    }

    /**
     * For tests only: stops the clock at a tick and a partial tick, so a screenshot catches every bubble at a chosen moment
     * of its life. The partial tick lets a recording draw between ticks, at more frames a second than the game's 20 ticks.
     * Until {@link #unfreeze()}, {@link #now()} is {@code tick}, the bubbles are drawn at a partial tick of
     * {@code partial}, and {@link #tick} does all it does but advance the clock. The tick may be before the current one as
     * well as after it.
     *
     * @param tick the client tick to hold the clock at
     * @param partial how far into the next tick to draw the bubbles, from 0 up to but not including 1
     * @throws IllegalArgumentException if {@code partial} is not in {@code [0, 1)}, as NaN is not
     */
    public static void freezeAt(long tick, float partial) {
        if (!(partial >= 0f && partial < 1f)) {
            throw new IllegalArgumentException("A partial tick must be from 0 up to but not including 1: " + partial);
        }
        now = tick;
        frozenPartial = partial;
        frozen = true;
    }

    /** For tests only: lets the clock run on from where {@link #freezeAt} left it, at the frame's own partial tick. */
    public static void unfreeze() {
        frozen = false;
        frozenPartial = 0f;
    }
}
