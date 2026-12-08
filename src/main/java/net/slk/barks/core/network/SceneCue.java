package net.slk.barks.core.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * What a scene's line tells a client on protocol 5 or later about its place in the scene, so that its bubble can react to the
 * scene's others: the scene it belongs to, which a flinch or a knock looks for among the showing bubbles, and how the line
 * reacts. An older client is sent no cue, and shows the line as an ordinary bubble.
 *
 * <p>Wire format: two varints, the scene id then the flags. A flag this version doesn't know is kept, and means nothing to it.
 *
 * @param sceneId the scene's id: the same on each of its lines, and another for each scene played on the server
 * @param flags   the line's flags, any of {@link #ASIDE}, {@link #FLINCH}, {@link #SHOUT_OVER} and {@link #CUT_AT_MARKER}, or 0
 */
public record SceneCue(int sceneId, int flags) {
    /** The line is an aside: a small, quick bubble, which nobody waits for. */
    public static final int ASIDE = 1;
    /** The line flinches: the scene's other showing bubbles jump back as it shows. */
    public static final int FLINCH = 2;
    /** The line shouts over the one before it: its bubble grows as it arrives, and the other is knocked aside. */
    public static final int SHOUT_OVER = 4;
    /**
     * The scene's next turn cuts this line at its {@code <cut>} marker, which the server's translation has: the bubble's
     * typing waits at the reader's own marker until the cut comes.
     */
    public static final int CUT_AT_MARKER = 8;

    /** Writes the cue: its scene id, then its flags. */
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(sceneId);
        buf.writeVarInt(flags);
    }

    /** Reads a cue as {@link #write} wrote it. */
    static SceneCue read(FriendlyByteBuf buf) {
        return new SceneCue(buf.readVarInt(), buf.readVarInt());
    }
}
