package net.slk.barks.core.data;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.ContextChain;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Optional;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.execution.ExecutionContext;
import net.minecraft.commands.execution.TraceCallbacks;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.world.level.gamerules.GameRules;
import net.slk.barks.core.Callbacks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs a file's actions: each command of one, in order, through the server's command dispatcher. A command runs as the
 * player, at their position and rotation and in their level, with the permission the server gives data pack functions
 * ({@link MinecraftServer#getFunctionCompilationPermissions()}), whatever the player's own, and with its feedback suppressed,
 * as a function's commands are: the player is told nothing. A file can't run what a data pack function can't, and nothing
 * the player does goes into a command, which is the file's text as it loaded.
 *
 * <p>The commands run at once, before the call returns, in an execution of their own: so a reply's runs before the reply's
 * lines even when the pick came from a command, a click on a chat reply, whose execution would otherwise run them only once
 * it was done. That execution counts against the game rules' command limits as a function's does.
 *
 * <p>A command that doesn't parse, fails as it runs, or throws is logged with its file and field and why, and the commands
 * after it run all the same, as a function's do; nothing is thrown, so the scene or conversation goes on.
 */
final class Actions {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    private Actions() {}

    /**
     * Runs an action's commands as a player.
     *
     * @param file the action's file, as its problems name it: its path and pack, or its id if it came from no pack
     * @param field the action's field in the file, like {@code moments.greet.run}
     * @param action the commands
     * @param player who they run as
     */
    static void run(String file, String field, ActionSpec action, ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        CommandSourceStack source = player.createCommandSourceStack()
                .withPermission(server.getFunctionCompilationPermissions())
                .withSuppressedOutput();
        String who = player.getName().getString();
        for (String command : action.commands()) {
            try {
                failure(server, source, command).ifPresent(why ->
                        LOGGER.warn("{}: {}: the command \"{}\" failed for {}: {}", file, field, command, who, why));
            } catch (Throwable e) {
                Callbacks.rethrowIfFatal(e);
                LOGGER.error("{}: {}: the command \"{}\" threw for {}", file, field, command, who, e);
            }
        }
    }

    /** Runs one command to its end, and tells why it failed: it didn't parse, or it ran and said it failed. */
    private static Optional<String> failure(MinecraftServer server, CommandSourceStack player, String command) {
        Outcome outcome = new Outcome();
        CommandSourceStack source = player.withCallback((success, result) -> outcome.failed |= !success);
        ParseResults<CommandSourceStack> parsed = server.getCommands().getDispatcher().parse(command, source);
        CommandSyntaxException unparsed = Commands.getParseException(parsed);
        if (unparsed != null) {
            return Optional.of(unparsed.getMessage());
        }
        Optional<ContextChain<CommandSourceStack>> chain = ContextChain.tryFlatten(parsed.getContext().build(command));
        if (chain.isEmpty()) {
            return Optional.of(CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().createWithContext(parsed.getReader())
                    .getMessage());
        }
        // As Commands.executeCommandInContext runs a command with nothing running, but always apart: see the class Javadoc.
        GameRules rules = source.getLevel().getGameRules();
        try (ExecutionContext<CommandSourceStack> execution = new ExecutionContext<>(Math.max(1, rules.get(GameRules.MAX_COMMAND_SEQUENCE_LENGTH)),
                rules.get(GameRules.MAX_COMMAND_FORKS), Profiler.get())) {
            // Only told of each error, which the suppressed output drops: a command's own way of saying why it failed.
            execution.tracer(outcome);
            ExecutionContext.queueInitialCommandExecution(execution, command, chain.get(), source, CommandResultCallback.EMPTY);
            execution.runCommandQueue();
        }
        return outcome.failed ? Optional.of(outcome.why != null ? outcome.why : "it reported a failure") : Optional.empty();
    }

    /** What a command's run says: whether it failed, and the last error told since the last command began. */
    private static final class Outcome implements TraceCallbacks {
        boolean failed;
        @Nullable String why;

        @Override
        public void onCommand(int depth, String command) {
            why = null;
        }

        @Override
        public void onReturn(int depth, String command, int result) {}

        @Override
        public void onError(String message) {
            why = message;
        }

        @Override
        public void onCall(int depth, Identifier function, int size) {}

        @Override
        public void close() {}
    }
}
