package net.slk.barks.core.data;

import com.google.gson.JsonElement;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;

/**
 * One data file as a pack holds it, read but not yet understood; or a live file, which a mod put while the server runs
 * ({@link #live}).
 *
 * @param kind which kind of thing the file defines: one of the keys of {@link #FOLDERS}
 * @param id the file's id: its namespace plus its path under the kind's folder, without {@code .json}
 * @param packId the id of the pack the file came from, as Minecraft names it; for a live file, {@link Provenance#LIVE_PREFIX}
 *     and the id's namespace
 * @param path where the file is in that pack, like {@code data/mypack/barks/emotions/stern.json}; for a live file, its kind
 *     and id, like {@code trigger barks_test_live:greet}
 * @param json the file's JSON
 */
public record DataFile(String kind, Identifier id, String packId, String path, JsonElement json) {
    /** The kind of an emotion file. */
    public static final String EMOTION = "emotion";
    /** The kind of a voice file. */
    public static final String VOICE = "voice";
    /** The kind of a lines file. */
    public static final String LINE = "line";
    /** The kind of a scene file. */
    public static final String SCENE = "scene";
    /** The kind of a conversation file. */
    public static final String CONVERSATION = "conversation";

    /** The kind of a trigger file. */
    public static final String TRIGGER = "trigger";

    /** The folder of each kind, under {@code data/<namespace>/barks/}. */
    public static final Map<String, String> FOLDERS = folders();

    private static Map<String, String> folders() {
        Map<String, String> folders = new LinkedHashMap<>();
        folders.put(EMOTION, "emotions");
        folders.put(VOICE, "voices");
        folders.put(LINE, "lines");
        folders.put(SCENE, "scenes");
        folders.put(CONVERSATION, "conversations");
        folders.put(TRIGGER, "triggers");
        return Map.copyOf(folders);
    }

    /**
     * Makes a live file: an entry a mod put while the server runs, checked as a pack's file of its kind and id is.
     *
     * @param kind which kind of thing it defines: one of the keys of {@link #FOLDERS}
     * @param id its id
     * @param json its JSON
     * @return a file whose pack id is {@link Provenance#LIVE_PREFIX} and the id's namespace, and whose path is the kind and the
     *     id, like {@code trigger barks_test_live:greet}
     */
    public static DataFile live(String kind, Identifier id, JsonElement json) {
        return new DataFile(kind, id, Provenance.LIVE_PREFIX + id.getNamespace(), kind + " " + id, json);
    }
}
