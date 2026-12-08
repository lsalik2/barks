package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.replies;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.phys.EntityHitResult;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.Barks;
import net.slk.barks.api.client.BarkClientReplies;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.jspecify.annotations.Nullable;

/**
 * 0.13.0's triggers and memory, for review by eye, with a screenshot (in build/run/clientGameTest/screenshots) each. Every
 * trigger is the test data pack's, fired by what the player does in the client, and every line reaches the client through
 * the real payloads.
 *
 * <p>A villager tagged {@code smith}, an armorer with trades, stands 3 blocks in front of a creative player, who right-clicks
 * it with the client's use key: {@code smith_talk} starts {@code barks_test:smith}, the smith says "Hello, stranger." and
 * the conversation's three replies show under it ({@code click}). The player picks "Need a hand at the forge?" by its id,
 * {@code help}, with {@link BarkClientReplies}, as a mod's client test does, which sets the shared mark
 * {@code barks_test:helped_smith}, and the conversation ends. A second right-click starts it at "again", as the smith has
 * met the player: "Back again?" ({@code again}). Neither click opens a merchant screen, and "Just passing through.", picked
 * by its id too, ends the second conversation.
 *
 * <p>Then, 48 blocks east, the player walks up a step from a platform at y 99.5 into {@code ruins}' band, y 100 to 110, and
 * its narrator line shows at its spot on the screen ({@code place}). Last, 48 blocks west, three villagers tagged
 * {@code chatty} stand in front of the player and chatter, {@code villager_chatter}'s lines every 5 seconds: the screenshot
 * catches the first to speak mid-line ({@code chatter}), and the three's first lines don't all start on the same tick.
 * Each scene's entities and blocks are removed as it ends. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksTriggersCheck implements FabricClientGameTest {
    private static final Identifier SMITH = Identifier.fromNamespaceAndPath("barks_test", "smith");
    private static final Identifier HELPED = Identifier.fromNamespaceAndPath("barks_test", "helped_smith");
    /** The shared mark the test pack's {@code quest_thanks}, the smith's other right-click trigger, checks for. */
    private static final Identifier QUEST = Identifier.fromNamespaceAndPath("barks_test", "quest");
    private static final String GREET = "Hello, stranger.";
    private static final String AGAIN = "Back again?";
    private static final String THANKS = "Much obliged. I won't forget it.";
    private static final List<String> REPLIES = List.of("Show me your wares", "Need a hand at the forge?", "Just passing through.");
    /**
     * The id of the reply that sets the mark and goes on to the smith's thanks; "Show me your wares" would hand off to
     * trading.
     */
    private static final String HELP = "help";
    /** The id of the reply that ends the conversation with nothing more. */
    private static final String BYE = "bye";
    private static final String RUINS = "The old ruins. Something stirs below.";
    private static final List<String> CHATTER = List.of("Fine weather for the crops.", "Have you seen my hoe anywhere?",
            "The bell needs polishing again.");
    /** The x of the place's platform, 48 blocks east of the smith, at x 0. */
    private static final int PLACE_X = 48;
    /** The x the chatter is heard at, 48 blocks west of the smith: farther from either other scene than the chatter's 16 blocks. */
    private static final int CHATTER_X = -48;
    /** The tag each chatty villager also has, so this check removes only its own. */
    private static final String CHATTY = "triggers_check_chatty";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksTriggersCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            server.runCommand("gamemode creative @p");
            int ground = server.computeOnServer(s -> player(s).blockPosition().getY());
            // Facing south, at the smith 3 blocks off that faces back, so the crosshair is on it; first person with the HUD
            // hidden, so nothing is between.
            look(server, ground);
            server.runCommand("summon villager 0.5 " + ground + " 3.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"smith\"]}");
            int smith = server.computeOnServer(s -> {
                Villager villager = s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("smith")).getFirst();
                // An armorer has trades, so a right-click no trigger takes opens trading with it.
                villager.setVillagerData(villager.getVillagerData().withProfession(s.registryAccess(), VillagerProfession.ARMORER));
                return villager.getId();
            });
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            configure(context, c -> {});
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            click(context, server, smith);
            again(context, server, smith, ground);
            place(context, server, singleplayer, ground);
            chatter(context, server, singleplayer, ground);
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
     * barks-triggers-click: the use key on the smith starts {@code barks_test:smith} with the player, and no merchant screen
     * opens. The smith says greet's line, "Hello, stranger.", and offer's three replies show under it; the clock is held once
     * they have arrived. Then the player picks "Need a hand at the forge?", the smith thanks them, and the conversation ends
     * finished, with the shared mark set.
     */
    private static void click(ClientGameTestContext context, TestServerContext server, int smith) {
        // quest_thanks comes before smith_talk, with a check more, and would take the click with a line of its own.
        check(!server.computeOnServer(s -> BarkMemory.shared(player(s)).hasMark(QUEST)), "the player hasn't the quest's mark");
        ClientReplies.ReplySet set = rightClick(context, server, smith);
        check(server.computeOnServer(s -> BarkMemory.hasMet(entity(s, smith), player(s))), "the smith has met the player");
        shoot(context, smith, set, GREET, "barks-triggers-click");

        pick(context, set, HELP);
        context.waitFor(mc -> bubble(smith, THANKS) != null, 200);
        waitOnServer(context, server, s -> BarkMemory.shared(player(s)).finished(SMITH), "the conversation ends finished");
        check(server.computeOnServer(s -> BarkMemory.shared(player(s)).hasMark(HELPED)), "the help reply set the shared mark");
        check(server.computeOnServer(s -> Barks.sceneOf(entity(s, smith)).isEmpty()), "the smith is free again");
        // The thanks lingers and leaves as usual, so the second greeting shows alone.
        context.waitFor(mc -> ClientBubbles.forEntity(smith).isEmpty() && ClientReplies.under(new ClientSpeaker.OfEntity(smith)) == null,
                600);
    }

    /**
     * barks-triggers-again: the player turns back to the smith and right-clicks it again. The smith has met them, so the
     * conversation starts at "again": "Back again?", with the same replies under it, and again no merchant screen opens.
     * "Just passing through." ends it, and the smith is removed.
     */
    private static void again(ClientGameTestContext context, TestServerContext server, int smith, int ground) {
        look(server, ground);
        context.waitTicks(5);
        ClientReplies.ReplySet set = rightClick(context, server, smith);
        shoot(context, smith, set, AGAIN, "barks-triggers-again");

        pick(context, set, BYE);
        waitOnServer(context, server, s -> Barks.sceneOf(entity(s, smith)).isEmpty(), "the second conversation ends");
        // Discarded, so no death smoke; the client forgets what is left of its bubbles.
        server.runOnServer(s -> entity(s, smith).discard());
        context.runOnClient(mc -> {
            ClientBubbles.clear();
            ClientReplies.clear();
        });
        context.waitTicks(5);
    }

    /**
     * barks-triggers-place: a platform 48 blocks east, high above the ground: a step of bottom slabs at y 99, whose top is
     * under ruins' band, then stone at y 99 and slabs at y 100, so a walk south climbs to y 100.5. The player is put on the
     * lowest step, where the place's checks find them outside, then walks up with the forward key, as a player would: their
     * feet go into the band, and ruins' narrator line shows at its spot on the screen, drawn with the HUD. The clock is held
     * once it has typed. The platform is taken down after.
     */
    private static void place(ClientGameTestContext context, TestServerContext server, TestSingleplayerContext singleplayer,
            int ground) {
        int x = PLACE_X;
        server.runCommand("fill " + (x - 2) + " 99 -2 " + (x + 2) + " 99 1 minecraft:smooth_stone_slab[type=bottom]");
        server.runCommand("fill " + (x - 2) + " 99 2 " + (x + 2) + " 99 3 minecraft:stone");
        server.runCommand("fill " + (x - 2) + " 100 4 " + (x + 2) + " 100 12 minecraft:smooth_stone_slab[type=bottom]");
        server.runCommand("tp @p " + x + ".5 99.5 -1.5 0 0");
        singleplayer.getConnection().waitForChunksRender();
        context.waitTicks(30); // three of the place's checks, each of which finds the player outside
        double before = server.computeOnServer(s -> player(s).getY());
        check(before < 100, "the player starts under the band: " + before);
        check(screenSpots(context).isEmpty(), "and nothing shows on the screen");

        // The HUD shows, as screen spots' bubbles are drawn with it, with the chat cleared of the game mode's message.
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        hud(context, true);
        context.getInput().holdKey(options -> options.keyUp);
        try {
            context.waitFor(mc -> Objects.requireNonNull(mc.player).getY() > 100.25, 100);
        } finally {
            context.getInput().releaseKey(options -> options.keyUp);
        }
        context.waitFor(mc -> screenSpots().stream().anyMatch(ClientChecks::typed), 200);
        double inside = server.computeOnServer(s -> player(s).getY());
        check(inside >= 100 && inside <= 110, "the player walked into the band: " + inside);
        context.waitTicks(4);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        List<ClientSpeaker> spots = screenSpots(context);
        check(spots.size() == 1, "one screen spot speaks: " + spots);
        ClientSpeaker spot = spots.getFirst();
        List<String> said = context.computeOnClient(mc -> ClientBubbles.forSpeaker(spot).stream().map(e -> e.bubble().line().plainText()).toList());
        check(said.equals(List.of(RUINS)), "it says ruins' line: " + said);
        boolean drawn = context.computeOnClient(mc -> ScreenBubbles.lastFrame().stream().anyMatch(d -> d.state().speaker().equals(spot)));
        check(drawn, "and its bubble is drawn on the screen");
        screenshot(context, "barks-triggers-place");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        hud(context, false);
        context.waitFor(mc -> screenSpots().isEmpty(), 400);
        server.runCommand("tp @p " + x + ".5 " + ground + " 0.5 0 0");
        server.runCommand("fill " + (x - 2) + " 99 -2 " + (x + 2) + " 100 12 minecraft:air");
        context.waitTicks(5);
    }

    /**
     * barks-triggers-chatter: three villagers tagged {@code chatty}, 7 blocks in front of the player and 4.5 apart, so their
     * bubbles don't overlap, 48 blocks west. Each tick from their arrival, the check notes which of them show a bubble: each
     * first speaks within the chatter's 5 seconds of being found, each at a moment of its own. The screenshot is taken, with
     * the clock held, as the first to speak is past the middle of typing its line, its bubble drawn in full. Their first lines
     * don't all start on the same tick, and each is one of {@code villager_chatter}'s. The villagers are removed after.
     */
    private static void chatter(ClientGameTestContext context, TestServerContext server, TestSingleplayerContext singleplayer,
            int ground) {
        double x = CHATTER_X + 0.5;
        server.runCommand("tp @p " + x + " " + ground + " 0.5 0 0");
        singleplayer.getConnection().waitForChunksRender();
        context.waitTicks(10);
        // Facing south, +x is on the left.
        for (double across : new double[] {4.5, 0, -4.5}) {
            server.runCommand("summon villager " + (x + across) + " " + ground + " 7.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"chatty\",\""
                    + CHATTY + "\"]}");
        }
        List<Integer> villagers = server.computeOnServer(s -> s.overworld()
                .getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains(CHATTY)).stream()
                .sorted(Comparator.<Entity>comparingDouble(Entity::getX).reversed()).map(Entity::getId).toList());
        check(villagers.size() == 3, "three chatty villagers: " + villagers);

        Watch watch = new Watch(context, villagers);
        boolean shot = false;
        while (watch.firstLines.size() < villagers.size() || !shot) {
            check(watch.ticks < 400, "the three chatter within 400 ticks: " + watch.firstLines);
            watch.tick();
            if (!shot && !watch.firstLines.isEmpty()) {
                int first = watch.firstLines.keySet().iterator().next();
                if (context.computeOnClient(mc -> pastHalfway(first))) {
                    freeze(context, watch, context.computeOnClient(mc -> ClientBubbles.now()));
                    ClientBubble bubble = context.computeOnClient(mc -> ClientBubbles.forEntity(first).getLast().bubble());
                    int revealed = bubble.revealedSoFar().get();
                    check(revealed > 0 && revealed < bubble.line().glyphs().size(),
                            "the first to speak is mid-line: " + revealed + " of " + bubble.line().glyphs().size());
                    // In full: the two at the sides stand about 8.4 blocks off, just past where the far fade starts, at 8,
                    // which leaves them over 99.8% there.
                    List<BubbleRenderState> drawn = states(context, first);
                    check(drawn.size() == 1 && drawn.getFirst().alpha() > 0.99f, "its bubble is drawn in full: "
                            + drawn.stream().map(BubbleRenderState::alpha).toList());
                    screenshot(context, "barks-triggers-chatter");
                    context.runOnClient(mc -> ClientBubbles.unfreeze());
                    shot = true;
                }
            }
        }
        check(new HashSet<>(watch.firstLines.values()).size() > 1,
                "the three's first lines don't all start on the same tick: " + watch.firstLines);
        check(CHATTER.containsAll(watch.said), "each says one of villager_chatter's lines: " + watch.said);

        server.runOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains(CHATTY))
                .forEach(Entity::discard));
        context.runOnClient(mc -> ClientBubbles.clear());
        context.waitTicks(5);
    }

    /**
     * Right-clicks the smith with the client's use key, with the crosshair on it, and waits until the conversation's
     * replies show under it. Every tick until they do, the client's screen is no merchant screen; and the server has the
     * smith in the trigger's conversation, trading with no one.
     */
    private static ClientReplies.ReplySet rightClick(ClientGameTestContext context, TestServerContext server, int smith) {
        boolean aimed = context.computeOnClient(mc -> mc.hitResult instanceof EntityHitResult hit && hit.getEntity().getId() == smith);
        check(aimed, "the crosshair is on the smith: " + context.computeOnClient(mc -> String.valueOf(mc.hitResult)));
        AtomicBoolean trading = new AtomicBoolean();
        ClientSpeaker key = new ClientSpeaker.OfEntity(smith);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitFor(mc -> {
            if (mc.gui.screen() instanceof MerchantScreen) {
                trading.set(true);
            }
            return ClientReplies.under(key) != null;
        }, 400);
        check(!trading.get(), "no merchant screen opened");
        boolean serverTrading = server.computeOnServer(s -> player(s).containerMenu instanceof MerchantMenu
                || ((Villager) entity(s, smith)).getTradingPlayer() != null);
        check(!serverTrading, "the server opened no trading");
        check(server.computeOnServer(s -> Barks.sceneOf(entity(s, smith)).isPresent()), "the click started the smith's conversation");
        return Objects.requireNonNull(context.computeOnClient(mc -> ClientReplies.under(key)));
    }

    /**
     * Holds the clock once a set's three replies have arrived, checks that they are the conversation's and are drawn under
     * the asking line, which reads as given, and takes the screenshot.
     */
    private static void shoot(ClientGameTestContext context, int smith, ClientReplies.ReplySet set, String asking, String name) {
        freeze(context, set.shownAt() + 2L * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1);
        List<String> texts = context.computeOnClient(mc -> set.replies().stream().map(r -> r.bubble().line().plainText()).toList());
        check(texts.equals(REPLIES), "the smith's replies: " + texts);
        List<BubbleRenderState> drawn = context.computeOnClient(mc -> replies(smith));
        check(drawn.size() == 3 && drawn.stream().allMatch(r -> Math.abs(r.alpha() - r.strength()) < 0.01f),
                "the three replies are drawn, fully shown, each at its strength: "
                        + drawn.stream().map(r -> r.alpha() + " at " + r.strength()).toList());
        SpeakerBubbles.Entry<ClientBubble> question = context.computeOnClient(mc -> ClientBubbles.forEntity(smith).stream()
                .filter(e -> e.lineId() == set.askingLineId()).findFirst().orElse(null));
        check(question != null && question.bubble().line().plainText().equals(asking), "the replies hang under \"" + asking + "\": "
                + (question == null ? null : question.bubble().line().plainText()));
        List<BubbleRenderState> lines = states(context, smith).stream().filter(s -> s.reply() < 0).toList();
        check(lines.size() == 1 && lines.getFirst().lineId() == set.askingLineId(), "and it is the smith's one line drawn: " + lines.size());
        screenshot(context, name);
        context.runOnClient(mc -> ClientBubbles.unfreeze());
    }

    /**
     * Picks a reply by its id with {@link BarkClientReplies#pick}, with no aim, as a mod's client test does, and waits until
     * the server has accepted it: the set closes with that reply picked. This check is about triggers, not aim, which
     * {@link BarksRepliesCheck} checks.
     */
    private static void pick(ClientGameTestContext context, ClientReplies.ReplySet set, String id) {
        BarkClientReplies.Result result = context.computeOnClient(mc -> BarkClientReplies.pick(id));
        check(result == BarkClientReplies.Result.PICKED, "the pick of " + id + " is sent: " + result);
        context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
        String picked = set.picked() < 0 ? null : set.replies().get(set.picked()).id();
        check(id.equals(picked), "the server picked " + id + ": " + set.picked() + ", " + picked);
    }

    /** Whether the entity's newest bubble has typed half its glyphs or more, but not all. Called on the client thread. */
    private static boolean pastHalfway(int speaker) {
        List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forEntity(speaker);
        if (entries.isEmpty()) {
            return false;
        }
        ClientBubble newest = entries.getLast().bubble();
        int revealed = newest.revealedSoFar().get();
        return revealed * 2 >= newest.line().glyphs().size() && revealed < newest.line().glyphs().size();
    }

    /**
     * Notes, tick by tick, which of some villagers show a bubble: the tick each first did, from the watch's start, and the
     * text of its newest bubble as it first did.
     */
    private static final class Watch {
        private final ClientGameTestContext context;
        private final List<Integer> villagers;
        /** The tick each villager first showed a bubble at, by entity id. */
        final Map<Integer, Integer> firstLines = new LinkedHashMap<>();
        /** What each first said, in the order they first spoke. */
        final List<String> said = new ArrayList<>();
        /** The ticks waited so far. */
        int ticks;

        Watch(ClientGameTestContext context, List<Integer> villagers) {
            this.context = context;
            this.villagers = villagers;
        }

        /** Waits a tick and notes who has started speaking. */
        void tick() {
            context.waitTick();
            ticks++;
            Map<Integer, String> showing = context.computeOnClient(mc -> {
                Map<Integer, String> found = new LinkedHashMap<>();
                for (int villager : villagers) {
                    List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forEntity(villager);
                    if (!entries.isEmpty()) {
                        found.put(villager, entries.getLast().bubble().line().plainText());
                    }
                }
                return found;
            });
            showing.forEach((villager, text) -> {
                if (firstLines.putIfAbsent(villager, ticks) == null) {
                    said.add(text);
                }
            });
        }
    }

    /** Waits until something holds on the server, checked on the server thread each tick, for up to 600 ticks. */
    private static void waitOnServer(ClientGameTestContext context, TestServerContext server, Predicate<MinecraftServer> holds,
            String what) {
        for (int tick = 0; !server.computeOnServer(holds::test); tick++) {
            check(tick < 600, what + " within 600 ticks");
            context.waitTick();
        }
    }

    /** The screen spots that show a bubble. */
    private static List<ClientSpeaker> screenSpots(ClientGameTestContext context) {
        return context.computeOnClient(mc -> screenSpots());
    }

    /** The screen spots that show a bubble. Called on the client thread. */
    private static List<ClientSpeaker> screenSpots() {
        return ClientBubbles.all().entrySet().stream()
                .filter(e -> e.getKey() instanceof ClientSpeaker.OnScreen && !e.getValue().entries().isEmpty())
                .map(Map.Entry::getKey).toList();
    }

    /** The entity's bubble that reads a text, or null. Called on the client thread. */
    private static SpeakerBubbles.@Nullable Entry<ClientBubble> bubble(int speaker, String text) {
        return ClientBubbles.forEntity(speaker).stream().filter(e -> e.bubble().line().plainText().equals(text)).findFirst()
                .orElse(null);
    }

    /** Stops the clock at a tick and draws a frame there. */
    private static void freeze(ClientGameTestContext context, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
    }

    /** Stops the clock at a tick and draws a frame there, the watch noting that tick as any other. */
    private static void freeze(ClientGameTestContext context, Watch watch, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        watch.tick();
    }

    /** Puts the player back where the smith's checks start, facing it, on the server. */
    private static void look(TestServerContext server, int ground) {
        server.runCommand("tp @p 0.5 " + ground + " 0.5 0 0");
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static Entity entity(MinecraftServer server, int id) {
        return Objects.requireNonNull(server.overworld().getEntity(id));
    }
}
