package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.name;
import static net.slk.barks.test.ClientChecks.pixel;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.rgb;
import static net.slk.barks.test.ClientChecks.rules;
import static net.slk.barks.test.ClientChecks.say;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.screenshotImage;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.stop;
import static net.slk.barks.test.ClientChecks.typed;
import static net.slk.barks.test.ClientChecks.waitForBlock;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.client.render.Placement;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.joml.Vector2i;

/**
 * The look of the bubbles, for review by eye: screenshots (in build/run/clientGameTest/screenshots) of every style and shape
 * over a villager 4 blocks away, a bubble above a visible name tag with name tabs off, the effects, a stack, a wall with and
 * without see-through and on a server that forbids it, an item picture behind the wall and in the open, block pictures with
 * see-through on and off, a wall of barriers, a wall beside the speaker, block pictures reaching past its face with and
 * without a faint pass, the player's own bubble in first and third person, the fade near the edge of the range with Distance
 * Fade off and on, three neighbours talking at once at a bubble size of 1, looked at straight and turned, and a neighbour
 * just in front of the camera, faded by its nearness, over the middle one. It checks that nothing logs an exception, that
 * the far fade makes a bubble near the edge of its range fainter still, that a bubble behind a wall shows faint through it,
 * fainter than with see-through on, and not at all where the server forbids see-through, that an item picture behind the
 * wall shows with its bubble, faint or in full, and in full over its box in the open, that one behind barriers, which draw
 * nothing, isn't faint, that a bubble reaching past the face of a wall beside its speaker shows faint, the ray to its
 * picture past the face blocked and those to its pictures in plain view not, which have no sprite over them, that the
 * player's own bubble is not drawn in first person, that of overlapping neighbours the nearest speaker's bubble stays full
 * and the others fade, and that a bubble faded out close to the camera fades none behind it.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksLookCheck implements FabricClientGameTest {
    private static final String VILLAGER = "@e[type=villager,limit=1]";
    private static final String TEXT = "Welcome to the laboratory! Every channeler starts the same way.";
    /** BarksStylesCheck's line: a diamond's picture, then the word in aqua, and a word in gold. */
    private static final String PICTURE_LINE =
            "Bring me three <item:minecraft:diamond></item> <aqua>diamonds</aqua> and I'll forge you a <gold>blade</gold>.";
    /** Large pictures of two blocks, a plain one and one with a special model, and of a flat item. */
    private static final String BLOCK_PICTURES =
            "<item:minecraft:stone:large/>, <item:minecraft:chest:large/> and <item:minecraft:diamond:large/>";
    /**
     * The opacity of Default's fill in a bubble's faint pass at the default darkness, at full faint: its 0.35, as a byte,
     * times the faint pass's 0.4, as the painter fades it.
     */
    private static final float FAINT_BOX = (int) (Math.round(0.35 * 255) * 0.4f) / 255f;
    /** Block pictures at both ends of a line long enough to reach past the face of a wall beside its speaker. */
    private static final String EDGE_PICTURES = "<item:minecraft:stone:large></item><item:minecraft:chest:large></item> "
            + "Welcome to the laboratory! Every channeler starts <item:minecraft:stone:large></item>"
            + "<item:minecraft:chest:large></item>";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksLookCheck");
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
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f]}");
            int villager = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            int player = context.computeOnClient(mc -> mc.player.getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            // Every style draws every shape.
            for (BubbleStyleKind style : BubbleStyleKind.values()) {
                configure(context, c -> c.style = style);
                for (BarkShape shape : BarkShape.values()) {
                    say(context, server, villager, VILLAGER, quoted(TEXT) + " {duration:200,shape:\"" + name(shape) + "\"}");
                    check(!states(context, villager).isEmpty(), "the " + name(style) + " " + name(shape) + " bubble is drawn");
                    screenshot(context, "barks-" + name(style) + "-" + name(shape));
                    stop(context, server, villager, VILLAGER);
                }
            }
            configure(context, c -> {});

            // A visible name tag (which shows only with the HUD on), with name tabs off: the tag isn't hidden, and the bubble
            // sits above it. With name tabs on, the name would be on the bubble's tab instead, and the tag hidden
            // (BarksStylesCheck).
            server.runCommand("data merge entity " + VILLAGER + " {CustomName:\"Researcher\",CustomNameVisible:1b}");
            configure(context, c -> c.nameTabs = false);
            hud(context, true);
            say(context, server, villager, VILLAGER, quoted("Welcome to the laboratory!") + " {duration:200}");
            screenshot(context, "barks-name-tag-visible");
            stop(context, server, villager, VILLAGER);
            hud(context, false);
            configure(context, c -> {});
            server.runCommand("data merge entity " + VILLAGER + " {CustomNameVisible:0b}");
            server.runCommand("data remove entity " + VILLAGER + " CustomName");

            // The three effects, each on a word.
            say(context, server, villager, VILLAGER,
                    quoted("<shake>Angry</shake> <wave>happy</wave> <tremble>scared</tremble>") + " {duration:200}");
            screenshot(context, "barks-effects");
            stop(context, server, villager, VILLAGER);

            // Bold: each bold letter is a pixel wider, moving or not, so bolding "my" and "hoe" widens the bubble by 5.
            say(context, server, villager, VILLAGER, quoted("That is my hoe!") + " {duration:200}");
            int plainWidth = states(context, villager).getFirst().painted().width();
            stop(context, server, villager, VILLAGER);
            say(context, server, villager, VILLAGER, quoted("That is <b>my</b> <wave><b>hoe</b></wave>!") + " {duration:200}");
            int boldWidth = states(context, villager).getFirst().painted().width();
            check(boldWidth == plainWidth + 5, "the bold bubble is 5 wider: " + plainWidth + " then " + boldWidth);
            screenshot(context, "barks-bold");
            stop(context, server, villager, VILLAGER);

            // Three quick lines stack up, the newest at the bottom with the tail.
            server.runCommand("bark say " + VILLAGER + " " + quoted("Morning!") + " {duration:1}");
            server.runCommand("bark say " + VILLAGER + " " + quoted("The harvest came in early this year.") + " {duration:1}");
            server.runCommand("bark say " + VILLAGER + " " + quoted("Come and see the pumpkins!") + " {duration:200}");
            context.waitFor(mc -> ClientBubbles.forEntity(villager).size() == 3 && typed(villager), 200);
            context.waitTicks(2);
            List<BubbleRenderState> stack = states(context, villager);
            check(stack.size() == 3, "the three lines are drawn: " + stack.size());
            screenshot(context, "barks-stack");
            stop(context, server, villager, VILLAGER);

            // A stone wall 3 high and 5 wide between, just in front of the villager, so its top shows: it hides the bubble,
            // which shows faint through it, or in full with see-through on, and not at all on a server that forbids
            // see-through. Each is measured over the bubble's box against the wall alone.
            BlockPos wallMiddle = context.computeOnClient(mc -> mc.player.blockPosition().offset(0, 1, 3));
            server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:stone");
            waitForBlock(context, singleplayer, wallMiddle, Blocks.STONE);
            context.waitTicks(2);
            try (NativeImage wall = screenshotImage(context, "barks-wall-only")) {
                say(context, server, villager, VILLAGER, quoted("Can you hear me?") + " {duration:200}");
                List<BubbleRenderState> hidden = states(context, villager);
                check(hidden.size() == 1 && hidden.getFirst().faint() == 1f,
                        "the bubble behind the wall is drawn, and faint through it in full: " + faints(hidden));
                int[] box = context.computeOnClient(mc -> boxArea(mc, states(villager).getFirst(), wall));
                double faint;
                double through;
                try (NativeImage shot = screenshotImage(context, "barks-wall-faint")) {
                    faint = meanDifference(shot, wall, box);
                }
                configure(context, c -> c.seeThroughWalls = true);
                context.waitTicks(2);
                try (NativeImage shot = screenshotImage(context, "barks-wall-see-through")) {
                    through = meanDifference(shot, wall, box);
                }
                check(faint >= 12, "behind the wall, the bubble's box shows faint: it differs from the wall alone by "
                        + format(faint) + " a channel, at least 12, over " + Arrays.toString(box));
                check(faint <= 0.7 * through, "faint is fainter than see-through: " + format(faint) + " from the wall alone, "
                        + format(through) + " with see-through on");

                // The server forbids see-through, the option off: the wall hides the bubble, as in 0.18.
                configure(context, c -> {});
                rules(context, server, false);
                context.waitTicks(2);
                try (NativeImage shot = screenshotImage(context, "barks-wall-forbidden")) {
                    int most = mostDifference(shot, wall, box);
                    check(most <= 3, "on a server that forbids see-through, nothing shows through the wall: the box's area "
                            + "differs from the wall alone by at most " + most + " a channel, at most 3");
                }
                List<BubbleRenderState> forbidden = states(context, villager);
                check(forbidden.size() == 1 && forbidden.getFirst().faint() == 0f, "no faint pass on a server that forbids "
                        + "see-through: " + faints(forbidden));
                rules(context, server, true);

                // The diamond's picture behind the wall shows with its bubble: faint through it, and in full with
                // see-through on. Each is measured over the picture's cell, where the diamond is blue and the wall grey.
                stop(context, server, villager, VILLAGER);
                say(context, server, villager, VILLAGER, quoted(PICTURE_LINE) + " {duration:200}");
                int[] cell = context.computeOnClient(mc -> pictureCell(mc, states(villager).getFirst(), 0, wall));
                double wallBlue = blueOverRed(wall, cell);
                check(context.computeOnClient(mc -> hidden(states(villager).getFirst(), 0)),
                        "the ray to the diamond's picture behind the wall is blocked");
                try (NativeImage shot = screenshotImage(context, "barks-picture-faint-wall")) {
                    double blue = blueOverRed(shot, cell);
                    check(blue - wallBlue >= 10, "behind the wall, the diamond's picture shows faint: over its cell, blue is "
                            + "above red by " + format(blue) + ", " + format(blue - wallBlue) + " more than on the wall alone, "
                            + "at least 10, over " + Arrays.toString(cell));
                }
                configure(context, c -> c.seeThroughWalls = true);
                context.waitTicks(2);
                try (NativeImage shot = screenshotImage(context, "barks-picture-see-through-wall")) {
                    double blue = blueOverRed(shot, cell);
                    check(blue >= 40, "with see-through on, behind the wall, the diamond's picture shows: over its cell, blue "
                            + "is above red by " + format(blue) + ", at least 40 (the wall alone: " + format(wallBlue)
                            + "), over " + Arrays.toString(cell));
                }
                configure(context, c -> {});
            }
            stop(context, server, villager, VILLAGER);
            server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:air");
            waitForBlock(context, singleplayer, wallMiddle, Blocks.AIR);

            // With see-through on and nothing in the way, the picture shows over its box. On Panel, whose grey box is opaque,
            // only the picture can make its cell blue; in 0.18 the box, drawn after the picture's model, covered it. Then,
            // for review by eye, block pictures on Default drawn through blocks, as their items' sprites, and as their
            // models, with the option off.
            configure(context, c -> {
                c.style = BubbleStyleKind.PANEL;
                c.seeThroughWalls = true;
            });
            say(context, server, villager, VILLAGER, quoted(PICTURE_LINE) + " {duration:200}");
            try (NativeImage shot = screenshotImage(context, "barks-picture-see-through-open")) {
                int[] cell = context.computeOnClient(mc -> pictureCell(mc, states(villager).getFirst(), 0, shot));
                double blue = blueOverRed(shot, cell);
                check(blue >= 40, "with see-through on, in the open, the diamond's picture shows over its box: over its "
                        + "cell, blue is above red by " + format(blue) + ", at least 40, over " + Arrays.toString(cell));
            }
            stop(context, server, villager, VILLAGER);
            configure(context, c -> c.seeThroughWalls = true);
            say(context, server, villager, VILLAGER, quoted(BLOCK_PICTURES) + " {duration:200}");
            screenshot(context, "barks-picture-blocks-see-through");
            configure(context, c -> {});
            context.waitTicks(2);
            screenshot(context, "barks-picture-blocks");
            stop(context, server, villager, VILLAGER);

            // The same wall in barriers, whose shape is a full block though they draw nothing: they hide no bubble, so it
            // isn't faint and its speaker isn't seen to be blocked. The client has the barrier straight ahead at eye height,
            // so the wall is there, not air.
            server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:barrier");
            waitForBlock(context, singleplayer, wallMiddle, Blocks.BARRIER);
            context.waitTicks(2);
            BlockState ahead = context.computeOnClient(mc -> Objects.requireNonNull(mc.level).getBlockState(
                    BlockPos.containing(Objects.requireNonNull(mc.player).position().add(0, 1, 2.5))));
            check(ahead.is(Blocks.BARRIER), "the client has the wall of barriers between the player and the villager: "
                    + ahead);
            say(context, server, villager, VILLAGER, quoted("Can you hear me?") + " {duration:200}");
            screenshot(context, "barks-wall-barrier");
            List<BubbleRenderState> barred = states(context, villager);
            check(barred.size() == 1 && barred.getFirst().faint() == 0f,
                    "behind a wall of barriers, which draw nothing, the bubble isn't faint: " + faints(barred));
            check(!context.computeOnClient(mc -> BubbleRenderer.blocked(new ClientSpeaker.OfEntity(villager))),
                    "the speaker behind barriers isn't seen to be blocked");
            stop(context, server, villager, VILLAGER);
            server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:air");
            waitForBlock(context, singleplayer, wallMiddle, Blocks.AIR);

            // A wall 3 high beside the villager, seen at 45 degrees: the bubble's left part reaches past the wall's face,
            // which hides it, while its anchor is in plain view. That part shows faint.
            BlockPos edgeMiddle = context.computeOnClient(mc -> new BlockPos(4, mc.player.getBlockY() + 1, 3));
            server.runCommand("execute at @p run tp " + VILLAGER + " 3.5 ~ 3.5 135 0");
            server.runCommand("execute at @p run fill 4 ~ -1 4 ~2 8 minecraft:stone");
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 -45 0");
            waitForBlock(context, singleplayer, edgeMiddle, Blocks.STONE);
            context.waitTicks(5);
            say(context, server, villager, VILLAGER, quoted(TEXT) + " {duration:200}");
            screenshot(context, "barks-wall-edge");
            List<BubbleRenderState> edge = states(context, villager);
            check(edge.size() == 1, "the bubble beside the wall is drawn: " + edge.size());
            check(context.computeOnClient(mc -> inPlainView(mc, states(villager).getFirst())),
                    "the bubble's anchor, beside the wall, is in plain view");
            check(edge.getFirst().faint() > 0f, "the part of the bubble past the wall's face shows faint: " + faints(edge));
            stop(context, server, villager, VILLAGER);
            // Block pictures at both ends of a line reaching past the wall's face: the first one past it, the last two in plain
            // view. Those two are drawn just as on a server that forbids see-through, which has no faint pass, but for the
            // faint pass's box over them: no sprite lies over their models.
            say(context, server, villager, VILLAGER, quoted(EDGE_PICTURES) + " {duration:200}");
            try (NativeImage faint = screenshotImage(context, "barks-picture-faint-edge")) {
                List<Boolean> hidden = context.computeOnClient(mc -> {
                    BubbleRenderState bubble = states(villager).getFirst();
                    return List.of(hidden(bubble, 0), hidden(bubble, 1), hidden(bubble, 2), hidden(bubble, 3));
                });
                check(hidden.getFirst() && !hidden.get(2) && !hidden.get(3), "the ray to the first picture, past the wall's "
                        + "face, is blocked, and those to the last two, in plain view, aren't: " + hidden);
                List<int[]> cells = context.computeOnClient(mc -> {
                    BubbleRenderState bubble = states(villager).getFirst();
                    return List.of(pictureCell(mc, bubble, 2, faint), pictureCell(mc, bubble, 3, faint));
                });
                rules(context, server, false);
                context.waitTicks(2);
                try (NativeImage off = screenshotImage(context, "barks-picture-faint-edge-off")) {
                    double[] left = cells.stream().mapToDouble(cell -> darkenedDifference(faint, off, FAINT_BOX, cell)).toArray();
                    double[] plain = cells.stream().mapToDouble(cell -> meanDifference(faint, off, cell)).toArray();
                    check(Arrays.stream(left).allMatch(d -> d <= 5), "barks-picture-faint-edge-clear: in plain view, the pictures "
                            + "of a bubble that shows faint "
                            + "have no sprite over them: over each cell, they differ from the same with no faint pass, darkened "
                            + "by the faint box's " + String.format(Locale.ROOT, "%.3f", FAINT_BOX) + ", by "
                            + Arrays.toString(left) + " a channel, at most 5 (" + Arrays.toString(plain) + " undarkened), over "
                            + cells.stream().map(Arrays::toString).toList());
                }
                rules(context, server, true);
            }
            stop(context, server, villager, VILLAGER);
            server.runCommand("execute at @p run fill 4 ~ -1 4 ~2 8 minecraft:air");
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run tp " + VILLAGER + " 0.5 ~ 4.5 180 0");
            waitForBlock(context, singleplayer, edgeMiddle, Blocks.AIR);
            context.waitTicks(5);

            // The player's own bubble: never drawn from inside its head (looking up, where it would be), drawn in third person.
            say(context, server, player, "@s", quoted("Me") + " {duration:200}", "execute as @p run ");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 -45");
            context.waitTicks(2);
            check(states(context, player).isEmpty(), "no state for the player's own bubble in first person");
            screenshot(context, "barks-self-first-person");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.waitTicks(2);
            check(states(context, player).size() == 1, "the player's own bubble is drawn in third person");
            screenshot(context, "barks-self-third-person");
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            stop(context, server, player, "@p");

            // 22 blocks off, in the last fifth of the 24-block speech range: the bubble fades out at the edge of its range.
            // With Distance Fade off, that fade alone.
            configure(context, c -> c.distanceFade = false);
            server.runCommand("execute at @p run tp " + VILLAGER + " 0.5 ~ ~22 180 0");
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(5);
            say(context, server, villager, VILLAGER, quoted("Over here!") + " {duration:200}");
            List<BubbleRenderState> far = states(context, villager);
            check(far.size() == 1 && far.getFirst().alpha() > 0.3f && far.getFirst().alpha() < 0.5f,
                    "the far bubble is faded to about 0.42: " + far.stream().map(BubbleRenderState::alpha).toList());
            screenshot(context, "barks-distance-fade");
            // With Distance Fade on, the default, it is fainter still: the edge's fade times the far fade, which has come
            // most of the way from 8 blocks to 35% there. The edge's fade falls linearly over the last 20% of the range, so
            // it tells the distance it is measured at.
            float atTheEdge = far.getFirst().alpha();
            configure(context, c -> {});
            context.waitTicks(2);
            double measured = 24 * (1 - 0.2 * atTheEdge);
            float expected = atTheEdge * Placement.farAlpha(measured, 24, ClientConfig.DEFAULT_FADE_START,
                    ClientConfig.DEFAULT_FAR_OPACITY);
            List<BubbleRenderState> fainter = states(context, villager);
            check(fainter.size() == 1 && Math.abs(fainter.getFirst().alpha() - expected) < 0.01f && expected < 0.2f,
                    "with Distance Fade on, the far bubble is fainter, at about " + expected + ", " + atTheEdge
                            + " times the far fade " + measured + " blocks off: "
                            + fainter.stream().map(BubbleRenderState::alpha).toList());
            screenshot(context, "barks-distance-fade-far");
            stop(context, server, villager, VILLAGER);

            // A whisper said 6 blocks off, then seen from 12: past its 8-block range it is not drawn, so the speech line above
            // it is the lowest bubble drawn, and has the tail.
            server.runCommand("execute at @p run tp " + VILLAGER + " 0.5 ~ ~6 180 0");
            context.waitTicks(5);
            server.runCommand("bark say " + VILLAGER + " " + quoted("Over here!") + " {duration:1}");
            server.runCommand("bark say " + VILLAGER + " " + quoted("Psst") + " {shape:\"whisper\",duration:200}");
            context.waitFor(mc -> ClientBubbles.forEntity(villager).size() == 2 && typed(villager), 200);
            server.runCommand("execute at @p run tp " + VILLAGER + " 0.5 ~ ~12 180 0");
            context.waitTicks(5);
            List<BubbleRenderState> lowest = states(context, villager);
            check(lowest.size() == 1 && lowest.getFirst().painted().tail(),
                    "the lowest bubble drawn has the tail: " + lowest.stream().map(s -> s.painted().tail()).toList());
            // A stop ends the whisper; the finished speech line lingers its 80 ticks.
            server.runCommand("bark stop " + VILLAGER);
            context.waitFor(mc -> ClientBubbles.forEntity(villager).isEmpty(), 120);

            // Synergy's lab: three villagers 1.5 blocks apart in a row across the view, 5 blocks off and facing the player,
            // each saying a line. Their bubbles overlap: the middle villager's, the nearest speaker's, stays in front at full
            // opacity, and the two others fade where they overlap it. (Facing south, the east villager is on the left.) The
            // bubbles are drawn at a size of 1, a name tag's, so the west and east ones, 3 blocks apart, overlap each other
            // too: at the default size their lines are narrower than that.
            configure(context, c -> c.bubbleSize = 1);
            server.runCommand("tag " + VILLAGER + " add barks_middle");
            server.runCommand("execute at @p run tp @e[tag=barks_middle] 0.5 ~ ~5 180 0");
            server.runCommand("execute at @p run summon villager -1.0 ~ ~5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_west\"]}");
            server.runCommand("execute at @p run summon villager 2.0 ~ ~5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"barks_east\"]}");
            int west = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.getX() < 0).getFirst().getId());
            int east = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.getX() > 1.5).getFirst().getId());
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(5);
            server.runCommand("bark say @e[tag=barks_west] "
                    + quoted("The archives are open to all, but they won't do your reading for you.") + " {duration:200}");
            server.runCommand("bark say @e[tag=barks_middle] "
                    + quoted("Positive energy, negative energy... every channeler leans one way or the other.") + " {duration:200}");
            server.runCommand("bark say @e[tag=barks_east] "
                    + quoted("The Insignia of Power will find you once you go up to your channeler test.") + " {duration:200}");
            context.waitFor(mc -> typed(west) && typed(villager) && typed(east), 200);
            context.waitTicks(8); // past the fade-in, and the 4-tick fade of the overlapped bubbles
            screenshot(context, "barks-neighbours");
            List<BubbleRenderState> neighbours = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            check(neighbours.size() == 3, "the three villagers' bubbles are drawn: " + describe(neighbours));
            check(state(neighbours, villager).occlusion() == 1f,
                    "the nearest speaker's bubble is at full opacity: " + describe(neighbours));
            check(state(neighbours, west).occlusion() < 0.5f && state(neighbours, east).occlusion() < 0.5f,
                    "the farther speakers' overlapped bubbles are faded: " + describe(neighbours));

            // Turned 20 degrees west, the east villager stands nearer the camera plane than the middle one, though farther
            // from the camera: its faded bubble is pushed back behind the middle one's, which stays in front.
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 20 0");
            context.waitTicks(3);
            screenshot(context, "barks-neighbours-turned");
            neighbours = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            check(state(neighbours, villager).occlusion() == 1f && state(neighbours, villager).push() == 1f,
                    "turned, the nearest speaker's bubble stays full and in place: " + describe(neighbours));
            check(state(neighbours, east).occlusion() < 0.5f && state(neighbours, east).push() > 1f,
                    "turned, the east bubble is faded and pushed back: " + describe(neighbours));

            // Once the middle bubble is gone, the west one is clear of nearer bubbles and comes back to full within 4 ticks.
            // The east one still overlaps it, at the same distance: the higher entity id gives way, so it stays faded.
            server.runCommand("bark stop @e[tag=barks_middle]");
            context.waitFor(mc -> ClientBubbles.forEntity(villager).isEmpty(), 60);
            context.waitTicks(6);
            neighbours = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            check(state(neighbours, west).occlusion() == 1f, "the west bubble is back to full opacity: " + describe(neighbours));
            check(state(neighbours, east).occlusion() < 0.5f, "the east bubble still gives way: " + describe(neighbours));
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 0");

            // Facing them again, at a size of 1 the west and east bubbles, 3 blocks apart, still overlap, and the east one
            // gives way. At the default size, 0.75, their lines are narrower than that, so both are clear and come back to
            // full opacity: the overlap test's rectangles are measured at the size they are drawn at.
            context.waitTicks(6);
            neighbours = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            check(state(neighbours, west).occlusion() == 1f && state(neighbours, east).occlusion() < 0.5f,
                    "at a size of 1, facing them, the east bubble still gives way to the west one: " + describe(neighbours));
            configure(context, c -> c.bubbleSize = ClientConfig.DEFAULT_BUBBLE_SIZE);
            context.waitTicks(6);
            screenshot(context, "barks-neighbours-default-size");
            neighbours = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            check(neighbours.size() == 2 && state(neighbours, west).occlusion() == 1f && state(neighbours, east).occlusion() == 1f,
                    "at the default size, " + ClientConfig.DEFAULT_BUBBLE_SIZE + ", the west and east bubbles are clear of each "
                            + "other, both at full opacity: " + describe(neighbours));
            configure(context, c -> c.bubbleSize = 1);
            server.runCommand("bark stop @e[type=villager]");
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);

            // A neighbour just over a block in front of the camera, floating with its anchor level with the eyes, says a line
            // as the middle villager does. Its bubble is faded by the camera's nearness, to under 45% of its opacity, and it
            // covers the middle villager's on screen, but it fades nothing behind it: the middle villager's bubble stays full,
            // and in place.
            server.runCommand("execute at @p run summon villager 0.5 ~-0.45 ~1.2 "
                    + "{NoAI:1b,NoGravity:1b,Rotation:[180f,0f],Tags:[\"barks_near\"]}");
            int near = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> v.getZ() < 3).getFirst().getId());
            context.waitTicks(5);
            server.runCommand("bark say @e[tag=barks_middle] " + quoted("Positive energy, negative energy...") + " {duration:200}");
            server.runCommand("bark say @e[tag=barks_near] " + quoted(TEXT) + " {duration:200}");
            context.waitFor(mc -> typed(villager) && typed(near), 200);
            context.waitTicks(8); // past the fade-in, and the 4-tick fade an overlap would bring
            screenshot(context, "barks-near-neighbour");
            List<BubbleRenderState> close = context.computeOnClient(mc -> BubbleRenderer.lastFrame());
            BubbleRenderState faded = state(close, near);
            check(faded.alpha() >= 0.05f && faded.alpha() < Placement.NEAR_OCCLUDES_DOWN, "the near neighbour's bubble is "
                    + "drawn, faded by the camera's nearness to under " + Placement.NEAR_OCCLUDES_DOWN + ": " + describe(close));
            boolean overlap = context.computeOnClient(mc -> {
                int width = mc.getWindow().getWidth();
                int height = mc.getWindow().getHeight();
                int[] a = screenBox(mc, faded, width, height);
                int[] b = screenBox(mc, state(close, villager), width, height);
                return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
            });
            check(overlap, "it covers the middle villager's bubble on screen");
            check(state(close, villager).occlusion() == 1f && state(close, villager).push() == 1f,
                    "the middle villager's bubble behind it stays full and in place: " + describe(close));
            server.runCommand("bark stop @e[type=villager]");
            server.runOnServer(s -> Objects.requireNonNull(s.overworld().getEntity(near)).discard());
            context.waitFor(mc -> ClientBubbles.all().isEmpty(), 60);
        } finally {
            context.runOnClient(mc -> {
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
     * Where a bubble's box is in a picture of the last frame, two font pixels in from each side: as {x0, y0, x1, y1}, in
     * the picture's pixels from its top-left, the ends included. Called on the client thread.
     */
    private static int[] boxArea(Minecraft mc, BubbleRenderState state, NativeImage picture) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        Vector2i a = pixel(mc, state, 2, 2, width, height);
        Vector2i b = pixel(mc, state, state.painted().width() - 2, state.painted().height() - 2, width, height);
        return new int[] {Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y)};
    }

    /**
     * Where one of a bubble's item pictures is in a picture of the last frame, a font pixel in from each side of its cell, as
     * {@link #boxArea} gives the box's. Its cell is its size square, 8 font pixels or a large one's 16, centred in its
     * advance, at its glyph's place at rest. Called on the client thread.
     *
     * @param nth which of its pictures, from 0, in reading order
     */
    private static int[] pictureCell(Minecraft mc, BubbleRenderState state, int nth, NativeImage picture) {
        int i = pictureIndex(state, nth);
        int advance = state.text().layout().advance(i);
        int size = ItemPictures.sizeOf(advance);
        float x = state.glyphX()[i] + (advance - size) / 2f;
        float y = state.glyphY()[i];
        Vector2i a = pixel(mc, state, x + 1, y + 1, picture.getWidth(), picture.getHeight());
        Vector2i b = pixel(mc, state, x + size - 1, y + size - 1, picture.getWidth(), picture.getHeight());
        return new int[] {Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y)};
    }

    /**
     * Where a bubble's box is on screen in the last frame, as {x0, y0, x1, y1}, in pixels from the top-left, which may lie
     * past the screen's edges. Called on the client thread.
     */
    private static int[] screenBox(Minecraft mc, BubbleRenderState state, int width, int height) {
        Vector2i a = pixel(mc, state, 0, 0, width, height);
        Vector2i b = pixel(mc, state, state.painted().width(), state.painted().height(), width, height);
        return new int[] {Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y)};
    }

    /** Whether a block hid the middle of one of a bubble's pictures, the {@code nth} from 0, when its speaker was last cast. */
    private static boolean hidden(BubbleRenderState state, int nth) {
        return state.hidden()[pictureIndex(state, nth)];
    }

    /** The index in its line of one of a bubble's pictures, the {@code nth} from 0 in reading order. */
    private static int pictureIndex(BubbleRenderState state, int nth) {
        int seen = 0;
        for (int i = 0; i < state.pictures().length; i++) {
            if (state.pictures()[i] != null && seen++ == nth) {
                return i;
            }
        }
        throw new AssertionError("the bubble holds " + seen + " pictures, not " + (nth + 1));
    }

    /**
     * How much a picture differs over an area from another darkened by a black at an opacity laid over it, on average, of
     * 255, over its pixels' red, green and blue.
     */
    private static double darkenedDifference(NativeImage a, NativeImage b, float black, int[] area) {
        double total = 0;
        long count = 0;
        for (int y = area[1]; y <= area[3]; y++) {
            for (int x = area[0]; x <= area[2]; x++) {
                Vector2i at = new Vector2i(x, y);
                int one = rgb(a, at);
                int other = rgb(b, at);
                for (int shift = 0; shift <= 16; shift += 8) {
                    total += Math.abs((one >> shift & 0xFF) - (other >> shift & 0xFF) * (1 - black));
                    count++;
                }
            }
        }
        check(count > 0, "the area " + Arrays.toString(area) + " holds pixels");
        return total / count;
    }

    /** How far blue is above red over an area of a picture, on average, of 255: negative where red is above blue. */
    private static double blueOverRed(NativeImage picture, int[] area) {
        long total = 0;
        long count = 0;
        for (int y = area[1]; y <= area[3]; y++) {
            for (int x = area[0]; x <= area[2]; x++) {
                int rgb = rgb(picture, new Vector2i(x, y));
                total += (rgb & 0xFF) - (rgb >> 16 & 0xFF);
                count++;
            }
        }
        check(count > 0, "the area " + Arrays.toString(area) + " holds pixels");
        return (double) total / count;
    }

    /** How much two pictures differ over an area, on average, of 255, over its pixels' red, green and blue. */
    private static double meanDifference(NativeImage a, NativeImage b, int[] area) {
        long total = 0;
        long count = 0;
        for (int y = area[1]; y <= area[3]; y++) {
            for (int x = area[0]; x <= area[2]; x++) {
                Vector2i at = new Vector2i(x, y);
                int one = rgb(a, at);
                int other = rgb(b, at);
                for (int shift = 0; shift <= 16; shift += 8) {
                    total += Math.abs((one >> shift & 0xFF) - (other >> shift & 0xFF));
                    count++;
                }
            }
        }
        check(count > 0, "the area " + Arrays.toString(area) + " holds pixels");
        return (double) total / count;
    }

    /** The most two pictures differ over an area, of 255, in any pixel's red, green or blue. */
    private static int mostDifference(NativeImage a, NativeImage b, int[] area) {
        int most = 0;
        for (int y = area[1]; y <= area[3]; y++) {
            for (int x = area[0]; x <= area[2]; x++) {
                Vector2i at = new Vector2i(x, y);
                int one = rgb(a, at);
                int other = rgb(b, at);
                for (int shift = 0; shift <= 16; shift += 8) {
                    most = Math.max(most, Math.abs((one >> shift & 0xFF) - (other >> shift & 0xFF)));
                }
            }
        }
        return most;
    }

    /** Whether no block stands between the camera and a bubble's anchor, as the game casts a ray. Called on the client thread. */
    private static boolean inPlainView(Minecraft mc, BubbleRenderState state) {
        Vec3 camera = mc.gameRenderer.mainCamera().position();
        return Objects.requireNonNull(mc.level).clip(new ClipContext(camera, camera.add(state.anchor()), ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }

    /** Each bubble's faint, for a check's message. */
    private static String faints(List<BubbleRenderState> frame) {
        return frame.stream().map(BubbleRenderState::faint).toList().toString();
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /** The render state of the speaker's only bubble in a frame. */
    private static BubbleRenderState state(List<BubbleRenderState> frame, int speaker) {
        List<BubbleRenderState> states = frame.stream().filter(s -> s.speaker().equals(new ClientSpeaker.OfEntity(speaker))).toList();
        check(states.size() == 1, "one bubble for " + speaker + ": " + describe(frame));
        return states.getFirst();
    }

    /** Each bubble of a frame: its speaker, occlusion factor, push and opacity. */
    private static String describe(List<BubbleRenderState> frame) {
        return frame.stream()
                .map(s -> s.speaker() + ": occlusion " + s.occlusion() + ", push " + s.push() + ", alpha " + s.alpha())
                .toList().toString();
    }
}
