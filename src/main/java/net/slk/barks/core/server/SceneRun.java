package net.slk.barks.core.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.server.BarkEngine.Line;
import net.slk.barks.core.server.BarkEngine.Speaker;
import net.slk.barks.core.server.BarkEngine.Start;
import net.slk.barks.core.server.SpeakerQueue.Ended;
import net.slk.barks.core.timing.BarkTiming;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One played scene, run on its server's thread: it holds its speakers, plays its turns in order across them, waits at its
 * waiting steps, and ends.
 *
 * <p>Starting claims every speaker of the scene's turns, and each that its replies hang under, through {@link Scenes}, and
 * the engine holds its queue: the line it is saying, if any, plays on, every part of a line cut by {@code <next>}, but no
 * other queued line starts until the scene lets it go. A speaker named only in turns a continue adds is claimed as it first
 * speaks, unless another scene holds it then: its turn is skipped, with a warning. A scene's line is one of the engine's
 * lines, with this scene and a handle of its own, sent the way any line is, but it never enters its speaker's queue: it waits
 * until the queue is done with the line it is saying, and the scene times it on its own clock, from its start through its
 * typing start (after thinking and opening) and typing end to its turn end (after the hold).
 *
 * <p>A one-of turn is picked as it comes up, or as the turn before it starts its last part and so must know whether the next
 * cuts it: one of its alternatives, uniformly at random from the engine's random source (see {@link BarkEngine#pickWith}),
 * takes its place and plays as any turn would. A conversation's flow has left out the alternatives whose checks fail.
 *
 * <p>The order: a turn starts a beat after the turns it waits for finish typing, plus its pause; the scene's first, and the
 * first after a waiting step, start as the scene does or carries on, plus theirs. A line at the same time starts on the tick
 * of the turn it reacts to, and the next turn waits for both. A line in parts is one turn, part k + 1 starting a beat after
 * part k finishes typing. A waiting step is reached when its turn would have started. Each turn's line is handed to the
 * BeforeSay listeners as its turn comes, with the scene's audience and range, and a listener that cancels it skips the turn,
 * so the next may start on that tick. The scene finishes once no step is left and every line it started has reached its turn
 * end.
 *
 * <p>The reactions: a cut in or a shout over lands in the typing of the turn it reacts to, in its last part for a line in
 * parts, at that part's {@code <cut>} in the server's translation, else at the reaction's delay, else halfway, plus its
 * pause, and never later than that part finishes typing. As its line shows, that part ends, its viewers told it was cut, or
 * knocked aside by a shout; the earlier parts play out. An aside lands the same way, at its delay, and holds briefly unless
 * its bark has a duration. It isn't a turn: it waits for its moment beside the steps, so nothing waits for it, but the scene
 * finishes only after it too. A flinch is a plain turn. Each line goes to a reader on protocol 5 with the scene's cue: the
 * scene's id, and the flags of its turn's reaction, with {@link SceneCue#CUT_AT_MARKER} on a part the next turn cuts at its
 * marker.
 *
 * <p>Interruptions: a trigger, from the scene's handle or a speaker of it getting hurt, is ignored before the scene starts,
 * once it has ended, and while an earlier interruption's response runs: until its pause is over, its reaction has finished
 * typing and each line it paused has finished typing again. Otherwise it is done as the next step of a pass (see
 * {@link #respond}). Its reaction plays beside the steps, and the next turn waits for it as it would for a turn; the lines it
 * paused finish typing later by the pause, and so the next turn waits for them too, while a cut in, an aside or a line at the
 * same time that comes after the pause began comes later by it. A cut in, a shout over or a line at the same time waits its
 * turn, as a plain one does, while the reaction is still to start or typing, and for good once its line was cut off. One
 * that ends the scene lets nothing more start, and ends it as its reaction's turn ends.
 *
 * <p>Replies: a waiting step that offers them opens a {@link ReplySet} as it is reached, before its waiting callbacks run,
 * and the set shows while the scene waits there. The step is left by the first pick the set accepts, which carries the scene
 * on with the turns its pick callbacks add, then the reply's own (see {@link #picked}); or by a continue or a timeout, which
 * close the set unpicked, a timeout running the timeout callbacks too. An interruption at the step plays as at any other, and
 * leaves the set showing, but one that ends the scene closes it unpicked as it triggers, though the scene ends only once its
 * reaction's turn is over; ending the scene any other way closes the set as it ends. A run with a reply limit, which a
 * trigger's start has, ends CANCELLED at a step that offers replies and has no timeout once the limit has passed since the
 * step was reached, each step counted afresh; a timeout of the step's own is kept instead, and a step with no replies has
 * no limit.
 *
 * <p>A conversation plays as a scene whose steps a {@link ConversationFlow} gives a moment at a time: it starts with a go-to
 * step, which is reached when a turn would start and begins its moment, whose steps take its place. A moment's replies are a
 * waiting step named after it, which only a pick, its time limit or the run's reply limit leaves: a pick plays the reply's
 * turns, then goes where it leads, the time limit goes to its moment, and the reply limit, for a moment with no time limit,
 * ends the conversation. A pick whose reply's check no longer holds is refused, and the reply withdrawn: a new set shows the
 * other replies, or with none left, the conversation goes to the time limit's moment (see {@link #withdraw}). Its handle
 * tells no one of the step (see {@link SceneHandle}). Each tick, a
 * conversation whose player has left (see {@link ConversationFlow#hasLeft}) ends as PLAYER_LEFT, before its speakers are
 * looked at, so a player who speaks in it, an echo of a reply say, or whose screen spot does, ends it as PLAYER_LEFT by
 * leaving, not SPEAKER_GONE; and its lines and replies always reach its player while within talking distance.
 *
 * <p>A private copy, the run of a per-player scene or conversation for one player (see {@link #privatePlayer()}), plays as
 * any run does, with these differences. Its audience is its player alone, so its lines and the replies it shows reach no one
 * else, and every reply is its player's to pick (see {@link ReplySet}). It claims its speakers for its player alone: it holds
 * no queue, so the lines said to its speakers play on for everyone else, and a turn of it waits only until its player has
 * seen to its end, every part, a line of its speaker's they were shown, from the speaker's queue or its shared scene (see
 * {@link BarkEngine#isShowing}). For its player, it wins over its speakers' other lines, which the engine holds back from them
 * (see {@link BarkEngine#start}), and an {@code interrupt()} line said to one of its speakers leaves it be. Its player isn't
 * {@link #player()}: a private copy of a scene is no conversation of theirs. A private copy of a scene ends as PLAYER_LEFT
 * once its player has left the server; walking away, dying or changing dimension doesn't end it, as none ends a shared
 * scene. A private copy of a conversation ends as any conversation does.
 *
 * <p>Ending early, the lines not yet started never show, and those showing play out on the client as they were sent, but a
 * line still paused is told to stay still, so it doesn't resume; the handles of lines whose turn isn't over end with the
 * scene. A stop, or a line that interrupts, aimed at one of its speakers, lets that speaker's lines play out too. Ending
 * releases every claim, and the held queues run again at once: a shared run lets its holds go, and every run lets its speakers'
 * queues start the lines that waited for it, a private copy's those that waited for its player.
 *
 * <p>Listeners, value sources and callbacks run in the middle of a pass, and may stop the scene, end it by saying an
 * interrupting line, or continue it: after each, the pass checks whether the scene still plays, and a call back into it that
 * would run a pass of its own ({@link #advance}) is left to the pass already running.
 */
final class SceneRun {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    private final BarkEngine engine;
    private final Scenes scenes;
    /** The scene's settings, or the conversation's it plays; a private copy's audience is its player. */
    final SceneSettings settings;
    /** What makes it a conversation's run; null for a scene's. */
    private final @Nullable ConversationFlow flow;
    /**
     * The player whose private copy the run is, of a per-player scene or conversation; null for a shared run. Kept apart from
     * {@link #player()}, which is a conversation's player only. Fixed as the run is made, so any thread may read it.
     */
    private final @Nullable UUID privatePlayer;
    /** The scene's id, which each of its lines' cues carries. */
    final int id;
    /**
     * The id its picks carry to the Picked listeners: a conversation's own, or a data file's scene's; empty for a scene built
     * in Java and a conversation built without one.
     */
    private final Optional<Identifier> source;
    final MinecraftServer server;
    private final SceneHandle handle;
    /**
     * The handle of the conversation the run plays, which the engine gives it before it is played; null for a scene's run. Set
     * before the run is played, and so before {@link Scenes} records its claims, a thread that finds the run among them sees it.
     */
    private @Nullable ConversationHandle conversation;
    private final String description;
    /**
     * How long it waits for a reply at a waiting step that offers replies and has no timeout, before it ends CANCELLED: a
     * trigger's start has a minute (see {@link net.slk.barks.core.data.StartContext#replyLimitTicks}); empty for no limit.
     */
    private final OptionalInt replyLimitTicks;
    /**
     * The speakers of the scene's own turns, and those its replies hang under, which it claims as it starts: for a
     * conversation, those of every moment.
     */
    private final Set<BarkSpeaker> speakers;
    /** The steps still to come, the next one first: a continue's turns go in at the front. */
    private final Deque<Next> steps = new ArrayDeque<>();
    /** The speakers the scene holds, with their records, in the order it claimed them. */
    private final Map<BarkSpeaker, Claim> claims = new LinkedHashMap<>();
    /** The turns that have started and not yet reached their turn end, in the order they started. */
    private final List<TurnRun> turns = new ArrayList<>();
    /** The asides taken from the steps that wait for their moment, in order: nothing waits for them. */
    private final List<Aside> asides = new ArrayList<>();
    /**
     * The turns the next one waits for to finish typing: the latest turn, with those at the same time as it and the
     * reactions of the interruptions since, and never an aside. Empty at the start and after a waiting step, where the next
     * turn waits for {@link #carryOnAt} instead.
     */
    private List<TurnRun> waitFor = new ArrayList<>();
    /** When a turn that waits for no other may start: as the scene starts, or carries on from a waiting step. */
    private long carryOnAt;
    /**
     * The latest turn started that isn't an aside: the one a line at the same time starts with, and a cut in, a shout over or
     * an aside lands in.
     */
    private @Nullable TurnRun reactedTo;
    /** The waiting step the scene is at, or null. */
    private @Nullable Waiting waiting;
    /** The replies the waiting step shows, from its being reached until it is left; null at a step without replies. */
    private @Nullable ReplySet replies;
    private @Nullable Line mostRecent;
    /** The latest interruption, from its trigger on: while its response runs, another trigger is ignored. */
    private @Nullable Response response;
    private boolean started;
    private boolean ended;
    /** Set while a pass runs, so a call back into the scene from a listener or a callback doesn't run a pass inside it. */
    private boolean advancing;

    /**
     * A step still to come: a turn; a waiting step's name, timeout and replies, if it offers any; or in a conversation, a go-to
     * step's moment.
     */
    record Next(@Nullable BarkTurn turn, @Nullable String waitingStep, OptionalInt timeoutTicks, @Nullable BarkReplies replies,
            @Nullable String goTo) {
        /** A turn. */
        static Next turn(BarkTurn turn) {
            return new Next(turn, null, OptionalInt.empty(), null, null);
        }

        /** A waiting step, with its timeout, if it has one, and its replies, if it offers any. */
        static Next waiting(String step, OptionalInt timeoutTicks, @Nullable BarkReplies replies) {
            return new Next(null, step, timeoutTicks, replies, null);
        }

        /** A conversation's go-to step, which begins its moment as it is reached. */
        static Next goTo(String moment) {
            return new Next(null, null, OptionalInt.empty(), null, moment);
        }
    }

    /** A speaker the scene holds: its record, and for a block speaker, the block there as it was claimed. */
    private record Claim(Speaker record, @Nullable Block block) {}

    /**
     * The waiting step the scene is at, the tick it got there, its timeout, and the run's reply limit at a step that offers
     * replies and has no timeout, else empty.
     */
    private record Waiting(String step, long reachedAt, OptionalInt timeoutTicks, OptionalInt replyLimitTicks) {}

    /** An aside taken from the steps, waiting for its moment: its turn, and the turn it reacts to. */
    private record Aside(BarkTurn turn, TurnRun target) {}

    /** A scene's line that has started: one part of a turn, with its times on the server's clock. */
    private static final class Played {
        final Line line;
        /** When it starts typing, after its thinking and opening, as it was timed: a pause doesn't move it. */
        final long typingStart;
        long typingEnd;
        long turnEnd;
        /**
         * The tick an interruption paused it on, and for how long; 0 ticks if it never paused. A line pauses once at most: the
         * response to a pause runs until the line has finished typing, and then it is no longer current.
         */
        long pausedAt;
        int pausedTicks;

        Played(Line line, long start) {
            this.line = line;
            this.typingStart = start + line.thinkingTicks + line.openingTicks;
            this.typingEnd = typingStart + line.typingTicks;
            this.turnEnd = typingEnd + line.holdTicks;
        }

        /** Pauses it from now: its typing end and turn end move by the pause, and so do its later parts', timed from them. */
        void pause(long now, int ticks) {
            pausedAt = now;
            pausedTicks = ticks;
            typingEnd += ticks;
            turnEnd += ticks;
        }

        /**
         * Whether it is paused now, not yet typing again, and neither cut nor cancelled since. The tick its pause ends on counts,
         * as a scene that ends after its interruption may end on that very tick.
         */
        boolean isPaused(long now) {
            return pausedTicks > 0 && now <= pausedAt + pausedTicks && now < typingEnd;
        }
    }

    /** A turn that has started: its line's handle, its parts, those started so far, its reaction and the turn it cuts. */
    private static final class TurnRun {
        final Handle handle;
        /** One per part that plays, in order: one for a line that {@code <next>} doesn't split. */
        final List<Line> lines;
        final List<Played> played = new ArrayList<>();
        final long start;
        /** The turn's reaction, or null for a plain one. */
        final @Nullable BarkReaction reaction;
        /** For a cut in or a shout over, the turn it cuts as its line shows; null for any other, or one with nothing to cut. */
        final @Nullable TurnRun cuts;
        /** Set when its line's handle is cancelled, a part couldn't start, or the turn was cut: no more parts start. */
        boolean stopped;
        /**
         * Set when the turn was cut, by a cut in, a shout over or an interruption, which may cut it between two parts: its
         * handle completes as INTERRUPTED, and nothing cuts it again.
         */
        boolean cut;
        /** The ticks an interruption's pause, between two parts, moved the next part's start by; 0 once that part starts. */
        int nextPartDelay;
        /** Set when an interruption that ends the scene paused the turn: no more parts start, and the turn ends with the scene. */
        boolean held;

        TurnRun(Handle handle, List<Line> lines, long start, @Nullable BarkReaction reaction, @Nullable TurnRun cuts) {
            this.handle = handle;
            this.lines = lines;
            this.start = start;
            this.reaction = reaction;
            this.cuts = cuts;
        }

        /** Who says the turn. */
        BarkSpeaker speaker() {
            return lines.getFirst().speaker.speaker;
        }

        /** The next part to start, or null when every part has started, or none more will. */
        @Nullable Line nextPart() {
            return stopped || played.size() == lines.size() ? null : lines.get(played.size());
        }

        /**
         * Whether the next part is due: a beat after the part before it finishes typing, plus any pause between them. The first
         * starts with the turn.
         */
        boolean nextPartIsDue(long now) {
            return nextPart() != null && !held && !played.isEmpty()
                    && now >= played.getLast().typingEnd + BarkTiming.BEAT_TICKS + nextPartDelay;
        }

        /** Whether the turn is between two parts: one has finished typing, and the next is still to start. */
        boolean isBetweenParts(long now) {
            return nextPart() != null && !played.isEmpty() && now >= played.getLast().typingEnd;
        }

        /** The tick the turn finishes typing: its last part's typing end, known once that part has started. */
        OptionalLong typingEnd() {
            if (nextPart() != null) {
                return OptionalLong.empty();
            }
            return OptionalLong.of(played.isEmpty() ? start : played.getLast().typingEnd);
        }

        /**
         * The tick the turn will finish typing if each part left starts on time, a beat after the part before it finishes
         * typing: its typing end, once its last part has started.
         */
        long plannedTypingEnd() {
            long end = played.isEmpty() ? start : played.getLast().typingEnd;
            if (nextPart() != null) {
                end += nextPartDelay;
                for (Line part : lines.subList(played.size(), lines.size())) {
                    end += BarkTiming.BEAT_TICKS + part.thinkingTicks + part.openingTicks + part.typingTicks;
                }
            }
            return end;
        }

        /** Whether the turn is over: no part is left to start, and each has reached its turn end. */
        boolean isOver(long now) {
            return nextPart() == null && played.stream().allMatch(part -> now >= part.turnEnd);
        }

        /** A tick of the turn's timeline as it was timed from its start, moved by each pause of its parts that began by then. */
        long movedByPauses(long at) {
            for (Played part : played) {
                if (part.pausedTicks > 0 && at >= part.pausedAt) {
                    at += part.pausedTicks;
                }
            }
            return at;
        }
    }

    /**
     * An interruption, from its trigger on. Its response runs until its pause is over, its reaction has finished typing and
     * each line it paused has finished typing again; one that ends the scene runs until the scene has ended.
     */
    private static final class Response {
        final BarkInterruption setting;
        /** The speaker that was hurt, for the hurt trigger; null for the mod's. */
        final @Nullable BarkSpeaker hurt;
        /** Set once the interruption is done, as the step of a pass after its trigger. */
        boolean done;
        /** The reaction still to start, or null once it has started or been skipped, or with none. */
        @Nullable BarkTurn reaction;
        /** For a reaction from the speaker of a line that keeps going, that line's turn, which it waits for; else null. */
        @Nullable TurnRun after;
        /** The reaction's turn, once it has started. */
        @Nullable TurnRun reacting;
        /** The lines it paused. */
        final List<Played> paused = new ArrayList<>();
        /** The tick its pause is over, if it paused a line or a turn between two parts; else 0. */
        long pausedUntil;

        Response(BarkInterruption setting, @Nullable BarkSpeaker hurt) {
            this.setting = setting;
            this.hurt = hurt;
        }

        /** Whether the response runs, so that another trigger is ignored. */
        boolean runs(long now) {
            if (!done || reaction != null || setting.ends()) {
                return true;
            }
            if (now < pausedUntil || reactionTypes(now)) {
                return true;
            }
            return paused.stream().anyMatch(part -> now < part.typingEnd);
        }

        /** Whether the reaction has started and is still typing. */
        boolean reactionTypes(long now) {
            return reacting != null && reacting.typingEnd().orElse(Long.MAX_VALUE) > now;
        }

        /** Whether the reaction may start: at once, or a beat after the turn of the kept line it waits for finishes typing. */
        boolean reactionIsDue(long now) {
            if (after == null) {
                return true;
            }
            OptionalLong end = after.typingEnd();
            return end.isPresent() && now >= end.getAsLong() + BarkTiming.BEAT_TICKS;
        }
    }

    /**
     * A line of the scene that an interruption interrupts, with its turn: a part still thinking, opening or typing, or null
     * for a turn between two of its parts, whose next part is still to start.
     */
    private record Current(TurnRun turn, @Nullable Played part) {
        BarkSpeaker speaker() {
            return turn.speaker();
        }
    }

    /**
     * Makes the run of a scene played on this server. It does nothing until {@link Scenes} starts it.
     *
     * @param source          the id of the data file's scene it plays, which its picks carry; empty for a scene built in Java
     * @param id              the scene's id, from the engine's count of played scenes
     * @param dropsCallbacks  asked just before each of the scene's callbacks would run: true drops it, as the server is
     *                        shutting down
     * @param replyLimitTicks how long it waits for a reply at a step with no timeout, or empty for no limit
     * @param privatePlayer   the player a per-player scene is played for, whose private copy the run is; null for a shared
     *                        scene
     */
    SceneRun(BarkEngine engine, Scenes scenes, BarkScene scene, Optional<Identifier> source, int id, MinecraftServer server,
            String description, BooleanSupplier dropsCallbacks, OptionalInt replyLimitTicks, @Nullable UUID privatePlayer) {
        this(engine, scenes, SceneSettings.of(scene), Scenes.speakers(scene.steps()), stepsOf(scene), null, privatePlayer, source, id,
                server, description, dropsCallbacks, replyLimitTicks);
    }

    /**
     * Makes the run of a conversation played on this server, with its player's: it plays the moments its flow gives it. It
     * does nothing until {@link Scenes} starts it.
     *
     * @param source          the conversation's id, which its picks carry; empty for one built without an id
     * @param id              the run's id, from the engine's count of played scenes
     * @param dropsCallbacks  asked just before each of its callbacks would run: true drops it, as the server is shutting down
     * @param replyLimitTicks how long it waits for a reply at a moment with no time limit, or empty for no limit
     */
    SceneRun(BarkEngine engine, Scenes scenes, ConversationFlow flow, Optional<Identifier> source, int id, MinecraftServer server,
            String description, BooleanSupplier dropsCallbacks, OptionalInt replyLimitTicks) {
        this(engine, scenes, flow.settings(), flow.speakers(), flow.firstSteps(), flow, flow.perPlayer() ? flow.player() : null, source,
                id, server, description, dropsCallbacks, replyLimitTicks);
    }

    private SceneRun(BarkEngine engine, Scenes scenes, SceneSettings settings, Set<BarkSpeaker> speakers, List<Next> first,
            @Nullable ConversationFlow flow, @Nullable UUID privatePlayer, Optional<Identifier> source, int id, MinecraftServer server,
            String description, BooleanSupplier dropsCallbacks, OptionalInt replyLimitTicks) {
        this.engine = engine;
        this.scenes = scenes;
        this.settings = privatePlayer == null ? settings : settings.privateTo(privatePlayer);
        this.flow = flow;
        this.privatePlayer = privatePlayer;
        this.source = source;
        this.id = id;
        this.server = server;
        this.description = description;
        this.speakers = speakers;
        this.handle = new SceneHandle(description, server, dropsCallbacks, this, flow != null, privatePlayer != null);
        this.replyLimitTicks = replyLimitTicks;
        steps.addAll(first);
    }

    private static List<Next> stepsOf(BarkScene scene) {
        return scene.steps().stream().map(step -> step.turn().map(Next::turn)
                .orElseGet(() -> Next.waiting(step.waitingStep().orElseThrow(), step.timeoutTicks(), step.replies().orElse(null)))).toList();
    }

    SceneHandle handle() {
        return handle;
    }

    /** Gives a conversation's run the conversation's handle, before the run is played. */
    void conversation(ConversationHandle handle) {
        conversation = handle;
    }

    /**
     * The handle of the conversation the run plays, the one {@code talk} returned. It may be asked from any thread.
     *
     * @return the handle, or null for a scene's run
     */
    @Nullable ConversationHandle conversation() {
        return conversation;
    }

    /**
     * The speakers of the scene's own turns, and those its replies hang under: it starts once none is in another scene that
     * it waits for (see {@link Scenes#holdsAgainst}).
     */
    Set<BarkSpeaker> speakers() {
        return speakers;
    }

    /**
     * The player whose private copy the run is, of a per-player scene or conversation. It may be asked from any thread.
     *
     * @return the player's UUID, or null for a shared run
     */
    @Nullable UUID privatePlayer() {
        return privatePlayer;
    }

    /**
     * What the log names the run by, to begin a sentence: by its conversation's id, or its data file's scene's, else by its
     * description, as "The conversation with Steve of …". That names the conversation's player, so a conversation built
     * without an id is named once for each player.
     */
    String logName() {
        if (source.isPresent()) {
            return (flow != null ? "The conversation " : "The scene ") + source.get();
        }
        return "The " + description;
    }

    /**
     * What kind of run a once-log takes the run as one of, by what it offers rather than its name
     * ({@link ReplySet#firstShown}): "Conversations built without an id" or "Scenes built in Java", to begin a sentence;
     * null for a run with an id, which a once-log knows by its {@link #logName}. The name of a run with no id names its
     * player, so known by it, each player's run would be logged, and the keys a once-log keeps would fill with them,
     * leaving a data file's conversation unlogged until the data reloads.
     */
    @Nullable String logKind() {
        if (source.isPresent()) {
            return null;
        }
        return flow != null ? "Conversations built without an id" : "Scenes built in Java";
    }

    boolean isEnded() {
        return ended;
    }

    /**
     * Starts the scene, on its server's thread: claims every speaker of its turns, holding its queue if the run is shared, and
     * plays as far as it can on this tick.
     */
    void start() {
        if (ended || started) {
            return;
        }
        started = true;
        carryOnAt = engine.now(server);
        List<Ended<Line>> replaced = new ArrayList<>();
        for (BarkSpeaker speaker : speakers) {
            claims.put(speaker, new Claim(engine.claim(speaker, server, replaced, privatePlayer == null), SpeakerPlaces.blockAt(speaker)));
            scenes.claim(speaker, this);
        }
        // A record left over from another entity with a speaker's UUID, or from another level, was gone: its lines end.
        engine.finish(replaced, null);
        tick();
    }

    /**
     * Plays the scene on the engine's tick, after the speakers': a conversation's player who has left ends it as PLAYER_LEFT,
     * first, as that player may be one of its speakers, and so does the player of a private copy of a scene who has left the
     * server; then a speaker that is gone ends it, as does a block speaker whose block was broken or replaced; otherwise it
     * plays on, and the replies it shows reach the players who have come.
     */
    void tick() {
        if (ended || !started) {
            return;
        }
        if (hasLeft()) {
            end(BarkOutcome.PLAYER_LEFT);
            return;
        }
        if (claims.values().stream().anyMatch(claim -> claim.record().isGone() || !SpeakerPlaces.keeps(claim.record().speaker, claim.block()))) {
            end(BarkOutcome.SPEAKER_GONE);
            return;
        }
        advance();
        ReplySet showing = replies;
        if (!ended && showing != null) {
            showing.tick();
        }
    }

    /**
     * Whether the run's player has left it: a conversation's, as {@link ConversationFlow#hasLeft} tells; a private copy of a
     * scene's, once they are no longer on the server, as walking away, dying or changing dimension ends no scene.
     */
    private boolean hasLeft() {
        if (flow != null) {
            return flow.hasLeft(server, held());
        }
        return privatePlayer != null && server.getPlayerList().getPlayer(privatePlayer) == null;
    }

    /**
     * Whether a player is still seeing a turn of a speaker's in the scene: a part of one that isn't over was sent to them as
     * a bubble. A private copy with the speaker waits until they aren't, for a shared scene (see {@link BarkEngine#isShowing}).
     *
     * @param speaker the speaker
     * @param player  the player's UUID
     * @param now     the engine's tick
     */
    boolean isShowing(BarkSpeaker speaker, UUID player, long now) {
        for (TurnRun turn : turns) {
            if (turn.speaker().equals(speaker) && !turn.isOver(now)
                    && turn.played.stream().anyMatch(part -> part.line.viewers.contains(player))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Plays the scene as far as it can on this tick, one step at a time: a part due starts, a turn that is over finishes, an
     * aside lands, a waiting step is reached or left, the next turn starts or is skipped, or the scene finishes. A call made
     * from inside a pass, by a continue in a waiting callback say, leaves the work to that pass, which looks again after each
     * step.
     */
    void advance() {
        if (advancing || ended || !started) {
            return;
        }
        advancing = true;
        try {
            long now = engine.now(server);
            while (!ended && step(now)) {
                // Each step may run mod code, which may end the scene: the loop checks before the next.
            }
        } finally {
            advancing = false;
        }
    }

    /** Does the next thing due on this tick, if any: true if it did something, so the pass should look again. */
    private boolean step(long now) {
        Response r = response;
        if (r != null && !r.done) {
            respond(r, now);
            return true;
        }
        for (TurnRun turn : List.copyOf(turns)) {
            if (turn.nextPartIsDue(now)) {
                startPart(turn, turn.nextPart(), now);
                return true;
            }
            if (turn.isOver(now)) {
                turns.remove(turn);
                turn.handle.complete(BarkOutcome.FINISHED); // a turn cut short has completed already
                return true;
            }
        }
        // Taken from the response only once begin is done: until then its trigger is still being answered.
        if (r != null && r.reaction != null && r.reactionIsDue(now) && begin(r.reaction, null, now, () -> {}, r)) {
            r.reaction = null;
            return true;
        }
        if (r != null && r.setting.ends()) {
            // Nothing more starts, and the scene ends once the reaction's turn is over.
            if (r.reaction == null && (r.reacting == null || !turns.contains(r.reacting))) {
                end(BarkOutcome.INTERRUPTED);
            }
            return false;
        }
        for (Aside aside : List.copyOf(asides)) {
            // One taken by the scene's end, or started by a call back into the scene, is no longer waiting.
            if (asides.contains(aside) && now >= landing(aside.target(), aside.turn()).orElse(Long.MAX_VALUE)
                    && begin(aside.turn(), aside.target(), now, () -> asides.remove(aside), null)) {
                return true;
            }
        }
        if (waiting != null) {
            return leaveWaiting(waiting, now);
        }
        Next next = steps.peekFirst();
        if (next == null) {
            if (turns.isEmpty() && asides.isEmpty() && (r == null || r.reaction == null)) {
                end(BarkOutcome.FINISHED);
            }
            return false;
        }
        if (next.turn() == null) {
            OptionalLong due = due(0);
            if (due.isEmpty() || now < due.getAsLong()) {
                return false;
            }
            if (next.goTo() != null) {
                return goTo(next.goTo(), now);
            }
            steps.pollFirst();
            // The reply limit holds at a step that offers replies and has no timeout of its own, from now.
            waiting = new Waiting(next.waitingStep(), now, next.timeoutTicks(),
                    next.replies() != null && next.timeoutTicks().isEmpty() ? replyLimitTicks : OptionalInt.empty());
            if (next.replies() != null && !openReplies(next.replies())) {
                return false;
            }
            handle.reached(next.waitingStep());
            return true;
        }
        if (!next.turn().alternatives().isEmpty()) {
            pickAhead();
            return true;
        }
        if (reactedTo != null && next.turn().reaction().map(BarkReaction::isAside).orElse(false)) {
            // An aside isn't a turn: it waits for its moment beside the steps, which go on meanwhile.
            steps.pollFirst();
            asides.add(new Aside(next.turn(), reactedTo));
            return true;
        }
        return startTurn(next.turn(), now);
    }

    /**
     * Reaches a conversation's go-to step: its moment begins, the replies' checks running, and its steps take the go-to's
     * place. A moment the conversation already began on this tick waits for the next (see {@link ConversationFlow#begin}).
     *
     * @return true if the moment began
     */
    private boolean goTo(String moment, long now) {
        List<Next> begun = Objects.requireNonNull(flow).begin(moment, server, now);
        if (begun == null || ended) {
            return false; // it waits a tick, or a check ended the conversation
        }
        steps.pollFirst();
        for (int i = begun.size() - 1; i >= 0; i--) {
            steps.addFirst(begun.get(i));
        }
        return true;
    }

    /**
     * At a waiting step: a continue carries on with its turns first, and else a timeout that has run out carries on, and runs
     * the timeout callbacks; a conversation's goes to its time limit's moment instead. Either closes the step's replies,
     * unpicked. A reply limit that has run out ends the run CANCELLED, which closes them too, without the timeout callbacks.
     * A timeout or a reply limit first takes the step from the handle, so a continue from another thread on the same tick
     * either comes first and carries the run on, or is told false.
     */
    private boolean leaveWaiting(Waiting at, long now) {
        List<BarkTurn> added = handle.takeContinue();
        if (added != null) {
            pushFront(added);
            closeReplies();
            carryOn(now);
            return true;
        }
        OptionalInt timeout = at.timeoutTicks();
        if (timeout.isPresent() && now >= at.reachedAt() + timeout.getAsInt() && handle.timeOut(at.step())) {
            closeReplies();
            carryOn(at.reachedAt() + timeout.getAsInt());
            if (flow != null) {
                steps.addFirst(Next.goTo(flow.timeLimitMoment(at.step())));
            } else {
                handle.timedOut(at.step());
            }
            return true;
        }
        OptionalInt limit = at.replyLimitTicks();
        if (limit.isPresent() && now >= at.reachedAt() + limit.getAsInt() && handle.timeOut(at.step())) {
            // No one answered what a trigger started: it ends, and lets its NPC go.
            end(BarkOutcome.CANCELLED);
        }
        return false;
    }

    /**
     * Picks an alternative for each one-of among the next steps, up to the first turn that isn't an aside, so the turns that
     * come next are known: each picked turn takes its one-of's place.
     */
    private void pickAhead() {
        List<Next> ahead = new ArrayList<>();
        while (steps.peekFirst() != null && steps.peekFirst().turn() != null) {
            Next next = steps.pollFirst();
            List<BarkTurn> alternatives = next.turn().alternatives();
            if (!alternatives.isEmpty()) {
                next = Next.turn(alternatives.get(engine.picks(server).nextInt(alternatives.size())));
            }
            ahead.add(next);
            if (!next.turn().reaction().map(BarkReaction::isAside).orElse(false)) {
                break;
            }
        }
        for (int i = ahead.size() - 1; i >= 0; i--) {
            steps.addFirst(ahead.get(i));
        }
    }

    /** Puts turns at the front of the steps still to come, in their order. */
    private void pushFront(List<BarkTurn> turns) {
        for (int i = turns.size() - 1; i >= 0; i--) {
            steps.addFirst(Next.turn(turns.get(i)));
        }
    }

    /**
     * Opens the replies of the waiting step just reached, under the speaker they hang under, and shows them. The line that
     * asks is that speaker's latest whose turn hasn't ended; it may have none.
     *
     * @return false if a reply's value source ended the scene as they were shown
     */
    private boolean openReplies(BarkReplies offered) {
        BarkSpeaker under = offered.under().orElseThrow(); // a built scene's replies always hang under someone
        Line asking = null;
        for (int i = turns.size() - 1; i >= 0 && asking == null; i--) {
            TurnRun turn = turns.get(i);
            if (turn.speaker().equals(under) && !turn.played.isEmpty()) {
                asking = turn.played.getLast().line;
            }
        }
        // Held before it shows, so that a value source that ends the scene meanwhile closes it.
        ReplySet set = engine.openReplies(this, offered.replies(), claims.get(under).record(), asking);
        replies = set;
        set.show();
        return !ended;
    }

    /** Closes the replies the waiting step shows, if any: with the reply picked, if a pick was accepted, else unpicked. */
    private void closeReplies() {
        ReplySet showing = replies;
        replies = null;
        if (showing != null) {
            showing.close();
        }
    }

    /**
     * Takes a pick that the step's replies accepted, on the server thread. The pick callbacks run while the step is still
     * open, so a continue inside them queues its turns; then the Picked listeners hear it, even if a callback stopped the
     * scene; then the step is left, those turns and then the reply's own are put first, then in a conversation a go-to where
     * the reply leads, the replies close with the pick, and the scene carries on from now. A callback or a listener may stop
     * the scene: then nothing more is done, and the replies closed with the pick as it ended. A pass that the callbacks or the
     * listeners would start is left until they are done, so the step can't time out under them.
     *
     * @return false if the pick counts for nothing: the scene left the step first, by a continue from another thread, or it
     *         is ending, as an interruption that ends it plays out
     */
    boolean picked(ReplySet set, int index, ServerPlayer player) {
        Waiting at = waiting;
        if (ended || at == null || set != replies || (response != null && response.setting.ends())) {
            return false;
        }
        BarkReply reply = set.reply(index);
        BarkPick pick = BarkPick.of(at.step(), reply, player, source.orElse(null), set.speaker());
        boolean outside = !advancing;
        advancing = true;
        boolean taken;
        try {
            taken = handle.picked(pick);
            if (taken) {
                PickListeners.fire(pick);
            }
        } finally {
            if (outside) {
                advancing = false;
            }
        }
        if (!taken) {
            return false;
        }
        List<BarkTurn> added = handle.takePickTurns();
        if (ended) {
            return true;
        }
        if (flow != null) {
            reply.moment().ifPresent(moment -> steps.addFirst(Next.goTo(moment)));
        }
        pushFront(reply.turns());
        pushFront(added);
        closeReplies();
        carryOn(engine.now(server));
        advance();
        return true;
    }

    /**
     * Whether a reply picked at the step is still offered, asked as the pick is taken, on the server thread: a scene's always
     * is, as its replies have no checks; a conversation's while its check, if it has one, holds for the conversation's player
     * (see {@link ConversationFlow#stillPasses}).
     *
     * @param reply the reply picked
     */
    boolean stillOffers(BarkReply reply) {
        Waiting at = waiting;
        return flow == null || at == null || flow.stillPasses(reply, server, at.step());
    }

    /**
     * Withdraws a reply whose check no longer held as it was picked, on the server thread: nothing runs, and the scene stays
     * at the step, its time limit counting on from when the step was reached. If other replies are left, the set that
     * continues the step's replies takes their place at once (see {@link BarkEngine#continueReplies}), with their readers and
     * audience: the old set closes sending nothing, and the new one, held before it shows, so that a value source that ends
     * the scene meanwhile closes it, is shown to the old one's readers (see {@link ReplySet#showToReadersOf}). If none is
     * left, which can only be when every reply of the moment has a check, so that it has a time limit, the replies close
     * unpicked and the conversation goes at once to the time limit's moment, as when no reply passes as the moment begins.
     *
     * @param set   the set the reply was picked from
     * @param index the reply's index in it
     * @return false if the scene left the step first, or is ending: then nothing is withdrawn
     */
    boolean withdraw(ReplySet set, int index) {
        Waiting at = waiting;
        if (ended || at == null || set != replies || (response != null && response.setting.ends())) {
            return false;
        }
        if (set.size() > 1) {
            ReplySet continued = engine.continueReplies(set, index);
            replies = continued;
            continued.showToReadersOf(set);
            return true;
        }
        if (!handle.timeOut(at.step())) {
            return false;
        }
        closeReplies();
        carryOn(engine.now(server));
        steps.addFirst(Next.goTo(Objects.requireNonNull(flow).timeLimitMoment(at.step())));
        advance();
        return true;
    }

    private void carryOn(long at) {
        waiting = null;
        waitFor = new ArrayList<>();
        reactedTo = null;
        carryOnAt = at;
    }

    /**
     * When a turn that waits its turn may start: a beat after the turns it waits for finish typing, or as the scene starts or
     * carries on, plus its pause.
     *
     * @return the tick, or empty while one of those turns still has a part to start, or an interruption's reaction is still
     *         to start
     */
    private OptionalLong due(int pause) {
        if (response != null && response.reaction != null) {
            return OptionalLong.empty();
        }
        long from = carryOnAt;
        if (!waitFor.isEmpty()) {
            long latest = Long.MIN_VALUE;
            for (TurnRun turn : waitFor) {
                OptionalLong end = turn.typingEnd();
                if (end.isEmpty()) {
                    return OptionalLong.empty();
                }
                latest = Math.max(latest, end.getAsLong());
            }
            from = latest + BarkTiming.BEAT_TICKS;
        }
        return OptionalLong.of(from + pause);
    }

    /**
     * Starts the next turn if it is due, as {@link #begin} does. A turn waits its turn: a beat after the turns before it finish
     * typing, plus its pause. A line at the same time starts with the turn it reacts to, plus its pause, and a cut in or a
     * shout over when it lands in that turn's typing (see {@link #landing}); an interruption's pause of that turn, begun before
     * then, moves either by the pause. The turn a reaction reacts to is the latest that started, so after a turn that was
     * skipped it is the one before that. A reaction never reacts to its own speaker's line: one that would, as the turn
     * skipped was the only one between them, waits its turn instead, and so does one whose line an interruption cut, or while
     * an interruption's reaction is still to start or typing: it waits for the response, as a plain turn does.
     *
     * @return true if the turn started or was skipped
     */
    private boolean startTurn(BarkTurn turn, long now) {
        BarkReaction reaction = turn.reaction().orElse(null);
        TurnRun target = reaction != null && (reaction.isAtSameTime() || reaction.cutsIn()) ? reactedTo : null;
        if (target != null && (target.speaker().equals(turn.speaker()) || target.cut
                || (response != null && (response.reaction != null || response.reactionTypes(now))))) {
            target = null;
        }
        OptionalLong due;
        if (target == null) {
            due = due(turn.pauseBeforeTicks());
        } else if (reaction.isAtSameTime()) {
            due = OptionalLong.of(target.movedByPauses(target.start + turn.pauseBeforeTicks()));
        } else {
            due = landing(target, turn);
        }
        if (due.isEmpty() || now < due.getAsLong()) {
            return false;
        }
        return begin(turn, target, now, steps::pollFirst, null);
    }

    /**
     * When a cut in, a shout over or an aside lands in the typing of the turn it reacts to: at its last part's typing start,
     * plus the ticks into it and the reaction's pause, and never later than that part finishes typing. A cut lands at the
     * part's {@code <cut>} in the server's translation, else at the reaction's delay, else halfway; an aside at its delay. If
     * an interruption paused that part before it would land, it lands later by the pause, at the same point of the typing.
     *
     * @param target the turn it reacts to
     * @param turn   the turn that reacts
     * @return the tick, or empty while the target still has a part to start
     */
    private static OptionalLong landing(TurnRun target, BarkTurn turn) {
        if (target.nextPart() != null) {
            return OptionalLong.empty();
        }
        if (target.played.isEmpty()) {
            return OptionalLong.of(target.start + turn.pauseBeforeTicks()); // nothing of it showed: it lands as that turn began
        }
        Played last = target.played.getLast();
        BarkReaction reaction = turn.reaction().orElseThrow();
        int into = reaction.isAside() ? reaction.delayTicks().orElse(BarkTiming.ASIDE_DELAY_TICKS)
                : last.line.cutTicks.orElse(reaction.delayTicks().orElse(last.line.typingTicks / 2));
        long at = last.typingStart + into + turn.pauseBeforeTicks();
        if (last.pausedTicks > 0 && at >= last.pausedAt) {
            at += last.pausedTicks;
        }
        return OptionalLong.of(Math.min(at, last.typingEnd));
    }

    /**
     * Starts a turn that is due, if its speaker is free: claimed by this scene, and done with any line of its own, every part
     * of it, or for a private copy, with any line of the speaker's its player still sees, every part of it, from the speaker's
     * queue or its shared scene (see {@link BarkEngine#isShowing}). Its line goes to the BeforeSay listeners first, which
     * {@link BeforeSayListeners#scene()} tells it is this scene's, and one cancelled, or with nothing to show, skips the turn,
     * as does a speaker that another scene holds, a shared one for a shared run and another of its player's for a private
     * copy, with a warning. An aside holds briefly, unless its bark has a duration, and nothing waits for it. An interruption's
     * reaction plays beside the steps too, but the next turn waits for it, unless the scene ends after it.
     *
     * @param target     the turn it reacts to, for a line at the same time, a cut in, a shout over or an aside; else null
     * @param take       takes the turn from where it waited, the steps or the asides, as it starts or is skipped
     * @param reactionOf the interruption whose reaction the turn is; null for any other turn
     * @return true if the turn started or was skipped
     */
    private boolean begin(BarkTurn turn, @Nullable TurnRun target, long now, Runnable take, @Nullable Response reactionOf) {
        Claim claim = claims.get(turn.speaker());
        if (claim == null) {
            if (scenes.holdsAgainst(turn.speaker(), this)) {
                take.run();
                LOGGER.warn("{} of {} was skipped: its speaker, {}, is in another scene", reactionOf != null ? "An interruption's reaction"
                        : "A turn", description, turn.speaker());
                return true;
            }
            claim = claim(turn.speaker());
            if (ended) {
                return false;
            }
        }
        if (privatePlayer == null ? claim.record().queue.busy() : engine.isShowing(claim.record(), privatePlayer, now)) {
            // The speaker finishes its own line first, every part of it; for a private copy, the line its player sees, every
            // part of it, from its queue or its shared scene.
            return false;
        }
        take.run();
        Bark bark = BeforeSayListeners.fire(turn.speaker(), withScene(Definitions.current().applyLineSettings(turn.bark())), handle);
        if (ended) {
            return false;
        }
        if (bark == null) {
            return true; // a listener cancelled the line: its turn is skipped, and the next may start at once
        }
        BarkReaction reaction = turn.reaction().orElse(null);
        boolean aside = reaction != null && reaction.isAside();
        Handle lineHandle = engine.newHandle(BarkEngine.describe(turn.speaker(), bark), server);
        OptionalInt hold = aside && bark.durationTicks().isEmpty() ? OptionalInt.of(BarkTiming.ASIDE_HOLD_TICKS) : bark.durationTicks();
        List<Line> lines = engine.sceneLines(claim.record(), bark, lineHandle, this, hold);
        if (lines.isEmpty()) {
            lineHandle.complete(BarkOutcome.FINISHED); // nothing to show: as an ordinary line, it finishes at once
            return true;
        }
        TurnRun run = new TurnRun(lineHandle, lines, now, reaction, reaction != null && reaction.cutsIn() ? target : null);
        turns.add(run);
        if (reactionOf != null) {
            reactionOf.reacting = run;
            if (!reactionOf.setting.ends()) {
                waitFor.add(run);
            }
        } else if (!aside) {
            if (reaction != null && reaction.isAtSameTime() && target != null) {
                waitFor.add(run);
            } else {
                waitFor = new ArrayList<>(List.of(run));
                // The turn after this one waits for an interruption's reaction still typing too.
                TurnRun typing = response != null && response.reactionTypes(now) ? response.reacting : null;
                if (typing != null) {
                    waitFor.add(typing);
                }
            }
            reactedTo = run;
        }
        startPart(run, lines.getFirst(), now);
        return true;
    }

    /** Claims a speaker named only in turns a continue added, as it first speaks, holding its queue if the run is shared. */
    private Claim claim(BarkSpeaker speaker) {
        List<Ended<Line>> replaced = new ArrayList<>();
        Claim claim = new Claim(engine.claim(speaker, server, replaced, privatePlayer == null), SpeakerPlaces.blockAt(speaker));
        claims.put(speaker, claim);
        scenes.claim(speaker, this);
        engine.finish(replaced, null);
        return claim;
    }

    /** A turn's line as its turn comes: the turn's bark, with the scene's audience and range. */
    private Bark withScene(Bark bark) {
        Bark.Builder line = bark.toBuilder();
        settings.audience().ifPresent(line::audience);
        settings.range().ifPresent(line::range);
        return line.build();
    }

    /** The records of the speakers the scene holds. */
    private List<Speaker> held() {
        return claims.values().stream().map(Claim::record).toList();
    }

    /**
     * The player whom the scene's lines and replies always reach, whatever their range and audience: a conversation's player,
     * while in the game and within talking distance.
     *
     * @return the player's UUID, or null for a scene's run, or while the player is out of the game or too far
     */
    @Nullable UUID alwaysReaches() {
        return flow == null || ended ? null : flow.alwaysReaches(server, held());
    }

    /**
     * The conversation's player, whose replies are theirs unless they say otherwise. A private copy of a scene has none: its
     * player is {@link #privatePlayer()}.
     *
     * @return the player's UUID, or null for a scene's run, whose replies are anyone's unless they say otherwise
     */
    @Nullable UUID player() {
        return flow == null ? null : flow.player();
    }

    /**
     * Sends a part of a turn, with its cue, and times it. The first part fires the Started event; a cut in's or a shout
     * over's first cuts the turn it reacts to as it shows, before its event, and that turn's handle completes after it.
     */
    private void startPart(TurnRun turn, Line line, long now) {
        boolean cutAtMarker = line.isLast() && line.cutTicks.isPresent() && cutsNext(turn);
        line.cueFlags = flagsOf(turn.reaction) | (cutAtMarker ? SceneCue.CUT_AT_MARKER : 0);
        Start start = engine.start(line);
        if (start == null) {
            // Ended as its values were worked out, with the scene or its handle: nothing was sent.
            turn.stopped = true;
            return;
        }
        turn.played.add(new Played(line, now));
        turn.nextPartDelay = 0;
        mostRecent = line;
        if (!line.isFirst()) {
            return;
        }
        TurnRun cut = turn.cuts;
        int how = turn.reaction != null && turn.reaction.shoutsOver() ? EndBarkPayload.HOW_KNOCKED : EndBarkPayload.HOW_CUT;
        boolean wasCut = cut != null && cut(cut, how, now);
        engine.started(start);
        if (wasCut) {
            cut.handle.complete(BarkOutcome.INTERRUPTED);
        }
    }

    /** The cue flags a turn's reaction gives its lines: an aside, a flinch and a shout over say so, and the others nothing. */
    private static int flagsOf(@Nullable BarkReaction reaction) {
        if (reaction == null) {
            return 0;
        }
        if (reaction.isAside()) {
            return SceneCue.ASIDE;
        }
        if (reaction.flinches()) {
            return SceneCue.FLINCH;
        }
        return reaction.shoutsOver() ? SceneCue.SHOUT_OVER : 0;
    }

    /**
     * Whether the scene's next turn, past any asides, cuts this one in or shouts it over: only the turn reacted to can be cut,
     * and nothing that cuts comes right after a waiting step. A one-of among them is picked now, to know.
     */
    private boolean cutsNext(TurnRun turn) {
        if (turn != reactedTo) {
            return false;
        }
        pickAhead();
        for (Next next : steps) {
            if (next.turn() == null) {
                return false;
            }
            BarkReaction reaction = next.turn().reaction().orElse(null);
            if (reaction == null || !reaction.isAside()) {
                return reaction != null && reaction.cutsIn();
            }
        }
        return false;
    }

    /**
     * Cuts the turn a cut in or shout over reacts to, as the cutting line shows, unless it has finished typing: its last part
     * is cut short now (see {@link #cutShort}), and its earlier parts play out. A turn over, cancelled or cut already, or one
     * done typing as the cutting line came late, isn't cut.
     *
     * @param how {@link EndBarkPayload#HOW_CUT} or {@link EndBarkPayload#HOW_KNOCKED}
     * @return true if it was cut, so its handle is to complete as INTERRUPTED
     */
    private boolean cut(TurnRun target, int how, long now) {
        if (!turns.contains(target) || target.played.isEmpty() || target.cut) {
            return false;
        }
        Played last = target.played.getLast();
        if (now > last.typingEnd) {
            return false;
        }
        cutShort(target, last, how, now);
        return true;
    }

    /**
     * Cuts a part of a turn short, now: its viewers are sent its end as INTERRUPTED, with how it was cut, and no later part of
     * the turn starts.
     *
     * @param how {@link EndBarkPayload#HOW_CUT} or {@link EndBarkPayload#HOW_KNOCKED}
     */
    private void cutShort(TurnRun turn, Played part, int how, long now) {
        turn.stopped = true;
        turn.cut = true;
        engine.sendEnd(part.line, BarkOutcome.INTERRUPTED, how);
        part.typingEnd = now;
        part.turnEnd = now;
    }

    /**
     * Whether a scene line, as it starts, is still to be shown: neither the scene nor the line's handle has ended. A value
     * source may end either while the line's values are worked out.
     */
    boolean isLive(Line line) {
        return !ended && !line.handle.isDone();
    }

    /**
     * Cancels a turn's line, as its handle asks: each part still in its turn is ended, its viewers sent the end as for any
     * line, no later part starts, and the scene carries on as if the turn had ended now.
     */
    void cancelTurn(Handle lineHandle) {
        TurnRun turn = turns.stream().filter(t -> t.handle == lineHandle).findFirst().orElse(null);
        if (turn == null || ended) {
            return;
        }
        long now = engine.now(server);
        turn.stopped = true;
        for (Played part : turn.played) {
            if (now < part.turnEnd) {
                engine.sendEnd(part.line, BarkOutcome.CANCELLED);
                part.typingEnd = Math.min(part.typingEnd, now);
                part.turnEnd = now;
            }
        }
        turns.remove(turn);
        lineHandle.complete(BarkOutcome.CANCELLED);
        advance();
    }

    /**
     * Interrupts the scene with this setting, unless it hasn't started, has ended, or an earlier interruption's response
     * runs: then the trigger is ignored. The interruption is done as the next step of a pass, which is at once, or, for a
     * trigger from a listener or a callback in the middle of a pass, once that step is over.
     *
     * @param setting the interruption's setting: the scene's own, or the one given for this interruption
     * @param hurt    the speaker that was hurt, for the hurt trigger, which says the reaction unless the setting names who
     *                does; null for the mod's
     */
    void interrupt(BarkInterruption setting, @Nullable BarkSpeaker hurt) {
        if (!started || ended || (response != null && response.runs(engine.now(server)))) {
            return;
        }
        response = new Response(setting, hurt);
        advance();
    }

    /**
     * Does an interruption, as the step of a pass after its trigger. The current lines are the scene's lines still thinking,
     * opening or typing, those of two speakers talking at once included, and a line in the beat between two of its parts;
     * between turns and at a waiting step there are none.
     *
     * <p>An interruption that ends the scene first closes the replies the scene shows, unpicked: nothing can pick them now.
     * Then a line cut off ends now, its viewers told it was cut, and no later part of it starts; one between two parts
     * starts no more, and the part shown plays out. One that keeps going plays on. Then the reaction starts, at once, as a line
     * beside the steps, unless it comes from the speaker of a line that keeps going: that waits until a beat after the line's
     * turn finishes typing (see {@link #step}). Then a pause: each current line's viewers on protocol 5 are sent it, and its
     * times move by it (see {@link Played#pause}); a line between two parts starts its next later by it. It lasts its time,
     * or until the reaction has finished typing, if that is later; for a scene that ends after it, until the reaction's turn
     * ends, so that a paused line never resumes, and no later part of a line it paused starts. Last, the handles of the lines
     * cut off complete, after the reaction's Started event, as at a cut in. A scene that ends after it with no reaction to
     * wait for ends now.
     *
     * <p>The reaction's BeforeSay and Started listeners run in the middle of this, and may stop the scene: then nothing more
     * is done, and a line not yet paused plays out as it was sent.
     */
    private void respond(Response r, long now) {
        BarkInterruption setting = r.setting;
        if (setting.ends()) {
            closeReplies();
        }
        List<Current> current = current(now);
        List<TurnRun> cut = new ArrayList<>();
        if (setting.cutsOff()) {
            for (Current line : current) {
                if (line.part() != null) {
                    cutShort(line.turn(), line.part(), EndBarkPayload.HOW_CUT, now);
                } else {
                    line.turn().stopped = true;
                    line.turn().cut = true;
                }
                cut.add(line.turn());
            }
        }
        Optional<Bark> said = setting.reaction();
        if (said.isPresent()) {
            BarkTurn reaction = BarkTurn.of(reactionSpeaker(r, current), said.get());
            r.reaction = reaction;
            r.after = setting.keepsGoing() ? turnOf(current, reaction.speaker()) : null;
            // Taken from the response only once begin is done: until then its trigger is still being answered.
            if (r.after == null && begin(reaction, null, now, () -> {}, r)) {
                r.reaction = null;
            }
            if (ended) {
                return;
            }
        }
        OptionalInt pause = setting.pauseTicks();
        if (pause.isPresent()) {
            int ticks = pauseTicks(pause.getAsInt(), r, now);
            for (Current line : current) {
                TurnRun turn = line.turn();
                Played part = line.part();
                // A listener may have cancelled a line meanwhile, which then no longer pauses.
                if (!turns.contains(turn) || (part == null ? turn.nextPart() == null : now >= part.typingEnd)) {
                    continue;
                }
                if (part == null) {
                    turn.nextPartDelay += ticks;
                } else {
                    part.pause(now, ticks);
                    engine.sendPause(part.line, ticks);
                    r.paused.add(part);
                }
                r.pausedUntil = now + ticks;
                if (setting.ends()) {
                    turn.held = true;
                }
            }
        }
        r.done = true;
        if (setting.ends() && r.reaction == null && r.reacting == null) {
            end(BarkOutcome.INTERRUPTED); // the lines cut off end with it, as INTERRUPTED
            return;
        }
        cut.forEach(turn -> turn.handle.complete(BarkOutcome.INTERRUPTED));
    }

    /**
     * The scene's lines still thinking, opening or typing, and those between two of their parts, with their turns, in the
     * order they started. Only a turn's last part started can be typing: the next starts once it has finished.
     */
    private List<Current> current(long now) {
        List<Current> current = new ArrayList<>();
        for (TurnRun turn : turns) {
            if (turn.isBetweenParts(now)) {
                current.add(new Current(turn, null));
            } else if (!turn.played.isEmpty() && now < turn.played.getLast().typingEnd) {
                current.add(new Current(turn, turn.played.getLast()));
            }
        }
        return current;
    }

    /** The turn of the first of the current lines this speaker says, or null if it says none. */
    private static @Nullable TurnRun turnOf(List<Current> current, BarkSpeaker speaker) {
        for (Current line : current) {
            if (line.speaker().equals(speaker)) {
                return line.turn();
            }
        }
        return null;
    }

    /**
     * Who says an interruption's reaction: the speaker its setting names; else the hurt speaker; else the speaker of the first
     * current line; else of the scene's most recent line; else, before any line of it has started, of its first turn.
     */
    private BarkSpeaker reactionSpeaker(Response r, List<Current> current) {
        Optional<BarkSpeaker> named = r.setting.reactionSpeaker();
        if (named.isPresent()) {
            return named.get();
        }
        if (r.hurt != null) {
            return r.hurt;
        }
        if (!current.isEmpty()) {
            return current.getFirst().speaker();
        }
        return mostRecent != null ? mostRecent.speaker.speaker : speakers.iterator().next();
    }

    /**
     * How long an interruption pauses its lines: its own time, or until its reaction, if it has started, has finished typing,
     * if that is later. For a scene that ends after it, until the reaction's turn ends, as the scene does then.
     *
     * @param ticks the setting's pause
     */
    private int pauseTicks(int ticks, Response r, long now) {
        TurnRun reaction = r.reacting;
        if (reaction == null || reaction.played.isEmpty() || !turns.contains(reaction)) {
            return ticks; // still to start, skipped, or cancelled by its own listener
        }
        long until = reaction.plannedTypingEnd() + (r.setting.ends() ? reaction.lines.getLast().holdTicks : 0);
        return (int) Math.max(ticks, Math.min(Integer.MAX_VALUE, until - now));
    }

    /**
     * Ends the scene, if it hasn't ended: its lines not yet started never show, those showing play out on the client as
     * sent, but a line still paused is sent its end, telling a viewer on protocol 5 it stays still rather than resume, and the
     * replies it shows close. A speaker that {@code Barks.stop} or a line with {@code interrupt()} was aimed at is no
     * exception: its lines play out too. The handles of lines whose turn isn't over end with the scene, or as INTERRUPTED for
     * a line cut. Its speakers are let go first, a shared run's holds on their queues let go, and their queues run at once,
     * then the lines' handles and the scene's complete. A private copy holds no queue, so it leaves a shared run's hold be,
     * but its speakers' queues still run, starting a line that waited for its player. A scene that waits for another's
     * speakers is taken out of the queue. Once ended, the scene keeps none of its lines, so a handle a mod keeps holds none of
     * them.
     *
     * @param outcome how the scene ended
     */
    void end(BarkOutcome outcome) {
        if (ended) {
            return;
        }
        ended = true;
        long now = engine.now(server);
        if (response != null) {
            response.paused.stream().filter(part -> part.isPaused(now)).forEach(part -> engine.sendStill(part.line, outcome));
        }
        closeReplies();
        waiting = null;
        forgetLines();
        steps.clear();
        asides.clear();
        scenes.forget(this);
        List<Claim> released = List.copyOf(claims.values());
        claims.clear();
        // Every queue is let go before any runs: the lines that start may say, play or stop things themselves.
        if (privatePlayer == null) {
            released.forEach(claim -> claim.record().queue.hold(false));
        }
        released.forEach(claim -> engine.release(claim.record()));
        List<TurnRun> unfinished = List.copyOf(turns);
        turns.clear();
        // A turn cut, whose viewers were told it was interrupted, may not have completed yet: a listener may end the scene
        // between the cut and its handle's completion.
        unfinished.forEach(turn -> turn.handle.complete(turn.cut ? BarkOutcome.INTERRUPTED : outcome));
        handle.complete(outcome);
    }

    /**
     * Ends the scene as CANCELLED, sending nothing and letting no speaker go: the server has stopped, and its speakers are
     * forgotten with it, as are the replies it shows. The handles drop their callbacks as the server shuts down.
     */
    void cancelSilently() {
        if (ended) {
            return;
        }
        ended = true;
        if (replies != null) {
            replies.forget();
            replies = null;
        }
        waiting = null;
        forgetLines();
        steps.clear();
        asides.clear();
        claims.clear();
        List<TurnRun> unfinished = List.copyOf(turns);
        turns.clear();
        unfinished.forEach(turn -> turn.handle.complete(BarkOutcome.CANCELLED));
        handle.complete(BarkOutcome.CANCELLED);
    }

    /**
     * Lets go of what an ended scene still points to that the lists of its turns don't: each reaches a line, and through it a
     * speaker's record, its entity and its level, which a handle a mod keeps would otherwise keep alive.
     */
    private void forgetLines() {
        waitFor.clear();
        reactedTo = null;
        mostRecent = null;
        response = null;
    }
}
