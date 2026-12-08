package net.slk.barks.core.data;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.server.Scenes;
import org.jspecify.annotations.Nullable;

/**
 * Fills a scene's or conversation's roles as it starts, in the order its file writes them. A role named in the call is
 * played by the speaker given. Any other is:
 * <ul>
 * <li>a match: the nearest entity in the level within the search distance of where it starts (its player, or its place),
 * with the role's tag and of its type, that is alive, isn't the player, isn't busy, and plays no other role;</li>
 * <li>a block or a point, in the level;</li>
 * <li>a spot on the player's screen.</li>
 * </ul>
 * And the role {@code player} is the player, when there is one. A speaker named in the call, a block, a point, a screen spot
 * or the player that is busy is refused, so a file's scene or conversation never waits for its speakers, as one built in
 * Java does; so are two roles with one speaker, which no scene can play. A speaker is busy, for a shared start, when a shared
 * scene or conversation holds it; and for a start for one player, a private copy, when they already have a scene or
 * conversation with it ({@link Scenes#isClaimedFor}). So a private copy starts with an NPC in other players' copies or in a
 * shared scene, and a shared start with an NPC in private copies, as the engine plays them side by side. A shared
 * conversation's match passes over an entity its player has a private copy with too, as the copy would hide the conversation
 * from them, and takes a free one farther off; a speaker named in the call isn't passed over, and the start refuses it (see
 * {@link FileStarts}). A right-click's second try, which may end its player's own conversations and private copies that
 * keep it from them (see {@link StartContext#switching()}), counts those as ended: a speaker only they hold is free for it,
 * though a match takes one that is free anyway first, so nothing of theirs ends that needn't. Runs on the server thread, as
 * it reads the world.
 */
public final class RoleFilling {
    private RoleFilling() {}

    /** What a start is, as far as which speakers are busy for it. */
    public enum Start {
        /** A shared scene, at a place or near a player. */
        SHARED_SCENE,
        /** A shared conversation, with its player. */
        SHARED_CONVERSATION,
        /** A private copy, of a scene or a conversation, for its player. */
        PRIVATE_COPY
    }

    /**
     * The roles' speakers, or why they couldn't be filled.
     *
     * @param speakers each role's speaker, by name, in the order filled, with {@code player} last when there is a player;
     *                 empty when there is a problem
     * @param problem why the roles couldn't be filled, or empty if they were
     */
    public record Filled(Map<String, BarkSpeaker> speakers, Optional<Component> problem) {
        public Filled {
            speakers = Collections.unmodifiableMap(new LinkedHashMap<>(speakers));
        }

        private static Filled refused(Component problem) {
            return new Filled(Map.of(), Optional.of(problem));
        }
    }

    /**
     * Fills the roles of a scene or conversation file.
     *
     * @param id the scene's or conversation's id, which a problem names
     * @param roles its roles, in the order the file writes them
     * @param level the level it starts in: its entities are searched, and its blocks and points are in it
     * @param around where the search is from: the player, or the place
     * @param player the player it is for, or null for a scene at a place
     * @param start what the start is: a private copy needs a player
     * @param named the speaker for each role the call names
     * @param searchDistance how far from {@code around} a match may be, in blocks
     * @param scenes the engine's scenes, which tell which speakers are busy
     * @param switching whether the start counts the player's own conversations and private copies as ended, as a right-click's
     *                  second try does (see {@link StartContext#switching()}): then a speaker only they hold isn't busy, for
     *                  a shared start one only another shared scene or conversation holds is, and for a private copy none is;
     *                  but a match takes one that is free while theirs play on first, and one only they hold only when none is
     * @return the speakers, or the first problem
     */
    public static Filled fill(Identifier id, List<RoleSpec.Named> roles, ServerLevel level, Vec3 around, @Nullable ServerPlayer player,
            Start start, Map<String, BarkSpeaker> named, double searchDistance, Scenes scenes, boolean switching) {
        UUID privatePlayer = start == Start.PRIVATE_COPY ? Objects.requireNonNull(player, "a private copy is for a player").getUUID() : null;
        Predicate<BarkSpeaker> busy = scenes.busyFor(privatePlayer, null);
        // A shared conversation's match passes over its player's private copies' speakers too, which a named speaker isn't.
        UUID talker = start == Start.SHARED_CONVERSATION && player != null ? player.getUUID() : null;
        Predicate<BarkSpeaker> passedOver = talker == null ? busy : speaker -> busy.test(speaker) || scenes.privateRunOf(speaker, talker) != null;
        // What refuses a speaker. A start that switches counts the player's own scenes and conversations as ended, so a speaker
        // only they hold isn't busy for it: those are all that make one busy for their copy.
        Predicate<BarkSpeaker> held = switching
                ? scenes.busyFor(privatePlayer, Objects.requireNonNull(player, "a start that switches is for a player").getUUID())
                : busy;
        Set<String> names = new HashSet<>();
        roles.forEach(role -> names.add(role.name()));
        for (String role : named.keySet()) {
            if (!names.contains(role)) {
                return Filled.refused(Component.translatableWithFallback("barks.start.no_role", "%s has no role %s.", id.toString(), role));
            }
        }
        Map<String, BarkSpeaker> speakers = new LinkedHashMap<>();
        // The role each speaker plays so far, by speaker.
        Map<BarkSpeaker, String> chosen = new HashMap<>();
        // A speaker named in the call plays only its own role, even one filled later, so no search takes it.
        Set<BarkSpeaker> namedSpeakers = new HashSet<>(named.values());
        for (RoleSpec.Named role : roles) {
            BarkSpeaker given = named.get(role.name());
            BarkSpeaker speaker;
            if (given == null && role.spec() instanceof RoleSpec.Match match) {
                List<Entity> matches = matches(match, level, around, player, searchDistance);
                Optional<Entity> free = nearestFree(matches, passedOver, chosen, namedSpeakers, around);
                if (free.isEmpty() && switching) {
                    // None is free while the player's own play on: one only they hold, which a switch ends, will do.
                    free = nearestFree(matches, held, chosen, namedSpeakers, around);
                }
                if (free.isEmpty()) {
                    // Matches that all play other roles count as busy too: none is free to play this one.
                    return Filled.refused(matches.isEmpty() ? noMatch(id, role.name(), match, searchDistance)
                            : Component.translatableWithFallback("barks.start.all_busy", "Every %s for %s within %s blocks is already talking.",
                                    role.name(), id.toString(), blocks(searchDistance)));
                }
                speaker = BarkSpeaker.of(free.get());
            } else {
                speaker = given != null ? given : fixed(role, level, player);
                if (speaker == null) {
                    return Filled.refused(Component.translatableWithFallback("barks.start.screen_without_player",
                            "%s is a screen spot, which needs a player.", role.name()));
                }
                if (held.test(speaker)) {
                    return Filled.refused(Component.translatableWithFallback("barks.start.speaker_busy", "%s's speaker is already talking.",
                            role.name()));
                }
            }
            String other = chosen.putIfAbsent(speaker, role.name());
            if (other != null) {
                return Filled.refused(sameSpeaker(other, role.name()));
            }
            speakers.put(role.name(), speaker);
        }
        if (player != null) {
            BarkSpeaker self = BarkSpeaker.of(player);
            if (held.test(self)) {
                return Filled.refused(Component.translatableWithFallback("barks.start.speaker_busy", "%s's speaker is already talking.",
                        RoleSpec.PLAYER));
            }
            String other = chosen.get(self);
            if (other != null) {
                return Filled.refused(sameSpeaker(other, RoleSpec.PLAYER));
            }
            speakers.put(RoleSpec.PLAYER, self);
        }
        return new Filled(speakers, Optional.empty());
    }

