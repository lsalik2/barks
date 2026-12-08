package net.slk.barks.core.server;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.network.SpeakerPlace;
import org.jspecify.annotations.Nullable;

/**
 * What the engine asks of a speaker, whatever its kind: where it is, who could hear it, who has it loaded, whether it is gone,
 * what it is called and whether that name is its own, and how its place travels to a client. An entity answers as it did
 * before speakers had kinds; a point and a block stand in the world with no entity a client must have; a screen spot is
 * nowhere in the world and belongs to one player.
 *
 * <p>Each answer is read from the speaker, the level its line was said in, the server, and for a block line the block it was
 * said to. A kind added later answers as a screen spot does where it has nothing to say: no place in the world, no name.
 */
final class SpeakerPlaces {
    /** The entity id a payload carries for a speaker that isn't an entity, which carries a place instead. */
    static final int NO_ENTITY = -1;

    private SpeakerPlaces() {}

    /**
     * Where the speaker is, for the line's range: an entity's position, a point, or the middle of a block's top face, where
     * its bubble stands.
     *
     * @return the position, or empty for a screen spot, which no range applies to
     */
    static Optional<Vec3> position(BarkSpeaker speaker) {
        Optional<Entity> entity = speaker.entity();
        if (entity.isPresent()) {
            return Optional.of(entity.get().position());
        }
        Optional<Vec3> point = speaker.point();
        if (point.isPresent()) {
            return point;
        }
        return speaker.block().map(pos -> Vec3.atBottomCenterOf(pos).add(0, 1, 0));
    }

    /**
     * The players who could hear a line: those in the level it was said in, for a speaker in the world; a screen spot's own
     * player, found by UUID among the server's players, if they are online.
     *
     * @param level the level the line was said in, or null for a screen spot
     */
    static List<ServerPlayer> players(BarkSpeaker speaker, @Nullable ServerLevel level, MinecraftServer server) {
        Optional<BarkSpeaker.Screen> screen = speaker.screen();
        if (screen.isPresent()) {
            ServerPlayer player = server.getPlayerList().getPlayer(screen.get().player());
            return player == null ? List.of() : List.of(player);
        }
        return level == null ? List.of() : level.players();
    }

    /**
     * Who has the speaker loaded, so a bubble has something to stand on: for an entity, the transport's answer, asked once;
     * for any other kind, every player, as a bubble from a block, a point or a screen spot needs no entity on the client.
     */
    static Predicate<ServerPlayer> trackers(BarkSpeaker speaker, BarkTransport transport) {
        Optional<Entity> entity = speaker.entity();
        return entity.isPresent() ? transport.trackers(entity.get()) : player -> true;
    }

    /**
     * Whether the speaker is gone, so all its lines end as SPEAKER_GONE: an entity removed, dead or unloaded, or in another
     * level than the line was said in; a point's or a block's chunk unloaded; a screen spot's player out of the game. Dying
     * and respawning keeps a player's UUID, so a screen spot outlives its player's death. A block that is broken or replaced
     * ends only the lines said to the block that was there before (see {@link #keeps}).
     *
     * <p>Off the server thread, as {@code isSpeaking} may be asked, it reads only what is safe to read there: an entity's state
     * and whether a chunk is loaded. A screen spot's player is then taken to be online until the server thread checks.
     *
     * @param level the level the line was said in, or null for a screen spot
     */
    static boolean isGone(BarkSpeaker speaker, @Nullable ServerLevel level, MinecraftServer server) {
        Optional<Entity> entity = speaker.entity();
        if (entity.isPresent()) {
            Entity e = entity.get();
            return e.isRemoved() || !e.isAlive() || e.level() != level;
        }
        Optional<Vec3> point = speaker.point();
        if (point.isPresent()) {
            // By the chunk alone, not Level.isLoaded, which is false above and below the build limits: a point in the sky
            // stands in a loaded chunk all the same.
            return level == null || !level.hasChunkAt(BlockPos.containing(point.get()));
        }
        Optional<BlockPos> block = speaker.block();
        if (block.isPresent()) {
            return level == null || !level.isLoaded(block.get());
        }
        Optional<BarkSpeaker.Screen> screen = speaker.screen();
        if (screen.isPresent()) {
            return server.isSameThread() && server.getPlayerList().getPlayer(screen.get().player()) == null;
        }
        return false;
    }

    /**
     * The block at a block speaker's position, which a line said to it is tied to. Read as the line is said, on the server
     * thread.
     *
     * @return the block, or null for any other kind, or a block whose chunk isn't loaded, which is gone anyway
     */
    static @Nullable Block blockAt(BarkSpeaker speaker) {
        Optional<BlockPos> pos = speaker.block();
        Optional<ServerLevel> level = speaker.level();
        if (pos.isEmpty() || level.isEmpty() || !level.get().isLoaded(pos.get())) {
            return null;
        }
        return level.get().getBlockState(pos.get()).getBlock();
    }

    /**
     * Whether the block a line was said to is still there: a block broken or replaced by another ends its lines, while a
     * change of state, such as a door opening or a crop growing, doesn't. Any other kind of speaker always keeps its lines.
     *
     * <p>Off the server thread a block can't be read safely, so it is taken to be there until the server thread checks.
     *
     * @param said the block the line was said to, from {@link #blockAt}
     */
    static boolean keeps(BarkSpeaker speaker, @Nullable Block said) {
        Optional<ServerLevel> level = speaker.level();
        if (speaker.block().isEmpty() || level.isEmpty() || !level.get().getServer().isSameThread()) {
            return true;
        }
        return blockAt(speaker) == said;
    }

    /**
     * The speaker's own name, for a line that doesn't name it: an entity's display name, or a block's name. A point and a
     * screen spot have none, which travels as {@link Component#empty()}.
     */
    static Component name(BarkSpeaker speaker) {
        Optional<Entity> entity = speaker.entity();
        if (entity.isPresent()) {
            return entity.get().getDisplayName();
        }
        Block block = blockAt(speaker);
        return block == null ? Component.empty() : block.getName();
    }

    /**
     * Whether the name {@link #name} gives is the speaker's own, so its bubble gets a name tab: a player's, or an entity's
     * custom name. An unnamed mob's name is its kind's ("Villager") and a block's is its block's ("Chest"), as vanilla shows
     * no name tag over either; a point and a screen spot have none.
     */
    static boolean ownName(BarkSpeaker speaker) {
        Optional<Entity> entity = speaker.entity();
        return entity.isPresent() && (entity.get() instanceof Player || entity.get().hasCustomName());
    }

    /**
     * The entity id a speaker's payloads carry.
     *
     * @return the entity's id, or {@link #NO_ENTITY} for a speaker that isn't one
     */
    static int entityId(BarkSpeaker speaker) {
        return speaker.entity().map(Entity::getId).orElse(NO_ENTITY);
    }

    /**
     * Where a speaker that isn't an entity is, as its payloads carry it. A screen spot carries no player: only that player is
     * sent it.
     *
     * @return the place, or empty for an entity, whose payloads are as in 0.8.0
     */
    static Optional<SpeakerPlace> place(BarkSpeaker speaker) {
        if (speaker.entity().isPresent()) {
            return Optional.empty();
        }
        Optional<Vec3> point = speaker.point();
        if (point.isPresent()) {
            return Optional.of(new SpeakerPlace.Point(point.get()));
        }
        Optional<BlockPos> block = speaker.block();
        if (block.isPresent()) {
            return Optional.of(new SpeakerPlace.Block(block.get()));
        }
        return speaker.screen().map(s -> new SpeakerPlace.Screen(s.x(), s.y()));
    }
}
