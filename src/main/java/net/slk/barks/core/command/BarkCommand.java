package net.slk.barks.core.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.ComponentArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkVoice;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.Barks;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.Provenance;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.memory.Memory;
import net.slk.barks.core.memory.MemoryScope;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.trigger.TriggerIndex;
import net.slk.barks.core.trigger.TriggerRule;
import net.slk.barks.core.trigger.Triggers;
import org.jspecify.annotations.Nullable;

/**
 * The {@code /bark} commands, for datapacks and maps. All need permission level 2, except {@code reply}.
 *
 * <p>{@code /bark say <targets> <text> [options]} makes every target entity say the text, which is a text component
 * as in {@code /tellraw}. {@code options} is an SNBT compound with these keys, all optional; an unknown key or an
 * invalid value fails the command, and every target is checked before any of them speaks.
 *
 * <table class="striped">
 * <caption>The options of /bark say</caption>
 * <tr><th>Key</th><th>Value</th><th>Meaning</th></tr>
 * <tr><td>{@code shape}</td><td>string: speech, thought, shout or whisper</td><td>the bubble shape</td></tr>
 * <tr><td>{@code emotion}</td><td>string id of a registered emotion</td><td>the emotion</td></tr>
 * <tr><td>{@code voice}</td><td>string id of a registered voice</td><td>the typing voice</td></tr>
 * <tr><td>{@code duration}</td><td>number of ticks</td><td>a fixed hold time</td></tr>
 * <tr><td>{@code thinking}</td><td>number of ticks</td><td>the thinking pause before the text</td></tr>
 * <tr><td>{@code typing_speed}</td><td>number, characters per second</td><td>the typing speed</td></tr>
 * <tr><td>{@code interrupt}</td><td>number, 0 for off, anything else for on</td><td>interrupt the speaker's lines</td></tr>
 * <tr><td>{@code chat}</td><td>number, 0 for off, anything else for on</td><td>also put the line in chat</td></tr>
 * <tr><td>{@code speaker_name}</td><td>string</td><td>the name used in chat</td></tr>
 * <tr><td>{@code tint}</td><td>an int, or a string {@code "#RRGGBB"}</td><td>the bubble fill colour</td></tr>
 * <tr><td>{@code skin}</td><td>string id</td><td>the skin the line asks for</td></tr>
 * <tr><td>{@code range}</td><td>number of blocks</td><td>overrides the shape's range</td></tr>
 * </table>
 *
 * <p>{@code /bark reply <set> <index>} is open to every player, as the click on a reply in chat runs it (see
 * {@code ChatFallback.replies}): it asks to pick that reply, and the server decides. All the other subcommands need level 2.
 *
 * <p>{@code /bark stop <targets>} stops the targets' lines and clears their queues.
 *
 * <p>{@code /bark talk <conversation> <player> [roles]} starts a data file's conversation with the player, and
 * {@code /bark play <scene> at <pos> [roles]} and {@code /bark play <scene> near <player> [roles]} play a data file's scene
 * at a place in the source's level or near a player. {@code roles} is an SNBT compound of role names to entity selectors,
 * like {@code {sensei: "@e[tag=dojo_sensei,limit=1]"}}, each of which must match exactly one entity, which plays that role;
 * the other roles are filled as the file says. Starting answers which file started, and for whom or where; not starting
 * answers why, as a failure (see {@link Barks#talk(Identifier, ServerPlayer, Map)}).
 *
 * <p>{@code /bark sayblock <pos> <text> [options]} and {@code /bark saypoint <pos> <text> [options]} make a block or a
 * point in the command source's level speak, with the same text and options. The text is resolved against the source.
 * {@code /bark stopblock <pos>} and {@code /bark stoppoint <pos>} stop their lines and clear their queues. A point is
 * the exact position given, so {@code stoppoint} stops only a line said at that same position.
 *
 * <p>Triggers and memory, where each {@code <npc>} is an entity selector that must match one entity:
 * <ul>
 *   <li>{@code /bark fire <event> <player> [<npc>]} fires an event for the player, as {@code BarkTriggers.fire} does, and
 *       answers whether something played, as a failure if nothing did;</li>
 *   <li>{@code /bark memory <player> [<npc>]} shows the NPC's memory of the player, or with none the player's shared memory:
 *       met (an NPC's alone), finished, picks, marks, and when each trigger with {@code once} or a {@code wait} last fired,
 *       in game time, as only those are remembered;</li>
 *   <li>{@code /bark memory <player> clear shared} and {@code /bark memory <player> clear npc <npc>} empty one;</li>
 *   <li>{@code /bark mark set|clear <player> <mark> [shared|<npc>]} sets or clears a mark in the player's shared memory, with
 *       {@code shared} or nothing, or in the NPC's memory of them. The word {@code shared} is always that word, never read
 *       as a player's name;</li>
 *   <li>{@code /bark triggers <npc> [<player>]} lists the triggers about the NPC, with each one's event and priority, and
 *       whether it would fire now for the player, the source's own unless named, or the first reason it wouldn't.</li>
 * </ul>
 * A player has no memory of their own. Named as the NPC, {@code /bark memory} shows the shared memory and says so, but
 * {@code clear npc} and a mark refuse a player and change nothing, as the shared memory is named with {@code shared}.
 */
