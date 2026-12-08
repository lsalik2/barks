package net.slk.barks.api;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * The registry of named checks on a player that a data file can name as a {@code condition}, on a reply or in its checks: a
 * reply is offered only to a player the check accepts, as {@link BarkReply#showIf(Predicate)} does for a reply built in
 * Java, and a {@code condition} check holds only for one. A check is for what only a mod knows, such as its own state; what
 * Minecraft's predicates can test, a file names as its {@code predicate} with no Java at all. A reply with both is offered
 * only when both hold.
 *
 * <p>Register on the server, in a common initializer. A file's reply looks its condition up each time its moment's checks
 * run, for the conversation's player, on the server thread, and a file's checks look theirs up as they run. A reply whose
 * condition no mod registered isn't offered, and a check that names one doesn't hold; either is logged once until the data
 * reloads, and nothing else stops.
 */
public final class BarkConditions {
    private static final Map<Identifier, Predicate<ServerPlayer>> REGISTRY = new ConcurrentHashMap<>();

    private BarkConditions() {}

    /**
     * Registers a check under an id, for files to name as a {@code condition}, on a reply or in their checks.
     *
     * @param id the id a file names, like {@code mymod:has_quest}
     * @param test asked for the conversation's player each time the reply could be offered: true offers it. One that throws
     *             anything but a {@link VirtualMachineError} leaves the reply out, with the error logged; named in a file's
     *             checks (a trigger's, a line's or a start's), it doesn't hold, logged once for each check until the data
     *             reloads.
     * @throws IllegalArgumentException if a check is already registered under {@code id}
     * @throws NullPointerException if an argument is null
     */
    public static void register(Identifier id, Predicate<ServerPlayer> test) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(test, "test");
        if (REGISTRY.putIfAbsent(id, test) != null) {
            throw new IllegalArgumentException("Bark condition already registered: " + id);
        }
    }

    /**
     * Looks up a registered check.
     *
     * @param id the check's id
     * @return the check, or empty if none is registered under {@code id}
     * @throws NullPointerException if {@code id} is null
     */
    public static Optional<Predicate<ServerPlayer>> get(Identifier id) {
        return Optional.ofNullable(REGISTRY.get(Objects.requireNonNull(id, "id")));
    }
}
