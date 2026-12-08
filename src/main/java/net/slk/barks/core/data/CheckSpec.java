package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.data.ReplySpec.PredicateRef;

/**
 * One check of a file, a test of a player that a trigger, a line, a conversation's start or a reply is given. In JSON it is an
 * object with one key naming its kind:
 * <ul>
 * <li>{@code {"predicate": <id or inline>}} and {@code {"condition": "<id>"}}, as a reply has them;</li>
 * <li>{@code {"holding": "<item id or #tag>"}}, the player's main hand;</li>
 * <li>{@code {"met": true}} or {@code {"met": false}}: whether this NPC has talked with the player;</li>
 * <li>{@code {"finished": "<conversation id>"}};</li>
 * <li>{@code {"picked": {"conversation": "<id>", "moment": "<name>", "reply": "<id>"}}}, or {@code {"scene": "<id>",
 *     "step": "<name>", "reply": "<id>"}} inside {@code picked};</li>
 * <li>{@code {"mark": "<mark id>"}};</li>
 * <li>{@code {"not": <check>}}.</li>
 * </ul>
 * {@code finished}, {@code picked} and {@code mark} also take {@code "shared": true}, for the player's shared memory, and
 * {@code "role": "<name>"}, for the memory of the NPC playing that role. {@code met} takes {@code role}, never {@code shared}.
 * {@link Checks} evaluates them.
 */
public sealed interface CheckSpec {
    /** The codec of one check. */
    Codec<CheckSpec> CODEC = TemplateCodecs.object(CheckCodecs.fields(), "a check");

    /** The codec of a list of checks, which hold when every one does. */
    Codec<List<CheckSpec>> LIST = TemplateCodecs.list(CODEC);

    /**
     * This check and the checks inside it, for walking a {@link Not}.
     *
     * @return the check, then those it holds, depth first
     */
    default Stream<CheckSpec> flatten() {
        return Stream.of(this);
    }

    /**
     * A Minecraft predicate, by id or written inline.
     *
     * @param predicate the predicate
     */
    record Predicate(PredicateRef predicate) implements CheckSpec {}

    /**
     * A check a mod registered in {@code BarkConditions}.
     *
     * @param condition its id
     */
    record Condition(Identifier condition) implements CheckSpec {}

    /**
     * What the player holds in their main hand.
     *
     * @param itemOrTag an item's id, or a tag's
     * @param tag whether it is a tag
     */
    record Holding(Identifier itemOrTag, boolean tag) implements CheckSpec {}

    /**
     * Whether an NPC has talked with the player.
     *
     * @param expected whether the check holds for an NPC that has
     * @param role the role whose NPC it is, or empty for this one
     */
    record Met(boolean expected, Optional<String> role) implements CheckSpec {}

    /**
     * Whether the player finished a conversation.
     *
     * @param conversation its id
     * @param shared whether to read the player's shared memory
     * @param role the role whose NPC's memory to read, or empty for this one
     */
    record Finished(Identifier conversation, boolean shared, Optional<String> role) implements CheckSpec {}

    /**
     * Whether the player ever picked a reply.
     *
     * @param source the conversation's or scene's id
     * @param scene whether the source is a scene
     * @param at the moment's name, or the scene's step
     * @param reply the reply's id
     * @param shared whether to read the player's shared memory
     * @param role the role whose NPC's memory to read, or empty for this one
     */
    record Picked(Identifier source, boolean scene, String at, String reply, boolean shared, Optional<String> role)
            implements CheckSpec {}

    /**
     * Whether a mark is set.
     *
     * @param mark the mark's id
     * @param shared whether to read the player's shared memory
     * @param role the role whose NPC's memory to read, or empty for this one
     */
    record Mark(Identifier mark, boolean shared, Optional<String> role) implements CheckSpec {}

    /**
     * Holds when the check inside doesn't.
     *
     * @param check the check
     */
    record Not(CheckSpec check) implements CheckSpec {
        @Override
        public Stream<CheckSpec> flatten() {
            return Stream.concat(Stream.of(this), check.flatten());
        }
    }
}