    /**
     * The nearest match to where the search is from that isn't taken, plays no role yet and isn't named for one, the lower
     * entity id first between two as near; or empty for none.
     */
    private static Optional<Entity> nearestFree(List<Entity> matches, Predicate<BarkSpeaker> taken, Map<BarkSpeaker, String> chosen,
            Set<BarkSpeaker> named, Vec3 around) {
        return matches.stream()
                .filter(entity -> !taken.test(BarkSpeaker.of(entity)) && !chosen.containsKey(BarkSpeaker.of(entity))
                        && !named.contains(BarkSpeaker.of(entity)))
                .min(Comparator.<Entity>comparingDouble(entity -> entity.distanceToSqr(around)).thenComparingInt(Entity::getId));
    }

    /** A block, a point or a screen spot: null for a screen spot with no player. */
    private static @Nullable BarkSpeaker fixed(RoleSpec.Named role, ServerLevel level, @Nullable ServerPlayer player) {
        return switch (role.spec()) {
            case RoleSpec.Block block -> BarkSpeaker.atBlock(level, block.pos());
            case RoleSpec.Point point -> BarkSpeaker.at(level, point.point());
            case RoleSpec.Screen screen -> player == null ? null : BarkSpeaker.onScreen(player, screen.x(), screen.y());
            case RoleSpec.Match match -> throw new IllegalArgumentException("a match is searched for, not fixed: " + match);
        };
    }

    /** Every entity in the level within the distance that has the tag and is of the type, alive and not the player. */
    private static List<Entity> matches(RoleSpec.Match match, ServerLevel level, Vec3 around, @Nullable ServerPlayer player, double distance) {
        double most = distance * distance;
        return level.getEntities((Entity) null, new AABB(around, around).inflate(distance), entity -> entity.isAlive() && entity != player
                && entity.distanceToSqr(around) <= most
                && match.tag().map(tag -> entity.entityTags().contains(tag)).orElse(true)
                && match.type().map(type -> EntityType.getKey(entity.getType()).equals(type)).orElse(true));
    }

    private static Component noMatch(Identifier id, String role, RoleSpec.Match match, double distance) {
        String within = blocks(distance);
        if (match.tag().isPresent() && match.type().isPresent()) {
            return Component.translatableWithFallback("barks.start.no_match", "No %s for %s: nothing with tag %s and type %s within %s blocks.",
                    role, id.toString(), match.tag().get(), match.type().get().toString(), within);
        }
        if (match.tag().isPresent()) {
            return Component.translatableWithFallback("barks.start.no_match.tag", "No %s for %s: nothing with tag %s within %s blocks.",
                    role, id.toString(), match.tag().get(), within);
        }
        return Component.translatableWithFallback("barks.start.no_match.type", "No %s for %s: nothing with type %s within %s blocks.",
                role, id.toString(), match.type().orElseThrow().toString(), within);
    }

    private static Component sameSpeaker(String first, String second) {
        return Component.translatableWithFallback("barks.start.same_speaker", "%s and %s are the same speaker.", first, second);
    }

    /** A distance as a problem writes it: 16, not 16.0. */
    private static String blocks(double distance) {
        return distance == Math.rint(distance) && Math.abs(distance) < 1e9 ? Long.toString((long) distance) : Double.toString(distance);
    }
}
