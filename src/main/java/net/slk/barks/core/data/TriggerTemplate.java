package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.advancements.predicates.LocationPredicate;
import net.minecraft.resources.Identifier;

/**
 * A trigger file, as it loads: what makes an NPC (or a place, or the world) start a conversation, a scene or some lines. In
 * JSON:
 * <ul>
 * <li>{@code on}: the {@link TriggerOn event}, {@code right_click} by default;</li>
 * <li>{@code who}: {@code {"tag": ..., "type": ...}}, a 0.12 role match, never a player;</li>
 * <li>exactly one of {@code conversation} (an id), {@code scene} (an id) and {@code lines} (a list of {@link TriggerLine},
 * of which one whose checks hold is picked at random);</li>
 * <li>{@code role}: the role the NPC plays in the conversation or scene, which {@code who} defaults from;</li>
 * <li>{@code speaker}: {@code "player"} or a block, point or screen role, for the {@code lines} of a {@code place} or
 * {@code event} trigger with no {@code who};</li>
 * <li>{@code checks}, {@code priority} (0 by default), {@code once}, {@code wait} (a time) and {@code shared} (false by
 * default: counted per NPC);</li>
 * <li>{@code sneak_skips} (true by default) and {@code hand_off} (false by default), for {@code right_click} only;</li>
 * <li>{@code distance}, in blocks: 5 for {@code near} and 16 otherwise, and at most 128;</li>
 * <li>{@code every}, a time, for {@code idle} and no other; {@code place}, a location predicate, for {@code place};
 * {@code advancement} and {@code event}, ids, for those events;</li>
 * <li>{@code enabled}, true by default: a file with {@code "enabled": false} switches off the trigger of its id, and nothing
 * else in it is read.</li>
 * </ul>
 * The codec checks what one file can say alone: that exactly one thing is played, that each key belongs to its event, and that
 * a trigger that never has a player asks nothing of one. The loader checks the rest against the conversations and scenes.
 *
 * @param on the event
 * @param who what the NPC must match, or empty if it has no NPC or the role's match stands for it
 * @param conversation the conversation it plays
 * @param scene the scene it plays
 * @param lines the lines it picks one of
 * @param role the role the NPC plays in the conversation or scene
 * @param speaker who says the lines, for a trigger with no NPC
 * @param checks the checks that must hold
 * @param priority the higher fires first
 * @param once whether it fires once only
 * @param waitTicks how long after it fires before it may again, in ticks
 * @param shared whether {@code once} and {@code wait} are counted for the player alone, not per NPC
 * @param sneakSkips whether a sneaking player's right-click doesn't fire it
 * @param handOff whether the right-click goes on to its usual action as it plays
 * @param distance how far from the player the NPC may be, in blocks: the event's default unless the file says
 * @param every the interval of an {@code idle} trigger, in ticks
 * @param place where a {@code place} trigger fires
 * @param advancement the advancement an {@code advancement} trigger fires on
 * @param event the event an {@code event} trigger fires on
 * @param enabled whether it is switched on
 */
