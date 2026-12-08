package net.slk.barks.core.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import java.util.Map;

/**
 * The {@code $schema} key a file may have at its top, which names the JSON schema an editor checks the file against. Barks
 * reads nothing from it: it is taken out of a data file, a skin or a skin rule before the file is read, so no codec sees it.
 * Anywhere else in a file it is an unknown key, like any other.
 */
public final class SchemaKey {
    /** The key. */
    public static final String KEY = "$schema";

    private SchemaKey() {}

    /**
     * Takes the {@code $schema} key out of the top of a file's JSON. The JSON itself isn't changed.
     *
     * @param json a file's JSON
     * @return the JSON without the key: a copy if its top has the key, or the JSON itself if not or if it isn't an object;
     *     or the error {@code $schema: is a string} if the key's value isn't a string
     */
    public static DataResult<JsonElement> strip(JsonElement json) {
        if (!(json instanceof JsonObject object) || !object.has(KEY)) {
            return DataResult.success(json);
        }
        JsonElement value = object.get(KEY);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return DataResult.error(() -> KEY + ": is a string");
        }
        JsonObject rest = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (!entry.getKey().equals(KEY)) {
                rest.add(entry.getKey(), entry.getValue());
            }
        }
        return DataResult.success(rest);
    }
}
