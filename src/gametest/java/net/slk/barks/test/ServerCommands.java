package net.slk.barks.test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ExecutionCommandSource;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSetSupplier;

/**
 * The server's commands as the tests run and read them. The server keeps no dispatcher of its own: its commands are a parse
 * tree and a suggestion tree, both made from the registered nodes. A test parses a command as its source's permission sees
 * it and runs it at once, before the call returns, as Brigadier's dispatcher runs one; and it reads which nodes a tree has,
 * and which a source may use, from the tree's report.
 */
final class ServerCommands {
    private ServerCommands() {}

    /**
     * Runs a command as a source, at once: a command that doesn't parse throws, as one that fails as it runs does.
     *
     * @param server  the server
     * @param command the command, without its slash
     * @param source  who runs it
     * @return the command's result
     * @throws CommandSyntaxException if it doesn't parse, or fails as it runs
     */
    static int execute(MinecraftServer server, String command, CommandSourceStack source) throws CommandSyntaxException {
        return server.getCommands().parseBox().parse(command, ParseContext.of(source)).unpack()
                .executeAll(source, ExecutionCommandSource.resultConsumer());
    }

    /**
     * Returns the children of a tree's node, by name, in the tree's order, as the tree's report has them: none if there's no
     * such node.
     *
     * @param tree the tree, the server's or the one a client was sent
     * @param path the names from the root to the node, like {@code "bark"}
     * @return each child's name and its node in the report
     */
    static Map<String, JsonObject> children(SuggestionBox tree, String... path) {
        JsonObject node = tree.dumpReport().getAsJsonObject();
        for (String name : path) {
            if (!(node.get("children") instanceof JsonObject children) || !(children.get(name) instanceof JsonObject child)) {
                return Map.of();
            }
            node = child;
        }
        Map<String, JsonObject> named = new LinkedHashMap<>();
        if (node.get("children") instanceof JsonObject children) {
            children.entrySet().forEach(child -> named.put(child.getKey(), child.getValue().getAsJsonObject()));
        }
        return named;
    }

    /**
     * Returns whether a source may use a node of a tree's report: whether its permissions pass the node's check.
     *
     * @param node   the node, from {@link #children}
     * @param source the source
     * @return whether the source may use it
     */
    static boolean canUse(JsonObject node, PermissionSetSupplier source) {
        JsonElement permissions = node.get("permissions");
        return permissions == null
                || PermissionCheck.CODEC.parse(JsonOps.INSTANCE, permissions).getOrThrow().check(source.permissions());
    }
}