public final class BarkCommand {
    private static final DynamicCommandExceptionType UNKNOWN_OPTION = new DynamicCommandExceptionType(
            key -> Component.translatable("commands.barks.option.unknown", key));
    private static final DynamicCommandExceptionType UNKNOWN_ITEM = new DynamicCommandExceptionType(
            what -> Component.translatableWithFallback("commands.barks.info.unknown", "Barks has no %s", what));
    private static final Dynamic2CommandExceptionType INVALID_OPTION = new Dynamic2CommandExceptionType(
            (key, why) -> Component.translatable("commands.barks.option.invalid", key, why));
    private static final DynamicCommandExceptionType ROLE_NOT_A_SELECTOR = new DynamicCommandExceptionType(
            role -> Component.translatableWithFallback("commands.barks.start.role.selector",
                    "The role %s needs an entity selector, like \"@e[tag=guard,limit=1]\"", role));
    private static final DynamicCommandExceptionType NPC_IS_PLAYER = new DynamicCommandExceptionType(
            name -> Component.translatableWithFallback("commands.barks.memory.npc_is_player", "%s is a player; use shared", name));
    private static final Dynamic2CommandExceptionType ROLE_NOT_ONE = new Dynamic2CommandExceptionType(
            (role, count) -> Component.translatableWithFallback("commands.barks.start.role.count",
                    "The selector for %s matches %s entities, but a role needs exactly one", role, count));

    /**
     * What {@code /bark info} can tell about: for each kind, the ids the data files define now and the ids registered in
     * Java. A later release adds its kinds here.
     */
    private record Info(Function<BarksData, Set<Identifier>> defined, Supplier<Set<Identifier>> registered) {}

    private static final Map<String, Info> INFO = infoKinds();

    private static Map<String, Info> infoKinds() {
        Map<String, Info> kinds = new LinkedHashMap<>();
        kinds.put(DataFile.EMOTION, new Info(data -> data.emotions().keySet(), () -> BarkEmotions.all().stream().map(BarkEmotion::id).collect(Collectors.toSet())));
        kinds.put(DataFile.VOICE, new Info(data -> data.voices().keySet(), () -> BarkVoices.all().stream().map(BarkVoice::id).collect(Collectors.toSet())));
        // Scenes and conversations come only from files: one built in Java has no id.
        kinds.put(DataFile.SCENE, new Info(data -> data.scenes().keySet(), Set::of));
        kinds.put(DataFile.CONVERSATION, new Info(data -> data.conversations().keySet(), Set::of));
        kinds.put(DataFile.TRIGGER, new Info(data -> data.triggers().keySet(), () -> TriggerIndex.registered().keySet()));
        return kinds;
    }

    private BarkCommand() {
    }

