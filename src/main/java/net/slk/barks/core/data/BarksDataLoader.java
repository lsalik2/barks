package net.slk.barks.core.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.core.trigger.TriggerIndex;

/**
 * Turns data files into a snapshot. It is pure: it reads no packs and changes no state, so a reload can run it off the
 * server thread and a test can run it on files made by hand. A file that is broken is skipped with a problem, and never
 * stops the others loading. A predicate or condition that a conversation or trigger in use names and nothing holds is a problem as well,
 * but that file still loads. So is a custom move in an emotion that no registered effect can draw as written; that emotion
 * loads with the fallback in that part. An emotion registered in Java that no file overrides is checked the same way, and
 * its problems say so. A voice in use whose sound the server doesn't know is a note. When two files define one id
 * the later one wins, and each override is told. Every problem and note about a file names the file and its pack (see
 * {@link DataProblems}).
 */
public final class BarksDataLoader {
    private BarksDataLoader() {}

    /**
     * The ids that mods registered in Java, for the override log.
     *
     * @param emotions the registered emotion ids
     * @param voices the registered voice ids
     * @param triggers the registered trigger ids
     */
    public record JavaRegistrations(Set<Identifier> emotions, Set<Identifier> voices, Set<Identifier> triggers) {
        public JavaRegistrations {
            emotions = Set.copyOf(emotions);
            voices = Set.copyOf(voices);
            triggers = Set.copyOf(triggers);
        }

        /** No Java registrations. */
        public static final JavaRegistrations NONE = new JavaRegistrations(Set.of(), Set.of(), Set.of());

        /**
         * Gives the ids registered in Java now: every emotion, voice and trigger a mod registered.
         *
         * @return the ids
         */
        public static JavaRegistrations now() {
            return new JavaRegistrations(
                    BarkEmotions.all().stream().map(BarkEmotion::id).collect(Collectors.toSet()),
                    BarkVoices.all().stream().map(BarkVoice::id).collect(Collectors.toSet()),
                    TriggerIndex.registered().keySet());
        }
    }

    /**
     * The emotions and voices a line may name: those a file defines and those registered in Java.
     *
     * @param emotions every defined emotion's id
     * @param voices every defined voice's id
     */
    record Known(Set<Identifier> emotions, Set<Identifier> voices) {
        Known {
            emotions = Set.copyOf(emotions);
            voices = Set.copyOf(voices);
        }

        /**
         * Finds an emotion or voice that line options name and nothing defines.
         *
         * @return the field and what's wrong, like {@code emotion: unknown emotion mypack:stren}, or empty if both are defined
         */
        Optional<String> unknownIn(LineOptions line) {
            if (line.emotion().isPresent() && !emotions.contains(line.emotion().get())) {
                return Optional.of("emotion: unknown emotion " + line.emotion().get());
            }
            if (line.voice().isPresent() && !voices.contains(line.voice().get())) {
                return Optional.of("voice: unknown voice " + line.voice().get());
            }
            return Optional.empty();
        }
    }

    /**
     * Loads the files against the server's registries, as a reload does: an inline predicate is decoded as it loads, and may
     * name what any registry holds, a block, an item or a biome, say; and a predicate a reply names by id is looked for among
     * the registries' predicates, those of the data packs.
     *
     * @param files the files in pack load order, lowest first
     * @param java the ids registered in Java
     * @param registries the server's registries, as a reload has them
     * @return what the files define, where each item came from, and what went wrong
     */
    public static BarksData load(List<DataFile> files, JavaRegistrations java, HolderLookup.Provider registries) {
        Optional<? extends HolderLookup.RegistryLookup<LootItemCondition>> predicates = registries.lookup(Registries.PREDICATE);
        // Registries without predicates have none to check an id against, so every id passes, as without registries.
        Predicate<Identifier> predicateHeld = id -> predicates.isEmpty()
                || predicates.get().get(ResourceKey.create(Registries.PREDICATE, id)).isPresent();
        return load(files, java, registries.createSerializationContext(JsonOps.INSTANCE), predicateHeld);
    }

