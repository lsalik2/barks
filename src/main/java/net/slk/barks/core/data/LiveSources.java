package net.slk.barks.core.data;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.Definitions.PackInput;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The live sources: the triggers, conversations and scenes that mods put while the server runs, as JSON, each in its own
 * namespace. They load as files ({@link DataFile#live}) ahead of the packs' files, so a pack's file of the same id wins. A
 * change loads every file again, the live ones with the change made and the packs' as the last reload read them, against
 * the registries that reload loaded them against ({@link Definitions#packInput()}), through {@link #load} as a reload does.
 * It is refused, changing nothing, if that adds any problem or leaves a problem about an entry it puts (see
 * {@link #apply(String, List, Loader)}); otherwise it is kept, and the definitions it loaded become the current ones at once,
 * with no reload. A reload loads the live entries too, and loads them again if a change was kept while it ran
 * ({@link #settle}).
 *
 * <p>Threads: {@link #apply} and {@link #clear} run on the server thread. {@link #settle} runs on the thread that applies a
 * reload: the server thread, or for a world's first load the thread that loads the world, before the server thread runs and
 * so before any change can be applied. {@link #load} runs on the thread that loads, which for a reload's prepare is off the
 * server thread. The entries are an immutable map in a volatile field, which a kept change and {@link #clear} replace
 * whole, so {@link #files()}, {@link #ids}, {@link #entry}, {@link #version()} and {@link #snapshot()} may be asked from
 * any thread: each reads the field once.
 */
public final class LiveSources {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The kinds a live source holds. */
    private static final Set<String> KINDS = Set.of(DataFile.TRIGGER, DataFile.CONVERSATION, DataFile.SCENE);

    /**
     * Every live entry, and how many times the entries changed, swapped whole.
     *
     * @param entries the JSON of each entry, by namespace, kind and id; a namespace or kind with no entries is left out, and
     *     no map in it changes
     * @param version how many times the entries changed
     */
    private record Store(Map<String, Map<String, Map<Identifier, JsonElement>>> entries, long version) {
        static final Store EMPTY = new Store(Map.of(), 0);
    }

    private static volatile Store store = Store.EMPTY;

    private LiveSources() {}

    /**
     * One edit to a live source.
     *
     * @param kind the entry's kind: {@link DataFile#TRIGGER}, {@link DataFile#CONVERSATION} or {@link DataFile#SCENE}
     * @param id the entry's id, in the source's namespace
     * @param json the entry's JSON, as a file of its kind holds it; or null to remove the entry
     */
    public record Edit(String kind, Identifier id, @Nullable JsonElement json) {}

    /**
     * What came of a change.
     *
     * @param applied whether the change was kept
     * @param problems the problems that refused it, as problem lines (see {@link DataProblems}): each new one, and each about
     *     an entry it puts, once each; empty if it applied
     * @param overrides the override lines it added, such as a pack's file of an id winning over the live entry of it
     */
    public record Outcome(boolean applied, List<String> problems, List<String> overrides) {
        public Outcome {
            problems = List.copyOf(problems);
            overrides = List.copyOf(overrides);
        }
    }

    /**
     * The live entries at one version.
     *
     * @param version the {@link #version()} they are at
     * @param files every live entry as a file, as {@link #files()} gives them
     */
    public record Snapshot(long version, List<DataFile> files) {
        public Snapshot {
            files = List.copyOf(files);
        }
    }

    /** Loads files into definitions, as {@link BarksDataLoader} does. */
    @FunctionalInterface
    public interface Loader {
        /**
         * Loads the files.
         *
         * @param files the files, live ones first, then the packs' in pack load order
         * @return what they define, and what went wrong
         */
        BarksData load(List<DataFile> files);
    }

    /**
     * Applies a change to a live source, loading the files as the last reload loaded them: with {@link #load}, against the
     * {@link Definitions#packInput() pack input} that reload kept, its registries included. See
     * {@link #apply(String, List, Loader)}.
     *
     * @param namespace the source's namespace
     * @param edits the edits, in order
     * @return what came of it
     * @throws IllegalArgumentException if an edit's kind isn't one a live source holds, or its id is outside the namespace;
     *     nothing changes then
     * @throws IllegalStateException if Barks' data hasn't loaded yet, so the pack input has no registries; nothing changes
     *     then
     */
    public static Outcome apply(String namespace, List<Edit> edits) {
        return applyLoading(namespace, edits, live -> load(live, Definitions.packInput()));
    }

    /**
     * Applies a change to a live source, on the server thread. The edits are made in order to the source's entries: a put
     * replaces the entry of its id, and removing an id the source doesn't hold does nothing. Every file is loaded again, and
     * the change is refused, changing nothing, if that gives any problem the {@link Definitions#current() current
     * definitions} don't have, or any problem about an entry it puts, even one that entry had before: what is put must load
     * with no problem, or the old version stays. A removal is refused only for a new problem, such as a trigger left playing
     * a conversation that is gone. Problems are compared as the text of their lines, so a change that rewords another file's
     * problem is refused too: a trigger outside the change that names a role a live conversation lacks has a problem that
     * lists the conversation's roles, and a put that changes those roles rewords that line. Otherwise the entries are kept,
     * the {@link #version()} goes up, the definitions loaded become the current ones, and the override and note lines they
     * add are logged as information, as a reload logs them.
     *
     * @param namespace the source's namespace
     * @param edits the edits, in order; Barks keeps a copy of each JSON, so changing one afterwards changes nothing here
     * @param loader loads the files, the live ones then the {@link Definitions#packInput() pack input}'s, in place of
     *     {@link #load}, as a test of files alone does
     * @return what came of it
     * @throws IllegalArgumentException if an edit's kind isn't one a live source holds, or its id is outside the namespace;
     *     nothing changes then
     */
    public static Outcome apply(String namespace, List<Edit> edits, Loader loader) {
        return applyLoading(namespace, edits, live -> merge(live, Definitions.packInput(), loader));
    }

    /**
     * Applies a change, as {@link #apply(String, List, Loader)} describes.
     *
     * @param loadLive loads the live files given, with the packs' files after them
     */
    private static Outcome applyLoading(String namespace, List<Edit> edits, Function<List<DataFile>, BarksData> loadLive) {
        Store before = store;
        Map<String, Map<Identifier, JsonElement>> source = new HashMap<>();
        before.entries().getOrDefault(namespace, Map.of()).forEach((kind, ids) -> source.put(kind, new HashMap<>(ids)));
        // The ids the change puts, by kind: a later remove of one takes it out again.
        Map<String, Set<Identifier>> put = new HashMap<>();
        for (Edit edit : edits) {
            if (!KINDS.contains(edit.kind())) {
                throw new IllegalArgumentException("A live source holds triggers, conversations and scenes, not the kind " + edit.kind());
            }
            if (!edit.id().getNamespace().equals(namespace)) {
                throw new IllegalArgumentException("The live source \"" + namespace + "\" can't hold " + edit.id()
                        + ", which is outside its namespace");
            }
            Map<Identifier, JsonElement> ofKind = source.computeIfAbsent(edit.kind(), kind -> new HashMap<>());
            Set<Identifier> putOfKind = put.computeIfAbsent(edit.kind(), kind -> new HashSet<>());
            if (edit.json() == null) {
                ofKind.remove(edit.id());
                putOfKind.remove(edit.id());
            } else {
                ofKind.put(edit.id(), edit.json().deepCopy());
                putOfKind.add(edit.id());
            }
        }
        Map<String, Map<String, Map<Identifier, JsonElement>>> entries = new HashMap<>(before.entries());
        entries.put(namespace, source);
        entries = frozen(entries);
        List<DataFile> live = files(entries);
        // Each put entry's problem lines start with its file, named as the loader names it.
        List<String> putFiles = live.stream()
                .filter(file -> put.getOrDefault(file.kind(), Set.of()).contains(file.id()))
                .map(file -> DataProblems.file(file.path(), file.packId()))
                .toList();
        BarksData current = Definitions.current();
        BarksData candidate = loadLive.apply(live);
        Set<String> had = new HashSet<>(current.problems());
        List<String> problems = candidate.problems().stream()
                .filter(line -> !had.contains(line) || putFiles.stream().anyMatch(line::startsWith))
                .distinct()
                .toList();
        if (!problems.isEmpty()) {
            return new Outcome(false, problems, List.of());
        }
        List<String> overrides = added(candidate.overrides(), current.overrides());
        store = new Store(entries, before.version() + 1);
        Definitions.set(candidate);
        overrides.forEach(LOGGER::info);
        added(candidate.notes(), current.notes()).forEach(LOGGER::info);
        return new Outcome(true, List.of(), overrides);
    }

    /**
     * Loads the live files with the packs' files, as a reload and a change both load: the live files, then the packs', against
     * the pack input's registries, with the Java registrations there are now, and with the problems of the packs' files that
     * couldn't be read. A reload and a change load through this one method, so the two can't load differently.
     *
     * @param live the live files, as {@link #files()} gives them
     * @param input the packs' files, and the registries the reload loaded them against
     * @return what the files define, and what went wrong
     * @throws IllegalStateException if {@code input} has no registries, as {@link PackInput#EMPTY} has before Barks' data has
     *     loaded
     */
    public static BarksData load(List<DataFile> live, PackInput input) {
        HolderLookup.Provider registries = input.registries();
        if (registries == null) {
            throw new IllegalStateException("Barks' data hasn't loaded yet");
        }
        return merge(live, input, files -> BarksDataLoader.load(files, JavaRegistrations.now(), registries)
                .withProblems(input.unreadable()));
    }

    /**
     * Loads the live files with the packs' files, with a loader of the caller's: as {@link #load} does with Barks' own.
     *
     * @param live the live files, as {@link #files()} gives them
     * @param input the packs' files
     * @param loader loads the files
     * @return what the loader made of the live files, followed by the packs'
     */
    public static BarksData merge(List<DataFile> live, PackInput input, Loader loader) {
        List<DataFile> files = new ArrayList<>(live);
        files.addAll(input.files());
        return loader.load(files);
    }

    /**
     * Settles what a reload loaded, as it finishes, on the thread that applies it: the server thread, or for a world's first
     * load the thread that loads the world. The reload loaded the live entries off that thread, and a change may have been
     * kept since, so what it loaded is kept only if the entries are still at that version; otherwise they are loaded again,
     * with the change.
     *
     * @param prepared what the reload loaded
     * @param preparedVersion the {@link #version()} of the live entries it loaded with
     * @param again loads the current live entries with the reload's pack files
     * @return {@code prepared} if the version is unchanged, without calling {@code again}; otherwise what {@code again} loads
     */
    public static BarksData settle(BarksData prepared, long preparedVersion, Supplier<BarksData> again) {
        return version() == preparedVersion ? prepared : again.get();
    }

    /**
     * Gives every live entry as a file. The files hold the entries' own JSON, not copies: the loader only reads it, and nothing
     * may change it.
     *
     * @return the files, by namespace, then kind, then id
     */
    public static List<DataFile> files() {
        return files(store.entries());
    }

    /**
     * Gives the ids of the entries of one kind in a live source, copying no JSON.
     *
     * @param namespace the source's namespace
     * @param kind the entries' kind: {@link DataFile#TRIGGER}, {@link DataFile#CONVERSATION} or {@link DataFile#SCENE}
     * @return an immutable set of the ids, as they were at one read of the entries; empty if the source holds none of the
     *     kind
     */
    public static Set<Identifier> ids(String namespace, String kind) {
        return Collections.unmodifiableSet(ofKind(store, namespace, kind).keySet());
    }

    /**
     * Gives one entry of a live source, copying its JSON alone.
     *
     * @param namespace the source's namespace
     * @param kind the entry's kind: {@link DataFile#TRIGGER}, {@link DataFile#CONVERSATION} or {@link DataFile#SCENE}
     * @param id the entry's id
     * @return a copy of the entry's JSON, which may be changed freely; or empty if the source holds no entry of that kind and
     *     id
     */
    public static Optional<JsonElement> entry(String namespace, String kind, Identifier id) {
        return Optional.ofNullable(ofKind(store, namespace, kind).get(id)).map(JsonElement::deepCopy);
    }

    /**
     * Gives how many times the live entries changed: each kept change and each {@link #clear()} raises it, and a refused one
     * doesn't. A caller that needs the files of this same version takes a {@link #snapshot()} instead, as a change may land
     * between two calls.
     *
     * @return the version
     */
    public static long version() {
        return store.version();
    }

    /**
     * Gives the version and every live entry as a file, both from one read of the entries, so they always match.
     *
     * @return the snapshot
     */
    public static Snapshot snapshot() {
        Store now = store;
        return new Snapshot(now.version(), files(now.entries()));
    }

    /**
     * Empties every live source, as when the server stops, so a world's entries never reach the next. The current
     * definitions are left as they are.
     */
    public static void clear() {
        store = new Store(Map.of(), store.version() + 1);
    }

    /** The entries of one kind in a source, in one read of the store: an immutable map, empty if there are none. */
    private static Map<Identifier, JsonElement> ofKind(Store now, String namespace, String kind) {
        return now.entries().getOrDefault(namespace, Map.of()).getOrDefault(kind, Map.of());
    }

    private static List<DataFile> files(Map<String, Map<String, Map<Identifier, JsonElement>>> entries) {
        List<DataFile> files = new ArrayList<>();
        entries.forEach((namespace, kinds) -> kinds.forEach((kind, ids) ->
                ids.forEach((id, json) -> files.add(DataFile.live(kind, id, json)))));
        files.sort(Comparator.comparing((DataFile file) -> file.id().getNamespace())
                .thenComparing(DataFile::kind)
                .thenComparing(DataFile::id));
        return List.copyOf(files);
    }

    /** Copies the entries into immutable maps, leaving out each empty one. */
    private static Map<String, Map<String, Map<Identifier, JsonElement>>> frozen(
            Map<String, Map<String, Map<Identifier, JsonElement>>> entries) {
        Map<String, Map<String, Map<Identifier, JsonElement>>> namespaces = new HashMap<>();
        entries.forEach((namespace, kinds) -> {
            Map<String, Map<Identifier, JsonElement>> ofNamespace = new HashMap<>();
            kinds.forEach((kind, ids) -> {
                if (!ids.isEmpty()) {
                    ofNamespace.put(kind, Map.copyOf(ids));
                }
            });
            if (!ofNamespace.isEmpty()) {
                namespaces.put(namespace, Map.copyOf(ofNamespace));
            }
        });
        return Map.copyOf(namespaces);
    }

    /** Gives the lines of {@code after} that {@code before} doesn't have, in their order. */
    private static List<String> added(List<String> after, List<String> before) {
        Set<String> had = new HashSet<>(before);
        return after.stream().filter(line -> !had.contains(line)).toList();
    }
}
