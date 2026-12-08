package net.slk.barks.api;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.LiveSources;
import net.slk.barks.core.server.BarkEngine;
import org.jspecify.annotations.Nullable;

/**
 * A mod's live source of triggers, conversations and scenes: entries it puts, replaces and removes while the server runs, as
 * JSON written as their data files are, such as those a mod's own editor saves or a mod keeps in its own storage. A change
 * applies at once, with no {@code /reload}. Each source has one namespace, and holds ids in it only: the source
 * {@code of("klatch")} holds the trigger {@code klatch:smith_greet}, which loads as the file
 * {@code data/klatch/barks/triggers/smith_greet.json} would.
 *
 * <p>Lifetime: a source is emptied when the server stops, so one world's entries never reach the next. A mod puts its
 * entries as the server starts (Fabric's {@code SERVER_STARTED}) or later. The entries are kept through {@code /reload}, and
 * checked again then with the new data, as files are: one the new data breaks is left out and reported as a broken file
 * is, until a change fixes it or a later reload's data lets it load. An entry refused as the server starts is different:
 * the packs of that start may break it, as a saved conversation naming an emotion from a pack since turned off, and then
 * the source never holds it, so no reload brings it back. A mod that restores stored data puts its refused entries again
 * after each reload (Fabric's {@code END_DATA_PACK_RELOAD}).
 *
 * <p>Order: a data pack's file of the same kind and id wins over a live entry, and is logged as an override, such as
 * {@code Data pack "file/mypack" overrides trigger klatch:smith_greet (from the live source "klatch")}.
 *
 * <p>Problems: a change is checked as data files are, and refused, changing nothing, if it adds any problem, or leaves any
 * about an entry it puts. The problems come back in its {@link Result}, as lines of the form
 * {@code <kind> <id> (live source "<namespace>"): <field path>: <message>}. A problem counts as added if the text of its
 * line is new, so a change that rewords another file's problem is refused too: a trigger outside the change that names a
 * role a live conversation lacks has a problem that lists the conversation's roles, and a put that changes those roles
 * rewords it.
 *
 * <p>Cost: each change loads every Barks data file again, as a reload's load does, on the server thread. It is meant for
 * saves, not for every tick, and several entries saved together are best put in one {@link Change}, which loads once.
 *
 * <p>Runs: a conversation or scene that is playing keeps the version it started with. The next one started uses the change.
 *
 * <p>Threads: {@link #of}, {@link #namespace}, {@link #change}, {@link #ids} and {@link #json} may be called from any
 * thread, and so may a {@link Change}'s {@code put} and {@code remove}. {@link Change#apply()}, and so {@link #put} and
 * {@link #remove}, run on the server thread while a server runs, and throw {@link IllegalStateException} with no server
 * running, or off the server thread.
 */
public final class BarkLiveSource {
    /** Each namespace's source, made as it is first asked for. */
    private static final Map<String, BarkLiveSource> SOURCES = new ConcurrentHashMap<>();

    private final String namespace;

    private BarkLiveSource(String namespace) {
        this.namespace = namespace;
    }

    /**
     * Gives the live source of a namespace: the same object each time, from any thread. A mod uses its own mod id, or another
     * namespace that is its own.
     *
     * @param namespace the namespace, as an id's: lowercase letters, digits, {@code _}, {@code -} and {@code .}
     * @return the source
     * @throws IllegalArgumentException if {@code namespace} isn't a valid one, or is {@code minecraft} or {@code barks}, the
     *     game's and Barks' own
     * @throws NullPointerException if {@code namespace} is null
     */
    public static BarkLiveSource of(String namespace) {
        Objects.requireNonNull(namespace, "namespace");
        if (namespace.isEmpty() || !Identifier.isValidNamespace(namespace)) {
            throw new IllegalArgumentException("A live source's namespace is written as an id's, in lowercase letters, digits, "
                    + "_, - and ., and \"" + namespace + "\" isn't one");
        }
        if (namespace.equals("minecraft") || namespace.equals("barks")) {
            throw new IllegalArgumentException("The namespace \"" + namespace + "\" is "
                    + (namespace.equals("barks") ? "Barks'" : "the game's") + " own, so no live source has it");
        }
        return SOURCES.computeIfAbsent(namespace, BarkLiveSource::new);
    }

    /**
     * Gives the namespace whose ids this source holds.
     *
     * @return the namespace, as {@link #of} was given it
     */
    public String namespace() {
        return namespace;
    }

    /**
     * Puts one entry, replacing the source's entry of that kind and id if it has one, as
     * {@code change().put(kind, id, json).apply()} does.
     *
     * @param kind the entry's kind
     * @param id the entry's id, in the source's namespace
     * @param json the entry, as a data file of its kind holds it; Barks keeps a copy, so changing it afterwards changes nothing
     *     here
     * @return what came of it
     * @throws IllegalArgumentException if {@code id} is outside the source's namespace
     * @throws IllegalStateException if no server is running, or if called off the server thread
     * @throws NullPointerException if an argument is null
     */
    public Result put(Kind kind, Identifier id, JsonElement json) {
        return change().put(kind, id, json).apply();
    }

