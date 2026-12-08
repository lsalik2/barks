package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.core.BarkService;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.FileHooks;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.LineParts;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.memory.ConversationMemory;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.LinePart;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.SceneCue;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.SpeakerPlace;
import net.slk.barks.core.server.SpeakerQueue.Ended;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.timing.EffectTimings;
import net.slk.barks.core.trigger.Triggers;
import net.slk.barks.core.values.ReaderValues;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server side of Barks: it queues lines per speaker, times them on the server's clock, sends bubbles (or chat lines, to
 * players whose client can't show the line, by the protocol it gave in the handshake, and to those whose client doesn't have
 * an entity speaker loaded), ends lines early when their speaker is gone, and runs the lines' callbacks. Everything it sends
 * goes through its {@link BarkTransport}. A line with value tags goes to each reader with their own values, worked out as it
 * starts, and is timed again then for the reader whose text is longest (see {@link #sendWithValues}).
 *
 * <p>A speaker is any {@link BarkSpeaker}, and its queue is found by the speaker's identity: the same entity, the same block
 * or exact point in the same level, or the same spot on the same player's screen. What differs between the kinds, where the
 * speaker is, who could hear it, when it is gone and what it is called, {@link SpeakerPlaces} answers. A block line is tied
 * to the block it was said to: once that block is broken or replaced, the line ends, and so does each queued line said to it,
 * as its turn comes, without being shown, while a line said to the new block plays.
 *
 * <p>A line cut by {@code <next>} plays in parts, a bubble each, one after another in the speaker's queue as lines do, all
 * with the line's one handle (see {@link #lines}): only the first thinks, interrupts, reaches chat and fires the Started
 * event, and the handle finishes once the last part has. A part that ends any other way ends the parts after it the same way,
 * unshown.
 *
 * <p>Scenes are played by {@link SceneRun}s, which {@link Scenes} keeps, and ticked after the speakers. A shared scene holds
 * its speakers' queues while it plays, so their own lines wait for it, and its lines are sent the way any line is, but never
 * enter a queue. A reader on protocol 5 or later is sent each scene line's cue, a line's pause as its scene is interrupted, and
 * the end of a line cut short says how. A speaker in a scene is speaking until the scene ends; stopping it ends every scene it
 * is in, saying it a line that interrupts ends its shared scene, with the speaker's scene lines ended as its other lines are,
 * and hurting it interrupts each scene it is in that asks for that (see {@link #hurt}). Hurting an NPC no shared scene holds,
 * or its death, fires its triggers.
 *
 * <p>A player's private copy of a per-player scene or conversation holds no queue: the speaker's lines go on for everyone
 * else, and its own lines go to its player alone. For that player the copy wins: a line of the speaker that isn't the copy's,
 * from a shared scene or its queue, leaves them out of its readers (see {@link #start}), as do the replies of a shared scene
 * under it (see {@link ReplySet}). A queued line that would reach only players in private copies with its speaker waits aside
 * until one of them is free, or another player comes within its reach, while the lines after it play, and a line that
 * interrupts leaves it waiting (see {@link #waitsForPrivatePlayers}).
 *
 * <p>A scene's waiting step may offer replies, which its run shows as a {@link ReplySet}. The engine keeps the sets that are
 * open by id, so a pick from a client's message or a chat click finds its set (see {@link #pickReply}). Their ids count on
 * from a random number drawn each time the engine opens, so a click left over from an earlier world never names a live set.
 *
 * <p>A conversation plays as a scene's run fed by a {@link ConversationFlow} (see {@link #talk}). Its lines and replies always
 * reach its player while within talking distance, whatever their range and audience. As it plays, {@link ConversationMemory}
 * records the meeting, and the picks and finish of one with an id.
 *
 * <p>A data file's scene or conversation is started by its id through {@link FileStarts}, on the server thread, which fills
 * its roles, builds it as one built in Java is and plays it here with the file's {@link FileHooks}. The files' triggers,
 * which start such scenes and conversations, and lines, are fired by the engine's {@link Triggers}. What a trigger starts,
 * from a file or built in Java, waits a minute at most for a reply at a step with no time limit of its own (see
 * {@link #talk(BarkConversation, ServerPlayer, FileHooks, OptionalInt)}).
 *
 * <p>Its state is touched only on the server thread: calls from other threads are re-run there. A call that changes a
 * speaker's queue runs that queue at once, so a line said to an idle speaker, or one that interrupts, starts on the tick it is
 * said; a speaker that is gone starts nothing, and is settled by the next {@link #tick}. Listeners and callbacks run last, once
 * the engine's state is settled, so they may say, stop or cancel lines themselves: first the Started event of the line that
 * started, if one did, then the callbacks of the lines that ended (see {@link #finish}). Mods' value sources are the one
 * exception: they run as a line starts, before it is sent.
 *
 * <p>Once {@link #clear} has run, or the server has stopped, every line said is cancelled at once and no callback runs, so a
 * mod that says again from every callback cannot keep a stopping server busy. In singleplayer one engine serves each world's
 * integrated server in turn: {@link #open} makes it take lines again for the next one.
 */
public final class BarkEngine implements BarkService {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** A text value as one plain run, for timing: the server times letters, not styles. */
    private static final Function<Component, List<StyledRun<Object>>> PLAIN_RUNS = text -> List.of(new StyledRun<>(text.getString(), null));

    private final BarkTransport transport;
    private final Supplier<ServerConfig> config;
    /** The speakers with a line playing or queued, by speaker. Concurrent, so isSpeaking may be asked from any thread. */
    private final Map<BarkSpeaker, Speaker> speakers = new ConcurrentHashMap<>();
    /** The scenes waiting for their speakers and playing, and which holds each speaker. */
    private final Scenes scenes = new Scenes();
    /** The data files' triggers, which start scenes, conversations and lines here. */
    private final Triggers triggers = new Triggers(this);
    private final Set<Identifier> unknownEmotions = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean warnedClientSide = new AtomicBoolean();
    private final AtomicBoolean warnedDroppedCallbacks = new AtomicBoolean();
    /** Set by clear(): the server is shutting down. */
    private volatile boolean clearing;
    /**
     * The server the engine serves, set by {@link #open}: a screen spot's line is played there, its player found among that
     * server's players. A speaker in the world plays on its own level's server.
     */
    private volatile @Nullable MinecraftServer server;
    private int nextLineId;
    /** Each played scene's id, for its lines' cues. Atomic, as a scene may be played from any thread. */
    private final AtomicInteger nextSceneId = new AtomicInteger();
    /** The sets of replies that are open, by id. Touched on the server thread only. */
    private final Map<Integer, ReplySet> replySets = new HashMap<>();
    /** The next set of replies' id: it counts on from a random base, drawn again each time the engine opens. */
    private int nextReplySetId = replySetIdBase();
    /** The random source one-of turns are picked with, if a test gave one (see {@link #pickWith}); else null. Server thread only. */
    private @Nullable RandomSource picks;
    /** The tick lines and scenes run on: the server's tick count, unless a test holds it (see {@link #holdClock}). */
    private final EngineClock clock = new EngineClock();

    /**
     * Creates an engine with no speakers.
     *
     * @param transport reaches the players' clients
     * @param config    gives the current server config, read each time a line starts
     */
    public BarkEngine(BarkTransport transport, Supplier<ServerConfig> config) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.config = Objects.requireNonNull(config, "config");
    }

    @Override
    public BarkHandle say(BarkSpeaker speaker, Component text) {
        return say(speaker, Bark.of(text).build());
    }

    /**
     * {@inheritDoc} An entity on the client, which is never a speaker of the server's, cancels the line, with one warning. A
     * screen spot is played on the server the engine serves; with none open, its player can't be found, and the line is
     * SPEAKER_GONE before this returns.
     */
    @Override
    public BarkHandle say(BarkSpeaker speaker, Bark bark) {
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(bark, "bark");
        String description = describe(speaker, bark);
        // The level the line is said in, read here as it always was for an entity: an entity's is read from the entity.
        ServerLevel level = speaker.level().orElse(null);
        MinecraftServer on = level != null ? level.getServer() : speaker.screen().isPresent() ? server : null;
        if (on == null) {
            if (speaker.screen().isPresent()) {
                return Handle.completed(description, clearing ? BarkOutcome.CANCELLED : BarkOutcome.SPEAKER_GONE);
            }
            if (warnedClientSide.compareAndSet(false, true)) {
                LOGGER.warn("Barks.say was called on the client, for {}: lines are said on the server, so it and any later client call are cancelled",
                        description);
            }
            return Handle.completed(description, BarkOutcome.CANCELLED);
        }
        Handle handle = newHandle(description, on);
        onServerThread(on, () -> enqueue(speaker, level, on, bark, handle));
        return handle;
    }

    @Override
    public List<BarkHandle> sayAll(BarkSpeaker speaker, List<Bark> barks) {
        List<BarkHandle> handles = new ArrayList<>(barks.size());
        for (Bark bark : barks) {
            handles.add(say(speaker, bark));
        }
        return List.copyOf(handles);
    }

    @Override
    public void stop(BarkSpeaker speaker) {
        Objects.requireNonNull(speaker, "speaker");
        MinecraftServer on = speaker.level().map(ServerLevel::getServer).orElse(speaker.screen().isPresent() ? server : null);
        if (on == null) {
            return;
        }
        onServerThread(on, () -> {
            Speaker record = speakers.remove(speaker);
            List<Ended<Line>> ended = record == null ? List.of() : record.queue.clear(BarkOutcome.CANCELLED);
            // Every scene it is in ends too, shared and private, its bubbles playing out, and lets its other speakers go: their
            // held lines start.
            for (SceneRun scene : scenes.runsOf(speaker)) {
                scene.end(BarkOutcome.CANCELLED);
            }
            finish(ended, null);
        });
    }

    /**
     * {@inheritDoc} A speaker that is gone is not speaking, even before the next tick drops its lines; nor is a block whose
     * playing line's block was broken or replaced. A speaker held by a scene, shared or private, speaks until the scene ends,
     * the gaps between its lines included.
     */
    @Override
    public boolean isSpeaking(BarkSpeaker speaker) {
        Speaker record = speakers.get(speaker);
        if (record == null || record.isGone()) {
            return false;
        }
        if (scenes.isClaimed(speaker)) {
            return true;
        }
        return !record.queue.isEmpty() && record.queue.current().map(record::keeps).orElse(true);
    }

    /**
     * Tells whether a speaker is speaking apart from players' private copies: a shared scene or conversation holds it, or it
     * has a line playing or queued, a line waiting aside for players in private copies with it among them (see
     * {@link #waitsForPrivatePlayers}). So idle chatter and the world's events, which skip a speaking NPC, never pile lines up
     * behind one that waits: at most one of theirs waits at a time. A speaker whose only scenes are private copies, with
     * nothing else to say, isn't speaking. With no private copy anywhere, it is {@link #isSpeaking(BarkSpeaker)}. It may be
     * asked from any thread, as {@code isSpeaking} may.
     *
     * @param speaker the speaker
     * @return true if it is speaking apart from private copies
     */
    public boolean isSpeakingApartFromPrivate(BarkSpeaker speaker) {
        Speaker record = speakers.get(speaker);
        if (record == null || record.isGone()) {
            return false;
        }
        if (scenes.isClaimedShared(speaker)) {
            return true;
        }
        return !record.queue.isEmpty() && record.queue.current().map(record::keeps).orElse(true);
    }

    /**
     * {@inheritDoc} The scene plays on the server of its first speaker in the world, else on the one the engine serves. A
     * scene with an entity on the client, which is never a speaker of the server's, is cancelled, as is a scene of screen
     * spots with no server open, with the one warning {@link #say(BarkSpeaker, Bark)} gives.
     */
    @Override
    public BarkSceneHandle play(BarkScene scene) {
        return play(scene, null, null, OptionalInt.empty());
    }

    /** {@inheritDoc} It plays as {@link #play(BarkScene)} does, as the player's private copy for a per-player scene. */
    @Override
    public BarkSceneHandle play(BarkScene scene, ServerPlayer player) {
        return play(scene, Objects.requireNonNull(player, "player"), null, OptionalInt.empty());
    }

    /**
     * Plays a data file's shared scene or a trigger's, as {@link #play(BarkScene)} does, with the file's hooks and a limit on
     * how long it waits for a reply: {@link #play(BarkScene, ServerPlayer, FileHooks, OptionalInt)} with no player.
     *
     * @param scene           the scene, built from the file or by a Java trigger
     * @param hooks           the file's hooks, whose scene id its picks carry as their source, or null for a scene built in Java
     * @param replyLimitTicks how long it waits for a reply at a step with no timeout, or empty for no limit (see
     *                        {@link net.slk.barks.core.data.StartContext#replyLimitTicks})
     * @return a handle for the scene
     * @throws IllegalArgumentException if the scene is per player
     */
    public BarkSceneHandle play(BarkScene scene, @Nullable FileHooks hooks, OptionalInt replyLimitTicks) {
        return play(scene, null, hooks, replyLimitTicks);
    }

    /**
     * Plays a scene, a data file's or a trigger's with the file's hooks and a limit on how long it waits for a reply, as
     * {@link #play(BarkScene)} does; a per-player scene as the player's private copy. The hooks hear each accepted pick before
     * the handle's other pick callbacks, and the end before its other finish callbacks. At a waiting step that offers replies
     * and has no timeout, the scene ends CANCELLED once the limit has passed since the step was reached. Only
     * {@link FileStarts} and {@link Triggers} call it with hooks or a limit.
     *
     * @param scene           the scene, built from the file or by a Java trigger
     * @param player          the player a per-player scene is played for; for a shared scene, ignored, and may be null
     * @param hooks           the file's hooks, whose scene id its picks carry as their source, or null for a scene built in Java
     * @param replyLimitTicks how long it waits for a reply at a step with no timeout, or empty for no limit (see
     *                        {@link net.slk.barks.core.data.StartContext#replyLimitTicks})
     * @return a handle for the scene
     * @throws IllegalArgumentException if the scene is per player and no player is given
     */
    public BarkSceneHandle play(BarkScene scene, @Nullable ServerPlayer player, @Nullable FileHooks hooks, OptionalInt replyLimitTicks) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(replyLimitTicks, "replyLimitTicks");
        if (scene.perPlayer() && player == null) {
            throw new IllegalArgumentException("a per-player scene is played for a player, with Barks.play(scene, player): " + scene);
        }
        return playScene(scene, scene.perPlayer() ? player.getUUID() : null, hooks, replyLimitTicks);
    }

    /**
     * Plays a scene, shared or as a player's private copy, with a file's hooks or, for one built in Java, none, and a limit on
     * its wait for a reply, or none.
     *
     * @param privatePlayer the player whose private copy it is, or null for a shared scene
     */
    private BarkSceneHandle playScene(BarkScene scene, @Nullable UUID privatePlayer, @Nullable FileHooks hooks,
            OptionalInt replyLimitTicks) {
        String description = describe(scene);
        MinecraftServer on = serverOf(scene);
        if (on == null) {
            // While clearing, the engine serves no server: a scene of screen spots is simply cancelled then, as a line is.
            if (!clearing && warnedClientSide.compareAndSet(false, true)) {
                LOGGER.warn("Barks.play was called on the client, or with no server running, for {}: scenes are played on the server, so it "
                        + "and any later call there are cancelled", description);
            }
            return SceneHandle.completed(description, privatePlayer != null, BarkOutcome.CANCELLED);
        }
        Optional<Identifier> source = hooks == null ? Optional.empty() : hooks.sceneId();
        SceneRun run = new SceneRun(this, scenes, scene, source, nextSceneId.getAndIncrement(), on, description, () -> dropsCallbacks(on),
                replyLimitTicks, privatePlayer);
        if (hooks != null) {
            run.handle().onPick(hooks::onPick).onFinish(hooks::onEnd);
        }
        onServerThread(on, () -> {
            if (clearing || !on.isRunning()) {
                // Stopping or stopped: nothing would ever play or end the scene.
                run.handle().complete(BarkOutcome.CANCELLED);
            } else {
                scenes.play(run);
            }
        });
        return run.handle();
    }

    /**
     * {@inheritDoc} The conversation plays on its player's server, as a scene of its moments' speakers. One with an entity on
     * the client, which is never a speaker of the server's, is cancelled, as is one started with no server open, with the one
     * warning {@link #say(BarkSpeaker, Bark)} gives.
     */
    @Override
    public BarkConversationHandle talk(BarkConversation conversation, ServerPlayer player) {
        return startConversation(conversation, player, null, OptionalInt.empty());
    }

    /**
     * Starts a data file's conversation or a trigger's, as {@link #talk(BarkConversation, ServerPlayer)} does, with the file's
     * hooks and a limit on how long it waits for a reply. The hooks hear each accepted pick before the handle's other pick
     * callbacks, each moment as it begins, before its steps are worked out, and the end before the handle's other finish
     * callbacks, and they say which of each moment's lines are said. At a moment that offers replies and has no time limit,
     * the conversation ends CANCELLED once the limit has passed since its replies were offered. Only {@link FileStarts} and
     * {@link Triggers} call it.
     *
     * @param conversation    the conversation, built from the file or by a Java trigger
     * @param player          the player it is with
     * @param hooks           the file's hooks, or null for a conversation built in Java
     * @param replyLimitTicks how long it waits for a reply at a moment with no time limit, or empty for no limit (see
     *                        {@link net.slk.barks.core.data.StartContext#replyLimitTicks})
     * @return a handle for the conversation
     */
    public BarkConversationHandle talk(BarkConversation conversation, ServerPlayer player, @Nullable FileHooks hooks,
            OptionalInt replyLimitTicks) {
        return startConversation(conversation, player, hooks, Objects.requireNonNull(replyLimitTicks, "replyLimitTicks"));
    }

    /**
     * Starts a conversation, with a file's hooks or, for one built in Java, none, and a limit on its wait for a reply, or
     * none.
     */
    private BarkConversationHandle startConversation(BarkConversation conversation, ServerPlayer player, @Nullable FileHooks hooks,
            OptionalInt replyLimitTicks) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(player, "player");
        ConversationFlow flow = new ConversationFlow(conversation, player.getUUID(), hooks == null ? ConversationFlow.Hooks.NONE : hooks);
        Set<BarkSpeaker> speakers = flow.speakers();
        // What the handle answers: the speakers and a file's roles, the player left out of both.
        SequencedSet<BarkSpeaker> others = new LinkedHashSet<>(speakers);
        others.remove(BarkSpeaker.of(player));
        SequencedMap<String, BarkSpeaker> roles = new LinkedHashMap<>(hooks == null ? Map.of() : hooks.roles());
        roles.remove(RoleSpec.PLAYER);
        String description = "conversation with " + player.getName().getString() + " of "
                + speakers.stream().map(BarkSpeaker::toString).collect(Collectors.joining(", "));
        MinecraftServer on = server == null || onTheClient(speakers) ? null : player.level().getServer();
        if (on == null) {
            // While clearing, the engine serves no server: a conversation is simply cancelled then, as a line is.
            if (!clearing && warnedClientSide.compareAndSet(false, true)) {
                LOGGER.warn("Barks.talk was called on the client, or with no server running, for {}: conversations are played on the "
                        + "server, so it and any later call there are cancelled", description);
            }
            return ConversationHandle.completed(description, player.getUUID(), conversation.id(), others, roles, conversation.perPlayer(),
                    BarkOutcome.CANCELLED);
        }
        SceneRun run = new SceneRun(this, scenes, flow, conversation.id(), nextSceneId.getAndIncrement(), on, description,
                () -> dropsCallbacks(on), replyLimitTicks);
        ConversationHandle handle = new ConversationHandle(run.handle(), flow, player.getUUID(), conversation.id(), others, roles);
        // Before it is played, so conversationOf finds this handle from its player and its speakers.
        run.conversation(handle);
        if (hooks != null) {
            handle.onPick(hooks::onPick).onFinish(hooks::onEnd);
        }
        onServerThread(on, () -> {
            if (clearing || !on.isRunning()) {
                run.handle().complete(BarkOutcome.CANCELLED); // stopping or stopped: nothing would ever play or end it
            } else {
                // The meeting, before any moment begins, and the picks and finish of one with an id, after the file's hooks.
                ConversationMemory.watch(handle, conversation, player, speakers);
                scenes.play(run);
            }
        });
        return handle;
    }

    /** {@inheritDoc} It starts it through {@link FileStarts}. */
    @Override
    public BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player) {
        return talk(conversation, player, Map.of());
    }

    /** {@inheritDoc} It starts it through {@link FileStarts}. */
    @Override
    public BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player, Map<String, BarkSpeaker> roles) {
        return FileStarts.talk(this, conversation, player, roles);
    }

    /** {@inheritDoc} It starts it through {@link FileStarts}, at the player's position in their level. */
    @Override
    public BarkStart<BarkSceneHandle> play(Identifier scene, ServerPlayer near, Map<String, BarkSpeaker> roles) {
        return FileStarts.play(this, scene, near.level(), near.position(), near, roles);
    }

    /** {@inheritDoc} It starts it through {@link FileStarts}, with no player. */
    @Override
    public BarkStart<BarkSceneHandle> play(Identifier scene, ServerLevel level, Vec3 at, Map<String, BarkSpeaker> roles) {
        return FileStarts.play(this, scene, level, at, null, roles);
    }

    /**
     * Gives the engine's scenes, which a file's start asks which speakers are free and whether its player is talking.
     *
     * @return the scenes
     */
    public Scenes scenes() {
        return scenes;
    }

    /**
     * Gives the engine's triggers, which the loader glue fires on the server thread.
     *
     * @return the triggers
     */
    public Triggers triggers() {
        return triggers;
    }

    /** {@inheritDoc} It may be asked from any thread: the answer is the shared scene holding the speaker as it is asked. */
    @Override
    public Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker) {
        Objects.requireNonNull(speaker, "speaker");
        return Optional.ofNullable(scenes.claimOf(speaker)).map(SceneRun::handle);
    }

    /** {@inheritDoc} It may be asked from any thread, as {@link #sceneOf(BarkSpeaker)} may. */
    @Override
    public Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker, ServerPlayer player) {
        return Optional.ofNullable(runFor(speaker, player)).map(SceneRun::handle);
    }

    /** {@inheritDoc} It may be asked from any thread, as {@link #sceneOf(BarkSpeaker)} may. */
    @Override
    public List<BarkSceneHandle> scenesOf(BarkSpeaker speaker) {
        Objects.requireNonNull(speaker, "speaker");
        return scenes.runsOf(speaker).stream().map(SceneRun::handle).collect(Collectors.toUnmodifiableList());
    }

    /** {@inheritDoc} It may be asked from any thread, as {@link #sceneOf(BarkSpeaker)} may. */
    @Override
    public Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker, ServerPlayer player) {
        SceneRun run = runFor(speaker, player);
        return Optional.ofNullable(run == null ? null : run.conversation());
    }

    /** The run that holds a speaker for a player: the player's private copy with it, else the shared run; null for none. */
    private @Nullable SceneRun runFor(BarkSpeaker speaker, ServerPlayer player) {
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(player, "player");
        SceneRun copy = scenes.privateRunOf(speaker, player.getUUID());
        return copy != null ? copy : scenes.claimOf(speaker);
    }

    /**
     * {@inheritDoc} It finds the conversation as {@link Scenes#conversationOf} does, the playing ones first, then those
     * waiting, and gives its handle.
     *
     * @throws IllegalStateException if called off the server thread, where the conversations waiting for their speakers are
     *                               kept
     */
    @Override
    public Optional<BarkConversationHandle> conversationOf(ServerPlayer player) {
        Objects.requireNonNull(player, "player");
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("Barks.conversationOf with a player is called on the server thread, where the conversations "
                    + "waiting for their speakers are kept");
        }
        SceneRun run = scenes.conversationRunOf(player.getUUID());
        return Optional.ofNullable(run == null ? null : run.conversation());
    }

    /**
     * {@inheritDoc} It may be asked from any thread, as {@link #sceneOf} may: the answer is the shared conversation holding the
     * speaker as it is asked. A scene's run has no conversation's handle, so a speaker in a plain scene gives empty.
     */
    @Override
    public Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker) {
        Objects.requireNonNull(speaker, "speaker");
        SceneRun run = scenes.claimOf(speaker);
        return Optional.ofNullable(run == null ? null : run.conversation());
    }

    /**
     * {@inheritDoc} They are the current definitions' (see {@link Definitions#current()}), which a reload swaps whole, and which
     * keep them as an immutable list. It may be asked from any thread.
     */
    @Override
    public List<String> dataProblems() {
        return Definitions.current().problems();
    }

    /**
     * {@inheritDoc} The set decides whether the pick counts (see {@link ReplySet#pick}). A message may name any set and index:
     * an id no open set has, from a forged message or a click left over from an earlier world, finds it CLOSED, and an index no
     * reply has is REFUSED.
     *
     * @throws IllegalStateException if called off the server thread, where the engine's state can't be touched
     */
    @Override
    public PickResult pickReply(ServerPlayer player, int set, int index, boolean fromChat) {
        Objects.requireNonNull(player, "player");
        if (!player.level().getServer().isSameThread()) {
            throw new IllegalStateException("a pick is made on the server thread, as the receiver and the command make it");
        }
        ReplySet replies = replySets.get(set);
        return replies == null ? PickResult.CLOSED : replies.pick(player, index, fromChat);
    }

    /**
     * Opens a set of replies a scene's waiting step offers, as the step is reached: it takes the next set id, and picks find it
     * until it closes. The caller shows it. Its range is the asking line's, else the scene's, else the speech shape's.
     *
     * @param run     the scene's run, which the set's accepted pick goes to
     * @param replies the replies, in order
     * @param under   the record of the speaker they hang under, which the scene holds
     * @param asking  the line that asks, or null for none
     */
    ReplySet openReplies(SceneRun run, List<BarkReply> replies, Speaker under, @Nullable Line asking) {
        double range = asking != null ? asking.range : run.settings.range().orElseGet(() -> config.get().range(BarkShape.SPEECH));
        ReplySet set = new ReplySet(nextReplySetId++, this, transport, run, replies, under, asking, range, run.settings.audience(),
                OptionalInt.empty());
        replySets.put(set.id, set);
        return set;
    }

    /**
     * Opens the set that continues a set whose reply was withdrawn at its pick, in its place (see {@link ReplySet#without}):
     * it takes the next set id, and picks find it until it closes. The old set closes sending nothing, and a pick naming it
     * finds it CLOSED. The caller shows the new one.
     *
     * @param old       the set whose reply was withdrawn
     * @param withdrawn the reply's index in it
     */
    ReplySet continueReplies(ReplySet old, int withdrawn) {
        old.forget();
        ReplySet set = old.without(withdrawn, nextReplySetId++);
        replySets.put(set.id, set);
        return set;
    }

    /** Forgets a set of replies that closed: a pick naming it finds it CLOSED. */
    void forget(ReplySet set) {
        replySets.remove(set.id, set);
    }

    /** A random base for the ids of sets of replies, kept clear of the top of the range so counting on stays positive. */
    private static int replySetIdBase() {
        return ThreadLocalRandom.current().nextInt(1 << 30);
    }

    /**
     * Tells the engine an entity was hurt, by any damage from any source: the loader glue calls it on the server thread, as the
     * damage is dealt. Each scene or conversation that holds it as a speaker, the shared one and each player's private copy,
     * is interrupted with its own setting, if it {@link BarkScene#interruptsWhenHurt() asks for this}, the hurt speaker saying
     * the reaction unless the setting names who does. One no shared scene or conversation held as it was hit, and that the
     * blow didn't kill, fires its {@code hurt} triggers, which have a player when a player dealt the blow: one a shared scene
     * held skips them, even when the scene's interruption ends it at once. A private copy of that player's with it, still
     * playing after its interruption, keeps them from firing too, as for any trigger (see {@link Triggers});
     * other players' copies don't, and the line of one that fires is held back from their players.
     *
     * @param entity the entity hurt
     * @param by the player who dealt the blow, or null if none did; the loader glue counts a mod's fake player as none
     */
    public void hurt(LivingEntity entity, @Nullable ServerPlayer by) {
        BarkSpeaker speaker = BarkSpeaker.of(entity);
        // As in 0.10, an NPC a shared scene holds skips its triggers. Asked before the interruptions, as one may end the scene
        // at once.
        boolean sharedHeld = scenes.isClaimedShared(speaker);
        for (SceneRun scene : scenes.runsOf(speaker)) {
            if (scene.settings.interruptsWhenHurt()) {
                onServerThread(scene.server, () -> scene.interrupt(scene.settings.interruption(), speaker));
            }
        }
        if (!sharedHeld && !entity.isDeadOrDying()) {
            triggers.fire(TriggerOn.HURT, by, entity, Map.of());
        }
    }

    /**
     * Tells the engine an entity died: the loader glue calls it on the server thread, as it dies. It fires the entity's
     * {@code death} triggers, which have a player when a player dealt the blow, and whose line is said from where its eyes
     * were; then what its triggers kept with no player goes (see {@link Triggers#died}).
     *
     * @param entity the entity that died
     * @param by the player who dealt the blow, or null if none did; the loader glue counts a mod's fake player as none
     */
    public void died(LivingEntity entity, @Nullable ServerPlayer by) {
        triggers.died(entity, by);
    }

    /**
     * The server a scene plays on: its first world speaker's level's, else the one the engine serves.
     *
     * @return the server, or null for a scene with an entity on the client, or with no world speaker and no server open
     */
    private @Nullable MinecraftServer serverOf(BarkScene scene) {
        Set<BarkSpeaker> speakers = Scenes.speakers(scene.steps());
        if (onTheClient(speakers)) {
            return null;
        }
        return speakers.stream().flatMap(speaker -> speaker.level().stream()).findFirst().map(ServerLevel::getServer).orElse(server);
    }

    /** Whether one of these speakers is an entity on the client, which is never a speaker of the server's. */
    private static boolean onTheClient(Set<BarkSpeaker> speakers) {
        return speakers.stream().anyMatch(speaker -> speaker.level().isEmpty() && speaker.entity().isPresent());
    }

    /**
     * Says a plain line for an entity: {@link #say(BarkSpeaker, Component)} with its speaker, as {@code Barks} does.
     *
     * @param speaker the entity that speaks
     * @param text    the line
     * @return a handle for the line
     */
    public BarkHandle say(Entity speaker, Component text) {
        return say(BarkSpeaker.of(speaker), text);
    }

    /**
     * Says a bark for an entity: {@link #say(BarkSpeaker, Bark)} with its speaker, as {@code Barks} does.
     *
     * @param speaker the entity that speaks
     * @param bark    the bark
     * @return a handle for the line
     */
    public BarkHandle say(Entity speaker, Bark bark) {
        return say(BarkSpeaker.of(speaker), bark);
    }

    /**
     * Says several barks for an entity: {@link #sayAll(BarkSpeaker, List)} with its speaker, as {@code Barks} does.
     *
     * @param speaker the entity that speaks
     * @param barks   the lines, in order
     * @return one handle per line, in the same order
     */
    public List<BarkHandle> sayAll(Entity speaker, List<Bark> barks) {
        return sayAll(BarkSpeaker.of(speaker), barks);
    }

    /**
     * Stops an entity: {@link #stop(BarkSpeaker)} with its speaker, as {@code Barks} does.
     *
     * @param speaker the entity
     */
    public void stop(Entity speaker) {
        stop(BarkSpeaker.of(speaker));
    }

    /**
     * Tells whether an entity is speaking: {@link #isSpeaking(BarkSpeaker)} with its speaker, as {@code Barks} does.
     *
     * @param speaker the entity
     * @return true if it is speaking
     */
    public boolean isSpeaking(Entity speaker) {
        return isSpeaking(BarkSpeaker.of(speaker));
    }

    /**
     * Advances every speaker and scene to the engine's tick (see {@link #now}), then has the triggers notice what came about:
     * players coming near, walking into places and earning advancements, chatter due, and night, day and the rain. Called on
     * the server thread at the end of each server tick. While a test holds the clock, it does nothing on a tick not stepped.
     *
     * @param server the server, whose tick count the engine's clock follows
     */
    public void tick(MinecraftServer server) {
        if (!clock.ticks(server.getTickCount())) {
            return; // a test holds the clock, and this tick wasn't stepped (see holdClock)
        }
        long now = now(server);
        // A copy: callbacks may add or remove speakers while this runs.
        for (Speaker record : List.copyOf(speakers.values())) {
            if (record.server != server) {
                // Left over from a server that stopped (a line said while it was clearing): its players are gone.
                speakers.remove(record.speaker, record);
                cancelSilently(record);
                continue;
            }
            List<Ended<Line>> ended = new ArrayList<>();
            Start started = null;
            if (record.isGone()) {
                ended.addAll(record.queue.clear(BarkOutcome.SPEAKER_GONE));
                speakers.remove(record.speaker, record);
            } else {
                started = advance(record, now, ended);
            }
            finish(ended, started);
        }
        // A scene's line waits for its speaker's own line to end, which may have ended just now.
        scenes.tick(server);
        // Last, so who is busy or speaking is as this tick left them.
        triggers.tick(server);
    }

    /**
     * Completes every pending handle as CANCELLED, without running its callbacks, and forgets every speaker and scene. From now
     * on, until {@link #open}, lines and scenes are cancelled as they are said and played, and callbacks are dropped. Called
     * when the server has stopped, so nothing is sent.
     */
    public void clear() {
        clearing = true;
        server = null;
        scenes.clear();
        triggers.clear(); // what they started ends here, without its callbacks
        replySets.clear(); // each closed silently with its scene
        while (!speakers.isEmpty()) {
            List<Speaker> all = List.copyOf(speakers.values());
            for (Speaker record : all) {
                speakers.remove(record.speaker, record);
            }
            for (Speaker record : all) {
                cancelSilently(record);
            }
        }
    }

    /**
     * Makes a cleared engine take lines and run callbacks again, for this server: a screen spot's line is played there, its
     * player found among the server's players. Called when a server starts: in singleplayer the engine outlives each world's
     * integrated server.
     *
     * @param server the server starting
     */
    public void open(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
        clearing = false;
        clock.reset(server.getTickCount());
        warnedDroppedCallbacks.set(false);
        nextReplySetId = replySetIdBase();
    }

    /**
     * Gives the server the engine serves: the one {@link #open} was last given, until {@link #clear}. It may be asked from
     * any thread. A server that is shutting down is still given until it has stopped, so a caller that needs a running one
     * asks {@link MinecraftServer#isRunning()} too.
     *
     * @return the server, or null before the first opens and once it has stopped
     */
    public @Nullable MinecraftServer server() {
        return server;
    }

    /**
     * Picks one-of turns with this random source from now on, in place of the server's. It is for tests, which give a seeded
     * one, so the turns their scenes and conversations pick are the same each run, on an engine of their own. Once set, there
     * is no going back to the server's source: a later call only sets another. Called on the server thread.
     *
     * @param random the random source, used on the server thread only
     */
    public void pickWith(RandomSource random) {
        this.picks = Objects.requireNonNull(random, "random");
    }

    /**
     * Gives the tick the engine's lines, scenes and conversations run on: the server's tick count, less the ticks a test held
     * the clock for, and while a test holds it, the tick it stands at (see {@link #holdClock}). In a player's game it is the
     * server's tick count. Asked on the server thread.
     *
     * @param on the server
     * @return the engine's tick
     */
    public long now(MinecraftServer on) {
        return clock.now(on.getTickCount());
    }

    /**
     * For tests only: holds the engine's clock, so its lines, scenes and conversations stand still while the server ticks on,
     * until {@link #releaseClock()}. The engine does no work on a server tick but those {@link #stepClock()} lets through, its
     * triggers' included. Held, the clock reads the tick it stands at all through each server tick, stepped or not, and only
     * the end of a stepped tick moves it on, by one: a line said or a scene played meanwhile, between ticks or during one, as
     * a hurt speaker's interruption is, starts at the held tick, though the server's count went up as the tick
     * began. A docs recording holds it to keep the server's lines in step with a held bubble clock, which it moves on by less
     * than a tick a frame. Called on the server thread.
     */
    public void holdClock() {
        clock.hold();
    }

    /**
     * For tests only: lets the held clock on by one tick, on the next server tick that hasn't been let through already: the
     * engine does that tick's work as it always does. Called on the server thread.
     *
     * @throws IllegalStateException if the clock isn't held
     */
    public void stepClock() {
        clock.step();
    }

    /**
     * For tests only: lets the clock run with the server again, on from the tick it stood at, dropping the steps not yet
     * taken. Called on the server thread.
     */
    public void releaseClock() {
        clock.release();
    }

    /**
     * The random source a scene or conversation played on this server picks its one-of turns with: the one a test gave, else
     * the server's overworld's. Asked on the server thread.
     */
    RandomSource picks(MinecraftServer on) {
        return picks != null ? picks : on.overworld().getRandom();
    }

    /** Cancels a forgotten speaker's lines, sending nothing: its server has stopped. */
    private static void cancelSilently(Speaker record) {
        for (Ended<Line> ended : record.queue.clear(BarkOutcome.CANCELLED)) {
            ended.line().handle.complete(ended.outcome());
        }
    }

    /**
     * The rest of {@link #say(BarkSpeaker, Bark)}, on the server thread.
     *
     * @param level  the level the line is said in, or null for a screen spot
     * @param server the server it plays on
     */
    private void enqueue(BarkSpeaker speaker, @Nullable ServerLevel level, MinecraftServer server, Bark said, Handle handle) {
        if (handle.isDone()) {
            return; // cancelled while the call waited for the server thread
        }
        if (clearing || !server.isRunning()) {
            // Stopping or stopped: nothing would ever play or end the line.
            handle.complete(BarkOutcome.CANCELLED);
            return;
        }
        Bark changed = BeforeSayListeners.fire(speaker, Definitions.current().applyLineSettings(said), null);
        if (changed == null) {
            handle.complete(BarkOutcome.CANCELLED);
            return;
        }
        Bark bark = sendable(changed, server);
        Split split = Split.of(bark);
        if (split.showsNothing()) {
            // Empty, blank, or only markup (ruling R8): nothing to show.
            handle.complete(BarkOutcome.FINISHED);
            return;
        }
        List<Ended<Line>> ended = new ArrayList<>();
        Speaker record = record(speaker, level, server, ended);
        // A block line is tied to the block there as it is said (see SpeakerPlaces.keeps).
        List<Line> lines = lines(record, bark, handle, split, SpeakerPlaces.blockAt(speaker), null, bark.durationTicks());
        // A line that interrupts leaves the lines waiting aside for players in private copies be: they wait on, and it is
        // held back from those players anyway.
        Predicate<Line> waitsAside = line -> waitsForPrivatePlayers(record, line);
        for (Line line : lines) {
            int turn = BarkTiming.turnTicks(line.thinkingTicks, line.openingTicks, line.typingTicks, line.holdTicks);
            // Only the first part interrupts: the others queue behind it, each carrying on the line, so that a scene that
            // holds the speaker meanwhile still lets the whole line play.
            boolean interrupts = bark.interrupt() && line.isFirst();
            ended.addAll(record.queue.add(new SpeakerQueue.Entry<>(line, turn, interrupts, !line.isFirst()), waitsAside));
        }
        SceneRun scene = scenes.claimOf(speaker);
        if (scene != null && bark.interrupt()) {
            // The line interrupts its speaker's shared scene too: the scene ends, its bubbles playing out, and lets the
            // speaker's queue run, this line now first in it. Players' private copies play on.
            scene.end(BarkOutcome.INTERRUPTED);
        }
        Start started = advance(record, now(server), ended);
        finish(ended, started);
    }

    /**
     * The speaker's record, made if it has none. One left from another entity with this UUID (a respawned player), from this
     * one in another level, or from the same place on another server (the next world in singleplayer) is gone: its lines end
     * as SPEAKER_GONE, into {@code ended}, and a new record takes its place.
     *
     * @param level the level the speaker speaks in, or null for a screen spot
     */
    private Speaker record(BarkSpeaker speaker, @Nullable ServerLevel level, MinecraftServer server, List<Ended<Line>> ended) {
        Entity entity = speaker.entity().orElse(null);
        Speaker record = speakers.get(speaker);
        if (record != null && (record.entity != entity || record.level != level || record.server != server)) {
            ended.addAll(record.queue.clear(BarkOutcome.SPEAKER_GONE));
            speakers.remove(speaker, record);
            record = null;
        }
        if (record == null) {
            record = new Speaker(speaker, level, server);
            speakers.put(speaker, record);
        }
        return record;
    }

    /**
     * A bark's text in the server's translation, cut at each {@code <next>}, as the server times it there, each part parsed
     * alone.
     *
     * @param runs   the parts' styled runs
     * @param parsed each part, parsed
     */
    private record Split(List<List<StyledRun<Style>>> runs, List<ParsedLine<Object>> parsed) {
        static Split of(Bark bark) {
            List<List<StyledRun<Style>>> runs = LineParts.split(ComponentLines.runs(bark.text()));
            List<ParsedLine<Object>> parsed = new ArrayList<>(runs.size());
            for (List<StyledRun<Style>> part : runs) {
                String text = part.stream().map(StyledRun::text).collect(Collectors.joining());
                parsed.add(BarkMarkup.parse(List.of(new StyledRun<>(text, null)), ServerMarkup.context()));
            }
            return new Split(runs, parsed);
        }

        /** Whether no part shows anything: an empty or blank line, or one of markup alone. */
        boolean showsNothing() {
            return parsed.stream().allMatch(part -> part.plainText().isBlank());
        }
    }

    /**
     * Makes a said line's lines, each timed by its own text: one for a line that {@code <next>} doesn't cut, and for one it
     * does, one per part of the server's translation, in order. A part with nothing to show but markup is left out, and the
     * others keep their numbers, so a client still finds its own translation's part by number. Only the first part thinks,
     * and each part holds for the given hold, if there is one. Each knows where a cut lands at its {@code <cut>}, if it has
     * one. The handle is given the first.
     *
     * @param split the server's translation, cut at each {@code <next>}; at least one part shows something
     * @param block for a block speaker, the block there as the line is said; null for other kinds
     * @param scene the scene the line is a turn of, or null for an ordinary line
     * @param fixedHold each part's hold, whatever its length: the bark's duration, or an aside's hold; empty to hold by its
     *                  letters
     * @return the lines, in order, each knowing the others
     */
    private List<Line> lines(Speaker record, Bark bark, Handle handle, Split split, @Nullable Block block, @Nullable SceneRun scene,
            OptionalInt fixedHold) {
        BarkEmotion emotion = emotionOf(bark.emotion());
        double cps = bark.typingSpeed().orElse(BarkTiming.DEFAULT_TYPING_CPS) * emotion.typingSpeedMultiplier();
        EffectTimings timings = EffectTimings.registered();
        float emphasisFactor = BarkTiming.emphasisFactor(emotion, timings);
        int opening = BarkTiming.openingTicks(emotion, timings);
        // Each part is sent every value of the line: a reader's translation may have a value in another part than the server's.
        Set<ValueRef> valueRefs = new LinkedHashSet<>();
        split.parsed().forEach(part -> valueRefs.addAll(part.valueRefs()));
        Set<ValueRef> refs = Collections.unmodifiableSet(valueRefs);
        int count = split.runs().size();
        List<Line> lines = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            ParsedLine<Object> part = split.parsed().get(index);
            if (part.plainText().isBlank()) {
                continue;
            }
            // Each value times as one letter, "?", for now: the values are worked out as the line starts (see sendWithValues).
            int typing = BarkTiming.typingTicks(part, cps, emphasisFactor);
            int hold = fixedHold.orElseGet(() -> BarkTiming.holdTicks(part.visibleCharacters()));
            int thinking = lines.isEmpty() ? bark.thinkingTicks() : 0;
            OptionalInt cut = part.cutAt();
            OptionalInt cutTicks = cut.isPresent()
                    ? OptionalInt.of(BarkTiming.typingTicksBefore(part, cut.getAsInt(), cps, emphasisFactor)) : OptionalInt.empty();
            Component text = count > 1 ? textOf(split.runs().get(index)) : bark.text();
            lines.add(new Line(record, bark, handle, scene, text, index, count, refs, block, cps, emphasisFactor, thinking, opening,
                    typing, fixedHold, hold, cutTicks));
        }
        List<Line> all = List.copyOf(lines);
        all.forEach(line -> line.parts = all);
        handle.line = all.getFirst();
        return all;
    }

    /**
     * A scene's turn's lines, for the speaker's record, timed as a said line's are and tied, for a block, to the block there
     * now: none if the line has nothing to show.
     *
     * @param fixedHold each part's hold, whatever its length: the bark's duration, or an aside's hold; empty to hold by its
     *                  letters
     */
    List<Line> sceneLines(Speaker record, Bark bark, Handle handle, SceneRun scene, OptionalInt fixedHold) {
        Bark sent = sendable(bark, record.server);
        Split split = Split.of(sent);
        return split.showsNothing() ? List.of()
                : lines(record, sent, handle, split, SpeakerPlaces.blockAt(record.speaker), scene, fixedHold);
    }

    /**
     * A line as it can be sent to a player: its text, and the name it gives, as they are if each can be, else as its plain
     * words, logged once (see {@link Sendable#orPlain}). One that can't be would fail to encode on the netty thread and
     * disconnect every Barks reader it reaches. It is tried once, as the line is said or its turn starts, before it is cut into
     * parts and timed, so every part, every reader and every chat line are made from what was tried. A name the line doesn't
     * give is the speaker's own, which vanilla sends the same players anyway.
     *
     * @param bark the line, after its BeforeSay listeners
     * @return the line itself if both can be sent, else a copy with what can't be in plain words
     */
    private static Bark sendable(Bark bark, MinecraftServer server) {
        RegistryAccess registries = server.registryAccess();
        Component text = Sendable.orPlain(bark.text(), registries, "a line's text");
        Component name = bark.speakerName().orElse(null);
        Component sentName = name == null ? null : Sendable.orPlain(name, registries, "a line's speaker name");
        if (text == bark.text() && sentName == name) {
            return bark;
        }
        Bark.Builder sent = bark.toBuilder().text(text);
        if (sentName != null) {
            sent.speakerName(sentName);
        }
        return sent.build();
    }

    /** A new handle for a line on this server, whose cancel runs on the server thread. */
    Handle newHandle(String description, MinecraftServer on) {
        return new Handle(description, on, () -> dropsCallbacks(on), h -> onServerThread(on, () -> cancel(h)));
    }

    /**
     * Gives a scene the speaker's record, made if it has none, and for a shared scene, holds its queue: the line it is saying,
     * if any, plays on, every part of it for a line cut by {@code <next>}, and its other queued lines wait until the scene lets
     * it go. A private copy holds no queue. A record left over from another entity with its UUID, or from another level, is
     * replaced, as {@link #record} does.
     *
     * @param fallback the scene's server, for a screen spot
     * @param ended    gets the lines of a record that was replaced, for the scene to settle once it holds the speaker
     * @param hold     whether to hold the queue: true for a shared scene
     */
    Speaker claim(BarkSpeaker speaker, MinecraftServer fallback, List<Ended<Line>> ended, boolean hold) {
        ServerLevel level = speaker.level().orElse(null);
        Speaker record = record(speaker, level, level != null ? level.getServer() : fallback, ended);
        if (hold) {
            record.queue.hold(true);
        }
        return record;
    }

    /**
     * Whether a player is still seeing a line of a speaker's: a part of the line its queue is busy with was sent to them as a
     * bubble, the gap between two parts included, or a part of a turn of the speaker's in its shared scene was, and the turn
     * isn't over. A private copy's turn waits until it isn't, so its player sees the speaker's line to its end, every part of
     * it, and never two lines of the speaker at once.
     *
     * @param record the speaker's record
     * @param player the player's UUID
     * @param now    the engine's tick
     */
    boolean isShowing(Speaker record, UUID player, long now) {
        Line line = record.queue.busyWith().orElse(null);
        if (line != null && seenBy(line, player)) {
            return true;
        }
        SceneRun shared = scenes.claimOf(record.speaker);
        return shared != null && shared.isShowing(record.speaker, player, now);
    }

    /** Whether a part of a line, this one or another of its bark's, was sent to the player as a bubble. */
    static boolean seenBy(Line line, UUID player) {
        for (Line part : line.parts) {
            if (part.viewers.contains(player)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The players a line is held back from as it starts: those in private copies with its speaker other than its own scene,
     * for whom their copy wins. A player shown an earlier part of the line sees it to its end, though, as their copy waits for
     * it (see {@link #isShowing}).
     */
    private Set<UUID> heldBack(Speaker record, Line line) {
        Set<UUID> players = scenes.privatePlayersOf(record.speaker, line.scene);
        if (players.isEmpty() || line.isFirst()) {
            return players;
        }
        Set<UUID> held = new HashSet<>(players);
        for (Line part : line.parts) {
            if (part == line) {
                break;
            }
            held.removeAll(part.viewers);
        }
        return held;
    }

    /**
     * Runs a speaker's queue as its scene lets it go, which has already let go its hold, if it had one: the lines said to it
     * meanwhile start now, as does a line that waited aside for a private copy's player, and it is forgotten once idle. A
     * record stopped, gone or replaced meanwhile has nothing of its own to run.
     */
    void release(Speaker record) {
        if (speakers.get(record.speaker) != record) {
            return;
        }
        List<Ended<Line>> ended = new ArrayList<>();
        Start started = advance(record, now(record.server), ended);
        finish(ended, started);
    }

    /** A part's styled runs as text again: a literal per run, in its style. */
    private static Component textOf(List<StyledRun<Style>> runs) {
        MutableComponent text = Component.empty();
        for (StyledRun<Style> run : runs) {
            text.append(Component.literal(run.text()).setStyle(run.style()));
        }
        return text;
    }

    /** Cancels a handle's line, every part of it still to play, on the server thread. */
    private void cancel(Handle handle) {
        Line line = handle.line;
        if (line == null) {
            // Its say() still waits for the server thread, and will skip the line when it runs.
            handle.complete(BarkOutcome.CANCELLED);
            return;
        }
        if (line.scene != null) {
            // A scene's line ends alone, and its scene carries on.
            line.scene.cancelTurn(handle);
            return;
        }
        Speaker record = line.speaker;
        List<Ended<Line>> ended = new ArrayList<>();
        for (Line part : line.parts) {
            record.queue.cancel(part).ifPresent(ended::add);
        }
        if (ended.isEmpty()) {
            return; // it already ended
        }
        Start started = advance(record, now(record.server), ended);
        finish(ended, started);
    }

    /**
     * Runs a speaker's queue at the given tick: ends a finished line, starts the next one, passing over those that wait aside
     * for players in private copies (see {@link #waitsForPrivatePlayers}), and forgets the speaker once it is idle and no
     * scene holds it. A speaker that is gone is left for {@link #tick} to settle: its lines are never shown, and a callback
     * that says a line again on SPEAKER_GONE gets one more SPEAKER_GONE on the next tick, not a recursion.
     *
     * <p>A block line whose block was broken or replaced ends here as SPEAKER_GONE: the playing one at once, a queued one as its
     * turn comes, without being shown. The speaker isn't gone, so the next line, one said to the new block, may start at once.
     *
     * @return the line started, with who was sent it, for {@link #finish} to report; null if none started, or the one that
     *         did was ended by a value source before it was shown
     */
    private @Nullable Start advance(Speaker record, long now, List<Ended<Line>> ended) {
        if (record.isGone()) {
            return null;
        }
        // A playing block line whose block was broken or replaced ends now, so finish() sends its viewers the end.
        record.queue.current().filter(line -> !record.keeps(line))
                .flatMap(line -> record.queue.end(line, BarkOutcome.SPEAKER_GONE)).ifPresent(ended::add);
        Start started = null;
        Predicate<Line> waitsAside = line -> waitsForPrivatePlayers(record, line);
        for (Optional<Line> next = record.queue.tick(now, ended, waitsAside); next.isPresent();
                next = record.queue.tick(now, ended, waitsAside)) {
            Line line = next.get();
            if (record.keeps(line)) {
                // A null from start() is a line a value source ended as it started: it has nothing to report.
                started = start(line);
                break;
            }
            // Its block was broken or replaced before its turn: it ends unshown, and the next line may start at once.
            record.queue.end(line, BarkOutcome.SPEAKER_GONE).ifPresent(ended::add);
        }
        if (record.queue.isEmpty() && !scenes.isClaimed(record.speaker)) {
            speakers.remove(record.speaker, record);
        }
        return started;
    }

    /**
     * Whether a queued line waits aside, as its turn would come: the players it would reach, as {@link Deliveries#plan} plans
     * them now, are all in private copies with its speaker, for whom those copies win. It waits until one of them is free,
     * while the lines after it play. A line that would reach no one doesn't wait, and starts as any line does. As a line that
     * interrupts is queued, this is asked of the queued lines too, and it ends none that wait (see
     * {@link SpeakerQueue#add(SpeakerQueue.Entry, Predicate)}).
     */
    private boolean waitsForPrivatePlayers(Speaker record, Line line) {
        Set<UUID> privatePlayers = scenes.privatePlayersOf(record.speaker, null);
        if (privatePlayers.isEmpty()) {
            return false;
        }
        Bark bark = line.bark;
        double range = bark.range().orElseGet(() -> config.get().range(bark.shape()));
        List<Deliveries.Listener> listeners = new ArrayList<>();
        for (ServerPlayer player : SpeakerPlaces.players(record.speaker, record.level, record.server)) {
            // Whether a reader gets a bubble or chat doesn't matter here, only whether they are reached.
            listeners.add(new Deliveries.Listener(player.getUUID(), player.position(), BarksProtocol.NONE, false));
        }
        List<Deliveries.Delivery> readers = Deliveries.plan(SpeakerPlaces.position(record.speaker), range, bark.audience(),
                BarksProtocol.NONE, listeners, null);
        return !readers.isEmpty() && readers.stream().allMatch(reader -> privatePlayers.contains(reader.player()));
    }

    /**
     * Shows a line that has just started: a bubble to players whose protocol can show the line and whose client has the
     * speaker loaded, a chat line to the others (R14). Who sees it is settled here, as the line starts: for a speaker in the
     * world, the players of its level in range (a block or a point needs no entity loaded, so it is loaded for all of them);
     * for a screen spot, its player alone, whatever the range; and a conversation's player, within talking distance, whatever
     * the range and audience. The players in a private copy with the speaker are left out of every line of it but their copy's
     * own, as for them the copy wins, except the later parts of a line they were shown the first of (see {@link #heldBack}). A
     * line without value tags sends every bubble the same payload and every chat player the same line; one with value tags goes
     * to each reader with their own values (see {@link #sendWithValues}). A part of a line in parts goes to a reader on
     * protocol 5 as the whole line with its part, and to an older reader as the part's own text; only the first part goes to
     * chat, as the whole line. A scene's line goes to a reader on protocol 5 with its cue, and to an older one without.
     *
     * @return the line, with the players sent each form; null if it ended while its values were worked out
     */
    @Nullable Start start(Line line) {
        Speaker record = line.speaker;
        Bark bark = line.bark;
        line.lineId = nextLineId++;
        double range = bark.range().orElseGet(() -> config.get().range(bark.shape()));
        line.range = range;
        // Only the speaker's own level, or a screen spot's own player: Deliveries does not look at dimensions.
        List<ServerPlayer> players = SpeakerPlaces.players(record.speaker, record.level, record.server);
        List<Deliveries.Listener> listeners = new ArrayList<>(players.size());
        Map<UUID, ServerPlayer> byId = new HashMap<>();
        Map<UUID, Integer> protocols = new HashMap<>();
        Predicate<ServerPlayer> trackers = SpeakerPlaces.trackers(record.speaker, transport);
        for (ServerPlayer player : players) {
            int protocol = transport.protocol(player);
            listeners.add(new Deliveries.Listener(player.getUUID(), player.position(), protocol, trackers.test(player)));
            byId.put(player.getUUID(), player);
            protocols.put(player.getUUID(), protocol);
        }
        // A conversation's line always reaches its player within talking distance, unless their private copy wins.
        UUID always = line.scene == null ? null : line.scene.alwaysReaches();
        List<Deliveries.Delivery> deliveries = Deliveries.plan(SpeakerPlaces.position(record.speaker), range, bark.audience(),
                BarksProtocol.lowestFor(bark, record.speaker), listeners, always, heldBack(record, line));
        if (deliveries.isEmpty()) {
            return new Start(line, List.of(), List.of());
        }
        Component name = bark.speakerName().orElseGet(() -> SpeakerPlaces.name(record.speaker));
        boolean own = ownName(bark, record.speaker);
        if (!line.valueRefs.isEmpty()) {
            return sendWithValues(line, deliveries, byId, protocols, name, own, (float) range);
        }
        ShowBarkPayload show = payload(line, name, own, (float) range, BarksProtocol.CURRENT, line.textFor(BarksProtocol.CURRENT),
                ReaderValues.EMPTY);
        // A reader on Barks 0.9 or older gets a part as a line of its own, and a scene's line with no cue, so their bubble is
        // another payload.
        ShowBarkPayload older = line.inParts() || line.scene != null
                ? payload(line, name, own, (float) range, BarksProtocol.FOURTH, line.textFor(BarksProtocol.FOURTH), ReaderValues.EMPTY)
                : show;
        Component chat = null;
        Set<UUID> viewers = new HashSet<>();
        List<ServerPlayer> bubbleViewers = new ArrayList<>();
        List<ServerPlayer> chatViewers = new ArrayList<>();
        for (Deliveries.Delivery delivery : deliveries) {
            ServerPlayer player = byId.get(delivery.player());
            if (delivery.kind() == Deliveries.Kind.BUBBLE) {
                transport.send(player, protocols.get(delivery.player()) >= BarksProtocol.FIFTH ? show : older);
                viewers.add(delivery.player());
                bubbleViewers.add(player);
            } else if (line.isFirst()) {
                // A line in parts reaches chat once, whole, as its first part starts.
                if (chat == null) {
                    chat = ChatFallback.line(name, bark.text());
                }
                transport.sendChat(player, chat);
                chatViewers.add(player);
            }
        }
        line.viewers = viewers;
        return new Start(line, bubbleViewers, chatViewers);
    }

    /**
     * Sends a line with value tags, each reader with their own values, worked out now that the line starts, for the players
     * it reaches and no one else: the audience and the range were already applied. No reader is ever sent another's values.
     * A reader on protocol 3 or later gets the line as said, with their values, and fills them into their own translation, a
     * reader on protocol 7 or older getting each markup value as a text value of its words; an older reader, whose Barks
     * doesn't know the value tags, gets them written into the server's translation, with no values ({@link FilledText}); a
     * chat line has them written in too, a markup value as its tags look in chat.
     *
     * <p>The line was timed as it was queued with each value as one letter, {@code ?}. Once every reader's values are known,
     * it is timed again for the bubble whose text types longest, as that reader's client will read what it is sent, and every
     * bubble gets that timing: no reader's bubble ends before their text has typed out and held, however long their values. A
     * chat line doesn't type, so a line only sent to chat keeps its timing.
     *
     * <p>A mod's value source runs here, in the middle of the line's start. If it says, stops or cancels a line itself, that
     * call runs its own pass at once, as any call on the server thread does, and may end this line before it is shown: then
     * nothing is sent, and the line, like one ended while queued, fires no Started event.
     *
     * @return the line, with the players sent each form; null if it ended while its values were worked out
     */
    private @Nullable Start sendWithValues(Line line, List<Deliveries.Delivery> deliveries, Map<UUID, ServerPlayer> byId,
            Map<UUID, Integer> protocols, Component name, boolean own, float range) {
        Speaker record = line.speaker;
        Bark bark = line.bark;
        // Every reader's values first, so that the line is timed for all of them before any is sent it.
        List<Reading> readings = new ArrayList<>(deliveries.size());
        for (Deliveries.Delivery delivery : deliveries) {
            if (delivery.kind() == Deliveries.Kind.CHAT && !line.isFirst()) {
                continue; // a line in parts reached chat with its first part
            }
            ServerPlayer player = byId.get(delivery.player());
            int protocol = protocols.get(delivery.player());
            ReaderValues values = ValueLookup.lookUp(line.valueRefs, record.speaker, player);
            if (!line.isStarting()) {
                return null; // a value source ended it (see above): the other readers' sources aren't asked
            }
            if (delivery.kind() == Deliveries.Kind.CHAT) {
                readings.add(new Reading(player, delivery.kind(), protocol, bark.text(), values));
            } else if (protocol < BarksProtocol.THIRD) {
                readings.add(new Reading(player, delivery.kind(), protocol, FilledText.fill(line.textFor(protocol), values),
                        ReaderValues.EMPTY));
            } else {
                readings.add(new Reading(player, delivery.kind(), protocol, line.textFor(protocol),
                        FilledText.forProtocol(values, protocol)));
            }
        }
        retime(line, readings);
        Set<UUID> viewers = new HashSet<>();
        List<ServerPlayer> bubbleViewers = new ArrayList<>();
        List<ServerPlayer> chatViewers = new ArrayList<>();
        for (Reading reading : readings) {
            if (reading.kind() == Deliveries.Kind.BUBBLE) {
                transport.send(reading.player(), payload(line, name, own, range, reading.protocol(), reading.text(), reading.values()));
                viewers.add(reading.player().getUUID());
                bubbleViewers.add(reading.player());
            } else {
                transport.sendChat(reading.player(), ChatFallback.line(name, reading.text(), reading.values()));
                chatViewers.add(reading.player());
            }
        }
        line.viewers = viewers;
        return new Start(line, bubbleViewers, chatViewers);
    }

    /**
     * Times a line with values again, as it starts, for the bubble whose text types longest: each bubble's text is parsed as
     * its reader's client will parse it, a current one with the reader's values and an older one as written in. A part of a
     * line in parts is timed by the part's text, in the server's translation, whatever text its reader is sent. The typing is
     * the longest, the hold the line's own if it has one (its duration, or an aside's), else that of the most letters, and the
     * speaker's queue gives the line its new turn. With no bubbles, the line keeps the timing it was queued with.
     */
    private static void retime(Line line, List<Reading> readings) {
        MarkupContext<Object> context = ServerMarkup.context();
        int typing = -1;
        int letters = 0;
        for (Reading reading : readings) {
            if (reading.kind() != Deliveries.Kind.BUBBLE) {
                continue;
            }
            // A reader on protocol 3 or later fills their values into the line, or the part, as the server has it.
            Component text = reading.protocol() < BarksProtocol.THIRD ? reading.text() : line.partText;
            ParsedLine<Object> filled = BarkMarkup.parse(List.of(new StyledRun<>(text.getString(), null)),
                    context.withValues(FilledValues.of(reading.values(), PLAIN_RUNS)));
            typing = Math.max(typing, BarkTiming.typingTicks(filled, line.cps, line.emphasisFactor));
            letters = Math.max(letters, filled.visibleCharacters());
        }
        if (typing < 0) {
            return;
        }
        int mostLetters = letters;
        line.typingTicks = typing;
        line.holdTicks = line.fixedHoldTicks.orElseGet(() -> BarkTiming.holdTicks(mostLetters));
        int turn = BarkTiming.turnTicks(line.thinkingTicks, line.openingTicks, line.typingTicks, line.holdTicks);
        // A scene's line is in no queue: its scene reads the new timing as the line starts.
        line.speaker.queue.retime(line, turn);
    }

    /**
     * Whether the name a line is shown under is the speaker's own, so its bubble gets a name tab. A name the line gives is,
     * unless it is blank, empty or only spaces, which turns the tab off. Without one, the line is shown under the speaker's
     * name, which is its own for a player or an entity with a custom name (see {@link SpeakerPlaces#ownName}).
     */
    private static boolean ownName(Bark bark, BarkSpeaker speaker) {
        return bark.speakerName().map(name -> !name.getString().isBlank()).orElseGet(() -> SpeakerPlaces.ownName(speaker));
    }

    /**
     * A line's bubble, with the text and values one reader is sent and the line's timing. An entity's names the entity, and is
     * as in 0.8.0; any other speaker's names no entity and carries the speaker's place. A part of a line in parts says which
     * part it is to a reader on protocol 5 or later (see {@link Line#partFor}), and a scene's line gives such a reader its cue.
     * Every reader is told whether the name is the speaker's own (see {@link #ownName(Bark, BarkSpeaker)}), and the skin the line
     * asks for.
     */
    private static ShowBarkPayload payload(Line line, Component name, boolean own, float range, int protocol, Component text,
            ReaderValues values) {
        return payload(line, name, own, range, protocol, text, values, line.thinkingTicks, line.typingTicks);
    }

    /**
     * A line's bubble, as {@link #payload(Line, Component, boolean, float, int, Component, ReaderValues)} makes it, with this
     * thinking and typing.
     */
    private static ShowBarkPayload payload(Line line, Component name, boolean own, float range, int protocol, Component text,
            ReaderValues values, int thinking, int typing) {
        Bark bark = line.bark;
        return new ShowBarkPayload(line.speaker.entityId, line.lineId, text, bark.shape(), bark.emotion(), bark.voice(), thinking, typing,
                line.holdTicks, range, bark.tint(), bark.alsoInChat(), name, values, line.speaker.place, line.partFor(protocol),
                line.cueFor(protocol), own, bark.skin());
    }

    /**
     * Shows a line that has started to a reader on protocol 6 who comes as the replies it asks wait: whole at once, with no
     * thinking or typing, with the reader's own values, as their protocol can read them, and from then on they are among its
     * viewers, sent its end as the others are. A value source that ends the line's scene meanwhile leaves the reader unsent.
     */
    void showLate(Line line, ServerPlayer reader) {
        int protocol = transport.protocol(reader);
        ReaderValues values = line.valueRefs.isEmpty() ? ReaderValues.EMPTY
                : FilledText.forProtocol(ValueLookup.lookUp(line.valueRefs, line.speaker.speaker, reader), protocol);
        if (line.scene != null && line.scene.isEnded()) {
            return;
        }
        Component name = line.bark.speakerName().orElseGet(() -> SpeakerPlaces.name(line.speaker.speaker));
        boolean own = ownName(line.bark, line.speaker.speaker);
        transport.send(reader, payload(line, name, own, (float) line.range, protocol, line.textFor(protocol), values, 0, 0));
        Set<UUID> viewers = new HashSet<>(line.viewers);
        viewers.add(reader.getUUID());
        line.viewers = viewers;
    }

    /**
     * Shows a line that has started to a reader who gets chat, as the replies it asks wait: the whole line as a chat line, with
     * the reader's own values. A value source that ends the line's scene meanwhile leaves the reader unsent.
     */
    void showLateInChat(Line line, ServerPlayer reader) {
        ReaderValues values = line.valueRefs.isEmpty() ? ReaderValues.EMPTY : ValueLookup.lookUp(line.valueRefs, line.speaker.speaker, reader);
        if (line.scene != null && line.scene.isEnded()) {
            return;
        }
        Component name = line.bark.speakerName().orElseGet(() -> SpeakerPlaces.name(line.speaker.speaker));
        transport.sendChat(reader, ChatFallback.line(name, line.bark.text(), values));
    }

    /**
     * Settles one pass over a speaker's queue, once its state is settled: first an end payload to the players shown each line
     * that started and ended early, then the Started event of the line that started, if one did, then the ended lines'
     * callbacks. FINISHED lines send nothing, as clients time those themselves. Of a line in parts, only the first part fires
     * the event, and a part that finishes completes the handle only if it is the last.
     *
     * <p>The event comes before the callbacks, as nothing must happen to a line before its event: a callback of the line an
     * interrupt replaced could otherwise end the interrupting line, or start another, before the interrupting line's event
     * fired. Listeners and callbacks may both say, stop or cancel lines: each such call runs a pass of its own.
     */
    void finish(List<Ended<Line>> ended, @Nullable Start started) {
        for (Ended<Line> e : ended) {
            if (e.outcome() != BarkOutcome.FINISHED) {
                sendEnd(e.line(), e.outcome());
            }
        }
        if (started != null) {
            started(started);
        }
        for (Ended<Line> e : ended) {
            if (e.outcome() != BarkOutcome.FINISHED || e.line().isLast()) {
                e.line().handle.complete(e.outcome());
            }
        }
    }

    /**
     * Fires the Started event of a line that has just started, if it is its bark's first part, with its scene's handle for a
     * scene's line.
     */
    void started(Start started) {
        Line line = started.line();
        if (line.isFirst()) {
            StartedListeners.fire(line.speaker.speaker, line.bark, line.handle, started.bubbleViewers(), started.chatViewers(),
                    line.scene == null ? null : line.scene.handle());
        }
    }

    /** Sends the players shown a line its end, with how it ended. */
    void sendEnd(Line line, BarkOutcome outcome) {
        sendEnd(line, outcome, 0);
    }

    /**
     * Sends the players shown a line its end, with how it ended, and to a reader on protocol 5 or later, how a scene's line was
     * cut short.
     *
     * @param how one of {@link EndBarkPayload}'s {@code HOW_} constants, or 0 for an end that says nothing more
     */
    void sendEnd(Line line, BarkOutcome outcome, int how) {
        if (line.viewers.isEmpty()) {
            return; // it never started, or nobody was shown it
        }
        PlayerList players = line.speaker.server.getPlayerList();
        EndBarkPayload end = new EndBarkPayload(line.speaker.entityId, line.lineId, outcome, line.speaker.place, 0);
        // An older reader's end says nothing of how, so its bytes are as in 0.9.0.
        EndBarkPayload told = how == 0 ? end
                : new EndBarkPayload(line.speaker.entityId, line.lineId, outcome, line.speaker.place, how);
        for (UUID id : line.viewers) {
            ServerPlayer player = players.getPlayer(id);
            if (player == null) {
                continue;
            }
            int protocol = transport.protocol(player);
            if (protocol >= BarksProtocol.FIRST) {
                transport.send(player, protocol >= BarksProtocol.FIFTH ? told : end);
            }
        }
    }

    /**
     * Sends a scene's line's viewers on protocol 5 or later that it pauses, as its scene is interrupted. An older reader is
     * sent nothing: for them the line keeps going.
     *
     * @param ticks how long it pauses for
     */
    void sendPause(Line line, int ticks) {
        sendToFifth(line, new PauseBarkPayload(line.speaker.entityId, line.lineId, ticks, line.speaker.place));
    }

    /**
     * Sends the end of a scene's line still paused as its scene ends, telling its viewers on protocol 5 or later that it stays
     * still rather than resume. An older reader, who was never sent the pause, is sent nothing: the line plays out for them as
     * it was sent.
     *
     * @param outcome how the scene ended
     */
    void sendStill(Line line, BarkOutcome outcome) {
        sendToFifth(line, new EndBarkPayload(line.speaker.entityId, line.lineId, outcome, line.speaker.place, EndBarkPayload.HOW_STILL));
    }

    /** Sends a payload to the players shown a line whose Barks is on protocol 5 or later. */
    private void sendToFifth(Line line, CustomPacketPayload payload) {
        PlayerList players = line.speaker.server.getPlayerList();
        for (UUID id : line.viewers) {
            ServerPlayer player = players.getPlayer(id);
            if (player != null && transport.protocol(player) >= BarksProtocol.FIFTH) {
                transport.send(player, payload);
            }
        }
    }

    /**
     * Tells a handle of a line on this server whether to drop a callback: true while clearing or once the server has stopped.
     * The first drop is logged, once in all, not once per callback.
     */
    private boolean dropsCallbacks(MinecraftServer server) {
        if (!clearing && server.isRunning()) {
            return false;
        }
        if (warnedDroppedCallbacks.compareAndSet(false, true)) {
            LOGGER.warn("The server is shutting down: Barks drops the callbacks of lines that end now, and cancels lines said from now on");
        }
        return true;
    }

    /** Looks an emotion up. An unknown emotion is timed as neutral, with one warning per id. */
    private BarkEmotion emotionOf(Identifier emotion) {
        Optional<BarkEmotion> found = BarkEmotions.get(emotion);
        if (found.isPresent()) {
            return found.get();
        }
        if (unknownEmotions.add(emotion)) {
            LOGGER.warn("Unknown bark emotion {}: its lines are timed as neutral", emotion);
        }
        return BarkEmotions.NEUTRAL;
    }

    /** Names the speaker and the line, for a handle's log and the engine's: the speaker by its own description. */
    static String describe(BarkSpeaker speaker, Bark bark) {
        return speaker + ", line \"" + bark.text().getString() + "\"";
    }

    /** Names a scene by its speakers, for its handle's log and the engine's. */
    private static String describe(BarkScene scene) {
        return "scene of " + Scenes.speakers(scene.steps()).stream().map(BarkSpeaker::toString).collect(Collectors.joining(", "));
    }

    /** Runs a task on the server thread: now, if this is it, else as the server's next task. */
    static void onServerThread(MinecraftServer server, Runnable task) {
        if (server.isSameThread()) {
            task.run();
        } else {
            server.execute(task);
        }
    }

    /** One speaker that is speaking, or held by a scene, in the level it spoke in, on the server it plays on. */
    static final class Speaker {
        final BarkSpeaker speaker;
        /** The very entity said to, for an entity speaker: another one with its UUID (a respawned player) is another speaker. */
        final @Nullable Entity entity;
        /** The level the speaker spoke in, or null for a screen spot. */
        final @Nullable ServerLevel level;
        final MinecraftServer server;
        /** The entity id its payloads carry, {@link SpeakerPlaces#NO_ENTITY} for a speaker that isn't one. */
        final int entityId;
        /** The place its payloads carry, empty for an entity. */
        final Optional<SpeakerPlace> place;
        final SpeakerQueue<Line> queue = new SpeakerQueue<>();

        Speaker(BarkSpeaker speaker, @Nullable ServerLevel level, MinecraftServer server) {
            this.speaker = speaker;
            this.entity = speaker.entity().orElse(null);
            this.level = level;
            this.server = server;
            this.entityId = SpeakerPlaces.entityId(speaker);
            this.place = SpeakerPlaces.place(speaker);
        }

        /** An entity removed, dead, unloaded or moved to another level; a chunk unloaded; a screen spot's player gone. */
        boolean isGone() {
            return SpeakerPlaces.isGone(speaker, level, server);
        }

        /** Whether a line's block, for a block speaker, is still the one it was said to. */
        boolean keeps(Line line) {
            return SpeakerPlaces.keeps(speaker, line.block);
        }
    }

    /** A line that has just started, and the players sent each form of it: what its Started event reports. */
    record Start(Line line, List<ServerPlayer> bubbleViewers, List<ServerPlayer> chatViewers) {}

    /**
     * What one reader of a line with values is sent: the text and values of their bubble, or those their chat line is made
     * from. An older reader's bubble has the values written into its text, and none of its own.
     */
    private record Reading(ServerPlayer player, Deliveries.Kind kind, int protocol, Component text, ReaderValues values) {}

    /**
     * One said line, or one part of a line cut by {@code <next>}, or a scene's line or part. Each say() makes its own, one per
     * part, as the queue matches lines by identity. It keeps what it was timed with as it was queued, so a line with values
     * can be timed again the same way as it starts, once its readers' values are known.
     */
    static final class Line {
        final Speaker speaker;
        final Bark bark;
        final Handle handle;
        /** The scene the line is a turn of, which times it, or null for a line in its speaker's queue. */
        final @Nullable SceneRun scene;
        /**
         * The server's translation of this part, with its styles, which a reader on protocol 4 or older is sent; the bark's
         * own text for a line not in parts.
         */
        final Component partText;
        /** Which part of the bark's line this is, from 0; 0 for a line not in parts. */
        final int part;
        /** How many parts the server's translation of the bark's line has; 1 for a line not in parts. */
        final int partCount;
        /** The bark's lines, one per part that plays, in order, this one among them; just this one for a line not in parts. */
        List<Line> parts = List.of(this);
        /** What the line's value tags name, in the line's order, from the server's translation; empty for most lines. */
        final Set<ValueRef> valueRefs;
        /** For a block speaker, the block there as the line was said, which the line is tied to; null for other kinds. */
        final @Nullable Block block;
        /** The typing speed, in characters per second, with the emotion's multiplier. */
        final double cps;
        /** How much slower the emotion types emphasised letters. */
        final float emphasisFactor;
        /** The ticks the bubble thinks for before it opens: the bark's, for its first part only. */
        final int thinkingTicks;
        /** The ticks the emotion's arrival opens the bubble for before typing starts. */
        final int openingTicks;
        /** Set as the line is queued, and again as it starts if it has values. */
        int typingTicks;
        /** Set as the line is queued, and again as it starts if it has values. */
        int holdTicks;
        /** The hold the line keeps, whatever its length: its bark's duration, or an aside's hold; empty to hold by its letters. */
        final OptionalInt fixedHoldTicks;
        /**
         * The ticks into its typing of its first {@code <cut>}, in the server's translation, where a cut in or shout over lands;
         * empty for a line without one.
         */
        final OptionalInt cutTicks;
        /** For a scene's line, the flags of its cue, which its scene sets as the line starts; 0 for any other line. */
        int cueFlags;
        int lineId = -1;
        /** How far the line reaches, worked out as it starts: its bark's range, or its shape's. */
        double range;
        /** The players shown the bubble, once the line has started. */
        Set<UUID> viewers = Set.of();

        Line(Speaker speaker, Bark bark, Handle handle, @Nullable SceneRun scene, Component partText, int part, int partCount,
                Set<ValueRef> valueRefs, @Nullable Block block, double cps, float emphasisFactor, int thinkingTicks, int openingTicks,
                int typingTicks, OptionalInt fixedHoldTicks, int holdTicks, OptionalInt cutTicks) {
            this.speaker = speaker;
            this.bark = bark;
            this.handle = handle;
            this.scene = scene;
            this.partText = partText;
            this.part = part;
            this.partCount = partCount;
            this.valueRefs = valueRefs;
            this.block = block;
            this.cps = cps;
            this.emphasisFactor = emphasisFactor;
            this.thinkingTicks = thinkingTicks;
            this.openingTicks = openingTicks;
            this.typingTicks = typingTicks;
            this.fixedHoldTicks = fixedHoldTicks;
            this.holdTicks = holdTicks;
            this.cutTicks = cutTicks;
        }

        /**
         * Whether the line, as it starts, is still to be shown: its speaker's current line, or for a scene's line, one its
         * scene still plays.
         */
        boolean isStarting() {
            return scene != null ? scene.isLive(this) : speaker.queue.current().orElse(null) == this;
        }

        /** Whether the bark's line is cut by {@code <next>} into parts, of which this is one. */
        boolean inParts() {
            return partCount > 1;
        }

        /** Whether this is the bark's first part that plays, or its only line: the one that interrupts and fires Started. */
        boolean isFirst() {
            return parts.getFirst() == this;
        }

        /** Whether this is the bark's last part that plays, or its only line: the one whose finish finishes the handle. */
        boolean isLast() {
            return parts.getLast() == this;
        }

        /**
         * The text a bubble reader on this protocol is sent: the bark's own on protocol 5 or later, whose client cuts its own
         * translation; the part's in the server's translation on an older one. For a line not in parts, the bark's own.
         */
        Component textFor(int protocol) {
            return protocol >= BarksProtocol.FIFTH ? bark.text() : partText;
        }

        /** Which part a bubble reader on this protocol is told this is: none for a line not in parts or an older reader. */
        Optional<LinePart> partFor(int protocol) {
            return inParts() && protocol >= BarksProtocol.FIFTH ? Optional.of(new LinePart(part, partCount)) : Optional.empty();
        }

        /** The cue a bubble reader on this protocol is sent: none for a line that isn't in a scene or an older reader. */
        Optional<SceneCue> cueFor(int protocol) {
            return scene != null && protocol >= BarksProtocol.FIFTH ? Optional.of(new SceneCue(scene.id, cueFlags)) : Optional.empty();
        }
    }
}