    /**
     * Loads the files without the server's registries, for a test of files alone: an inline predicate that names a registry's
     * entries, as most do, is a problem then, and a predicate named by id isn't looked for, as there are none to look in.
     *
     * @param files the files in pack load order, lowest first
     * @param java the ids registered in Java
     * @return what the files define, where each item came from, and what went wrong
     */
    static BarksData load(List<DataFile> files, JavaRegistrations java) {
        return load(files, java, JsonOps.INSTANCE, id -> true);
    }

    /**
     * Loads the files, reading their JSON with these ops.
     *
     * @param predicateHeld whether a predicate id is held, for the replies that name one
     */
    private static BarksData load(List<DataFile> files, JavaRegistrations java, DynamicOps<JsonElement> ops, Predicate<Identifier> predicateHeld) {
        List<String> problems = new ArrayList<>();
        List<String> overrides = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Map<String, Map<Identifier, Provenance>> provenance = new LinkedHashMap<>();
        Map<Identifier, BarkEmotion> emotions = kind(files, ops, DataFile.EMOTION, EmotionFiles::codec, emotion -> Optional.empty(),
                java.emotions(), provenance, overrides, problems);
        // A custom move whose effect isn't registered, is of another kind or doesn't declare a setting the file sets is a
        // problem, and its emotion loads with the fallback in that part. Only the server checks: the codec doesn't, so a
        // client keeps a custom move the server sends it.
        remark(emotions, provenance.get(DataFile.EMOTION), emotion -> EmotionChecks.remarks(emotion, BarkEffects::get), problems,
                problems);
        emotions.replaceAll((id, emotion) -> EmotionChecks.known(emotion, BarkEffects::get));
        javaEmotions(java, emotions.keySet(), problems);
        Map<Identifier, BarkVoice> voices = kind(files, ops, DataFile.VOICE, VoiceFiles::codec, voice -> Optional.empty(),
                java.voices(), provenance, overrides, problems);
        remark(voices, provenance.get(DataFile.VOICE), BarksDataLoader::unknownSound, notes, problems);
        Known known = new Known(union(emotions.keySet(), java.emotions()), union(voices.keySet(), java.voices()));
        Map<String, Bark> lines = new LinkedHashMap<>();
        Map<String, Provenance> lineProvenance = new LinkedHashMap<>();
        lines(files, ops, known, lines, lineProvenance, overrides, problems);
        // Scenes and conversations name emotions and voices, so they load once those are known; nothing registers them in Java.
        Map<Identifier, SceneTemplate> scenes = kind(files, ops, DataFile.SCENE, id -> SceneTemplate.CODEC,
                scene -> TemplateChecks.scene(scene, known), Set.of(), provenance, overrides, problems);
        Map<Identifier, ConversationTemplate> conversations = kind(files, ops, DataFile.CONVERSATION, id -> ConversationTemplate.CODEC,
                conversation -> TemplateChecks.conversation(conversation, known), Set.of(), provenance, overrides, problems);
        // A predicate or condition missing now, in a reply or a check, is a problem, but the conversation still loads: it counts
        // once one is added.
        remark(conversations, provenance.get(DataFile.CONVERSATION), conversation -> TemplateChecks.references(conversation,
                predicateHeld, id -> BarkConditions.get(id).isPresent()), problems, problems);
        // Triggers name conversations and scenes, so they load once those are known. A trigger that plays a file takes its NPC's
        // role and match from the file's roles where it doesn't name them.
        Map<Identifier, TriggerTemplate> triggers = kind(files, ops, DataFile.TRIGGER, id -> TriggerTemplate.CODEC,
                trigger -> TemplateChecks.trigger(trigger, conversations, scenes, known), java.triggers(), provenance, overrides, problems);
        triggers.replaceAll((id, trigger) -> TemplateChecks.withNpc(trigger, conversations, scenes));
        remark(triggers, provenance.get(DataFile.TRIGGER), trigger -> TemplateChecks.references(trigger, predicateHeld,
                id -> BarkConditions.get(id).isPresent()), problems, problems);
        return new BarksData(emotions, voices, lines, lineProvenance, scenes, conversations, triggers, provenance, overrides, notes,
                problems);
    }

