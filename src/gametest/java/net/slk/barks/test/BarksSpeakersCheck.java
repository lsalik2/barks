package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.typed;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.Barks;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientSpeaker;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.SpeakerPlace;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * 0.9.0's speakers that aren't entities, for review by eye: screenshots (in build/run/clientGameTest/screenshots) of a
 * block's bubble, above a block of chiseled stone bricks 4 blocks away, of a point's, 3 blocks away and 1 up with nothing
 * there, and of two screen spots' bubbles on the HUD. It checks that the block's bubble stands above the middle of its top
 * face, and that a change of level drops the bubbles of points and blocks but keeps an entity's and a screen spot's, and
 * that a screen spot's bubble is never drawn in the world. On the HUD, a screen spot's bubble centres on its spot with no
 * tail, its stack grows upward, and none is drawn while the HUD is hidden. A screen spot's voice has no position, and a
 * point's plays at the point. A last screenshot, barks-speaker-chat-older, is the chat line a player on a Barks too old
 * for non-entity speakers gets from a point: just the words, with no name. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksSpeakersCheck implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksSpeakersCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);
            BlockPos feet = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().blockPosition());

            block(context, server, feet);
            point(context, server, feet);
            levelChange(context, server, feet);
            screen(context, server);
            voice(context, server, feet);
            chatOlder(context);
        } finally {
            context.runOnClient(mc -> {
                BarksConfig.setClient(original);
                ClientBubbles.clear();
            });
            hud(context, true);
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /** A block 4 blocks ahead says a line: its bubble stands above the middle of the block's top face. */
    private static void block(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        BlockPos pos = feet.offset(0, 0, 4);
        server.runCommand("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " minecraft:chiseled_stone_bricks");
        context.waitTicks(5);
        ClientSpeaker speaker = new ClientSpeaker.AtBlock(pos);
        say(context, server, s -> BarkSpeaker.atBlock(s.overworld(), pos), speaker, Bark.of(Component.literal("I am awake.")));
        List<BubbleRenderState> states = states(context, speaker);
        check(states.size() == 1, "the block's one bubble is drawn: " + states.size());
        Vec3 camera = context.computeOnClient(mc -> mc.gameRenderer.mainCamera().position());
        Vec3 anchor = states.getFirst().anchor().add(camera);
        double top = pos.getY() + 1;
        check(Math.abs(anchor.x - (pos.getX() + 0.5)) < 1e-3 && Math.abs(anchor.z - (pos.getZ() + 0.5)) < 1e-3
                        && anchor.y > top && anchor.y <= top + 0.25,
                "the bubble stands just above the middle of the block's top face, at y " + top + ": " + anchor);
        screenshot(context, "barks-speaker-block");
        stop(context, server, s -> BarkSpeaker.atBlock(s.overworld(), pos), speaker);
        server.runCommand("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " minecraft:air");
        context.waitTicks(5);
    }

    /** A point 3 blocks ahead and 1 up, with nothing there, says a line. */
    private static void point(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        Vec3 at = new Vec3(feet.getX() + 0.5, feet.getY() + 1, feet.getZ() + 3.5);
        ClientSpeaker speaker = new ClientSpeaker.AtPoint(at);
        say(context, server, s -> BarkSpeaker.at(s.overworld(), at), speaker, Bark.of(Component.literal("Psst… over here.")));
        List<BubbleRenderState> states = states(context, speaker);
        check(states.size() == 1, "the point's one bubble is drawn: " + states.size());
        Vec3 camera = context.computeOnClient(mc -> mc.gameRenderer.mainCamera().position());
        Vec3 anchor = states.getFirst().anchor().add(camera);
        check(anchor.distanceTo(at) < 1e-3, "the bubble stands on the point " + at + ": " + anchor);
        screenshot(context, "barks-speaker-point");
        stop(context, server, s -> BarkSpeaker.at(s.overworld(), at), speaker);
    }

    /**
     * aDimensionChangeDropsWorldSpeakersButNotScreenOnes: with a point's bubble showing (its line still playing on the
     * server), and a block's, an entity's and a screen spot's added on the client, the level-change hook runs as the event
     * would. The point and the block are gone, and the point doesn't come back while its line plays on; the entity and the
     * screen spot stay. The screen spot's bubble is never drawn in the world.
     */
    private static void levelChange(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        Vec3 at = new Vec3(feet.getX() - 1.5, feet.getY() + 1.5, feet.getZ() + 4.5);
        ClientSpeaker point = new ClientSpeaker.AtPoint(at);
        say(context, server, s -> BarkSpeaker.at(s.overworld(), at), point,
                Bark.of(Component.literal("Still talking.")).duration(400));
        BlockPos pos = feet.offset(2, 0, 4);
        ClientSpeaker block = new ClientSpeaker.AtBlock(pos);
        ClientSpeaker screen = new ClientSpeaker.OnScreen(0.5f, 0.25f);
        int entityId = 987_654;
        ClientSpeaker entity = new ClientSpeaker.OfEntity(entityId);
        context.runOnClient(mc -> {
            ClientBubbles.show(payload(-1, 1, "A block", Optional.of(new SpeakerPlace.Block(pos))));
            ClientBubbles.show(payload(-1, 2, "In your head", Optional.of(new SpeakerPlace.Screen(0.5f, 0.25f))));
            ClientBubbles.show(payload(entityId, 3, "An entity", Optional.empty()));
        });
        context.waitTicks(10);
        boolean before = context.computeOnClient(mc -> ClientBubbles.all().keySet().containsAll(List.of(point, block, screen, entity)));
        check(before, "the four speakers show before the change: " + context.computeOnClient(mc -> List.copyOf(ClientBubbles.all().keySet())));
        check(states(context, screen).isEmpty(), "a screen spot's bubble is not drawn in the world");

        context.runOnClient(mc -> ClientBubbles.levelChanged());
        List<ClientSpeaker> after = context.computeOnClient(mc -> List.copyOf(ClientBubbles.all().keySet()));
        check(!after.contains(point) && !after.contains(block), "the point's and the block's bubbles are dropped: " + after);
        check(after.contains(screen) && after.contains(entity), "the screen spot's and the entity's bubbles stay: " + after);
        context.waitTicks(20);
        boolean back = context.computeOnClient(mc -> !ClientBubbles.forSpeaker(point).isEmpty() || !states(point).isEmpty());
        boolean playing = server.computeOnServer(s -> Barks.isSpeaking(BarkSpeaker.at(s.overworld(), at)));
        check(playing && !back, "the point's line plays on, but isn't shown again: playing " + playing + ", shown " + back);
        stop(context, server, s -> BarkSpeaker.at(s.overworld(), at), point);
    }

    /**
     * barks-speaker-screen: two lines on the player's screen, a quarter across and 30% down, and three quarters across and
     * 60% down. Each is drawn once on the HUD, with no tail, its box centred on its spot, and never in the world. A second
     * line at the first spot stacks above the first line, the stack's gap apart and centred on the same x. With the HUD
     * hidden, as on F1, the HUD draws no screen bubble at all while the world is still drawn and the lines still play.
     */
    private static void screen(ClientGameTestContext context, TestServerContext server) {
        // The level change check left a screen spot's bubble shown on the client alone, for 400 ticks: it would show too.
        context.runOnClient(mc -> ClientBubbles.clear());
        hud(context, true);
        // The first line holds only 40 ticks, so the first spot's next line, queued behind it, starts while it lingers.
        List<Spot> spots = List.of(new Spot(0.25f, 0.3f, "Do you hear it?"), new Spot(0.75f, 0.6f, "It's getting closer."));
        List<Integer> holds = List.of(40, 400);
        for (int i = 0; i < spots.size(); i++) {
            Spot spot = spots.get(i);
            say(context, server, spot::speaker, spot.key(), Bark.of(Component.literal(spot.text())).duration(holds.get(i)));
        }
        int[] gui = context.computeOnClient(mc -> new int[] {mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        for (Spot spot : spots) {
            List<ScreenBubbles.Drawn> drawn = drawn(context, spot);
            check(drawn.size() == 1, "\"" + spot.text() + "\" is drawn once on the HUD: " + drawn.size());
            ScreenBubbles.Drawn box = drawn.getFirst();
            check(!box.state().painted().tail(), "\"" + spot.text() + "\" has no tail");
            double dx = box.x() + box.width() / 2.0 - spot.x() * gui[0];
            double dy = box.y() + box.height() / 2.0 - spot.y() * gui[1];
            check(Math.abs(dx) <= 2 && Math.abs(dy) <= 2, "\"" + spot.text() + "\"'s box centres on its spot, ("
                    + spot.x() * gui[0] + ", " + spot.y() * gui[1] + ") on a " + gui[0] + " by " + gui[1] + " HUD: " + box);
            check(states(context, spot.key()).isEmpty(), "\"" + spot.text() + "\" is not drawn in the world");
        }
        screenshot(context, "barks-speaker-screen");

        // Queued behind the first spot's line, so it shows once that line's hold is over, while its bubble lingers.
        Spot first = spots.getFirst();
        server.runOnServer(s -> Barks.say(first.speaker(s), Bark.of(Component.literal("Behind you.")).duration(400)));
        context.waitFor(mc -> ClientBubbles.forSpeaker(first.key()).size() == 2 && typed(first.key()), 200);
        context.waitTicks(4);
        List<ScreenBubbles.Drawn> stack = drawn(context, first);
        check(stack.size() == 2, "the first spot's two lines are both drawn: " + stack);
        ScreenBubbles.Drawn newest = stack.getFirst();
        ScreenBubbles.Drawn older = stack.getLast();
        check(older.y() + older.height() + 2 <= newest.y()
                        && Math.abs(older.x() + older.width() / 2.0 - (newest.x() + newest.width() / 2.0)) <= 1,
                "the older line stands above the newest, at least 2 pixels apart and centred on the same x: " + stack);

        hud(context, false);
        context.waitTicks(2);
        long hudFrames = context.computeOnClient(mc -> ScreenBubbles.framesSoFar());
        long worldFrames = context.computeOnClient(mc -> BubbleRenderer.renderFrames());
        context.waitTicks(10);
        long hudAfter = context.computeOnClient(mc -> ScreenBubbles.framesSoFar());
        long worldAfter = context.computeOnClient(mc -> BubbleRenderer.renderFrames());
        boolean playing = context.computeOnClient(mc -> spots.stream().noneMatch(spot -> ClientBubbles.forSpeaker(spot.key()).isEmpty()));
        check(playing && worldAfter > worldFrames && hudAfter == hudFrames,
                "with the HUD hidden no screen bubble is drawn: the lines play " + playing + ", world frames " + worldFrames
                        + " to " + worldAfter + ", HUD frames " + hudFrames + " to " + hudAfter);
        for (Spot spot : spots) {
            stop(context, server, spot::speaker, spot.key());
        }
    }

    /** The chat line from a point for a player on an older Barks: a nameless speaker's line is just its words. */
    private static void chatOlder(ClientGameTestContext context) {
        hud(context, true);
        Component line = ChatFallback.line(Component.empty(), Component.literal("Psst… over here."), ReaderValues.EMPTY);
        context.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(false);
            mc.gui.hud.getChat().addServerSystemMessage(line);
        });
        check(line.getString().equals("Psst… over here."), "the line reads just its words: " + line.getString());
        context.waitTicks(5);
        screenshot(context, "barks-speaker-chat-older");
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        hud(context, false);
    }

    /**
     * A screen line's voice plays with no position, in the Voice category, relative to the listener and not faded by
     * distance; a point line's voice plays at the point. Both are heard through the sound manager, whose listeners hear
     * every sound the engine starts; where the engine didn't start (no audio device), nothing can be heard, and that is
     * logged instead.
     */
    private static void voice(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        List<SoundInstance> heard = new CopyOnWriteArrayList<>();
        // Told of every sound played, but a sound is heard only where the engine runs.
        SoundEventListener listener = (sound, events, range, engineLoaded) -> {
            if (engineLoaded) {
                heard.add(sound);
            }
        };
        context.runOnClient(mc -> mc.getSoundManager().addListener(listener));
        try {
            context.runOnClient(mc -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK)));
            if (heard.isEmpty()) {
                LogManager.getLogger("BarksSpeakersCheck").warn("The sound engine isn't running, so the voices go unchecked");
                return;
            }
            Identifier blip = BarkVoices.BLIP.sound().location();

            Spot spot = new Spot(0.5f, 0.75f, "Closer.");
            heard.clear();
            say(context, server, spot::speaker, spot.key(), Bark.of(Component.literal(spot.text())).voice(BarkVoices.BLIP));
            List<SoundInstance> blips = heard.stream().filter(sound -> sound.getIdentifier().equals(blip)).toList();
            check(!blips.isEmpty() && blips.stream().allMatch(sound -> sound.getSource() == SoundSource.VOICE
                            && sound.isRelative() && sound.getAttenuation() == SoundInstance.Attenuation.NONE
                            && sound.getX() == 0 && sound.getY() == 0 && sound.getZ() == 0),
                    "a screen line's voice plays with no position, as a voice: " + describe(blips));
            stop(context, server, spot::speaker, spot.key());

            Vec3 at = new Vec3(feet.getX() + 0.5, feet.getY() + 1, feet.getZ() + 3.5);
            ClientSpeaker point = new ClientSpeaker.AtPoint(at);
            heard.clear();
            say(context, server, s -> BarkSpeaker.at(s.overworld(), at), point,
                    Bark.of(Component.literal("Over here.")).voice(BarkVoices.BLIP));
            blips = heard.stream().filter(sound -> sound.getIdentifier().equals(blip)).toList();
            check(!blips.isEmpty() && blips.stream().allMatch(sound -> sound.getSource() == SoundSource.VOICE
                            && !sound.isRelative() && sound.getAttenuation() == SoundInstance.Attenuation.LINEAR
                            && new Vec3(sound.getX(), sound.getY(), sound.getZ()).distanceTo(at) < 1e-6),
                    "a point line's voice plays at the point " + at + ": " + describe(blips));
            stop(context, server, s -> BarkSpeaker.at(s.overworld(), at), point);
        } finally {
            context.runOnClient(mc -> mc.getSoundManager().removeListener(listener));
        }
    }

    /** The sounds' categories, positions and how they fade, for a failed check's message. */
    private static List<String> describe(List<SoundInstance> sounds) {
        return sounds.stream().map(sound -> sound.getSource() + " at " + sound.getX() + ", " + sound.getY() + ", "
                + sound.getZ() + (sound.isRelative() ? " relative" : "") + ", " + sound.getAttenuation()).toList();
    }

    /** A screen spot of this player, and the line it says. */
    private record Spot(float x, float y, String text) {
        BarkSpeaker speaker(MinecraftServer server) {
            return BarkSpeaker.onScreen(server.getPlayerList().getPlayers().getFirst(), x, y);
        }

        ClientSpeaker key() {
            return new ClientSpeaker.OnScreen(x, y);
        }
    }

    /** The spot's bubbles the HUD drew last, newest first. */
    private static List<ScreenBubbles.Drawn> drawn(ClientGameTestContext context, Spot spot) {
        return context.computeOnClient(mc -> ScreenBubbles.lastFrame().stream()
                .filter(drawn -> drawn.state().speaker().equals(spot.key()))
                .toList());
    }

    /** Says a line on the server and waits until it is fully typed and its fade-in is over. */
    private static void say(ClientGameTestContext context, TestServerContext server, Function<MinecraftServer, BarkSpeaker> speaker,
                            ClientSpeaker key, Bark.Builder bark) {
        server.runOnServer(s -> Barks.say(speaker.apply(s), bark));
        context.waitFor(mc -> typed(key), 200);
        context.waitTicks(4);
    }

    /** Stops a speaker on the server and waits until the client shows none of its bubbles. */
    private static void stop(ClientGameTestContext context, TestServerContext server, Function<MinecraftServer, BarkSpeaker> speaker,
                             ClientSpeaker key) {
        server.runOnServer(s -> Barks.stop(speaker.apply(s)));
        context.waitFor(mc -> ClientBubbles.forSpeaker(key).isEmpty(), 60);
    }

    /** A plain line's show payload, as the server would send it. */
    private static ShowBarkPayload payload(int entityId, int lineId, String text, Optional<SpeakerPlace> place) {
        return new ShowBarkPayload(entityId, lineId, Component.literal(text), BarkShape.SPEECH,
                Identifier.fromNamespaceAndPath("barks", "neutral"), Optional.empty(), 0, 20, 400, 64.0f, OptionalInt.empty(),
                false, Component.empty(), ReaderValues.EMPTY, place, Optional.empty(), Optional.empty());
    }
}
