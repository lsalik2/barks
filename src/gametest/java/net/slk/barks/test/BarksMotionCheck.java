package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.name;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;

import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEmphasis;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.Barks;
import net.slk.barks.client.BubbleTimeline;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.slf4j.LoggerFactory;

/**
 * The motion, for review by eye against the playground: screenshots (in build/run/clientGameTest/screenshots) over a
 * villager 4 blocks away, each taken with the bubble clock stopped at a chosen tick. They show each ready-made emotion on its
 * sample line arriving, typing its emphasised word, holding and leaving; each edge in each style with an outline, on a
 * speech bubble and a shout; reduced motion; a line dropping in under another, and a sad line's drip at its lowest above
 * the one below; and an emphasised word in a line that wraps. It checks that nothing logs an exception, that every shot's bubbles
 * are drawn, and that 30 emphasised wobbly bubbles at once, each saying a line of its own width so no two share a look,
 * cost the renderer under 2 ms a frame of the render thread's CPU time at 20 frames a second, a frame a tick: in the
 * player's style ({@code motion-crowd}), and again with each line asking for the test pack's animated sign
 * ({@code motion-crowd-skinned}), whose look changes every tick, its edge's and its art's pictures coming round together
 * only every 120 ticks. A third crowd ({@code motion-crowd-effects}) says the lines in the test mod's effects, as
 * {@code barks_test:swaying}, which sways every letter, with one word in {@code <barks_test:jitter>}: Barks calls a mod's
 * code for each of those letters, each frame. With the plain crowd and the skinned one showing, the camera turns from them
 * and none of their bubbles is drawn; turned back, all 30 are, where they were ({@link #crowdOutOfView}). Each crowd stands
 * in the open, so each speaker's rays through blocks are cast every tick and none is blocked; the log gives what they cost.
 * The plain crowd is timed again behind a wall ({@code motion-crowd-walled}), where every bubble shows faint through it,
 * drawn twice, and held to the same 2 ms.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksMotionCheck implements FabricClientGameTest {
    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger("barks-test");
    private static final String VILLAGER = "@e[tag=barks_motion]";
    private static final String CROWD = "@e[tag=barks_crowd]";
    /** Each ready-made emotion with its sample line from the playground. */
    private static final List<Sample> EMOTIONS = List.of(
            new Sample("neutral", "Welcome to the <em>laboratory</em>!"),
            new Sample("happy", "That was a <em>HUGEEEE</em> catch!"),
            new Sample("angry", "Get <em>OUT</em> of my field!"),
            new Sample("sad", "I lost my <em>favourite</em> hoe..."),
            new Sample("scared", "W-what was <em>that</em> noise?"),
            new Sample("surprised", "You found <em>DIAMONDS</em>?!"),
            new Sample("excited", "We are going to the <em>NETHER</em>!"),
            new Sample("sleepy", "Five more <em>minutes</em>..."),
            new Sample("dizzy", "Which way is <em>up</em> again?"));
    private static final List<BarkEdge> EDGES = List.of(BarkEdge.spiky(), BarkEdge.puffy(), BarkEdge.wobbly(), BarkEdge.droopy());
    /** The styles the edges are shot in: one see-through, one dark and two light. */
    private static final List<BubbleStyleKind> EDGE_STYLES = List.of(
            BubbleStyleKind.DEFAULT, BubbleStyleKind.TOOLTIP, BubbleStyleKind.PIXEL, BubbleStyleKind.PANEL);
    /** When the edges are shot, in ticks since shown: the line is typed, and a droopy edge's drip has formed. */
    private static final int EDGE_TICK = 24;
    /** A droopy edge's drip forms and falls every this many ticks, and falls over the last 12 of them. */
    private static final int DRIP_CYCLE = 40;
    /** Where in its cycle the drip is caught: at the end of its fall, when it is lowest. */
    private static final int DRIP_FALLING = 39;
    /** A crowd's budget a frame, of the render thread's CPU time (or the wall clock's, where the JVM gives no CPU time). */
    private static final double MAX_AVERAGE_NANOS = 2_000_000;
    /**
     * The frame rate a crowd is timed at, the game's cap for the timed ticks: 20 a second, a frame a tick, so each frame
     * carries all the tick's paints. A machine that draws more frames a tick spreads them thinner, and would pass a cost
     * a slow one fails; at the cap the budget is the worst case on every machine.
     */
    private static final int CROWD_FRAMERATE = 20;
    /**
     * The crowds' line: dizzy's sample line without its last word, 82 font pixels wide, so with the 0 to 29 {@code !}s each
     * villager adds to it ({@link #crowdSays}) every line is one row, at most {@code BubbleLayout.MAX_WIDTH} wide, and 112
     * on average, as wide as the sample line.
     */
    private static final String CROWD_LINE = "Which way is <em>up</em>?";
    /** The crowd's line with its word in the test mod's jitter in place of {@code <em>}, for the effects crowd. */
    private static final String EFFECTS_LINE = "Which way is <barks_test:jitter>up</barks_test:jitter>?";
    /**
     * How far the stack's dropping bubble falls from, in pixels: from high enough that it passes over the text of the
     * bubble above it at first. Stacked bubbles sit 5 pixels apart, with room for happy's motion besides, and text sits 4
     * pixels inside its frame, so from the drop's default 14 the box never reaches the text above.
     */
    private static final float DROP = 24;

    /** A ready-made emotion's id path and its sample line. */
    private record Sample(String id, String line) {}

    /**
     * The client ticks a bubble is shot at: arriving, 2 ticks in; typing, 2 ticks after its emphasised word's first letter
     * (rounded up to a whole tick); the hold, 30 ticks after its last letter (likewise); where it is stopped; and the middle
     * of the leaving that follows. Also when those two letters are typed, in ticks since shown.
     */
    private record Moments(long start, long arriving, long typing, long hold, long stop, long leaving, double emphasised,
                           double typed) {}

    /**
     * A timed crowd.
     *
     * @param crowd     the crowd's bubbles in the last frame
     * @param artFrames each frame of a skin's art that the first bubble drawn showed at the timing's samples; only 0 for a
     *                  crowd in a style, or in a still skin
     */
    private record Timed(List<BubbleRenderState> crowd, Set<Integer> artFrames) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        // Test emotions: one per edge, and happy dropping in. The registry is static, so the integrated server sees them too.
        for (BarkEdge edge : EDGES) {
            BarkEmotions.register(BarkEmotion.builder(Identifier.fromNamespaceAndPath("test", "edge_" + name(edge.move())))
                    .edge(edge).build());
        }
        BarkEmotions.register(BarkEmotions.HAPPY.toBuilder(Identifier.fromNamespaceAndPath("test", "happy_drop"))
                .arrive(BarkArrival.drop().distance(DROP)).build());

        ThrownCollector thrown = new ThrownCollector("BarksMotionCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            // Facing south, at a villager 4 blocks off that faces back; first person with the HUD hidden, so nothing is between.
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_motion\"]}");
            int villager = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            configure(context, c -> {});
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            // Each emotion on its sample line, at four moments.
            for (Sample sample : EMOTIONS) {
                say(server, quoted(sample.line()) + " {emotion:\"barks:" + sample.id() + "\",duration:200}");
                Moments at = moments(context, villager, false);
                log("motion-" + sample.id(), at);
                shoot(context, villager, at.arriving(), 1, "motion-" + sample.id() + "-arriving");
                shoot(context, villager, at.typing(), 1, "motion-" + sample.id() + "-typing");
                shoot(context, villager, at.hold(), 1, "motion-" + sample.id() + "-hold");
                stopAt(context, server, villager, at.stop());
                shoot(context, villager, at.leaving(), 1, "motion-" + sample.id() + "-leaving");
                gone(context, villager);
            }

            // Each edge in each style with an outline, on a speech bubble and a shout.
            for (BubbleStyleKind style : EDGE_STYLES) {
                configure(context, c -> c.style = style);
                for (BarkEdge edge : EDGES) {
                    for (BarkShape shape : List.of(BarkShape.SPEECH, BarkShape.SHOUT)) {
                        say(server, quoted("Welcome to the laboratory!") + " {emotion:\"test:edge_" + name(edge.move())
                                + "\",shape:\"" + name(shape) + "\",duration:200}");
                        long start = start(context, villager, 1);
                        shoot(context, villager, start + EDGE_TICK, 1,
                                "motion-edge-" + name(edge.move()) + "-" + name(style) + "-" + name(shape));
                        server.runCommand("bark stop " + VILLAGER);
                        gone(context, villager);
                    }
                }
            }
            configure(context, c -> {});

            // Reduced motion: the whole line shows at once, and the emphasised word stays big without moving.
            configure(context, c -> c.reducedMotion = true);
            for (String id : List.of("happy", "angry")) {
                Sample sample = EMOTIONS.stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
                say(server, quoted(sample.line()) + " {emotion:\"barks:" + id + "\",duration:200}");
                Moments at = moments(context, villager, true);
                log("motion-reduced-" + id, at);
                shoot(context, villager, at.typing(), 1, "motion-reduced-" + id + "-typing");
                shoot(context, villager, at.hold(), 1, "motion-reduced-" + id + "-hold");
                server.runCommand("bark stop " + VILLAGER);
                gone(context, villager);
            }
            configure(context, c -> {});

            // A stack: a neutral line, then happy dropping in under it, falling from above past it at first, and drawn in
            // front of it.
            say(server, quoted(EMOTIONS.get(0).line()) + " {emotion:\"barks:neutral\",duration:1}");
            say(server, quoted(EMOTIONS.get(1).line()) + " {emotion:\"test:happy_drop\",duration:200}");
            long drop = start(context, villager, 2);
            // The overlap shot is taken where the dropping box reaches furthest over that text.
            int overlapTick = 0;
            float[] overlap = {0, 0};
            for (int t = 1; t <= 12; t++) {
                long tick = drop + t;
                context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
                context.waitTick();
                float[] over = context.computeOnClient(mc -> overText(states(villager)));
                if (over[0] > overlap[0]) {
                    overlapTick = t;
                    overlap = over;
                }
            }
            check(overlapTick > 0, "the dropping bubble passes over the text of the one above it");
            LOGGER.info(String.format(Locale.ROOT, "motion-stack-overlap: %d ticks into the drop, the dropping box reaches %.2f px"
                    + " over the text above, at opacity %.2f", overlapTick, overlap[0], overlap[1]));
            shoot(context, villager, drop + overlapTick, 2, "motion-stack-overlap");
            // Drawn nearer than the bubble it passes over, so that bubble's text doesn't show over its box.
            List<Float> pushes = context.computeOnClient(mc -> states(villager).stream()
                    .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).map(BubbleRenderState::push).toList());
            check(pushes.get(1) < pushes.get(0), "the dropping bubble is drawn nearer than the one above it: " + pushes);
            for (int t : new int[] {2, 6, 12}) {
                shoot(context, villager, drop + t, 2, "motion-stack-" + t);
            }
            server.runCommand("bark stop " + VILLAGER);
            gone(context, villager);

            // Two sad lines: the upper one, without a tail, droops along its whole bottom, and its drip falls towards the
            // bubble below it.
            say(server, quoted(EMOTIONS.get(3).line()) + " {emotion:\"barks:sad\",duration:1}");
            say(server, quoted("Nobody even <em>noticed</em>...") + " {emotion:\"barks:sad\",duration:200}");
            start(context, villager, 2);
            // The first tick the drip is at its lowest once the lower bubble has arrived; the upper has not started to leave.
            long falling = context.computeOnClient(mc -> {
                List<SpeakerBubbles.Entry<ClientBubble>> sad = ClientBubbles.forEntity(villager);
                BubbleTimeline upper = sad.get(0).timeline();
                long lowerArrived = sad.get(1).timeline().start() + BarkEmotions.SAD.arrival().ticks();
                long tick = upper.start() + DRIP_FALLING;
                while (tick < lowerArrived) {
                    tick += DRIP_CYCLE;
                }
                check(tick < upper.lifeEnd() - BarkEmotions.SAD.leaving().ticks(), "the upper sad bubble has not started leaving");
                return tick;
            });
            shoot(context, villager, falling, 2, "motion-stack-sad");
            // Oldest line first: the upper bubble, then the lower one.
            List<Boolean> tails = context.computeOnClient(mc -> states(villager).stream()
                    .sorted(Comparator.comparingInt(BubbleRenderState::lineId)).map(s -> s.painted().tail()).toList());
            check(tails.equals(List.of(false, true)),
                    "only the lower, newer sad bubble has a tail, not the upper, older one (oldest first): " + tails);
            server.runCommand("bark stop " + VILLAGER);
            gone(context, villager);

            // A line that wraps, with the emphasised word at its widest: its row is laid out wider than 140 px.
            say(server, quoted("Well now, that really was a <em>HUGEEEE</em> catch, the biggest this year!")
                    + " {emotion:\"barks:happy\",duration:200}");
            start(context, villager, 1);
            long widest = context.computeOnClient(mc -> {
                SpeakerBubbles.Entry<ClientBubble> entry = ClientBubbles.forEntity(villager).getLast();
                int[] run = firstRun(entry.bubble());
                return entry.timeline().start() + (long) Math.ceil(typedAt(entry, run[1]) + 3);
            });
            shoot(context, villager, widest, 1, "motion-wrapped-widest");
            int width = context.computeOnClient(mc -> states(villager).getFirst().painted().width());
            LOGGER.info("motion-wrapped-widest: the box is {} px wide", width);
            check(width > 140, "the wrapped line's box grows past 140 px while its emphasised word is widest: " + width + " px");
            server.runCommand("bark stop " + VILLAGER);
            gone(context, villager);

            // Performance: 30 villagers in a 6 by 5 grid ahead, each saying a dizzy line with an emphasised word, so every
            // bubble has a wobbly edge, an emphasised word that stretches and text that wobbles. Each says a line of its
            // own width, so no two bubbles share a look, and each paints its own.
            server.runCommand("kill " + VILLAGER);
            for (int row = 0; row < 5; row++) {
                for (int column = 0; column < 6; column++) {
                    server.runCommand(String.format(Locale.ROOT,
                            "execute at @p run summon villager %.1f ~ %.1f {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_crowd\"]}",
                            -4.5 + 2 * column, 6.5 + 2 * row));
                }
            }
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(5);
            crowdSays(server, CROWD_LINE, "{emotion:\"barks:dizzy\",duration:200}");
            List<BubbleRenderState> crowd = timeCrowd(context, "motion-crowd", "30 bubbles").crowd();
            check(crowd.stream().allMatch(b -> b.painted().image() == null), "the crowd is in the player's style, drawn as rectangles");
            check(crowd.stream().allMatch(b -> b.faint() == 0f), "the crowd stands in the open, so none of it shows faint");
            crowdOutOfView(context, "the crowd");
            server.runCommand("bark stop " + CROWD);
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);

            // The same crowd behind a stone wall 4 high, 2.5 blocks ahead, so each speaker's anchor is hidden, its first ray
            // is blocked, and every bubble shows faint through the wall, drawn twice, under the same 2 ms. The looks the
            // open crowd painted are given up first, so this crowd paints its own, as that one did.
            server.runCommand("execute at @p run fill -8 ~ 3 9 ~3 3 minecraft:stone");
            singleplayer.getConnection().waitForChunksRender();
            context.runOnClient(mc -> BubbleRenderer.clearLooks());
            crowdSays(server, CROWD_LINE, "{emotion:\"barks:dizzy\",duration:200}");
            List<BubbleRenderState> walled = timeCrowd(context, "motion-crowd-walled", "30 bubbles behind a wall").crowd();
            check(walled.stream().allMatch(b -> b.faint() == 1f), "behind the wall, the whole crowd shows faint: "
                    + walled.stream().map(BubbleRenderState::faint).toList());
            server.runCommand("bark stop " + CROWD);
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);
            server.runCommand("execute at @p run fill -8 ~ 3 9 ~3 3 minecraft:air");
            singleplayer.getConnection().waitForChunksRender();

            // The same crowd, each line asking for the test pack's animated sign: every bubble is one texture, whose grain
            // moves to a new frame every 3 ticks, and whose wobbly edge is cut into the sign's outline anew every tick. Its
            // edge's 40 pictures and its art's 4 frames come round together every 120 ticks, longer than the timing, so
            // every bubble is painted again and written into its texture every tick that is timed.
            server.runOnServer(s -> {
                List<? extends Entity> villagers = crowd(s);
                for (int i = 0; i < villagers.size(); i++) {
                    Barks.say(villagers.get(i), Bark.of(Component.literal(CROWD_LINE + "!".repeat(i)))
                            .emotion(BarkEmotions.DIZZY).skin(BarksSkinsCheck.ANIMATED).duration(200));
                }
            });
            Timed timed = timeCrowd(context, "motion-crowd-skinned", "30 bubbles in the animated sign");
            List<BubbleRenderState> skinned = timed.crowd();
            check(skinned.stream().allMatch(b -> b.painted().style() instanceof SkinStyle skin
                            && skin.skin().id().equals(BarksSkinsCheck.ANIMATED) && b.texture() != null),
                    "the crowd wears the animated sign, each bubble from a texture");
            // the sign's 4 frames, 3 ticks each, go round 8 times in the 100 ticks, so the timing holds the repaints; samples 10
            // ticks apart land 3 or 4 frames on, so they see more than one
            check(!context.computeOnClient(mc -> BarksConfig.client().reducedMotion) && timed.artFrames().size() > 1,
                    "reduced motion is off, and the sign's art moved on while it was timed: " + timed.artFrames());
            crowdOutOfView(context, "the skinned crowd");
            server.runCommand("bark stop " + CROWD);
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);

            // The same crowd in the test mod's effects: dizzy with a custom text motion that sways every letter, and one
            // word in a tag effect that shifts and swaps its letters, so Barks calls a mod's code for each letter each frame.
            int swayed = BarksTestClient.SWAY_CALLS.get();
            int jittered = BarksTestClient.JITTER_CALLS.get();
            crowdSays(server, EFFECTS_LINE, "{emotion:\"barks_test:swaying\",duration:200}");
            timeCrowd(context, "motion-crowd-effects", "30 bubbles with mod effects");
            check(BarksTestClient.SWAY_CALLS.get() > swayed && BarksTestClient.JITTER_CALLS.get() > jittered,
                    "the crowd's sway and jitter were called");
            server.runCommand("bark stop " + CROWD);
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);
        } finally {
            context.runOnClient(mc -> {
                ClientBubbles.unfreeze();
                BarksConfig.setClient(original);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /**
     * Waits until the crowd's 30 bubbles show, then times the renderer over 100 ticks with the game's frame rate capped at
     * {@link #CROWD_FRAMERATE}, a frame a tick, takes a screenshot, and checks that the 30 bubbles are drawn and cost under
     * 2 ms a frame on average. It logs what the speakers' rays through blocks cost, a
     * cast of a speaker's points on average and for 30 of them, as the renderer times them by the wall clock: a crowd's
     * speakers cast once a tick each. The cap is the player's again once the timing is read, whatever happens. The budget is
     * checked against the render thread's CPU time, which leaves out all the time the thread is off the processor: while
     * the machine's other work runs, so a busy machine doesn't fail it, but also while the renderer itself is blocked, on a
     * lock, a GPU fence or a page-in. A change that makes the renderer block shows only in the wall clock's average, logged
     * beside it. Where the JVM gives no thread's CPU time, the wall clock's average is checked, and the log says so. CPU
     * timing is turned off again once the totals are read. Every 10 ticks of the timing, it notes which frame of a skin's
     * art one bubble shows, the same bubble each time: seldom enough not to weigh on the frames timed, and often enough to
     * catch art that moves on every few ticks.
     *
     * @param name what the crowd is shot as
     * @param what what the crowd is, for the log and the checks
     * @return the crowd's bubbles in the last frame, and the art's frames that one bubble showed
     */
    private static Timed timeCrowd(ClientGameTestContext context, String name, String what) {
        context.waitFor(mc -> ClientBubbles.all().size() == 30, 100);
        int framerate = context.computeOnClient(mc -> {
            int was = mc.options.framerateLimit().get();
            mc.options.framerateLimit().set(CROWD_FRAMERATE);
            return was;
        });
        long[] timing;
        boolean cpu;
        Set<Integer> artFrames = new TreeSet<>();
        try {
            context.waitTicks(1); // a tick at the capped rate before the timing starts
            cpu = context.computeOnClient(mc -> BubbleRenderer.resetRenderTiming(true));
            // the sampled bubble's line, picked at the first sample that draws one
            int[] line = {Integer.MIN_VALUE};
            for (int sample = 0; sample < 10; sample++) {
                context.waitTicks(10);
                OptionalInt frame = context.computeOnClient(mc -> {
                    List<BubbleRenderState> drawn = BubbleRenderer.lastFrame();
                    if (line[0] == Integer.MIN_VALUE && !drawn.isEmpty()) {
                        line[0] = drawn.getFirst().lineId();
                    }
                    return drawn.stream().filter(b -> b.lineId() == line[0]).mapToInt(b -> b.painted().box().artFrame())
                            .findFirst();
                });
                frame.ifPresent(artFrames::add);
            }
            timing = context.computeOnClient(mc -> {
                long[] totals = {BubbleRenderer.renderNanos(), BubbleRenderer.renderCpuNanos(), BubbleRenderer.renderFrames(),
                        BubbleRenderer.sightNanos(), BubbleRenderer.sightCasts()};
                BubbleRenderer.resetRenderTiming(); // CPU timing off, for the rest of the run
                return totals;
            });
        } finally {
            context.runOnClient(mc -> mc.options.framerateLimit().set(framerate));
        }
        List<BubbleRenderState> crowd = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
        screenshot(context, name);
        long frames = timing[2];
        check(frames > 0, "frames were drawn");
        check(!cpu || timing[1] > 0, "the CPU clock ran: " + timing[1] + " ns");
        double wall = (double) timing[0] / frames;
        double cpuTime = (double) timing[1] / frames;
        String cpuPhrase = cpu ? String.format(Locale.ROOT, "CPU %.3f ms a frame", cpuTime / 1e6)
                : "CPU time isn't available here: timing by the wall clock";
        // The wall clock's phrase is the one older logs have, so runs before and after CPU timing compare.
        LOGGER.info("Rendering {} took {} ms a frame on average, over {} frames; {}; one bubble showed the art's frames {}", what,
                String.format(Locale.ROOT, "%.3f", wall / 1e6), frames, cpuPhrase, artFrames);
        long casts = timing[4];
        double cast = casts == 0 ? 0 : (double) timing[3] / casts;
        LOGGER.info(String.format(Locale.ROOT, "Rendering %s, the speakers' rays through blocks were cast %d times, %.2f a frame,"
                + " %.1f µs a speaker on average by the wall clock, so %.3f ms for 30 speakers; %.3f ms a frame on average", what,
                casts, (double) casts / frames, cast / 1e3, 30 * cast / 1e6, timing[3] / 1e6 / frames));
        check(crowd.size() == 30, "the 30 bubbles are drawn: " + crowd.size());
        Set<BubbleRenderState.Painted> looks = Collections.newSetFromMap(new IdentityHashMap<>());
        crowd.forEach(bubble -> looks.add(bubble.painted()));
        check(looks.size() == 30, "no two of the 30 bubbles share a look: " + looks.size() + " looks");
        check((cpu ? cpuTime : wall) < MAX_AVERAGE_NANOS, cpu
                ? String.format(Locale.ROOT, "rendering %s takes under 2 ms a frame of the render thread's CPU time: %.3f ms over "
                        + "%d frames (%.3f ms by the wall clock)", what, cpuTime / 1e6, frames, wall / 1e6)
                : String.format(Locale.ROOT, "rendering %s takes under 2 ms a frame by the wall clock, as the JVM gives no CPU time: "
                        + "%.3f ms over %d frames", what, wall / 1e6, frames));
        return new Timed(crowd, artFrames);
    }

    /**
     * Turns the camera 90 degrees from the crowd showing, to look straight up, for 5 ticks at {@link #CROWD_FRAMERATE}, and
     * checks that none of its bubbles is drawn; then turns it back to the pitch it had, and checks that all 30 are drawn on
     * the next frame, each at the lift it had before turning and from a texture if it was then. Looking up, every anchor is
     * still in front of the camera, a little above its eyes, so a bubble is left out only for lying outside the view.
     * Turned aside instead, half the crowd would be behind the camera, which leaves it out anyway, and the nearest row's
     * ends would still be in view. The renderer's time a frame while turned away is logged.
     *
     * @param what what the crowd is, for the log and the checks
     */
    private static void crowdOutOfView(ClientGameTestContext context, String what) {
        Map<Integer, Place> before = context.computeOnClient(mc -> places(BubbleRenderer.lastFrame()));
        check(before.size() == 30, "the 30 bubbles of " + what + " are drawn before the camera turns: " + before.size());
        float pitched = context.computeOnClient(mc -> Objects.requireNonNull(mc.player).getXRot());
        int framerate = context.computeOnClient(mc -> {
            int was = mc.options.framerateLimit().get();
            mc.options.framerateLimit().set(CROWD_FRAMERATE);
            pitch(mc, -90);
            return was;
        });
        int drawn;
        long[] timing;
        boolean cpu;
        try {
            cpu = context.computeOnClient(mc -> BubbleRenderer.resetRenderTiming(true));
            context.waitTicks(5);
            drawn = context.computeOnClient(mc -> BubbleRenderer.lastFrame().size());
            timing = context.computeOnClient(mc -> {
                long[] totals = {BubbleRenderer.renderNanos(), BubbleRenderer.renderCpuNanos(), BubbleRenderer.renderFrames()};
                BubbleRenderer.resetRenderTiming();
                return totals;
            });
        } finally {
            context.runOnClient(mc -> {
                pitch(mc, pitched);
                mc.options.framerateLimit().set(framerate);
            });
        }
        long frames = Math.max(1, timing[2]);
        LOGGER.info(String.format(Locale.ROOT, "With the camera turned from %s, rendering took %.3f ms a frame on average, over %d"
                + " frames; %s", what, timing[0] / 1e6 / frames, timing[2], cpu
                ? String.format(Locale.ROOT, "CPU %.3f ms a frame", timing[1] / 1e6 / frames) : "CPU time isn't available here"));
        check(drawn == 0, "with the camera turned 90 degrees from " + what + ", to look straight up, none of its bubbles is drawn: "
                + drawn + " drawn");
        context.waitTick();
        Map<Integer, Place> back = context.computeOnClient(mc -> places(BubbleRenderer.lastFrame()));
        check(back.size() == 30, "turned back to " + what + ", its 30 bubbles are drawn on the next frame: " + back.size());
        check(back.equals(before), "turned back to " + what + ", each bubble is drawn at the lift it had before turning, from a"
                + " texture if it was then: " + before + " before, " + back + " after");
    }

    /**
     * Where a bubble is drawn in its speaker's stack, and whether it is drawn from a texture.
     *
     * @param lift     its lift, in font pixels
     * @param textured whether it is drawn from a skin's texture
     */
    private record Place(float lift, boolean textured) {}

    /** Each bubble drawn, by its line's id, and where it is drawn. Called on the client thread. */
    private static Map<Integer, Place> places(List<BubbleRenderState> drawn) {
        return drawn.stream().collect(Collectors.toMap(BubbleRenderState::lineId, b -> new Place(b.lift(), b.texture() != null)));
    }

    /** Turns the player, and so the first-person camera, to a pitch from the next frame on, at once: -90 looks straight up. */
    private static void pitch(Minecraft mc, float xRot) {
        LocalPlayer player = Objects.requireNonNull(mc.player);
        player.setXRot(xRot);
        player.xRotO = xRot;
    }

    /** The crowd's 30 villagers, in a set order. */
    private static List<? extends Entity> crowd(MinecraftServer server) {
        return server.overworld().getEntities(EntityTypes.VILLAGER, v -> v.entityTags().contains("barks_crowd")).stream()
                .sorted(Comparator.comparing(Entity::getStringUUID)).toList();
    }

    /**
     * Has each of the crowd's 30 villagers say its own line, all in one tick: {@code line} with 0 to 29 {@code !}s after
     * it, 2 font pixels each, so no two lines are the same width and no two bubbles share a look.
     *
     * @param line    the line, with Barks's markup
     * @param options the {@code /bark say} options, as SNBT
     */
    private static void crowdSays(TestServerContext server, String line, String options) {
        server.runOnServer(s -> {
            List<? extends Entity> villagers = crowd(s);
            for (int i = 0; i < villagers.size(); i++) {
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),
                        "bark say " + villagers.get(i).getStringUUID() + " " + quoted(line + "!".repeat(i)) + " " + options);
            }
        });
    }

    /** Has the villager say a line. */
    private static void say(TestServerContext server, String rest) {
        server.runCommand("bark say " + VILLAGER + " " + rest);
    }

    /** Waits until the speaker shows {@code count} bubbles, and returns the client tick its newest showed at. */
    private static long start(ClientGameTestContext context, int speaker, int count) {
        context.waitFor(mc -> ClientBubbles.forEntity(speaker).size() == count, 200);
        return context.computeOnClient(mc -> ClientBubbles.forEntity(speaker).getLast().timeline().start());
    }

    /**
     * Waits until the speaker's line shows, and works out when to shoot it. It is stopped where the playground's hold ends,
     * so its leaving is shot at the same moment as the playground's: 40 ticks after the last letter, or, for a stretched or
     * swollen word that settles back, 16 ticks after it has.
     */
    private static Moments moments(ClientGameTestContext context, int speaker, boolean reducedMotion) {
        long start = start(context, speaker, 1);
        return context.computeOnClient(mc -> {
            SpeakerBubbles.Entry<ClientBubble> entry = ClientBubbles.forEntity(speaker).getLast();
            ClientBubble bubble = entry.bubble();
            int[] run = firstRun(bubble);
            double typed = typedAt(entry, bubble.line().glyphs().size() - 1);
            double holdEnd = typed + 40;
            BarkEmphasis emphasis = bubble.emotion().emphasis();
            boolean settles = emphasis.move() == BarkEmphasis.Move.STRETCH || emphasis.move() == BarkEmphasis.Move.SWELL;
            if (settles && !emphasis.heldUntilItGoes()) {
                holdEnd = Math.max(holdEnd, typedAt(entry, run[1]) + 3 + emphasis.holdTicks() + 16);
            }
            long stop = start + (long) Math.ceil(holdEnd);
            int leaving = reducedMotion ? BubbleTimeline.FADE_OUT_TICKS : bubble.emotion().leaving().ticks();
            double emphasised = typedAt(entry, run[0]);
            return new Moments(start, start + 2, start + (long) Math.ceil(emphasised + 2), start + (long) Math.ceil(typed + 30),
                    stop, stop + leaving / 2, emphasised, typed);
        });
    }

    /** The first and last glyph of a bubble's first emphasised run. Called on the client thread. */
    private static int[] firstRun(ClientBubble bubble) {
        List<Glyph<Style>> glyphs = bubble.line().glyphs();
        int first = 0;
        while (!glyphs.get(first).effects().contains(BarkMarkup.EM)) {
            first++;
        }
        int last = first;
        while (last + 1 < glyphs.size() && glyphs.get(last + 1).effects().contains(BarkMarkup.EM)) {
            last++;
        }
        return new int[] {first, last};
    }

    /** When a glyph is typed, in ticks since its bubble showed. */
    private static double typedAt(SpeakerBubbles.Entry<ClientBubble> entry, int glyph) {
        BubbleTimeline timeline = entry.timeline();
        return timeline.typingStart() - timeline.start() + entry.bubble().schedule().time(glyph);
    }

    /** Logs the moments a line is shot at, in ticks since it showed, to find the playground's same moments. */
    private static void log(String name, Moments at) {
        LOGGER.info(String.format(Locale.ROOT,
                "%s: arriving +%d, typing +%d (the word's first letter typed at +%.3f), hold +%d (the last letter at +%.3f),"
                        + " stopped +%d, leaving +%d", name, at.arriving() - at.start(), at.typing() - at.start(), at.emphasised(),
                at.hold() - at.start(), at.typed(), at.stop() - at.start(), at.leaving() - at.start()));
    }

    /** Stops the clock at a tick, stops the villager's line there, and waits until the client has it leaving. */
    private static void stopAt(ClientGameTestContext context, TestServerContext server, int speaker, long tick) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        server.runCommand("bark stop " + VILLAGER);
        context.waitFor(mc -> ClientBubbles.forEntity(speaker).getLast().timeline().endedEarly(), 60);
    }

    /**
     * Stops the clock at a tick, draws a frame, checks that the speaker's {@code count} bubbles are drawn, and takes a
     * screenshot.
     */
    private static void shoot(ClientGameTestContext context, int speaker, long tick, int count, String name) {
        context.runOnClient(mc -> ClientBubbles.freezeAt(tick));
        context.waitTick();
        int drawn = context.computeOnClient(mc -> states(speaker).size());
        check(drawn == count, name + ": " + count + " bubble(s) drawn, not " + drawn);
        screenshot(context, name);
    }

    /** Lets the clock run again and waits until the speaker's bubbles are gone. */
    private static void gone(ClientGameTestContext context, int speaker) {
        context.runOnClient(mc -> ClientBubbles.unfreeze());
        context.waitFor(mc -> ClientBubbles.forEntity(speaker).isEmpty(), 200);
    }

    /**
     * How far, in font pixels, the newest of a speaker's two bubbles reaches up over the text of the one above it, as drawn
     * (positive while its box, edge included, covers some of that text), and the newest bubble's opacity. Called on the
     * client thread, inside the frame's call.
     */
    private static float[] overText(List<BubbleRenderState> states) {
        if (states.size() != 2) {
            return new float[] {0, 0};
        }
        BubbleRenderState lower = states.get(0).lineId() > states.get(1).lineId() ? states.get(0) : states.get(1);
        BubbleRenderState upper = lower == states.get(0) ? states.get(1) : states.get(0);
        // In font pixels down from the anchor: a box pixel row y is drawn at scale * (dy + (y - bottom) * scaleY) - lift,
        // the upper bubble at the smaller scale it steps back to. An edge reaches above the box's top row, so the top is the
        // highest rectangle.
        int top = lower.painted().rects().stream().mapToInt(BubbleRenderState.Rect::y0).min().orElse(0);
        float lowerTop = lower.scale() * (lower.transform().dy + (top - lower.painted().bottom()) * lower.transform().scaleY)
                - lower.lift();
        float upperTextBottom = upper.scale() * (upper.transform().dy
                + (upper.painted().textY() + upper.painted().box().textHeight() - upper.painted().bottom())
                * upper.transform().scaleY) - upper.lift();
        return new float[] {upperTextBottom - lowerTop, lower.alpha()};
    }
}
