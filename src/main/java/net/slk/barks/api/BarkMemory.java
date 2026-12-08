package net.slk.barks.api;

import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.memory.Memory;
import net.slk.barks.core.memory.MemoryScope;

/**
 * What Barks remembers of one player, in one of two memories: the player's {@link #shared(ServerPlayer) shared memory}, kept
 * with the player, which every NPC can read, or {@link #of(Entity, ServerPlayer) one NPC's memory} of them, kept with the
 * NPC. Both are saved with the world, so they last through restarts and {@code /reload}. An NPC's memory goes when it dies;
 * the shared memory stays with the player through death.
 *
 * <p>Barks records on its own what happens in its conversations: as one starts, each of its entity speakers that isn't a
 * player has met its player ({@link #hasMet}). If it has an {@link BarkConversation.Builder#id(Identifier) id}, each reply
 * picked in it goes to the picker's shared memory and to each such speaker's memory of them ({@link #picked}), and so does its
 * reaching an end ({@link #finished}), which walking away or a cancel isn't. A data file's conversation and scene have their
 * file's id. Marks are what a file, a command or a mod sets ({@link #mark}): named deeds, such as having helped the smith.
 *
 * <p>Threads: every method is called on the server thread, and throws {@link IllegalStateException} elsewhere. A
 * {@code BarkMemory} reads and writes as it is asked, so it always sees what is remembered now.
 */
public final class BarkMemory {
    private final MemoryScope scope;

    private BarkMemory(MemoryScope scope) {
        this.scope = scope;
    }

    /**
     * Gives a player's shared memory, which every NPC can read.
     *
     * @param player the player it is about
     * @return the memory
     * @throws NullPointerException if {@code player} is null
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkMemory shared(ServerPlayer player) {
        return new BarkMemory(onServerThread(MemoryScope.shared(Objects.requireNonNull(player, "player"))));
    }

    /**
     * Gives an NPC's own memory of a player. Only an entity that isn't a player has one: for a player this gives the shared
     * memory, which {@link #shared(ServerPlayer)} gives, as a data file reads the shared memory for a player speaking.
     *
     * @param npc the NPC
     * @param player the player it is about
     * @return the memory
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if called off the server thread
     */
    public static BarkMemory of(Entity npc, ServerPlayer player) {
        return new BarkMemory(onServerThread(scope(npc, player)));
    }

    /**
     * Tells whether an NPC has talked with a player: whether a conversation of theirs ever started, however it ended.
     *
     * @param npc the NPC
     * @param player the player
     * @return true if they have met; always false for an NPC that is a player
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if called off the server thread
     */
    public static boolean hasMet(Entity npc, ServerPlayer player) {
        MemoryScope scope = onServerThread(scope(npc, player));
        return scope.npc() != null && scope.read().met();
    }

    /**
     * Tells whether the player reached an end of a conversation, as {@link BarkOutcome#FINISHED}.
     *
     * @param conversation the conversation's id
     * @return true if they finished it at least once
     * @throws NullPointerException if {@code conversation} is null
     * @throws IllegalStateException if called off the server thread
     */
    public boolean finished(Identifier conversation) {
        Objects.requireNonNull(conversation, "conversation");
        return read().finished().contains(conversation);
    }

    /**
     * Tells whether the player ever picked a reply. A conversation that comes back to the moment and offers it again doesn't
     * undo it.
     *
     * @param conversation the conversation's id, or a data file scene's
     * @param moment the moment's name, or the scene's waiting step's
     * @param reply the reply's id
     * @return true if they picked it at least once
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if called off the server thread
     */
    public boolean picked(Identifier conversation, String moment, String reply) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(moment, "moment");
        Objects.requireNonNull(reply, "reply");
        return read().picked(conversation, moment, reply);
    }

    /**
     * Tells whether a mark is set in this memory.
     *
     * @param mark the mark's id, like {@code mymod:helped_smith}
     * @return true if it is set
     * @throws NullPointerException if {@code mark} is null
     * @throws IllegalStateException if called off the server thread
     */
    public boolean hasMark(Identifier mark) {
        Objects.requireNonNull(mark, "mark");
        return read().marks().contains(mark);
    }

    /**
     * Sets a mark in this memory. Setting one that is set already changes nothing.
     *
     * @param mark the mark's id, like {@code mymod:helped_smith}
     * @throws NullPointerException if {@code mark} is null
     * @throws IllegalStateException if called off the server thread
     */
    public void mark(Identifier mark) {
        Objects.requireNonNull(mark, "mark");
        onServerThread(scope).update(memory -> memory.withMark(mark));
    }

    /**
     * Clears a mark from this memory. Clearing one that isn't set changes nothing.
     *
     * @param mark the mark's id
     * @throws NullPointerException if {@code mark} is null
     * @throws IllegalStateException if called off the server thread
     */
    public void clearMark(Identifier mark) {
        Objects.requireNonNull(mark, "mark");
        onServerThread(scope).update(memory -> memory.withoutMark(mark));
    }

    private Memory read() {
        return onServerThread(scope).read();
    }

    private static MemoryScope scope(Entity npc, ServerPlayer player) {
        return MemoryScope.of(BarkSpeaker.of(Objects.requireNonNull(npc, "npc")), Objects.requireNonNull(player, "player"));
    }

    /** Memory is kept on entities, which are touched on the server thread alone. */
    private static MemoryScope onServerThread(MemoryScope scope) {
        if (!scope.player().level().getServer().isSameThread()) {
            throw new IllegalStateException("BarkMemory is used on the server thread, as memory is kept on players and entities");
        }
        return scope;
    }
}
