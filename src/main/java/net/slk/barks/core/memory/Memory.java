package net.slk.barks.core.memory;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * What Barks remembers of one player, in one memory: the player's shared memory, or one NPC's memory of them. A memory is
 * immutable: each {@code with} method gives a changed copy, or this memory itself when it changes nothing.
 *
 * @param met whether this NPC has talked with the player; the shared memory never has it
 * @param finished the conversations the player reached an end of, by id
 * @param picks the replies the player ever picked, by conversation or scene id, then by moment or waiting step name
 * @param marks the marks set, by id
 * @param fired when each trigger with {@code once} or a {@code wait} last fired, by the trigger's id, in game time: those
 *              read it, and the firings of a trigger with neither aren't kept
 */
public record Memory(boolean met, Set<Identifier> finished, Map<Identifier, Map<String, Set<String>>> picks, Set<Identifier> marks,
        Map<Identifier, Long> fired) {
    /** The memory of a player Barks knows nothing of. */
    public static final Memory EMPTY = new Memory(false, Set.of(), Map.of(), Set.of(), Map.of());

    private static final Codec<Set<Identifier>> IDS = Identifier.CODEC.listOf().xmap(Set::copyOf, List::copyOf);
    private static final Codec<Set<String>> NAMES = Codec.STRING.listOf().xmap(Set::copyOf, List::copyOf);

    /** The codec the attachments save it with. A part that is empty, or false, is left out, so the empty memory is {@code {}}. */
    public static final Codec<Memory> CODEC = RecordCodecBuilder.create(memory -> memory.group(
            Codec.BOOL.optionalFieldOf("met", false).forGetter(Memory::met),
            IDS.optionalFieldOf("finished", Set.of()).forGetter(Memory::finished),
            Codec.unboundedMap(Identifier.CODEC, Codec.unboundedMap(Codec.STRING, NAMES)).optionalFieldOf("picks", Map.of())
                    .forGetter(Memory::picks),
            IDS.optionalFieldOf("marks", Set.of()).forGetter(Memory::marks),
            Codec.unboundedMap(Identifier.CODEC, Codec.LONG).optionalFieldOf("fired", Map.of()).forGetter(Memory::fired))
            .apply(memory, Memory::new));

    /** Copies every part, so no memory shares a set or map that can change. */
    public Memory {
        finished = Set.copyOf(finished);
        Map<Identifier, Map<String, Set<String>>> copied = new HashMap<>();
        picks.forEach((id, moments) -> {
            Map<String, Set<String>> byMoment = new HashMap<>();
            moments.forEach((moment, replies) -> byMoment.put(moment, Set.copyOf(replies)));
            copied.put(id, Map.copyOf(byMoment));
        });
        picks = Map.copyOf(copied);
        marks = Set.copyOf(marks);
        fired = Map.copyOf(fired);
    }

    /**
     * Tells whether the player ever picked a reply.
     *
     * @param id the conversation's or scene's id
     * @param moment the moment's name, or the scene's waiting step's
     * @param reply the reply's id
     * @return true if they picked it at least once
     */
    public boolean picked(Identifier id, String moment, String reply) {
        return picks.getOrDefault(id, Map.of()).getOrDefault(moment, Set.of()).contains(reply);
    }

    /** A copy in which this NPC has met the player. */
    public Memory withMet() {
        return met ? this : new Memory(true, finished, picks, marks, fired);
    }

    /** A copy in which the player has finished this conversation. */
    public Memory withFinished(Identifier conversation) {
        return finished.contains(conversation) ? this : new Memory(met, added(finished, conversation), picks, marks, fired);
    }

    /** A copy in which the player has picked this reply, at this moment or waiting step of this conversation or scene. */
    public Memory withPick(Identifier id, String moment, String reply) {
        if (picked(id, moment, reply)) {
            return this;
        }
        Map<String, Set<String>> moments = new HashMap<>(picks.getOrDefault(id, Map.of()));
        moments.put(moment, added(moments.getOrDefault(moment, Set.of()), reply));
        Map<Identifier, Map<String, Set<String>>> all = new HashMap<>(picks);
        all.put(id, moments);
        return new Memory(met, finished, all, marks, fired);
    }

    /** A copy with this mark set. */
    public Memory withMark(Identifier mark) {
        return marks.contains(mark) ? this : new Memory(met, finished, picks, added(marks, mark), fired);
    }

    /** A copy without this mark. */
    public Memory withoutMark(Identifier mark) {
        if (!marks.contains(mark)) {
            return this;
        }
        Set<Identifier> left = new HashSet<>(marks);
        left.remove(mark);
        return new Memory(met, finished, picks, left, fired);
    }

    /** A copy in which this trigger last fired at this game time. */
    public Memory withFired(Identifier trigger, long time) {
        Long last = fired.get(trigger);
        if (last != null && last == time) {
            return this;
        }
        Map<Identifier, Long> all = new HashMap<>(fired);
        all.put(trigger, time);
        return new Memory(met, finished, picks, marks, all);
    }

    private static <T> Set<T> added(Set<T> set, T element) {
        Set<T> copy = new HashSet<>(set);
        copy.add(element);
        return copy;
    }
}
