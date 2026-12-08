package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.typed;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkReaction;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTurn;
import net.slk.barks.api.Barks;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * 0.10.0's lines that continue in a new bubble and its scenes, for review by eye: a screenshot (in
 * build/run/clientGameTest/screenshots) per check, of villagers 4 blocks away. The check {@code parts} says a line cut by
 * {@code <next>} on the server, so its parts reach the client through the real payloads: each part shows as a bubble of its
 * own, the newest at the bottom of the stack, and the line is copied to the chat once, whole.
 *
 * <p>The scene checks play scenes on the server between two villagers, A on the left and B on the right, so their lines,
 * cues, ends and pauses reach the client through the real payloads, with the clock frozen where a screenshot needs it: a cut
 * in, a shout over, a flinch (on a screen spot too), an aside, two lines at once, a pause, and a shout over again with reduced
 * motion. Then a line in enchanted letters, and a scene's lines as a player on Barks 0.9 is sent them. Then, with no
 * screenshot, a shout over and a flinch the other way round, the shouter on the left, beside a third villager's bubble from
 * another scene, which the flinch leaves be. Last, with a second player on the server, the player's private copy of a
 * conversation with A, which they see instead of A's shared scene, until it ends and the shared scene's next line reaches
 * them. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksScenesCheck implements FabricClientGameTest {
    private static final String VILLAGER = "@e[type=villager,limit=1]";
    /** The dash a cut line ends in. */
    private static final String DASH = "\u2014";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksScenesCheck");
        ChatLog chat = new ChatLog();
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        chat.start();
        root.addAppender(thrown);
        root.addAppender(chat);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            // Facing south, at a villager 4 blocks off that faces back; first person with the HUD hidden, so nothing is between.
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f]}");
            int villager = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            parts(context, server, villager, chat);

            // The first villager is A, moved to the left; B stands 3 blocks to its right, so their bubbles stay clear of each
            // other. Facing south, +x is on the left.
            server.runCommand("execute at @p run tp " + VILLAGER + " 2 ~ 4.5 180 0");
            server.runCommand("execute at @p run summon villager -1 ~ 4.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_b\"]}");
            int b = server.computeOnServer(s -> s.overworld()
                    .getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("barks_b")).getFirst().getId());
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(10);
            int a = villager;

            cutIn(context, server, a, b);
            shoutOver(context, server, a, b);
            flinch(context, server, a, b);
            screenFlinch(context, server, b);
            aside(context, server, a, b);
            atOnce(context, server, a, b);
            pause(context, server, a, b);
            reducedShoutOver(context, server, a, b);
            enchanted(context, server, a);
            olderReader(context, a, b);

            // The same reactions the other way round: the shouter on the left, so the push goes right. Then C, behind A and B
            // and between them, so its bubble shows clear of theirs, says a line of a scene of its own.
            shoutOverFromTheLeft(context, server, a, b);
            server.runCommand("execute at @p run summon villager 0.5 ~ 6.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_c\"]}");
            int c = server.computeOnServer(s -> s.overworld()
                    .getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("barks_c")).getFirst().getId());
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(10);
            flinchFromTheLeft(context, server, a, b, c);
            privateCopy(context, server, a);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                ClientBubbles.clear();
            });
            hud(context, true);
            root.removeAppender(chat);
            root.removeAppender(thrown);
            chat.stop();
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /**
     * barks-line-parts: "One&lt;next&gt;Two&lt;next&gt;Three", said on the server. Once its first part has typed, the villager
     * shows one bubble, "One"; once its last has, three, "One", "Two" and "Three", stacked oldest on top. With Copy Lines to
     * Chat on, the chat gets the line once, whole: "Villager: One Two Three".
     */
    private static void parts(ClientGameTestContext context, TestServerContext server, int villager, ChatLog chat) {
        configure(context, c -> c.copyToChat = true);
        chat.clear();
        server.runOnServer(s -> Barks.say(s.overworld().getEntity(villager), Bark.of(Component.literal("One<next>Two<next>Three")).build()));
        context.waitFor(mc -> typed(villager), 100);
        List<String> texts = texts(context, villager);
        check(texts.equals(List.of("One")), "once part 0 has typed, the villager shows one bubble, \"One\": " + texts);

        context.waitFor(mc -> ClientBubbles.forEntity(villager).size() == 3 && typed(villager), 200);
        context.waitTicks(4);
        texts = texts(context, villager);
        check(texts.equals(List.of("One", "Two", "Three")), "once part 2 has typed, the villager shows the three parts: " + texts);
        List<BubbleRenderState> states = states(context, villager).stream().sorted(Comparator.comparingInt(BubbleRenderState::lineId)).toList();
        check(states.size() == 3 && states.get(0).lift() > states.get(1).lift() && states.get(1).lift() > states.get(2).lift(),
                "the three are drawn stacked, the oldest on top: " + states.stream().map(BubbleRenderState::lift).toList());
        check(chat.lines().equals(List.of("Villager: One Two Three")), "the line is copied to the chat once, whole: " + chat.lines());
        screenshot(context, "barks-line-parts");
        // Stopping ends the last part's bubble at once; the parts that already finished linger and leave as usual.
        server.runCommand("bark stop " + VILLAGER);
        context.waitFor(mc -> ClientBubbles.forEntity(villager).isEmpty(), 200);
        configure(context, c -> {});
    }

    /**
     * barks-scene-cut-in: A says "Wait, I wa&lt;cut&gt;nted to tell you something.", and B cuts in with "Not now!". A's
     * bubble is cut at its marker, whether its typing had got there and waited or not: "Wait, I wa—". It still shows,
     * holding, as B's types.
     */
    private static void cutIn(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("Wait, I wa<cut>nted to tell you something."))
                .then(BarkTurn.of(entity(s, b), line("Not now!")).reaction(BarkReaction.cutIn()))
                .build());
        context.waitFor(mc -> cut(a), 200);
        List<String> cut = texts(context, a);
        check(cut.equals(List.of("Wait, I wa" + DASH)), "A's line is cut at its marker, with a dash: " + cut);
        context.waitFor(mc -> typed(b), 100);
        context.waitTicks(10);
        List<BubbleRenderState> states = states(context, a);
        boolean holding = context.computeOnClient(mc -> !ClientBubbles.forEntity(a).getLast().timeline().endedEarly());
        check(states.size() == 1 && states.getFirst().alpha() > 0.9f && holding,
                "A's cut bubble still shows, holding, as B's types: " + states.stream().map(BubbleRenderState::alpha).toList());
        List<String> texts = texts(context, a);
        check(texts.equals(cut), "and still reads as it was cut: " + texts);
        shoot(context, "barks-scene-cut-in");
        done(context, server, scene);
    }

    /**
     * barks-scene-shout-over: A says "The trick is to brea&lt;cut&gt;the slowly.", and B shouts "ENOUGH TALK!" over it. B's
     * bubble grows past its size as it arrives; A's is cut at its marker, "The trick is to brea—", and knocked away from B,
     * to the left, shrinking, then fades out and is gone. The screenshot is taken as it fades.
     */
    private static void shoutOver(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("The trick is to brea<cut>the slowly."))
                .then(BarkTurn.of(entity(s, b), shout("ENOUGH TALK!")).reaction(BarkReaction.shoutOver()))
                .build());
        long knock = start(context, b);
        context.waitFor(mc -> cut(a), 20);
        List<String> texts = texts(context, a);
        check(texts.equals(List.of("The trick is to brea" + DASH)), "A's line is cut at its marker, with a dash: " + texts);
        freeze(context, knock + 4);
        float grown = states(context, b).getFirst().transform().scaleX;
        check(grown > 1.2f, "B's shout grows past its size as it arrives: " + grown);
        freeze(context, knock + 9);
        BubbleRenderState knocked = states(context, a).getFirst();
        check(knocked.transform().dx < -5 && knocked.transform().scaleX < 0.8f && knocked.alpha() > 0.2f && knocked.alpha() < 0.95f,
                "A's bubble is knocked away from B, to the left, shrunk and fading: dx " + knocked.transform().dx + ", scale "
                        + knocked.transform().scaleX + ", alpha " + knocked.alpha());
        screenshot(context, "barks-scene-shout-over");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> ClientBubbles.forEntity(a).isEmpty(), 20);
        done(context, server, scene);
    }

    /**
     * barks-scene-flinch: A says "Did you hear that?", and B shouts "BOO!", flinching. A's bubble, holding, kicks away from B,
     * to the left, by 7 to 8 pixels at the kick's peak, smaller, then settles where it was. Nobody is cut off.
     */
    private static void flinch(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("Did you hear that?"))
                .then(BarkTurn.of(entity(s, b), shout("BOO!")).reaction(BarkReaction.flinch()))
                .build());
        long boo = start(context, b);
        freeze(context, boo + 4);
        BubbleRenderState peak = states(context, a).getFirst();
        check(peak.transform().dx <= -7 && peak.transform().dx >= -8.01f && Math.abs(peak.transform().scaleX - 0.88f) < 0.01f,
                "A's bubble kicks 7 to 8 px away from B, to the left, at 88%: dx " + peak.transform().dx + ", scale "
                        + peak.transform().scaleX);
        screenshot(context, "barks-scene-flinch");
        freeze(context, boo + 20);
        BubbleRenderState settled = states(context, a).getFirst();
        check(settled.transform().dx == 0 && settled.transform().scaleX == 1, "and settles where it was: " + settled.transform().dx);
        List<String> texts = texts(context, a);
        check(texts.equals(List.of("Did you hear that?")), "nobody is cut off: " + texts);
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        done(context, server, scene);
    }

    /**
     * A screen spot's bubble flinches too: a line on the left of the player's screen, and B in the world, on the right of the
     * view, shouting "BOO!" with a flinch. On the HUD, the spot's bubble kicks left, away from B, at the kick's peak.
     */
    private static void screenFlinch(ClientGameTestContext context, TestServerContext server, int b) {
        hud(context, true);
        ClientSpeaker spot = new ClientSpeaker.OnScreen(0.25f, 0.3f);
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(BarkSpeaker.onScreen(s.getPlayerList().getPlayers().getFirst(), 0.25f, 0.3f), line("Something moved."))
                .then(BarkTurn.of(entity(s, b), shout("BOO!")).reaction(BarkReaction.flinch()))
                .build());
        long boo = start(context, b);
        freeze(context, boo + 4);
        List<ScreenBubbles.Drawn> drawn = context.computeOnClient(mc -> ScreenBubbles.lastFrame().stream()
                .filter(d -> d.state().speaker().equals(spot)).toList());
        check(drawn.size() == 1 && drawn.getFirst().state().transform().dx <= -7,
                "the screen spot's bubble kicks left, away from B: " + drawn.stream().map(d -> d.state().transform().dx).toList());
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        done(context, server, scene);
        hud(context, false);
    }

    /**
     * barks-scene-aside: A says a long line, and B pops a "?" aside while A types. The aside is drawn at 0.8 of a normal
     * bubble's size, so 0.8 of its height, and is gone 20 ticks after its turn, while A carries on.
     */
    private static void aside(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("And then the cow said hello to the farmer, and the farmer said hello back."))
                .then(BarkTurn.of(entity(s, b), line("?")).reaction(BarkReaction.aside()))
                .build());
        context.waitFor(mc -> typed(b), 200);
        context.waitTicks(4);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        BubbleRenderState aside = states(context, b).getFirst();
        BubbleRenderState talk = states(context, a).getFirst();
        check(Math.abs(aside.scale() - 0.8f * talk.scale()) < 1e-4f, "the aside is drawn at 0.8 of a normal bubble's size: "
                + aside.scale() + " to " + talk.scale() + ", " + Math.round(aside.painted().bottom() * aside.scale()) + " px tall for "
                + aside.painted().bottom() + " px at full size");
        check(!context.computeOnClient(mc -> typed(a)), "A is still typing as the aside shows");
        screenshot(context, "barks-scene-aside");
        long[] ends = context.computeOnClient(mc -> {
            BubbleTimeline timeline = ClientBubbles.forEntity(b).getLast().timeline();
            return new long[] {timeline.turnEnd(), timeline.lifeEnd()};
        });
        check(ends[1] - ends[0] == 20, "the aside lingers 20 ticks after its turn: " + (ends[1] - ends[0]));
        freeze(context, ends[1] - 1);
        check(!context.computeOnClient(mc -> ClientBubbles.forEntity(b).isEmpty()), "the aside shows to its last tick");
        freeze(context, ends[1]);
        check(context.computeOnClient(mc -> ClientBubbles.forEntity(b).isEmpty()), "and is gone 20 ticks after its turn");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        done(context, server, scene);
    }

    /**
     * barks-scene-at-once: two fractured villagers talking nonsense at the same time, with &lt;obf&gt; and &lt;shiver&gt;.
     * Both lines start on the same tick and type together; the screenshot is taken three quarters through the shorter.
     */
    private static void atOnce(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("<obf>Tuesday</obf> <shiver>tastes blue</shiver>."))
                .then(BarkTurn.of(entity(s, b), line("<shiver>Who</shiver> <obf>ate</obf> the moon?"))
                        .reaction(BarkReaction.atSameTime()))
                .build());
        context.waitFor(mc -> !ClientBubbles.forEntity(a).isEmpty() && !ClientBubbles.forEntity(b).isEmpty(), 200);
        long[] at = context.computeOnClient(mc -> {
            SpeakerBubbles.Entry<ClientBubble> one = ClientBubbles.forEntity(a).getLast();
            SpeakerBubbles.Entry<ClientBubble> two = ClientBubbles.forEntity(b).getLast();
            long typing = Math.max(one.timeline().typingStart(), two.timeline().typingStart());
            int shorter = Math.min(one.bubble().payload().typingTicks(), two.bubble().payload().typingTicks());
            return new long[] {one.timeline().start(), two.timeline().start(), typing + shorter * 3 / 4};
        });
        check(Math.abs(at[0] - at[1]) <= 1, "both lines start together: at " + at[0] + " and " + at[1]);
        freeze(context, at[2]);
        for (int speaker : new int[] {a, b}) {
            BubbleRenderState state = states(context, speaker).getFirst();
            int glyphs = context.computeOnClient(mc -> ClientBubbles.forEntity(speaker).getLast().bubble().line().glyphs().size());
            check(state.showing() > 0 && state.showing() < glyphs, "both are typing: " + state.showing() + " of " + glyphs);
        }
        screenshot(context, "barks-scene-at-once");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        done(context, server, scene);
    }

    /**
     * barks-scene-pause: A is telling a long story when the scene is interrupted with a 60-tick pause. Its bubble gives way
     * to the thinking dots and its box shrinks to them, the screenshot is taken mid-pause, with all three dots, then the box
     * grows back and its text comes back, as far as it had typed, and it types to the end.
     */
    private static void pause(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("Let me tell you about the time I crossed the desert on foot."))
                .then(entity(s, b), line("Go on."))
                .build());
        context.waitFor(mc -> revealed(a) >= 12, 200);
        int typedWidth = context.computeOnClient(mc -> states(a).getFirst().painted().box().textWidth());
        scene.interrupt(BarkInterruption.pause(60));
        context.waitFor(mc -> dots(a) > 0, 20);
        int before = context.computeOnClient(mc -> revealed(a));
        // 25 ticks in, mid-pause, as the dots show all three.
        freeze(context, context.computeOnClient(mc -> ClientBubbles.forEntity(a).getLast().timeline().pausedSince()) + 25);
        BubbleRenderState paused = states(context, a).getFirst();
        check(paused.dots() == 3, "the bubble shows the thinking dots mid-pause: " + paused.dots());
        check(typedWidth > paused.text().dotsWidth(), "its text was wider than the dots: " + typedWidth);
        check(paused.painted().box().textWidth() == paused.text().dotsWidth()
                && paused.painted().box().textHeight() == paused.text().lineHeight() - 1,
                "and its box has shrunk to them, a row tall: " + paused.painted().box());
        check(context.computeOnClient(mc -> revealed(a)) == before, "and types no further");
        screenshot(context, "barks-scene-pause");
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> dots(a) == 0 && !states(a).isEmpty() && states(a).getFirst().showing() >= before, 80);
        int resumedWidth = context.computeOnClient(mc -> states(a).getFirst().painted().box().textWidth());
        check(resumedWidth >= typedWidth, "the box has grown back to its text as it types on: " + resumedWidth + ", was " + typedWidth);
        context.waitFor(mc -> typed(a), 200);
        List<String> texts = texts(context, a);
        check(texts.equals(List.of("Let me tell you about the time I crossed the desert on foot.")),
                "after the pause the text comes back and types to its end: " + texts);
        done(context, server, scene);
    }

    /**
     * With reduced motion, a shout over moves nothing: B's shout doesn't grow, and A's cut bubble, which showed its whole
     * line, goes back to its text up to the cut, "The trick is to brea—", and isn't pushed or shrunk. It still fades out, on
     * the same timing.
     */
    private static void reducedShoutOver(ClientGameTestContext context, TestServerContext server, int a, int b) {
        configure(context, c -> c.reducedMotion = true);
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, a), line("The trick is to brea<cut>the slowly."))
                .then(BarkTurn.of(entity(s, b), shout("ENOUGH TALK!")).reaction(BarkReaction.shoutOver()))
                .build());
        long knock = start(context, b);
        context.waitFor(mc -> cut(a), 20);
        List<String> texts = texts(context, a);
        check(texts.equals(List.of("The trick is to brea" + DASH)), "A's line goes back to its text up to the cut, with the dash: "
                + texts);
        freeze(context, knock + 4);
        float grown = states(context, b).getFirst().transform().scaleX;
        check(grown == 1, "B's shout doesn't grow: " + grown);
        freeze(context, knock + 9);
        BubbleRenderState knocked = states(context, a).getFirst();
        check(knocked.transform().dx == 0 && knocked.transform().scaleX == 1 && knocked.alpha() < 0.95f,
                "A's bubble isn't pushed or shrunk, and fades: dx " + knocked.transform().dx + ", scale "
                        + knocked.transform().scaleX + ", alpha " + knocked.alpha());
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        done(context, server, scene);
        configure(context, c -> {});
    }

    /** barks-enchanted: A says a line in &lt;enchanted&gt;, which draws with the enchanting table's alphabet. */
    private static void enchanted(ClientGameTestContext context, TestServerContext server, int a) {
        server.runOnServer(s -> Barks.say(entity(s, a),
                Bark.of(Component.literal("<enchanted>Klaatu barada nikto</enchanted>")).build()));
        context.waitFor(mc -> typed(a), 200);
        context.waitTicks(4);
        FontDescription alt = new FontDescription.Resource(Identifier.withDefaultNamespace("alt"));
        boolean inAlt = context.computeOnClient(mc -> ClientBubbles.forEntity(a).getLast().bubble().line().glyphs().stream()
                .allMatch(glyph -> alt.equals(glyph.style().getFont())));
        check(inAlt, "every glyph of the enchanted line draws with the alt font");
        shoot(context, "barks-enchanted");
        server.runOnServer(s -> Barks.stop(entity(s, a)));
        context.waitFor(mc -> ClientBubbles.forEntity(a).isEmpty(), 60);
    }

    /**
     * barks-scene-older: the aside scene's lines as a player on Barks 0.9 is sent them: show payloads without a part or a
     * cue, and no pause. A's line types as an ordinary bubble, and B's "?" pops up beside it as one too, at its full size,
     * lingering as long as any.
     */
    private static void olderReader(ClientGameTestContext context, int a, int b) {
        context.runOnClient(mc -> ClientBubbles.show(
                older(a, 1_000_001, "And then the cow said hello to the farmer, and the farmer said hello back.", 75, 76)));
        context.waitTicks(20);
        context.runOnClient(mc -> ClientBubbles.show(older(b, 1_000_002, "?", 1, 20)));
        context.waitFor(mc -> typed(b), 40);
        context.waitTicks(4);
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        BubbleRenderState talk = states(context, a).getFirst();
        BubbleRenderState aside = states(context, b).getFirst();
        check(aside.scale() == talk.scale() && aside.transform().dx == 0 && talk.transform().dx == 0,
                "both draw as ordinary bubbles, the same size: " + talk.scale() + " and " + aside.scale());
        long linger = context.computeOnClient(mc -> {
            BubbleTimeline timeline = ClientBubbles.forEntity(b).getLast().timeline();
            return timeline.lifeEnd() - timeline.turnEnd();
        });
        check(linger == 80, "the \"?\" lingers as any line does: " + linger);
        screenshot(context, "barks-scene-older");
        context.runOnClient(mc -> {
            ClientBubbles.unfreeze();
            ClientBubbles.clear();
        });
    }

    /**
     * The shout over the other way round: B says "The trick is to brea&lt;cut&gt;the slowly.", and A, on the left, shouts
     * "ENOUGH TALK!" over it. B's bubble is knocked away from A, to the right, shrinking, as it fades. The client finds A as
     * the shouter only if A's shout reached it before B's end, so this pins that order too: without a shouter it knocks left.
     */
    private static void shoutOverFromTheLeft(ClientGameTestContext context, TestServerContext server, int a, int b) {
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, b), line("The trick is to brea<cut>the slowly."))
                .then(BarkTurn.of(entity(s, a), shout("ENOUGH TALK!")).reaction(BarkReaction.shoutOver()))
                .build());
        long knock = start(context, a);
        context.waitFor(mc -> cut(b), 20);
        freeze(context, knock + 9);
        BubbleRenderState knocked = states(context, b).getFirst();
        check(knocked.transform().dx > 5 && knocked.transform().scaleX < 0.8f && knocked.alpha() < 0.95f,
                "B's bubble is knocked away from A, to the right, shrunk and fading: dx " + knocked.transform().dx + ", scale "
                        + knocked.transform().scaleX + ", alpha " + knocked.alpha());
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> ClientBubbles.forEntity(b).isEmpty(), 20);
        done(context, server, scene);
    }

    /**
     * A flinch the other way round, beside another scene: C says "Not my business." in a scene of its own, then B says "Did
     * you hear that?", and A, on the left, shouts "BOO!" with a flinch. At the kick's peak B's bubble kicks 7 to 8 pixels away
     * from A, to the right, at 88%, while C's, which isn't in the flinching scene, doesn't move.
     */
    private static void flinchFromTheLeft(ClientGameTestContext context, TestServerContext server, int a, int b, int c) {
        BarkSceneHandle others = play(server, s -> BarkScene.builder()
                .then(entity(s, c), Bark.of(Component.literal("Not my business.")).duration(200).build())
                .build());
        context.waitFor(mc -> typed(c), 100);
        BarkSceneHandle scene = play(server, s -> BarkScene.builder()
                .then(entity(s, b), line("Did you hear that?"))
                .then(BarkTurn.of(entity(s, a), shout("BOO!")).reaction(BarkReaction.flinch()))
                .build());
        long boo = start(context, a);
        freeze(context, boo + 4);
        BubbleRenderState peak = states(context, b).getFirst();
        check(peak.transform().dx >= 7 && peak.transform().dx <= 8.01f && Math.abs(peak.transform().scaleX - 0.88f) < 0.01f,
                "B's bubble kicks 7 to 8 px away from A, to the right, at 88%: dx " + peak.transform().dx + ", scale "
                        + peak.transform().scaleX);
        List<BubbleRenderState> other = states(context, c);
        check(other.size() == 1 && other.getFirst().transform().dx == 0 && other.getFirst().transform().scaleX == 1,
                "C's bubble, in another scene, shows and doesn't move: " + other.stream().map(state -> state.transform().dx + " at "
                        + state.transform().scaleX).toList());
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> scene.isDone() && others.isDone(), 400);
        done(context, server, scene);
    }

    /**
     * barks-private-copy: the player sees only their own private copy. A second player, on a client without Barks, joins 3
     * blocks behind the camera, and A plays a shared scene for everyone in range: "The well ran dry last summer.", then "So
     * we dug a new one by the mill.", then it waits. As its first line shows, the player starts a per-player conversation
     * with A, "Psst. A word, between us.", which asks two replies and waits. The shared scene goes on for the other player,
     * who gets its second line in chat and nothing of the copy, while the client shows A's copy alone: once the first line
     * has left, A's only bubble is the copy's line, under which its replies wait. Once the copy is cancelled and the shared
     * scene goes on, its next line, "Now it gives sweet water.", reaches the client. Over all of it, the client shows over A
     * the shared first line, the copy's line and the shared next line, in that order, and nothing else: the second line, said
     * while the copy played, never reaches it, and nothing is replayed.
     */
    private static void privateCopy(ClientGameTestContext context, TestServerContext server, int a) {
        String well = "The well ran dry last summer.";
        String dug = "So we dug a new one by the mill.";
        String water = "Now it gives sweet water.";
        String psst = "Psst. A word, between us.";
        UUID me = context.computeOnClient(mc -> Objects.requireNonNull(mc.player).getUUID());
        BarksMemoryTests.Client other = server.computeOnServer(s -> BarksMemoryTests.joinClient(s.overworld(), "Listener",
                self(s, me).position().add(0, 0, -3), null));
        try {
            BarkSceneHandle shared = play(server, s -> BarkScene.builder()
                    .then(entity(s, a), line(well)).then(entity(s, a), line(dug)).waitHere("more").then(entity(s, a), line(water))
                    .build());
            context.waitFor(mc -> typed(a), 200);
            // Every text the client shows over A from here on, in the order each first shows, read on each tick of a wait.
            List<String> seen = new CopyOnWriteArrayList<>();
            BarkConversationHandle copy = server.computeOnServer(s -> Barks.talk(BarkConversation.builder("psst")
                    .moment(BarkMoment.builder("psst").then(entity(s, a), line(psst)).replies(BarkReplies.of(
                            BarkReply.of("on", Component.literal("Go on.")).end(), BarkReply.of("later", Component.literal("Later.")).end()))
                            .build())
                    .perPlayer().build(), self(s, me)));
            // Until the shared scene has said its second line and waits, the copy's line has typed and its replies show, and
            // the shared first line has left the client.
            ClientSpeaker speaker = new ClientSpeaker.OfEntity(a);
            context.waitFor(mc -> watch(seen, a) && shared.waitingAt().equals(Optional.of("more")) && typed(a)
                    && ClientReplies.under(speaker) != null && !texts(a).contains(well), 600);
            check(!copy.isDone() && copy.moment().equals(Optional.of("psst")), "the copy waits at its replies: " + copy.outcome());
            List<String> chats = other.chats().stream().map(Component::getString).toList();
            check(said(chats, well) && said(chats, dug) && !said(chats, psst),
                    "the other player sees the shared scene's two lines, and nothing of the copy: " + chats);
            List<String> texts = texts(context, a);
            check(texts.equals(List.of(psst)), "while the copy plays, A's only bubble on the client is the copy's line: " + texts);
            check(!seen.contains(dug), "the shared line said while the copy played never reaches the client: " + seen);
            shoot(context, "barks-private-copy");

            // Ten ticks after the cancel, the shared scene still waiting, for anything it would replay to the client.
            server.runOnServer(s -> copy.cancel());
            int[] ticks = {0};
            context.waitFor(mc -> watch(seen, a) && ++ticks[0] > 10, 20);
            check(copy.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the copy is cancelled: " + copy.outcome());
            boolean continued = server.computeOnServer(s -> shared.continueFrom("more"));
            check(continued, "the shared scene still waits at more, and goes on");
            // Until the client has typed the next line, or the shared scene is over without it.
            context.waitFor(mc -> watch(seen, a) && (texts(a).contains(water) && typed(a) || shared.isDone()), 400);
            check(seen.equals(List.of(well, psst, water)), "the client shows over A the shared first line, the copy's line and the "
                    + "shared scene's next line, in that order, and nothing else: " + seen);
            done(context, server, shared);
        } finally {
            server.runOnServer(s -> s.getPlayerList().remove(other));
            context.runOnClient(mc -> ClientReplies.clear());
        }
    }

    /** The player the client plays, on the server. */
    private static ServerPlayer self(MinecraftServer server, UUID me) {
        return Objects.requireNonNull(server.getPlayerList().getPlayer(me));
    }

    /** Whether a chat line says this text, as "Villager: text" does. */
    private static boolean said(List<String> chats, String text) {
        return chats.stream().anyMatch(chat -> chat.contains(text));
    }

    /** Adds the texts the entity's bubbles show that aren't in {@code seen} yet, and returns true. Called on the client thread. */
    private static boolean watch(List<String> seen, int speaker) {
        for (String text : texts(speaker)) {
            if (!seen.contains(text)) {
                seen.add(text);
            }
        }
        return true;
    }

    /** A line of a scene's, as a player on Barks 0.9 is sent it: with neither a part nor a cue. */
    private static ShowBarkPayload older(int entityId, int lineId, String text, int typing, int hold) {
        return new ShowBarkPayload(entityId, lineId, Component.literal(text), BarkShape.SPEECH,
                Identifier.fromNamespaceAndPath("barks", "neutral"), Optional.empty(), 0, typing, hold, 64.0f, OptionalInt.empty(),
                false, Component.literal("Villager"), ReaderValues.EMPTY, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Plays a scene on the server, from the server thread, and returns its handle. */
    private static BarkSceneHandle play(TestServerContext server, Function<MinecraftServer, BarkScene> scene) {
        return server.computeOnServer(s -> Barks.play(scene.apply(s)));
    }

    /** Waits until the scene is over on the server, then forgets the bubbles it left lingering on the client. */
    private static void done(ClientGameTestContext context, TestServerContext server, BarkSceneHandle scene) {
        context.waitFor(mc -> scene.isDone(), 400);
        context.waitTicks(2);
        context.runOnClient(mc -> {
            ClientBubbles.unfreeze();
            ClientBubbles.clear();
        });
    }

    /** A scene's line, with a hold of 40 ticks. */
    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).duration(40).build();
    }

    /** A scene's shout, with a hold of 40 ticks. */
    private static Bark shout(String text) {
        return Bark.of(Component.literal(text)).shape(BarkShape.SHOUT).duration(40).build();
    }

    private static Entity entity(MinecraftServer server, int id) {
        return Objects.requireNonNull(server.overworld().getEntity(id));
    }

    /** Waits until the speaker shows a bubble, and returns the client tick its newest showed at. */
    private static long start(ClientGameTestContext context, int speaker) {
        context.waitFor(mc -> !ClientBubbles.forEntity(speaker).isEmpty(), 200);
        return context.computeOnClient(mc -> ClientBubbles.forEntity(speaker).getLast().timeline().start());
    }

    /** Stops the clock at a tick and draws a frame there. */
    private static void freeze(ClientGameTestContext context, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
    }

    /** Stops the clock where it is, draws a frame, takes a screenshot, and lets the clock run again. */
    private static void shoot(ClientGameTestContext context, String name) {
        freeze(context, context.computeOnClient(mc -> ClientBubbles.now()));
        screenshot(context, name);
        context.runOnClient(mc -> ClientBubbles.unfreeze());
    }

    /** Whether the entity's newest bubble ends in a cut's dash. Called on the client thread. */
    private static boolean cut(int speaker) {
        List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forEntity(speaker);
        return !entries.isEmpty() && entries.getLast().bubble().line().plainText().endsWith(DASH);
    }

    /** How many glyphs the entity's newest bubble has typed, or -1. Called on the client thread. */
    private static int revealed(int speaker) {
        List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forEntity(speaker);
        return entries.isEmpty() ? -1 : entries.getLast().bubble().revealedSoFar().get();
    }

    /** How many thinking dots the entity's newest bubble showed in the last frame, or 0. Called on the client thread. */
    private static int dots(int speaker) {
        List<BubbleRenderState> states = states(speaker);
        return states.isEmpty() ? 0 : states.getLast().dots();
    }

    /** The texts of an entity's bubbles, oldest first. */
    private static List<String> texts(ClientGameTestContext context, int speaker) {
        return context.computeOnClient(mc -> texts(speaker));
    }

    /** The texts of an entity's bubbles, oldest first. Called on the client thread. */
    private static List<String> texts(int speaker) {
        return ClientBubbles.forEntity(speaker).stream().map(e -> e.bubble().line().plainText()).toList();
    }

    /** Collects what the chat shows, from the line the chat logs for each message it adds, from when it was last cleared. */
    private static final class ChatLog extends AbstractAppender {
        private static final String MARK = "[CHAT] ";
        private final List<String> seen = new CopyOnWriteArrayList<>();

        ChatLog() {
            super("BarksScenesCheck chat", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            int at = message.indexOf(MARK);
            if (at >= 0) {
                seen.add(message.substring(at + MARK.length()));
            }
        }

        /** The chat messages added since {@link #clear}, in order. */
        List<String> lines() {
            return List.copyOf(seen);
        }

        void clear() {
            seen.clear();
        }
    }
}
