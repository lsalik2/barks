package net.slk.barks.api;

import java.util.List;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * A line that has just started showing, as {@link BarkEvents.Started} listeners get it: who says it, what it says, its handle,
 * the players it was sent to, and for a scene's line, its scene.
 *
 * <p>Only Barks builds these. It is a class rather than a record so that later versions can add to it without breaking
 * callers.
 */
public final class StartedLine {
    private final BarkSpeaker speaker;
    private final Bark bark;
    private final BarkHandle handle;
    private final List<ServerPlayer> bubbleViewers;
    private final List<ServerPlayer> chatViewers;
    private final @Nullable BarkSceneHandle scene;

    /** Not public: Barks' engine builds these through the factory {@link BarkEvents} hands it with each listener. */
    StartedLine(BarkSpeaker speaker, Bark bark, BarkHandle handle, List<ServerPlayer> bubbleViewers, List<ServerPlayer> chatViewers,
            @Nullable BarkSceneHandle scene) {
        this.speaker = speaker;
        this.bark = bark;
        this.handle = handle;
        this.bubbleViewers = List.copyOf(bubbleViewers);
        this.chatViewers = List.copyOf(chatViewers);
        this.scene = scene;
    }

    /**
     * Gives who or what says the line. A listener that cares only about mobs, say, asks {@link BarkSpeaker#entity()}, which is
     * empty for a block, a point or a screen spot.
     *
     * @return the speaker
     */
    public BarkSpeaker speaker() {
        return speaker;
    }

    /**
     * Gives the bark as it starts: after the {@link BarkEvents.BeforeSay} listeners changed it, so a rewritten text or range
     * shows here. A scene's line has the scene's audience and range, whatever a listener did to them.
     *
     * @return the bark being shown
     */
    public Bark bark() {
        return bark;
    }

    /**
     * Gives the line's handle: the very object {@link Barks#say(BarkSpeaker, Bark) say} or {@link Barks#sayAll sayAll} returned
     * for it, or for a scene's line, a handle of its own. Use it to learn how the line ends, or to cancel it. A scene's line
     * ends with its turn, or with the scene's outcome if the scene ends first; cancelling it ends that line, and the scene
     * carries on.
     *
     * @return the line's handle
     */
    public BarkHandle handle() {
        return handle;
    }

    /**
     * Gives the scene the line is a turn of. A conversation's line is a turn of the scene the conversation plays as, whose
     * handle acts on the conversation (see {@link BarkSceneHandle}).
     *
     * @return the scene's handle, the very object {@link Barks#play(BarkScene) play} returned, or for a conversation's line,
     *         that scene's; empty for a line that isn't in a scene or a conversation
     */
    public Optional<BarkSceneHandle> scene() {
        return Optional.ofNullable(scene);
    }

    /**
     * Gives the players who were sent the line as a bubble: those in range, and in the audience if it has one, whose Barks
     * can show the line and, for an entity, whose client has the speaker loaded. A screen spot's line reaches only its player,
     * whatever the range. A line with {@link Bark#alsoInChat()} reaches these players' chat through their own client, so they
     * are here, not in {@link #chatViewers()}.
     *
     * @return the players sent the bubble, in the order they were sent it; immutable, and empty if there were none
     */
    public List<ServerPlayer> bubbleViewers() {
        return bubbleViewers;
    }

    /**
     * Gives the players who were sent the line in chat instead of as a bubble: those in range, and in the audience if it has
     * one, who have no Barks or a Barks that can't show the line, as one that doesn't know a feature the line uses, or who
     * don't have an entity speaker loaded.
     *
     * @return the players sent the chat line, in the order they were sent it; immutable, and empty if there were none
     */
    public List<ServerPlayer> chatViewers() {
        return chatViewers;
    }
}
