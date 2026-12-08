package net.slk.barks.core.data;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/**
 * What operators are told about data files with problems, after a reload. Every problem line has one form,
 * {@code <file path> (pack "<pack id>"): <field path>: <message>}, with no field path for a problem with the whole file: the
 * pack is named because a pack's override of a mod's file has the same path as the mod's own. A live file's line names its
 * live source instead, as {@code <kind> <id> (live source "<namespace>"): <field path>: <message>}.
 */
public final class DataProblems {
    /** The most problem lines the chat summary shows; the log has them all. */
    public static final int SHOWN = 5;

    private DataProblems() {}

    /**
     * Names a file as a problem line does, with the pack it came from.
     *
     * @param path the file's path in its pack, like {@code data/mypack/barks/conversations/dojo.json}; for a live file, its
     *     kind and id ({@link DataFile#live})
     * @param packId the pack's id, as Minecraft names it; or a live source's ({@link Provenance#isLive})
     * @return like {@code data/mypack/barks/conversations/dojo.json (pack "file/mypack")}, or for a live file like
     *     {@code trigger klatch:greet (live source "klatch")}, which a line goes on after with {@code ": "}
     */
    public static String file(String path, String packId) {
        if (Provenance.isLive(packId)) {
            return path + " (live source " + Provenance.quoted(Provenance.liveNamespace(packId)) + ")";
        }
        return path + " (pack " + Provenance.quoted(packId) + ")";
    }

    /**
     * Makes the chat summary of the problems: how many there are, up to {@link #SHOWN} of them, and how many more the log has.
     *
     * @param problems the problem lines
     * @return gray lines, or none if there are no problems
     */
    public static List<Component> summary(List<String> problems) {
        if (problems.isEmpty()) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        lines.add(gray(Component.translatableWithFallback("barks.data.problems", "Barks: %s data file problem(s)", problems.size())));
        for (String problem : problems.subList(0, Math.min(SHOWN, problems.size()))) {
            lines.add(gray(Component.literal(problem)));
        }
        if (problems.size() > SHOWN) {
            lines.add(gray(Component.translatableWithFallback("barks.data.more", "…and %s more in the log", problems.size() - SHOWN)));
        }
        return lines;
    }

    /**
     * Tells the operators online about the problems. Other players are told nothing.
     *
     * @param server the server whose players are told
     * @param problems the problem lines
     */
    public static void tellOperators(MinecraftServer server, List<String> problems) {
        List<Component> lines = summary(problems);
        if (lines.isEmpty()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                lines.forEach(player::sendSystemMessage);
            }
        }
    }

    private static Component gray(Component line) {
        return line.copy().withStyle(ChatFormatting.GRAY);
    }
}
