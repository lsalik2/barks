package net.slk.barks.core.data;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkReply;
import net.slk.barks.core.data.ReplySpec.PredicateRef;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A file reply's checks, as the test its {@link BarkReply#showIf} is given: its {@code predicate}, a Minecraft predicate by
 * id or written inline, and its {@code condition}, a check registered in {@link BarkConditions}. A reply with both is offered
 * only when both hold.
 *
 * <p>A predicate is evaluated as {@code /execute if predicate} evaluates one: with the player as this entity, at their
 * position, in their level. One written inline was decoded as its file loaded, so a mistake in it was a problem then. One held
 * by id, and a condition, were checked as the file loaded too ({@link TemplateChecks#references}), where one that's missing is
 * a problem that doesn't stop the file loading; and they are looked up each time the checks run, so a reload that adds or
 * removes one counts from then on. Missing, it hides the reply, and that is logged once for each id until the data reloads: a
 * moment that comes round again doesn't fill the log. The checks run on the server thread, where a conversation's moments
 * begin.
 */
final class Predicates {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** The predicates and conditions found missing, under the definitions {@link #loggedUnder} holds. */
    private static final Set<String> LOGGED = new HashSet<>();
    /** The definitions those were logged under: a reload swaps them, and each missing one is logged afresh. */
    private static @Nullable BarksData loggedUnder;

    /** What a missing predicate or condition means for a reply. */
    private static final String REPLY = "the reply isn't offered";

    private Predicates() {}

    /**
     * Makes a reply's checks into one test of the player.
     *
     * @param reply the reply, which has a predicate, a condition or both
     * @param where the reply's file and field, like
     *              {@code data/mypack/barks/conversations/dojo.json (pack "file/mypack"): moments.greet.replies[0]},
     *              which a missing predicate or condition is logged with
     * @return a test that holds when every check the reply has holds
     */
    static Predicate<ServerPlayer> of(ReplySpec reply, String where) {
        Optional<PredicateRef> predicate = reply.predicate();
        Optional<Identifier> condition = reply.condition();
        return player -> (predicate.isEmpty() || holds(predicate.get(), player, where, REPLY))
                && (condition.isEmpty() || passes(condition.get(), player, where, REPLY));
    }

    /**
     * Tells whether a predicate holds for a player. A missing one is logged once until the data reloads, and does not hold.
     *
     * @param where the field it was written in, which a missing one is logged with
     * @param effect what a missing one means for what it checks, like {@code "the reply isn't offered"}
     */
    static boolean holds(PredicateRef predicate, ServerPlayer player, String where, String effect) {
        LootItemCondition condition = switch (predicate) {
            case PredicateRef.Inline inline -> inline.condition();
            case PredicateRef.ById byId -> held(byId.id(), player.level().getServer(), where, effect);
        };
        return condition != null && test(condition, player);
    }

    /** The predicate a data pack holds with this id now, or null, logged once, if none does. */
    private static @Nullable LootItemCondition held(Identifier id, MinecraftServer server, String where, String effect) {
        Optional<LootItemCondition> held = server.reloadableRegistries().lookup().lookup(Registries.PREDICATE)
                .flatMap(predicates -> predicates.get(ResourceKey.create(Registries.PREDICATE, id)))
                .map(Holder::value);
        if (held.isEmpty()) {
            missing("predicate " + id, where + ".predicate: " + noPredicate(id), effect);
        }
        return held.orElse(null);
    }

    /**
     * Tells whether a condition a mod registered holds for a player. A missing one is logged once until the data reloads, and
     * does not hold.
     *
     * @param where the field it was written in, which a missing one is logged with
     * @param effect what a missing one means for what it checks, like {@code "the reply isn't offered"}
     */
    static boolean passes(Identifier id, ServerPlayer player, String where, String effect) {
        Optional<Predicate<ServerPlayer>> condition = BarkConditions.get(id);
        if (condition.isEmpty()) {
            missing("condition " + id, where + ".condition: " + noCondition(id), effect);
            return false;
        }
        return condition.get().test(player);
    }

    /** What's wrong with a predicate id no pack holds, as the problem at load and the log at run time say it. */
    static String noPredicate(Identifier id) {
        return "there's no predicate " + id;
    }

    /** What's wrong with a condition id no mod registered, as the problem at load and the log at run time say it. */
    static String noCondition(Identifier id) {
        return "no mod registered the condition " + id;
    }

    /**
     * Evaluates a predicate for a player as {@code /execute if predicate} does from a command the player runs: the player is
     * this entity, the origin is their position, and the level theirs.
     *
     * @param predicate the predicate
     * @param player the player
     * @return whether it holds
     */
    static boolean test(LootItemCondition predicate, ServerPlayer player) {
        LootParams params = new LootParams.Builder(player.level())
                .withParameter(LootContextParams.ORIGIN, player.position())
                .withOptionalParameter(LootContextParams.THIS_ENTITY, player)
                .create(LootContextParamSets.COMMAND_PREDICATE);
        LootContext context = new LootContext.Builder(params).create(Optional.empty());
        context.pushVisitedElement(LootContext.createVisitedEntry(predicate));
        return predicate.test(context);
    }

    /** Logs a missing predicate or condition, unless it was logged already under the current definitions. */
    private static synchronized void missing(String what, String problem, String effect) {
        BarksData now = Definitions.current();
        if (now != loggedUnder) {
            LOGGED.clear();
            loggedUnder = now;
        }
        if (LOGGED.add(what)) {
            LOGGER.warn("{}, so {} (logged once until the data reloads)", problem, effect);
        }
    }
}
