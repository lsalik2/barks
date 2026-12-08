package net.slk.barks.fabric;

import com.mojang.serialization.Codec;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.memory.Memory;
import net.slk.barks.core.memory.MemoryStore;

/**
 * Keeps memories in Fabric's data attachments, which are saved with what they are attached to: a player's shared memory in
 * the persistent player attachment {@code barks:memory}, copied to the player who respawns after death, and an NPC's memory
 * of each player in the persistent entity attachment {@code barks:npc_memory}, a map by the player's UUID, which goes when
 * the NPC dies. An empty memory takes no room: it leaves no attachment, or no entry in the NPC's map.
 *
 * <p>The NPC's map is changed in place, one player's entry at a time, so a write costs the same however many players the NPC
 * remembers. Fabric writes an entity's attachments from their values each time the entity is saved, with no mark of a change
 * to wait for (only block entities and chunks need one), so the map is saved as it is then. Barks changes it on the server
 * thread, where Minecraft saves entities too, and never hands it out: {@link #npcAll} gives a copy.
 */
final class FabricMemoryStore implements MemoryStore {
    private static final AttachmentType<Memory> SHARED = AttachmentRegistry.create(Identifier.fromNamespaceAndPath("barks", "memory"),
            builder -> builder.persistent(Memory.CODEC).copyOnDeath());
    /** Decoded into a {@link HashMap}, which {@link #setNpc} can change, as the codec's own map can't be. */
    private static final AttachmentType<HashMap<UUID, Memory>> NPC = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("barks", "npc_memory"),
            builder -> builder.persistent(Codec.unboundedMap(UUIDUtil.STRING_CODEC, Memory.CODEC).xmap(HashMap::new, all -> all)));

    @Override
    public Memory shared(ServerPlayer player) {
        return player.getAttachedOrElse(SHARED, Memory.EMPTY);
    }

    @Override
    public void setShared(ServerPlayer player, Memory memory) {
        if (memory.equals(Memory.EMPTY)) {
            player.removeAttached(SHARED);
        } else {
            player.setAttached(SHARED, memory);
        }
    }

    @Override
    public Memory npc(Entity npc, UUID player) {
        HashMap<UUID, Memory> all = npc.getAttached(NPC);
        return all == null ? Memory.EMPTY : all.getOrDefault(player, Memory.EMPTY);
    }

    @Override
    public void setNpc(Entity npc, UUID player, Memory memory) {
        HashMap<UUID, Memory> all = npc.getAttached(NPC);
        if (all == null) {
            all = new HashMap<>();
        }
        if (memory.equals(Memory.EMPTY)) {
            all.remove(player);
        } else {
            all.put(player, memory);
        }
        if (all.isEmpty()) {
            npc.removeAttached(NPC);
        } else {
            // Attaches a new map, and keeps one changed in place attached: Fabric saves it as it is when the NPC is saved.
            npc.setAttached(NPC, all);
        }
    }

    @Override
    public Map<UUID, Memory> npcAll(Entity npc) {
        HashMap<UUID, Memory> all = npc.getAttached(NPC);
        return all == null ? Map.of() : Map.copyOf(all);
    }

    @Override
    public void clearNpc(Entity npc, UUID player) {
        setNpc(npc, player, Memory.EMPTY);
    }
}
