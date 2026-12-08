package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.aimAt;
import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.say;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.stop;
import static net.slk.barks.test.ClientChecks.typed;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.Barks;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ReplyLayout;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * Skinned bubbles, drawn as one texture each, from the test pack's skins: {@code barks_test:wood_sign}, with every part of
 * a skin, hung from chains drawn above its box, and {@code barks_test:wood_sign_minimal}, with only the box and the tail.
 * The scenes are over a villager named Brann, 4 blocks away, first person with the HUD hidden, and two villagers with no
 * name, who step in 3 blocks to his left and right for the scenes that need them. Each is shot as {@code skins-<scene>}.
 *
 * <p>In each of the two skins, as the player's pick ({@code skins-full-...} and {@code skins-minimal-...}):
 * <ul>
 *   <li>{@code short}: a short line, given no name, so it has no tab;
 *   <li>{@code tab}: two lines with Brann's name on the tab and a diamond's picture;
 *   <li>{@code stack}: three lines stacked, each older one stepping back; the full sign's chains take room above each;
 *   <li>{@code shapes}: a thought on the left, Brann's shout and a whisper on the right, each in the full sign's own art
 *       for its shape, or the minimal sign with Barks's dots, jags and sizes;
 *   <li>{@code edges}: an angry, spiky line on the left and a sad, droopy one on the right, in the full sign's edge art, or
 *       cut into the minimal sign's outline;
 *   <li>{@code replies}: three replies under Brann's question, the middle one aimed at and lit; for the full sign, then
 *       {@code skins-full-picked}, the middle one picked, its shade over its chains too.
 * </ul>
 * Then, with the player's pick the full sign or else Default:
 * <ul>
 *   <li>{@code fading}: Brann's line halfway through fading out, a cow hanging in the air behind it showing through it;
 *   <li>{@code rule}: a wandering trader, whom the test pack's rule gives the full sign through the entity type tag
 *       {@code barks_test:skinned}, beside a villager in Default;
 *   <li>{@code requested}: Brann's line asking for the full sign, beside a villager's in Default;
 *   <li>{@code npc-skins-off}: with Show NPC Skins off, the trader and Brann's asking line both in Default;
 *   <li>{@code redraw}: Brann's line in Default, which the test mod's built-in pack, turned on for this scene alone,
 *       redraws as a comic bubble ({@code barks:default});
 *   <li>{@code animated}: Brann's line asking for {@code barks_test:wood_sign_animated}, whose middle moves through four
 *       frames of grain;
 *   <li>{@code overlap}: with the villagers gone, four points: on the left a plain bubble in front of a skinned one, which
 *       shows through the plain box; on the right a skinned one in front of a plain one, which it covers; then
 *       {@code overlap-fading}, the right's skinned bubble halfway through fading out, the plain one behind it through it;
 *   <li>{@code screen}: a line asking for the full sign on the HUD, with the HUD shown.
 * </ul>
 * Each scene checks the looks it shows, and nothing may log an exception. Everything a scene changes, the config and the
 * pack, is put back, so the checks after it see the defaults.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksSkinsCheck implements FabricClientGameTest {
    /** The test pack's sign, with every part. */
    static final Identifier WOOD_SIGN = Identifier.fromNamespaceAndPath("barks_test", "wood_sign");
    /** The test pack's sign with only the required parts. */
    static final Identifier MINIMAL = Identifier.fromNamespaceAndPath("barks_test", "wood_sign_minimal");
    /** The test pack's sign in four frames, which joins no player's list. */
    static final Identifier ANIMATED = Identifier.fromNamespaceAndPath("barks_test", "wood_sign_animated");
    /** Default's id, which the test mod's built-in pack redraws. */
    private static final Identifier DEFAULT = Identifier.fromNamespaceAndPath("barks", "default");
    /** How many rows the full sign's chains reach above its box: its outline's top. */
    private static final int CHAINS = 5;
    private static final String BRANN = "@e[tag=skins_brann]";
    private static final String LEFT = "@e[tag=skins_left]";
    private static final String RIGHT = "@e[tag=skins_right]";
    private static final String TRADER = "@e[type=wandering_trader]";
    private static final String NAME = "Brann";
    /** The styles check's line: a diamond's picture, then the word in aqua, and a word in gold, over two rows. */
    private static final String LINE =
            "Bring me three <item:minecraft:diamond></item> <aqua>diamonds</aqua> and I'll forge you a <gold>blade</gold>.";
    private static final List<String> STACK = List.of("Morning!", "The harvest came in early this year.", "Come and see the pumpkins!");
    /** Where the HUD's line stands: halfway across, a quarter down. */
    private static final float SCREEN_X = 0.5f;
    private static final float SCREEN_Y = 0.25f;
    /**
     * Where the villagers on the left and the right stand while they are in a scene: 3 blocks either side of Brann, as the
     * player sees them. The player faces south, so east, the higher x, is on the left.
     */
    private static final double LEFT_X = 3.5;
    private static final double RIGHT_X = -2.5;

    /** A skin shot as the player's pick, by the name its screenshots carry. */
    private record Pick(String name, Identifier skin, boolean chains) {}

    /** The speakers, by entity id. */
    private record Cast(int brann, int left, int right, int trader) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksSkinsCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            // Creative, so a reply 4 blocks off is within the player's reach and lights up when aimed at.
            server.runCommand("gamemode creative @p");
            look(server);
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 "
                    + "{NoAI:1b,Rotation:[180f,0f],CustomName:\"" + NAME + "\",CustomNameVisible:1b,Tags:[\"skins_brann\"]}");
            // the others wait behind the player, out of sight, until a scene needs them
            server.runCommand("execute at @p run summon villager " + LEFT_X + " ~ -6.5 {NoAI:1b,Tags:[\"skins_left\"]}");
            server.runCommand("execute at @p run summon villager " + RIGHT_X + " ~ -6.5 {NoAI:1b,Tags:[\"skins_right\"]}");
            server.runCommand("execute at @p run summon wandering_trader 0.5 ~ -8.5 {NoAI:1b}");
            Cast cast = server.computeOnServer(s -> new Cast(tagged(s, "skins_brann"), tagged(s, "skins_left"),
                    tagged(s, "skins_right"), s.overworld().getEntities(EntityTypes.WANDERING_TRADER, t -> true).getFirst().getId()));
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            for (Pick pick : List.of(new Pick("full", WOOD_SIGN, true), new Pick("minimal", MINIMAL, false))) {
                configure(context, c -> c.skin = pick.skin().toString());
                shortLine(context, server, cast, pick);
                tab(context, server, cast, pick);
                stack(context, server, cast, pick);
                shapes(context, server, cast, pick);
                edges(context, server, cast, pick);
                replies(context, server, cast, pick);
            }
            configure(context, c -> c.skin = WOOD_SIGN.toString());
            fading(context, server, cast);
            configure(context, c -> { });
            rule(context, server, cast);
            requested(context, server, cast);
            npcSkinsOff(context, server, cast);
            configure(context, c -> { });
            redraw(context, server, cast);
            animated(context, server, cast);
            server.runOnServer(s -> List.<EntityType<?>>of(EntityTypes.VILLAGER, EntityTypes.WANDERING_TRADER)
                    .forEach(type -> s.overworld().getEntities(type, e -> true).forEach(Entity::discard)));
            context.waitTicks(5);
            overlap(context, server);
            screen(context, server);
        } finally {
            // each step runs even when the one before it throws: the pack goes off and the HUD and the log come back
            try {
                context.runOnClient(mc -> {
                    ClientBubbles.unfreeze();
                    BarksConfig.setClient(original);
                    ClientBubbles.clear();
                    ClientReplies.clear();
                });
            } finally {
                try {
                    if (context.computeOnClient(mc -> mc.getResourcePackRepository().getSelectedIds().contains(packId()))) {
                        redrawPack(context, false);
                    }
                } finally {
                    hud(context, true);
                    root.removeAppender(thrown);
                    thrown.stop();
                }
            }
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /** {@code skins-<pick>-short}: Brann's short line, given no name, so it has no tab. */
    private static void shortLine(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        say(context, server, cast.brann(), BRANN, quoted("Good morning!") + " {speaker_name:\"\",duration:200}");
        BubbleRenderState bubble = only(context, cast.brann());
        check(wears(bubble, pick.skin()), pick.name() + ": the short line is in the skin: " + bubble.painted().style());
        check(bubble.painted().tabText() == null, pick.name() + ": and has no tab, as the line gives no name");
        screenshot(context, "skins-" + pick.name() + "-short");
        stop(context, server, cast.brann(), BRANN);
    }

    /** {@code skins-<pick>-tab}: two lines with Brann's name on the tab and a diamond's picture. */
    private static void tab(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        say(context, server, cast.brann(), BRANN, quoted(LINE) + " {duration:200}");
        BubbleRenderState bubble = only(context, cast.brann());
        check(wears(bubble, pick.skin()), pick.name() + ": the line is in the skin: " + bubble.painted().style());
        check(named(bubble), pick.name() + ": and carries Brann's name on its tab");
        int lineHeight = context.computeOnClient(mc -> mc.font.lineHeight);
        check(bubble.painted().box().textHeight() > lineHeight, pick.name() + ": over two rows: " + bubble.painted().box().textHeight());
        check(Arrays.stream(bubble.pictures()).filter(Objects::nonNull).count() == 1, pick.name() + ": with the diamond's picture");
        screenshot(context, "skins-" + pick.name() + "-tab");
        stop(context, server, cast.brann(), BRANN);
    }

    /**
     * {@code skins-<pick>-stack}: three quick lines stack up, the newest at the bottom with the tail and the tab. Each older
     * one steps back, and above each the full sign keeps room for its chains, and the minimal sign none.
     */
    private static void stack(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        for (int i = 0; i < STACK.size(); i++) {
            server.runCommand("bark say " + BRANN + " " + quoted(STACK.get(i)) + " {duration:" + (i < STACK.size() - 1 ? 1 : 200) + "}");
        }
        context.waitFor(mc -> ClientBubbles.forEntity(cast.brann()).size() == 3 && typed(cast.brann()), 200);
        context.waitTicks(4);
        List<BubbleRenderState> stack = states(context, cast.brann()).stream()
                .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).toList();
        check(stack.size() == 3 && stack.stream().allMatch(b -> wears(b, pick.skin())),
                pick.name() + ": the three lines are drawn in the skin: " + stack.size());
        check(stack.get(0).scale() < stack.get(1).scale() && stack.get(1).scale() < stack.get(2).scale()
                        && stack.get(2).painted().tail() && named(stack.get(2)),
                pick.name() + ": each older bubble steps back, and the newest has the tail and the tab: "
                        + stack.stream().map(BubbleRenderState::scale).toList());
        int room = pick.chains() ? -CHAINS : 0;
        check(stack.get(0).painted().top() == room && stack.get(1).painted().top() == room,
                pick.name() + ": the older bubbles keep " + -room + " rows above the box for the art there: "
                        + stack.stream().map(b -> b.painted().top()).toList());
        screenshot(context, "skins-" + pick.name() + "-stack");
        stop(context, server, cast.brann(), BRANN);
    }

    /** {@code skins-<pick>-shapes}: a thought on the left, Brann's shout, and a whisper on the right. */
    private static void shapes(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        place(context, server, LEFT, cast.left(), LEFT_X);
        place(context, server, RIGHT, cast.right(), RIGHT_X);
        server.runCommand("bark say " + LEFT + " " + quoted("Will it rain?") + " {shape:\"thought\",duration:200}");
        server.runCommand("bark say " + BRANN + " " + quoted("Watch out!") + " {shape:\"shout\",duration:200}");
        server.runCommand("bark say " + RIGHT + " " + quoted("Psst... here.") + " {shape:\"whisper\",duration:200}");
        allTyped(context, cast.left(), cast.brann(), cast.right());
        check(shaped(context, cast.left(), pick, BarkShape.THOUGHT) && shaped(context, cast.brann(), pick, BarkShape.SHOUT)
                && shaped(context, cast.right(), pick, BarkShape.WHISPER), pick.name() + ": a thought, a shout and a whisper in the skin");
        screenshot(context, "skins-" + pick.name() + "-shapes");
        server.runCommand("bark stop " + LEFT);
        server.runCommand("bark stop " + RIGHT);
        stop(context, server, cast.brann(), BRANN);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty() && ClientBubbles.forEntity(cast.right()).isEmpty(), 60);
    }

    /** {@code skins-<pick>-edges}: an angry, spiky line on the left, and a sad, droopy one on the right. */
    private static void edges(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        server.runCommand("bark say " + LEFT + " " + quoted("Get out of my forge!") + " {emotion:\"barks:angry\",duration:200}");
        server.runCommand("bark say " + RIGHT + " " + quoted("Nobody even noticed...") + " {emotion:\"barks:sad\",duration:200}");
        allTyped(context, cast.left(), cast.right());
        check(edged(context, cast.left(), pick, BarkEdge.Move.SPIKY) && edged(context, cast.right(), pick, BarkEdge.Move.DROOPY),
                pick.name() + ": a spiky and a droopy line in the skin");
        screenshot(context, "skins-" + pick.name() + "-edges");
        server.runCommand("bark stop " + LEFT);
        server.runCommand("bark stop " + RIGHT);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty() && ClientBubbles.forEntity(cast.right()).isEmpty(), 60);
        away(context, server, LEFT, LEFT_X);
        away(context, server, RIGHT, RIGHT_X);
    }

    /**
     * {@code skins-<pick>-replies}: three replies under Brann's question, in the skin of the line they hang under, the middle
     * one aimed at and lit and the others at half strength. For the full sign, then {@code skins-full-picked}: the middle one
     * picked, its shade over the whole reply, its chains too.
     */
    private static void replies(ClientGameTestContext context, TestServerContext server, Cast cast, Pick pick) {
        BarkConversationHandle talk = server.computeOnServer(s -> Barks.talk(conversation(s, cast.brann()), player(s)));
        ClientReplies.ReplySet set = waitForReplies(context, cast.brann());
        long arrived = set.shownAt() + 2L * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1;
        context.waitFor(mc -> ClientBubbles.now() >= arrived, 60);
        aimAt(context, cast.brann(), 1);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        List<BubbleRenderState> replies = context.computeOnClient(mc -> ClientChecks.replies(cast.brann()));
        check(replies.size() == 3 && replies.stream().allMatch(r -> wears(r, pick.skin())),
                pick.name() + ": the three replies are in the skin: " + replies.size());
        check(replies.stream().map(BubbleRenderState::texture).distinct().count() == 3, pick.name() + ": each from a texture of its own");
        check(replies.get(1).painted().lit() && replies.get(1).strength() == 1f && replies.get(1).alpha() > 0.99f,
                pick.name() + ": the middle one is aimed at and lit, whole");
        check(replies.get(0).strength() == ReplyLayout.DIMMED && replies.get(2).strength() == ReplyLayout.DIMMED,
                pick.name() + ": the others are at half strength");
        screenshot(context, "skins-" + pick.name() + "-replies");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        if (pick.chains()) {
            context.getInput().pressKey(options -> options.keyAttack);
            context.waitFor(mc -> set.state() == ClientReplies.State.PICKED, 40);
            freeze(context, context.computeOnClient(mc -> set.closedAt()) + 2);
            BubbleRenderState picked = context.computeOnClient(mc -> ClientChecks.replies(cast.brann()).stream()
                    .filter(r -> r.reply() == 1).findFirst().orElse(null));
            check(picked != null && wears(picked, pick.skin()) && picked.painted().shade() != 0 && picked.painted().top() == -CHAINS,
                    "the picked reply is shaded, in the skin, its chains above it");
            screenshot(context, "skins-" + pick.name() + "-picked");
            context.runOnClient(mc -> ClientBubbles.unfreeze());
        }
        server.runOnServer(s -> talk.cancel());
        context.waitFor(mc -> talk.isDone(), 60);
        context.waitTicks(2);
        context.runOnClient(mc -> {
            ClientBubbles.clear();
            ClientReplies.clear();
        });
        look(server);
        context.waitTicks(3);
    }

    /** {@code skins-fading}: Brann's line in the full sign halfway through fading out, a cow behind showing through it. */
    private static void fading(ClientGameTestContext context, TestServerContext server, Cast cast) {
        // a cow hanging in the air far behind, where the line is on screen: what shows through it
        server.runCommand("execute at @p run summon cow 0.5 ~2.7 9.5 {NoAI:1b,NoGravity:1b,Rotation:[90f,0f]}");
        say(context, server, cast.brann(), BRANN, quoted(LINE) + " {duration:200}");
        freeze(context, context.computeOnClient(mc -> halfGone(ClientBubbles.forEntity(cast.brann()).getLast())));
        BubbleRenderState faded = only(context, cast.brann());
        check(faded.alpha() < 0.9f && faded.alpha() > 0.1f, "the line is fading: " + faded.alpha());
        check(wears(faded, WOOD_SIGN), "and still drawn from its texture");
        screenshot(context, "skins-fading");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        stop(context, server, cast.brann(), BRANN);
        server.runOnServer(s -> s.overworld().getEntities(EntityTypes.COW, cow -> true).forEach(Entity::discard));
    }

    /**
     * {@code skins-rule}: the wandering trader, in the right villager's place, whom the test pack's rule gives the full sign
     * through the tag {@code barks_test:skinned}, beside the left villager, whom no rule holds, in the player's Default.
     */
    private static void rule(ClientGameTestContext context, TestServerContext server, Cast cast) {
        place(context, server, LEFT, cast.left(), LEFT_X);
        place(context, server, TRADER, cast.trader(), RIGHT_X);
        check(context.computeOnClient(mc -> ruleFor(mc, cast.trader()).equals(Optional.of(WOOD_SIGN))
                        && ruleFor(mc, cast.left()).isEmpty() && ruleFor(mc, cast.brann()).isEmpty()),
                "the pack's rule holds the trader, by its tag, and no villager");
        server.runCommand("bark say " + LEFT + " " + quoted("Lovely weather today.") + " {duration:200}");
        server.runCommand("bark say " + TRADER + " " + quoted("Wares from far away!") + " {duration:200}");
        allTyped(context, cast.left(), cast.trader());
        check(wears(only(context, cast.trader()), WOOD_SIGN), "the trader's line is in the sign its rule gives");
        check(isDefault(only(context, cast.left())), "the villager's is in the player's Default");
        screenshot(context, "skins-rule");
        server.runCommand("bark stop " + LEFT);
        server.runCommand("bark stop " + TRADER);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty() && ClientBubbles.forEntity(cast.trader()).isEmpty(), 60);
    }

    /** {@code skins-requested}: Brann's line, which asks for the full sign, beside the left villager's in Default. */
    private static void requested(ClientGameTestContext context, TestServerContext server, Cast cast) {
        server.runCommand("bark say " + LEFT + " " + quoted("Nice weather.") + " {duration:200}");
        sayInSkin(server, cast.brann(), "I asked for the sign.", WOOD_SIGN);
        allTyped(context, cast.left(), cast.brann());
        check(wears(only(context, cast.brann()), WOOD_SIGN), "Brann's line is in the sign it asks for");
        check(isDefault(only(context, cast.left())), "the villager's is in the player's Default");
        sideBySide(context, cast.brann(), cast.left());
        screenshot(context, "skins-requested");
        server.runCommand("bark stop " + LEFT);
        stop(context, server, cast.brann(), BRANN);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.left()).isEmpty(), 60);
        away(context, server, LEFT, LEFT_X);
    }

    /** {@code skins-npc-skins-off}: with Show NPC Skins off, the trader's line and Brann's asking line, both in Default. */
    private static void npcSkinsOff(ClientGameTestContext context, TestServerContext server, Cast cast) {
        configure(context, c -> c.npcSkins = false);
        server.runCommand("bark say " + TRADER + " " + quoted("Wares from afar!") + " {duration:200}");
        sayInSkin(server, cast.brann(), "I asked for the sign.", WOOD_SIGN);
        allTyped(context, cast.trader(), cast.brann());
        check(isDefault(only(context, cast.trader())) && isDefault(only(context, cast.brann())),
                "with Show NPC Skins off, neither the rule nor the request is drawn: both lines are in Default");
        sideBySide(context, cast.brann(), cast.trader());
        screenshot(context, "skins-npc-skins-off");
        server.runCommand("bark stop " + TRADER);
        stop(context, server, cast.brann(), BRANN);
        context.waitFor(mc -> ClientBubbles.forEntity(cast.trader()).isEmpty(), 60);
        away(context, server, TRADER, RIGHT_X);
    }

    /**
     * {@code skins-redraw}: the test mod's built-in pack, turned on for this scene alone, redraws Default as a comic bubble,
     * so Brann's line in the player's Default wears it. Turned off again, Default is Barks's own once more.
     */
    private static void redraw(ClientGameTestContext context, TestServerContext server, Cast cast) {
        check(context.computeOnClient(mc -> Skins.current().skin(DEFAULT).isEmpty()), "Default is not redrawn while the pack is off");
        redrawPack(context, true);
        check(context.computeOnClient(mc -> Skins.current().skin(DEFAULT).isPresent()), "the pack redraws Default");
        say(context, server, cast.brann(), BRANN, quoted("Default, redrawn by a pack.") + " {duration:200}");
        check(wears(only(context, cast.brann()), DEFAULT), "Brann's line in Default wears the pack's redraw");
        screenshot(context, "skins-redraw");
        stop(context, server, cast.brann(), BRANN);
        redrawPack(context, false);
        check(context.computeOnClient(mc -> Skins.current().skin(DEFAULT).isEmpty()), "with the pack off, Default is Barks's own again");
    }

    /** {@code skins-animated}: Brann's line in the animated sign, whose art moves on a frame every 3 ticks. */
    private static void animated(ClientGameTestContext context, TestServerContext server, Cast cast) {
        sayInSkin(server, cast.brann(), "The grain in this sign moves!", ANIMATED);
        allTyped(context, cast.brann());
        long now = context.computeOnClient(mc -> ClientBubbles.now());
        freeze(context, now);
        BubbleRenderState first = only(context, cast.brann());
        freeze(context, now + 3);
        BubbleRenderState next = only(context, cast.brann());
        check(wears(first, ANIMATED) && wears(next, ANIMATED), "the line is in the animated sign");
        check(first.painted().box().artFrame() != next.painted().box().artFrame(),
                "its art is on a new frame 3 ticks later: " + first.painted().box().artFrame() + " and " + next.painted().box().artFrame());
        screenshot(context, "skins-animated");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        stop(context, server, cast.brann(), BRANN);
    }

    /**
     * {@code skins-overlap} and {@code skins-overlap-fading}: on the left a plain bubble in front of a skinned one, on the
     * right a skinned one in front of a plain one, which then fades out. The bubbles behind are faded and drawn as behind,
     * as a nearer speaker's bubble covers them, and the skinned one in front is neither.
     */
    private static void overlap(ClientGameTestContext context, TestServerContext server) {
        double eye = server.computeOnServer(s -> player(s).getEyeY());
        Vec3 farSign = new Vec3(2.7, eye - 0.6, 9.5);
        Vec3 nearPlain = new Vec3(2.1, eye - 0.5, 5.0);
        Vec3 farPlain = new Vec3(-1.7, eye - 0.6, 9.5);
        Vec3 nearSign = new Vec3(-1.1, eye - 0.5, 5.0);
        String text = "A long line, so the two bubbles on this side overlap one another.";
        server.runOnServer(s -> {
            Barks.say(BarkSpeaker.at(s.overworld(), farSign), Bark.of(Component.literal(text)).skin(WOOD_SIGN).duration(400));
            Barks.say(BarkSpeaker.at(s.overworld(), nearPlain), Bark.of(Component.literal("Plain, in front of the sign.")).duration(400));
            Barks.say(BarkSpeaker.at(s.overworld(), farPlain), Bark.of(Component.literal(text)).duration(400));
            Barks.say(BarkSpeaker.at(s.overworld(), nearSign),
                    Bark.of(Component.literal("A sign, in front of the plain one.")).skin(WOOD_SIGN).duration(150));
        });
        List<ClientSpeaker> points = List.of(new ClientSpeaker.AtPoint(farSign), new ClientSpeaker.AtPoint(nearPlain),
                new ClientSpeaker.AtPoint(farPlain), new ClientSpeaker.AtPoint(nearSign));
        context.waitFor(mc -> points.stream().allMatch(ClientChecks::typed), 200);
        context.waitTicks(10);
        BubbleRenderState behind = onlyAt(context, points.get(0));
        BubbleRenderState inFront = onlyAt(context, points.get(3));
        check(wears(behind, WOOD_SIGN) && behind.behind() && behind.occlusion() < 1f,
                "the left's sign is behind the plain bubble: " + behind.occlusion());
        check(wears(inFront, WOOD_SIGN) && !inFront.behind() && inFront.occlusion() == 1f,
                "the right's sign is in front: " + inFront.occlusion());
        check(onlyAt(context, points.get(2)).occlusion() < 1f, "and the plain bubble behind it is faded");
        screenshot(context, "skins-overlap");
        freeze(context, context.computeOnClient(mc -> halfGone(ClientBubbles.forSpeaker(points.get(3)).getLast())));
        BubbleRenderState fading = onlyAt(context, points.get(3));
        check(fading.alpha() < 0.9f && fading.alpha() > 0.1f && !fading.behind() && fading.occlusion() == 1f,
                "the right's sign is fading, still in front: " + fading.alpha());
        screenshot(context, "skins-overlap-fading");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        server.runOnServer(s -> List.of(farSign, nearPlain, farPlain, nearSign)
                .forEach(at -> Barks.stop(BarkSpeaker.at(s.overworld(), at))));
        context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);
    }

    /** {@code skins-screen}: a line asking for the full sign on the HUD, a quarter down the screen, its chains above it. */
    private static void screen(ClientGameTestContext context, TestServerContext server) {
        ClientSpeaker spot = new ClientSpeaker.OnScreen(SCREEN_X, SCREEN_Y);
        server.runOnServer(s -> Barks.say(BarkSpeaker.onScreen(player(s), SCREEN_X, SCREEN_Y),
                Bark.of(Component.literal("A sign on the screen.")).skin(WOOD_SIGN).duration(200)));
        hud(context, true);
        context.waitFor(mc -> typed(spot), 200);
        context.waitTicks(10);
        List<ScreenBubbles.Drawn> drawn = context.computeOnClient(mc -> ScreenBubbles.lastFrame());
        check(drawn.size() == 1 && wears(drawn.getFirst().state(), WOOD_SIGN), "the HUD draws the line in the wood sign: " + drawn.size());
        check(!drawn.getFirst().state().painted().tail(), "with no tail, as a screen spot's bubble has none");
        screenshot(context, "skins-screen");
        server.runOnServer(s -> Barks.stop(BarkSpeaker.onScreen(player(s), SCREEN_X, SCREEN_Y)));
        context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);
        hud(context, false);
    }

    /** Whether a bubble wears a skin: drawn in it as one image, from a texture, with no rectangles. */
    private static boolean wears(BubbleRenderState bubble, Identifier skin) {
        BubbleRenderState.Painted look = bubble.painted();
        return look.style() instanceof SkinStyle style && style.skin().id().equals(skin) && look.image() != null
                && look.rects().isEmpty() && bubble.texture() != null;
    }

    /** Whether a bubble is in Barks's own Default, as the player's style, with no pack's redraw. */
    private static boolean isDefault(BubbleRenderState bubble) {
        return bubble.painted().style() == Styles.of(BubbleStyleKind.DEFAULT) && bubble.painted().image() == null;
    }

    /** Whether a bubble carries Brann's name on its tab. */
    private static boolean named(BubbleRenderState bubble) {
        StringBuilder name = new StringBuilder();
        if (bubble.painted().tabText() != null) {
            bubble.painted().tabText().accept((index, style, codePoint) -> {
                name.appendCodePoint(codePoint);
                return true;
            });
        }
        return name.toString().equals(NAME);
    }

    /** Whether the speaker's only bubble wears the pick's skin in a shape. */
    private static boolean shaped(ClientGameTestContext context, int speaker, Pick pick, BarkShape shape) {
        BubbleRenderState bubble = only(context, speaker);
        return wears(bubble, pick.skin()) && bubble.painted().box().shape() == shape;
    }

    /** Whether the speaker's only bubble wears the pick's skin with an edge. */
    private static boolean edged(ClientGameTestContext context, int speaker, Pick pick, BarkEdge.Move edge) {
        BubbleRenderState bubble = only(context, speaker);
        return wears(bubble, pick.skin()) && bubble.painted().box().edge().move() == edge;
    }

    /** The look the pack's rules give an entity on the client. Called on the client thread. */
    private static Optional<Identifier> ruleFor(Minecraft mc, int entity) {
        return Skins.current().ruleFor(Objects.requireNonNull(Objects.requireNonNull(mc.level).getEntity(entity)));
    }

    /** Has an entity say a line that asks for a skin, as a mod does in Java. */
    private static void sayInSkin(TestServerContext server, int speaker, String text, Identifier skin) {
        server.runOnServer(s -> Barks.say(Objects.requireNonNull(s.overworld().getEntity(speaker)),
                Bark.of(Component.literal(text)).skin(skin).duration(200)));
    }

    /** Waits until each entity's newest line is typed and its fade-in is over. */
    private static void allTyped(ClientGameTestContext context, int... speakers) {
        context.waitFor(mc -> Arrays.stream(speakers).allMatch(ClientChecks::typed), 200);
        context.waitTicks(4);
    }

    /**
     * Brings a waiting speaker, which the {@code tp} finds by the selector and the client by its entity id, into the row with
     * Brann at {@code x}, facing the player, and waits until the client's copy of it stands there, for at most 2 seconds.
     */
    private static void place(ClientGameTestContext context, TestServerContext server, String selector, int speaker, double x) {
        server.runCommand("execute at @p run tp " + selector + " " + x + " ~ 4.5 180 0");
        context.waitFor(mc -> {
            Entity entity = mc.level == null ? null : mc.level.getEntity(speaker);
            return entity != null && Math.abs(entity.getX() - x) < 1e-3 && Math.abs(entity.getZ() - 4.5) < 1e-3;
        }, 40);
    }

    /** Sends a speaker back behind the player, out of sight. */
    private static void away(ClientGameTestContext context, TestServerContext server, String selector, double x) {
        server.runCommand("execute at @p run tp " + selector + " " + x + " ~ -6.5 0 0");
        context.waitTicks(2);
    }

    /**
     * Turns the test mod's built-in pack that redraws Default on or off, and waits until the resources have reloaded with
     * it, and the skins with them.
     */
    private static void redrawPack(ClientGameTestContext context, boolean on) {
        CompletableFuture<Void> reload = context.computeOnClient(mc -> {
            if (on) {
                mc.getResourcePackRepository().addPack(packId());
            } else {
                mc.getResourcePackRepository().removePack(packId());
            }
            return mc.reloadResourcePacks();
        });
        context.waitFor(mc -> reload.isDone() && mc.gui.overlay() == null, 1200);
        check(context.computeOnClient(mc -> mc.getResourcePackRepository().getSelectedIds().contains(packId())) == on,
                "the redraw pack is " + (on ? "on" : "off"));
    }

    /** Checks that neither speaker's bubble covers the other's, so the shot shows both lines whole. */
    private static void sideBySide(ClientGameTestContext context, int first, int second) {
        float a = only(context, first).occlusion();
        float b = only(context, second).occlusion();
        check(a == 1f && b == 1f, "the two lines stand side by side, neither faded behind the other: " + a + " and " + b);
    }

    /** The test mod's built-in pack that redraws Default, by its id in the pack list. */
    private static String packId() {
        return BarksTestContent.DEFAULT_REDRAW.toString();
    }

    /** The tick at which a bubble has faded halfway out: the first, going back from its end, it has left by half. */
    private static long halfGone(SpeakerBubbles.Entry<ClientBubble> entry) {
        long at = entry.timeline().lifeEnd();
        while (at > entry.timeline().start() && entry.timeline().leaveProgress(at, 0f) > 0.5f) {
            at--;
        }
        return at;
    }

    /** A conversation in which the villager asks a question, with three replies that each end it. */
    private static BarkConversation conversation(MinecraftServer server, int speaker) {
        Entity entity = Objects.requireNonNull(server.overworld().getEntity(speaker));
        return BarkConversation.builder("ask")
                .moment(BarkMoment.builder("ask")
                        .then(entity, Bark.of(Component.literal("Which loaf will you take?")).duration(20).build())
                        .replies(BarkReplies.of(BarkReply.of("rye", Component.literal("The rye.")).end(),
                                BarkReply.of("wheat", Component.literal("The <gold>golden</gold> one.")).end(),
                                BarkReply.of("none", Component.literal("None, thanks.")).end()))
                        .build())
                .build();
    }

    /** The id of the one villager with a tag. */
    private static int tagged(MinecraftServer server, String tag) {
        return server.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains(tag)).getFirst().getId();
    }

    /** Turns the player on the server, at the spot the checks start from, to face Brann. */
    private static void look(TestServerContext server) {
        server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
    }

    /** Waits until the client shows a set of replies under the speaker, and returns it. */
    private static ClientReplies.ReplySet waitForReplies(ClientGameTestContext context, int speaker) {
        ClientSpeaker key = new ClientSpeaker.OfEntity(speaker);
        context.waitFor(mc -> ClientReplies.under(key) != null, 400);
        return Objects.requireNonNull(context.computeOnClient(mc -> ClientReplies.under(key)));
    }

    /** Stops the clock at a tick and draws a frame there. */
    private static void freeze(ClientGameTestContext context, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
    }

    /** The speaker's only bubble in the last frame. */
    private static BubbleRenderState only(ClientGameTestContext context, int speaker) {
        List<BubbleRenderState> drawn = states(context, speaker);
        check(drawn.size() == 1, "one bubble is drawn: " + drawn.size());
        return drawn.getFirst();
    }

    /** The speaker's only bubble in the last frame. */
    private static BubbleRenderState onlyAt(ClientGameTestContext context, ClientSpeaker speaker) {
        List<BubbleRenderState> drawn = states(context, speaker);
        check(drawn.size() == 1, "one bubble is drawn at " + speaker + ": " + drawn.size());
        return drawn.getFirst();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
