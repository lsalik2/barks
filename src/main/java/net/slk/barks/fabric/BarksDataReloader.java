package net.slk.barks.fabric;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.DataProblems;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.Definitions.PackInput;
import net.slk.barks.core.data.LiveSources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads Barks' data files from every pack on server start and on {@code /reload}. The files are read and loaded off the
 * server thread, where Minecraft prepares a reload, against the registries that reload loaded, so an inline predicate is
 * decoded with them; and the result is swapped into {@link Definitions} in two writes, the pack input then the definitions,
 * as the reload finishes, on the thread that applies it: the server thread, or for a world's first load the thread that
 * loads the world, before the server thread runs. Only a live change reads the pack input, on the server thread, so no
 * change sees one write without the other. The load includes the live sources' entries ({@link LiveSources}), ahead of the
 * packs' files; a live change kept while the reload ran makes it load again, on the applying thread, with the change. The
 * files read and the registries are kept as the {@link PackInput}, and the reload and every later live change load through
 * {@link LiveSources#load}, so a change loads exactly as the reload did. Overrides and notes are logged as information, once
 * each time the data loads, and problems as warnings.
 */
final class BarksDataReloader extends SimpleReloadListener<BarksDataReloader.Prepared> {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    /**
     * What a reload read and loaded off the server thread.
     *
     * @param input what it read from the packs, and the registries it loaded them against
     * @param liveVersion the {@link LiveSources#version()} of the live entries it loaded
     * @param data what it loaded: those live entries, then the packs' files
     */
    record Prepared(PackInput input, long liveVersion, BarksData data) {}

    @Override
    protected Prepared prepare(SharedState state) {
        ResourceManager manager = state.resourceManager();
        HolderLookup.Provider registries = state.get(ResourceLoader.REGISTRY_LOOKUP_KEY);
        // Packs in load order, lowest first: a file is ordered by its pack, so a later pack's file comes after an earlier one's.
        Map<String, Integer> order = new HashMap<>();
        manager.listPacks().map(PackResources::packId).forEach(pack -> order.putIfAbsent(pack, order.size()));
        List<String> unreadable = new ArrayList<>();
        List<DataFile> files = new ArrayList<>();
        DataFile.FOLDERS.forEach((kind, folder) -> files.addAll(read(manager, kind, folder, unreadable)));
        files.sort(Comparator.comparingInt(file -> order.getOrDefault(file.packId(), Integer.MAX_VALUE)));
        PackInput input = new PackInput(files, unreadable, registries);
        LiveSources.Snapshot live = LiveSources.snapshot();
        return new Prepared(input, live.version(), LiveSources.load(live.files(), input));
    }

    @Override
    protected void apply(Prepared prepared, SharedState state) {
        PackInput input = prepared.input();
        Definitions.setPackInput(input);
        BarksData data = LiveSources.settle(prepared.data(), prepared.liveVersion(),
                () -> LiveSources.load(LiveSources.files(), input));
        data.overrides().forEach(LOGGER::info);
        data.notes().forEach(LOGGER::info);
        data.problems().forEach(problem -> LOGGER.warn("Barks data file problem: {}", problem));
        Definitions.set(data);
    }

    /** Reads every file of a kind, each pack's copy of it, in a steady order: by id, and by pack within an id. */
    private static List<DataFile> read(ResourceManager manager, String kind, String folder, List<String> unreadable) {
        String directory = "barks/" + folder;
        List<DataFile> files = new ArrayList<>();
        Map<Identifier, List<Resource>> stacks = manager.listResourceStacks(directory, id -> id.getPath().endsWith(".json"));
        stacks.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            Identifier location = entry.getKey();
            String path = "data/" + location.getNamespace() + "/" + location.getPath();
            String inside = location.getPath().substring(directory.length() + 1, location.getPath().length() - ".json".length());
            Identifier id = Identifier.tryBuild(location.getNamespace(), inside);
            for (Resource resource : entry.getValue()) {
                String file = DataProblems.file(path, resource.sourcePackId());
                if (id == null) {
                    unreadable.add(file + ": not a valid id: " + location.getNamespace() + ":" + inside);
                    continue;
                }
                try (Reader reader = resource.openAsReader()) {
                    JsonElement json = JsonParser.parseReader(reader);
                    files.add(new DataFile(kind, id, resource.sourcePackId(), path, json));
                } catch (IOException | RuntimeException e) {
                    unreadable.add(file + ": can't read it: " + e.getMessage());
                }
            }
        });
        return files;
    }
}