    /**
     * Removes one entry, as {@code change().remove(kind, id).apply()} does. Removing one the source doesn't hold does
     * nothing.
     *
     * @param kind the entry's kind
     * @param id the entry's id, in the source's namespace
     * @return what came of it: a removal is refused only for a problem it adds, such as a trigger left playing a
     *     conversation that is gone
     * @throws IllegalArgumentException if {@code id} is outside the source's namespace
     * @throws IllegalStateException if no server is running, or if called off the server thread
     * @throws NullPointerException if an argument is null
     */
    public Result remove(Kind kind, Identifier id) {
        return change().remove(kind, id).apply();
    }

    /**
     * Starts a change to this source, to put and remove several entries together: all are kept, or none, and the data files
     * are loaded once for all of them. A conversation and the trigger that plays it are best saved in one change, as the
     * trigger alone would name a conversation that isn't there yet.
     *
     * @return a new change with no edits
     */
    public Change change() {
        return new Change(namespace);
    }

    /**
     * Gives the ids of the entries of one kind that this source holds: those its kept changes put, and didn't remove,
     * since the server started. An entry a data pack's file wins over is still held, and still listed.
     *
     * @param kind the entries' kind
     * @return an immutable set of the ids, empty if the source holds none of the kind, as once the server has stopped
     * @throws NullPointerException if {@code kind} is null
     */
    public Set<Identifier> ids(Kind kind) {
        return LiveSources.ids(namespace, kindOf(kind));
    }

    /**
     * Gives the JSON of an entry this source holds, as it was put.
     *
     * @param kind the entry's kind
     * @param id the entry's id
     * @return a copy of the JSON, which may be changed freely; or empty if the source holds no entry of that kind and id, as
     *     for an id outside its namespace
     * @throws NullPointerException if an argument is null
     */
    public Optional<JsonElement> json(Kind kind, Identifier id) {
        Objects.requireNonNull(id, "id");
        return LiveSources.entry(namespace, kindOf(kind), id);
    }

    @Override
    public String toString() {
        return "BarkLiveSource[" + namespace + "]";
    }

