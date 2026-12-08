package net.slk.barks.client.skin;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.DataResult;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.slk.barks.core.data.DataProblems;
import net.slk.barks.core.data.SchemaKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads the skins and skin rules of the client's resource packs, when the game starts and on every resource reload (F3+T).
 * Like a vanilla texture, each file is read from the highest pack that has it, and only that copy
 * ({@link ResourceManager#listResources}). The files and their pictures are read and checked off the client thread, where
 * Minecraft prepares a reload, and every problem is logged as a warning naming the file, its pack and the field, and its
 * file is skipped. The snapshot is swapped in on the client thread as the reload finishes ({@link Skins#set}). Nothing is
 * sent to the GPU here.
 *
 * <p>It is vanilla's kind of reload listener, as only the fabric package knows Fabric; the client entrypoint registers it.
 */
public final class SkinReloader extends SimplePreparableReloadListener<Skins> {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    @Override
    protected Skins prepare(ResourceManager manager, ProfilerFiller profiler) {
        Consumer<String> problems = problem -> LOGGER.warn("Barks skin problem, so the file is skipped: {}", problem);
        // Packs in load order, lowest first, so a rule from a pack higher up has a higher order.
        Map<String, Integer> order = new HashMap<>();
        manager.listPacks().map(PackResources::packId).forEach(pack -> order.putIfAbsent(pack, order.size()));
        List<Skins.Loaded> skins = new ArrayList<>();
        Skins.SKIN_FILES.listMatchingResources(manager).forEach((location, resource) -> {
            Identifier id = Skins.SKIN_FILES.fileToId(location);
            String pack = resource.sourcePackId();
            read(resource, Skins.skinFile(id, pack), problems, SkinSpec::parse)
                    .flatMap(spec -> picture(manager, id, pack, spec, problems))
                    .ifPresent(skins::add);
        });
        List<Skins.LoadedRule> rules = new ArrayList<>();
        Skins.RULE_FILES.listMatchingResources(manager).forEach((location, resource) -> {
            Identifier id = Skins.RULE_FILES.fileToId(location);
            String pack = resource.sourcePackId();
            read(resource, Skins.ruleFile(id, pack), problems, SkinRule::parse)
                    .ifPresent(rule -> rules.add(new Skins.LoadedRule(id, pack, order.getOrDefault(pack, -1), rule)));
        });
        return Skins.build(skins, rules, problems);
    }

    @Override
    protected void apply(Skins skins, ResourceManager manager, ProfilerFiller profiler) {
        Skins.set(skins);
    }

    /**
     * Reads a file's JSON with its codec, once a {@code $schema} at its top is taken out ({@link SchemaKey}), telling a
     * problem when it can't be read or parsed.
     */
    static <T> Optional<T> read(Resource resource, String file, Consumer<String> problems,
                                Function<JsonElement, DataResult<T>> parse) {
        try (Reader reader = resource.openAsReader()) {
            DataResult<T> result = SchemaKey.strip(JsonParser.parseReader(reader)).flatMap(parse);
            result.error().ifPresent(error -> problems.accept(file + ": " + error.message()));
            return result.result();
        } catch (IOException | RuntimeException e) {
            problems.accept(file + ": can't read it: " + reason(e));
            return Optional.empty();
        }
    }

    /**
     * Reads a skin's picture into its pixels. A missing picture gives a skin with none, which {@link Skins#build} tells as
     * a problem; a picture that can't be read is told here.
     */
    private static Optional<Skins.Loaded> picture(ResourceManager manager, Identifier id, String pack, SkinSpec spec,
                                                  Consumer<String> problems) {
        Identifier location = Skins.TEXTURE_FILES.idToFile(spec.texture());
        Optional<Resource> texture = manager.getResource(location);
        if (texture.isEmpty()) {
            return Optional.of(new Skins.Loaded(id, pack, spec, 0, 0, new int[0]));
        }
        try (InputStream in = texture.get().open(); NativeImage image = NativeImage.read(in)) {
            int width = image.getWidth();
            int height = image.getHeight();
            int[] argb = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    argb[y * width + x] = image.getPixel(x, y);
                }
            }
            return Optional.of(new Skins.Loaded(id, pack, spec, width, height, argb));
        } catch (IOException | RuntimeException e) {
            String picture = DataProblems.file(Skins.assetPath(location), texture.get().sourcePackId());
            problems.accept(Skins.skinFile(id, pack) + ": texture: can't read " + picture + ": " + reason(e));
            return Optional.empty();
        }
    }

    /**
     * Says why a file couldn't be read, for its problem line.
     *
     * @param failure what was thrown
     * @return its message, or its class's name when it has none, so a line never ends in "null"
     */
    static String reason(Exception failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }
}
