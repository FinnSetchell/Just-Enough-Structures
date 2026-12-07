package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

/**
 * Shoots a chest group's popup with Pack tools on, where the container's shortcut is greyed out
 * until one chest is picked: to screenshots/review/tools_greyed, and, when the run folder's
 * resourcepacks has a dark_ui.zip, again with that pack on as tools_greyed_dark.
 */
final class ToolsGreyedScenario {
    private static final String DARK = "file/dark_ui.zip";
    private static final String TABLE = "minecraft:chests/desert_pyramid";

    private ToolsGreyedScenario() {
    }

    static Director build(Minecraft mc) {
        if (!mc.getResourcePackRepository().getAvailableIds().contains(DARK)) {
            JustEnoughStructures.LOGGER.info("TOOLS_GREYED no dark_ui.zip in resourcepacks, so only the vanilla shot");
        }
        JesScreen.startOn(Ids.parse("desert_pyramid"));
        CompletableFuture<?>[] reload = {null};
        boolean dark = mc.getResourcePackRepository().getAvailableIds().contains(DARK);
        Director d = new Director(mc);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> browser(mc).idle(), 600))
                .then(run(() -> browser(mc).setSpin(false)))
                .then(run(() -> browser(mc).result().snapshot().containers().stream()
                        .filter(c -> TABLE.equals(c.lootTable())).findFirst().ifPresent(browser(mc)::openContainerGroup)))
                .then(until(() -> browser(mc).containerOpen(), 40))
                .then(moveTo(() -> new int[]{2, 2}, 4))
                .then(pause(20))
                .then(shoot("tools_greyed"));
        if (dark) {
            d.then(run(() -> reload[0] = setPack(mc, true)))
                    .then(until(() -> reload[0].isDone() && mc.getOverlay() == null, 600))
                    .then(until(() -> browser(mc) != null && browser(mc).containerOpen(), 40))
                    .then(pause(20))
                    .then(shoot("tools_greyed_dark"))
                    .then(run(() -> reload[0] = setPack(mc, false)))
                    .then(until(() -> reload[0].isDone(), 600));
        }
        return d;
    }

    private static CompletableFuture<?> setPack(Minecraft mc, boolean on) {
        PackRepository packs = mc.getResourcePackRepository();
        List<String> ids = new ArrayList<>(packs.getSelectedIds());
        ids.remove(DARK);
        if (on) {
            ids.add(DARK);
        }
        packs.setSelected(ids);
        return mc.reloadResourcePacks();
    }
}
