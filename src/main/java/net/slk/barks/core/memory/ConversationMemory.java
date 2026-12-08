package net.slk.barks.core.memory;

import java.util.Collection;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkSpeaker;

/**
 * What a conversation records as it plays. As it starts, each of its speakers that is an entity but not a player has met its
 * player. If it has an id, each accepted pick goes to the picker's shared memory and to each such speaker's memory of the
 * picker, and so does reaching an end, as {@link BarkOutcome#FINISHED}, for its player. A file scene's picks are recorded the
 * same way, under its id and the waiting step's name (see {@link #recordPick}). It runs on the server thread.
 */
public final class ConversationMemory {
    private ConversationMemory() {}

    /**
     * Records the meeting of a conversation that is about to play, and watches it for picks and its finish if it has an id.
     * The engine calls it as it plays the conversation, on the server thread, before any of its moments begins. A conversation
     * cancelled before it plays records nothing.
     *
     * @param handle the conversation's handle
     * @param conversation the conversation
     * @param player its player
     * @param speakers its speakers
     */
    public static void watch(BarkConversationHandle handle, BarkConversation conversation, ServerPlayer player, Set<BarkSpeaker> speakers) {
        if (handle.isDone()) {
            return;
        }
        for (BarkSpeaker speaker : speakers) {
            MemoryScope scope = MemoryScope.of(speaker, player);
            if (scope.npc() != null) {
                scope.update(Memory::withMet);
            }
        }
        conversation.id().ifPresent(id -> {
            handle.onPick(pick -> recordPick(id, pick, speakers));
            handle.onFinish(outcome -> {
                if (outcome == BarkOutcome.FINISHED) {
                    record(player, speakers, memory -> memory.withFinished(id));
                }
            });
        });
    }

    /**
     * Records an accepted pick in the picker's shared memory and in each speaker's memory of the picker, for a speaker that is
     * an entity but not a player.
     *
     * @param id the conversation's or scene's id
     * @param pick the pick: its step is the moment's or the waiting step's name
     * @param speakers the conversation's or scene's speakers
     */
    public static void recordPick(Identifier id, BarkPick pick, Collection<BarkSpeaker> speakers) {
        record(pick.player(), speakers, memory -> memory.withPick(id, pick.step(), pick.reply().id()));
    }

    private static void record(ServerPlayer player, Collection<BarkSpeaker> speakers, UnaryOperator<Memory> change) {
        MemoryScope.shared(player).update(change);
        for (BarkSpeaker speaker : speakers) {
            MemoryScope scope = MemoryScope.of(speaker, player);
            if (scope.npc() != null) {
                scope.update(change);
            }
        }
    }
}
