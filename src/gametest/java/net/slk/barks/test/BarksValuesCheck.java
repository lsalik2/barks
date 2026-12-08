package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.say;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.stop;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkValue;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.Label;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * 0.8.0's personal text, for review by eye: screenshots (in build/run/clientGameTest/screenshots) over a villager 4 blocks
 * away. A checklist with all three marks on the Default and Pixel styles, a countdown twice, 60 ticks apart, one line shown
 * with two readers' values, and the chat line a player without Barks gets for the checklist. It checks that the marks read
 * {@code 2/5}, a tick and a circle, that the countdown ticks down by about 3 seconds and keeps its width, and that the two
 * readers' bubbles read differently. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksValuesCheck implements FabricClientGameTest {
    private static final String VILLAGER = "@e[type=villager,limit=1]";
    /** A checklist with all three marks: 2 of 5 diamonds (under way), level 30 (done) and a boss not yet defeated. */
    private static final String CHECKLIST = "Here's what I still need:\n"
            + "<task:count:minecraft:diamond:5> Bring back <item:minecraft:diamond>diamonds</item>\n"
            + "<task:level:30> Reach level 30\n"
            + "<task:barks_test:rift_boss> Defeat the <danger>Time Warden</danger>";
    private static final String COUNTDOWN = "Next fruit in <value:barks_test:restock>";

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksValuesCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set noon");
            server.runCommand("weather clear");
            server.runCommand("execute as @p at @s run tp @s 0.5 ~ 0.5 0 0");
            server.runCommand("execute at @p run summon villager 0.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f]}");
            int villager = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            checklist(context, server, villager);
            countdown(context, server, villager);
            twoReaders(context, server);
            chat(context, server);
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

    /** The checklist for a player with 2 diamonds and level 30, on the Default and Pixel styles. */
    private static void checklist(ClientGameTestContext context, TestServerContext server, int villager) {
        server.runCommand("item replace entity @p hotbar.0 with minecraft:diamond 2");
        server.runCommand("experience set @p 30 levels");
        context.waitTicks(5);
        context.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(8);
            mc.gui.toastManager().clear();
        });
        say(context, server, villager, VILLAGER, quoted(CHECKLIST) + " {duration:400}");
        List<String> labels = context.computeOnClient(mc -> labelsOf(newest(villager)));
        check(labels.equals(List.of("2/5", "✔", "○")), "the marks read 2/5, a tick and a circle: " + labels);
        BubbleRenderState frame = states(context, villager).getFirst();
        List<Float> starts = rowStarts(frame);
        check(starts.size() == 4 && starts.stream().distinct().count() == 1,
                "on the Default style, which centres other text, every checklist row starts at the same x: " + starts);
        screenshot(context, "barks-checklist-default");
        configure(context, c -> c.style = BubbleStyleKind.PIXEL);
        context.waitTicks(2);
        screenshot(context, "barks-checklist-pixel");
        configure(context, c -> {});
        stop(context, server, villager, VILLAGER);
    }

    /** A 4:32 countdown, then 60 ticks on: about 4:29, in a bubble as wide as before. */
    private static void countdown(ClientGameTestContext context, TestServerContext server, int villager) {
        say(context, server, villager, VILLAGER, quoted(COUNTDOWN) + " {duration:600}");
        int index = context.computeOnClient(mc -> countdownIndex(newest(villager)));
        check(index >= 0, "the line has a countdown glyph");
        BubbleRenderState first = states(context, villager).getFirst();
        String start = labelText(first, index);
        int startWidth = first.painted().width();
        int advance = context.computeOnClient(mc -> ItemPictures.advance(mc.font, newest(villager).line().glyphs().get(index)));
        screenshot(context, "barks-countdown-1");
        context.waitTicks(60);
        BubbleRenderState second = states(context, villager).getFirst();
        String later = labelText(second, index);
        int advanceLater = context.computeOnClient(mc -> ItemPictures.advance(mc.font, newest(villager).line().glyphs().get(index)));
        screenshot(context, "barks-countdown-2");
        int before = seconds(start);
        int after = seconds(later);
        check(before >= 270 && before <= 272, "the countdown starts at about 4:32: " + start);
        check(before - after >= 2 && before - after <= 4, "the countdown went from 4:32 to about 4:29: " + start + " then " + later);
        check(advance == advanceLater, "the countdown's layout advance stays: " + advance + " then " + advanceLater);
        check(startWidth == second.painted().width(),
                "the bubble keeps its width: " + startWidth + " then " + second.painted().width());
        stop(context, server, villager, VILLAGER);
    }

    /** One line, two readers: what two players see. Each is a bubble over its own speaker, with its own diamonds. */
    private static void twoReaders(ClientGameTestContext context, TestServerContext server) {
        server.runCommand("execute at @p run summon villager -1.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f]}");
        server.runCommand("execute at @p run summon villager 2.5 ~ 4.5 {NoAI:1b,Rotation:[180f,0f]}");
        int[] ids = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).stream()
                .filter(v -> v.getX() < 0 || v.getX() > 1.5).mapToInt(v -> v.getId()).toArray());
        check(ids.length == 2, "two speakers were summoned: " + ids.length);
        // Left of the player is x > 0.5 when facing south, so the order of the ids doesn't matter: they are told apart by value.
        context.waitTicks(5);
        ValueRef diamonds = new ValueRef.Count("minecraft:diamond");
        context.runOnClient(mc -> {
            show(ids[0], diamonds, 1);
            show(ids[1], diamonds, 3);
        });
        context.waitFor(mc -> ClientChecks.typed(ids[0]) && ClientChecks.typed(ids[1]), 200);
        context.waitTicks(4);
        List<String> texts = context.computeOnClient(mc -> List.of(newest(ids[0]).line().plainText(), newest(ids[1]).line().plainText()));
        check(texts.equals(List.of("You have 1/3 diamonds", "You have 3/3 diamonds")),
                "each reader sees their own count: " + texts);
        screenshot(context, "barks-two-readers");
        context.runOnClient(mc -> {
            ClientBubbles.clear();
        });
        server.computeOnServer(s -> {
            for (int id : ids) {
                s.overworld().getEntity(id).discard();
            }
            return 0;
        });
    }

    private static void show(int entity, ValueRef ref, long count) {
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(ref, new Resolved.Of(BarkValue.number(count)));
        ClientBubbles.show(new ShowBarkPayload(entity, 1, Component.literal("You have <count:minecraft:diamond:3> diamonds"),
                BarkShape.SPEECH, Identifier.fromNamespaceAndPath("barks", "neutral"), Optional.empty(), 0, 40, 400, 64.0f,
                OptionalInt.empty(), false, Component.literal("Villager"), new ReaderValues(map), Optional.empty(), Optional.empty(),
                Optional.empty()));
    }

    /** The checklist as a player without Barks reads it in chat, with the values as they were when the line was sent. */
    private static void chat(ClientGameTestContext context, TestServerContext server) {
        hud(context, true);
        configure(context, c -> {});
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(new ValueRef.Count("minecraft:diamond"), new Resolved.Of(BarkValue.number(2)));
        map.put(new ValueRef.Level(), new Resolved.Of(BarkValue.number(30)));
        map.put(new ValueRef.Mod("barks_test:rift_boss"), new Resolved.Of(BarkValue.done(false)));
        Component line = ChatFallback.line(Component.literal("Villager"), Component.literal(CHECKLIST), new ReaderValues(map));
        context.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(false);
            mc.gui.hud.getChat().addServerSystemMessage(line);
        });
        String plain = line.getString();
        check(plain.contains("2/5") && plain.contains("✔") && plain.contains("○"),
                "the chat line carries the marks: " + plain);
        context.waitTicks(5);
        screenshot(context, "barks-chat-without-barks-values");
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        hud(context, false);
    }

    /** The text of each label glyph that is a fixed mark, in order. Called on the client thread. */
    /** The x of the first glyph of each row, from the frame's glyph positions. */
    private static List<Float> rowStarts(BubbleRenderState state) {
        List<Float> starts = new ArrayList<>();
        int rows = -1;
        for (int i = 0; i < state.glyphX().length; i++) {
            int row = state.text().layout().row(i);
            if (row > rows) {
                rows = row;
                starts.add(state.glyphX()[i]);
            }
        }
        return starts;
    }

    private static List<String> labelsOf(ClientBubble bubble) {
        List<String> marks = new ArrayList<>();
        for (Glyph<Style> glyph : bubble.line().glyphs()) {
            if (glyph.look().label() instanceof Label.Fixed fixed) {
                marks.add(fixed.text(0));
            }
        }
        return marks;
    }

    private static int countdownIndex(ClientBubble bubble) {
        List<Glyph<Style>> glyphs = bubble.line().glyphs();
        for (int i = 0; i < glyphs.size(); i++) {
            if (glyphs.get(i).look().label() instanceof Label.Countdown) {
                return i;
            }
        }
        return -1;
    }

    private static String labelText(BubbleRenderState state, int index) {
        StringBuilder text = new StringBuilder();
        state.labels()[index].accept((position, style, codePoint) -> {
            text.appendCodePoint(codePoint);
            return true;
        });
        return text.toString();
    }

    /** The seconds in a drawn label's text, {@code m:ss}. */
    private static int seconds(String label) {
        check(label.matches("\\d+:\\d\\d"), "the label reads m:ss: " + label);
        String[] parts = label.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }

    /** The speaker's newest bubble. Called on the client thread. */
    private static ClientBubble newest(int speaker) {
        return ClientBubbles.forEntity(speaker).getLast().bubble();
    }
}
