package net.slk.barks.test;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetTooltipHolder;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.config.BarksOptionsScreen;
import net.slk.barks.client.skin.SkinChoice;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.ConfigFiles;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.TagKind;

/**
 * The options screen: it shows real labels (screenshot barks-options), cycling the style and turning name tabs and Show NPC
 * Skins off change the config and the closed screen writes them to barks-client.json, the style cycles past the eight styles
 * into the test pack's skin and round again, the Bubble Size slider moved to 120% shows 120% when the screen opens again, as
 * do the distance fade's settings and Fade Up Close once changed, and the see-through toggle is inactive when the server
 * forbids it. Its tooltip says what off and on do where the server allows see-through, and that the server forbids it where
 * it does. Fade Start and Far Opacity are greyed out while Distance Fade is off, and active while it is on.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksOptionsCheck implements FabricClientGameTest {
    private static final net.minecraft.client.input.InputWithModifiers PRESS = new net.minecraft.client.input.InputWithModifiers() {
        @Override public int input() { return 0; }
        @Override public int modifiers() { return 0; }
    };
    /** The test pack's skin, which joins the player's list after the eight styles. */
    private static final Identifier WOOD_SIGN = Identifier.fromNamespaceAndPath("barks_test", "wood_sign");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try {
            context.runOnClient(mc -> {
                BarksConfig.setClient(new ClientConfig());
                ConfigFiles.save(BarksConfig.clientFile(), new ClientConfig());
            });
            context.setScreen(() -> new BarksOptionsScreen(null));
            context.waitTick();
            context.takeScreenshot(TestScreenshotOptions.of("barks-options").disableCounterPrefix());

            context.runOnClient(mc -> {
                BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
                AbstractWidget cycle = screen.widget(screen.style);
                check(cycle instanceof CycleButton<?>, "the style is a CycleButton");
                check(screen.widget(screen.seeThrough).active, "see-through is active when the server allows it");
                seeThroughTooltipSaysWhatItDoes(screen);
                ((CycleButton<?>) cycle).onPress(PRESS);
                AbstractWidget item = screen.widget(screen.kindColors.get(TagKind.ITEM));
                check(item instanceof CycleButton<?>, "the item colour is a CycleButton");
                ((CycleButton<?>) item).onPress(PRESS);
                AbstractWidget tabs = screen.widget(screen.nameTabs);
                check(tabs instanceof CycleButton<?>, "Name Tabs is a CycleButton");
                ((CycleButton<?>) tabs).onPress(PRESS);
                AbstractWidget npcSkins = screen.widget(screen.npcSkins);
                check(npcSkins instanceof CycleButton<?>, "Show NPC Skins is a CycleButton");
                ((CycleButton<?>) npcSkins).onPress(PRESS);
            });
            context.waitTick();
            BubbleStyleKind open = context.computeOnClient(mc -> BarksConfig.client().style);
            check(open == BubbleStyleKind.DEFAULT, "the live config is unchanged while the screen is open: " + open);
            check(context.computeOnClient(mc -> BarksConfig.client().nameTabs), "name tabs stay on while the screen is open");
            check(context.computeOnClient(mc -> BarksConfig.client().npcSkins), "NPC skins stay on while the screen is open");
            context.setScreen(() -> null);
            context.waitTick();

            BubbleStyleKind style = context.computeOnClient(mc -> BarksConfig.client().style);
            check(style == BubbleStyleKind.SILVER, "the style cycled to SILVER: " + style);
            String json = readConfigFile(context);
            check(json.contains("\"style\": \"SILVER\""), "the file holds the style: " + json);
            check(BarksConfig.client().kindColors.item() == NamedColor.RED, "the item colour cycled from aqua to red");
            check(json.contains("\"item\": \"RED\""), "the file holds the item colour: " + json);
            check(!BarksConfig.client().nameTabs, "Name Tabs toggled off");
            check(json.contains("\"nameTabs\": false"), "the file holds name tabs off: " + json);
            check(!BarksConfig.client().npcSkins, "Show NPC Skins toggled off");
            check(json.contains("\"npcSkins\": false"), "the file holds NPC skins off: " + json);
            check(json.contains("\"skin\": \"\""), "the file holds no skin: " + json);

            cycleIntoTheTestSkin(context);
            bubbleSizeSurvivesReopening(context);
            fadeSettingsSurviveReopening(context);
            fadeUpCloseSurvivesReopening(context);

            context.runOnClient(mc -> ClientRules.set(false));
            context.setScreen(() -> new BarksOptionsScreen(null));
            context.waitTick();
            context.takeScreenshot(TestScreenshotOptions.of("barks-options-forbidden").disableCounterPrefix());
            boolean active = context.computeOnClient(mc -> {
                BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
                return screen.widget(screen.seeThrough).active;
            });
            check(!active, "see-through is inactive when the server forbids it");
            String forbidden = context.computeOnClient(mc -> {
                BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
                return tooltip(screen.widget(screen.seeThrough));
            });
            String forbiddenTip = context.computeOnClient(
                    mc -> Component.translatable("barks.options.see_through.forbidden").getString());
            check(forbidden.equals(forbiddenTip), "where the server forbids it, the tooltip says so: " + forbidden);
            context.setScreen(() -> null);
        } finally {
            context.runOnClient(mc -> {
                ClientRules.reset();
                BarksConfig.setClient(original);
                ConfigFiles.save(BarksConfig.clientFile(), original);
                mc.gui.setScreen(null);
            });
        }
    }

    /**
     * Cycles the style on from Silver, past the other styles, to the test pack's skin, which goes over the style last
     * passed; then, from the skin, on round to the first style, which clears the skin.
     */
    private static void cycleIntoTheTestSkin(ClientGameTestContext context) {
        List<Identifier> picks = context.computeOnClient(mc -> SkinChoice.picks(Skins.current()));
        check(picks.contains(WOOD_SIGN), "the test pack's skin joins the player's list: " + picks);
        check(picks.indexOf(WOOD_SIGN) >= BubbleStyleKind.values().length, "the skins come after the eight styles: " + picks);
        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        String label = context.computeOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            check(screen.style.get().equals(Identifier.fromNamespaceAndPath("barks", "silver")),
                    "the style option opens on the config's style: " + screen.style.get());
            CycleButton<?> cycle = (CycleButton<?>) screen.widget(screen.style);
            for (int press = 0; press < picks.size() && !screen.style.get().equals(WOOD_SIGN); press++) {
                cycle.onPress(PRESS);
            }
            check(screen.style.get().equals(WOOD_SIGN), "the style cycled to the test skin: " + screen.style.get());
            return cycle.getMessage().getString();
        });
        String name = context.computeOnClient(mc -> SkinChoice.label(Skins.current(), WOOD_SIGN).getString());
        check(label.contains(name), "the button shows the skin's name, " + name + ": " + label);
        context.setScreen(() -> null);
        context.waitTick();
        ClientConfig picked = context.computeOnClient(mc -> BarksConfig.client());
        check(picked.skin.equals(WOOD_SIGN.toString()), "the config holds the skin: " + picked.skin);
        check(picked.style == BubbleStyleKind.GILDED, "the last style passed stays beneath the skin: " + picked.style);
        check(readConfigFile(context).contains("\"skin\": \"" + WOOD_SIGN + "\""), "the file holds the skin");

        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        context.runOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            check(screen.style.get().equals(WOOD_SIGN), "the style option opens on the config's skin: " + screen.style.get());
            CycleButton<?> cycle = (CycleButton<?>) screen.widget(screen.style);
            for (int press = picks.indexOf(WOOD_SIGN); press < picks.size(); press++) {
                cycle.onPress(PRESS);
            }
            check(screen.style.get().equals(picks.getFirst()), "the cycle wraps round to the first style: " + screen.style.get());
        });
        context.setScreen(() -> null);
        context.waitTick();
        ClientConfig wrapped = context.computeOnClient(mc -> BarksConfig.client());
        check(wrapped.skin.isEmpty(), "picking a style clears the skin: " + wrapped.skin);
        check(wrapped.style == BubbleStyleKind.DEFAULT, "and sets the style: " + wrapped.style);
    }

    /**
     * The Bubble Size slider opens at the default, 75%, and the arrow keys step it by 5% at a time, as a player moves it, to
     * 120%. The live config keeps its size while the screen is open; closed, the screen sets it and writes it to the file.
     * Opened again, the slider still shows 120%, and closing it again keeps 1.2: the screen's copy of the config holds the
     * size.
     */
    private static void bubbleSizeSurvivesReopening(ClientGameTestContext context) {
        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        context.runOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            AbstractWidget slider = screen.widget(screen.bubbleSize);
            check(slider instanceof AbstractSliderButton, "Bubble Size is a slider");
            check(slider.getMessage().getString().equals(sizeLabel(75)),
                    "the slider opens at 75%: " + slider.getMessage().getString());
            slider.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0, false)); // takes the arrow keys, as a player's Enter does
            for (int press = 0; press < 9; press++) {
                slider.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0, false));
            }
            check(slider.getMessage().getString().equals(sizeLabel(120)), "nine steps to the right make it 120%: "
                    + slider.getMessage().getString());
        });
        context.waitTick();
        double open = context.computeOnClient(mc -> BarksConfig.client().bubbleSize);
        check(open == ClientConfig.DEFAULT_BUBBLE_SIZE, "the live size is unchanged while the screen is open: " + open);
        context.setScreen(() -> null);
        context.waitTick();
        double closed = context.computeOnClient(mc -> BarksConfig.client().bubbleSize);
        check(closed == 1.2, "the closed screen sets the size to 1.2: " + closed);
        String json = readConfigFile(context);
        check(json.contains("\"bubbleSize\": 1.2"), "the file holds the size: " + json);

        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        String reopened = context.computeOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            return screen.widget(screen.bubbleSize).getMessage().getString();
        });
        check(reopened.equals(sizeLabel(120)), "opened again, the slider still shows 120%: " + reopened);
        context.setScreen(() -> null);
        context.waitTick();
        double kept = context.computeOnClient(mc -> BarksConfig.client().bubbleSize);
        check(kept == 1.2, "and closing it again keeps 1.2: " + kept);
    }

    /**
     * The distance fade's settings open at their defaults, Distance Fade on, Fade Start at 8 and Far Opacity at 35%, each
     * with its tooltip, the two sliders active. The arrow keys move Fade Start 4 blocks to 12 and Far Opacity 3 steps of 5%
     * to 20%, and Distance Fade is turned off, which greys both sliders out; on again, they are active, and off once more,
     * greyed out. The live config keeps the defaults while the screen is open; closed, the screen sets them and writes them
     * to the file. Opened again, the screen still shows them, the sliders greyed out, and closing it again keeps them: the
     * screen's copy of the config holds them.
     */
    private static void fadeSettingsSurviveReopening(ClientGameTestContext context) {
        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        context.runOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            AbstractWidget fade = screen.widget(screen.distanceFade);
            check(fade instanceof CycleButton<?>, "Distance Fade is a CycleButton");
            check(screen.distanceFade.get(), "Distance Fade opens on");
            check(tooltip(fade).equals("Bubbles fade as they get farther away, so a busy place stays readable. The speaker "
                    + "you're talking with stays clear."), "Distance Fade's tooltip: " + tooltip(fade));
            AbstractWidget start = screen.widget(screen.fadeStart);
            check(start instanceof AbstractSliderButton, "Fade Start is a slider");
            check(start.getMessage().getString().equals(startLabel(8)),
                    "Fade Start opens at 8: " + start.getMessage().getString());
            check(tooltip(start).equals("How far away a bubble starts to fade."), "Fade Start's tooltip: " + tooltip(start));
            AbstractWidget opacity = screen.widget(screen.farOpacity);
            check(opacity instanceof AbstractSliderButton, "Far Opacity is a slider");
            check(opacity.getMessage().getString().equals(opacityLabel(35)),
                    "Far Opacity opens at 35%: " + opacity.getMessage().getString());
            check(tooltip(opacity).equals("How faint a bubble gets by the edge of its range, where it then fades out."),
                    "Far Opacity's tooltip: " + tooltip(opacity));
            check(start.active && opacity.active, "with Distance Fade on, Fade Start and Far Opacity are active");
            start.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0, false));
            for (int press = 0; press < 4; press++) {
                start.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0, false));
            }
            check(start.getMessage().getString().equals(startLabel(12)), "four steps to the right make it 12: "
                    + start.getMessage().getString());
            opacity.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0, false));
            for (int press = 0; press < 3; press++) {
                opacity.keyPressed(new KeyEvent(InputConstants.KEY_LEFT, 0, 0, false));
            }
            check(opacity.getMessage().getString().equals(opacityLabel(20)), "three steps to the left make it 20%: "
                    + opacity.getMessage().getString());
            ((CycleButton<?>) fade).onPress(PRESS);
            check(!screen.distanceFade.get() && !start.active && !opacity.active,
                    "turning Distance Fade off greys out Fade Start and Far Opacity");
            ((CycleButton<?>) fade).onPress(PRESS);
            check(screen.distanceFade.get() && start.active && opacity.active, "turning it on again makes them active");
            ((CycleButton<?>) fade).onPress(PRESS);
            check(!screen.distanceFade.get() && !start.active && !opacity.active, "and off once more greys them out again");
        });
        context.waitTick();
        ClientConfig open = context.computeOnClient(mc -> BarksConfig.client());
        check(open.distanceFade && open.fadeStart == ClientConfig.DEFAULT_FADE_START
                        && open.farOpacity == ClientConfig.DEFAULT_FAR_OPACITY,
                "the live fade is unchanged while the screen is open: " + open.distanceFade + ", " + open.fadeStart + ", "
                        + open.farOpacity);
        context.setScreen(() -> null);
        context.waitTick();
        ClientConfig closed = context.computeOnClient(mc -> BarksConfig.client());
        check(!closed.distanceFade && closed.fadeStart == 12 && closed.farOpacity == 0.2, "the closed screen sets the fade "
                + "off, from 12, to 0.2: " + closed.distanceFade + ", " + closed.fadeStart + ", " + closed.farOpacity);
        String json = readConfigFile(context);
        check(json.contains("\"distanceFade\": false") && json.contains("\"fadeStart\": 12.0")
                && json.contains("\"farOpacity\": 0.2"), "the file holds them: " + json);

        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        List<String> reopened = context.computeOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            return List.of(String.valueOf(screen.distanceFade.get()),
                    screen.widget(screen.fadeStart).getMessage().getString(),
                    screen.widget(screen.farOpacity).getMessage().getString(),
                    String.valueOf(screen.widget(screen.fadeStart).active || screen.widget(screen.farOpacity).active));
        });
        String[] expected = context.computeOnClient(mc -> new String[] {startLabel(12), opacityLabel(20)});
        check(reopened.equals(List.of("false", expected[0], expected[1], "false")),
                "opened again, the screen still shows the fade off, from 12, to 20%, the sliders greyed out: " + reopened);
        context.setScreen(() -> null);
        context.waitTick();
        ClientConfig kept = context.computeOnClient(mc -> BarksConfig.client());
        check(!kept.distanceFade && kept.fadeStart == 12 && kept.farOpacity == 0.2, "and closing it again keeps them: "
                + kept.distanceFade + ", " + kept.fadeStart + ", " + kept.farOpacity);
    }

    /**
     * Fade Up Close opens on, with its tooltip, and is turned off. The live config keeps it on while the screen is open;
     * closed, the screen turns it off and writes it to the file. Opened again, it still shows off, and closing the screen
     * again keeps it off.
     */
    private static void fadeUpCloseSurvivesReopening(ClientGameTestContext context) {
        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        context.runOnClient(mc -> {
            BarksOptionsScreen screen = (BarksOptionsScreen) mc.gui.screen();
            AbstractWidget close = screen.widget(screen.fadeUpClose);
            check(close instanceof CycleButton<?>, "Fade Up Close is a CycleButton");
            check(screen.fadeUpClose.get(), "Fade Up Close opens on");
            check(tooltip(close).equals("On: bubbles and replies fade out as the camera comes close, so they never fill the "
                    + "screen. Off: replies stay whole and clickable however close, so a conversation can always go on. The "
                    + "speaker's bubble still fades."), "Fade Up Close's tooltip: " + tooltip(close));
            ((CycleButton<?>) close).onPress(PRESS);
        });
        context.waitTick();
        check(context.computeOnClient(mc -> BarksConfig.client().fadeUpClose), "it stays on while the screen is open");
        context.setScreen(() -> null);
        context.waitTick();
        check(!context.computeOnClient(mc -> BarksConfig.client().fadeUpClose), "the closed screen turns it off");
        String json = readConfigFile(context);
        check(json.contains("\"fadeUpClose\": false"), "the file holds it off: " + json);

        context.setScreen(() -> new BarksOptionsScreen(null));
        context.waitTick();
        boolean reopened = context.computeOnClient(mc -> ((BarksOptionsScreen) mc.gui.screen()).fadeUpClose.get());
        check(!reopened, "opened again, it still shows off");
        context.setScreen(() -> null);
        context.waitTick();
        check(!context.computeOnClient(mc -> BarksConfig.client().fadeUpClose), "and closing it again keeps it off");
    }

    /** What the Fade Start slider shows at a distance, in blocks. Called on the client thread. */
    private static String startLabel(int blocks) {
        return Options.genericValueLabel(Component.translatable("barks.options.fade_start"), blocks).getString();
    }

    /** What the Far Opacity slider shows at an opacity, in percent. Called on the client thread. */
    private static String opacityLabel(int percent) {
        return Component.translatable("options.percent_value", Component.translatable("barks.options.far_opacity"), percent)
                .getString();
    }

    /**
     * Where the server allows see-through, See Through Walls' tooltip says what off and on do, and still says so once the
     * player has turned it either way. It is pressed twice, so the config keeps its value. Called on the client thread.
     */
    private static void seeThroughTooltipSaysWhatItDoes(BarksOptionsScreen screen) {
        String allowed = Component.translatable("barks.options.see_through.tooltip").getString();
        AbstractWidget toggle = screen.widget(screen.seeThrough);
        check(tooltip(toggle).equals(allowed), "where the server allows it, the tooltip says what it does: "
                + tooltip(toggle));
        check(allowed.equals("Off: bubbles behind blocks show faintly. On: they show in full."),
                "the tooltip's words: " + allowed);
        for (int press = 0; press < 2; press++) {
            ((CycleButton<?>) toggle).onPress(PRESS);
            check(tooltip(toggle).equals(allowed), "and still says so once turned: " + tooltip(toggle));
        }
    }

    /**
     * The words of a widget's tooltip, or "" for none, read from fields vanilla keeps private, as nothing else gives them.
     * Called on the client thread.
     */
    private static String tooltip(AbstractWidget widget) {
        try {
            Field holder = AbstractWidget.class.getDeclaredField("tooltip");
            holder.setAccessible(true);
            Tooltip tooltip = ((WidgetTooltipHolder) holder.get(widget)).get();
            if (tooltip == null) {
                return "";
            }
            // its lines, one for a tooltip made from one message
            Field messages = Tooltip.class.getDeclaredField("messages");
            messages.setAccessible(true);
            List<?> lines = (List<?>) messages.get(tooltip);
            return lines.stream().map(line -> ((Component) line).getString()).collect(Collectors.joining("\n"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What the Bubble Size slider shows at a size, in percent. Called on the client thread. */
    private static String sizeLabel(int percent) {
        return Component.translatable("options.percent_value", Component.translatable("barks.options.bubble_size"), percent)
                .getString();
    }

    private static String readConfigFile(ClientGameTestContext context) {
        return context.computeOnClient(mc -> {
            try {
                return Files.readString(BarksConfig.clientFile());
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
