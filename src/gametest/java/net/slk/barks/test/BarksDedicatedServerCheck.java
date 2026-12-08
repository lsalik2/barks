package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.scores.Objective;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.client.BarkClientReplies;
import net.slk.barks.api.client.BarkShownReply;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * Barks on a real dedicated server, started in this JVM by Fabric's client game test API, with the client connected to it
 * over the network as a player who isn't an operator. The console starts the test pack's dojo
 * ({@code /bark talk barks_test:dojo}) at a villager 3 blocks in front of the player, with a second villager as the
 * student: the client shows the sensei's greeting and its three replies ({@code barks-server-dojo}).
 * {@link BarkClientReplies#pick} picks "explain": the server's {@link BarkEvents#registerPicked} hears the pick, the sensei
 * explains, and the dojo greets again, which the server counts in {@code barks_test_greets}.
 *
 * <p>Then what a player who isn't an operator may do. On the server, every {@code /bark} subcommand but {@code reply} needs
 * level 2, and the player's source may use {@code reply} alone. The command tree the client was sent has {@code reply}
 * alone under {@code bark}, and that is all the client suggests after {@code /bark }, shown in the chat screen
 * ({@code barks-server-suggestions}). The player's {@code /bark stop} and {@code /bark say} are refused as unknown and do
 * nothing; their {@code /bark reply} runs, and Barks refuses the pick as it refuses a chat pick of a reply shown under a
 * bubble, with its answer in chat, and the set stays open. Last, {@code pick("ready")} is accepted: the server tags the
 * player, as the reply's {@code run} says, and the sensei answers ({@code barks-server-picked}). Nothing may log an
 * exception but Fabric API's own, for a command it tries as a client command first.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksDedicatedServerCheck implements FabricClientGameTest {
    private static final String GREET = "You've returned. Ready for your test?";
    private static final String EXPLAIN = "Three strikes. No blocking.";
    private static final String BEGIN = "Then begin. Show me what you've learned.";
    /** The ids of greet's replies a player without the ready tag sees, as the file names them. */
    private static final List<String> IDS = List.of("ready", "explain", "not_yet");
    /** The {@code /bark} subcommands that need permission level 2: all but {@code reply}. */
    private static final List<String> OP_ONLY = List.of("info", "say", "stop", "talk", "play", "sayblock", "saypoint",
            "stopblock", "stoppoint", "fire", "memory", "mark", "triggers");
    /** How Fabric API logs a command the player sends that isn't one of its client commands, before the server gets it. */
    private static final String CLIENT_COMMAND_TRIED = "net.fabricmc.fabric.impl.command.client.ClientCommandInternals: "
            + "Syntax exception for client-sided command";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksDedicatedServerCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        List<BarkPick> picks = new CopyOnWriteArrayList<>();
        BarkEvents.Registration listening = BarkEvents.registerPicked(picks::add);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestDedicatedServerContext server = context.worldBuilder().createServer()) {
            check(server.computeOnServer(s -> s instanceof DedicatedServer && s.isDedicatedServer()),
                    "the server is a dedicated server");
            try (TestDedicatedServerConnection connection = server.connect()) {
                server.runCommand("time set noon");
                server.runCommand("weather clear");
                // Facing south, a little up, at the sensei 3 blocks off, which faces back, with the student beside it.
                server.runCommand("execute as @a at @s run tp @s 0.5 ~ 0.5 0 -10");
                server.runCommand("execute at @a run summon villager 0.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"dojo_sensei\"]}");
                server.runCommand("execute at @a run summon villager 2.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"dojo_student\"]}");
                int sensei = server.computeOnServer(s -> s.overworld()
                        .getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("dojo_sensei")).getFirst().getId());
                connection.waitForClientboundEntityUpdates(EntityTypes.VILLAGER);
                context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
                configure(context, c -> {});
                hud(context, false);
                connection.waitForChunksRender();
                context.waitTicks(20);

                ClientReplies.ReplySet first = dojo(context, server, sensei);
                explain(context, server, connection, sensei, first, picks);
                ClientReplies.ReplySet again = waitForOpenSet(context, sensei, first);
                notAnOperator(context, server, connection);
                refused(context, connection, sensei, again);
                ready(context, server, connection, sensei, again, picks);

                // The dojo has ended; the villagers go (discarded, so no death smoke), and the client forgets what is left.
                server.runOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).forEach(Entity::discard));
                context.runOnClient(mc -> {
                    ClientBubbles.clear();
                    ClientReplies.clear();
                });
                context.waitTicks(5);
            }
        } finally {
            listening.unregister();
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
                ClientReplies.clear();
                mc.gui.setScreen(null);
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        // Fabric API tries each command the player sends as a client command first, and logs the parse failure, with its
        // exception, before sending it on to the server: that is no exception of Barks's.
        List<String> seen = thrown.seen().stream().filter(e -> !e.startsWith(CLIENT_COMMAND_TRIED)).toList();
        check(seen.isEmpty(), "no exception is logged: " + seen);
    }

    /**
     * barks-server-dojo: the console's {@code /bark talk barks_test:dojo @a} finds the sensei and the student by their tags,
     * and the client shows greet's line under the sensei with its three replies, all the player's to pick, under their
     * ids. The clock is held while the screenshot is taken.
     */
    private static ClientReplies.ReplySet dojo(ClientGameTestContext context, TestDedicatedServerContext server, int sensei) {
        server.runCommand("bark talk barks_test:dojo @a[limit=1]");
        ClientReplies.ReplySet set = waitForOpenSet(context, sensei, null);
        context.runOnClient(mc -> ClientBubbles.freezeAt(set.shownAt() + 30));
        context.waitTick();
        check(says(context, sensei, GREET), "the sensei says greet's line");
        List<BarkShownReply> shown = context.computeOnClient(mc -> BarkClientReplies.shown());
        check(shown.stream().map(BarkShownReply::id).toList().equals(IDS), "the dojo's three replies show, with their ids: " + shown);
        check(shown.stream().allMatch(BarkShownReply::pickable), "all the player's to pick: " + shown);
        long drawn = states(context, sensei).stream().filter(s -> s.reply() >= 0).count();
        check(drawn == 3, "the three replies are drawn: " + drawn);
        screenshot(context, "barks-server-dojo");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        return set;
    }

    /**
     * {@code pick("explain")} sends the pick; the server accepts it, as its Picked event hears, the set closes with reply 1
     * picked, the sensei explains, and greet's {@code run} counts a second greet.
     */
    private static void explain(ClientGameTestContext context, TestDedicatedServerContext server,
                                TestDedicatedServerConnection connection, int sensei, ClientReplies.ReplySet set,
                                List<BarkPick> picks) {
        BarkClientReplies.Result result = context.computeOnClient(mc -> BarkClientReplies.pick("explain"));
        check(result == BarkClientReplies.Result.PICKED, "pick(\"explain\") sends the pick: " + result);
        connection.waitForServerboundPackets();
        server.waitFor(s -> picks.stream().anyMatch(p -> p.reply().id().equals("explain")), 40);
        BarkPick pick = picks.stream().filter(p -> p.reply().id().equals("explain")).findFirst().orElseThrow();
        String player = server.computeOnServer(s -> connection.getServerPlayer().getGameProfile().name());
        check(pick.player().getGameProfile().name().equals(player), "the server's pick is the player's: " + pick);
        check(pick.source().map(Object::toString).orElse("").equals("barks_test:dojo"), "of the dojo: " + pick);
        context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
        check(set.picked() == 1, "the client's set closes with reply 1 picked: " + set.picked());
        context.waitFor(mc -> saysNow(sensei, EXPLAIN), 100);
        server.waitFor(s -> greets(s, connection) == 2, 400);
    }

    /**
     * The player isn't an operator, the server lets their source use {@code reply} alone of the {@code /bark} subcommands,
     * the client was sent {@code reply} alone under {@code bark} and suggests nothing else after {@code /bark }, and the
     * chat screen shows that suggestion (barks-server-suggestions).
     */
    private static void notAnOperator(ClientGameTestContext context, TestDedicatedServerContext server,
                                      TestDedicatedServerConnection connection) {
        check(!server.computeOnServer(s -> s.getPlayerList().isOp(connection.getServerPlayer().nameAndId())),
                "the player isn't an operator");
        List<String> usable = server.computeOnServer(s -> {
            ServerPlayer player = connection.getServerPlayer();
            CommandSourceStack source = player.createCommandSourceStack();
            CommandNode<CommandSourceStack> bark = s.getCommands().getDispatcher().getRoot().getChild("bark");
            return bark.getChildren().stream().filter(node -> node.canUse(source)).map(CommandNode::getName).toList();
        });
        check(usable.equals(List.of("reply")), "the player may use reply alone of /bark's subcommands: " + usable);
        List<String> registered = server.computeOnServer(s -> s.getCommands().getDispatcher().getRoot().getChild("bark")
                .getChildren().stream().map(CommandNode::getName).toList());
        check(registered.containsAll(OP_ONLY) && registered.size() == OP_ONLY.size() + 1,
                "the server has every /bark subcommand, the operators' and reply: " + registered);

        List<String> sent = context.computeOnClient(mc -> {
            CommandNode<ClientSuggestionProvider> bark = listener(mc).getCommands().getRoot().getChild("bark");
            return bark == null ? null : bark.getChildren().stream().map(CommandNode::getName).toList();
        });
        check(List.of("reply").equals(sent), "the client was sent /bark with reply alone under it: " + sent);
        List<String> suggested = context.computeOnClient(mc -> {
            ClientPacketListener listener = listener(mc);
            CommandDispatcher<ClientSuggestionProvider> commands = listener.getCommands();
            return commands.getCompletionSuggestions(commands.parse("bark ", listener.getSuggestionsProvider())).join()
                    .getList().stream().map(Suggestion::getText).toList();
        });
        check(suggested.equals(List.of("reply")), "the client suggests reply alone after /bark: " + suggested);

        hud(context, true);
        context.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(false);
            // The server's unverified chat and the social interactions hint, which would cover the bubbles.
            mc.gui.toastManager().clear();
        });
        context.setScreen(() -> new ChatScreen("", false));
        context.getInput().typeChars("/bark ");
        context.waitTicks(5);
        screenshot(context, "barks-server-suggestions");
        context.setScreen(() -> null);
        hud(context, false);
    }

    /**
     * The player's {@code /bark stop} at the sensei and {@code /bark say} are refused before they run: the chat says so, the
     * sensei's replies stay open and the player says nothing. Their {@code /bark reply} for "ready" runs, and Barks refuses
     * the pick, as the player was shown the set under a bubble, not in chat: its answer comes in chat, and the set stays
     * open.
     */
    private static void refused(ClientGameTestContext context, TestDedicatedServerConnection connection, int sensei,
                                ClientReplies.ReplySet set) {
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        int player = context.computeOnClient(mc -> Objects.requireNonNull(mc.player).getId());
        context.runOnClient(mc -> listener(mc).sendCommand("bark stop @e[tag=dojo_sensei]"));
        context.runOnClient(mc -> listener(mc).sendCommand("bark say @s \"I may not say this.\""));
        connection.waitForServerboundPackets();
        context.waitTicks(10);
        connection.waitForClientboundPackets();
        List<String> chat = context.computeOnClient(mc -> messages(mc.gui.hud.getChat()));
        String unknownCommand = Component.translatable("command.unknown.command").getString();
        String unknownArgument = Component.translatable("command.unknown.argument").getString();
        long refusals = chat.stream().filter(m -> m.startsWith(unknownCommand) || m.startsWith(unknownArgument)).count();
        check(refusals == 2, "the chat says both commands are unknown: " + chat);
        check(set.state() == ClientReplies.State.OPEN, "the sensei's replies stay open: " + set.state());
        check(context.computeOnClient(mc -> ClientBubbles.forEntity(player).isEmpty()), "the player says nothing");

        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        context.runOnClient(mc -> listener(mc).sendCommand("bark reply " + set.id() + " 0"));
        connection.waitForServerboundPackets();
        connection.waitForClientboundPackets();
        String refusedPick = "That reply isn't yours to pick.";
        context.waitFor(mc -> messages(mc.gui.hud.getChat()).contains(refusedPick), 40);
        List<String> answered = context.computeOnClient(mc -> messages(mc.gui.hud.getChat()));
        check(answered.stream().noneMatch(m -> m.startsWith(unknownCommand) || m.startsWith(unknownArgument)),
                "/bark reply is a command the player may run: " + answered);
        check(set.state() == ClientReplies.State.OPEN, "the set stays open after the refused chat pick: " + set.state());
    }

    /**
     * barks-server-picked: {@code pick("ready")} is accepted: the server hears the pick, the reply's {@code run} tags the
     * player, the client's set closes with reply 0 picked, and the sensei says test's line.
     */
    private static void ready(ClientGameTestContext context, TestDedicatedServerContext server,
                              TestDedicatedServerConnection connection, int sensei, ClientReplies.ReplySet set,
                              List<BarkPick> picks) {
        BarkClientReplies.Result result = context.computeOnClient(mc -> BarkClientReplies.pick("ready"));
        check(result == BarkClientReplies.Result.PICKED, "pick(\"ready\") sends the pick: " + result);
        connection.waitForServerboundPackets();
        server.waitFor(s -> picks.stream().anyMatch(p -> p.reply().id().equals("ready")), 40);
        server.waitFor(s -> connection.getServerPlayer().entityTags().contains(BarksTestContent.READY), 40);
        context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
        check(set.picked() == 0, "the client's set closes with reply 0 picked: " + set.picked());
        context.waitFor(mc -> saysNow(sensei, BEGIN), 100);
        context.waitTicks(30);
        screenshot(context, "barks-server-picked");
    }

    /** Waits for an open set of replies under the sensei, other than {@code not}, and gives it. */
    private static ClientReplies.ReplySet waitForOpenSet(ClientGameTestContext context, int sensei,
                                                         ClientReplies.ReplySet not) {
        ClientSpeaker key = new ClientSpeaker.OfEntity(sensei);
        context.waitFor(mc -> {
            ClientReplies.ReplySet set = ClientReplies.under(key);
            return set != null && set != not && set.state() == ClientReplies.State.OPEN;
        }, 400);
        return Objects.requireNonNull(context.computeOnClient(mc -> ClientReplies.under(key)));
    }

    /** Whether the speaker shows a bubble with the line. */
    private static boolean says(ClientGameTestContext context, int speaker, String line) {
        return context.computeOnClient(mc -> saysNow(speaker, line));
    }

    /** Whether the speaker shows a bubble with the line. Called on the client thread. */
    private static boolean saysNow(int speaker, String line) {
        return ClientBubbles.forEntity(speaker).stream().anyMatch(e -> e.bubble().line().plainText().equals(line));
    }

    /** The player's score in the objective the dojo's greet counts in. Called on the server thread. */
    private static int greets(MinecraftServer server, TestDedicatedServerConnection connection) {
        Objective objective = server.getScoreboard().getObjective(BarksTestContent.GREETS);
        if (objective == null) {
            return -1;
        }
        var score = server.getScoreboard().getPlayerScoreInfo(connection.getServerPlayer(), objective);
        return score == null ? 0 : score.value();
    }

    private static ClientPacketListener listener(net.minecraft.client.Minecraft mc) {
        return Objects.requireNonNull(mc.getConnection(), "the client is connected");
    }

    /** The chat's messages, oldest first, as text. */
    @SuppressWarnings("unchecked")
    private static List<String> messages(ChatComponent chat) {
        try {
            Field field = ChatComponent.class.getDeclaredField("allMessages");
            field.setAccessible(true);
            return ((List<GuiMessage>) field.get(chat)).stream().map(m -> m.content().getString()).toList().reversed();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
