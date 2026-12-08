package net.slk.barks.client;

/** The server's rules for bubbles, as it sent them when the client joined. */
public final class ClientRules {
    private static volatile boolean allowSeeThrough = true;

    private ClientRules() {}

    /** Whether the server allows see-through bubbles. True until a server says otherwise. */
    public static boolean allowSeeThrough() {
        return allowSeeThrough;
    }

    /** Sets the server's rule on see-through bubbles. */
    public static void set(boolean allowSeeThrough) {
        ClientRules.allowSeeThrough = allowSeeThrough;
    }

    /** Goes back to the defaults, when the client leaves a server. */
    public static void reset() {
        allowSeeThrough = true;
    }
}
