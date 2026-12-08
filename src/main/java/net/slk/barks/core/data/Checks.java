package net.slk.barks.core.data;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.data.CheckSpec.Condition;
import net.slk.barks.core.data.CheckSpec.Finished;
import net.slk.barks.core.data.CheckSpec.Holding;
import net.slk.barks.core.data.CheckSpec.Mark;
import net.slk.barks.core.data.CheckSpec.Met;
import net.slk.barks.core.data.CheckSpec.Not;
import net.slk.barks.core.data.CheckSpec.Picked;
import net.slk.barks.core.data.CheckSpec.Predicate;
import net.slk.barks.core.data.ReplySpec.PredicateRef;
import net.slk.barks.core.memory.MemoryScope;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates a file's checks, on the server thread. A predicate or condition that's missing does not hold, and is logged once
 * until the data reloads, as a reply's is. A check that throws counts as failing: an exception of any kind, and a linkage
 * error, as a mod's condition that touches an optional mod that isn't there throws, so neither gets out to end the server's
 * tick, a click's handling or a command. It is logged with where it was written, once for each check until the data reloads,
 * so a check asked on every check of every player doesn't fill the log.
 */
public final class Checks {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /** What a missing predicate or condition means for a check, as the log and the loader's problems say it. */
    static final String EFFECT = "the check fails";
    /** The checks found throwing, by where each was written and what it is, under the definitions {@link #loggedUnder} holds. */
    private static final Set<String> LOGGED = new HashSet<>();
    /** The definitions those were logged under: a reload swaps them, and each check that throws is logged afresh. */
    private static @Nullable BarksData loggedUnder;

    private Checks() {}

    /**
     * Tells whether every check holds.
     *
     * @param checks the checks, which may be none
     * @param context what they are about
     * @return true if all hold
     */
    public static boolean all(List<CheckSpec> checks, CheckContext context) {
        for (int i = 0; i < checks.size(); i++) {
            CheckSpec check = checks.get(i);
            boolean holds;
            try {
                holds = holds(check, context);
            } catch (Throwable e) {
                // Any exception or error a mod's condition throws is logged, as Callbacks says: only a fatal error goes on.
                Callbacks.rethrowIfFatal(e);
                threw(context.where() + "[" + i + "]", check, e);
                holds = false;
            }
            if (!holds) {
                return false;
            }
        }
        return true;
    }

    /** Logs a check that threw, unless it was logged already under the current definitions. */
    private static synchronized void threw(String where, CheckSpec check, Throwable e) {
        BarksData now = Definitions.current();
        if (now != loggedUnder) {
            LOGGED.clear();
            loggedUnder = now;
        }
        String what = what(check);
        if (LOGGED.add(where + " " + what)) {
            LOGGER.warn("{}: the {} failed with an error, so it doesn't hold (logged once until the data reloads)", where, what, e);
        }
    }

    /** What a check that threw is, as its log names it: the condition or predicate in it, which run a mod's or Minecraft's code. */
    private static String what(CheckSpec check) {
        return check.flatten()
                .<String>mapMulti((each, named) -> {
                    if (each instanceof Condition c) {
                        named.accept("condition " + c.condition());
                    } else if (each instanceof Predicate p) {
                        named.accept(p.predicate() instanceof PredicateRef.ById byId ? "predicate " + byId.id() : "inline predicate");
                    }
                })
                .findFirst()
                .orElse("check");
    }

    private static boolean holds(CheckSpec check, CheckContext context) {
        return switch (check) {
            case Predicate p -> Predicates.holds(p.predicate(), context.player(), context.where(), EFFECT);
            case Condition c -> Predicates.passes(c.condition(), context.player(), context.where(), EFFECT);
            case Holding h -> holding(h, context);
            case Met m -> {
                MemoryScope scope = context.scope(false, m.role());
                // Met with no NPC is false, never read from the shared memory.
                yield (scope.npc() != null && scope.read().met()) == m.expected();
            }
            case Finished f -> context.scope(f.shared(), f.role()).read().finished().contains(f.conversation());
            case Picked p -> context.scope(p.shared(), p.role()).read().picked(p.source(), p.at(), p.reply());
            case Mark m -> context.scope(m.shared(), m.role()).read().marks().contains(m.mark());
            case Not n -> !holds(n.check(), context);
        };
    }

    private static boolean holding(Holding check, CheckContext context) {
        ItemStack held = context.player().getMainHandItem();
        if (held.isEmpty()) {
            return false;
        }
        return check.tag()
                ? held.is(TagKey.create(Registries.ITEM, check.itemOrTag()))
                : BuiltInRegistries.ITEM.getKey(held.getItem()).equals(check.itemOrTag());
    }
}
