package net.slk.barks.core.memory;

import java.util.function.UnaryOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.slk.barks.api.BarkSpeaker;
import org.jspecify.annotations.Nullable;

/**
 * One memory of a player: an NPC's memory of them, or, with no NPC, their shared memory. Only an entity that isn't a player
 * has a memory of its own, so a block, a point, a screen spot or a player speaking uses the shared one. It reads and writes
 * the {@link MemoryStore} the loader glue gives, on the server thread.
 *
 * @param npc the NPC whose memory it is, or null for the player's shared memory
 * @param player the player it is about
 */
public record MemoryScope(@Nullable Entity npc, ServerPlayer player) {
    private static volatile @Nullable MemoryStore store;

    /**
     * The player's shared memory.
     *
     * @param player the player
     * @return the scope
     */
    public static MemoryScope shared(ServerPlayer player) {
        return new MemoryScope(null, player);
    }

    /**
     * A speaker's memory of the player: its own, if it is an entity that isn't a player, else the player's shared memory.
     *
     * @param speaker the speaker, or null for none
     * @param player the player
     * @return the scope
     */
    public static MemoryScope of(@Nullable BarkSpeaker speaker, ServerPlayer player) {
        Entity npc = speaker == null ? null : speaker.entity().filter(entity -> !(entity instanceof Player)).orElse(null);
        return new MemoryScope(npc, player);
    }

    /**
     * Reads the memory.
     *
     * @return the memory, or {@link Memory#EMPTY} if there is none
     * @throws IllegalStateException if no store has been given yet
     */
    public Memory read() {
        return npc == null ? store().shared(player) : store().npc(npc, player.getUUID());
    }

    /**
     * Changes the memory. Nothing is written when the change gives the same memory back.
     *
     * @param change gives the new memory from the one kept now
     * @throws IllegalStateException if no store has been given yet
     */
    public void update(UnaryOperator<Memory> change) {
        Memory now = read();
        Memory next = change.apply(now);
        if (next == now) {
            return;
        }
        if (npc == null) {
            store().setShared(player, next);
        } else {
            store().setNpc(npc, player.getUUID(), next);
        }
    }

    /**
     * Sets where memories are kept. The loader glue calls it once, as Barks initializes.
     *
     * @param memories the store
     */
    public static void store(MemoryStore memories) {
        store = memories;
    }

    /**
     * Gives where memories are kept.
     *
     * @return the store
     * @throws IllegalStateException if none has been given yet
     */
    public static MemoryStore store() {
        MemoryStore memories = store;
        if (memories == null) {
            throw new IllegalStateException("Barks is not loaded yet: memory is kept once it has initialized");
        }
        return memories;
    }
}