    /**
     * Checks the custom moves of each emotion registered in Java that no file overrides, as a file's are, with each problem
     * saying where the emotion is from. Such an emotion keeps its moves: a client falls back where the server's hello doesn't
     * name an effect. The likeliest slip is an effect registered only in a client initializer, which falls back everywhere.
     * The registered emotions are read from {@link BarkEmotions#all()}, not looked up by id, so a file's emotion from the
     * definitions in use isn't taken for one.
     *
     * @param java     the ids registered in Java
     * @param files    the ids of the emotions the files define
     * @param problems where the problems go
     */
    private static void javaEmotions(JavaRegistrations java, Set<Identifier> files, List<String> problems) {
        BarkEmotions.all().stream()
                .filter(emotion -> java.emotions().contains(emotion.id()) && !files.contains(emotion.id()))
                .sorted(Comparator.comparing(BarkEmotion::id))
                .forEach(emotion -> {
                    String from = "registered in Java: emotion " + emotion.id();
                    try {
                        EmotionChecks.remarks(emotion, BarkEffects::get).forEach(remark -> problems.add(from + ": " + remark));
                    } catch (RuntimeException e) {
                        problems.add(from + ": " + failed(e));
                    }
                });
    }

    private static Set<Identifier> union(Set<Identifier> a, Set<Identifier> b) {
        Set<Identifier> all = new HashSet<>(a);
        all.addAll(b);
        return all;
    }

