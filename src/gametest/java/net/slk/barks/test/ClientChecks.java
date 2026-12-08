package net.slk.barks.test;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.network.ServerRulesPayload;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.joml.Vector2i;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What the client checks share: saying and stopping lines, the HUD and the config, the frame's states, aiming at a reply,
 * screenshots, and reading their pixels.
 */
@SuppressWarnings("UnstableApiUsage")
final class ClientChecks {
    /** The world size of a font pixel at a bubble size of 1, as the renderer draws it. */
    private static final double PIXEL = 0.025;

    private ClientChecks() {}

    /** Says a line and waits until it is fully typed and its fade-in is over. */
    static void say(ClientGameTestContext context, TestServerContext server, int speaker, String target, String rest) {
        say(context, server, speaker, target, rest, "");
    }

    /** Says a line as the other {@code say} does, with a prefix before the command, such as {@code execute as @p run }. */
    static void say(ClientGameTestContext context, TestServerContext server, int speaker, String target, String rest,
                    String prefix) {
        server.runCommand(prefix + "bark say " + target + " " + rest);
        context.waitFor(mc -> typed(speaker), 200);
        context.waitTicks(4);
    }

    /** Stops a speaker and waits until its bubbles have faded out. */
    static void stop(ClientGameTestContext context, TestServerContext server, int speaker, String target) {
        server.runCommand("bark stop " + target);
        context.waitFor(mc -> ClientBubbles.forEntity(speaker).isEmpty(), 60);
    }

    /** Whether the entity's newest bubble has typed all its glyphs. Called on the client thread. */
    static boolean typed(int speaker) {
        return typed(new ClientSpeaker.OfEntity(speaker));
    }

    /** Whether the speaker's newest bubble has typed all its glyphs. Called on the client thread. */
    static boolean typed(ClientSpeaker speaker) {
        List<SpeakerBubbles.Entry<ClientBubble>> entries = ClientBubbles.forSpeaker(speaker);
        if (entries.isEmpty()) {
            return false;
        }
        ClientBubble newest = entries.getLast().bubble();
        return newest.revealedSoFar().get() >= newest.line().glyphs().size();
    }

    /** Shows or hides the HUD, as F1 does. */
    static void hud(ClientGameTestContext context, boolean shown) {
        context.runOnClient(mc -> {
            if (mc.gui.hud.isHidden() == shown) {
                mc.gui.hud.toggle();
            }
        });
    }

    /**
     * Waits until the client has a block the server set, and has drawn it. The server sends its block changes with its next
     * tick, so the chunks' render alone may be waited on, and found done, before the changes reach the client.
     *
     * @param pos   where a command set the block
     * @param block what it set there
     */
    static void waitForBlock(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos pos, Block block) {
        context.waitFor(mc -> Objects.requireNonNull(mc.level).getBlockState(pos).is(block), 100);
        singleplayer.getConnection().waitForChunksRender();
    }

    /** Replaces the client config with the defaults, changed. */
    static void configure(ClientGameTestContext context, Consumer<ClientConfig> change) {
        context.runOnClient(mc -> {
            ClientConfig config = new ClientConfig();
            change.accept(config);
            BarksConfig.setClient(config);
        });
    }

    /** The entity's render states in the last frame. */
    static List<BubbleRenderState> states(ClientGameTestContext context, int speaker) {
        return states(context, new ClientSpeaker.OfEntity(speaker));
    }

    /** The speaker's render states in the last frame. */
    static List<BubbleRenderState> states(ClientGameTestContext context, ClientSpeaker speaker) {
        return context.computeOnClient(mc -> states(speaker));
    }

    /** The entity's render states in the last frame. Called on the client thread. */
    static List<BubbleRenderState> states(int speaker) {
        return states(new ClientSpeaker.OfEntity(speaker));
    }

    /** The speaker's render states in the last frame. Called on the client thread. */
    static List<BubbleRenderState> states(ClientSpeaker speaker) {
        return BubbleRenderer.lastFrame().stream().filter(s -> s.speaker().equals(speaker)).toList();
    }

    /** The entity's replies in the last frame, in order. Called on the client thread. */
    static List<BubbleRenderState> replies(int speaker) {
        return replies(new ClientSpeaker.OfEntity(speaker));
    }

    /** The speaker's replies in the last frame, in order. Called on the client thread. */
    static List<BubbleRenderState> replies(ClientSpeaker speaker) {
        return states(speaker).stream().filter(s -> s.reply() >= 0).sorted(Comparator.comparingInt(BubbleRenderState::reply)).toList();
    }

    /**
     * Has the server send its rule on see-through bubbles, as it does when a player joins, as though its
     * {@code allowSeeThrough} were {@code allow}, and waits until the client has it.
     */
    static void rules(ClientGameTestContext context, TestServerContext server, boolean allow) {
        server.runOnServer(s -> ServerPlayNetworking.send(s.getPlayerList().getPlayers().getFirst(), new ServerRulesPayload(allow)));
        context.waitFor(mc -> ClientRules.allowSeeThrough() == allow, 20);
    }

    /**
     * Turns the player to look at the middle of a reply's box, as the last frame drew it: a few times, as the box faces the
     * camera and so moves a little as it turns.
     */
    static void aimAt(ClientGameTestContext context, int speaker, int index) {
        aimAt(context, speaker, index, 0.5);
    }

    /**
     * Turns the player to look at a reply's box, as the other {@code aimAt} does, at a point this share of the way up from
     * its bottom edge: 0.5 for its middle.
     */
    static void aimAt(ClientGameTestContext context, int speaker, int index, double up) {
        aimAt(context, new ClientSpeaker.OfEntity(speaker), index, up);
    }

