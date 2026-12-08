package net.slk.barks.core.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkVoice;

/**
 * Everything the data files define at one moment: an immutable snapshot, which is swapped whole when files reload.
 *
 * @param emotions the emotions the files define
 * @param voices the voices the files define
 * @param lines the line settings by translation key, each a bark with empty text that holds only the options the entry sets
 * @param lineProvenance where each line settings entry came from, by translation key
 * @param scenes the scenes the files define
 * @param conversations the conversations the files define
 * @param triggers the triggers the files define, including those a pack switched off, which the runtime leaves out
 * @param provenance where each item came from, by kind and then id
 * @param overrides a line for each time a file replaced another file's item or a Java registration
 * @param notes a line for each thing worth telling that isn't a problem, such as a voice whose sound the server doesn't know,
 *     which is logged as information each time the data loads
 * @param problems a line for each problem, as {@code <path> (pack "<pack id>"): <field path>: <message>}, or for a live
 *     source's entry as {@code <kind> <id> (live source "<namespace>"): <field path>: <message>} (see {@link DataProblems}): a
 *     file that was skipped, or a predicate or condition a loaded conversation names that nothing holds
 */
public record BarksData(
        Map<Identifier, BarkEmotion> emotions,
        Map<Identifier, BarkVoice> voices,
        Map<String, Bark> lines,
        Map<String, Provenance> lineProvenance,
        Map<Identifier, SceneTemplate> scenes,
        Map<Identifier, ConversationTemplate> conversations,
        Map<Identifier, TriggerTemplate> triggers,
        Map<String, Map<Identifier, Provenance>> provenance,
        List<String> overrides,
        List<String> notes,
        List<String> problems) {
    /** Nothing defined and nothing wrong. */
    public static final BarksData EMPTY = new BarksData(
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(), List.of(), List.of());

    public BarksData {
        emotions = Map.copyOf(emotions);
        voices = Map.copyOf(voices);
        lines = Map.copyOf(lines);
        lineProvenance = Map.copyOf(lineProvenance);
        scenes = Map.copyOf(scenes);
        conversations = Map.copyOf(conversations);
        triggers = Map.copyOf(triggers);
        provenance = Map.copyOf(provenance);
        overrides = List.copyOf(overrides);
        notes = List.copyOf(notes);
        problems = List.copyOf(problems);
    }

    /**
     * Tells where an item came from.
     *
     * @param kind the item's kind, one of the keys of {@link DataFile#FOLDERS}
     * @param id the item's id
     * @return where the file came from, or empty if no file defines the item
     */
    public Optional<Provenance> provenance(String kind, Identifier id) {
        return Optional.ofNullable(provenance.getOrDefault(kind, Map.of()).get(id));
    }

    /**
     * Gives the settings of a line by its translation key.
     *
     * @param key the translation key
     * @return a bark with empty text that holds the options the entry sets, or empty if no file has the key
     */
    public Optional<Bark> lineSettings(String key) {
        return Optional.ofNullable(lines.get(key));
    }

    /**
     * Tells where a line settings entry came from.
     *
     * @param key the translation key
     * @return where the entry's file came from, or empty if no file has the key
     */
    public Optional<Provenance> lineProvenance(String key) {
        return Optional.ofNullable(lineProvenance.get(key));
    }

    /**
     * Gives a scene a file defines.
     *
     * @param id the scene's id
     * @return the scene's template, or empty if no file defines it
     */
    public Optional<SceneTemplate> scene(Identifier id) {
        return Optional.ofNullable(scenes.get(id));
    }

    /**
     * Gives a conversation a file defines.
     *
     * @param id the conversation's id
     * @return the conversation's template, or empty if no file defines it
     */
    public Optional<ConversationTemplate> conversation(Identifier id) {
        return Optional.ofNullable(conversations.get(id));
    }

    /**
     * Gives a trigger a file defines.
     *
     * @param id the trigger's id
     * @return the trigger's template, which may be switched off, or empty if no file defines it
     */
    public Optional<TriggerTemplate> trigger(Identifier id) {
        return Optional.ofNullable(triggers.get(id));
    }

    /**
     * Fills in a line from its translation key's settings, if it is said with a top-level translatable text that a lines
     * file has the key of. The line's own options win; the others come from the file.
     *
     * @param bark the line about to be said
     * @return the line with the settings added; the same bark if its text isn't a translatable text or no file has its key
     */
    public Bark applyLineSettings(Bark bark) {
        if (lines.isEmpty() || !(bark.text().getContents() instanceof TranslatableContents translatable)) {
            return bark;
        }
        Bark settings = lines.get(translatable.getKey());
        return settings == null ? bark : bark.withDefaults(settings);
    }

    /**
     * Adds problems found before the loader saw the files, such as a file that couldn't be read.
     *
     * @param more the problem lines, put before the loader's own
     * @return a snapshot with them added
     */
    public BarksData withProblems(List<String> more) {
        if (more.isEmpty()) {
            return this;
        }
        List<String> all = new ArrayList<>(more);
        all.addAll(problems);
        return new BarksData(emotions, voices, lines, lineProvenance, scenes, conversations, triggers, provenance, overrides, notes, all);
    }
}
