package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTurn;
import org.jspecify.annotations.Nullable;

/**
 * The engine's scenes: those waiting for their speakers, those playing, and which scenes hold each speaker. It also checks
 * what a scene must be to play, for {@link BarkScene.Builder#build()} and a continue.
 *
 * <p>A speaker is held by one shared scene at most, and by any number of private copies, one for each player at most (see
 * {@link SceneRun#privatePlayer()}). A shared scene starts on the first tick, or at once as it is played, when none of the
 * speakers of its turns is held by another shared scene; a private copy, when none is held by another private copy of its
 * player. Private copies and shared scenes never wait for each other, but for a player's own: a shared conversation waits
 * while its player has a private copy with one of its speakers, which would hide the conversation from them, and a private
 * copy waits while its player's shared conversation holds one of its speakers, which it would hide. Until it can start, a
 * scene waits, in the order scenes were played, but for a right-click's switch, which goes ahead (see {@link #switchTo}).
 * Everything but {@link #claimOf}, {@link #isClaimed}, {@link #isClaimedShared}, {@link #isClaimedFor},
 * {@link #hasPrivateRunWith}, {@link #privateRunOf}, {@link #privateRunsOf}, {@link #privatePlayersOf} and {@link #runsOf} runs
 * on the server thread; those may be asked from any thread, as {@code sceneOf} and {@code isSpeaking} may.
 */
public final class Scenes {
    private final List<SceneRun> queued = new ArrayList<>();
    private final List<SceneRun> running = new ArrayList<>();
    /** The shared scene that holds each speaker. Concurrent, so it may be asked from any thread. */
    private final Map<BarkSpeaker, SceneRun> claims = new ConcurrentHashMap<>();
    /**
     * The private copies that hold each speaker, in the order they claimed it, as an immutable list that a claim or a
     * forgetting replaces whole. Concurrent, and no speaker has an empty list, so it may be asked from any thread.
     */
    private final Map<BarkSpeaker, List<SceneRun>> privateClaims = new ConcurrentHashMap<>();
    /**
     * The players whose own scenes and conversations are ending so that a right-click's start can take their place, while
     * they end (see {@link #switchTo}).
     */
    private final Set<UUID> switching = new HashSet<>();
    /** Whether the next scene played goes ahead of those waiting: a switch's, as it starts (see {@link #switchTo}). */
    private boolean ahead;

    /** Makes the engine's registry, with no scenes. */
    Scenes() {}

    /**
     * Takes a scene to play: it starts at once if none of its speakers is in another scene, and waits its turn otherwise. One
     * whose handle was cancelled meanwhile never starts (see {@link #startQueued}).
     */
    void play(SceneRun run) {
        boolean first = ahead;
        ahead = false;
        if (run.isEnded()) {
            return; // cancelled, and ended, while the call waited for the server thread
        }
        if (first) {
            queued.addFirst(run); // a switch's: the speakers the player's own let go are its
        } else {
            queued.add(run);
        }
        startQueued();
    }

    /**
     * Ticks the scenes, after the engine's speakers: the playing ones play on, then a waiting one starts once none of its
     * speakers is held. One left over from a server that stopped is cancelled silently, as its speakers are. A waiting
     * conversation, or private copy, whose player has left the game ends as PLAYER_LEFT, so it doesn't keep them in a
     * conversation until its speakers are free.
     */
    void tick(MinecraftServer server) {
        for (SceneRun run : List.copyOf(running)) {
            if (run.server != server) {
                forget(run);
                run.cancelSilently();
            } else {
                run.tick();
            }
        }
        for (SceneRun run : List.copyOf(queued)) {
            if (run.server != server) {
                forget(run);
                run.cancelSilently();
            } else if (hasLeftTheGame(run.player(), server) || hasLeftTheGame(run.privatePlayer(), server)) {
                run.end(BarkOutcome.PLAYER_LEFT);
            }
        }
        startQueued();
    }

