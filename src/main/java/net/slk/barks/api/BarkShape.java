package net.slk.barks.api;

/**
 * The bubble outline, which also sets how far the line can be seen.
 * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
 */
public enum BarkShape {
    /** A normal spoken line. */
    SPEECH,
    /** A thought bubble. */
    THOUGHT,
    /** A loud line that carries further. */
    SHOUT,
    /** A quiet line that is only seen up close. */
    WHISPER
}
