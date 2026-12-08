package net.slk.barks.core.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.server.BarkEngine.Speaker;
import net.slk.barks.core.server.SceneRun.Next;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What makes a played scene's run a conversation's: it gives the run each moment's steps as the moment begins, and keeps the
 * conversation's player. It also checks what a conversation must be to play, for {@link BarkConversation.Builder#build()}.
 *
 * <p>A moment's steps are its turns, then its ending: its replies become a waiting step named after the moment, with its time
 * limit as the timeout; a next moment becomes a go-to step, which the run reaches as a turn would start, and which begins that
 * moment; the end becomes nothing. The replies' checks run as the moment begins, for the conversation's player: those that
 * fail are left out, and if none passes, the ending becomes a go-to the time limit's moment. A reply's check runs again as it
 * is picked (see {@link #stillPasses}). The run starts with a go-to the conversation's start, and after a pick it plays the
 * reply's turns, then goes to its moment, if it has one.
 *
 * <p>The player is kept by UUID and found among the server's players each time, so the flow keeps no player of its own; a
 * file's hooks, which it holds, keep the player among their roles, and so may a handle a mod keeps (see
 * {@link net.slk.barks.api.BarkConversationHandle}). The moment the conversation is in may be asked from any thread; everything
 * else runs on the server thread.
 *
 * <p>A data file's conversation is told as each moment begins, before its steps are worked out, and asked whether each of the
 * moment's turns is said, or for a one-of, which of its alternatives may be picked (see {@link Hooks} and {@link #begin}): its
 * marks and actions apply then, and its lines' checks run. One built in Java is told nothing, and says every turn.
 */
public final class ConversationFlow {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The moments a data file's conversation may also start at, by its start choices: see {@link #alsoStartingAt}. */
    private static final ScopedValue<List<String>> ALSO_STARTS = ScopedValue.newInstance();

    private final BarkConversation conversation;
    private final Map<String, BarkMoment> moments = new LinkedHashMap<>();
    private final UUID player;
    /** Told each moment as it begins, and asked which of its turns are said: {@link Hooks#NONE} for one built in Java. */
    private final Hooks hooks;
    /** The moment the conversation is in: set on the server thread as each begins, read from any thread. */
    private volatile @Nullable String moment;
    /** The tick moments last began on, and those that did, so a run of moments that shows nothing waits a tick to come round. */
    private long beganOn = Long.MIN_VALUE;
    private final Set<String> begunThisTick = new HashSet<>();
    private boolean warnedOfALoop;

    /**
     * Makes a conversation's flow, which does nothing until its run starts.
     *
     * @param conversation the conversation, which {@link #check} has passed
     * @param player       the UUID of the conversation's player
     * @param hooks        told each moment as it begins, before its steps are worked out, and asked which of its turns are said
     */
    ConversationFlow(BarkConversation conversation, UUID player, Hooks hooks) {
        this.conversation = conversation;
        this.player = player;
        this.hooks = hooks;
        conversation.moments().forEach(m -> moments.put(m.name(), m));
    }

    /**
     * What a data file's conversation is told, and asked, as it plays: as each moment begins, then whether each of its turns
     * is said, or for a one-of, whether each of its alternatives may be picked. They run on the server thread. It knows
     * nothing of data files, which implement it.
     */
    public interface Hooks {
        /** Tells nothing, and says every turn: a conversation built in Java. */
        Hooks NONE = new Hooks() {
            @Override
            public void momentBegins(String moment) {}

            @Override
            public boolean saysLine(String moment, int index) {
                return true;
            }

            @Override
            public boolean saysAlternative(String moment, int index, int alternative) {
                return true;
            }
        };

        /**
         * Hears a moment begin, before its turns are worked out and its replies' checks run.
         *
         * @param moment the moment's name
         */
        void momentBegins(String moment);

        /**
         * Asks whether a turn of a moment is said, as the moment begins, after {@link #momentBegins}. A turn that isn't is
         * left out of the moment this time.
         *
         * @param moment the moment's name
         * @param index the turn's index among the moment's turns
         * @return true to say it
         */
        boolean saysLine(String moment, int index);

        /**
         * Asks whether an alternative of a one-of turn of a moment may be picked, as the moment begins, after
         * {@link #momentBegins}. The one-of picks among those that may; if none may, it is left out of the moment this time.
         *
         * @param moment the moment's name
         * @param index the one-of's index among the moment's turns
         * @param alternative the alternative's index among the one-of's
         * @return true if it may be picked
         */
        boolean saysAlternative(String moment, int index, int alternative);
    }

    /**
     * Builds a conversation that may start at other moments than its start, as a data file's start choices let it, which a
     * file builds afresh with one of them as its start each time it starts: while it builds, the warning of moments nothing
     * leads to counts these as reached too, as they are where the conversation starts other times.
     *
     * @param <T> what is built
     * @param starts the moments it may start at
     * @param build builds the conversation
     * @return the conversation built
     */
    public static <T> T alsoStartingAt(List<String> starts, Supplier<T> build) {
        return ScopedValue.where(ALSO_STARTS, List.copyOf(starts)).call(build::get);
    }

    /**
     * Checks a conversation's moments, for {@link BarkConversation.Builder#build()}, as its Javadoc lists. A moment that
     * nothing leads to is allowed, with one warning naming it and the conversation's moments.
     *
     * @param start   the moment it starts at
     * @param moments its moments, in the order they were added
     * @throws IllegalArgumentException if the conversation can't play
     */
    public static void check(String start, List<BarkMoment> moments) {
        if (moments.isEmpty()) {
            throw new IllegalArgumentException("a conversation needs a moment, got none");
        }
        Map<String, BarkMoment> byName = new LinkedHashMap<>();
        for (BarkMoment m : moments) {
            if (byName.putIfAbsent(m.name(), m) != null) {
                throw new IllegalArgumentException("two moments are named \"" + m.name() + "\": a reply or a next moment names the one it means");
            }
        }
        need(byName, start, "the conversation's start");
        for (BarkMoment m : moments) {
            m.next().ifPresent(next -> need(byName, next, "the next moment of \"" + m.name() + "\""));
            m.timeLimitMoment().ifPresent(next -> need(byName, next, "the time limit of \"" + m.name() + "\""));
            Optional<BarkReplies> replies = m.replies();
            if (replies.isEmpty()) {
                continue;
            }
            for (BarkReply reply : replies.get().replies()) {
                if (reply.moment().isEmpty() && !reply.ends()) {
                    throw new IllegalArgumentException("the reply \"" + reply.id() + "\" of the moment \"" + m.name() + "\" neither leads to a "
                            + "moment nor ends the conversation: give it goTo or end");
                }
                reply.moment().ifPresent(next -> need(byName, next, "the reply \"" + reply.id() + "\" of \"" + m.name() + "\""));
            }
            if (allChecked(replies.get()) && m.timeLimitMoment().isEmpty()) {
                throw new IllegalArgumentException("every reply of the moment \"" + m.name() + "\" has a check, so none may show: give the "
                        + "moment a time limit, which it goes to then");
            }
        }
        checkLoops(byName);
        warnOfTheUnreached(start, byName);
    }

    private static void need(Map<String, BarkMoment> byName, String moment, String what) {
        if (!byName.containsKey(moment)) {
            throw new IllegalArgumentException(what + " is \"" + moment + "\", which isn't a moment of the conversation: its moments are "
                    + byName.keySet());
        }
    }

    /** Whether every reply has a check, so that none may show. */
    private static boolean allChecked(BarkReplies replies) {
        return replies.replies().stream().allMatch(reply -> reply.check().isPresent());
    }

    /**
     * Refuses a run of moments that can lead to each other forever with no turn or reply showing: each step of it a moment
     * with no turns that leads on at once, by a next moment with no replies, or by the time limit of replies that all have
     * checks, which may all fail.
     */
    private static void checkLoops(Map<String, BarkMoment> byName) {
        List<String> loop = loop(byName.keySet(), name -> leadsOnAtOnce(byName.get(name)));
        if (!loop.isEmpty()) {
            throw new IllegalArgumentException("the moments " + loop + " can lead to each other forever with no turn or reply "
                    + "showing: give one of them a turn, or a reply with no check");
        }
    }

    /**
     * Finds a run of moments that can lead to each other forever, each to the next at once. Data files check their moments by
     * it too.
     *
     * <p>It walks on from each moment in turn, and walks each moment once at most, so a long chain takes time in step with its
     * length: a walk that meets a moment of its own has found the run, and the moments of a walk that ended lead nowhere, so a
     * later walk stops at them.
     *
     * @param moments the moments' names, in order
     * @param leadsOnAtOnce gives the moment each may lead to with no turn or reply showing, or null if it can't
     * @return the run found from the first moment in {@code moments} that leads into one, from the moment that comes round
     *     again, or empty if there is none
     */
    public static List<String> loop(Collection<String> moments, Function<String, @Nullable String> leadsOnAtOnce) {
        Set<String> done = new HashSet<>();
        for (String from : moments) {
            List<String> run = new ArrayList<>();
            Map<String, Integer> places = new HashMap<>();
            String at = from;
            while (at != null && !done.contains(at)) {
                Integer place = places.putIfAbsent(at, run.size());
                if (place != null) {
                    return List.copyOf(run.subList(place, run.size()));
                }
                run.add(at);
                at = leadsOnAtOnce.apply(at);
            }
            done.addAll(run);
        }
        return List.of();
    }

    /** The moment this one may lead to with no turn or reply showing, or null if it can't. */
    private static @Nullable String leadsOnAtOnce(BarkMoment m) {
        if (!m.turns().isEmpty()) {
            return null;
        }
        Optional<BarkReplies> replies = m.replies();
        if (replies.isEmpty()) {
            return m.next().orElse(null);
        }
        return allChecked(replies.get()) ? m.timeLimitMoment().orElse(null) : null;
    }

    /** Logs one warning for the moments nothing leads to from the start, if there are any. */
    private static void warnOfTheUnreached(String start, Map<String, BarkMoment> byName) {
        Set<String> reached = new LinkedHashSet<>();
        Deque<String> next = new ArrayDeque<>(List.of(start));
        next.addAll(ALSO_STARTS.orElse(List.of()));
        while (!next.isEmpty()) {
            String name = next.poll();
            if (!reached.add(name)) {
                continue;
            }
            BarkMoment m = byName.get(name);
            m.next().ifPresent(next::add);
            m.timeLimitMoment().ifPresent(next::add);
            m.replies().ifPresent(replies -> replies.replies().forEach(reply -> reply.moment().ifPresent(next::add)));
        }
        List<String> unreached = byName.keySet().stream().filter(name -> !reached.contains(name)).toList();
        if (!unreached.isEmpty()) {
            LOGGER.warn("Nothing leads to the moments {} of a conversation that starts at \"{}\", so they never play. Its moments are {}",
                    unreached, start, byName.keySet());
        }
    }

    /**
     * The speakers of every moment's turns, in order of their first turn, then each that replies hang under: the run claims
     * them all as it starts.
     */
    Set<BarkSpeaker> speakers() {
        return Scenes.speakersOf(conversation);
    }

    /** The conversation's settings, for its run. */
    SceneSettings settings() {
        return SceneSettings.of(conversation);
    }

    /** The steps the run starts with: a go-to the conversation's start. */
    List<Next> firstSteps() {
        return List.of(Next.goTo(conversation.start()));
    }

    /** The UUID of the conversation's player. */
    UUID player() {
        return player;
    }

    /** Whether the conversation is played per player, as its player's private copy. */
    boolean perPlayer() {
        return conversation.perPlayer();
    }

    /** The moment the conversation is in, or empty before it starts. It may be asked from any thread. */
    Optional<String> moment() {
        return Optional.ofNullable(moment);
    }

    /**
     * Begins a moment, as the run reaches a go-to it, on the server thread: the conversation is in it from now, the hooks are
     * told, an error in them logged and passed over, and its steps are worked out, then pushed by the run in place of the
     * go-to. Each turn is a step if the hooks say it is said; one they error on is left out. A one-of is a step of the
     * alternatives the hooks say may be picked, which the run picks among as it comes up, and is left out if none may. The
     * replies' checks run for the player, after the turns are asked: a check that fails, or throws, leaves its reply out, as
     * does one asked while the player is out of the game. A moment the conversation already began on this tick waits for the
     * next: only a run of moments that showed nothing comes round to one on the same tick, as its lines are skipped or a
     * listener cancels each.
     *
     * @param name   the moment
     * @param server the server it plays on, whose players the player is found among
     * @param now    the server's tick
     * @return the moment's steps, in order, or null if it waits for the next tick
     */
    @Nullable List<Next> begin(String name, MinecraftServer server, long now) {
        if (now != beganOn) {
            beganOn = now;
            begunThisTick.clear();
        }
        if (!begunThisTick.add(name)) {
            if (!warnedOfALoop) {
                warnedOfALoop = true;
                LOGGER.warn("{} came round to the moment \"{}\" again on one tick with nothing shown, as its lines were skipped: it "
                        + "goes on next tick", conversation, name);
            }
            return null;
        }
        BarkMoment m = moments.get(name);
        moment = name;
        try {
            hooks.momentBegins(name);
        } catch (Exception | LinkageError e) {
            LOGGER.error("What runs as the moment \"{}\" begins failed for {}: the moment goes on", name, conversation, e);
        }
        List<Next> steps = new ArrayList<>();
        List<BarkTurn> turns = m.turns();
        for (int i = 0; i < turns.size(); i++) {
            BarkTurn said = said(name, i, turns.get(i));
            if (said != null) {
                steps.add(Next.turn(said));
            }
        }
        Optional<BarkReplies> replies = m.replies();
        if (replies.isPresent()) {
            ServerPlayer with = server.getPlayerList().getPlayer(player);
            List<BarkReply> shown = new ArrayList<>();
            for (BarkReply reply : replies.get().replies()) {
                if (passes(reply, with, name, false)) {
                    shown.add(reply);
                }
            }
            if (shown.isEmpty()) {
                steps.add(Next.goTo(m.timeLimitMoment().orElseThrow())); // every reply has a check, so it has a time limit
            } else {
                BarkReplies offered = shown.size() == replies.get().replies().size() ? replies.get()
                        : BarkReplies.of(shown).under(replies.get().under().orElseThrow());
                steps.add(Next.waiting(name, m.timeLimitTicks(), offered));
            }
        } else {
            m.next().ifPresent(next -> steps.add(Next.goTo(next)));
        }
        return steps;
    }

    /**
     * A turn of a moment as it is said this time: the turn, if the hooks say it is said; for a one-of, a one-of of the
     * alternatives they say may be picked, if any may.
     *
     * @return the turn, or null if it is left out
     */
    private @Nullable BarkTurn said(String moment, int index, BarkTurn turn) {
        List<BarkTurn> alternatives = turn.alternatives();
        if (alternatives.isEmpty()) {
            return says(moment, index, -1) ? turn : null;
        }
        List<BarkTurn> held = new ArrayList<>(alternatives.size());
        for (int j = 0; j < alternatives.size(); j++) {
            if (says(moment, index, j)) {
                held.add(alternatives.get(j));
            }
        }
        if (held.size() == alternatives.size()) {
            return turn;
        }
        return held.isEmpty() ? null : Scenes.oneOf(held);
    }

    /**
     * Whether a turn of a moment is said, or an alternative of a one-of may be picked, as the hooks say; one they error on
     * isn't, as a reply whose check throws isn't shown.
     *
     * @param alternative the alternative's index among the one-of's, or -1 for a plain turn
     */
    private boolean says(String moment, int index, int alternative) {
        try {
            return alternative < 0 ? hooks.saysLine(moment, index) : hooks.saysAlternative(moment, index, alternative);
        } catch (Exception | LinkageError e) {
            String which = alternative < 0 ? "turn " + index : "alternative " + alternative + " of turn " + index;
            LOGGER.error("Whether to say {} of the moment \"{}\" failed for {}: it isn't said", which, moment, conversation, e);
            return false;
        }
    }

    /**
     * Whether a reply picked is still offered to the player, on the server thread, as the pick is taken: its check, if it has
     * one, is asked again for the conversation's player, whoever picked it, as it was as the moment began. A check that fails,
     * or throws, which is logged, or one asked while the player is out of the game, refuses the pick.
     *
     * @param reply  the reply picked
     * @param server the server it plays on, whose players the player is found among
     * @param moment the moment whose replies show
     * @return true if it has no check, or its check passes
     */
    boolean stillPasses(BarkReply reply, MinecraftServer server, String moment) {
        return passes(reply, server.getPlayerList().getPlayer(player), moment, true);
    }

    /**
     * Whether a reply is offered to the player: it has no check, or its check passes for them.
     *
     * @param player    the player, or null while they are out of the game
     * @param atThePick whether it is asked again as the reply is picked, rather than as the moment begins, for the log
     */
    private static boolean passes(BarkReply reply, @Nullable ServerPlayer player, String moment, boolean atThePick) {
        Optional<Predicate<ServerPlayer>> check = reply.check();
        if (check.isEmpty()) {
            return true;
        }
        if (player == null) {
            return false;
        }
        try {
            return check.get().test(player);
        } catch (Throwable e) {
            Callbacks.rethrowIfFatal(e);
            String outcome = atThePick ? "the pick is refused, and the reply withdrawn" : "the reply isn't offered";
            LOGGER.error("The check of the reply \"{}\" of the moment \"{}\" failed for {}: {}", reply.id(), moment,
                    player.getName().getString(), outcome, e);
            return false;
        }
    }

    /** The moment a moment's time limit goes to, as its replies' time runs out. */
    String timeLimitMoment(String moment) {
        return moments.get(moment).timeLimitMoment().orElseThrow();
    }

    /**
     * Whether the player has left the conversation: they are no longer in the game, not alive, or not within talking
     * distance of a speaker of it in the world (see {@link #withinTalkingDistance}).
     *
     * @param server   the server it plays on, whose players the player is found among
     * @param speakers the records of the speakers the run holds
     */
    boolean hasLeft(MinecraftServer server, Collection<Speaker> speakers) {
        ServerPlayer with = server.getPlayerList().getPlayer(player);
        return with == null || !with.isAlive() || !withinTalkingDistance(with, speakers);
    }

    /**
     * The player, while in the game and within talking distance, whom the conversation's lines and replies always reach,
     * whatever their range and audience.
     *
     * @param server   the server it plays on, whose players the player is found among
     * @param speakers the records of the speakers the run holds
     * @return the player's UUID, or null while they are out of the game or too far
     */
    @Nullable UUID alwaysReaches(MinecraftServer server, Collection<Speaker> speakers) {
        ServerPlayer with = server.getPlayerList().getPlayer(player);
        return with != null && withinTalkingDistance(with, speakers) ? player : null;
    }

    /**
     * Whether the player is within talking distance of the nearest speaker in the world, in its level: one in another level
     * than every such speaker isn't. The player is never one of those speakers, though they speak in it, an echo of a reply
     * say: they would always be near themselves. With no other speaker in the world, a conversation of screen spots alone, any
     * player is.
     */
    private boolean withinTalkingDistance(ServerPlayer with, Collection<Speaker> speakers) {
        double most = conversation.talkingDistance() * conversation.talkingDistance();
        boolean inTheWorld = false;
        for (Speaker speaker : speakers) {
            if (speaker.level == null) {
                continue; // a screen spot
            }
            if (speaker.entity != null && speaker.entity.getUUID().equals(player)) {
                continue; // the player, by UUID, as a respawned player is another entity
            }
            inTheWorld = true;
            Optional<Vec3> at = SpeakerPlaces.position(speaker.speaker);
            if (speaker.level == with.level() && at.isPresent() && with.position().distanceToSqr(at.get()) <= most) {
                return true;
            }
        }
        return !inTheWorld;
    }
}