    /** Whether a run's player, if it has one, is no longer among the server's players. */
    private static boolean hasLeftTheGame(@Nullable UUID player, MinecraftServer server) {
        return player != null && server.getPlayerList().getPlayer(player) == null;
    }

    /**
     * Starts each waiting scene whose speakers are free for it, in the order they were played (see {@link #holdsAgainst}): for
     * a shared scene, none held by another shared scene, and for a shared conversation also none held by a private copy of
     * its player's; for a private copy, none held by another private copy of its player's, or by a shared conversation of its
     * player's. One whose handle was cancelled ends instead, before its first line, though the cancel's own end may still be
     * on its way to the server thread.
     */
    private void startQueued() {
        for (SceneRun run : List.copyOf(queued)) {
            // A scene started or ended by a listener of one started before it is no longer queued.
            if (!queued.contains(run)) {
                continue;
            }
            if (run.handle().isCancelled()) {
                run.end(BarkOutcome.CANCELLED);
            } else if (run.speakers().stream().noneMatch(speaker -> holdsAgainst(speaker, run))) {
                queued.remove(run);
                running.add(run);
                run.start();
            }
        }
    }

    /**
     * Whether another scene holds a speaker so that this one waits for it, or skips a turn of it: for a shared scene, the
     * shared scene that holds it, and for a shared conversation also its player's private copy that holds it, which would
     * hide the conversation from them; for a private copy, its player's other private copy that holds it, or the shared
     * conversation of its player's that holds it, which the copy would hide.
     */
    boolean holdsAgainst(BarkSpeaker speaker, SceneRun run) {
        UUID player = run.privatePlayer();
        if (player != null) {
            SceneRun holder = privateRunOf(speaker, player);
            if (holder != null && holder != run) {
                return true;
            }
            SceneRun shared = claims.get(speaker);
            return shared != null && player.equals(shared.player());
        }
        SceneRun holder = claims.get(speaker);
        if (holder != null && holder != run) {
            return true;
        }
        UUID talker = run.player();
        return talker != null && privateRunOf(speaker, talker) != null;
    }

    /**
     * Gives the shared scene that holds a speaker, the one an {@code interrupt()} line ends. Private copies aren't counted. It
     * may be asked from any thread.
     *
     * @return the scene, or null if no shared scene holds it
     */
    @Nullable SceneRun claimOf(BarkSpeaker speaker) {
        return claims.get(speaker);
    }

    /**
     * Tells whether any scene or conversation holds a speaker, shared or a player's private copy. It may be asked from any
     * thread.
     *
     * @param speaker the speaker
     * @return true if a playing scene or conversation holds it
     */
    public boolean isClaimed(BarkSpeaker speaker) {
        // With no private copy anywhere, as in most worlds most of the time, one lookup, as before per-player runs.
        return claims.containsKey(speaker) || (!privateClaims.isEmpty() && privateClaims.containsKey(speaker));
    }

    /**
     * Tells whether a shared scene or conversation holds a speaker, as {@link #claimOf} finds it: private copies aren't
     * counted. It may be asked from any thread.
     *
     * @param speaker the speaker
     * @return true if a playing shared scene or conversation holds it
     */
    public boolean isClaimedShared(BarkSpeaker speaker) {
        return claims.containsKey(speaker);
    }

    /**
     * Tells whether a player has a scene or conversation with a speaker, so that a private copy of theirs with it can't start:
     * a private copy of theirs holds it, or the shared conversation that holds it is theirs, which a copy would hide from
     * them. Other players' copies, and a shared scene or a shared conversation of another player's, aren't counted. It may be
     * asked from any thread.
     *
     * @param speaker the speaker
     * @param player  the player's UUID
     * @return true if a run of theirs holds the speaker
     */
    public boolean isClaimedFor(BarkSpeaker speaker, UUID player) {
        SceneRun shared = claims.get(speaker);
        return shared != null && player.equals(shared.player()) || privateRunOf(speaker, player) != null;
    }

