package net.slk.barks.api;

/**
 * A conversation that has just ended, as {@link BarkEvents.ConversationEnded} listeners get it: its handle, and how it ended.
 * Every listener of one end gets the same object.
 *
 * <p>Only Barks builds these: a mod reads them, and doesn't make them. It is a class rather than a record so that later 1.x
 * versions can give it more getters without breaking listeners.
 */
public final class EndedConversation {
    private final BarkConversationHandle conversation;
    private final BarkOutcome outcome;

    /** Not public: Barks' engine builds these through the factory {@link BarkEvents} hands it with each listener. */
    EndedConversation(BarkConversationHandle conversation, BarkOutcome outcome) {
        this.conversation = conversation;
        this.outcome = outcome;
    }

    /**
     * Gives the conversation's handle: the very one its start gave, from {@link Barks#talk(BarkConversation,
     * net.minecraft.server.level.ServerPlayer) Barks.talk} or a start by id, and the one
     * {@link Barks#conversationOf(net.minecraft.server.level.ServerPlayer) Barks.conversationOf} gave while it played. It still
     * answers its {@link BarkConversationHandle#id() id}, its {@link BarkConversationHandle#player() player}, its
     * {@link BarkConversationHandle#speakers() speakers} and {@link BarkConversationHandle#roles() roles}, and whether it is
     * {@link BarkConversationHandle#perPlayer() per player}.
     *
     * @return the conversation's handle, the one its start gave
     */
    public BarkConversationHandle conversation() {
        return conversation;
    }

    /**
     * Gives how the conversation ended.
     *
     * @return how it ended, as the handle's {@link BarkConversationHandle#outcome() outcome} now says
     */
    public BarkOutcome outcome() {
        return outcome;
    }

    /**
     * Describes this end for logs.
     *
     * @return a string such as {@code EndedConversation[id=mypack:smith, player=<the player's UUID>, outcome=FINISHED]}, with
     *         {@code id=none} for a conversation built without an id
     */
    @Override
    public String toString() {
        return "EndedConversation[id=" + conversation.id().map(Object::toString).orElse("none") + ", player=" + conversation.player()
                + ", outcome=" + outcome + "]";
    }
}
