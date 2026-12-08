package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.configure;
import static net.slk.barks.test.ClientChecks.hud;
import static net.slk.barks.test.ClientChecks.name;
import static net.slk.barks.test.ClientChecks.quoted;
import static net.slk.barks.test.ClientChecks.say;
import static net.slk.barks.test.ClientChecks.screenshot;
import static net.slk.barks.test.ClientChecks.states;
import static net.slk.barks.test.ClientChecks.stop;
import static net.slk.barks.test.ClientChecks.waitForBlock;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.render.BubbleRenderState;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.KindColors;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.TagKind;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;

/**
 * The look of 0.7.0's tags, for review by eye: screenshots (in build/run/clientGameTest/screenshots) over a villager 4 blocks
 * away. Its section {@code pictures} shows item pictures next to the same items in the hotbar, on the Default and Pixel
 * styles, at both sizes, from above, and through a wall with see-through on. It checks that the pictures are drawn, that a
 * large picture makes its row taller, and that an unknown item's words show without a picture. Its section {@code kinds}
 * shows the six kinds on every bubble style, and checks that each takes its shade for the style and that a player's own
 * colour for a kind changes only that kind. Its section {@code styles} shows italic, underline, strikethrough, scrambled
 * text, a rainbow and a gradient on the Default and Pixel styles, checks that a rainbow moves, and holds still with reduced
 * motion, and shows the key tag with the name of the player's own key. Its section {@code chat} checks and shows the chat line a player without Barks gets, and {@code readme} shows the README's line. Its section {@code modTags} checks the test mod's tag and its
 * large picture, both of which the server's hello defines. Nothing may log an exception.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksColoursCheck implements FabricClientGameTest {
    private static final String VILLAGER = "@e[type=villager,limit=1]";
    private static final String PICTURES =
            "Bring me <item:minecraft:diamond/>, <item:minecraft:grass_block>a block</item> and <item:minecraft:enchanted_golden_apple/>";
    /** The same line with every picture large, to set letter height against a slot's size. */
    private static final String LARGE_PICTURES = "Bring me <item:minecraft:diamond:large/>, "
            + "<item:minecraft:grass_block:large>a block</item> and <item:minecraft:enchanted_golden_apple:large/>";
    /** The six kinds, each named in its own colour. */
    private static final String KINDS = "<item>Item</item> <achievement>Achievement</achievement> <quest>Quest</quest> "
            + "<character>Character</character> <danger>Danger</danger> <place>Place</place>";
    /** The index in {@link #KINDS}'s text of the D of "Danger". */
    private static final int DANGER = 33;
    /** Every text style, and the two colour effects that move or blend. */
    private static final String STYLES = "<i>italic</i> <u>underline</u> <st>struck</st> <obf>secret</obf> "
            + "<rainbow>rainbow colours</rainbow> <gradient:gold:aqua>a gradient</gradient>";
    /** The index in {@link #STYLES}'s text of the first r of "rainbow". */
    private static final int RAINBOW = 31;

    /** The messages the server sent the client as chat. */
    private static final List<String> CHAT = new CopyOnWriteArrayList<>();

    static {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> CHAT.add(message.getString()));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksColoursCheck");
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
            context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
            hud(context, false);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            pictures(context, singleplayer, server, villager);
            kinds(context, server, villager);
            styles(context, server, villager);
            modTags(context, server, villager);
            chat(context, server);
            readme(context, server, villager);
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
     * Item pictures, next to the same items in the hotbar: a word-less diamond, a grass block after its words and a
     * word-less enchanted golden apple, with its glint. Then both sizes, and an item that doesn't exist.
     */
    private static void pictures(ClientGameTestContext context, TestSingleplayerContext singleplayer, TestServerContext server,
                                 int villager) {
        server.runCommand("item replace entity @p hotbar.0 with minecraft:diamond");
        server.runCommand("item replace entity @p hotbar.1 with minecraft:grass_block");
        server.runCommand("item replace entity @p hotbar.2 with minecraft:enchanted_golden_apple");
        context.waitTicks(5);
        // An empty hand, and without the toasts and the chat line of the advancement and the recipes the items unlocked,
        // so the view stays clear.
        context.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(8);
            mc.gui.toastManager().clear();
            mc.gui.hud.getChat().clearMessages(false);
        });
        hud(context, true);

        say(context, server, villager, VILLAGER, quoted(PICTURES) + " {duration:200}");
        long pictured = context.computeOnClient(mc -> newest(villager).line().glyphs().stream()
                .filter(glyph -> glyph.look().picture() != null).count());
        check(pictured == 3, "the line has 3 pictures: " + pictured);
        List<BubbleRenderState> shown = states(context, villager);
        check(shown.size() == 1 && Arrays.stream(shown.getFirst().pictures()).filter(Objects::nonNull).count() == 3,
                "the bubble is drawn with 3 pictures: " + shown.stream().map(s -> Arrays.toString(s.pictures())).toList());
        long before = context.computeOnClient(mc -> ItemPictures.submittedSoFar());
        context.waitTick();
        long after = context.computeOnClient(mc -> ItemPictures.submittedSoFar());
        check(after - before >= 3, "the 3 pictures are submitted in a frame: " + (after - before));
        screenshot(context, "barks-pictures");
        configure(context, c -> c.style = BubbleStyleKind.PIXEL);
        context.waitTicks(2);
        screenshot(context, "barks-pictures-pixel");
        configure(context, c -> {});
        stop(context, server, villager, VILLAGER);

        // The same line with every picture large, from the same place.
        say(context, server, villager, VILLAGER, quoted(LARGE_PICTURES) + " {duration:200}");
        long larges = context.computeOnClient(mc -> newest(villager).line().glyphs().stream()
                .filter(glyph -> glyph.look().picture() != null && glyph.look().picture().large()).count());
        check(larges == 3, "the line has 3 large pictures: " + larges);
        screenshot(context, "barks-pictures-large");
        stop(context, server, villager, VILLAGER);

        // From 3 blocks up, looking down 35 degrees, standing on a barrier, which doesn't show.
        server.runCommand("execute at @p run setblock ~ ~2 ~ minecraft:barrier");
        server.runCommand("execute as @p at @s run tp @s ~ ~3 ~ 0 35");
        context.waitTicks(5);
        say(context, server, villager, VILLAGER, quoted(PICTURES) + " {duration:200}");
        check(!states(context, villager).isEmpty(), "the bubble seen from above is drawn");
        screenshot(context, "barks-pictures-above");
        stop(context, server, villager, VILLAGER);
        server.runCommand("execute as @p at @s run tp @s ~ ~-3 ~ 0 0");
        server.runCommand("execute at @p run setblock ~ ~2 ~ minecraft:air");
        context.waitTicks(5);

        // BarksLookCheck's wall, with see-through on, on a box that hides what is behind it; with the HUD hidden, as there,
        // so the crosshair's block shows no outline.
        hud(context, false);
        BlockPos wallMiddle = context.computeOnClient(mc -> mc.player.blockPosition().offset(0, 1, 3));
        server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:stone");
        waitForBlock(context, singleplayer, wallMiddle, Blocks.STONE);
        configure(context, c -> {
            c.style = BubbleStyleKind.PIXEL;
            c.seeThroughWalls = true;
        });
        say(context, server, villager, VILLAGER, quoted(PICTURES) + " {duration:200}");
        check(!states(context, villager).isEmpty(), "the bubble behind the wall is drawn");
        screenshot(context, "barks-pictures-see-through");
        stop(context, server, villager, VILLAGER);
        configure(context, c -> {});
        server.runCommand("execute at @p run fill ~-2 ~ ~2.5 ~2 ~2 ~2.5 minecraft:air");
        waitForBlock(context, singleplayer, wallMiddle, Blocks.AIR);

        // A large picture makes its row 8 pixels taller than a letter-height one does.
        say(context, server, villager, VILLAGER, quoted("<item:minecraft:diamond:small/>") + " {duration:200}");
        int small = states(context, villager).getFirst().painted().height();
        stop(context, server, villager, VILLAGER);
        say(context, server, villager, VILLAGER, quoted("<item:minecraft:diamond:large/>") + " {duration:200}");
        int large = states(context, villager).getFirst().painted().height();
        stop(context, server, villager, VILLAGER);
        check(large == small + 8, "the large picture's bubble is 8 taller: " + small + " then " + large);

        // An item that doesn't exist: its words show, without a picture.
        say(context, server, villager, VILLAGER, quoted("<item:barks_test:nothing>a thing</item>") + " {duration:200}");
        ParsedLine<Style> unknown = context.computeOnClient(mc -> newest(villager).line());
        check(unknown.plainText().equals("a thing") && unknown.glyphs().stream().allMatch(g -> g.look().picture() == null),
                "the unknown item's words show without a picture: \"" + unknown.plainText() + "\"");
        List<BubbleRenderState> words = states(context, villager);
        check(words.size() == 1 && Arrays.stream(words.getFirst().pictures()).allMatch(Objects::isNull)
                        && !words.getFirst().text().runs().isEmpty(),
                "the unknown item's bubble is drawn with its words and no picture");
        stop(context, server, villager, VILLAGER);
    }

    /**
     * The six kinds on each bubble style, each in its shade there: the item kind is aqua's light shade on the light styles,
     * Pixel, Panel, Parchment and Marble, and its dark shade on the others. Then, on Pixel with the line showing, the
     * player makes items gold: the item kind turns gold's light shade at once, and danger stays red's.
     */
    private static void kinds(ClientGameTestContext context, TestServerContext server, int villager) {
        hud(context, false);
        for (BubbleStyleKind style : BubbleStyleKind.values()) {
            configure(context, c -> c.style = style);
            say(context, server, villager, VILLAGER, quoted(KINDS) + " {duration:200}");
            boolean light = style == BubbleStyleKind.PIXEL || style == BubbleStyleKind.PANEL
                    || style == BubbleStyleKind.PARCHMENT || style == BubbleStyleKind.MARBLE;
            int aqua = 0xFF000000 | (light ? NamedColor.AQUA.light() : NamedColor.AQUA.dark());
            int item = states(context, villager).getFirst().colors()[0];
            check(item == aqua, "the item kind on " + style + " is " + Integer.toHexString(aqua) + ": " + Integer.toHexString(item));
            screenshot(context, "barks-kinds-" + name(style));
            if (style == BubbleStyleKind.PIXEL) {
                configure(context, c -> {
                    c.style = BubbleStyleKind.PIXEL;
                    c.kindColors = KindColors.DEFAULTS.with(TagKind.ITEM, NamedColor.GOLD);
                });
                context.waitTick();
                int[] colors = states(context, villager).getFirst().colors();
                check(colors[0] == 0xFF714B00 && colors[DANGER] == 0xFF923131,
                        "gold items on Pixel, and danger still red: " + Integer.toHexString(colors[0]) + ", "
                                + Integer.toHexString(colors[DANGER]));
            }
            stop(context, server, villager, VILLAGER);
        }
        configure(context, c -> {});
    }

    /**
     * The text styles, a rainbow and a gradient, on Default and Pixel. A rainbow glyph's colour changes ten ticks on, and
     * stays the same under reduced motion. Then a key tag shows the player's own key.
     */
    private static void styles(ClientGameTestContext context, TestServerContext server, int villager) {
        hud(context, false);
        say(context, server, villager, VILLAGER, quoted(STYLES) + " {duration:400}");
        screenshot(context, "barks-styles");
        int first = states(context, villager).getFirst().colors()[RAINBOW];
        context.waitTicks(10);
        int later = states(context, villager).getFirst().colors()[RAINBOW];
        check(first != later, "a rainbow glyph changes colour over ten ticks: " + Integer.toHexString(first) + ", "
                + Integer.toHexString(later));
        configure(context, c -> c.style = BubbleStyleKind.PIXEL);
        context.waitTicks(2);
        screenshot(context, "barks-styles-pixel");
        configure(context, c -> c.reducedMotion = true);
        context.waitTicks(2);
        first = states(context, villager).getFirst().colors()[RAINBOW];
        context.waitTicks(10);
        later = states(context, villager).getFirst().colors()[RAINBOW];
        check(first == later, "a rainbow glyph holds still with reduced motion: " + Integer.toHexString(first) + ", "
                + Integer.toHexString(later));
        stop(context, server, villager, VILLAGER);
        configure(context, c -> {});

        say(context, server, villager, VILLAGER, quoted("Press <key:key.inventory> to open your pack") + " {duration:200}");
        String text = context.computeOnClient(mc -> newest(villager).line().plainText());
        check(text.equals("Press E to open your pack"), "the key shows the player's own key: \"" + text + "\"");
        screenshot(context, "barks-key");
        stop(context, server, villager, VILLAGER);
    }

    /**
     * The test mod's tag and large picture, as the server's hello defined them: {@code barks_test:technique} is dark aqua
     * and bold, and the totem's picture is large unless the line says small, which makes a bubble 8 taller.
     */
    private static void modTags(ClientGameTestContext context, TestServerContext server, int villager) {
        hud(context, false);
        say(context, server, villager, VILLAGER,
                quoted("Learn the <barks_test:technique>Wind Palm</barks_test:technique> with <item:minecraft:totem_of_undying/>")
                        + " {duration:200}");
        int wind = states(context, villager).getFirst().colors()[10];
        int aqua = 0xFF000000 | NamedColor.DARK_AQUA.dark();
        check(wind == aqua, "the mod tag's words are dark aqua: " + Integer.toHexString(wind));
        screenshot(context, "barks-mod-tag");
        stop(context, server, villager, VILLAGER);

        say(context, server, villager, VILLAGER, quoted("<item:minecraft:totem_of_undying/>") + " {duration:200}");
        int large = states(context, villager).getFirst().painted().height();
        stop(context, server, villager, VILLAGER);
        say(context, server, villager, VILLAGER, quoted("<item:minecraft:totem_of_undying:small/>") + " {duration:200}");
        int small = states(context, villager).getFirst().painted().height();
        stop(context, server, villager, VILLAGER);
        check(large == small + 8, "the mod made the totem large, so its bubble is 8 taller: " + small + " then " + large);
    }

    /**
     * A line from a speaker the clients are never sent, a marker, so it comes in chat from the server's own fallback, the
     * one a player without Barks gets: its kind in its colour, a word-less item as its name and the key as the player's own.
     */
    private static void chat(ClientGameTestContext context, TestServerContext server) {
        hud(context, true);
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        CHAT.clear();
        server.runCommand("execute at @p run summon marker ~ ~ ~2");
        server.runCommand("bark say @e[type=marker,limit=1] "
                + quoted("<danger>Beware</danger> the golem! Bring <item:minecraft:diamond/>, press <key:key.inventory>")
                + " {speaker_name:\"Post\"}");
        context.waitFor(mc -> !CHAT.isEmpty(), 20);
        check(CHAT.contains("Post: Beware the golem! Bring Diamond, press E"),
                "the chat line keeps its words, the item's name and the key: " + CHAT);
        context.waitTicks(5);
        screenshot(context, "barks-chat-without-barks");
        server.runCommand("kill @e[type=marker]");
        context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
        hud(context, false);
    }

    /** The line the README shows: the four kinds in their colours on the Default style, with the HUD hidden. */
    private static void readme(ClientGameTestContext context, TestServerContext server, int villager) {
        hud(context, false);
        configure(context, c -> {});
        say(context, server, villager, VILLAGER, quoted("Find <character>Mira</character> in the <place>Old Mine</place> and "
                + "bring three <item:minecraft:diamond>diamonds</item>, but <danger>beware the golem</danger>!") + " {duration:200}");
        screenshot(context, "barks-readme");
        stop(context, server, villager, VILLAGER);
    }

    /** The speaker's newest bubble. Called on the client thread. */
    private static ClientBubble newest(int speaker) {
        return ClientBubbles.forEntity(speaker).getLast().bubble();
    }
}
