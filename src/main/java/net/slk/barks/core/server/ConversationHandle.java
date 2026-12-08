package net.slk.barks.core.server;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkSpeaker;
import org.jspecify.annotations.Nullable;

/**
 * The engine's handle for one conversation. A conversation plays as a scene, so this is the scene's handle seen as a
 * conversation's: its picks, its finish, its interruptions, its cancel and its outcome are the scene's, and only the moment it
 * is in, its player, its id, its speakers and its roles are its own. Those last four, and whether it is per player, are fixed
 * as it is made, so they answer the same from any thread, before, during and after the conversation, and for one that never
 * played.
 */
final class ConversationHandle implements BarkConversationHandle {
    private final SceneHandle scene;
    /** The conversation's flow, which knows the moment it is in; null for a conversation that never played. */
    private final @Nullable ConversationFlow flow;
    private final UUID player;
    private final Optional<Identifier> id;
    /** The speakers the conversation claims, but its player, in the order claimed. */
    private final SequencedSet<BarkSpeaker> speakers;
    /** A file's roles' speakers by name, but the role {@code player}, in the order filled; none for one built in Java. */
    private final SequencedMap<String, BarkSpeaker> roles;

    /**
     * @param scene    the handle of the scene the conversation plays as
     * @param flow     the conversation's flow, or null for a conversation that never played
     * @param player   the conversation's player
     * @param id       the conversation's id, or empty for one built without one
     * @param speakers the speakers it claims, in the order claimed, with its player left out
     * @param roles    a file's roles' speakers by name, in the order filled, with the role {@code player} left out; empty for one
     *                 built in Java
     */
    ConversationHandle(SceneHandle scene, @Nullable ConversationFlow flow, UUID player, Optional<Identifier> id,
            SequencedSet<BarkSpeaker> speakers, SequencedMap<String, BarkSpeaker> roles) {
        this.scene = scene;
        this.flow = flow;
        this.player = player;
        this.id = id;
        this.speakers = Collections.unmodifiableSequencedSet(new LinkedHashSet<>(speakers));
        this.roles = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(roles));
    }

    /**
     * Returns a handle, with no server, for a conversation that never played and has already ended with the given outcome. It
     * answers with the conversation's player, id, speakers and roles, and whether it is per player, as one that played does.
     */
    static ConversationHandle completed(String description, UUID player, Optional<Identifier> id, SequencedSet<BarkSpeaker> speakers,
            SequencedMap<String, BarkSpeaker> roles, boolean perPlayer, BarkOutcome outcome) {
        return new ConversationHandle(SceneHandle.completed(description, perPlayer, outcome), null, player, id, speakers, roles);
    }

    @Override
    public BarkConversationHandle onPick(Consumer<BarkPick> callback) {
        scene.onPick(callback);
        return this;
    }

    @Override
    public BarkConversationHandle onFinish(Consumer<BarkOutcome> callback) {
        scene.onFinish(callback);
        return this;
    }

    @Override
    public void interrupt() {
        scene.interrupt();
    }

    @Override
    public void interrupt(BarkInterruption setting) {
        scene.interrupt(setting);
    }

    @Override
    public void cancel() {
        scene.cancel();
    }

    @Override
    public Optional<String> moment() {
        if (flow == null) {
            return Optional.empty();
        }
        Optional<String> at = flow.moment();
        return isDone() ? Optional.empty() : at;
    }

    @Override
    public UUID player() {
        return player;
    }

    @Override
    public Optional<Identifier> id() {
        return id;
    }

    @Override
    public SequencedSet<BarkSpeaker> speakers() {
        return speakers;
    }

    @Override
    public SequencedMap<String, BarkSpeaker> roles() {
        return roles;
    }

    @Override
    public boolean isDone() {
        return scene.isDone();
    }

    @Override
    public Optional<BarkOutcome> outcome() {
        return scene.outcome();
    }

    @Override
    public boolean perPlayer() {
        return scene.perPlayer();
    }

    /** Names the conversation, for the error log of a failing listener: its player and speakers, then its id, if it has one. */
    String describe() {
        return scene.description() + id.map(name -> " (" + name + ")").orElse("");
    }
}