public record TriggerTemplate(
        TriggerOn on, Optional<RoleSpec.Match> who, Optional<Identifier> conversation, Optional<Identifier> scene,
        Optional<List<TriggerLine>> lines, Optional<String> role, Optional<SpeakerSpec> speaker, List<CheckSpec> checks,
        int priority, boolean once, Optional<Long> waitTicks, boolean shared, boolean sneakSkips, boolean handOff,
        double distance, Optional<Long> every, Optional<LocationPredicate> place, Optional<Identifier> advancement,
        Optional<Identifier> event, boolean enabled) {
    /** The keys a trigger file may have, each of which the trigger schema names too. */
    static final Set<String> KEYS = Set.of("on", "who", "conversation", "scene", "lines", "role", "speaker", "checks",
            "priority", "once", "wait", "shared", "sneak_skips", "hand_off", "distance", "every", "place", "advancement", "event",
            "enabled");

    /** The events that are about an NPC, so a trigger on one needs {@code who}, or a {@code role} to take it from. */
    private static final Set<TriggerOn> ABOUT_AN_NPC = Set.of(TriggerOn.RIGHT_CLICK, TriggerOn.NEAR, TriggerOn.HURT, TriggerOn.DEATH,
            TriggerOn.IDLE, TriggerOn.NIGHTFALL, TriggerOn.DAYBREAK, TriggerOn.RAIN_STARTS, TriggerOn.RAIN_STOPS);

    /** What stands for a file that switches a trigger off: nothing else of it is read. */
    private static final TriggerTemplate DISABLED = new TriggerTemplate(TriggerOn.RIGHT_CLICK, Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(), 0, false, Optional.empty(), false,
            true, false, TriggerOn.RIGHT_CLICK.defaultDistance(), Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), false);

    /** {@code who} is a 0.12 role match: a tag, a type, or both. */
    private static final Codec<RoleSpec.Match> MATCH = RoleSpec.CODEC.flatXmap(
            role -> role instanceof RoleSpec.Match match
                    ? DataResult.success(match)
                    : TemplateCodecs.error("", "who is {tag, type}: a block, a point or a screen spot is no NPC"),
            DataResult::success);

    /** The codec, whose errors name the field. */
    public static final Codec<TriggerTemplate> CODEC = TemplateCodecs.readable(switchedOff(TemplateCodecs.object(
            TemplateCodecs.strict(fields(), KEYS), "a trigger")));

    public TriggerTemplate {
        checks = List.copyOf(checks);
        lines = lines.map(List::copyOf);
    }

    /**
     * Tells whether an event is about an NPC, so a trigger on it needs {@code who}, or a role whose match stands for it: as a
     * file is checked, and a trigger built in Java.
     *
     * @param on the event
     * @return true for all but a place, an advancement and an event
     */
    public static boolean isAboutAnNpc(TriggerOn on) {
        return ABOUT_AN_NPC.contains(on);
    }

    /**
     * Tells what plays when the trigger fires.
     *
     * @return true if it plays a conversation or a scene, which need a file's roles filled
     */
    public boolean playsAFile() {
        return conversation.isPresent() || scene.isPresent();
    }

    /**
     * Gives this trigger with its NPC settled, as the loader does once it has the roles of the file it plays.
     *
     * @param who what the NPC must match
     * @param role the role the NPC plays
     * @return a copy with them
     */
    TriggerTemplate withNpc(Optional<RoleSpec.Match> who, Optional<String> role) {
        return new TriggerTemplate(on, who, conversation, scene, lines, role, speaker, checks, priority, once, waitTicks, shared,
                sneakSkips, handOff, distance, every, place, advancement, event, enabled);
    }

    /** The first half of the keys: DFU groups at most sixteen fields. */
    private record Head(TriggerOn on, Optional<RoleSpec.Match> who, Optional<Identifier> conversation, Optional<Identifier> scene,
            Optional<List<TriggerLine>> lines, Optional<String> role, Optional<SpeakerSpec> speaker, List<CheckSpec> checks,
            int priority, boolean once) {}

    /** The second half of the keys. */
    private record Tail(Optional<Long> waitTicks, boolean shared, boolean sneakSkips, boolean handOff, Optional<Double> distance,
            Optional<Long> every, Optional<LocationPredicate> place, Optional<Identifier> advancement, Optional<Identifier> event,
            boolean enabled) {}

    private static MapCodec<TriggerTemplate> fields() {
        MapCodec<Head> head = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.optional("on", TriggerOn.CODEC, TriggerOn.RIGHT_CLICK).forGetter(Head::on),
                        TemplateCodecs.optional("who", MATCH).forGetter(Head::who),
                        TemplateCodecs.optional("conversation", Identifier.CODEC).forGetter(Head::conversation),
                        TemplateCodecs.optional("scene", Identifier.CODEC).forGetter(Head::scene),
                        TemplateCodecs.optional("lines", TemplateCodecs.list(TriggerLine.CODEC, 1, "a trigger's lines need a line"))
                                .forGetter(Head::lines),
                        TemplateCodecs.optional("role", TemplateCodecs.NAME).forGetter(Head::role),
                        TemplateCodecs.optional("speaker", SpeakerSpec.CODEC).forGetter(Head::speaker),
                        TemplateCodecs.optional("checks", CheckSpec.LIST, List.of()).forGetter(Head::checks),
                        TemplateCodecs.optional("priority", Codec.INT, 0).forGetter(Head::priority),
                        TemplateCodecs.optional("once", Codec.BOOL, false).forGetter(Head::once))
                .apply(i, Head::new));
        MapCodec<Tail> tail = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.optional("wait", TimeCodec.CODEC).forGetter(Tail::waitTicks),
                        TemplateCodecs.optional("shared", Codec.BOOL, false).forGetter(Tail::shared),
                        TemplateCodecs.optional("sneak_skips", Codec.BOOL, true).forGetter(Tail::sneakSkips),
                        TemplateCodecs.optional("hand_off", Codec.BOOL, false).forGetter(Tail::handOff),
                        TemplateCodecs.optional("distance", TemplateCodecs.SEARCH_DISTANCE).forGetter(Tail::distance),
                        TemplateCodecs.optional("every", TimeCodec.CODEC).forGetter(Tail::every),
                        TemplateCodecs.optional("place", LocationPredicate.CODEC).forGetter(Tail::place),
                        TemplateCodecs.optional("advancement", Identifier.CODEC).forGetter(Tail::advancement),
                        TemplateCodecs.optional("event", Identifier.CODEC).forGetter(Tail::event),
                        TemplateCodecs.optional("enabled", Codec.BOOL, true).forGetter(Tail::enabled))
                .apply(i, Tail::new));
        return Codec.mapPair(head, tail).flatXmap(
                pair -> valid(join(pair.getFirst(), pair.getSecond())),
                trigger -> DataResult.success(Pair.of(
                        new Head(trigger.on, trigger.who, trigger.conversation, trigger.scene, trigger.lines, trigger.role,
                                trigger.speaker, trigger.checks, trigger.priority, trigger.once),
                        new Tail(trigger.waitTicks, trigger.shared, trigger.sneakSkips, trigger.handOff,
                                Optional.of(trigger.distance), trigger.every, trigger.place, trigger.advancement, trigger.event,
                                trigger.enabled))));
    }

    private static TriggerTemplate join(Head h, Tail t) {
        return new TriggerTemplate(h.on(), h.who(), h.conversation(), h.scene(), h.lines(), h.role(), h.speaker(), h.checks(),
                h.priority(), h.once(), t.waitTicks(), t.shared(), t.sneakSkips(), t.handOff(),
                t.distance().orElse(h.on().defaultDistance()), t.every(), t.place(), t.advancement(), t.event(), t.enabled());
    }

    /** A file with {@code "enabled": false} is read for nothing else. */
    private static Codec<TriggerTemplate> switchedOff(Codec<TriggerTemplate> codec) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<TriggerTemplate, T>> decode(DynamicOps<T> ops, T input) {
                MapLike<T> map = ops.getMap(input).result().orElse(null);
                T enabled = map == null ? null : map.get("enabled");
                if (enabled != null && ops.getBooleanValue(enabled).result().filter(on -> !on).isPresent()) {
                    return DataResult.success(Pair.of(DISABLED, ops.empty()));
                }
                return codec.decode(ops, input);
            }

            @Override
            public <T> DataResult<T> encode(TriggerTemplate input, DynamicOps<T> ops, T prefix) {
                return input.enabled
                        ? codec.encode(input, ops, prefix)
                        : ops.mapBuilder().add("enabled", ops.createBoolean(false)).build(prefix);
            }
        };
    }

    /** What one file can get wrong alone, each as an error naming the key. */
    private static DataResult<TriggerTemplate> valid(TriggerTemplate t) {
        TriggerOn on = t.on;
        String name = on.jsonName();
        record Key(String name, boolean present, TriggerOn owner, String needs) {}
        for (Key key : List.of(
                new Key("every", t.every.isPresent(), TriggerOn.IDLE, "an idle trigger fires every so often, like \"every\": \"30s\""),
                new Key("place", t.place.isPresent(), TriggerOn.PLACE, "a place trigger fires as a player enters a place, a location predicate"),
                new Key("advancement", t.advancement.isPresent(), TriggerOn.ADVANCEMENT, "an advancement trigger fires on an advancement's id"),
                new Key("event", t.event.isPresent(), TriggerOn.EVENT, "an event trigger fires on an event's id, which a mod fires"))) {
            if (on == key.owner() && !key.present()) {
                return TemplateCodecs.error(key.name(), "missing: " + key.needs());
            }
            if (on != key.owner() && key.present()) {
                return TemplateCodecs.error(key.name(), "only " + key.owner().withArticle() + " trigger has " + key.name() + ", not " + name);
            }
        }
        if (t.every.isPresent() && t.every.get() <= 0) {
            return TemplateCodecs.error("every", "an idle trigger's interval must be above zero, or it would fire on every check");
        }
        if (on != TriggerOn.RIGHT_CLICK && t.handOff) {
            return TemplateCodecs.error("hand_off", "only a right_click trigger has a hand-off, not " + name);
        }
        if (on != TriggerOn.RIGHT_CLICK && !t.sneakSkips) {
            return TemplateCodecs.error("sneak_skips", "only a right_click trigger has sneaking, not " + name);
        }
        int plays = (t.conversation.isPresent() ? 1 : 0) + (t.scene.isPresent() ? 1 : 0) + (t.lines.isPresent() ? 1 : 0);
        if (plays != 1) {
            return TemplateCodecs.error("", "a trigger plays exactly one of conversation, scene and lines, not "
                    + (plays == 0 ? "none" : "more than one"));
        }
        if (on == TriggerOn.DEATH && !t.lines.isPresent()) {
            return TemplateCodecs.error(t.conversation.isPresent() ? "conversation" : "scene", "a death trigger plays only lines, said "
                    + "where the NPC died");
        }
        if (!on.mayHavePlayer()) {
            String never = name + " never has a player, so it can't have ";
            if (!t.checks.isEmpty()) {
                return TemplateCodecs.error("checks", never + "checks");
            }
            if (t.once) {
                return TemplateCodecs.error("once", never + "once: that is counted per player");
            }
            if (t.conversation.isPresent()) {
                return TemplateCodecs.error("conversation", never + "a conversation: it plays a scene or lines");
            }
            // A line's checks could never hold, so the line would never be picked.
            List<TriggerLine> lines = t.lines.orElse(List.of());
            for (int i = 0; i < lines.size(); i++) {
                if (!lines.get(i).checks().isEmpty()) {
                    return TemplateCodecs.error("lines[" + i + "].checks", never + "checks on its lines");
                }
            }
        }
        if (t.role.isPresent() && t.lines.isPresent()) {
            return TemplateCodecs.error("role", "lines have no roles to play");
        }
        if (t.speaker.isPresent()) {
            if (!t.lines.isPresent() || (on != TriggerOn.PLACE && on != TriggerOn.EVENT)) {
                return TemplateCodecs.error("speaker", "only the lines of a place or event trigger have a speaker");
            }
            if (t.who.isPresent()) {
                return TemplateCodecs.error("speaker", "a trigger with who has the NPC to speak, so no speaker");
            }
        }
        if (on == TriggerOn.PLACE && t.lines.isPresent() && t.who.isEmpty() && t.speaker.isEmpty()) {
            return TemplateCodecs.error("speaker", "a place trigger's lines need a speaker or who: nothing else could say them");
        }
        if (on == TriggerOn.ADVANCEMENT && t.lines.isPresent() && t.who.isEmpty()) {
            return TemplateCodecs.error("who", "an advancement trigger's lines need who: nothing else could say them");
        }
        if (ABOUT_AN_NPC.contains(on) && t.who.isEmpty() && t.role.isEmpty()) {
            return TemplateCodecs.error("who", on.withArticle() + " trigger is about an NPC: give who, or a role whose match stands for it");
        }
        if (t.who.flatMap(RoleSpec.Match::type).filter(type -> type.equals(Identifier.withDefaultNamespace("player"))).isPresent()) {
            return TemplateCodecs.error("who.type", "a trigger never matches a player, which is who it is for");
        }
        return DataResult.success(t);
    }
}
