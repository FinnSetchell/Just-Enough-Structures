package com.finndog.justenoughstructures.gametest.fabric;

import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ConfigScreens;
import com.finndog.justenoughstructures.gametest.scripted.Director;
import com.terraformersmc.modmenu.config.ModMenuConfig;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;

/**
 * A mod's settings a pack hid in Mod Menu (its hidden_configs) aren't offered by the browser, as
 * Mod Menu then opens nothing for them, and are offered again once shown. Checked with JES's own
 * settings, which every Fabric dev run has. Mod Menu's settings file isn't written.
 */
final class HiddenConfigScenario {
    private static final String JES = "justenoughstructures";

    private HiddenConfigScenario() {
    }

    static Director build(Minecraft mc) {
        Director d = new Director(mc);
        d.then(pause(5))
                .then(run(() -> {
                    if (!ConfigScreens.canOpen(JES)) {
                        throw new IllegalStateException("JES's own settings aren't offered with Mod Menu");
                    }
                    Set<String> before = ModMenuConfig.HIDDEN_CONFIGS.getValue();
                    Set<String> hidden = new HashSet<>(before);
                    hidden.add(JES);
                    boolean offered;
                    ModMenuConfig.HIDDEN_CONFIGS.setValue(hidden);
                    try {
                        offered = ConfigScreens.canOpen(JES);
                    } finally {
                        ModMenuConfig.HIDDEN_CONFIGS.setValue(before);
                    }
                    if (offered) {
                        throw new IllegalStateException("JES's settings are offered though Mod Menu hides them");
                    }
                    if (!ConfigScreens.canOpen(JES)) {
                        throw new IllegalStateException("JES's settings aren't offered again once Mod Menu shows them");
                    }
                    JustEnoughStructures.LOGGER.info("CONFIG_HIDDEN hidden settings are left out and come back");
                }));
        return d;
    }
}
