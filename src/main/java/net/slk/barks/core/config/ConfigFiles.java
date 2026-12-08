package net.slk.barks.core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loads and saves JSON config files. */
public final class ConfigFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ConfigFiles() {}

    /**
     * Reads a config file. A missing file is created from the defaults. A file that can't be read or parsed is copied to
     * {@code <name>.broken} (replacing an older copy), so a later save can't lose it; the error and the copy's place are
     * logged, and the defaults are returned.
     */
    public static <T> T load(Path file, Class<T> type, Supplier<T> defaults) {
        if (!Files.exists(file)) {
            T created = defaults.get();
            save(file, created);
            return created;
        }
        try {
            T loaded = GSON.fromJson(Files.readString(file), type);
            return loaded != null ? loaded : defaults.get();
        } catch (IOException | RuntimeException e) {
            Path copy = file.resolveSibling(file.getFileName() + ".broken");
            try {
                Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
                LOGGER.error("Could not read {}, using defaults. A copy was kept at {}", file, copy, e);
            } catch (IOException copyFailure) {
                LOGGER.error("Could not read {}, using defaults. Copying it aside also failed", file, e);
            }
            return defaults.get();
        }
    }

    /**
     * Writes a config file, pretty-printed, through a temporary file moved into place. A failure, to write the file or to
     * serialize the config (Gson refuses {@code NaN}, for one), is logged and leaves the file as it was; it is never thrown.
     */
    public static void save(Path file, Object config) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path temp = Files.createTempFile(parent != null ? parent : Path.of("."), file.getFileName().toString(), ".tmp");
            try {
                Files.writeString(temp, GSON.toJson(config));
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Could not write {}", file, e);
        }
    }
}
