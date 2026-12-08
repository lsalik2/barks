package net.slk.barks.core.data;

import java.util.List;

/**
 * Where an item came from, and what it replaced.
 *
 * @param packId the pack of the file the item came from; for a live file, {@link #LIVE_PREFIX} and its namespace
 * @param path the file's path in that pack; for a live file, its kind and id ({@link DataFile#live})
 * @param replaced what the item replaced, earliest first, each as the override log names it ({@link #from}): a pack id in
 *     quotes, a live source, or {@link #JAVA_REGISTRATION}
 */
public record Provenance(String packId, String path, List<String> replaced) {
    /** What the override log calls an item a mod registered in Java. */
    public static final String JAVA_REGISTRATION = "a Java registration";

    /**
     * What a live file's pack id starts with, before the namespace of its live source. No pack the game or Fabric names can
     * start with it: a folder's or zip's pack id starts with {@code file/}, and every other pack they name is a built-in one,
     * named by the game, by a mod id or by an {@link net.minecraft.resources.Identifier}, none of which can hold a space. A
     * mod's own pack source names its packs freely, so one could; its files would then be named as a live source's in problem
     * lines, override lines and {@code /bark info}, and nothing else would change.
     */
    public static final String LIVE_PREFIX = "barks live source ";

    public Provenance {
        replaced = List.copyOf(replaced);
    }

    /**
     * Tells whether a pack id is a live source's, which {@link DataFile#live} gives its files.
     *
     * @param packId the pack id
     * @return true if it starts with {@link #LIVE_PREFIX}
     */
    public static boolean isLive(String packId) {
        return packId.startsWith(LIVE_PREFIX);
    }

    /**
     * Names where an item came from, as an override line starts.
     *
     * @param packId the pack id of the item's file
     * @return {@code Data pack "<id>"}, or {@code The live source "<namespace>"} for a live source's pack id
     */
    public static String source(String packId) {
        return isLive(packId) ? "The live source " + quoted(liveNamespace(packId)) : "Data pack " + quoted(packId);
    }

    /**
     * Names what an item replaced, as an override line's {@code (from ...)} and {@link #replaced} do.
     *
     * @param packId the pack id of the replaced item's file
     * @return {@code "<id>"}, or {@code the live source "<namespace>"} for a live source's pack id
     */
    public static String from(String packId) {
        return isLive(packId) ? "the live source " + quoted(liveNamespace(packId)) : quoted(packId);
    }

    /**
     * Gives the namespace of a live source from its pack id.
     *
     * @param packId a live source's pack id ({@link #isLive})
     * @return the namespace after {@link #LIVE_PREFIX}
     */
    public static String liveNamespace(String packId) {
        return packId.substring(LIVE_PREFIX.length());
    }

    /** Names a pack the way the override log does. */
    static String quoted(String packId) {
        return "\"" + packId + "\"";
    }
}
