package net.slk.barks;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Package rules, checked on the source files: only the fabric package knows Fabric, and common code knows no client code. */
class ArchitectureTest {
    private static final Path SOURCES = Path.of("src/main/java");

    @Test
    void onlyTheFabricPackageImportsFabric() throws IOException {
        List<String> offenders = offenders("net/slk/barks/fabric/", false, "import net.fabricmc.");
        assertTrue(offenders.isEmpty(), "Files outside net.slk.barks.fabric that import net.fabricmc: " + offenders);
    }

    @Test
    void commonCodeNeverImportsClientCode() throws IOException {
        List<String> offenders = Stream.of("api/", "core/")
                .flatMap(dir -> uncheckedOffenders("net/slk/barks/" + dir, true, "import net.slk.barks.client", "import net.minecraft.client").stream())
                .toList();
        assertTrue(offenders.isEmpty(), "Common code (api, core) that imports client code: " + offenders);
    }

    @Test
    void commonCodeNeverImportsTheClientApi() {
        List<String> offenders = Stream.of("api/", "core/")
                .flatMap(dir -> uncheckedOffenders("net/slk/barks/" + dir, true, "import net.slk.barks.api.client").stream())
                .filter(file -> !file.replace('\\', '/').startsWith("net/slk/barks/api/client/"))
                .toList();
        assertTrue(offenders.isEmpty(), "Common code (api outside api.client, and core) that imports the client API: " + offenders);
    }

    /** The sources under (or, when inside is false, outside) the folder that have a line starting with one of the prefixes. */
    private static List<String> offenders(String folder, boolean inside, String... prefixes) throws IOException {
        if (!Files.isDirectory(SOURCES)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(SOURCES)) {
            return files.filter(file -> file.toString().endsWith(".java"))
                    .filter(file -> SOURCES.relativize(file).toString().replace('\\', '/').startsWith(folder) == inside)
                    .filter(file -> hasLineStartingWith(file, prefixes))
                    .map(file -> SOURCES.relativize(file).toString())
                    .sorted()
                    .toList();
        }
    }

    private static List<String> uncheckedOffenders(String folder, boolean inside, String... prefixes) {
        try {
            return offenders(folder, inside, prefixes);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static boolean hasLineStartingWith(Path file, String... prefixes) {
        try (Stream<String> lines = Files.lines(file)) {
            return lines.anyMatch(line -> Stream.of(prefixes).anyMatch(line::startsWith));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
