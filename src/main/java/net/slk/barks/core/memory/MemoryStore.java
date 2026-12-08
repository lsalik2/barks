package net.slk.barks.core.memory;

import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Where memories are kept, which the loader glue gives {@link MemoryScope#store(MemoryStore)}: a player's shared memory on
 * the player, through death, and an NPC's memory of each player on the NPC, both saved with the world. Nothing else keeps
 * memory. It is used on the server thread.
 */
public interface MemoryStore {
    /**
     * Gives a player's shared memory.
     *
     * @param player the player
     * @return the memory, or {@link Memory#EMPTY} if there is none
     */
    Memory shared(ServerPlayer player);

    /**
     * Replaces a player's shared memory.
     *
     * @param player the player
     * @param memory the new memory; {@link Memory#EMPTY} keeps nothing
     */
    void setShared(ServerPlayer player, Memory memory);

    /**
     * Gives an NPC's memory of a player.
     *
     * @param npc the NPC
     * @param player the player's UUID
     * @return the memory, or {@link Memory#EMPTY} if there is none
     */
    Memory npc(Entity npc, UUID player);

    /**
     * Replaces an NPC's memory of a player.
     *
     * @param npc the NPC
     * @param player the player's UUID
     * @param memory the new memory; {@link Memory#EMPTY} keeps nothing
     */
    void setNpc(Entity npc, UUID player, Memory memory);

    /**
     * Gives an NPC's memory of every player it remembers.
     *
     * @param npc the NPC
     * @return its memories, by the player's UUID: unmodifiable, and empty if it remembers no one
     */
    Map<UUID, Memory> npcAll(Entity npc);

    /**
     * Forgets everything an NPC remembers of a player.
     *
     * @param npc the NPC
     * @param player the player's UUID
     */
    void clearNpc(Entity npc, UUID player);
}
