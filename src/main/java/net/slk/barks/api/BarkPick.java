package net.slk.barks.api;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * A reply a player picked, as {@link BarkSceneHandle#onPick}, {@link BarkConversationHandle#onPick} and
 * {@link BarkEvents.Picked} give it: where it was offered, the reply, the player who picked it, the id of the conversation or
 * scene it was picked in, and the speaker the replies hung under. A pick is immutable. Barks makes the picks it hands out;
 * a mod may make one to test its listeners.
 */
public final class BarkPick {
    private final String step;
    private final BarkReply reply;
    private final ServerPlayer player;
    private final @Nullable Identifier source;
    private final BarkSpeaker speaker;

    private BarkPick(String step, BarkReply reply, ServerPlayer player, @Nullable Identifier source, BarkSpeaker speaker) {
        this.step = step;
        this.reply = reply;
        this.player = player;
        this.source = source;
        this.speaker = speaker;
    }

    /**
     * Makes a pick. Barks makes the picks it hands out; a mod may make one to test its listeners.
     *
     * @param step    the waiting step's name in a scene, or the moment's name in a conversation
     * @param reply   the reply that was picked
     * @param player  the player who picked it
     * @param source  the id of the conversation or scene it was picked in, or null for one that has none
     * @param speaker the speaker the replies hung under
     * @return the pick
     * @throws NullPointerException if {@code step}, {@code reply}, {@code player} or {@code speaker} is null
     */
    public static BarkPick of(String step, BarkReply reply, ServerPlayer player, @Nullable Identifier source, BarkSpeaker speaker) {
        return new BarkPick(Objects.requireNonNull(step, "step"), Objects.requireNonNull(reply, "reply"),
                Objects.requireNonNull(player, "player"), source, Objects.requireNonNull(speaker, "speaker"));
    }

    /**
     * Gives where the reply was offered.
     *
     * @return the waiting step's name in a scene, or the moment's name in a conversation
     */
    public String step() {
        return step;
    }

    /**
     * Gives the reply that was picked.
     *
     * @return the reply
     */
    public BarkReply reply() {
        return reply;
    }

    /**
     * Gives the player who picked it.
     *
     * @return the player
     */
    public ServerPlayer player() {
        return player;
    }

    /**
     * Gives the conversation or scene the reply was picked in, by its id: a conversation's {@link BarkConversation#id() id}, a
     * data file's conversation's or scene's id, however it was started. A scene built in Java has none, and nor has a
     * conversation built without an id.
     *
     * @return the id, or empty if the conversation or scene has none
     */
    public Optional<Identifier> source() {
        return Optional.ofNullable(source);
    }

    /**
     * Gives the speaker the replies hung under: the speaker of the line before them, unless they named another (see
     * {@link BarkReplies#under()}).
     *
     * @return the speaker, never null
     */
    public BarkSpeaker speaker() {
        return speaker;
    }

    /**
     * Compares this pick with another.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a pick of the same step, reply, player, source and speaker
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkPick other && step.equals(other.step) && reply.equals(other.reply)
                && player.getUUID().equals(other.player.getUUID()) && Objects.equals(source, other.source) && speaker.equals(other.speaker);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the step, the reply, the player's UUID, the source and the speaker
     */
    @Override
    public int hashCode() {
        return Objects.hash(step, reply, player.getUUID(), source, speaker);
    }

    /**
     * Describes this pick for logs.
     *
     * @return a string such as
     *         {@code BarkPick[step=ask, reply=BarkReply[...], player=Steve, source=mypack:smith, speaker=BarkSpeaker[...]]}, with
     *         {@code source=none} for a pick with no source
     */
    @Override
    public String toString() {
        return "BarkPick[step=" + step + ", reply=" + reply + ", player=" + player.getName().getString() + ", source="
                + (source == null ? "none" : source) + ", speaker=" + speaker + "]";
    }
}
