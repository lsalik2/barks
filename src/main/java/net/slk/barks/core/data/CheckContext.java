package net.slk.barks.core.data;

import java.util.Map;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.memory.MemoryScope;
import org.jspecify.annotations.Nullable;

/**
 * What checks and marks are about: the player, the NPC whose memory "this NPC" means, the speakers by role, and where the
 * checks were written, for the log.
 *
 * @param player the player
 * @param npc "this NPC": the trigger's NPC; in a scene or conversation started without one, its one NPC (see
 *            {@link FileStarts}); or null
 * @param roles the speakers of the conversation or scene by role name
 * @param where the file and field the checks come from, like
 *              {@code data/mypack/barks/triggers/smith.json (pack "file/mypack"): checks}
 */
public record CheckContext(ServerPlayer player, @Nullable Entity npc, Map<String, BarkSpeaker> roles, String where) {
    public CheckContext {
        roles = Map.copyOf(roles);
    }

    /**
     * Gives whose memory a check reads or a mark changes: the player's shared memory if asked; else the memory of the speaker
     * of the role, if one is named; else that of "this NPC". With no NPC, or a player as one, it is the shared memory.
     *
     * @param shared whether the shared memory is asked for
     * @param role the role named, if any
     * @return the scope
     */
    public MemoryScope scope(boolean shared, Optional<String> role) {
        if (shared) {
            return MemoryScope.shared(player);
        }
        if (role.isPresent()) {
            return MemoryScope.of(roles.get(role.get()), player);
        }
        return npc == null || npc instanceof Player ? MemoryScope.shared(player) : new MemoryScope(npc, player);
    }
}