    /**
     * Tells whether a player has a private copy, of a scene or a conversation, that holds one of these speakers. A shared
     * conversation of theirs with that speaker would be hidden from them by the copy, so a file's or a trigger's refuses them,
     * as it refuses a player already in a conversation. It may be asked from any thread.
     *
     * @param player   the player's UUID
     * @param speakers the speakers
     * @return true if a private copy of theirs holds one of them
     */
    public boolean hasPrivateRunWith(UUID player, Collection<BarkSpeaker> speakers) {
        if (privateClaims.isEmpty()) {
            return false; // with no private copy anywhere, as in most worlds most of the time
        }
        for (BarkSpeaker speaker : speakers) {
            if (privateRunOf(speaker, player) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gives a player's private copy that holds a speaker: a player has one at most with each speaker. It may be asked from
     * any thread.
     *
     * @param speaker the speaker
     * @param player  the player's UUID
     * @return the copy's run, or null if no private copy of theirs holds it
     */
    public @Nullable SceneRun privateRunOf(BarkSpeaker speaker, UUID player) {
        if (privateClaims.isEmpty()) {
            return null; // with no private copy anywhere, as in most worlds most of the time
        }
        for (SceneRun run : privateRunsOf(speaker)) {
            if (player.equals(run.privatePlayer())) {
                return run;
            }
        }
        return null;
    }

    /**
     * Gives the private copies that hold a speaker, in the order they claimed it. It may be asked from any thread.
     *
     * @param speaker the speaker
     * @return an immutable list, empty if no private copy holds it
     */
    List<SceneRun> privateRunsOf(BarkSpeaker speaker) {
        return privateClaims.getOrDefault(speaker, List.of());
    }

    /**
     * Gives the players of the private copies that hold a speaker, but for one run's own: the lines of the speaker that
     * aren't from their copy are held back from them. It may be asked from any thread.
     *
     * @param speaker the speaker
     * @param except  a private copy whose player is left out, as its own lines are theirs; null to leave none out
     * @return the players' UUIDs, empty if no other private copy holds the speaker
     */
    Set<UUID> privatePlayersOf(BarkSpeaker speaker, @Nullable SceneRun except) {
        List<SceneRun> runs = privateRunsOf(speaker);
        if (runs.isEmpty() || (runs.size() == 1 && runs.getFirst() == except)) {
            return Set.of();
        }
        Set<UUID> players = new HashSet<>();
        for (SceneRun run : runs) {
            if (run != except) {
                players.add(Objects.requireNonNull(run.privatePlayer()));
            }
        }
        return players;
    }

    /**
     * Gives every scene that holds a speaker: the shared one first, if there is one, then the private copies, in the order
     * they claimed it. It may be asked from any thread.
     *
     * @param speaker the speaker
     * @return an immutable list, empty if no scene holds it
     */
    List<SceneRun> runsOf(BarkSpeaker speaker) {
        SceneRun shared = claims.get(speaker);
        List<SceneRun> copies = privateRunsOf(speaker);
        if (shared == null) {
            return copies;
        }
        List<SceneRun> all = new ArrayList<>(copies.size() + 1);
        all.add(shared);
        all.addAll(copies);
        return List.copyOf(all);
    }

    /**
     * Gives the conversation a player is in, playing or waiting for its speakers, on the server thread.
     *
     * @param player the player's UUID
     * @return the handle of the scene the conversation plays as, or empty if they are in none
     */
    public Optional<BarkSceneHandle> conversationOf(UUID player) {
        return Optional.ofNullable(conversationRunOf(player)).map(SceneRun::handle);
    }

    /**
     * Gives the run of the conversation a player is in, playing or waiting for its speakers, as {@link #conversationOf} finds
     * it, on the server thread.
     *
     * @param player the player's UUID
     * @return the conversation's run, or null if they are in none
     */
    @Nullable SceneRun conversationRunOf(UUID player) {
        for (List<SceneRun> runs : List.of(running, queued)) {
            for (SceneRun run : runs) {
                if (player.equals(run.player())) {
                    return run;
                }
            }
        }
        return null;
    }

    /**
     * Tells whether a player counts as in a conversation for a start of one, on the server thread: they are in one, playing
     * or waiting for its speakers, as {@link #conversationOf} finds it, or their own scenes and conversations are ending so
     * that a right-click's start can take their place (see {@link #switchTo}). A file's or a trigger's start of a
     * conversation is refused for them then, so nothing their ending starts for them, from an {@code on_end} or a
     * ConversationEnded listener, takes that place.
     *
     * @param player the player's UUID
     * @return true if a conversation's start is refused for them as already in one
     */
    public boolean isTalking(UUID player) {
        return conversationRunOf(player) != null || switching.contains(player);
    }

    /**
     * Tells whether a player has a scene or conversation of their own that could keep a start from them, on the server
     * thread: a conversation, playing or waiting for its speakers, or a private copy that holds a speaker. Those are what
     * {@link #switchTo} may end; a player with none is kept from nothing by their own.
     *
     * @param player the player's UUID
     * @return true if they have one
     */
    public boolean hasOwnRuns(UUID player) {
        if (conversationRunOf(player) != null) {
            return true;
        }
        for (List<SceneRun> runs : privateClaims.values()) {
            for (SceneRun run : runs) {
                if (player.equals(run.privatePlayer())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tells which speakers are busy for a start, as a file's roles ({@link net.slk.barks.core.data.RoleFilling}) and a Java
     * trigger's start find them, on the server thread. For a shared start, a speaker is busy while a shared scene or
     * conversation holds it ({@link #isClaimedShared}); for a player's private copy, while that player already has a scene
     * or conversation with it ({@link #isClaimedFor}). A start that switches its player counts their own conversations and
     * private copies as ended, as a right-click's start that may end them does (see {@link #switchTo}): for it, a shared
     * start's speaker is busy only while a shared scene or conversation other than the player's own holds it, and a private
     * copy's never is, as only the player's own make one busy for it.
     *
     * @param privatePlayer the player whose private copy the start would be, or null for a shared start
     * @param switching     the player of a start that switches, or null for one that doesn't
     * @return whether a speaker is busy for the start
     */
    public Predicate<BarkSpeaker> busyFor(@Nullable UUID privatePlayer, @Nullable UUID switching) {
        if (switching != null) {
            return privatePlayer != null ? speaker -> false : speaker -> {
                SceneRun shared = claims.get(speaker);
                return shared != null && !switching.equals(shared.player());
            };
        }
        return privatePlayer == null ? this::isClaimedShared : speaker -> isClaimedFor(speaker, privatePlayer);
    }

    /**
     * Switches a player to a start: ends their own scenes and conversations that keep it from them, then starts it, ahead of
     * the scenes waiting for their speakers. Each ends as PLAYER_LEFT, by the end a player who walks away gives a
     * conversation: its replies close, its lines not yet started never show, its speakers are let go, and its handle's finish
     * callbacks, a file's {@code on_end} and the memory of its end among them, and the ConversationEnded event run as for any
     * end. A right-click's trigger calls it, through its start, once every other reason the start could be refused has been
     * decided, so the clicked NPC's conversation or scene starts in their place (see
     * {@link net.slk.barks.core.data.StartContext#switching()}). They are:
     * <ul>
     *   <li>every conversation of the player's, playing or waiting for its speakers, for a start of a conversation: a mod's
     *       {@code Barks.talk} with a conversation built in Java doesn't refuse a player who is already talking, so a player
     *       may be in more than one;</li>
     *   <li>for a start of a scene, each shared conversation of theirs that holds one of its speakers;</li>
     *   <li>each private copy of theirs, of a scene or a conversation, that holds one, unless the start is a shared scene,
     *       which plays beside private copies.</li>
     * </ul>
     * Nothing else is ended: a private copy of a scene that holds none of the start's speakers plays on, as do other players'
     * copies. The waiting conversations end before the playing ones, so an end that starts the waiting scenes can't start one
     * of them only to end it.
     * Until the last has ended, the player counts as in a conversation (see {@link #isTalking}), so a conversation an end
     * starts for them by id is refused. Then the start runs, and the scene or conversation it plays goes ahead of those
     * already waiting, so one that waited for a speaker the player's own let go doesn't take it first. But an end that plays
     * a scene or starts a conversation meanwhile starts the waiting scenes whose speakers are free, so that scene or
     * conversation, or one of those, may take one of its speakers first: it waits for that one. On the server thread.
     *
     * @param player       the player's UUID
     * @param conversation whether the start is a conversation's
     * @param speakers     the start's speakers, the player among them if it has them
     * @param copies       whether the player's private copies that hold one of the speakers keep it from them: all but a
     *                     shared scene's start
     * @param start        starts it, through the engine, which plays it here
     * @param <T>          what the start gives: its handle
     * @return what the start gives
     */
    public <T> T switchTo(UUID player, boolean conversation, Collection<BarkSpeaker> speakers, boolean copies, Supplier<T> start) {
        Set<SceneRun> ending = new LinkedHashSet<>();
        if (conversation) {
            for (List<SceneRun> runs : List.of(queued, running)) { // the waiting first, so an end can't start one of them
                for (SceneRun run : runs) {
                    if (player.equals(run.player())) {
                        ending.add(run);
                    }
                }
            }
        }
        for (BarkSpeaker speaker : speakers) {
            SceneRun shared = claims.get(speaker);
            if (shared != null && player.equals(shared.player())) {
                ending.add(shared);
            }
            SceneRun copy = copies ? privateRunOf(speaker, player) : null;
            if (copy != null) {
                ending.add(copy);
            }
        }
        if (!ending.isEmpty()) {
            boolean first = switching.add(player);
            try {
                ending.forEach(run -> run.end(BarkOutcome.PLAYER_LEFT));
            } finally {
                if (first) {
                    switching.remove(player);
                }
            }
        }
        ahead = true;
        try {
            return start.get();
        } finally {
            ahead = false;
        }
    }

    /**
     * Tells whether a player's own scenes and conversations are ending as a right-click switches them (see
     * {@link #switchTo}), on the server thread. A right-click's start made meanwhile, from inside one of those ends, doesn't
     * switch them again.
     *
     * @param player the player's UUID
     * @return true while they end
     */
    public boolean isSwitching(UUID player) {
        return switching.contains(player);
    }

    /** Records that a scene holds a speaker: a shared scene as its one shared holder, a private copy after the others. */
    void claim(BarkSpeaker speaker, SceneRun run) {
        if (run.privatePlayer() == null) {
            claims.put(speaker, run);
        } else {
            privateClaims.merge(speaker, List.of(run), (held, added) -> {
                List<SceneRun> runs = new ArrayList<>(held);
                runs.addAll(added);
                return List.copyOf(runs);
            });
        }
    }

    /** Forgets a scene that ended: it plays or waits no more, and holds no speaker. */
    void forget(SceneRun run) {
        queued.remove(run);
        running.remove(run);
        if (run.privatePlayer() == null) {
            claims.values().removeIf(holder -> holder == run);
            return;
        }
        for (BarkSpeaker speaker : List.copyOf(privateClaims.keySet())) {
            privateClaims.computeIfPresent(speaker, (key, runs) -> {
                if (!runs.contains(run)) {
                    return runs;
                }
                List<SceneRun> left = runs.stream().filter(holder -> holder != run).toList();
                return left.isEmpty() ? null : left;
            });
        }
    }

    /** Cancels every scene silently, playing or waiting, and forgets them all: the server has stopped. */
    void clear() {
        List<SceneRun> all = new ArrayList<>(running);
        all.addAll(queued);
        running.clear();
        queued.clear();
        claims.clear();
        privateClaims.clear();
        all.forEach(SceneRun::cancelSilently);
    }

    /**
     * Checks a scene's steps, for {@link BarkScene.Builder#build()}: a scene needs a line, a waiting step's name is its own,
     * and a reaction needs a line to react to (see {@link #checkReactions}).
     *
     * @param steps the scene's steps, in order, with their replies hung under a speaker
     * @throws IllegalArgumentException if the scene can't play
     */
    public static void check(List<BarkScene.Step> steps) {
        Set<String> names = new HashSet<>();
        for (BarkScene.Step step : steps) {
            step.waitingStep().ifPresent(name -> {
                if (!names.add(name)) {
                    throw new IllegalArgumentException("two waiting steps are named \"" + name + "\": a continue names the one it means");
                }
            });
        }
        if (steps.stream().allMatch(step -> step.turn().isEmpty())) {
            throw new IllegalArgumentException("a scene needs a line, got " + steps);
        }
        for (BarkScene.Step step : steps) {
            step.replies().ifPresent(replies -> checkReplies(step.waitingStep().orElseThrow(), replies));
        }
        checkReactions(steps.stream().map(step -> step.turn().orElse(null)).toList());
    }

    /**
     * Checks the replies of a scene's waiting step: they hang under a speaker that isn't a screen spot, and lead nowhere, for
     * only a conversation's replies go to a moment, end it or have a check.
     */
    private static void checkReplies(String step, BarkReplies replies) {
        BarkSpeaker under = replies.under().orElseThrow(() -> new IllegalArgumentException("the replies of waiting step \"" + step
                + "\" have no turn before them to hang under, as the scene's first step or right after another waiting step: name a "
                + "speaker with BarkReplies.under"));
        if (under.screen().isPresent()) {
            throw new IllegalArgumentException("the replies of waiting step \"" + step + "\" can't hang under a spot on a screen: "
                    + under);
        }
        for (BarkReply reply : replies.replies()) {
            if (reply.moment().isPresent() || reply.ends() || reply.check().isPresent()) {
                throw new IllegalArgumentException("a scene's reply can only have turns, as goTo, ends and showIf are for a conversation's: "
                        + reply);
            }
        }
    }

    /**
     * Checks the turns a continue adds, as {@link BarkScene.Builder#build()} checks a scene's turns: they come right after a
     * waiting step, so the first can't react to a line.
     *
     * @param turns the turns, in order
     * @throws IllegalArgumentException if a reaction among them has no line to react to, or reacts to its own speaker's
     */
    public static void checkAdded(List<BarkTurn> turns) {
        List<@Nullable BarkTurn> afterAWait = new ArrayList<>(turns.size() + 1);
        afterAWait.add(null);
        afterAWait.addAll(turns);
        checkReactions(afterAWait);
    }

    /**
     * Checks that every cut in, shout over, aside and line at the same time has a line right before it, not the scene's start
     * or a waiting step, and that it comes from another speaker than the turn it reacts to (see {@link #badReaction}). Each
     * turn of a one-of is checked as if it stood in the one-of's place.
     *
     * @param turns the scene's steps in order, each its turn, or null for a waiting step
     */
    private static void checkReactions(List<@Nullable BarkTurn> turns) {
        List<@Nullable List<Reacting<BarkSpeaker>>> reacting = new ArrayList<>(turns.size());
        turns.forEach(turn -> reacting.add(turn == null ? null : reacting(turn)));
        badReaction(reacting).ifPresent(bad -> {
            BarkTurn turn = choices(Objects.requireNonNull(turns.get(bad.index()))).get(bad.alternative());
            BarkReaction reaction = turn.reaction().orElseThrow();
            throw new IllegalArgumentException(bad.noLineBefore()
                    ? reaction + " needs a line right before it to react to, not the scene's start or a waiting step: " + turn
                    : reaction + " must come from another speaker than the line it reacts to: " + turn);
        });
    }

    /**
     * A turn as the reaction rules see it.
     *
     * @param reaction how it reacts, if it does
     * @param speaker who says it: two turns have one speaker when these are equal
     * @param <S> what tells speakers apart
     */
    public record Reacting<S>(Optional<BarkReaction> reaction, S speaker) {}

    /**
     * A reaction that can't play.
     *
     * @param index the turn's index among those checked
     * @param alternative the index, among the turn's alternatives, of the one that can't play: 0 for a plain turn
     * @param noLineBefore true if no line comes right before it to react to; false if it reacts to its own speaker's line
     */
    public record BadReaction(int index, int alternative, boolean noLineBefore) {}

    /**
     * Finds the first cut in, shout over, aside or line at the same time that can't play: one with no line right before it,
     * where the scene's start or a waiting step is, or one from the speaker of the turn it reacts to, the closest one before
     * it that isn't an aside. A flinch reacts to nothing. Each of a one-of's alternatives is checked as if it stood in the
     * one-of's place, and after a one-of, a reaction must hold whichever alternative was said: it can't come from the speaker
     * of any of them that isn't an aside, nor, if one is an aside, from the speaker the aside would leave it reacting to. Data
     * files check their lines by it too, which have roles, not speakers.
     *
     * @param turns the steps in order, each a turn's alternatives, one for a plain turn, or null for a waiting step or the start
     * @param <S> what tells speakers apart
     * @return the first that can't play, or empty if every one can
     */
    public static <S> Optional<BadReaction> badReaction(List<@Nullable List<Reacting<S>>> turns) {
        boolean lineBefore = false;
        // The speakers that may have said the closest line before that isn't an aside.
        Set<S> reactedTo = new HashSet<>();
        for (int i = 0; i < turns.size(); i++) {
            List<Reacting<S>> alternatives = turns.get(i);
            if (alternatives == null) {
                lineBefore = false;
                reactedTo = new HashSet<>();
                continue;
            }
            for (int j = 0; j < alternatives.size(); j++) {
                Reacting<S> turn = alternatives.get(j);
                if (turn.reaction().filter(Scenes::reactsToALine).isPresent()) {
                    if (!lineBefore) {
                        return Optional.of(new BadReaction(i, j, true));
                    }
                    if (reactedTo.contains(turn.speaker())) {
                        return Optional.of(new BadReaction(i, j, false));
                    }
                }
            }
            lineBefore = true;
            reactedTo = talkersAfter(reactedTo, alternatives);
        }
        return Optional.empty();
    }

    /**
     * Gives the speakers that may have said the closest line that isn't an aside, after a turn: each of its alternatives'
     * speakers that isn't an aside, with those before it if one of them is, as an aside leaves the line before it closest.
     * A reaction after the turn must come from none of them ({@link #badReaction}).
     *
     * @param before the speakers that may have said it before the turn: none at the start or after a waiting step
     * @param turn the turn's alternatives, one for a plain turn
     * @param <S> what tells speakers apart
     * @return the speakers, in the order first seen
     */
    public static <S> Set<S> talkersAfter(Set<S> before, List<Reacting<S>> turn) {
        Set<S> after = new LinkedHashSet<>();
        for (Reacting<S> alternative : turn) {
            if (isAside(alternative)) {
                after.addAll(before);
            } else {
                after.add(alternative.speaker());
            }
        }
        return after;
    }

    /**
     * Who replies with no speaker named hang under, at a point among a moment's turns or a scene's steps: the speaker of the
     * closest turn before them that isn't an aside, as an aside is passed over. A one-of decides it only when all its turns
     * have one speaker and none is an aside: otherwise which speaker they would hang under depends on the turn picked, and
     * the replies must name their speaker. Data files work out their replies' roles by it too.
     *
     * @param speaker   the speaker they hang under, or null when none is decided: no line comes before them, at the start or
     *                  after a waiting step, or the closest is a one-of that can't decide
     * @param undecided true when the closest turn that may say a line that isn't an aside is a one-of that can't decide
     * @param <S>       what tells speakers apart
     */
    public record Hang<S>(@Nullable S speaker, boolean undecided) {
        /**
         * Gives where replies hang before any turn: under no one.
         *
         * @param <S> what tells speakers apart
         * @return no speaker, and nothing undecided
         */
        public static <S> Hang<S> none() {
            return new Hang<>(null, false);
        }

        /**
         * Gives where replies hang after one more turn: as before, after a turn that says only asides; under its speaker,
         * after one whose turns all have that speaker and none is an aside; and undecided after a one-of with an aside among
         * its turns, or turns of different speakers.
         *
         * @param turn the turn's alternatives, one for a plain turn
         * @return where they hang after it
         */
        public Hang<S> after(List<Reacting<S>> turn) {
            if (turn.stream().allMatch(Scenes::isAside)) {
                return this;
            }
            S first = turn.getFirst().speaker();
            boolean one = turn.stream().allMatch(alternative -> !isAside(alternative) && alternative.speaker().equals(first));
            return one ? new Hang<>(first, false) : new Hang<>(null, true);
        }
    }

    /** Whether a turn, as the reaction rules see it, is an aside. */
    private static boolean isAside(Reacting<?> turn) {
        return turn.reaction().map(BarkReaction::isAside).orElse(false);
    }

    /**
     * Gives a turn as the reaction rules see it: each of its alternatives' reaction and speaker, one for a plain turn.
     *
     * @param turn the turn
     * @return one or more
     */
    public static List<Reacting<BarkSpeaker>> reacting(BarkTurn turn) {
        return choices(turn).stream().map(choice -> new Reacting<>(choice.reaction(), choice.speaker())).toList();
    }

    /**
     * Gives the turns a turn may play: a one-of's alternatives, or the turn itself.
     *
     * @param turn the turn
     * @return one turn or more
     */
    static List<BarkTurn> choices(BarkTurn turn) {
        return turn.alternatives().isEmpty() ? List.of(turn) : turn.alternatives();
    }

    /**
     * Makes a one-of of these turns, in order, as {@link BarkTurn#oneOf} does from a first turn and the rest.
     *
     * @param turns one turn or more, none itself a one-of
     * @return the one-of
     */
    public static BarkTurn oneOf(List<BarkTurn> turns) {
        return BarkTurn.oneOf(turns.getFirst(), turns.subList(1, turns.size()).toArray(BarkTurn[]::new));
    }

    /** Whether a reaction reacts to the line before it: all but a flinch. */
    static boolean reactsToALine(BarkReaction reaction) {
        return reaction.cutsIn() || reaction.isAside() || reaction.isAtSameTime();
    }

    /**
     * Gives the speakers a scene holds while it plays, which must all be free for it to start: those of its turns, each
     * alternative's of a one-of, in order of their first turn, then each that replies hang under.
     *
     * @param scene the scene
     * @return the speakers
     */
    public static Set<BarkSpeaker> speakersOf(BarkScene scene) {
        return speakers(scene.steps());
    }

    /**
     * Gives the speakers a conversation holds while it plays, which must all be free for it to start: those of every moment's
     * turns, each alternative's of a one-of, in order of their first turn, then each that replies hang under.
     *
     * @param conversation the conversation
     * @return the speakers
     */
    public static Set<BarkSpeaker> speakersOf(BarkConversation conversation) {
        Set<BarkSpeaker> speakers = new LinkedHashSet<>();
        conversation.moments().forEach(m -> m.turns().forEach(turn -> choices(turn).forEach(choice -> speakers.add(choice.speaker()))));
        conversation.moments().forEach(m -> m.replies().flatMap(BarkReplies::under).ifPresent(speakers::add));
        return speakers;
    }

    /**
     * The speakers of the turns among the steps, each alternative's of a one-of, in order of their first turn, then each that
     * replies hang under and that says no turn: a scene holds them all while it plays, as it may say any one-of's alternative.
     */
    static Set<BarkSpeaker> speakers(List<BarkScene.Step> steps) {
        Set<BarkSpeaker> speakers = new LinkedHashSet<>();
        steps.forEach(step -> step.turn().ifPresent(turn -> choices(turn).forEach(choice -> speakers.add(choice.speaker()))));
        steps.forEach(step -> step.replies().flatMap(BarkReplies::under).ifPresent(speakers::add));
        return speakers;
    }
}
