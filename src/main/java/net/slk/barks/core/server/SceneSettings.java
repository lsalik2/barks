package net.slk.barks.core.server;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkScene;

/**
 * What a played scene's run keeps of its scene, or of the conversation it plays: who sees its lines, how far, what an
 * interruption does, and whether a speaker getting hurt is one.
 *
 * @param audience           the players who may see its lines, or empty for everyone in range
 * @param range              the range its lines are seen from, from each line's speaker, or empty for each line's shape's
 * @param interruption       what an interruption does, when the handle or getting hurt triggers one
 * @param interruptsWhenHurt whether an entity speaker of it getting hurt interrupts it
 */
record SceneSettings(Optional<Set<UUID>> audience, OptionalDouble range, BarkInterruption interruption, boolean interruptsWhenHurt) {
    /** A scene's settings. */
    static SceneSettings of(BarkScene scene) {
        return new SceneSettings(scene.audience(), scene.range(), scene.interruption(), scene.interruptsWhenHurt());
    }

    /** A conversation's settings, which are a scene's. */
    static SceneSettings of(BarkConversation conversation) {
        return new SceneSettings(conversation.audience(), conversation.range(), conversation.interruption(),
                conversation.interruptsWhenHurt());
    }

    /**
     * These settings for a player's private copy, whose audience is that player alone: a per-player scene or conversation
     * has no audience of its own, as its {@code build()} refuses one.
     *
     * @param player the copy's player
     */
    SceneSettings privateTo(UUID player) {
        return new SceneSettings(Optional.of(Set.of(player)), range, interruption, interruptsWhenHurt);
    }
}
