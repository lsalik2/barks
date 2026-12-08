package net.slk.barks.test;

import static net.slk.barks.test.ClientChecks.check;
import static net.slk.barks.test.ClientChecks.screenshot;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.terraformersmc.modmenu.gui.ModsScreen;
import com.terraformersmc.modmenu.gui.widget.ModListWidget;
import com.terraformersmc.modmenu.gui.widget.entries.ModListEntry;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.slk.barks.client.config.BarksOptionsScreen;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.ConfigFiles;
import net.slk.barks.test.ClientChecks.ThrownCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.jspecify.annotations.Nullable;

/**
 * {@link BarksModMenuCheck}'s work, with Mod Menu loaded, driven by the mouse and keyboard as a player drives it. On the
 * title screen, a click on Mod Menu's Mods button opens its list of mods ({@code modmenu-list}). "Barks" typed into the
 * list's search box leaves Barks's entry, named Barks, and a click on the entry's text selects it: Mod Menu shows its
 * description and an active configure button ({@code modmenu-barks}). A click on that button opens Barks's options screen
 * ({@code modmenu-barks-options}), titled Barks Options. Escape goes back to the same list, and Escape again to the title
 * screen. Nothing may log an exception.
 *
 * <p>Mod Menu's public API ({@code com.terraformersmc.modmenu.api}) gives the Mods button's text, which finds the button,
 * but nothing about the list's entries, so the list is read through Mod Menu's screen classes, which are public but not
 * its API and may change between its versions. This class alone names Mod Menu's classes: it is loaded only once
 * {@link BarksModMenuCheck} has found Mod Menu.
 */
@SuppressWarnings("UnstableApiUsage")
final class ModMenuScreens {
    private ModMenuScreens() {}

    static void run(ClientGameTestContext context) {
        ThrownCollector thrown = new ThrownCollector("BarksModMenuCheck");
        Logger root = (Logger) LogManager.getRootLogger();
        thrown.start();
        root.addAppender(thrown);
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try {
            context.waitForScreen(TitleScreen.class);
            String modsText = context.computeOnClient(mc -> ModMenuApi.createModsButtonText().getString());
            AbstractWidget mods = context.computeOnClient(mc -> button(mc.gui.screen(), modsText));
            check(mods != null, "the title screen has Mod Menu's button, \"" + modsText + "\"");
            click(context, mods, 0.5);
            context.waitForScreen(ModsScreen.class);
            ModsScreen list = context.computeOnClient(mc -> (ModsScreen) mc.gui.screen());
            context.waitTicks(2);
            screenshot(context, "modmenu-list");

            context.getInput().typeChars("Barks");
            context.waitTicks(2);
            String search = context.computeOnClient(mc -> list.getSearchInput());
            check(search.equals("Barks"), "the search box holds what was typed: " + search);
            ModListEntry barks = context.computeOnClient(mc -> entry(list, "barks"));
            check(barks != null, "Barks is in the list once \"Barks\" is searched for: " + context.computeOnClient(mc -> ids(list)));
            String name = context.computeOnClient(mc -> barks.getMod().getName());
            check(name.equals("Barks"), "the entry is named Barks: " + name);
            // On its text, right of the icon: a click on the icon would open the config screen straight away.
            click(context, barks, 0.75);
            context.waitTicks(2);
            String selected = context.computeOnClient(mc -> list.getSelectedEntry() == null ? null
                    : list.getSelectedEntry().getMod().getId());
            check("barks".equals(selected), "the click selects Barks: " + selected);
            check(context.computeOnClient(mc -> list.getModHasConfigScreen("barks")), "Mod Menu finds Barks's config screen");
            String configureText = Component.translatable("modmenu.configure").getString();
            AbstractWidget configure = context.computeOnClient(mc -> button(list, configureText));
            check(configure != null, "the list has a configure button, \"" + configureText + "\"");
            check(context.computeOnClient(mc -> configure.isVisible() && configure.active), "the configure button is shown and active");
            screenshot(context, "modmenu-barks");

            click(context, configure, 0.5);
            context.waitForScreen(BarksOptionsScreen.class);
            context.waitTick();
            String title = context.computeOnClient(mc -> mc.gui.screen().getTitle().getString());
            String expected = Component.translatable("barks.options.title").getString();
            check(title.equals(expected), "the configure button opens Barks's options screen, \"" + expected + "\": " + title);
            screenshot(context, "modmenu-barks-options");

            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitForScreen(ModsScreen.class);
            check(context.computeOnClient(mc -> mc.gui.screen() == list), "Escape goes back to the same list of mods");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitForScreen(TitleScreen.class);
        } finally {
            context.runOnClient(mc -> {
                BarksConfig.setClient(original);
                ConfigFiles.save(BarksConfig.clientFile(), original);
                mc.gui.setScreen(null);
            });
            root.removeAppender(thrown);
            thrown.stop();
        }
        check(thrown.seen().isEmpty(), "no exception is logged: " + thrown.seen());
    }

    /** The screen's widget, a button among them, whose text reads {@code text}; null if none does. */
    private static @Nullable AbstractWidget button(@Nullable Screen screen, String text) {
        if (screen == null) {
            return null;
        }
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.getMessage().getString().equals(text)) {
                return widget;
            }
        }
        return null;
    }

    /** The list's entry for a mod, by its id; null if the list doesn't show it. */
    private static @Nullable ModListEntry entry(ModsScreen screen, String id) {
        for (ModListEntry entry : list(screen).children()) {
            if (entry.getMod().getId().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /** The ids of the mods the list shows, for a check's message. */
    private static List<String> ids(ModsScreen screen) {
        return list(screen).children().stream().map(e -> e.getMod().getId()).toList();
    }

    private static ModListWidget list(ModsScreen screen) {
        return screen.children().stream().filter(ModListWidget.class::isInstance).map(ModListWidget.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("Mod Menu's screen has no list of mods"));
    }

    /**
     * Moves the mouse onto an element and clicks it with the left button: at its middle height, {@code across} of the way
     * along it (0.5 for its middle).
     */
    private static void click(ClientGameTestContext context, LayoutElement element, double across) {
        double[] at = context.computeOnClient(mc -> {
            Window window = mc.getWindow();
            double scale = (double) window.getScreenWidth() / window.getGuiScaledWidth();
            return new double[] {(element.getX() + element.getWidth() * across) * scale,
                    (element.getY() + element.getHeight() / 2.0) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }
}