    /**
     * Registers {@code /bark} on a dispatcher.
     *
     * @param dispatcher the dispatcher
     */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> info = Commands.literal("info")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS));
        INFO.forEach((kind, source) -> info.then(Commands.literal(kind)
                .then(Commands.argument("id", IdentifierArgument.id())
                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(known(source), builder)))
                        .executes(ctx -> info(ctx, kind, IdentifierArgument.getId(ctx, "id"))))));
        info.then(Commands.literal(DataFile.LINE)
                .then(Commands.argument("key", StringArgument.string())
                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(Definitions.current().lines().keySet(), builder)))
                        .executes(ctx -> infoLine(ctx, StringArgument.getString(ctx, "key")))));
        dispatcher.register(Commands.literal("bark")
                .then(info)
                // Open to every source, as a node may only ask for a permission: one that isn't a player is refused when it
                // runs it (getPlayerOrException).
                .then(Commands.literal("reply")
                        .then(Commands.argument("set", IntegerArgument.integer())
                                .then(Commands.argument("index", IntegerArgument.integer())
                                        .executes(BarkCommand::reply))))
                .then(Commands.literal("say")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("text", ComponentArgument.textComponent())
                                        .executes(ctx -> say(ctx, new CompoundTag()))
                                        .then(Commands.argument("options", CompoundTagArgument.compoundTag())
                                                .executes(ctx -> say(ctx, CompoundTagArgument.getCompoundTag(ctx, "options")))))))
                .then(Commands.literal("stop")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(BarkCommand::stop)))
                .then(Commands.literal("talk")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("conversation", IdentifierArgument.id())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(
                                        Definitions.current().conversations().keySet(), builder)))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> talk(ctx, new CompoundTag()))
                                        .then(Commands.argument("roles", CompoundTagArgument.compoundTag())
                                                .executes(ctx -> talk(ctx, CompoundTagArgument.getCompoundTag(ctx, "roles")))))))
                .then(Commands.literal("play")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("scene", IdentifierArgument.id())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(Definitions.current().scenes().keySet(), builder)))
                                .then(Commands.literal("at")
                                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                                .executes(ctx -> playAt(ctx, new CompoundTag()))
                                                .then(Commands.argument("roles", CompoundTagArgument.compoundTag())
                                                        .executes(ctx -> playAt(ctx, CompoundTagArgument.getCompoundTag(ctx, "roles"))))))
                                .then(Commands.literal("near")
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(ctx -> playNear(ctx, new CompoundTag()))
                                                .then(Commands.argument("roles", CompoundTagArgument.compoundTag())
                                                        .executes(ctx -> playNear(ctx, CompoundTagArgument.getCompoundTag(ctx, "roles"))))))))
                .then(Commands.literal("sayblock")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("text", ComponentArgument.textComponent())
                                        .executes(ctx -> sayAt(ctx, loadedBlockSpeaker(ctx), new CompoundTag()))
                                        .then(Commands.argument("options", CompoundTagArgument.compoundTag())
                                                .executes(ctx -> sayAt(ctx, loadedBlockSpeaker(ctx),
                                                        CompoundTagArgument.getCompoundTag(ctx, "options")))))))
                .then(Commands.literal("saypoint")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                .then(Commands.argument("text", ComponentArgument.textComponent())
                                        .executes(ctx -> sayAt(ctx, pointSpeaker(ctx), new CompoundTag()))
                                        .then(Commands.argument("options", CompoundTagArgument.compoundTag())
                                                .executes(ctx -> sayAt(ctx, pointSpeaker(ctx),
                                                        CompoundTagArgument.getCompoundTag(ctx, "options")))))))
                .then(Commands.literal("stopblock")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> stopAt(ctx, blockSpeaker(ctx)))))
                .then(Commands.literal("stoppoint")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                .executes(ctx -> stopAt(ctx, pointSpeaker(ctx)))))
                .then(Commands.literal("fire")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("event", IdentifierArgument.id())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggestResource(events(), builder)))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> fire(ctx, null))
                                        .then(Commands.argument("npc", EntityArgument.entity())
                                                .executes(ctx -> fire(ctx, EntityArgument.getEntity(ctx, "npc")))))))
                .then(Commands.literal("memory")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> showMemory(ctx, null))
                                .then(Commands.literal("clear")
                                        .then(Commands.literal("shared")
                                                .executes(ctx -> clearMemory(ctx, null)))
                                        .then(Commands.literal("npc")
                                                .then(Commands.argument("npc", EntityArgument.entity())
                                                        .executes(ctx -> clearMemory(ctx, EntityArgument.getEntity(ctx, "npc"))))))
                                .then(Commands.argument("npc", EntityArgument.entity())
                                        .executes(ctx -> showMemory(ctx, EntityArgument.getEntity(ctx, "npc"))))))
                .then(Commands.literal("mark")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(markCommand("set", true))
                        .then(markCommand("clear", false)))
                .then(Commands.literal("triggers")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("npc", EntityArgument.entity())
                                .executes(ctx -> triggers(ctx, ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> triggers(ctx, EntityArgument.getPlayer(ctx, "player")))))));
    }

    /**
     * {@code /bark mark set|clear <player> <mark> [shared|<npc>]}. Brigadier takes a word that matches a literal as that
     * literal, so {@code shared} always means the shared memory.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> markCommand(String name, boolean set) {
        return Commands.literal(name)
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("mark", IdentifierArgument.id())
                                .executes(ctx -> mark(ctx, set, null))
                                .then(Commands.literal("shared")
                                        .executes(ctx -> mark(ctx, set, null)))
                                .then(Commands.argument("npc", EntityArgument.entity())
                                        .executes(ctx -> mark(ctx, set, EntityArgument.getEntity(ctx, "npc"))))));
    }

    /** Barks' triggers, which the commands fire and explain. */
    private static Triggers triggers() {
        if (BarkServices.get() instanceof BarkEngine engine) {
            return engine.triggers();
        }
        throw new IllegalStateException("Barks' engine isn't running, so it has no triggers");
    }

    /** The events the triggers wait for now, to suggest. */
    private static Set<Identifier> events() {
        return triggers().currentIndex().ofKind(TriggerOn.EVENT).stream().flatMap(rule -> rule.event().stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** {@code /bark fire <event> <player> [<npc>]}: fires an event, and says whether something played, as a failure if not. */
    private static int fire(CommandContext<CommandSourceStack> ctx, @Nullable Entity npc) throws CommandSyntaxException {
        Identifier event = IdentifierArgument.getId(ctx, "event");
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        String id = event.toString();
        if (triggers().fireEvent(event, player, npc)) {
            ctx.getSource().sendSuccess(() -> Component.translatableWithFallback("commands.barks.fire.played", "The event %s played for %s",
                    id, name(player)), true);
            return 1;
        }
        ctx.getSource().sendFailure(Component.translatableWithFallback("commands.barks.fire.nothing", "The event %s played nothing for %s",
                id, name(player)));
        return 0;
    }

    /** The memory a command names: the NPC's of the player, or the player's shared one with no NPC, or a player as the NPC. */
    private static MemoryScope memory(ServerPlayer player, @Nullable Entity npc) {
        return npc == null ? MemoryScope.shared(player) : MemoryScope.of(BarkSpeaker.of(npc), player);
    }

    /** {@code /bark memory <player> [<npc>]}: shows a memory, a line for its title and one for each of its parts. */
    private static int showMemory(CommandContext<CommandSourceStack> ctx, @Nullable Entity npc) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        MemoryScope scope = memory(player, npc);
        Memory memory = scope.read();
        Entity of = scope.npc();
        List<String> picks = new ArrayList<>();
        memory.picks().forEach((id, moments) -> moments.forEach((moment, replies) -> picks.add(id + " " + moment + ": "
                + replies.stream().sorted().collect(Collectors.joining(", ")))));
        List<Component> lines = new ArrayList<>();
        lines.add(of == null ? Component.translatableWithFallback("commands.barks.memory.shared", "%s's shared memory:", name(player))
                : Component.translatableWithFallback("commands.barks.memory.npc", "%s's memory of %s:", name(of), name(player)));
        if (of != null) { // the shared memory never has met
            lines.add(memory.met() ? Component.translatableWithFallback("commands.barks.memory.met", "Met: yes")
                    : Component.translatableWithFallback("commands.barks.memory.not_met", "Met: no"));
        }
        lines.add(Component.translatableWithFallback("commands.barks.memory.finished", "Finished: %s",
                listed(memory.finished().stream().map(Identifier::toString).toList(), ", ")));
        lines.add(Component.translatableWithFallback("commands.barks.memory.picks", "Picks: %s", listed(picks, "; ")));
        lines.add(Component.translatableWithFallback("commands.barks.memory.marks", "Marks: %s",
                listed(memory.marks().stream().map(Identifier::toString).toList(), ", ")));
        lines.add(Component.translatableWithFallback("commands.barks.memory.fired", "Fired: %s", fired(memory)));
        lines.forEach(line -> ctx.getSource().sendSuccess(() -> line, false));
        return 1;
    }

    /** Some parts of a memory, sorted and joined, or "none". */
    private static Component listed(List<String> parts, String between) {
        return parts.isEmpty() ? none() : Component.literal(parts.stream().sorted().collect(Collectors.joining(between)));
    }

    /**
     * The triggers a memory has seen fire, which are those with {@code once} or a {@code wait}, sorted by id, each with the
     * game time it last fired; or "none".
     */
    private static Component fired(Memory memory) {
        List<Identifier> ids = memory.fired().keySet().stream().sorted(Comparator.comparing(Identifier::toString)).toList();
        if (ids.isEmpty()) {
            return none();
        }
        MutableComponent all = Component.empty();
        for (Identifier id : ids) {
            if (!all.getSiblings().isEmpty()) {
                all.append(", ");
            }
            all.append(Component.translatableWithFallback("commands.barks.memory.fired.at", "%s at tick %s", id.toString(),
                    String.valueOf(memory.fired().get(id))));
        }
        return all;
    }

    /** What a part of a memory with nothing in it shows. */
    private static Component none() {
        return Component.translatableWithFallback("commands.barks.memory.none", "none");
    }

    /** {@code /bark memory <player> clear shared|npc <npc>}: empties a memory. A player as the NPC is refused. */
    private static int clearMemory(CommandContext<CommandSourceStack> ctx, @Nullable Entity npc) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        refusePlayer(npc);
        MemoryScope scope = memory(player, npc);
        scope.update(memory -> Memory.EMPTY);
        Entity of = scope.npc();
        Component cleared = of == null
                ? Component.translatableWithFallback("commands.barks.memory.clear.shared", "Cleared %s's shared memory", name(player))
                : Component.translatableWithFallback("commands.barks.memory.clear.npc", "Cleared %s's memory of %s", name(of), name(player));
        ctx.getSource().sendSuccess(() -> cleared, true);
        return 1;
    }

    /**
     * Refuses a player as the NPC whose memory a change is to: a player has none of their own, and changing the shared memory
     * instead would surprise.
     */
    private static void refusePlayer(@Nullable Entity npc) throws CommandSyntaxException {
        if (npc instanceof Player) {
            throw NPC_IS_PLAYER.create(name(npc));
        }
    }

    /** {@code /bark mark set|clear <player> <mark> [shared|<npc>]}: sets or clears a mark. A player as the NPC is refused. */
    private static int mark(CommandContext<CommandSourceStack> ctx, boolean set, @Nullable Entity npc) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        refusePlayer(npc);
        Identifier mark = IdentifierArgument.getId(ctx, "mark");
        MemoryScope scope = memory(player, npc);
        scope.update(memory -> set ? memory.withMark(mark) : memory.withoutMark(mark));
        Entity of = scope.npc();
        String id = mark.toString();
        Component done;
        if (of == null) {
            done = set ? Component.translatableWithFallback("commands.barks.mark.set.shared", "Set the mark %s in %s's shared memory", id,
                    name(player))
                    : Component.translatableWithFallback("commands.barks.mark.clear.shared", "Cleared the mark %s from %s's shared memory",
                            id, name(player));
        } else {
            done = set ? Component.translatableWithFallback("commands.barks.mark.set.npc", "Set the mark %s in %s's memory of %s", id,
                    name(of), name(player))
                    : Component.translatableWithFallback("commands.barks.mark.clear.npc", "Cleared the mark %s from %s's memory of %s",
                            id, name(of), name(player));
        }
        ctx.getSource().sendSuccess(() -> done, true);
        return 1;
    }

    /**
     * {@code /bark triggers <npc> [<player>]}: lists the triggers about the NPC, by event and each event's in the order they
     * are tried, and whether each would fire now for the player, or the first reason it wouldn't (see {@link Triggers#whyNot}).
     * A trigger whose event never has a player is asked with none, as its event tries it.
     */
    private static int triggers(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException {
        Entity npc = EntityArgument.getEntity(ctx, "npc");
        Triggers triggers = triggers();
        TriggerIndex index = triggers.currentIndex();
        List<Component> lines = new ArrayList<>();
        for (TriggerOn on : TriggerOn.values()) {
            for (TriggerRule rule : index.forNpc(on, npc)) {
                Component now = triggers.whyNot(rule, on.mayHavePlayer() ? player : null, npc)
                        .orElseGet(() -> Component.translatableWithFallback("commands.barks.triggers.can_fire", "can fire now"));
                lines.add(Component.translatableWithFallback("commands.barks.triggers.trigger", "%s, on %s, priority %s: %s",
                        rule.id().toString(), on.jsonName(), String.valueOf(rule.priority()), now));
            }
        }
        Component title = lines.isEmpty() ? Component.translatableWithFallback("commands.barks.triggers.none", "No trigger is about %s", name(npc))
                : Component.translatableWithFallback("commands.barks.triggers.of", "Triggers about %s, for %s:", name(npc), name(player));
        ctx.getSource().sendSuccess(() -> title, false);
        lines.forEach(line -> ctx.getSource().sendSuccess(() -> line, false));
        return lines.size();
    }

    /** An entity's name, as the answers give it. */
    private static String name(Entity entity) {
        return entity.getName().getString();
    }

    /** What a pick's result is answered with in chat: nothing for an accepted pick, else a gray line saying why not. */
    public static Optional<Component> answer(PickResult result) {
        return switch (result) {
            case ACCEPTED -> Optional.empty();
            case CLOSED -> Optional.of(Component.translatableWithFallback("barks.reply.closed", "Those replies have closed.")
                    .withStyle(ChatFormatting.GRAY));
            case REFUSED -> Optional.of(Component.translatableWithFallback("barks.reply.refused", "That reply isn't yours to pick.")
                    .withStyle(ChatFormatting.GRAY));
            case WITHDRAWN -> Optional.of(Component.translatableWithFallback("barks.reply.withdrawn", "That answer isn't open any more.")
                    .withStyle(ChatFormatting.GRAY));
        };
    }

    /** {@code /bark talk <conversation> <player> [roles]}: starts a data file's conversation with the player. */
    private static int talk(CommandContext<CommandSourceStack> ctx, CompoundTag roles) throws CommandSyntaxException {
        Identifier id = IdentifierArgument.getId(ctx, "conversation");
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        BarkStart<BarkConversationHandle> start = Barks.talk(id, player, roles(ctx, roles));
        return answer(ctx, start, () -> Component.translatableWithFallback("commands.barks.start.for", "Started %s for %s", id.toString(),
                player.getName().getString()));
    }

    /** {@code /bark play <scene> at <pos> [roles]}: plays a data file's scene at a place in the source's level. */
    private static int playAt(CommandContext<CommandSourceStack> ctx, CompoundTag roles) throws CommandSyntaxException {
        Identifier id = IdentifierArgument.getId(ctx, "scene");
        Vec3 at = Vec3Argument.getVec3(ctx, "pos");
        BarkStart<BarkSceneHandle> start = Barks.play(id, ctx.getSource().getLevel(), at, roles(ctx, roles));
        return answer(ctx, start, () -> Component.translatableWithFallback("commands.barks.start.at", "Started %s at %s", id.toString(),
                String.format(Locale.ROOT, "%.1f, %.1f, %.1f", at.x, at.y, at.z)));
    }

    /** {@code /bark play <scene> near <player> [roles]}: plays a data file's scene near a player. */
    private static int playNear(CommandContext<CommandSourceStack> ctx, CompoundTag roles) throws CommandSyntaxException {
        Identifier id = IdentifierArgument.getId(ctx, "scene");
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        BarkStart<BarkSceneHandle> start = Barks.play(id, player, roles(ctx, roles));
        return answer(ctx, start, () -> Component.translatableWithFallback("commands.barks.start.for", "Started %s for %s", id.toString(),
                player.getName().getString()));
    }

    /**
     * Reads the roles a start names: each an entity selector, run from the command's source, that matches exactly one entity.
     * Every selector is checked before anything starts.
     */
    private static Map<String, BarkSpeaker> roles(CommandContext<CommandSourceStack> ctx, CompoundTag roles) throws CommandSyntaxException {
        Map<String, BarkSpeaker> named = new LinkedHashMap<>();
        for (String role : roles.keySet()) {
            if (!(roles.get(role) instanceof StringTag text)) {
                throw ROLE_NOT_A_SELECTOR.create(role);
            }
            StringReader reader = new StringReader(text.value());
            EntitySelector selector = EntityArgument.entities().parse(reader, ParseContext.of(ctx.getSource()));
            if (reader.canRead()) {
                throw ROLE_NOT_A_SELECTOR.create(role);
            }
            List<? extends Entity> found = selector.findEntities(ctx.getSource());
            if (found.size() != 1) {
                throw ROLE_NOT_ONE.create(role, found.size());
            }
            named.put(role, BarkSpeaker.of(found.getFirst()));
        }
        return named;
    }

    /** Answers a start: which file started, as a success, or why it didn't, as a failure. */
    private static int answer(CommandContext<CommandSourceStack> ctx, BarkStart<?> start, Supplier<Component> started) {
        if (start.started()) {
            ctx.getSource().sendSuccess(started, true);
            return 1;
        }
        ctx.getSource().sendFailure(start.problem().orElseThrow());
        return 0;
    }

    /** {@code /bark reply <set> <index>}, which a click on a chat reply runs: it asks the engine for the pick. */
    private static int reply(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        PickResult result = BarkServices.get().pickReply(player, IntegerArgument.getInteger(ctx, "set"),
                IntegerArgument.getInteger(ctx, "index"), true);
        answer(result).ifPresent(message -> ctx.getSource().sendSuccess(() -> message, false));
        return result == PickResult.ACCEPTED ? 1 : 0;
    }

    /** The ids of a kind that are worth suggesting: the defined ones and the registered ones. */
    private static Set<Identifier> known(Info source) {
        Set<Identifier> ids = new LinkedHashSet<>(source.defined().apply(Definitions.current()));
        ids.addAll(source.registered().get());
        return ids;
    }

    /** {@code /bark info <kind> <id>}: says where the item came from and what it replaced. */
    private static int info(CommandContext<CommandSourceStack> ctx, String kind, Identifier id) throws CommandSyntaxException {
        Info source = INFO.get(kind);
        BarksData data = Definitions.current();
        Optional<Provenance> from = data.provenance(kind, id);
        List<Component> lines = new ArrayList<>();
        if (from.isPresent() && source.defined().apply(data).contains(id)) {
            Provenance where = from.get();
            lines.add(cameFrom(kind, id.toString(), where));
            if (!where.replaced().isEmpty()) {
                lines.add(Component.translatableWithFallback("commands.barks.info.replaced", "It replaced: %s",
                        String.join(", ", where.replaced())));
            }
        } else if (source.registered().get().contains(id)) {
            lines.add(Component.translatableWithFallback("commands.barks.info.java", "The %s %s was registered in Java",
                    kind, id.toString()));
        } else {
            throw UNKNOWN_ITEM.create(kind + " " + id);
        }
        lines.forEach(line -> ctx.getSource().sendSuccess(() -> line, false));
        return 1;
    }

    /** {@code /bark info line <key>}: says where the line's settings came from and what they replaced. */
    private static int infoLine(CommandContext<CommandSourceStack> ctx, String key) throws CommandSyntaxException {
        Provenance where = Definitions.current().lineProvenance(key).orElseThrow(() -> UNKNOWN_ITEM.create(DataFile.LINE + " " + key));
        ctx.getSource().sendSuccess(() -> cameFrom(DataFile.LINE, key, where), false);
        if (!where.replaced().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.translatableWithFallback("commands.barks.info.replaced", "It replaced: %s",
                    String.join(", ", where.replaced())), false);
        }
        return 1;
    }

    /** What {@code /bark info} says first of a defined item: the pack and file it came from, or the live source that put it. */
    private static Component cameFrom(String kind, String name, Provenance where) {
        if (Provenance.isLive(where.packId())) {
            return Component.translatableWithFallback("commands.barks.info.live", "The %s %s comes from the live source \"%s\"",
                    kind, name, Provenance.liveNamespace(where.packId()));
        }
        return Component.translatableWithFallback("commands.barks.info.file", "The %s %s comes from data pack \"%s\", file %s",
                kind, name, where.packId(), where.path());
    }

    private static BarkSpeaker blockSpeaker(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        return BarkSpeaker.atBlock(ctx.getSource().getLevel(), pos);
    }

    /** For {@code sayblock}: a position outside the world or not loaded fails as it does for {@code /setblock}. */
    private static BarkSpeaker loadedBlockSpeaker(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        return BarkSpeaker.atBlock(ctx.getSource().getLevel(), pos);
    }

    private static BarkSpeaker pointSpeaker(CommandContext<CommandSourceStack> ctx) {
        return BarkSpeaker.at(ctx.getSource().getLevel(), Vec3Argument.getVec3(ctx, "pos"));
    }

    private static int sayAt(CommandContext<CommandSourceStack> ctx, BarkSpeaker speaker, CompoundTag options)
            throws CommandSyntaxException {
        Component text = ComponentArgument.getResolvedComponent(ctx, "text");
        Bark bark;
        try {
            bark = applyOptions(Bark.of(text), options).build();
        } catch (IllegalArgumentException e) {
            throw INVALID_OPTION.create("options", e.getMessage());
        }
        Barks.say(speaker, bark);
        ctx.getSource().sendSuccess(() -> Component.translatable("commands.barks.say.place.success"), true);
        return 1;
    }

    private static int stopAt(CommandContext<CommandSourceStack> ctx, BarkSpeaker speaker) {
        Barks.stop(speaker);
        ctx.getSource().sendSuccess(() -> Component.translatable("commands.barks.stop.place.success"), true);
        return 1;
    }

    private static int say(CommandContext<CommandSourceStack> ctx, CompoundTag options) throws CommandSyntaxException {
        Collection<? extends Entity> targets = EntityArgument.getEntities(ctx, "targets");
        // Pass 1 prepares every line, so a failure leaves nobody speaking; pass 2 only speaks.
        List<Bark> prepared = new ArrayList<>(targets.size());
        for (Entity target : targets) {
            Component text = ComponentArgument.getResolvedComponent(ctx, "text", target);
            try {
                prepared.add(applyOptions(Bark.of(text), options).build());
            } catch (IllegalArgumentException e) {
                throw INVALID_OPTION.create("options", e.getMessage());
            }
        }
        int count = 0;
        for (Entity target : targets) {
            Barks.say(target, prepared.get(count++));
        }
        int spoke = count;
        ctx.getSource().sendSuccess(() -> Component.translatable("commands.barks.say.success", spoke), true);
        return spoke;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Collection<? extends Entity> targets = EntityArgument.getEntities(ctx, "targets");
        for (Entity target : targets) {
            Barks.stop(target);
        }
        int count = targets.size();
        ctx.getSource().sendSuccess(() -> Component.translatable("commands.barks.stop.success", count), true);
        return count;
    }

    /**
     * Applies the SNBT options of {@code /bark say} to a builder.
     *
     * @param builder the builder to change
     * @param options the options compound; see the command for the keys
     * @return the same builder
     * @throws CommandSyntaxException for an unknown key or an invalid value
     */
    public static Bark.Builder applyOptions(Bark.Builder builder, CompoundTag options) throws CommandSyntaxException {
        for (String key : options.keySet()) {
            Tag value = options.get(key);
            try {
                switch (key) {
                    case "shape" -> builder.shape(shape(string(value)));
                    case "emotion" -> {
                        Identifier id = id(string(value));
                        BarkEmotions.get(id).orElseThrow(() -> new IllegalArgumentException("unknown emotion " + id));
                        builder.emotion(id);
                    }
                    case "voice" -> {
                        Identifier id = id(string(value));
                        BarkVoices.get(id).orElseThrow(() -> new IllegalArgumentException("unknown voice " + id));
                        builder.voice(id);
                    }
                    case "duration" -> builder.duration(number(value).intValue());
                    case "thinking" -> builder.thinking(number(value).intValue());
                    case "typing_speed" -> builder.typingSpeed(number(value).doubleValue());
                    case "interrupt" -> builder.interrupt(number(value).intValue() != 0);
                    case "chat" -> builder.alsoInChat(number(value).intValue() != 0);
                    case "speaker_name" -> builder.speakerName(Component.literal(string(value)));
                    case "tint" -> builder.tint(tint(value));
                    case "skin" -> builder.skin(id(string(value)));
                    case "range" -> builder.range(number(value).doubleValue());
                    default -> throw UNKNOWN_OPTION.create(key);
                }
            } catch (IllegalArgumentException e) {
                throw INVALID_OPTION.create(key, e.getMessage());
            }
        }
        return builder;
    }

    private static String string(Tag value) {
        if (value instanceof StringTag s) {
            return s.value();
        }
        throw new IllegalArgumentException("expected a string");
    }

    private static Number number(Tag value) {
        if (value instanceof NumericTag n) {
            return n.box();
        }
        throw new IllegalArgumentException("expected a number");
    }

    private static BarkShape shape(String name) {
        for (BarkShape shape : BarkShape.values()) {
            if (shape.name().equalsIgnoreCase(name)) {
                return shape;
            }
        }
        throw new IllegalArgumentException("expected speech, thought, shout or whisper");
    }

    private static Identifier id(String text) {
        Identifier id = Identifier.tryParse(text);
        if (id == null) {
            throw new IllegalArgumentException("'" + text + "' is not a valid id");
        }
        return id;
    }

    private static int tint(Tag value) {
        if (value instanceof StringTag s) {
            String text = s.value();
            if (text.length() == 7 && text.charAt(0) == '#') {
                try {
                    return Integer.parseInt(text.substring(1), 16);
                } catch (NumberFormatException ignored) {
                    // falls through to the error below
                }
            }
            throw new IllegalArgumentException("expected #RRGGBB");
        }
        return number(value).intValue();
    }
}
