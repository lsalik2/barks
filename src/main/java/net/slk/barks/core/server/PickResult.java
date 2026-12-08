package net.slk.barks.core.server;

/** What the engine made of a player's pick of a reply. */
public enum PickResult {
    /** The pick counted: it closed the set and answered the line. */
    ACCEPTED,
    /** The set is no longer open, or there is none by that id: nothing to pick. */
    CLOSED,
    /**
     * The set is open but this pick doesn't count: an index no reply has, a set the player wasn't shown in that form (under a
     * bubble for a hit, in chat for a click), a reply that isn't theirs, a spectator or a dead player, or a speaker out of
     * reach or out of range.
     */
    REFUSED,
    /**
     * The set is open, but the picked reply's check no longer holds for the conversation's player: nothing ran, and the reply
     * was withdrawn. A new set, which continues it, shows the other replies; with none left, the conversation went to its time
     * limit's moment.
     */
    WITHDRAWN
}