    /**
     * What a live source holds: triggers, conversations and scenes, each written as a data file of its kind is.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Kind {
        /** A trigger, written as a file in a data pack's {@code barks/triggers} folder is. */
        TRIGGER,
        /** A conversation, written as a file in a data pack's {@code barks/conversations} folder is. */
        CONVERSATION,
        /** A scene, written as a file in a data pack's {@code barks/scenes} folder is. */
        SCENE
    }

    /**
     * Several edits to one live source, applied together: all are kept, or none. The edits are made in order, so a later put
     * of an entry replaces an earlier one, and a removal after a put takes the entry out again.
     *
     * <p>A change is built on any thread, and applied once, on the server thread. It is spent as {@link #apply()} starts there
     * while a server runs, before the files load: from then on, whether the change is kept or refused, or its load throws,
     * another {@code apply()} throws {@link IllegalStateException}, as do {@code put} and {@code remove}. A change with no
     * edits applies, changing nothing.
     */
    public static final class Change {
        private final String namespace;
        private final List<LiveSources.Edit> edits = new ArrayList<>();
        private boolean applied;

        private Change(String namespace) {
            this.namespace = namespace;
        }

        /**
         * Adds a put to this change: the entry of this kind and id, replacing the source's entry of that kind and id if it
         * has one.
         *
         * @param kind the entry's kind
         * @param id the entry's id, in the source's namespace
         * @param json the entry, as a data file of its kind holds it; Barks keeps a copy of it as it is now, so changing it
         *     afterwards changes nothing here
         * @return this change
         * @throws IllegalArgumentException if {@code id} is outside the source's namespace
         * @throws IllegalStateException if the change is spent: {@link #apply()} has started for it on a running server's
         *     thread
         * @throws NullPointerException if an argument is null
         */
        public Change put(Kind kind, Identifier id, JsonElement json) {
            Objects.requireNonNull(json, "json");
            add(kind, id, json.deepCopy());
            return this;
        }

        /**
         * Adds a removal to this change: the source's entry of this kind and id is removed. Removing one the source doesn't
         * hold does nothing.
         *
         * @param kind the entry's kind
         * @param id the entry's id, in the source's namespace
         * @return this change
         * @throws IllegalArgumentException if {@code id} is outside the source's namespace
         * @throws IllegalStateException if the change is spent: {@link #apply()} has started for it on a running server's
         *     thread
         * @throws NullPointerException if an argument is null
         */
        public Change remove(Kind kind, Identifier id) {
            add(kind, id, null);
            return this;
        }

        /**
         * Applies the change, on the server thread. The edits are made to the source in order, and every Barks data file is
         * loaded again with them, as a reload loads. The change is refused, changing nothing, if that gives any problem the
         * data didn't have, or any problem about an entry it puts, even one that entry had before. Problems are compared as
         * text, so a problem the change rewords counts as one the data didn't have. Otherwise it is kept, and
         * the data loaded with it is the data Barks uses from then on: the next trigger that fires, and the next conversation
         * or scene that starts, use it.
         *
         * <p>The change is spent before the files load, once it is known to be on a running server's thread. So an exception
         * that escapes the load, which only a bug in Barks could cause, comes out of this method with nothing changed, and
         * leaves the change spent as if it had returned: neither kept nor refused, it can't be applied again and takes no
         * more edits.
         *
         * @return what came of it
         * @throws IllegalStateException if no server is running, if called off the server thread, or if the change is spent:
         *     {@code apply()} has started for it before on a running server's thread, whether it was kept or refused, or
         *     threw from its load; a change that threw for one of the first two was neither kept nor refused, and may be
         *     applied later on the server thread
         */
        public Result apply() {
            List<LiveSources.Edit> made;
            synchronized (this) {
                if (applied) {
                    throw new IllegalStateException("apply() has been called on this change to the live source \"" + namespace
                            + "\" already, whether it was kept or refused: a change is applied once, so start another with "
                            + "change()");
                }
                checkServerThread();
                applied = true;
                made = List.copyOf(edits);
            }
            if (made.isEmpty()) {
                return new Result(true, List.of(), List.of());
            }
            // Loaded as the last reload loaded the files, against the registries it kept with them.
            LiveSources.Outcome outcome = LiveSources.apply(namespace, made);
            return new Result(outcome.applied(), outcome.problems(), outcome.overrides());
        }

        @Override
        public synchronized String toString() {
            return "BarkLiveSource.Change[" + namespace + ", edits=" + edits.size() + (applied ? ", spent" : "") + "]";
        }

        /** Adds an edit, a removal if {@code json} is null, checking its id is in the namespace. */
        private synchronized void add(Kind kind, Identifier id, @Nullable JsonElement json) {
            String ofKind = kindOf(kind);
            Objects.requireNonNull(id, "id");
            if (!id.getNamespace().equals(namespace)) {
                throw new IllegalArgumentException("The live source \"" + namespace + "\" holds ids in its own namespace, and "
                        + id + " is outside it");
            }
            if (applied) {
                throw new IllegalStateException("apply() has been called on this change to the live source \"" + namespace
                        + "\" already, whether it was kept or refused, so it takes no more edits: start another with change()");
            }
            edits.add(new LiveSources.Edit(ofKind, id, json));
        }

        /** Checks a server is running, and that this is its thread. */
        private static void checkServerThread() {
            if (!(BarkServices.get() instanceof BarkEngine engine)) {
                throw new IllegalStateException("Barks is not loaded yet: apply a live source's change while a server runs");
            }
            MinecraftServer server = engine.server();
            if (server == null || !server.isRunning()) {
                throw new IllegalStateException("A live source's change is applied while a server runs, and no server is running");
            }
            if (!server.isSameThread()) {
                throw new IllegalStateException("A live source's change is applied on the server thread, and this is not on the "
                        + "server thread");
            }
        }
    }

    /**
     * What came of applying a change: whether it was kept, and the lines its load gave. A result is immutable. Barks makes
     * results; a mod only reads them.
     */
    public static final class Result {
        private final boolean applied;
        private final List<String> problems;
        private final List<String> overrides;

        private Result(boolean applied, List<String> problems, List<String> overrides) {
            this.applied = applied;
            this.problems = List.copyOf(problems);
            this.overrides = List.copyOf(overrides);
        }

        /**
         * Tells whether the change was kept. A put that a data pack's file wins over is kept too, and named in
         * {@link #overrides()}.
         *
         * @return true if it was kept, false if it was refused, changing nothing
         */
        public boolean applied() {
            return applied;
        }

        /**
         * Gives the problems that refused the change, each once: every problem it added, and every problem about an entry it
         * puts. A problem about a live entry is a line of the form
         * {@code <kind> <id> (live source "<namespace>"): <field path>: <message>}, and one about a data pack's file, such
         * as a trigger there left playing a conversation the change removed, has a file's form,
         * {@code <file path> (pack "<pack id>"): <field path>: <message>}.
         *
         * @return an immutable list, empty if the change was kept
         */
        public List<String> problems() {
            return problems;
        }

        /**
         * Gives the override lines the change added, such as a data pack's file of an id it put winning over it, which Barks
         * also logs. The same put made again adds none, as the line is there already.
         *
         * @return an immutable list, empty if the change added none, or was refused
         */
        public List<String> overrides() {
            return overrides;
        }

        @Override
        public String toString() {
            return applied ? "BarkLiveSource.Result[applied, overrides=" + overrides + "]"
                    : "BarkLiveSource.Result[refused, problems=" + problems + "]";
        }
    }

    /** The kind's name in a data file's kind, as {@link LiveSources} takes it. */
    private static String kindOf(Kind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case TRIGGER -> DataFile.TRIGGER;
            case CONVERSATION -> DataFile.CONVERSATION;
            case SCENE -> DataFile.SCENE;
        };
    }
}
