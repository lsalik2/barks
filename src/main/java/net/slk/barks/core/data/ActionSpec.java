package net.slk.barks.core.data;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import java.util.List;

/**
 * An action in a file: commands the server runs in order, as a reply is picked, a moment begins or a conversation ends. In
 * JSON it is a command, with or without its leading {@code /}, or a list of them; a data pack function is the command
 * {@code function <id>}. The codec keeps the commands without the slash, and refuses an empty list or a blank command.
 *
 * @param commands the commands, in order
 */
public record ActionSpec(List<String> commands) {
    /** The codec: a command string, or a list of them. */
    public static final Codec<ActionSpec> CODEC = codec();

    public ActionSpec {
        commands = List.copyOf(commands);
    }

    private static Codec<ActionSpec> codec() {
        Codec<String> command = Codec.STRING.comapFlatMap(ActionSpec::command, text -> text);
        Codec<List<String>> commands = TemplateCodecs.list(command, 1, "an action needs a command");
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<ActionSpec, T>> decode(DynamicOps<T> ops, T input) {
                if (ops.getStringValue(input).isSuccess()) {
                    return command.decode(ops, input).map(pair -> pair.mapFirst(one -> new ActionSpec(List.of(one))));
                }
                if (ops.getStream(input).isSuccess()) {
                    return commands.decode(ops, input).map(pair -> pair.mapFirst(ActionSpec::new));
                }
                return TemplateCodecs.error("", "an action is a command, or a list of commands");
            }

            @Override
            public <T> DataResult<T> encode(ActionSpec input, DynamicOps<T> ops, T prefix) {
                return input.commands().size() == 1
                        ? command.encode(input.commands().getFirst(), ops, prefix)
                        : commands.encode(input.commands(), ops, prefix);
            }
        };
    }

    /** Reads one command, dropping its leading slash. */
    private static DataResult<String> command(String text) {
        String command = text.strip();
        if (command.startsWith("/")) {
            command = command.substring(1).strip();
        }
        if (command.isEmpty()) {
            return DataResult.error(() -> "a command can't be blank");
        }
        return DataResult.success(command);
    }
}
