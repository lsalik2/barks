package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.aimAt;
import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.name;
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
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.Barks;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ReplyAim;
import net.slk.barks.client.render.ReplyLayout;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.jspecify.annotations.Nullable;

/**
 * 0.14.0's look, for review by eye against the mockups: screenshots (in build/run/clientGameTest/screenshots) over a villager
 * named Brann, 4 blocks away, first person with the HUD hidden. For each of the eight styles, a line with a diamond's
 * picture and coloured words ({@code barks-look-<style>-line}), a question with three replies, the middle one aimed at and
 * lit ({@code -talk}), and three lines stacked ({@code -stack}). On Default and Parchment, a shout, a whisper, a thought, a
 * spiky and a droopy emotion; on Default, Gilded and Pixel, the darkest named colours and the greys. Then, on Default: a
 * picture in a reply not aimed at; a new line's box unfolding while the tab stays on the line before; with the HUD
 * showing, Brann talking with its name on the tab and its vanilla name tag hidden, the tag back once its bubbles have left,
 * and a villager with no name, which gets no tab; a long name over a short line; a screen spot's bubble with a given name;
 * the darkness option at 0 and 1; and name tabs turned off, with the vanilla name tag back.
 *
 * <p>It checks that the newest bubble of a speaker with a name of its own carries it on a tab and no other bubble does,
 * that a new line whose box opens as it arrives takes the tab only once its box is open, that the reply aimed at is lit
 * and the others are at half strength in every style, that the stack steps back, smaller and fainter, that each named
 * colour takes its shade for the style, and that while Brann's tab shows its name tag is left out of its render state,
 * and only then. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksStylesCheck implements FabricClientGameTest {
    private static final String VILLAGER = "@e[type=villager,limit=1]";
    private static final String NAME = "Brann";
    /** The mockups' line: a diamond's picture, then the word in aqua, and a word in gold. */
    private static final String LINE =
            "Bring me three <item:minecraft:diamond></item> <aqua>diamonds</aqua> and I'll forge you a <gold>blade</gold>.";
    private static final String ASK = "Ready for your test?";
    private static final List<String> REPLIES = List.of("I'm ready.", "What's the test?", "Not yet.");
    private static final List<String> STACK = List.of("Morning!", "The harvest came in early this year.", "Come and see the pumpkins!");
    /** The darkest named colours, which a dark style lightens most, black first, and the greys, each in its own shade. */
    private static final String DARK = "<black>Black</black>, <dark_gray>dark grey</dark_gray>, <gray>grey</gray>, "
            + "<dark_blue>dark blue</dark_blue>, <dark_red>dark red</dark_red> and <dark_purple>dark purple</dark_purple>.";
    /** The lit colour of a lit reply's gold band 1, (255, 214, 90) whole, in every style. */
    private static final int AIMED_GOLD = 0xFFFFD65A;

    /** A shape or an emotion shot on Default and Parchment, by the name its screenshot ends in. */
    private record Extra(String name, String text, String options) {}

    private static final List<Extra> EXTRAS = List.of(
            new Extra("shout", "Watch out, it's going to blow!", "shape:\"shout\""),
            new Extra("whisper", "Psst... over here.", "shape:\"whisper\""),
            new Extra("thought", "I wonder if it'll rain.", "shape:\"thought\""),
            new Extra("spiky", "Get out of my forge!", "emotion:\"barks:angry\""),
            new Extra("droopy", "Nobody even noticed...", "emotion:\"barks:sad\""));

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksStylesCheck");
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
            // Facing south, at a villager named Brann 4 blocks off that faces back; first person with the HUD hidden, so
            // nothing is between. Its name tag would always show, but only with the HUD.
            look(server);
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 "
                    + "{NoAI:1b,Rotation:[180f,0f],CustomName:\"" + NAME + "\",CustomNameVisible:1b}");
            int villager = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            for (BubbleStyleKind style : BubbleStyleKind.values()) {
                configure(context, c -> c.style = style);
                line(context, server, villager, style);
                talk(context, server, villager, style);
                stack(context, server, villager, style);
                if (style == BubbleStyleKind.DEFAULT || style == BubbleStyleKind.PARCHMENT) {
                    extras(context, server, villager, style);
                }
                if (style == BubbleStyleKind.DEFAULT || style == BubbleStyleKind.GILDED || style == BubbleStyleKind.PIXEL) {
                    darkColours(context, server, villager, style);
                }
            }
            configure(context, c -> {});

            replyPicture(context, server, villager);
            tabMoves(context, server, villager);
            nameTag(context, server, villager);
            longName(context, server, villager);
            screenSpot(context, server);
            darkness(context, server, villager);
            tabsOff(context, server, villager);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
                ClientReplies.clear();
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /**
     * barks-look-STYLE-line: the mockups' line, which carries Brann's name on its tab, its aqua and gold words each in the
     * shade the style takes: the deeper one on a light style.
     */
    private static void line(ClientGameTestContext context, TestServerContext server, int villager, BubbleStyleKind style) {
        say(context, server, villager, VILLAGER, quoted(LINE) + " {duration:200}");
        BubbleRenderState bubble = only(context, villager);
        check(named(bubble, NAME), name(style) + ": the line carries Brann's name on its tab: " + tab(bubble));
        check(Arrays.stream(bubble.pictures()).filter(Objects::nonNull).count() == 1, name(style) + ": the diamond's picture is drawn");
        boolean light = Styles.of(style).lightBackground();
        for (NamedColor colour : List.of(NamedColor.AQUA, NamedColor.GOLD)) {
            int shade = 0xFF000000 | (light ? colour.light() : colour.dark());
            check(Arrays.stream(bubble.colors()).anyMatch(c -> c == shade),
                    name(style) + ": the " + colour.tagName() + " word is in " + Integer.toHexString(shade));
        }
        screenshot(context, "barks-look-" + name(style) + "-line");
        stop(context, server, villager, VILLAGER);
    }

    /**
     * barks-look-STYLE-talk: Brann asks "Ready for your test?", and once its three replies have arrived, the player looks at
     * the middle one, as BarksRepliesCheck aims. The clock is held there, and in that frame the aimed reply is lit, whole
     * with its band 1 in gold, the other two are at half strength, the asking bubble carries Brann's name on its tab and no
     * reply has one.
     */
    private static void talk(ClientGameTestContext context, TestServerContext server, int villager, BubbleStyleKind style) {
        BarkConversationHandle talk = server.computeOnServer(s -> Barks.talk(conversation(s, villager, ASK, REPLIES), player(s)));
        ClientReplies.ReplySet set = waitForReplies(context, villager);
        long arrived = set.shownAt() + 2L * ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1;
        context.waitFor(mc -> ClientBubbles.now() >= arrived, 60);
        aimAt(context, villager, 1);
        ReplyAim.Aimed aimed = context.computeOnClient(mc -> ReplyAim.last());
        check(aimed != null && aimed.setId() == set.id() && aimed.index() == 1 && aimed.mine() && aimed.withinReach(),
                name(style) + ": the aim names reply 1, mine and within reach: " + aimed);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        List<BubbleRenderState> replies = context.computeOnClient(mc -> ClientChecks.replies(villager));
        check(replies.size() == 3, name(style) + ": the three replies are drawn: " + replies.size());
        check(lit(replies.get(1)), name(style) + ": the aimed reply is lit, whole, its band 1 in gold: "
                + replies.get(1).alpha() + " at " + replies.get(1).strength());
        check(dimmed(replies.get(0)) && dimmed(replies.get(2)), name(style) + ": the others are at half strength: "
                + replies.stream().map(r -> r.alpha() + " at " + r.strength()).toList());
        check(replies.stream().allMatch(r -> r.painted().top() == 0 && r.painted().tabText() == null),
                name(style) + ": no reply has a tab");
        BubbleRenderState asking = context.computeOnClient(mc -> ClientChecks.states(villager).stream()
                .filter(s -> s.reply() < 0 && s.lineId() == set.askingLineId()).findFirst().orElse(null));
        check(asking != null && named(asking, NAME), name(style) + ": the asking bubble carries Brann's name on its tab: "
                + (asking == null ? "not drawn" : tab(asking)));
        screenshot(context, "barks-look-" + name(style) + "-talk");
        end(context, server, talk);
        look(server);
        context.waitTicks(3);
    }

    /**
     * barks-look-STYLE-stack: three quick lines stack up, the newest at the bottom with the tail. The newest carries the
     * tab, and each older one is smaller and fainter than the one below it.
     */
    private static void stack(ClientGameTestContext context, TestServerContext server, int villager, BubbleStyleKind style) {
        for (int i = 0; i < STACK.size(); i++) {
            server.runCommand("bark say " + VILLAGER + " " + quoted(STACK.get(i)) + " {duration:" + (i < STACK.size() - 1 ? 1 : 200) + "}");
        }
        context.waitFor(mc -> ClientBubbles.forEntity(villager).size() == 3 && typed(villager), 200);
        context.waitTicks(4);
        List<BubbleRenderState> stack = states(context, villager).stream()
                .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).toList();
        check(stack.size() == 3, name(style) + ": the three lines are drawn: " + stack.size());
        check(named(stack.get(2), NAME) && untabbed(stack.get(0)) && untabbed(stack.get(1)),
                name(style) + ": only the newest bubble carries the tab: " + stack.stream().map(BarksStylesCheck::tab).toList());
        check(stack.get(0).scale() < stack.get(1).scale() && stack.get(1).scale() < stack.get(2).scale()
                        && stack.get(0).strength() < stack.get(1).strength() && stack.get(1).strength() < stack.get(2).strength()
                        && stack.get(2).painted().tail(),
                name(style) + ": each older bubble steps back, smaller and fainter, and the newest has the tail: "
                        + stack.stream().map(s -> s.scale() + " at " + s.strength()).toList());
        screenshot(context, "barks-look-" + name(style) + "-stack");
        stop(context, server, villager, VILLAGER);
    }

    /**
     * barks-look-STYLE-shout, -whisper, -thought, -spiky and -droopy: the shapes and two emotions' edges, each with Brann's
     * name on its tab.
     */
    private static void extras(ClientGameTestContext context, TestServerContext server, int villager, BubbleStyleKind style) {
        for (Extra extra : EXTRAS) {
            say(context, server, villager, VILLAGER, quoted(extra.text()) + " {" + extra.options() + ",duration:200}");
            BubbleRenderState bubble = only(context, villager);
            check(named(bubble, NAME), name(style) + " " + extra.name() + ": the bubble carries Brann's name on its tab: " + tab(bubble));
            screenshot(context, "barks-look-" + name(style) + "-" + extra.name());
            stop(context, server, villager, VILLAGER);
        }
    }

    /**
     * barks-look-tab-moving: Brann says "Morning!", then a sleepy line, whose box unfolds as it arrives. The clock is held
     * while the new box opens: the tab, Brann's name and its room stay on "Morning!", and the new bubble has none. Then, with
     * the new box open, the tab is on the new bubble, and "Morning!" has neither the tab nor its room.
     */
    private static void tabMoves(ClientGameTestContext context, TestServerContext server, int villager) {
        server.runCommand("bark say " + VILLAGER + " " + quoted("Morning!") + " {duration:1}");
        server.runCommand("bark say " + VILLAGER + " " + quoted("Come and see the pumpkins!")
                + " {emotion:\"barks:sleepy\",duration:200}");
        context.waitFor(mc -> ClientBubbles.forEntity(villager).size() == 2, 200);
        long shown = context.computeOnClient(mc -> ClientBubbles.forEntity(villager).getLast().timeline().start());
        freeze(context, shown + 3);
        List<BubbleRenderState> opening = states(context, villager).stream()
                .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).toList();
        check(opening.size() == 2 && !opening.get(1).painted().box().open(),
                "the sleepy box is still opening: " + opening.stream().map(b -> b.painted().box().heightOpen()).toList());
        check(named(opening.get(0), NAME) && untabbed(opening.get(1)),
                "while it opens, the tab stays on the bubble that had it: " + opening.stream().map(BarksStylesCheck::tab).toList());
        screenshot(context, "barks-look-tab-moving");
        freeze(context, shown + 15);
        List<BubbleRenderState> open = states(context, villager).stream()
                .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).toList();
        check(open.size() == 2 && named(open.get(1), NAME) && untabbed(open.get(0)),
                "once it is open, the tab is on the newest: " + open.stream().map(BarksStylesCheck::tab).toList());
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        // The clock was taken on to the open box, so "Morning!", which ended as the sleepy line began, lingers a little
        // longer than stop waits for: it is left to leave as it would.
        server.runCommand("bark stop " + VILLAGER);
        context.waitFor(mc -> ClientBubbles.forEntity(villager).isEmpty(), 120);
    }

    /**
     * barks-look-STYLE-black: the darkest named colours, black first, lightened to their dark shades on a dark style, and the
     * greys, black, dark grey and grey, each in a shade of its own, on a light style too.
     */
    private static void darkColours(ClientGameTestContext context, TestServerContext server, int villager, BubbleStyleKind style) {
        say(context, server, villager, VILLAGER, quoted(DARK) + " {duration:200}");
        int[] colours = only(context, villager).colors();
        boolean light = Styles.of(style).lightBackground();
        int black = colours[0];
        check(black == (0xFF000000 | (light ? NamedColor.BLACK.light() : NamedColor.BLACK.dark())),
                name(style) + ": black is drawn in its shade for the style: " + Integer.toHexString(black));
        for (NamedColor grey : List.of(NamedColor.DARK_GRAY, NamedColor.GRAY)) {
            int shade = 0xFF000000 | (light ? grey.light() : grey.dark());
            check(shade != black && Arrays.stream(colours).anyMatch(c -> c == shade),
                    name(style) + ": " + grey.tagName() + " is drawn in a shade of its own, " + Integer.toHexString(shade));
        }
        screenshot(context, "barks-look-" + name(style) + "-black");
        stop(context, server, villager, VILLAGER);
    }

    /**
     * barks-look-default-reply-picture: a question whose first reply holds a diamond's picture, with neither reply aimed at,
     * as the crosshair is on the villager. Once they have arrived, the clock is held: both are at half strength, and the
     * picture, which can't fade, still shows.
     */
    private static void replyPicture(ClientGameTestContext context, TestServerContext server, int villager) {
        BarkConversationHandle talk = server.computeOnServer(s -> Barks.talk(conversation(s, villager, "Which will you take?",
                List.of("Take the <item:minecraft:diamond>diamond</item>.", "Leave it.")), player(s)));
        ClientReplies.ReplySet set = waitForReplies(context, villager);
        freeze(context, set.shownAt() + ReplyMotion.STAGGER_TICKS + ReplyMotion.ARRIVE_TICKS + 1);
        List<BubbleRenderState> replies = context.computeOnClient(mc -> ClientChecks.replies(villager));
        check(replies.size() == 2 && replies.stream().allMatch(BarksStylesCheck::dimmed),
                "both replies are at half strength, as neither is aimed at: "
                        + replies.stream().map(r -> r.alpha() + " at " + r.strength()).toList());
        check(Arrays.stream(replies.getFirst().pictures()).filter(Objects::nonNull).count() == 1,
                "the first reply holds the diamond's picture");
        screenshot(context, "barks-look-default-reply-picture");
        end(context, server, talk);
    }

    /**
     * barks-look-named and barks-look-name-tag-back, with the HUD showing, so Brann's name tag shows: while Brann talks, its
     * name is on the tab and its name tag is left out of its render state, and once its bubbles have left the tag is back.
     * Then barks-look-unnamed: with its name taken away, and no name tag shown, it is a plain villager, and gets no tab.
     */
    private static void nameTag(ClientGameTestContext context, TestServerContext server, int villager) {
        hud(context, true);
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        say(context, server, villager, VILLAGER, quoted("Welcome to the forge!") + " {duration:200}");
        context.waitTicks(2);
        BubbleRenderState bubble = only(context, villager);
        check(named(bubble, NAME), "Brann's name is on the tab: " + tab(bubble));
        Component hidden = extractedNameTag(context, villager);
        check(hidden == null, "while Brann's tab shows, its name tag is left out of its render state: " + hidden);
        screenshot(context, "barks-look-named");
        stop(context, server, villager, VILLAGER);
        context.waitTicks(3);
        Component back = extractedNameTag(context, villager);
        check(back != null && back.getString().equals(NAME), "once its bubbles have left, Brann's name tag is back: " + back);
        screenshot(context, "barks-look-name-tag-back");

        server.runCommand("data remove entity " + VILLAGER + " CustomName");
        server.runCommand("data merge entity " + VILLAGER + " {CustomNameVisible:0b}");
        context.waitTicks(2);
        say(context, server, villager, VILLAGER, quoted("Hello there!") + " {duration:200}");
        bubble = only(context, villager);
        check(bubble.painted().top() == 0 && bubble.painted().tabText() == null, "a villager with no name gets no tab: " + tab(bubble));
        screenshot(context, "barks-look-unnamed");
        stop(context, server, villager, VILLAGER);
        server.runCommand("data merge entity " + VILLAGER + " {CustomName:\"" + NAME + "\",CustomNameVisible:1b}");
        hud(context, false);
    }

    /** barks-look-long-name: "Hi!" from a villager named "Wandering Trader of the East": the box widens to hold the tab. */
    private static void longName(ClientGameTestContext context, TestServerContext server, int villager) {
        server.runCommand("data merge entity " + VILLAGER + " {CustomName:\"Wandering Trader of the East\"}");
        context.waitTicks(2);
        say(context, server, villager, VILLAGER, quoted("Hi!") + " {duration:200}");
        BubbleRenderState bubble = only(context, villager);
        check(tab(bubble) != null && bubble.painted().width() > bubble.painted().box().tabWidth(),
                "the long name is on the tab, and the box is wider than it: " + tab(bubble) + ", " + bubble.painted().width()
                        + " for a name " + bubble.painted().box().tabWidth() + " wide");
        screenshot(context, "barks-look-long-name");
        stop(context, server, villager, VILLAGER);
        server.runCommand("data merge entity " + VILLAGER + " {CustomName:\"" + NAME + "\"}");
    }

    /**
     * barks-look-screen: a screen spot's bubble a quarter across the screen, clear of the villager, given the name
     * "Narrator", carries it on its tab.
     */
    private static void screenSpot(ClientGameTestContext context, TestServerContext server) {
        hud(context, true);
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        ClientSpeaker spot = new ClientSpeaker.OnScreen(0.25f, 0.3f);
        server.runOnServer(s -> Barks.say(BarkSpeaker.onScreen(player(s), 0.25f, 0.3f),
                Bark.of(Component.literal("Do you hear it?")).speakerName(Component.literal("Narrator")).duration(200)));
        context.waitFor(mc -> typed(spot), 200);
        context.waitTicks(4);
        List<ScreenBubbles.Drawn> drawn = context.computeOnClient(mc -> ScreenBubbles.lastFrame().stream()
                .filter(d -> d.state().speaker().equals(spot)).toList());
        check(drawn.size() == 1 && named(drawn.getFirst().state(), "Narrator"),
                "the screen spot's bubble carries its given name on its tab: " + drawn.stream().map(d -> tab(d.state())).toList());
        screenshot(context, "barks-look-screen");
        server.runOnServer(s -> Barks.stop(BarkSpeaker.onScreen(player(s), 0.25f, 0.3f)));
        context.waitFor(mc -> ClientBubbles.forSpeaker(spot).isEmpty(), 60);
        hud(context, false);
    }

    /** barks-look-default-darkness-0 and -1: the line on Default at the darkness option's two ends. */
    private static void darkness(ClientGameTestContext context, TestServerContext server, int villager) {
        for (int darkness = 0; darkness <= 1; darkness++) {
            double value = darkness;
            configure(context, c -> c.darkness = value);
            say(context, server, villager, VILLAGER, quoted(LINE) + " {duration:200}");
            BubbleRenderState bubble = only(context, villager);
            check(bubble.painted().box().darkness() == (float) value, "the box is drawn at darkness " + value + ": "
                    + bubble.painted().box().darkness());
            screenshot(context, "barks-look-default-darkness-" + darkness);
            stop(context, server, villager, VILLAGER);
        }
        configure(context, c -> {});
    }

    /**
     * barks-look-name-tabs-off: with name tabs off and the HUD showing, Brann's bubble has no tab, and its name tag stays
     * in its render state while it talks, so the bubble stands above the tag, as before 0.14.0.
     */
    private static void tabsOff(ClientGameTestContext context, TestServerContext server, int villager) {
        configure(context, c -> c.nameTabs = false);
        hud(context, true);
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        say(context, server, villager, VILLAGER, quoted("Welcome to the forge!") + " {duration:200}");
        context.waitTicks(2);
        BubbleRenderState bubble = only(context, villager);
        check(bubble.painted().top() == 0 && bubble.painted().tabText() == null, "with name tabs off, no tab: " + tab(bubble));
        Component tag = extractedNameTag(context, villager);
        check(tag != null && tag.getString().equals(NAME), "and Brann's name tag shows while it talks: " + tag);
        screenshot(context, "barks-look-name-tabs-off");
        stop(context, server, villager, VILLAGER);
        configure(context, c -> {});
        hud(context, false);
    }

    /** A conversation in which the speaker asks a question, with replies that each end it. */
    private static BarkConversation conversation(MinecraftServer server, int speaker, String question, List<String> replies) {
        Entity entity = Objects.requireNonNull(server.overworld().getEntity(speaker));
        BarkReply[] each = new BarkReply[replies.size()];
        for (int i = 0; i < each.length; i++) {
            each[i] = BarkReply.of("reply" + i, Component.literal(replies.get(i))).end();
        }
        return BarkConversation.builder("ask")
                .moment(BarkMoment.builder("ask")
                        .then(entity, Bark.of(Component.literal(question)).duration(20).build())
                        .replies(BarkReplies.of(each))
                        .build())
                .build();
    }

    /** Ends a conversation on the server, and forgets the bubbles and replies it left on the client. */
    private static void end(ClientGameTestContext context, TestServerContext server, BarkConversationHandle talk) {
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        server.runOnServer(s -> talk.cancel());
        context.waitFor(mc -> talk.isDone(), 60);
        context.waitTicks(2);
        context.runOnClient(mc -> {
            ClientBubbles.clear();
            ClientReplies.clear();
        });
    }

    /** Turns the player on the server, at the spot the checks start from, to face the villager. */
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
        List<BubbleRenderState> states = states(context, speaker);
        check(states.size() == 1, "one bubble is drawn: " + states.size());
        return states.getFirst();
    }

    /** The name tag the game would give the entity's render state now: null while its tab hides it. */
    private static @Nullable Component extractedNameTag(ClientGameTestContext context, int entity) {
        return context.computeOnClient(mc -> {
            Entity e = Objects.requireNonNull(Objects.requireNonNull(mc.level).getEntity(entity));
            return mc.getEntityRenderDispatcher().extractEntity(e, 1f).nameTag;
        });
    }

    /** The name on a bubble's tab, or null while it has none painted. */
    private static @Nullable String tab(BubbleRenderState bubble) {
        FormattedCharSequence tab = bubble.painted().tabText();
        if (tab == null) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        tab.accept((index, style, codePoint) -> {
            text.appendCodePoint(codePoint);
            return true;
        });
        return text.toString();
    }

    /** Whether a bubble has no tab painted, and takes no room above its box for one. */
    private static boolean untabbed(BubbleRenderState bubble) {
        return bubble.painted().top() == 0 && bubble.painted().tabText() == null;
    }

    /** Whether a bubble carries this name on its tab, in capitals or not, as Marble and Gilded write it. */
    private static boolean named(BubbleRenderState bubble, String name) {
        return bubble.painted().top() < 0 && name.equalsIgnoreCase(tab(bubble));
    }

    /** Whether a reply is drawn lit: whole, its band 1 in gold. */
    private static boolean lit(BubbleRenderState reply) {
        return reply.painted().lit() && reply.strength() == 1f && reply.alpha() > 0.99f
                && reply.painted().rects().stream().anyMatch(rect -> rect.argb() == AIMED_GOLD);
    }

    /** Whether a reply is drawn unlit, at half strength, with no gold. */
    private static boolean dimmed(BubbleRenderState reply) {
        return !reply.painted().lit() && reply.strength() == ReplyLayout.DIMMED && Math.abs(reply.alpha() - ReplyLayout.DIMMED) < 0.01f
                && reply.painted().rects().stream().noneMatch(rect -> rect.argb() == AIMED_GOLD);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
