package net.slk.barks.api;

/**
 * How a bark, or a {@link BarkScene}, ended.
 * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
 *
 * <p>A scene's line ends as its scene does, if the scene ends before the line's turn is over.
 */
public enum BarkOutcome {
    /** The line played to the end. A scene: every turn played, and every line it started reached the end of its turn. */
    FINISHED,
    /**
     * A line with interrupt was queued after it, while it played or while it was still queued. A scene's line: the next turn
     * cut it in or shouted it over, or an interruption cut it off. A scene: an interruption ended it, or a line with
     * interrupt was said to one of its speakers.
     */
    INTERRUPTED,
    /**
     * A mod or {@code /bark stop} stopped it. A scene: its handle cancelled it, or {@code Barks.stop} or {@code /bark stop}
     * stopped one of its speakers; or it was played on the client, or while the server shut down. A scene or conversation a
     * trigger started: also, no reply was picked within a minute (1200 ticks) of a waiting step or moment that offers replies
     * and has no time limit of its own. One started by {@code Barks.play}, {@code Barks.talk} or a command waits as long as
     * it takes.
     */
    CANCELLED,
    /**
     * The speaker is gone: an entity was removed, died, unloaded or changed dimension; a block was broken, became another
     * block or unloaded; a point unloaded; or a screen spot's player left the game. A scene: one of its speakers is gone,
     * and the scene ended at once.
     */
    SPEAKER_GONE,
    /**
     * A conversation's player walked out of talking distance, left the game, died or changed dimension; or the player of a
     * private copy of a {@link BarkScene#perPlayer() per-player scene} left the game, which walking away, dying or changing
     * dimension doesn't do; or the player right-clicked another NPC whose {@code right_click} trigger started a conversation
     * or scene for them. Only conversations and private copies of scenes end so.
     */
    PLAYER_LEFT
}