    /** Turns the player to look at a point of any speaker's reply, as the other {@code aimAt} does. */
    static void aimAt(ClientGameTestContext context, ClientSpeaker speaker, int index, double up) {
        for (int i = 0; i < 5; i++) {
            context.runOnClient(mc -> {
                BubbleRenderState reply = replies(speaker).stream().filter(r -> r.reply() == index).findFirst().orElseThrow();
                Vec3 target = world(mc.gameRenderer.mainCamera(), reply, reply.painted().bottom() * reply.scale() * up);
                LocalPlayer player = Objects.requireNonNull(mc.player);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
                player.yRotO = player.getYRot();
                player.xRotO = player.getXRot();
            });
            context.waitTicks(2);
        }
    }

    /**
     * The world size of a font pixel at the player's bubble size, as the renderer draws a bubble over a speaker. Called on
     * the client thread.
     */
    static double fontPixel() {
        return PIXEL * BarksConfig.client().bubbleSize;
    }

    /**
     * Where a point of a reply above its anchor is in the level: its lift and {@code above} more font pixels up the view, at
     * the player's bubble size. Called on the client thread.
     */
    static Vec3 world(Camera camera, BubbleRenderState reply, double above) {
        Vector3fc up = camera.upVector();
        double rise = (reply.lift() + above) * fontPixel();
        return camera.position().add(reply.anchor()).add(up.x() * rise, up.y() * rise, up.z() * rise);
    }

    static void screenshot(ClientGameTestContext context, String name) {
        context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
    }

    /**
     * Takes a screenshot, as {@link #screenshot} does, and reads the saved picture back, so a check can read its pixels.
     * The caller closes it.
     */
    static NativeImage screenshotImage(ClientGameTestContext context, String name) {
        Path saved = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
        try (InputStream in = Files.newInputStream(saved)) {
            return NativeImage.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException("the screenshot " + saved + " can't be read back", e);
        }
    }

    /**
     * Where a point of a bubble lands in a picture of the last frame, as the pixel it falls in, counted from the picture's
     * top-left: the point {@code x} font pixels right of the bubble's box's left edge and {@code y} below its top edge,
     * placed as {@link BubbleRenderer#submit} places the box, at the player's bubble size, and seen through the camera of
     * that frame. Called on the client thread.
     *
     * @param width  the picture's width, the window's
     * @param height the picture's height, the window's
     */
    static Vector2i pixel(Minecraft mc, BubbleRenderState state, float x, float y, int width, int height) {
        BubbleTransform transform = state.transform();
        float scale = state.scale();
        // The box's top-left in the bubble's pose, as BubbleRenderer.boxLeft and boxTop give it: the tail tip at the anchor,
        // raised by the lift, then shifted by the transform.
        float left = transform.dx / transform.scaleX - (state.painted().tipX() + 0.5f);
        float top = (transform.dy - state.lift() / scale) / transform.scaleY - state.painted().bottom();
        float size = (float) fontPixel() * state.push() * scale;
        // The pose faces the camera, with y pointing down: font pixels to blocks, then turned with the camera.
        Vector3f point = new Vector3f((left + x) * size * transform.scaleX, -(top + y) * size * transform.scaleY, 0f);
        state.cameraRotation().transform(point);
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 world = camera.position().add(state.anchor().scale(state.push())).add(point.x(), point.y(), point.z());
        Vec3 screen = mc.gameRenderer.projectPointToScreen(world); // from -1 to 1, left to right and bottom to top
        return new Vector2i((int) Math.floor((screen.x + 1) / 2 * width), (int) Math.floor((1 - screen.y) / 2 * height));
    }

    /** A pixel's colour, as 0xRRGGBB. */
    static int rgb(NativeImage image, Vector2i at) {
        check(at.x >= 0 && at.y >= 0 && at.x < image.getWidth() && at.y < image.getHeight(), "the pixel " + at.x + ", " + at.y
                + " is in the picture, " + image.getWidth() + " by " + image.getHeight());
        return image.getPixel(at.x, at.y) & 0xFFFFFF;
    }

    /**
     * A colour laid over another at an opacity, as the game blends a translucent one: each colour as 0xRRGGBB, anything
     * above that left out, and the result too.
     */
    static int over(int rgb, float alpha, int under) {
        return blend(rgb >> 16, under >> 16, alpha) << 16 | blend(rgb >> 8, under >> 8, alpha) << 8 | blend(rgb, under, alpha);
    }

    private static int blend(int top, int under, float alpha) {
        return Math.round((under & 0xFF) + ((top & 0xFF) - (under & 0xFF)) * alpha);
    }

    /** Whether two colours, as 0xRRGGBB, differ by at most {@code tolerance} in each of red, green and blue, of 255. */
    static boolean near(int rgb, int expected, int tolerance) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((rgb >> shift & 0xFF) - (expected >> shift & 0xFF)) > tolerance) {
                return false;
            }
        }
        return true;
    }

    /** A colour as {@code #RRGGBB}, for a check's message. */
    static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    /** A constant's name for a screenshot or a command: lower case, with hyphens. */
    static String name(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** A line as a quoted command argument. */
    static String quoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** Collects every log event that carries an exception. */
    static final class ThrownCollector extends AbstractAppender {
        private final List<String> seen = new CopyOnWriteArrayList<>();

        /**
         * Makes a collector, not yet started.
         *
         * @param name the appender's name: the check's
         */
        ThrownCollector(String name) {
            super(name, null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getThrown() != null) {
                seen.add(event.getLoggerName() + ": " + event.getMessage().getFormattedMessage() + " (" + event.getThrown() + ")");
            }
        }

        /** The exceptions logged since the collector was added, each as its logger, message and exception. */
        List<String> seen() {
            return seen;
        }
    }
}