    /**
     * Merges the lines files into one table, in load order: a later key replaces the whole earlier entry. A file's
     * {@code $schema} isn't an entry: it is taken out first ({@link SchemaKey}). A file that isn't an object, or whose
     * {@code $schema} isn't a string, is skipped, and so is each entry with a key the options don't have, a bad option, or an
     * emotion or voice that is nowhere defined. That last check is the second pass, after the emotions and voices of every
     * file are known.
     */
    private static void lines(
            List<DataFile> files,
            DynamicOps<JsonElement> ops,
            Known known,
            Map<String, Bark> lines,
            Map<String, Provenance> lineProvenance,
            List<String> overrides,
            List<String> problems) {
        for (DataFile file : files) {
            if (!file.kind().equals(DataFile.LINE)) {
                continue;
            }
            DataResult<JsonElement> json = SchemaKey.strip(file.json());
            if (json.error().isPresent()) {
                problems.add(at(file) + ": " + json.error().get().message());
                continue;
            }
            if (!(json.getOrThrow() instanceof JsonObject entries)) {
                problems.add(at(file) + ": a lines file is an object of translation keys to line options");
                continue;
            }
            for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                String key = entry.getKey();
                Optional<Bark> settings;
                try {
                    settings = lineEntry(file, ops, key, entry.getValue(), known, problems);
                } catch (RuntimeException e) {
                    problems.add(at(file) + ": " + key + ": " + failed(e));
                    continue;
                }
                if (settings.isEmpty()) {
                    continue;
                }
                Provenance before = lineProvenance.get(key);
                List<String> replaced = new ArrayList<>();
                if (before != null) {
                    replaced.addAll(before.replaced());
                    replaced.add(Provenance.quoted(before.packId()));
                    overrides.add("Data pack " + Provenance.quoted(file.packId()) + " overrides " + DataFile.LINE + " " + key
                            + " (from " + Provenance.quoted(before.packId()) + ")");
                }
                lines.put(key, settings.get());
                lineProvenance.put(key, new Provenance(file.packId(), file.path(), replaced));
            }
        }
    }

    /** Reads one entry of a lines file, or tells why not, as a problem. */
    private static Optional<Bark> lineEntry(DataFile file, DynamicOps<JsonElement> ops, String key, JsonElement json, Known known,
            List<String> problems) {
        if (!(json instanceof JsonObject options)) {
            problems.add(at(file) + ": " + key + ": line options are an object");
            return Optional.empty();
        }
        for (String name : options.keySet()) {
            if (!LineOptions.KEYS.contains(name)) {
                problems.add(at(file) + ": " + key + "." + name + ": unknown key; the keys are "
                        + new TreeSet<>(LineOptions.KEYS).stream().collect(Collectors.joining(", ")));
                return Optional.empty();
            }
        }
        DataResult<LineOptions> parsed = LineOptions.CODEC.codec().parse(ops, options);
        if (parsed.error().isPresent()) {
            problems.add(at(file) + ": " + key + ": " + parsed.error().get().message());
            return Optional.empty();
        }
        LineOptions line = parsed.result().orElseThrow();
        Optional<String> unknown = known.unknownIn(line);
        if (unknown.isPresent()) {
            problems.add(at(file) + ": " + key + "." + unknown.get());
            return Optional.empty();
        }
        Bark.Builder bark = Bark.of(Component.empty());
        line.applyTo(bark);
        return Optional.of(bark.build());
    }

    /** Names a file at the start of its problem line, with its pack (see {@link DataProblems#file}). */
    private static String at(DataFile file) {
        return DataProblems.file(file.path(), file.packId());
    }

    /** The problem for a file or entry that Barks itself failed on, which must never stop the other files loading. */
    private static String failed(RuntimeException e) {
        return "Barks failed to read it, which is a bug: " + e;
    }

    /**
     * A voice may name a sound the server doesn't know, as a resource pack's {@code sounds.json} can add one only players
     * have, so it loads, with a note: a player without that resource pack hears nothing.
     */
    private static List<String> unknownSound(BarkVoice voice) {
        Identifier sound = voice.sound().location();
        return BuiltInRegistries.SOUND_EVENT.containsKey(sound)
                ? List.of()
                : List.of("sound: the server doesn't know the sound " + sound
                        + ", so players hear this voice only if a resource pack defines it");
    }

    /**
     * Adds a line for each remark on the items in use, the last good file of each id, named with that file: what an earlier
     * file of the id said doesn't matter once a later one replaced it. A remark doesn't skip the file.
     *
     * @param items the items of one kind, as {@link #kind} loaded them
     * @param where where each item came from
     * @param find the remarks on an item, each as {@code <field path>: <message>}
     * @param into the list the remarks go to: notes, or problems
     * @param problems the problems, where Barks failing on an item goes
     */
    private static <T> void remark(Map<Identifier, T> items, Map<Identifier, Provenance> where, Function<T, List<String>> find,
            List<String> into, List<String> problems) {
        items.forEach((id, item) -> {
            Provenance from = where.get(id);
            String file = DataProblems.file(from.path(), from.packId());
            try {
                find.apply(item).forEach(remark -> into.add(file + ": " + remark));
            } catch (RuntimeException e) {
                problems.add(file + ": " + failed(e));
            }
        });
    }

    /**
     * Loads the files of one kind: the last good file of an id wins. A {@code $schema} at a file's top is taken out before
     * its codec reads it ({@link SchemaKey}).
     *
     * @param check finds what is wrong with an item that parsed, if anything; such a file is skipped like any broken one
     */
    private static <T> Map<Identifier, T> kind(
            List<DataFile> files,
            DynamicOps<JsonElement> ops,
            String kind,
            Function<Identifier, Codec<T>> codec,
            Function<T, Optional<String>> check,
            Set<Identifier> java,
            Map<String, Map<Identifier, Provenance>> provenance,
            List<String> overrides,
            List<String> problems) {
        Map<Identifier, T> items = new LinkedHashMap<>();
        Map<Identifier, Provenance> where = new LinkedHashMap<>();
        for (DataFile file : files) {
            if (!file.kind().equals(kind)) {
                continue;
            }
            T item;
            try {
                DataResult<T> parsed = SchemaKey.strip(file.json()).flatMap(json -> codec.apply(file.id()).parse(ops, json));
                // DFU makes an error's message only when asked, so it is asked here, inside the catch.
                Optional<String> error = parsed.error().map(DataResult.Error::message);
                if (error.isEmpty()) {
                    error = check.apply(parsed.getOrThrow());
                }
                if (error.isPresent()) {
                    problems.add(at(file) + ": " + error.get());
                    continue;
                }
                item = parsed.getOrThrow();
            } catch (RuntimeException e) {
                problems.add(at(file) + ": " + failed(e));
                continue;
            }
            Provenance before = where.get(file.id());
            List<String> replaced = new ArrayList<>();
            String from = null;
            if (before != null) {
                replaced.addAll(before.replaced());
                from = Provenance.from(before.packId());
                replaced.add(from);
            } else if (java.contains(file.id())) {
                from = Provenance.JAVA_REGISTRATION;
                replaced.add(from);
            }
            if (from != null) {
                overrides.add(Provenance.source(file.packId()) + " overrides " + kind + " " + file.id() + " (from " + from + ")");
            }
            items.put(file.id(), item);
            where.put(file.id(), new Provenance(file.packId(), file.path(), replaced));
        }
        provenance.put(kind, where);
        return items;
    }
}
