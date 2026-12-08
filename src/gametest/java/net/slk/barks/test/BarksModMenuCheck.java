package net.slk.barks.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Barks in Mod Menu, when Mod Menu is loaded: a run with Mod Menu's jars beside Barks loads it, a plain run doesn't, and
 * then this check does nothing but say so in the log. The work is in
 * {@link ModMenuScreens}, which alone names Mod Menu's classes, so this class loads without them.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksModMenuCheck implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks-test");

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isModLoaded("modmenu")) {
            LOGGER.info("BarksModMenuCheck: Mod Menu isn't loaded, so there is nothing to check");
            return;
        }
        ModMenuScreens.run(context);
    }
}
