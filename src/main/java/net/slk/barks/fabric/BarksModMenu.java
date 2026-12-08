package net.slk.barks.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.slk.barks.client.config.BarksOptionsScreen;

/** Mod Menu's config button for Barks opens the client options. Mod Menu is optional: this entrypoint loads only when it asks. */
public class BarksModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return BarksOptionsScreen::new;
    }
}
