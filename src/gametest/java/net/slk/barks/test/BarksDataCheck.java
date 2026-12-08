package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.SharedConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.storage.LevelResource;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * 0.12.0's data files, for review by eye, with a screenshot (in build/run/clientGameTest/screenshots) each: the test data
 * pack's dojo started by {@code /bark talk barks_test:dojo @p} with its roles found by tag ({@code barks-data-dojo}, greet's
 * replies under the sensei); a line with the file emotion {@code barks_test:stern}, mid-typing, which the client resolved
 * from the definitions it was sent, so its edge is spiky ({@code barks-data-emotion}); and the chat summary an operator is
 * sent after {@code /reload} with a broken conversation in a world data pack ({@code barks-data-problem}), which is removed,
 * and the data reloaded, whatever happens. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksDataCheck implements FabricClientGameTest {
    private static final String BROKEN = "barks_test_broken_screenshot";
    private static final String GREET = "You've returned. Ready for your test?";
    private static final List<String> REPLIES = List.of("I'm ready.", "What's the test?", "Not yet.");
    private static final String LONG = "A stern word, said slowly, so the typing is still going when the picture is taken.";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksDataCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            server.runCommand("gamemode creative @p");
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run summon villager 0.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"dojo_sensei\"]}");
            server.runCommand("execute at @p run summon villager 2.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"dojo_student\"]}");
            int sensei = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("dojo_sensei"))
                    .getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            configure(context, c -> {});
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            dojo(context, server, sensei);
            emotion(context, server, sensei);
            problem(context, server, singleplayer);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
                ClientReplies.clear();
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /**
     * barks-data-dojo: {@code /bark talk barks_test:dojo @p} finds the sensei and the student by their tags, the sensei says
     * greet's line and its three replies show under it. The clock is held once they have arrived.
     */
    private static void dojo(ClientGameTestContext context, TestServerContext server, int sensei) {
        server.runCommand("bark talk barks_test:dojo @p");
        ClientSpeaker key = new ClientSpeaker.OfEntity(sensei);
        context.waitFor(mc -> ClientReplies.under(key) != null, 400);
        ClientReplies.ReplySet set = Objects.requireNonNull(context.computeOnClient(mc -> ClientReplies.under(key)));
        context.runOnClient(mc -> ClientBubbles.freezeAt(set.shownAt() + 30));
        context.waitTick();
        List<String> texts = context.computeOnClient(mc -> set.replies().stream().map(r -> r.bubble().line().plainText()).toList());
        check(texts.equals(REPLIES), "greet's replies: " + texts);
        List<BubbleRenderState> drawn = states(context, sensei);
        check(drawn.stream().filter(s -> s.reply() >= 0).count() == 3, "the three replies are drawn: " + drawn.size());
        String asking = context.computeOnClient(mc -> ClientBubbles.forEntity(sensei).stream()
                .map(e -> e.bubble().line().plainText()).filter(GREET::equals).findFirst().orElse(null));
        check(GREET.equals(asking), "the sensei says greet's line: " + asking);
        screenshot(context, "barks-data-dojo");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        // The conversation waits for a pick; the villagers going (discarded, so no death smoke) ends it, and the client forgets what is left.
        server.runOnServer(m -> m.overworld().getEntities(EntityTypes.VILLAGER, v -> true).forEach(net.minecraft.world.entity.Entity::discard));
        server.runCommand("execute at @p run summon villager 0.5 ~ 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"stern_speaker\"]}");
        context.runOnClient(mc -> {
            ClientBubbles.clear();
            ClientReplies.clear();
        });
        context.waitTicks(5);
    }

    /**
     * barks-data-emotion: a slow line with {@code barks_test:stern}, mid-typing. The bubble's emotion is the client's own
     * copy of the file's definition, with a spiky edge, and the box is drawn (the tail is the sensei's, at the villager).
     */
    private static void emotion(ClientGameTestContext context, TestServerContext server, int ignored) {
        int speaker = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("stern_speaker")).getFirst().getId());
        server.runCommand("bark say @e[tag=stern_speaker] \"" + LONG + "\" {emotion:\"barks_test:stern\",typing_speed:8}");
        context.waitFor(mc -> {
            List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forEntity(speaker);
            return !entries.isEmpty() && entries.getLast().bubble().revealedSoFar().get() > 5;
        }, 200);
        context.runOnClient(mc -> ClientBubbles.freezeAt(ClientBubbles.now()));
        context.waitTick();
        ClientBubble bubble = context.computeOnClient(mc -> ClientBubbles.forEntity(speaker).getLast().bubble());
        int revealed = bubble.revealedSoFar().get();
        check(revealed > 0 && revealed < bubble.line().glyphs().size(), "mid-typing: " + revealed + " of " + bubble.line().glyphs().size());
        check(bubble.emotion().id().toString().equals("barks_test:stern"), "the bubble has the file's emotion: " + bubble.emotion().id());
        check(bubble.emotion().edge().move() == BarkEdge.Move.SPIKY, "the client resolved its spiky edge: " + bubble.emotion().edge());
        check(!states(context, speaker).isEmpty(), "the bubble is drawn");
        screenshot(context, "barks-data-emotion");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        server.runCommand("bark stop @e[tag=stern_speaker]");
        context.runOnClient(mc -> ClientBubbles.clear());
        context.waitTicks(5);
    }

    /**
     * barks-data-problem: a broken conversation (its start moment doesn't exist) in a world data pack, enabled, then
     * {@code /reload} run: the operator's chat shows Barks' summary and the file's problem. The pack is removed and the data
     * reloaded again whatever happens, so the checks after this one see none of it.
     */
    private static void problem(ClientGameTestContext context, TestServerContext server, TestSingleplayerContext singleplayer) {
        MinecraftServer minecraft = server.computeOnServer(s -> s);
        Path pack = minecraft.getWorldPath(LevelResource.DATAPACK_DIR).resolve(BROKEN);
        try {
            writePack(pack);
            server.runOnServer(s -> s.getPlayerList().op(s.getPlayerList().getPlayers().getFirst().nameAndId(),
                    Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty()));
            hud(context, true);
            context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
            server.runCommand("reload");
            context.waitFor(mc -> messages(mc.gui.hud.getChat()).stream().anyMatch(m -> m.equals("Barks: 1 data file problem(s)")), 400);
            List<String> chat = context.computeOnClient(mc -> messages(mc.gui.hud.getChat()));
            int summary = chat.indexOf("Barks: 1 data file problem(s)");
            check(summary >= 0 && chat.size() > summary + 1
                            && chat.get(summary + 1).startsWith("data/barks_test/barks/conversations/broken.json (pack \"file/" + BROKEN + "\"): "),
                    "the summary, then the broken file's problem, naming its pack: " + chat);
            context.waitTicks(5);
            screenshot(context, "barks-data-problem");
        } finally {
            removeQuietly(pack);
            server.runCommand("reload");
            context.waitTicks(40);
            server.runOnServer(s -> s.getPlayerList().deop(s.getPlayerList().getPlayers().getFirst().nameAndId()));
            context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        }
        context.waitTicks(10);
    }

    private static void writePack(Path pack) {
        try {
            Path file = pack.resolve("data/barks_test/barks/conversations/broken.json");
            Files.createDirectories(file.getParent());
            int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA).major();
            Files.writeString(pack.resolve("pack.mcmeta"),
                    "{\"pack\": {\"description\": \"a broken conversation\", \"min_format\": " + format + ", \"max_format\": " + format + "}}");
            Files.writeString(file, "{\"start\": \"nowhere\", \"moments\": {\"here\": {\"lines\": [{\"text\": \"Hello\"}]}}}");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void removeQuietly(Path pack) {
        if (!Files.exists(pack)) {
            return;
        }
        try (Stream<Path> files = Files.walk(pack)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The chat's messages as plain text, oldest first (the chat keeps them newest first). Called on the client thread. */
    @SuppressWarnings("unchecked")
    private static List<String> messages(ChatComponent chat) {
        try {
            Field field = ChatComponent.class.getDeclaredField("allMessages");
            field.setAccessible(true);
            List<String> newestFirst = ((List<GuiMessage>) field.get(chat)).stream().map(m -> m.content().getString()).toList();
            return newestFirst.reversed();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
